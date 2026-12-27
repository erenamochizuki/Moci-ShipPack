"""Run the wolf HUD's input routes, transitions, and action clock regression with JDK 17."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile


ROOT = Path(__file__).resolve().parents[1]


def main():
    home = os.environ.get("JAVA_HOME")
    compiler = Path(home) / "bin/javac" if home else shutil.which("javac")
    if not compiler:
        raise SystemExit("Set JAVA_HOME to JDK 17")
    java = Path(compiler).resolve().with_name("java.exe" if os.name == "nt" else "java")
    with tempfile.TemporaryDirectory(prefix="wolf-guide-") as tmp:
        subprocess.run([compiler, "--release", "17", "-proc:none", "-encoding", "UTF-8",
                        "-d", tmp, ROOT / "src/wolf/WolfComboGuide.java",
                        ROOT / "scripts/tests/WolfComboRegression.java"], check=True)
        subprocess.run([java, "-cp", tmp, "wolf.WolfComboRegression"], check=True)


if __name__ == "__main__":
    main()
