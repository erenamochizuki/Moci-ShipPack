"""从 Starsector 0.98 游戏目录收集编译依赖，复制到仓库的 lib/ 和 lib97/。

用法（在仓库根目录）:
    python scripts/setup_libs.py "D:/Games/Starsector"

游戏目录里需要已安装并能找到这些前置 mod 的 jar：LazyLib、MagicLib、LunaLib、
GraphicsLib、BoxUtil、Nexerelin、MechLib 1.3.1、独立版 Moci的贴膜盾前置（1.0.0）。
mod 文件夹名不限，按 jar 文件名在 mods/*/jars/ 下查找。
"""
import shutil
import sys
from pathlib import Path

# 游戏本体 starsector-core/ 下的 jar → lib/
CORE = [
    "starfarer.api.jar", "starfarer_obf.jar", "fs.common_obf.jar", "fs.sound_obf.jar",
    "lwjgl.jar", "lwjgl_util.jar", "jinput.jar", "json.jar", "log4j-1.2.9.jar",
    "janino.jar", "commons-compiler.jar", "commons-compiler-jdk.jar",
    "jogg-0.0.7.jar", "jorbis-0.0.15.jar", "xstream-1.4.10.jar",
    "jaxb-api-2.4.0-b180830.0359.jar", "txw2-3.0.2.jar", "webp-imageio-0.1.6.jar",
]
# 前置 mod 的 jar → lib/
MOD_LIB = ["ExerelinCore.jar", "BoxUtilMod.jar", "Graphics.jar", "FilmShield.jar", "MechLib.jar"]
# 前置 mod 的 jar → lib97/
MOD_LIB97 = ["LazyLib.jar", "LazyLib-Kotlin.jar", "LunaLib.jar", "Lunalib-Kotlin.jar",
             "MagicLib.jar", "MagicLib-Kotlin.jar"]


def find_mod_jar(mods: Path, name: str):
    hits = sorted(mods.glob(f"*/jars/{name}"))
    if len(hits) > 1:
        print(f"  注意：找到多个 {name}，使用 {hits[-1]}（按文件夹名排序的最后一个）")
    return hits[-1] if hits else None


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(1)
    game = Path(sys.argv[1])
    core, mods = game / "starsector-core", game / "mods"
    if not (core / "starfarer.api.jar").is_file():
        sys.exit(f"不是 Starsector 游戏目录（找不到 {core / 'starfarer.api.jar'}）")
    repo = Path(__file__).resolve().parent.parent
    lib, lib97 = repo / "lib", repo / "lib97"
    lib.mkdir(exist_ok=True)
    lib97.mkdir(exist_ok=True)

    missing = []
    for name in CORE:
        src = core / name
        if src.is_file():
            shutil.copy2(src, lib / name)
        else:
            missing.append(f"starsector-core/{name}")
    for names, dest in ((MOD_LIB, lib), (MOD_LIB97, lib97)):
        for name in names:
            src = find_mod_jar(mods, name)
            if src:
                shutil.copy2(src, dest / name)
            else:
                missing.append(f"mods/*/jars/{name}")

    print(f"已复制到 {lib} 和 {lib97}")
    if missing:
        print("缺少以下文件，请先安装对应的前置 mod：")
        for m in missing:
            print("  ", m)
        sys.exit(2)
    print("依赖齐全，可以运行：mvn package")


if __name__ == "__main__":
    main()
