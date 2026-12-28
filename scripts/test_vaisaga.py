"""Verify the actual Chinese package, then exercise the compiled cloth and clip code without OpenGL."""
import csv
import json
import os
import shutil
import struct
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MOD = ROOT / 'MociShipPack'
DATA = MOD / 'data'
ART = MOD / 'graphics/ships/Mobile_Suit/Moci_Vaisaga/combat'
PREFIX = 'Moci_Vaisaga_'


def read(path):
    return json.loads((DATA / path).read_text(encoding='utf-8-sig'))


def verify_data():
    hull = read('hulls/Moci_Vaisaga.ship')
    variant = read('variants/Standard/Moci_Vaisaga_Standard.variant')
    assert variant['hullId'] == hull['hullId'] == 'Moci_Vaisaga'
    assert variant['variantId'] in (DATA / 'missions/Moci_TestMission/MissionDefinition.java').read_text(encoding='utf-8')
    slots = {s['id']: s for s in hull['weaponSlots']}
    assert len(slots) == len(hull['weaponSlots'])
    with (DATA / 'weapons/weapon_data.csv').open(encoding='utf-8-sig', newline='') as f:
        rows = [row for row in csv.DictReader(f) if row['id'].startswith(PREFIX)]
    by_id = {r['id']: r for r in rows}
    assert len(rows) == len(by_id)
    for slot, weapon in hull['builtInWeapons'].items():
        assert slot in slots and 'SYSTEM' in by_id[weapon]['hints'].replace(' ', '').split(',')
        assert (DATA / 'weapons' / (weapon + '.wpn')).is_file()
    trigger = read('weapons/proj/Moci_Vaisaga_trigger.proj')
    assert trigger['collisionClass'] == trigger['collisionClassByFighter'] == 'NONE'
    assert trigger['onFireEffect'].endswith('.Moci_VaisagaStrike')
    routes = {'knife': ['knife'] * 3, 'wave': ['edge', 'wave'], 'flurry': ['flurry'], 'claw': ['claw']}
    assert len(variant['weaponGroups']) == len(routes)
    settings = (DATA / 'config/settings.json').read_text(encoding='utf-8-sig')
    for group, (key, rounds) in zip(variant['weaponGroups'], routes.items()):
        weapon, slot = PREFIX + key, 'VA_' + key.upper()
        assert group['weapons'] == {slot: weapon} and group['autofire'] is False
        assert hull['builtInWeapons'][slot] == weapon
        assert slots[slot]['type'] == 'BUILT_IN' and slots[slot]['locations'][1] == 0
        spec = read('weapons/' + weapon + '.wpn')
        assert spec['id'] == weapon and spec['projectileSpecId'] == trigger['id']
        assert spec['size'] == slots[slot]['size'] and float(by_id[weapon]['energy/shot']) > 0
        for kind in rounds:
            actual = PREFIX + kind + '_round'
            gun = read('weapons/' + actual + '.wpn')
            shot = read('weapons/proj/' + gun['projectileSpecId'] + '.proj')
            assert shot['id'] == PREFIX + kind + '_shot' and 'onFireEffect' not in shot
            assert shot['collisionClass'] == 'RAY' and shot['collisionClassByFighter'] == 'RAY_FIGHTER'
            assert shot['onHitEffect'] == trigger['onFireEffect']
            assert gun['id'] == actual and 'SYSTEM' in by_id[actual]['hints']
            assert all(by_id[actual][k] == by_id[weapon][k] for k in ['range', 'proj speed', 'type'])
            image = ART / (kind + '.png')
            assert image.is_file() and image.relative_to(MOD).as_posix() in settings
        for field in ('damage/shot', 'emp'):
            assert sum(int(by_id[PREFIX+k+'_round'][field]) for k in rounds) == int(by_id[weapon][field])
    body = (DATA / 'weapons/Moci_Vaisaga_body.wpn').read_text(encoding='utf8')
    assert '"numFrames": 45' in body and 'Moci_VaisagaCombat' in body
    assert (MOD / hull['spriteName']).is_file() and (ART / 'hem.png').is_file()
    for i in range(45):
        png = (ART / f'pose_{i:02}.png').read_bytes()
        assert struct.unpack('>II',png[16:24]) == (224,224)
    print('Vaisaga data: four groups, native shot specs, registered sprites, mission and 45 poses passed')


if __name__ == '__main__':
    verify_data()
    home = os.environ.get('JAVA_HOME')
    compiler = shutil.which(str(Path(home) / 'bin/javac') if home else 'javac')
    if not compiler:
        raise SystemExit('JDK 17 required')
    java = Path(compiler).resolve().with_name('java.exe' if os.name == 'nt' else 'java')
    with tempfile.TemporaryDirectory(prefix='moci-vaisaga-') as tmp:
        cp = os.pathsep.join(map(str, (tmp, MOD / 'jars/MociShipPack.jar', ROOT / 'lib/*')))
        sources = [ROOT / 'scripts/tests' / f'Vaisaga{kind}Regression.java' for kind in ['Cloth','Move']]
        subprocess.run([compiler, '--release','17','-proc:none','-encoding','UTF-8','-cp',cp,'-d',tmp,*sources],check=True)
        for name in ('visual.VaisagaClothRegression','weapons.mech.vaisaga.VaisagaMoveRegression'):
            subprocess.run([java,'-cp',cp,'data.scripts.'+name],cwd=tmp,check=True)
