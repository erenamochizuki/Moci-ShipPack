"""Check the Nadesico B cannon picker, its stock variant and actual 0.98a slot replacement."""
import csv
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / 'MociShipPack/data'
MODES = ('Moci_GravityBlastRefit', 'Moci_GravityStreamRefit')
MOUNT = 'Moci_GravityCannonMount'


def read_data(path):
    text = (DATA / path).read_text(encoding='utf-8-sig')
    return json.loads(re.sub(r',(\s*[}\]])', r'\1', text))


def verify_data():
    base = read_data('variants/Moci_Nadesico_Base.variant')
    hull = read_data('hulls/Moci_Nadesico.ship')
    assert MOUNT in hull['builtInMods'] and not set(MODES).intersection(hull['builtInMods'])
    assert set(MODES).intersection(base['hullMods']) == {MODES[0]}
    assert hull['builtInWeapons']['MAIN_01'] == 'Moci_GravityBlast'
    assert next(s for s in hull['weaponSlots'] if s['id'] == 'MAIN_01')['type'] == 'BUILT_IN'
    assert [g['weapons']['MAIN_01'] for g in base['weaponGroups'] if 'MAIN_01' in g['weapons']] == ['Moci_GravityBlast']
    assert MOUNT not in read_data('hulls/Moci_Nadesico_A.ship')['builtInMods']
    assert not set(MODES).intersection(read_data('variants/Moci_Nadesico_A_base.variant')['hullMods'])
    with (DATA / 'hullmods/hull_mods.csv').open(encoding='utf-8-sig', newline='') as file:
        rows = [r for r in csv.DictReader(file) if r['id'] in (*MODES, MOUNT)]
    assert len(rows) == 3
    texts = read_data('config/Moci_Hullmod_Texts/Moci_Hullmod_Texts.json')
    assert texts[MOUNT]['tooltip']['switch'].count('%s') == 1
    for key in (*MODES, MOUNT):
        row = next(r for r in rows if r['id'] == key)
        assert row['script'] == 'data.hullmods.ships.nadesico.Moci_GravityCannonRefit'
        assert row['hidden'] == 'TRUE' and bool(row['hiddenEverywhere']) == (key == MOUNT)
        if key in MODES:
            assert row['cost_capital'] == '0' and 'no_build_in' in row['tags']
            assert texts[key]['name'] == row['name'] and texts[key]['tooltip']['fire']
            assert (DATA.parent / row['sprite']).is_file()
    with (DATA / 'weapons/weapon_data.csv').open(encoding='utf-8-sig', newline='') as file:
        guns = [r for r in csv.DictReader(file) if r['id'] in ('Moci_GravityBlast', 'Moci_GravityStream')]
    assert len(guns) == 2 and all('SYSTEM' in gun['hints'] for gun in guns)


def main():
    verify_data()
    javac = shutil.which(str(Path(os.environ['JAVA_HOME']) / 'bin/javac') if 'JAVA_HOME' in os.environ else 'javac')
    if not javac:
        raise SystemExit('Set JAVA_HOME to JDK 17')
    java = Path(javac).with_name('java.exe' if os.name == 'nt' else 'java')
    with tempfile.TemporaryDirectory(prefix='moci-gravity-refit-') as tmp:
        cp = os.pathsep.join(map(str, (tmp, ROOT / 'MociShipPack/jars/MociShipPack.jar', ROOT / 'lib/*',
                                      ROOT / 'lib97/*', ROOT / '../MechLib/jars/MechLib.jar')))
        subprocess.run([javac, '--release', '17', '-proc:none', '-encoding', 'UTF-8', '-cp', cp, '-d', tmp,
                        ROOT / 'src/data/hullmods/ships/nadesico/Moci_GravityCannonRefit.java',
                        ROOT / 'scripts/tests/GravityRefitRegression.java'], check=True)
        # Same flag as Starsector 0.98a's launcher. Its hull implementation contains obfuscated field names.
        subprocess.run([java, '-noverify', '-cp', cp, 'data.hullmods.ships.nadesico.GravityRefitRegression'],
                       cwd=tmp, check=True)


if __name__ == '__main__':
    main()
