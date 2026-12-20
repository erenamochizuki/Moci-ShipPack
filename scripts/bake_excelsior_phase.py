"""Bake the Excelsior phase sweep from its existing cruise poses. Requires Pillow."""

import math
from pathlib import Path

from PIL import Image, ImageChops, ImageFilter


ROOT = Path(__file__).resolve().parents[1] / "MociShipPack/graphics/ships/excelsior"
BANKS = (46, 47, 0, 1, 2)


def box(column, row):
    # Same cell layout as the flight atlas: row zero at GL bottom.
    x, y = 128 * column + 8, 128 * (7 - row) + 8
    return x, y, x + 112, y + 112


def bake(root=ROOT):
    hull = Image.open(root / "roll.png").convert("RGBA")
    lights = Image.open(root / "roll_glow.png").convert("RGBA")
    sheet = Image.new("RGBA", (1024, 1024))
    for row, bank in enumerate(BANKS):
        cell = box(bank % 8, bank // 8)
        body = hull.crop(cell)
        alpha = body.getchannel("A")
        rim = ImageChops.subtract(alpha, alpha.filter(ImageFilter.MinFilter(3)))
        lamps = lights.crop(cell).getchannel("A")
        relief = ImageChops.multiply(body.convert("L"), alpha)
        edge = ImageChops.add(rim, lamps)
        bloom = edge.filter(ImageFilter.GaussianBlur(2.5))
        silhouette = alpha.filter(ImageFilter.GaussianBlur(1.6))
        pixels = list(zip(*(channel.tobytes() for channel in (rim, lamps, relief, bloom, silhouette))))
        for column in range(8):
            # A curved bow-to-stern pulse. Phase changes the radiance, never the silhouette.
            tile = Image.new("RGBA", body.size)
            data = []
            for i, (outline, lamp, metal, mist, hull_mask) in enumerate(pixels):
                y, x = divmod(i, 112)
                wave = (y - .34 * abs(x - 55.5)) / 112 - column / 8
                band = (.5 + .5 * math.cos(math.tau * wave)) ** 6
                core = .66 * outline + .72 * lamp
                halo = .85 * mist + .065 * hull_mask + .09 * metal
                intensity = min(255, round((core + halo) * (.82 + .33 * band)
                                          + band * (.33 * metal + .075 * hull_mask)))
                white = min(1., .003 * lamp + .002 * outline + .24 * band)
                data.append((round(201 + 42 * white), round(36 + 91 * white + 56 * band),
                             255, intensity) if intensity else (0, 0, 0, 0))
            tile.putdata(data)
            sheet.paste(tile, box(column, row)[:2])
    return sheet


if __name__ == "__main__":
    bake().save(ROOT / "phase.png", optimize=True)
