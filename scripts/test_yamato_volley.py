"""Offline Yamato timing and Type 3 fuse regression. Run with JDK 17 and Starsector 0.98a jars."""
import argparse
import csv
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
GUN = "Moci_Yamato_maingun"
FIELDS = ("chargeup", "chargedown", "burst size", "burst delay", "ammo", "energy/shot")


def read_timing():
    weapons = ROOT / "MociShipPack/data/weapons/weapon_data.csv"
    with weapons.open(encoding="utf-8-sig", newline="") as stream:
        rows = [row for row in csv.DictReader(stream) if row["id"] in (GUN, GUN + "_HE")]
    if len(rows) != 2 or len({row["id"] for row in rows}) != 2:
        raise AssertionError("Expected one Yamato entry per firing mode")
    for row in rows:
        values = tuple(float(row[key]) for key in FIELDS)
        if values != (0.55, 0.876, 3, 0.012, 22, 650):
            raise AssertionError(f"{row['id']} timing or ammo changed: {dict(zip(FIELDS, values))}")
    return [rows[0][key] for key in FIELDS]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--lib", type=Path, default=ROOT / "lib", help="0.98a dependency directory")
    lib = parser.parse_args().lib.resolve()
    timing = read_timing()
    home = os.environ.get("JAVA_HOME")
    compiler = shutil.which(str(Path(home) / "bin/javac") if home else "javac")
    if not compiler or not (lib / "starfarer_obf.jar").is_file():
        raise SystemExit("Set JAVA_HOME to JDK 17 and pass --lib with the Starsector jars")
    runtime = Path(compiler).resolve().with_name("java.exe" if os.name == "nt" else "java")
    with tempfile.TemporaryDirectory(prefix="yamato-volley-") as temp:
        cp = os.pathsep.join(map(str, (temp, lib / "starfarer.api.jar", lib / "starfarer_obf.jar",
                                       lib / "json.jar", lib / "lwjgl_util.jar", lib / "lwjgl.jar",
                                       lib / "log4j-1.2.9.jar")))
        subprocess.run([compiler, "--release", "17", "-encoding", "UTF-8", "-proc:none", "-cp", cp,
                        "-d", temp, ROOT / "scripts/tests/YamatoVolleyRegression.java"], cwd=temp, check=True)
        subprocess.run([runtime, "-Xverify:none", "-Djava.awt.headless=true", "-cp", cp,
                        "YamatoVolleyRegression", *timing,
                        ROOT / f"MociShipPack/data/weapons/proj/{GUN}_shot_HE.proj"], cwd=temp, check=True)


if __name__ == "__main__":
    main()
