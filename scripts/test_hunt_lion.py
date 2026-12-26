"""Run after building Moci. Optional --core points to another installation's starsector-core."""
import argparse
import csv
import json
import os
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / "MociShipPack/data"
SOURCES = [ROOT / "src" / s for s in (
    "data/scripts/campaign/bar/Moci_HuntTheLionBarEvent.java",
    "data/scripts/campaign/missionplugin/Moci_HuntTheLionMissionPlugin.java",
    "com/fs/starfarer/api/impl/campaign/rulecmd/Moci_HuntTheLionCommand.java",
    "data/hullmods/ships/limarch/Moci_LionThrone.java",
    "data/campaign/MociRecoverableShipHelper.java",
    "data/campaign/MociRecoverableShipEncounterContext.java",
)]
TESTS = ("TestLionBar", "data.campaign.LionRecoveryRegression")


def read(path):
    return path.read_text(encoding="utf-8-sig")


def check_data(core):
    text = json.loads(read(DATA / "config/Moci_CampaignText/Moci_Campaign_Texts.json"))["Moci_CampaignText"]["hunt_lion"]
    with (DATA / "campaign/rules.csv").open(encoding="utf-8-sig", newline="") as f:
        rules = [r for r in csv.DictReader(f) if r["id"].startswith("MociHuntLion")]
    assert len(rules) == len({r["id"] for r in rules}) == 11
    assert all(None not in r and None not in r.values() for r in rules)
    scripts = "\n".join(r["script"] for r in rules)
    choices = set(re.findall(r":(moci_hunt_lion_\w+):", "\n".join(r["options"] for r in rules)))
    choices.add("moci_hunt_lion_bar_selected")
    handlers = {r["conditions"].split()[-1] for r in rules if r["trigger"] == "DialogOptionSelected"}
    assert choices == handlers, choices ^ handlers
    assert scripts.count("SetStoryOption moci_hunt_lion_courier_deceive 1 ") == 1
    source = "\n".join(map(read, SOURCES))
    keys = set(re.findall(r'"hunt_lion\.(\w+)"', scripts + "\n" + source))
    assert keys <= text.keys(), keys - text.keys()
    assert all(text[k].strip() for k in keys)
    assert not any("Arthur" in v for k, v in text.items() if k.startswith("bar_"))
    with (DATA / "hullmods/hull_mods.csv").open(encoding="utf-8-sig", newline="") as f:
        mods = [r for r in csv.DictReader(f) if r["id"] == "Moci_lion_throne"]
    assert len(mods) == 1 and mods[0]["script"] == "data.hullmods.ships.limarch.Moci_LionThrone"
    for name, count in [("Moci_Limarch_LG_Base", 0), ("Bounty/Moci_Limarch_LG_Special", 5)]:
        raw = read(DATA / "variants" / (name + ".variant"))
        fit = json.loads(re.sub(r",\s*([}\]])", r"\1", raw))
        assert len(fit["sMods"]) == count and set(fit["sMods"]) == set(fit["permaMods"])
        assert "Moci_lion_throne" not in raw
    if core:
        variants = {p.stem for d in [DATA, core / "data"] for p in (d / "variants").rglob("*.variant")}
        ids = set(re.findall(r'"(\w+_(?:Attack|Base|Elite|Special|LionsHeart))"', source))
        assert ids <= variants, ids - variants
        with (core / "data/weapons/weapon_data.csv").open(encoding="utf-8-sig", newline="") as f:
            assert {"gigacannon", "kineticblaster", "dragon"} <= {row["id"] for row in csv.DictReader(f)}
        assert (core / mods[0]["sprite"]).is_file()
        assert (core / "graphics/portraits/portrait36.png").is_file()
    print(f"Checked {len(rules)} rules, {len(keys)} text keys, both Arthur variants and throne registration.", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--core", type=Path, help="Use this engine's API and data instead of lib.")
    args = parser.parse_args()
    core = args.core.resolve() if args.core else None
    check_data(core)
    home = os.environ.get("JAVA_HOME")
    javac = shutil.which(str(Path(home) / "bin/javac") if home else "javac")
    jar = ROOT / "MociShipPack/jars/MociShipPack.jar"
    if not javac or not jar.is_file():
        raise SystemExit("Set JAVA_HOME to JDK 17 and build the workspace JAR first.")
    java = Path(javac).with_name("java.exe" if os.name == "nt" else "java")
    libs = ROOT / "lib"
    engine = core or libs
    mech = ROOT.parent / "MechLib/jars/MechLib.jar"
    if not mech.is_file():
        mech = libs / "MechLib.jar"
    with tempfile.TemporaryDirectory(prefix="moci-lion-") as out:
        # Compile only this quest against the selected engine. Never add a second engine to the classpath.
        assert (engine / "starfarer.api.jar").is_file()
        cp = os.pathsep.join(map(str, [out, engine / "*", jar, mech]))
        tests = [ROOT / "scripts/tests" / (name.split(".")[-1] + ".java") for name in TESTS]
        subprocess.run([javac, "--release", "17", "-proc:none", "-encoding", "UTF-8",
                        "-cp", cp, "-d", out, *SOURCES, *tests], cwd=ROOT, check=True)
        for name in TESTS:
            subprocess.run([java, "-Dfile.encoding=UTF-8", "-Djava.awt.headless=true", "-cp", cp, name],
                           cwd=ROOT, check=True)


if __name__ == "__main__":
    main()
