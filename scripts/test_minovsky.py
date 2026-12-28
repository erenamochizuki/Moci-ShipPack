"""Exercise the packaged Minovsky system offline with the 0.98a API and JDK 17."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def main():
    jar = ROOT / "MociShipPack/jars/MociShipPack.jar"
    if not jar.is_file():
        raise SystemExit("Build the workspace JAR first (see CONTRIBUTING.md).")
    home = os.environ.get("JAVA_HOME")
    compiler = shutil.which(str(Path(home) / "bin/javac") if home else "javac")
    if not compiler:
        raise SystemExit("Set JAVA_HOME to JDK 17.")
    java = Path(compiler).resolve().with_name("java.exe" if os.name == "nt" else "java")
    with tempfile.TemporaryDirectory(prefix="moci-minovsky-") as tmp:
        cp = os.pathsep.join(map(str, (tmp, jar, ROOT / "lib/*", ROOT / "lib97/*")))
        subprocess.run([compiler, "--release", "17", "-encoding", "UTF-8", "-proc:none", "-cp", cp,
                        "-d", tmp, ROOT / "scripts/tests/MinovskyRegression.java"], cwd=tmp, check=True)
        subprocess.run([java, "-Xverify:none", "-Djava.awt.headless=true", "-cp", cp,
                        "MinovskyRegression"], cwd=tmp, check=True)


if __name__ == "__main__":
    main()
