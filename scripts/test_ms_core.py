"""Run the MS core checks against the packaged mod, without launching the game or writing saves."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def main():
    jar = ROOT / 'MociShipPack/jars/MociShipPack.jar'
    if not jar.is_file():
        raise SystemExit('Build the workspace JAR first (see CONTRIBUTING.md).')
    home = os.environ.get('JAVA_HOME')
    compiler = shutil.which(str(Path(home) / 'bin/javac') if home else 'javac')
    if not compiler:
        raise SystemExit('Set JAVA_HOME to JDK 17.')
    mechlib = ROOT.parent / 'MechLib/jars/MechLib.jar'
    libraries = [jar, mechlib, ROOT / 'lib/starfarer.api.jar', ROOT / 'lib/starfarer_obf.jar',
                 ROOT / 'lib/*', ROOT / 'lib97/*', ROOT / 'Moci的贴膜盾前置/jars/FilmShield.jar']
    with tempfile.TemporaryDirectory(prefix='moci-ms-core-') as temp:
        cp = os.pathsep.join(map(str, [temp, *libraries]))
        subprocess.run([compiler, '--release', '17', '-encoding', 'UTF-8', '-proc:none', '-cp', cp,
                        '-d', temp, ROOT / 'scripts/tests/Moci_CoreRegression.java',
                        ROOT / 'scripts/tests/MapExposureRegression.java',
                        ROOT / 'scripts/tests/ShieldGuardRegression.java'], cwd=temp, check=True)
        # The game uses disabled verification for its obfuscated engine classes.
        runtime = Path(compiler).resolve().with_name('java.exe' if os.name == 'nt' else 'java')
        for test in ('data.campaign.fighter.Moci_CoreRegression', 'xi.arsenal.MapExposureRegression',
                     'xi.arsenal.ShieldGuardRegression'):
            subprocess.run([runtime, '-Xverify:none', '-Djava.awt.headless=true',
                            '-Dfile.encoding=UTF-8', '-cp', cp, test], cwd=temp, check=True)


if __name__ == '__main__':
    main()
