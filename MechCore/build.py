from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZIP_DEFLATED
import os
import subprocess
import sys

root = Path(__file__).resolve().parent
game = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else root.parent.parent
engine = game / "starsector-core"
exports = ["--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED",
           "--add-exports=java.base/jdk.internal.org.objectweb.asm.tree=ALL-UNNAMED"]
source = root / "src/mechcore"

def bundle(output, classes, manifest, resources=None):
    output.parent.mkdir(exist_ok=True)
    stage = output.with_suffix(".tmp")
    try:
        with ZipFile(stage, "w", ZIP_DEFLATED) as archive:
            archive.writestr("META-INF/MANIFEST.MF", manifest)
            for base in [classes] + ([resources] if resources else []):
                for entry in sorted(base.rglob("*")):
                    if entry.is_file():
                        archive.write(entry, entry.relative_to(base).as_posix())
        os.replace(stage, output)
    finally:
        stage.unlink(missing_ok=True)

with TemporaryDirectory() as temp:
    agent, plugin = (Path(temp)/name for name in ("agent", "plugin"))
    args = ["javac", "-encoding", "UTF-8", "-source", "17", "-target", "17", "-proc:none"]
    subprocess.run([*args, *exports, "-cp", str(engine/"*"), "-d", str(agent),
                    *map(str, sorted((source/"camera").glob("*.java")))], check=True)
    subprocess.run([*args, "-cp", os.pathsep.join(map(str,[engine/"*", agent])), "-d", str(plugin),
                    str(source/"MechCorePlugin.java")], check=True)
    bundle(root/"jars/mech-camera-agent.jar", agent,
           "Manifest-Version: 1.0\r\nPremain-Class: mechcore.camera.CameraAgent\r\n\r\n", root/"resources")
    bundle(root/"jars/mech-core.jar", plugin, "Manifest-Version: 1.0\r\n\r\n")

    loader = Path(temp) / "loader"
    subprocess.run([*args, "-cp", str(engine/"*"), "-d", str(loader),
                    str(source/"loader/OptionalCameraLoader.java")], check=True)
    bundle(root/"bootstrap/first-person-loader.jar", loader,
           "Manifest-Version: 1.0\r\nPremain-Class: mechcore.loader.OptionalCameraLoader\r\n\r\n")
