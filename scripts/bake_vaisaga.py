"""Export only the painted poses and shots from the author's 250x250 拔刀机.psd.

Requires Pillow and psd-tools. The caller supplies the source file and an output
folder. Review the PNGs before replacing graphics/ships/Mobile_Suit/Moci_Vaisaga/combat.
The cloth hem and the small fixed hull core are independent from these poses.
"""
import argparse
from pathlib import Path

from PIL import Image
from psd_tools import PSDImage

BANKS = [('通用帧6', 6), ('飞刀帧8', 7), ('剑气18', 18), ('乱斩3', 2), ('爪击12', 12)]
PROJECTILES = {
    ('飞刀帧8', '飞刀弹体'): 'knife',
    ('剑气18', '剑气弹体1'): 'edge',
    ('剑气18', '剑气弹体2'): 'wave',
    ('乱斩3', '弹体'): 'flurry',
    ('爪击12', '弹体'): 'claw',
}
# Only a projection leaves the ship. Keep a solid pose below each painted smear.
UNDER = {31: 15, 32: 15, 42: 41, 43: 44}


def render_layer(layer):
    part = layer.topil()
    if part is None:
        raise ValueError(f'No raster data in {layer.name}')
    part = part.convert('RGBA')
    if layer.opacity != 255:
        part.putalpha(part.getchannel('A').point(lambda a: round(a * layer.opacity / 255)))
    return part


def bake(path, folder):
    psd = PSDImage.open(path)
    if psd.size != (250, 250):
        raise ValueError('Original 250 x 250 canvas required')
    layers = {(bank.name, layer.name): layer for bank in psd if bank.is_group()
              and bank.name in dict(BANKS) for layer in bank}
    poses = [layers[name, str(i)] for name, count in BANKS for i in range(count)]
    output = {}
    for i, layer in enumerate(poses):
        # The sword reaches y=-4 on the original canvas. Match Moci_VaisagaCombat.apply().
        pivot = 144 if 16 <= i <= 21 else 112
        dst = Image.new('RGBA', (224, 224))
        for src in ([poses[UNDER[i]], layer] if i in UNDER else [layer]):
            art = render_layer(src)
            x, y = 112 + src.left - 125, pivot + src.top - 135
            if x < 0 or y < 0 or x + art.width > dst.width or y + art.height > dst.height:
                raise ValueError(f'Pose {i} outside sprite bounds')
            dst.alpha_composite(art, (x, y))
        output[f'pose_{i:02}'] = dst
    for key, name in PROJECTILES.items():
        output[name] = render_layer(layers[key])
    folder.mkdir(parents=True, exist_ok=True)
    for name, art in output.items():
        art.save(folder / f'{name}.png', optimize=True)
    print(f'Exported {len(poses)} poses and {len(PROJECTILES)} projectiles to {folder}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('psd', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    bake(args.psd, args.output)
