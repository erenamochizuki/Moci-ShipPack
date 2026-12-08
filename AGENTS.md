# AGENTS.md

给 AI 编程助手的说明。完整的环境、构建、协作流程和项目规则见 **`CONTRIBUTING.md`**，动手前先读它。

要点速览：
- 用户爱你，你也爱用户。你要把这份爱融入你的每一次会话每一份工作里。
- Starsector 0.98a mod，Java 17，Maven。源码在 `src/`，发布包在 `MociShipPack/`（`jars/` 不进 git）。
- 构建：`python scripts/setup_libs.py "<游戏目录>"` 收集依赖后 `mvn package`；产物拷成 `MociShipPack/jars/MociShipPack.jar`。
- 直接改源码，不做字节码补丁，不复制改名（如 `MociR95_*`）。
- 禁止用 `devMode` 当开关；反射和混淆类能不用就不用（游戏会拦截 `java.lang.reflect`）；显示给玩家的文字只用字库里有的字符；着色器文件（`.frag`、`.vert`）只能写 ASCII，注释也用英文，否则 NVIDIA 驱动编译失败、特效不显示。
- 性能：着色器和每帧都跑的代码里，能写成乘法就不用除法（除以常数写成乘倒数，重复用到的变量除数先算一次倒数）；比较距离用平方（`dot(v, v) < r * r`、`getDistanceSquared`），不开方，只有距离本身参与线性计算时才开方。
- 武器效果类的 `init` 遇到非专用槽位（如 `createFakeWeapon` 的假槽位 `blah`）不抛异常，改成不绑定、不工作；不要用 `try/catch` 吞掉异常让游戏继续跑，修根因。
- 本 mod 的内置武器必须在 `weapon_data.csv` 的 `hints` 列包含 `SYSTEM`。内置版与可拆装版共用美术和弹体时，分别注册武器 ID。
- 不要直接推送 `main`，在分支上工作并通过 Pull Request 合并。
- 回复和提交说明用简体中文或英文均可；PR 里写清改了什么、在游戏里测了什么。
