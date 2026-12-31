"""Compile and exercise the Nadesico B shutdown controller against the 0.98a API."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
GRAVITY = ROOT / 'src/data/scripts/weapons/gravity'


def main():
    javac = shutil.which(str(Path(os.environ['JAVA_HOME']) / 'bin/javac') if 'JAVA_HOME' in os.environ else 'javac')
    if not javac:
        raise SystemExit('Set JAVA_HOME to JDK 17')
    java = Path(javac).with_name('java.exe' if os.name == 'nt' else 'java')
    with tempfile.TemporaryDirectory(prefix='moci-gravity-') as tmp:
        cp = os.pathsep.join(map(str, (tmp, ROOT / 'MociShipPack/jars/MociShipPack.jar', ROOT / 'lib/*',
                                      ROOT / 'lib97/*', ROOT / '../MechLib/jars/MechLib.jar')))
        sources = [GRAVITY / f'Moci_Gravity{name}.java' for name in
                   ('BlastEffect', 'StreamEffect', 'BlastRenderer', 'StreamRenderer', 'Collapse')]
        subprocess.run([javac, '--release', '17', '-proc:none', '-encoding', 'UTF-8', '-cp', cp, '-d', tmp,
                        *sources, ROOT / 'scripts/tests/GravityCollapseRegression.java'], check=True)
        subprocess.run([java, '-cp', cp, 'data.scripts.weapons.gravity.GravityCollapseRegression'],
                       cwd=tmp, check=True)


if __name__ == '__main__':
    main()
