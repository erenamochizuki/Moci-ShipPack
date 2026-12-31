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
    actions = json.loads(text(DATA / "config/mechlib/moci_shippack.json"))["weaponActions"]
    nz_slots = actions["Moci_NZ_666"]["slots"]
    for side in ("L", "R"):
        for slot in (f"SABER_{side}", f"ARM_{side}_SOURCE"):
            assert nz_slots[slot]["groups"] == [f"ARM_{side}"], slot
    def action_tags(wid):
        row = weapons[wid]
        tags = {tag.strip() for tag in row["tags"].split(",") if tag.strip().startswith("Mech_WP_")}
        assert "SYSTEM" in row["hints"] and sum(t.startswith("Mech_WP_COOP_") for t in tags) <= 1, wid
        return tags
    both = {"Mech_WP_GROUP_ARM_L", "Mech_WP_GROUP_ARM_R", "Mech_WP_GROUP_BODY"}
    assert action_tags("Moci_NZ_666_beam_saber") == {"Mech_WP_COOP_NZ_SABER"}
    assert action_tags("Moci_RX_105_beam_saber") == {"Mech_WP_GROUP_ARM_L"}
    for wid in ("Moci_RX_105_mega_particle", "Moci_NZ_666_chest_mega"):
        assert action_tags(wid) == both
    for wid in ("Moci_RX_105_beam_rifle", "Moci_RX_105_rifle_charge"):
        assert action_tags(wid) == {"Mech_WP_COOP_XI_RIFLE", "Mech_WP_GROUP_ARM_R"}
    for suffix in ("", "_5", "_6"):
        assert action_tags("Moci_RX_105_psycho_missile" + suffix) == both | {"Mech_WP_COOP_XI_MISSILE"}
    pulse = weapons["Moci_RX_105_beam_rifle"]
    beam = weapons["Moci_RX_105_rifle_charge"]
    assert (pulse["type"], pulse["damage/shot"]) == ("KINETIC", "400")
    assert tuple(float(pulse[k]) for k in ("chargeup", "chargedown", "burst size", "burst delay")) == (0, .75, 1, 0)
    assert {"restricted", "NO_RECOIL"} <= {tag.strip() for tag in pulse["tags"].split(",")}
    assert (beam["type"], beam["damage/second"]) == ("HIGH_EXPLOSIVE", "2200")
    for rifle in (pulse, beam):
        assert "硬幅能" in rifle["customAncillary"]
    with (DATA / "strings/descriptions.csv").open(encoding="utf-8-sig", newline="") as stream:
        descriptions = {r["id"]: r["text1"] for r in csv.DictReader(stream) if r["type"] == "WEAPON"}
    for sword in ("Moci_RX_105_beam_saber", "Moci_NZ_666_beam_saber"):
        assert weapons[sword]["name"] == "光束军刀"
        assert not weapons[sword]["customAncillary"]
        assert descriptions[sword] == descriptions["Moci_RGM_89_arm_left_gun_Sabre"]
    assert pulse["ammo"] == beam["ammo"] == "36"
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
            assert sum("Mech_WP_COOP_XI_MISSILE" in weapons[v]["tags"] for v in loadout.values()) == 8
            # Both pieces of each shoulder sit in front of the sword arm. The renderer samples
            # their live sprites separately, so a missing base would punch a hole in the mask.
            for side, name in (("L", "left"), ("R", "right")):
                upper, base = "SHOULDER_" + side, "SHOULDER_" + side + "_UNDER"
                assert loadout[upper] == hull + "_shoulder_" + name
                assert loadout[base] == loadout[upper] + "_under"
                assert slots["ARM_" + side]["renderOrderMod"] < slots[base]["renderOrderMod"] < slots[upper]["renderOrderMod"]
                for key in (upper, base):
                    wpn = text(DATA / "weapons" / (loadout[key] + ".wpn"))
                    texture = re.search(r'"turretSprite"\s*:\s*"([^"]+)"', wpn)[1]
                    assert (MOD / texture).is_file(), texture
            assert fit["modules"] == [{"SHIELD_L": hull + "_SHIELD_L_base"}]
            saber = "Moci_RX_105_beam_saber"
            assert "SABER_R" not in slots
            assert [slot for slot, weapon in loadout.items() if weapon == saber] == ["SABER_L"]
            assert slots["SABER_L"]["mount"] == "TURRET" and slots["SABER_L"]["locations"][1] > 0
            assert slots["ARM_R_SOURCE"]["locations"][1] < 0
            assert loadout["ARM_R_SOURCE"] == "Moci_RX_105_beam_rifle"
            sword_groups = [g for g in fit["weaponGroups"] if "SABER_L" in g["weapons"]]
            assert sword_groups == [{"autofire": False, "mode": "LINKED", "weapons": {"SABER_L": saber}}]
            assert weapons[saber]["range"] == "170"
            blade = json.loads(text(DATA / "weapons" / (saber + ".wpn")))
            assert blade["everyFrameEffect"] == "xi.arsenal.XiSaber"
            assert blade["collisionClass"] == blade["collisionClassByFighter"] == "NONE"
            assert blade["width"] == 0
        else:
            assert "Moci_RX_105_beam_saber" not in loadout.values()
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

    sounds = text(DATA / "config/sounds.json")
    for sound in ("moci_wpn_beam_sabre", "moci_wpn_beam_sabre_hit"):
        entry = re.search(r'"' + sound + r'"\s*:\s*\[([^\]]+)\]', sounds)
        assert entry, sound
        files = re.findall(r'"file"\s*:\s*"([^"]+)"', entry[1])
        assert files, sound
        for path in set(files):
            with (MOD / path).open("rb") as stream:
                assert stream.read(4) == b"OggS", path

    settings = text(DATA / "config/settings.json")
    blade_path = "graphics/ships/Mobile_Suit/RX_105/arms/RX_105_saber_blade.png"
    assert f'"moci_rx105_saber_blade":"{blade_path}"' in settings
    assert (MOD / blade_path).read_bytes().startswith(b"\x89PNG\r\n\x1a\n")
    for side in ("left", "right"):
        for part in ("forearm", "wrist", "saber"):
            suffix = f"arm_{side}_{part}"
            path = f"graphics/ships/Mobile_Suit/RX_105/arms/RX_105_{suffix}.png"
            assert f'"moci_rx105_{suffix}":"{path}"' in settings
            assert struct.unpack(">II", (MOD / path).read_bytes()[16:24]) == (102, 360)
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
             "xi.arsenal.XiSalvoHandoffRegression",
             "xi.arsenal.XiSaberRegression", "xi.arsenal.KshatriyaComboRegression",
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
            subprocess.run([java, "-Xverify:none", "-ea:xi.arsenal.XiSaberRegression",
                            "-Djava.awt.headless=true", "-cp", cp, test], cwd=out, check=True)


if __name__ == "__main__":
    main()
