# 第一人称驾驶

适用于《远行星号》0.98a 和 Java 17。手动驾驶时机体居中、画面跟随航向。准星靠近正前方时可细调，拉向两侧时逐渐达到当前机体的最大转向速度。近战出招可锁定画面方向。战术地图和自动驾驶使用游戏视角。

## 安装和停用

1. 退出游戏，将发布包内的 `mods` 和 `starsector-core` 合并到游戏目录，保留 `mods/MechCore` 文件夹名称。
2. 在 Windows 版游戏根目录的 `vmparams` 中，在 `-classpath` 前添加独立参数 `-javaagent:first-person-loader.jar`。从 Mech Core 0.2 升级时，用它替换原来的 `-javaagent:..\mods\MechCore\jars\mech-camera-agent.jar`。
3. 在启动器勾选「第一人称驾驶」，重启游戏。技术 ID 沿用 `mech_core`，升级会沿用原先的启用设置。

Moci 舰包可独立启动。停用镜头时可在启动器取消勾选，或直接移走 `mods/MechCore`。可选加载器会跳过镜头，Moci 使用原版战斗视角。如需一并移除启动加载器，先从 `vmparams` 移除对应参数，再删除 `starsector-core/first-person-loader.jar`。

## 接入机体

在舰包内创建 `data/config/mech_core/camera.json`。在 `hullmods` 中登记启用镜头的船插，在 `stabilizedTurnHulls` 中登记使用精细转向的舰体，仅在需要把 Shift 留给自身动作时填写 `reservedShiftHulls`。

```json
{
  "hullmods": {"your_camera_hullmod": true},
  "stabilizedTurnHulls": {"your_hull_id": true},
  "reservedShiftHulls": {}
}
```

需要编排近战镜头时，调用 `mechcore.camera.CenteredCamera.updatePose(ship, lockHeading, allowOffset, inAttack)`。锁向保留入招航向，取景偏移上限为视口短边的 14%，进入用时 0.32 秒，回中用时 0.48 秒。动作结束时传入三个 false。自绘世界层的矩形裁剪使用 `chipScissor`。可选接入可参考 Moci 的 `Moci_DrivingView`。

## 构建

使用 JDK 17 和 Python 3，在本目录执行 `python build.py "游戏目录"`。镜头和游戏插件生成在 `jars`，启动加载器生成在 `bootstrap/first-person-loader.jar`，将加载器复制到游戏的 `starsector-core` 后重启。
