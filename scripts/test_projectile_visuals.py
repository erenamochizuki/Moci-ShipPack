"""Verify projectile effect ownership, data hooks and the shared visual manager."""
import csv
import os
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MOD = ROOT / 'MociShipPack'
DATA = MOD / 'data'


def active_rows(path):
    with (DATA / 'config' / path).open(encoding='utf-8-sig', newline='') as src:
        return [r for r in csv.DictReader(src) if r['trail'] and not r['trail'].startswith('#')]


def main():
    rows = active_rows('modFiles/magicTrail_data.csv')
    # 第三方自动尾迹不在本管理器重复投放。手动的超分流实弹必须只有一个入口。
    assert not any(r['projectile'].startswith(('Moci_excelsiorcannon_shot', 'Moci_excelsiormg_shot')) for r in rows)
    for family in ('Moci_excelsiorcannon', 'Moci_excelsiormg'):
        path = DATA / 'weapons' / 'proj' / (family + '_shot.proj')
        assert 'Moci_FluxShuntOnFireEffect' in path.read_text(encoding='utf-8-sig')
    distortion = DATA / 'weapons/proj/Moci_mjolnir_shot.proj'
    assert 'Moci_ProjectileDistortionPlugin' in distortion.read_text(encoding='utf-8')
    settings = (DATA / 'config/settings.json').read_text(encoding='utf-8')
    assert 'Moci_ProjectileDistortionPlugin' not in settings
    assert settings.count('data.scripts.combat.Moci_CombatBusPlugin') == 1
    assert 'data.scripts.combat.Moci_ProjectileVisuals' not in settings
    print('Projectile data: one combat bus, no duplicate Excelsior emitters, distortion uses onFire')
    compiler = shutil.which(str(Path(os.environ['JAVA_HOME']) / 'bin/javac') if 'JAVA_HOME' in os.environ else 'javac')
    if not compiler:
        raise SystemExit('Set JAVA_HOME to JDK 17')
    java = Path(compiler).resolve().with_name('java.exe' if os.name == 'nt' else 'java')
    with tempfile.TemporaryDirectory(prefix='moci-visuals-') as tmp:
        cp = os.pathsep.join(map(str, (tmp, MOD / 'jars/MociShipPack.jar', ROOT / 'lib/*', ROOT / 'lib97/*')))
        subprocess.run([compiler, '--release', '17', '-proc:none', '-encoding', 'UTF-8', '-cp', cp,
                        '-d', tmp, ROOT / 'scripts/tests/ProjectileVisualsRegression.java'], check=True)
        subprocess.run([java, '-cp', cp, 'data.scripts.combat.ProjectileVisualsRegression'], cwd=tmp, check=True)


if __name__ == '__main__':
    main()
