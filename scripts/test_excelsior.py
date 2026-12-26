"""Offline Excelsior checks. Requires Pillow, JDK 17, a built Chinese package and the 0.98a API jars."""

import argparse
import colorsys
import csv
import hashlib
import json
import math
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

from PIL import Image, ImageChops

from bake_excelsior_phase import BANKS, bake, box

ROOT = Path(__file__).resolve().parents[1]
MOD = ROOT / "MociShipPack"
DATA = MOD / "data"
HULL = "Moci_excelsior"
SLOTS = ("WS0001", "WS0002", "WS0006", "WS0005")
GUNS = (HULL + "cannon", HULL + "mg")
JAR = MOD / "jars/MociShipPack.jar"


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def read_json(name):
    text = (DATA / name).read_text(encoding="utf-8-sig")
    # The 0.98a trigger projectile files allow a trailing comma before the closing brace.
    return json.loads(re.sub(r",\s*}$", "}", text.strip()))


def entries(name):
    with (DATA / name).open(encoding="utf-8-sig", newline="") as csv_file:
        return [r for r in csv.DictReader(csv_file) if (r["id"] or "").startswith(HULL)
                or name == "hullmods/hull_mods.csv" and r["id"] == "Moci_phasedrive"]


def one_per_id(rows):
    rows = list(rows)
    result = {item["id"]: item for item in rows}
    require(len(result) == len(rows), "Duplicate Excelsior ID")
    return result


def hull_and_weapons():
    hull = read_json("hulls/Moci_excelsior.ship")
    loadout = read_json("variants/Moci_excelsior_Prototype.variant")
    slots = one_per_id(hull["weaponSlots"])
    require(hull["hullId"] == loadout["hullId"] == HULL, "Variant/hull mismatch")
    require(hull["center"] == [56, 56] and hull["width"] == hull["height"] == 112, "Pivot")
    require(hull["builtInWeapons"] == dict(zip(SLOTS, GUNS)), "Gun sides")
    require(all(slots[s]["type"] == "MISSILE" and slots[s]["size"] == "SMALL"
                and slots[s]["mount"] == "HIDDEN" for s in SLOTS[2:]), "Two internal missile racks")
    equipped = {s: w for g in loadout["weaponGroups"] for s, w in g["weapons"].items()}
    require(equipped == dict(zip(SLOTS, (*GUNS, "amsrm", "amsrm"))), "Loadout")
    systems = one_per_id(entries("hullmods/hull_mods.csv"))
    require(HULL + "_maneuvers" in hull["builtInMods"], "Missing flight controller")
    weapons = one_per_id(entries("weapons/weapon_data.csv"))
    lights = one_per_id(entries("lights/Moci_light_data.csv"))
    types = {systems[HULL + "_maneuvers"]["script"]}
    ship = one_per_id(entries("hulls/ship_data.csv"))[HULL]
    require(ship["defense id"] == HULL + "phase" and ship["system id"] == "Moci_phaseshuntdrive",
            "Independent shunt and phase controls")
    require(not any("ifield" in item.lower() for item in hull["builtInMods"] + loadout["hullMods"]),
            "Do not intercept the beam converter")
    require(float(ship["phase cost"]) == 0 and float(ship["phase upkeep"]) < 0, "Native fuel-consuming cloak")
    fuel = read_json("shipsystems/Moci_excelsiorphase.system")
    require(0 < fuel["mociStopFlux"] < fuel["mociStartFlux"], "Invalid phase thresholds")
    cloak = one_per_id(entries("shipsystems/ship_systems.csv"))[ship["defense id"]]
    require(cloak["hardFlux"].upper() == "TRUE" and cloak["noHardDissipation"].upper() == "TRUE",
            "Phase endurance expects native hard flux upkeep")
    require(all(float(cloak[key] or 0) == 0 for key in ("flux/second", "f/s (base rate)", "f/s (base cap)",
                                                     "flux/use", "f/u (base rate)", "f/u (base cap)")),
            "Only ship_data.csv defines the native phase costs")
    for key in ["defense id", "system id"]:
        src = (DATA / "shipsystems" / (ship[key] + ".system")).read_text(encoding="utf-8-sig")
        require(re.search(r'"aiType"\s*:\s*"CUSTOM"', src), key + " must not default to vanilla AI")
        classes = dict(re.findall(r'"(aiScript|statsScript)"\s*:\s*"([.\w]+)"', src))
        require(classes["aiScript"] == "data.shipsystems.scripts.ai.Moci_PhaseShuntDriveAI",
                "Single pilot for both drives")
        types.update([classes["statsScript"], classes["aiScript"]])
    for j, name in enumerate(GUNS):
        prev = [0] * 4
        hues = []
        costs = []
        for suffix in ("", "_0", "_4", "_12", "_24", "_40", "_60"):
            wid = name + suffix
            row = weapons[wid]
            spec = read_json(f"weapons/{wid}.wpn")
            pid = name + "_shot" + suffix
            bullet = read_json(f"weapons/proj/{pid}.proj")
            require(wid == spec["id"] and pid == spec["projectileSpecId"] == bullet["id"], wid)
            hints = {hint.strip() for hint in row["hints"].split(",")}
            require("SYSTEM" in hints, wid + " hints")
            if j:
                require({"PD", "PD_ALSO"} <= hints, wid + " point defense")
            cost = float(row["energy/shot"])
            require(math.isfinite(cost) and cost >= 0 and not float(row["energy/second"] or 0), wid + " shot cost")
            require((MOD / spec["hardpointSprite"]).is_file(), wid + " sprite")
            if not suffix:
                require(cost == 0, wid + " trigger must never generate flux or block fire near capacity")
                require(row["customPrimary"].count("{%s}") == 3 and "消耗" in row["customPrimary"],
                        wid + " damage, cost and range highlights")
                require(("护盾" if j else "电弧") in row["customAncillary"], wid + " special effect")
                require(bullet["collisionClass"] == "NONE", pid + " trigger")
                require(spec["everyFrameEffect"] != bullet["onFireEffect"], "Duplicate firing callback")
                types.update([spec["everyFrameEffect"], bullet["onFireEffect"]])
                continue
            costs.append(cost)
            require("onFireEffect" not in bullet and "everyFrameEffect" not in spec, pid + " recursion")
            require(pid in lights and bullet["collisionClass"] == "RAY", pid + " visual/physical data")
            rgb = bullet["fringeColor"][:3]
            require(rgb == bullet["glowColor"][:3], pid + " bloom color")
            require(all(json.loads(lights[pid][key]) == rgb for key in ("color", "hit color", "flash color")),
                    pid + " projectile, muzzle and impact lights")
            hue, saturation, _ = colorsys.rgb_to_hsv(*(v / 255 for v in rgb))
            if j == 0:
                require(rgb[1] == (154, 132, 119, 114, 111, 62)[len(hues)], pid + " rail green")
            else:
                require(saturation > .60, pid + " washed out")
            if j == 0 and suffix == "_60":
                require(rgb == [255, 62, 95] and bullet["coreColor"] == [255, 203, 212, 255], "Rose rail palette")
            hues.append(hue * 360)
            types.add(bullet["onHitEffect"])
            values = [int(row[k]) for k in ("range", "proj speed", "damage/shot", "emp")]
            require(all(a < b for a, b in zip(prev, values)), pid + " non-increasing band")
            if j == 0:
                require(values[1] == 1000 + 120 * (len(hues) - 1), pid + " rail fallback speed")
                expected = round(48 + 352 * (len(hues) - 1) / 5)
                require(values[2] == expected, pid + " rounded linear cannon damage")
            prev = values
        if j == 0:
            require(200 < hues[0] < 220 and 260 < hues[4] < 280 and 336 < hues[-1] < 353 and
                    all(a < b for a, b in zip(hues, hues[1:])), "Rail must progress blue to violet then rose")
        else:
            require(46 < hues[0] < 60 and 0 <= hues[-1] < 6 and
                    all(a > b for a, b in zip(hues, hues[1:])), "Rotary must progress yellow to red")
        require(prev[2] == int(weapons[name]["damage/shot"]), name + " max damage")
        require(len(costs) == 6 and costs[0] == 0 and max(costs) > 0, name + " free base and charged tiers")
        require(float(weapons[name]["chargedown"]) == (.5, .085)[j], name + " cadence")
    with zipfile.ZipFile(JAR) as archive:
        for name in types:
            key = name.replace(".", "/") + ".class"
            packed = archive.read(key)
            require(packed == (ROOT / "target/classes" / key).read_bytes(), name + " stale build")
            require(int.from_bytes(packed[6:8], "big") == 61, name + " JDK")
    return hull


def polygon(points, radius):
    path = list(zip(points[::2], points[1::2]))
    require(len(set(path)) == len(path) >= 3, "Degenerate bounds")
    edges = list(zip(path, path[1:] + path[:1]))
    require(all(x*x + y*y <= radius*radius for x, y in path), "Bounds exceed collision circle")
    require(sum(a[0]*b[1] - b[0]*a[1] for a, b in edges) > 0, "Bounds winding")

    def orient(a, b, c):
        return (b[0]-a[0]) * (c[1]-a[1]) - (b[1]-a[1]) * (c[0]-a[0])

    for i, (a, b) in enumerate(edges):
        for c, d in edges[i+1:]:
            require(not (orient(a, b, c)*orient(a, b, d) < 0 and
                         orient(c, d, a)*orient(c, d, b) < 0), "Self-intersection")


def images(hull, source):
    meta = read_json("config/Moci_Excelsior.json")
    maps = one_per_id(r for r in entries("lights/Moci_texture_data.csv") if r["map"] == "normal")
    root = MOD / "graphics/ships/excelsior"
    sprite = Image.open(root / "shunt_reticle.png").convert("RGBA")
    red, green, blue, _ = sprite.getpixel((32, 8))
    require(blue > red > green, "Violet sight")
    reticle = sprite.getchannel("A")
    require(reticle.size == (64, 64) and not reticle.crop((25, 25, 39, 39)).getbbox(), "Clear center")
    require(all(reticle.getpixel(p) > 200 for p in ((32, 8), (8, 32), (56, 32), (32, 56))), "Four arms")
    require(len(maps) == 123 and meta["roll"][0] == meta["cobra"][0], "Shared idle pose")
    require(meta["roll"][0]["bounds"] == hull["bounds"], "Idle shape mismatch")
    for clip, folder, count in (("roll", "Barrel", 48), ("cobra", "Cobra", 60), ("pitch", None, 16)):
        sheet = Image.open(root / (clip + ".png")).convert("RGBA")
        glow = Image.open(root / (clip + "_glow.png")).convert("RGBA")
        grid = 4 if clip == "pitch" else 8
        require(sheet.size == glow.size == (128 * grid, 128 * grid) and len(meta[clip]) == count, clip)
        for i, row in enumerate(meta[clip]):
            name = HULL if not i and clip != "pitch" else f"{HULL}_{clip}{i}"
            normal = Image.open(MOD / maps[name]["path"]).convert("RGBA")
            x, y = i % grid * 128 + 8, (grid - 1 - i // grid) * 128 + 8
            box = (x, y, x+112, y+112)
            color = sheet.crop(box)
            alpha = color.getchannel("A")
            mask = glow.crop(box).getchannel("A")
            require(normal.size == color.size and normal.getchannel("A") == alpha, name + " normal")
            require(mask.getbbox() and not ImageChops.subtract(mask, alpha).getbbox(), name + " lamp")
            if name == HULL:
                require(color == Image.open(MOD / hull["spriteName"]).convert("RGBA"), "Idle pixels")
            if source and folder:
                def original(layer):
                    return Image.open(source / folder / layer / f"{i:03d}.png").convert("RGBA").transpose(
                        Image.Transpose.ROTATE_270)
                require(original("color") == color and original("glow").getchannel("A") == mask, name)
                red, green, blue, _ = original("normal").split()
                expected = Image.merge("RGBA", (ImageChops.invert(green), red, blue, alpha))
                require(all(not ImageChops.multiply(diff, alpha).getbbox()
                            for diff in ImageChops.difference(expected, normal).split()), name + " normal axes")
            require(len(row["ports"]) == 8 and len(row["jets"]) == 6, name + " hardpoints")
            require(all(math.isfinite(v) and abs(v) < 52 for v in row["ports"] + row["jets"]), name)
            if clip != "roll" or i >= 24:
                polygon(row["bounds"], hull["collisionRadius"])
            if clip == "roll":
                a = math.radians(i * 7.5)
                require(abs(row["cosRoll"] - math.cos(a)) < .00001 and row["cosPitch"] == 1, name)
                for j in (4, 6):
                    projected = (21 if j == 4 else -21) * math.cos(a) + 3.4 * math.sin(a)
                    require(abs(row["ports"][j+1]-projected) < .006, name + " missile projection")
        if clip == "roll":
            require(meta[clip][0]["ports"][1] > 0 > meta[clip][24]["ports"][1], "Inverted rail")
            require(meta[clip][0]["ports"][3] < 0 < meta[clip][24]["ports"][3], "Inverted rotary")
    pitch = meta["pitch"]
    # Transform the reversed local axes back to the initial heading to check the full loop.
    projected = [r["cosPitch"] for r in meta["cobra"][:17]] + [-r["cosPitch"] for r in pitch]
    # The first two Cobra samples both round to 1.00000 in the original five-place table.
    require(all(a > b for a, b in zip(projected[1:], projected[2:])), "Continuous pitch")
    require(abs(projected[16]) < .001 and projected[-1] < -.999, "Half-loop")
    require(all(r["cosRoll"] == -1 and r["cosPitch"] > 0 for r in pitch), "Reversed local axes")
    for key in ("ports", "jets"):
        require(all(abs(a + b) < 8 for a, b in zip(meta["cobra"][16][key], pitch[0][key])),
                key + " jump at vertical")
        require(all(abs(a - b) < .25 for a, b in zip(pitch[-1][key], meta["roll"][24][key])),
                key + " jump at roll entry")


def phase_glow():
    cloak = read_json("shipsystems/Moci_excelsiorphase.system")
    require("phaseHighlight" not in cloak and "phaseDiffuse" not in cloak, "Static cloak overlay")
    folder = MOD / "graphics/ships/excelsior"
    atlas = Image.open(folder / "phase.png").convert("RGBA")
    require(atlas.size == (1024, 1024) and atlas.tobytes() == bake(folder).tobytes(),
            "Stale phase atlas: run scripts/bake_excelsior_phase.py")
    colors = Image.open(folder / "roll.png").convert("RGBA")
    seen = set()
    for row, frame in enumerate(BANKS):
        hull = colors.crop(box(frame % 8, frame // 8)).getchannel("A")
        for column in range(8):
            cell = atlas.crop(box(column, row))
            seen.add(hashlib.sha256(cell.tobytes()).digest())
            glow = cell.getchannel("A")
            require(glow.getbbox() and not ImageChops.subtract(hull, glow.point(lambda v: 255 if v else 0)).getbbox(),
                    f"Phase silhouette {frame}/{column}")
    require(len(seen) == 40, "Expected five banks with eight distinct phase frames each")


def rail_flash():
    """48 poses × 5 discharge samples. Two edge-on poses hide the luminous rail."""
    folder = MOD / "graphics/ships/excelsior"
    sheet = Image.open(folder / "rail_flash.png").getchannel("A")
    hull = Image.open(folder / "roll.png").getchannel("A")
    require(sheet.size == (1024, 1024), "Rail atlas")
    for frame in range(48):
        body = hull.crop(box(frame % 8, frame // 8)).crop((26, 10, 86, 70))
        samples = set()
        centers = []
        for key in range(5):
            x = frame % 16 * 64 + 2
            y = (15 - frame // 16 * 5 - key) * 64 + 2
            tile = sheet.crop((x, y, x+60, y+60))
            require(not ImageChops.subtract(tile, body).getbbox(), "Rail outside hull")
            if frame in (36, 37):
                require(tile.getbbox() is None, "Occluded rail shining through hull")
                continue
            require(tile.getbbox() is not None, f"Missing rail {frame}/{key}")
            samples.add(tile.tobytes())
            if frame in BANKS:
                require(tile.getbbox()[2] <= 25, "Rail crossed into cockpit or rotary")
                data = tile.tobytes()
                centers.append(sum(i // 60 * a for i, a in enumerate(data)) / sum(data))
        if frame not in (36, 37):
            require(len(samples) == 5, f"Repeated discharge frames for roll {frame}")
        require(all(a > b for a, b in zip(centers, centers[1:])), "Rail pulse must travel forward")


def sounds():
    text = (DATA / "config/sounds.json").read_text(encoding="utf-8-sig")
    ids = re.findall(r'"(moci_(?:sys|fx|wpn)_excelsior_\w+)"\s*:\s*(\[[^\]]+\])', text)
    expected = {"moci_sys_excelsior_roll": 1, "moci_sys_excelsior_turn": 1,
                "moci_sys_excelsior_shunt": 3, "moci_sys_excelsior_capture": 3, "moci_sys_excelsior_surge": 3}
    system = (DATA / "shipsystems/Moci_phaseshuntdrive.system").read_text(encoding="utf-8-sig")
    require(re.search(r'"useSound"\s*:\s*"moci_sys_excelsior_shunt"', system), "Shunt startup cue")
    for suffix in (0, 4, 12, 24, 40, 60):
        for group, count in (("wpn_excelsior_rail", 2), ("wpn_excelsior_rotary", 3),
                             ("fx_excelsior_impact", 2), ("fx_excelsior_shield", 2)):
            expected[f"moci_{group}_{suffix}"] = count
    require(len(ids) == len(expected) and set(dict(ids)) == set(expected), "Sound sets")
    files, hashes = set(), set()
    for name, body in ids:
        require(len(json.loads(body)) == expected[name], "Variation count " + name)
        for item in json.loads(body):
            f = MOD / item["file"]
            raw = f.read_bytes()
            head = raw.index(b"\x01vorbis")
            require(raw.startswith(b"OggS") and raw[head+11] == 1, name + " must be mono Vorbis")
            require(int.from_bytes(raw[head+12:head+16], "little") == 44100, name + " rate")
            files.add(f)
            hashes.add(hashlib.sha256(raw).digest())
    require(len(files) == len(hashes) == sum(expected.values()), "Missing or duplicated samples")
    require(files == set((MOD / "sounds/moci/effects/excelsior").glob("*.ogg")), "Unused Excelsior sounds")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--lib", type=Path, default=ROOT / "lib")
    parser.add_argument("--source", type=Path, help="Optional original Kestrel-Final directory")
    args = parser.parse_args()
    images(hull_and_weapons(), args.source)
    phase_glow()
    rail_flash()
    sounds()
    print("Excelsior data: 124 poses, 123 normal maps, 40 phase frames, 48 x 5 rail cells, "
          "2 emitters, 12 rounds, legacy reticle asset and 65 sounds passed")
    home = os.environ.get("JAVA_HOME")
    compiler = shutil.which(str(Path(home) / "bin/javac") if home else "javac")
    if not compiler:
        raise SystemExit("Set JAVA_HOME to JDK 17")
    java = Path(compiler).resolve().with_name("java.exe" if os.name == "nt" else "java")
    with tempfile.TemporaryDirectory(prefix="excelsior-") as tmp:
        cp = os.pathsep.join(map(str, (tmp, JAR, args.lib.resolve() / "*")))
        subprocess.run([compiler, "--release", "17", "-proc:none", "-encoding", "UTF-8", "-cp", cp,
                        "-d", tmp, ROOT / "scripts/tests/ExcelsiorRegression.java",
                        ROOT / "scripts/tests/RiptideRegression.java",
                        DATA / "missions/Moci_Riptide/MissionDefinition.java"], check=True)
        subprocess.run([java, "-Djava.awt.headless=true", "-cp", cp, "data.missions.excelsior.RiptideRegression"],
                       cwd=tmp, check=True)
        mods = one_per_id(entries("hullmods/hull_mods.csv"))
        subprocess.run([java, "-Djava.awt.headless=true", "-cp", cp,
                        "data.subsystems.excelsior.ExcelsiorRegression", DATA / "config/Moci_Excelsior.json",
                        mods[HULL + "_maneuvers"]["desc"], mods[HULL + "reactor"]["desc"],
                        mods["Moci_phasedrive"]["desc"]],
                       cwd=tmp, check=True)


if __name__ == "__main__":
    main()
