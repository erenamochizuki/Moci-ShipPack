"""Bake the missing half-loop poses from the original Kestrel project, using its depth renderer.

Pass the directory containing work/release and outputs. Requires Python 3.12, Pillow,
NumPy, SciPy and ModernGL (the original work/packages environment is supported).
"""
import argparse
from collections import defaultdict
import json
import math
import os
from pathlib import Path
import shutil
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
MOD = ROOT / "MociShipPack"
ART = MOD / "graphics/ships/excelsior"
NORMAL = MOD / "graphics/normal/ships/excelsior"
DATA = MOD / "data/config/Moci_Excelsior.json"
TABLE = MOD / "data/lights/Moci_texture_data.csv"


def simplify(path):
    if len(path) < 3:
        return path
    (x, y), (u, v) = path[0], path[-1]
    span = math.hypot(u-x, v-y)
    distances = [abs((a-x)*(v-y) - (b-y)*(u-x)) / span if span else math.hypot(a-x, b-y)
                 for a, b in path]
    if max(distances) < 1.25:
        return [path[0], path[-1]]
    i = distances.index(max(distances))
    return simplify(path[:i+1])[:-1] + simplify(path[i:])


def outline(alpha):
    """Trace the outside pixel edges in ship-local forward/port coordinates."""
    import numpy as np
    from scipy import ndimage
    mask = ndimage.binary_closing(ndimage.binary_fill_holes(alpha > 145))
    edges = defaultdict(list)
    for dy, dx, sy, sx, ey, ex in [(-1, 0, 0, 0, 0, 1), (0, 1, 0, 1, 1, 1),
                                   (1, 0, 1, 1, 1, 0), (0, -1, 1, 0, 0, 0)]:
        for y, x in zip(*np.nonzero(mask & ~np.roll(mask, (-dy, -dx), axis=(0, 1)))):
            edges[int(56-y-sy), int(56-x-sx)].append((int(56-y-ey), int(56-x-ex)))
    loops = []
    while edges:
        path = [next(iter(edges))]
        while True:
            p = path[-1]
            path.append(edges[p].pop())
            if not edges[p]:
                del edges[p]
            if path[-1] == path[0]:
                break
        loops.append(path)
    poly = simplify(max(loops, key=len))[:-1]
    if sum(a*d-b*c for (a, b), (c, d) in zip(poly, poly[1:]+poly[:1])) < 0:
        poly.reverse()
    return [v for pair in poly for v in pair]


def geometry(model):
    # The five metal rims are fixed selections in the unposed mesh.
    points = model["pp"]
    groups = model["gi"]
    deltas = model["delta"][:4]
    rings = []
    for part in range(6, 11):
        x = points[groups == part, 0]
        pick = (groups == part) & ((points[:, 0] < x.min()+.8) if part < 8
                                  else (points[:, 0] > x.max()-.5))
        rings.append((points[pick], deltas[:, pick]))
    return rings


def project(rings, matrix, weights):
    import numpy as np

    def local(point):
        return [round(float(-c), 2) for c in (matrix @ point)[:2]]

    offsets = []
    for i, (points, delta) in enumerate(rings):
        rim = points + np.tensordot(weights, delta, axes=1)
        center = np.percentile(rim, [2, 98], axis=0).mean(axis=0)
        center[0] = rim[:, 0].min()-1 if i < 2 else rim[:, 0].max()-.7
        offsets.extend(local(center))
    return dict(ports=offsets[:4]+local([22, -21, -3.4])+local([22, 21, -3.4]),
                jets=offsets[4:], cosPitch=round(float(matrix[0, 0]), 5), cosRoll=float(matrix[1, 1]))


def bake():
    import numpy as np
    from PIL import Image
    from scipy.interpolate import PchipInterpolator
    import paint

    poses = json.loads(DATA.read_text(encoding="utf8"))
    roll = Image.open(ART / "roll.png").convert("RGBA")
    for i in range(24, 48):
        x, y = 128*(i % 8)+8, 128*(7-i//8)+8
        poses["roll"][i]["bounds"] = outline(np.asarray(roll)[y:y+112, x:x+112, 3])

    g = paint.start(8)
    rings = geometry(np.load("model.npz"))
    # Continue Cobra's velocity through vertical, easing into the inverted Barrel pose.
    pitch = PchipInterpolator([15, 16, 20, 24, 28, 33], [float(paint.cobra(15)), 90, 124, 151, 171, 180])
    sheets = [Image.new("RGBA", (512, 512)) for _ in range(2)]
    poses["pitch"] = []
    normals = []
    for i in range(16):
        degrees = float(pitch(i+17))
        rotation = paint.angle(0, degrees)
        ventral = math.cos(math.radians(degrees)) ** 2
        weights = np.array([1-ventral, 0, ventral, 0], dtype="f")
        paint.morph(g, weights)
        # Beyond vertical the ship already faces aft. Rotate each layer and its normal
        # vectors 180 degrees relative to the usual clockwise source-to-game conversion.
        color, normal, glow = [np.rot90(a, 1).copy() for a in paint.render(g, rotation)]
        normal[:, :, 0], normal[:, :, 1] = normal[:, :, 1].copy(), 255-normal[:, :, 0].copy()
        normal[color[:, :, 3] == 0] = (128, 128, 255, 0)
        glow[:, :, :3] = np.clip(color[:, :, :3].astype(float)*1.16+28, 0, 255)
        glow[glow[:, :, 3] == 0, :3] = 0
        tile = (128*(i % 4)+8, 128*(3-i//4)+8)
        for sheet, layer in zip(sheets, [color, glow]):
            sheet.paste(Image.fromarray(layer), tile)
        normals.append(Image.fromarray(normal))
        rotation[:2] *= -1
        row = project(rings, rotation, weights)
        # Trace from the same edge as the other frames before changing coordinates.
        row["bounds"] = [-v for v in outline(color[::-1, ::-1, 3])]
        poses["pitch"].append(row)

    for i, normal in enumerate(normals):
        normal.save(NORMAL / f"pitch{i}.png", optimize=True)
    for sheet, name in zip(sheets, ("pitch.png", "pitch_glow.png")):
        sheet.save(ART / name, optimize=True)
    blocks = ['  "'+key+'": [\n    '+',\n    '.join(json.dumps(row, separators=(',', ':'))
              for row in rows)+'\n  ]' for key, rows in poses.items()]
    DATA.write_text('{\n'+',\n'.join(blocks)+'\n}\n', encoding="utf8")
    lines = [s for s in TABLE.read_text(encoding="utf8").splitlines(keepends=True)
             if not s.startswith("Moci_excelsior_pitch")]
    at = next(i for i, s in enumerate(lines) if s.startswith("Moci_excelsior_cobra59,")) + 1
    lines[at:at] = [f"Moci_excelsior_pitch{i},ship,,0.86,normal,graphics/normal/ships/excelsior/pitch{i}.png,,,,,\n"
                    for i in range(len(normals))]
    TABLE.write_bytes(''.join(lines).encode("utf8"))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("project", type=Path)
    project = parser.parse_args().project.resolve()
    # The original renderer writes reference images on import. Work only on temporary copies.
    original = Path.cwd()
    with tempfile.TemporaryDirectory(prefix="excelsior-pitch-") as temp:
        work = Path(temp) / "work/release"
        work.mkdir(parents=True)
        (Path(temp) / "outputs").mkdir()
        for name in ("model.npz", "surface.npz", "source.png", "core.py", "paint.py"):
            shutil.copyfile(project / "work/release" / name, work / name)
        shutil.copyfile(project / "outputs/Kestrel.glb", Path(temp) / "outputs/Kestrel.glb")
        sys.path[:0] = [str(work), str(project / "work/packages")]
        try:
            bake()
        finally:
            os.chdir(original)


if __name__ == "__main__":
    main()
