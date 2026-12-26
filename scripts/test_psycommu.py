"""Offline checks for the two RX hulls, mega particle cannons and NZ-666 funnels."""
import csv
import json
import os
import re
import shutil
import struct
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MOD = ROOT / "MociShipPack"
DATA = MOD / "data"


def rows(name):
    with (DATA / name).open(encoding="utf-8-sig", newline="") as stream:
        return {r["id"]: r for r in csv.DictReader(stream) if r["id"] and not r["name"].startswith("#")}


def text(path):
    return path.read_text(encoding="utf-8-sig")


def data():
    weapons, ships = rows("weapons/weapon_data.csv"), rows("hulls/ship_data.csv")
    for key, row in weapons.items():
        if key.startswith(("Moci_RX_105_psycho_missile", "Moci_RX_104FF_psycho_missile")):
            assert {"mechlib_funnel", "mechlib_funnel_launcher"} <= {
                tag.strip() for tag in row["tags"].split(",")
            }, key
    for key in ("Moci_NZ_666_funnel_control", "Moci_MSN_04_2_wing_left", "Moci_RX_93_wing",
                "Moci_RX_93_v2_wing_right", "Moci_AMX_004_bitbackpack", "Moci_NZ_333_bit_backpack",
                "Moci_MSN_02_Arm_LinerBit_Control_L", "Moci_NZ_333_LinerBit_Control_R"):
        assert "mechlib_funnel_launcher" in weapons[key]["tags"], key
    for hull, count in (("Moci_RX_105", 44), ("Moci_RX_104FF", 64)):
        spec = json.loads(text(DATA / "hulls" / (hull + ".ship")))
        fit = json.loads(text(DATA / "variants" / (hull + "_Standard.variant")))
        assert spec["hullId"] == fit["hullId"] == hull
        assert fit["variantId"] == hull + "_Standard"
        assert ships[hull]["system id"] == hull + "_minovsky_flight"
        assert hull + "_high_mobility" not in spec["builtInMods"]
        assert spec["builtInMods"].count("advanced_ground_support") == 1
        assert {"moci_panoramic_cockpit", "Moci_MobilitySubsystemHullmod"} <= set(spec["builtInMods"])
        slots = {w["id"]: w for w in spec["weaponSlots"]}
        loadout = spec["builtInWeapons"]
        assert len(slots) == len(spec["weaponSlots"])
        assert set(slots) == set(loadout) | ({"SHIELD_L"} if count == 44 else set())
        for slot, weapon in loadout.items():
            assert "SYSTEM" in {hint.strip() for hint in weapons[weapon]["hints"].split(",")}, weapon
            assert slots[slot]["type"] in {"BUILT_IN", "DECORATIVE"}
            source = text(DATA / "weapons" / (weapon + ".wpn"))
            assert re.search(r'"size"\s*:\s*"?' + slots[slot]["size"] + r'\b', source), slot
        assert loadout["ARSENAL_RIFLE_CHARGE"] == hull + "_rifle_charge"
        assert slots["ARSENAL_RIFLE_CHARGE"]["mount"] == "HIDDEN"
        assert all("ARSENAL_RIFLE_CHARGE" not in g["weapons"] for g in fit["weaponGroups"])
        assert any("ARM_R_SOURCE" in g["weapons"] for g in fit["weaponGroups"])
        assert sum(int(weapons[w]["ammo"]) for w in loadout.values() if "_psycho_missile_" in w) == count
        for group in fit["weaponGroups"]:
            for slot, weapon in group["weapons"].items():
                assert loadout[slot] == weapon
        if count == 44:
            assert fit["modules"] == [{"SHIELD_L": hull + "_SHIELD_L_base"}]
        ids = re.compile(r'"(?:hullId|baseHullId)"\s*:\s*"' + hull + r'"')
        assert not any(ids.search(text(p)) for p in (DATA / "hulls/skins").glob("*.skin"))
        assert sum(bool(ids.search(text(p))) for p in (DATA / "variants").rglob("*.variant")) == 1

    for weapon, attrs in {
        "Moci_RX_105_mega_particle": ("833", "8000", "ENERGY", "1500", "10"),
        "Moci_RX_104FF_mega_particle": ("767", "4700", "ENERGY", "1000", "6.5"),
        "Moci_NZ_666_chest_mega": ("1067", "10000", "HIGH_EXPLOSIVE", "950", "6.5"),
    }.items():
        spec = json.loads(text(DATA / "weapons" / (weapon + ".wpn")))
        assert spec["everyFrameEffect"] == "xi.arsenal.KshatriyaChestCannon"
        assert spec["beamEffect"] == spec["everyFrameEffect"] + "$RayEffect"
        fields = ("range", "damage/second", "type", "energy/second", "burst delay")
        assert tuple(weapons[weapon][k] for k in fields) == attrs
        assert len(spec["hardpointOffsets"]) == len(spec["turretOffsets"]) == 8

    settings = text(DATA / "config/settings.json")
    for axis, height in (("pitch", 256), ("roll", 64)):
        path = "graphics/ships/Mobile_Suit/NZ_666/funnel_" + axis + ".png"
        assert path in settings
        assert struct.unpack(">II", (MOD / path).read_bytes()[16:24]) == (384, height)
    print("RX loadouts, weapon specs, unique variants and atlas sizes passed.")


def main():
    data()
    home = os.environ.get("JAVA_HOME")
    javac = shutil.which(str(Path(home) / "bin/javac") if home else "javac")
    jar = MOD / "jars/MociShipPack.jar"
    if not javac or not jar.is_file():
        raise SystemExit("Set JAVA_HOME to JDK 17 and build the workspace JAR first.")
    tests = ["xi.arsenal.PsycommuCannonRegression", "xi.arsenal.XiRifleRegression",
             "data.scripts.weapons.units.FunnelOrbitRegression",
             "data.scripts.weapons.animation.HSISortieRegression",
             "data.scripts.weapons.wingman.LineBitSortieRegression",
             "data.scripts.weapons.wingman.FunnelDroneSortieRegression",
             "data.shipsystems.scripts.PenelopeRollRegression"]
    with tempfile.TemporaryDirectory(prefix="moci-psycommu-") as out:
        cp = os.pathsep.join(map(str, [out, jar, ROOT.parent / "MechLib/jars/MechLib.jar", ROOT / "lib/*",
                                       ROOT / "lib97/*", ROOT / "Moci的贴膜盾前置/jars/FilmShield.jar"]))
        sources = [ROOT / "scripts/tests" / (test.split(".")[-1] + ".java") for test in tests]
        subprocess.run([javac, "--release", "17", "-proc:none", "-encoding", "UTF-8", "-cp", cp,
                        "-d", out, *sources], cwd=out, check=True)
        java = Path(javac).resolve().with_name("java.exe" if os.name == "nt" else "java")
        for test in tests:
            subprocess.run([java, "-Xverify:none", "-Djava.awt.headless=true", "-cp", cp, test], cwd=out, check=True)


if __name__ == "__main__":
    main()
