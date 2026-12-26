# Moci 弹体与尾迹绘制规范

适用于 0.98a 中文包。自绘弹体和手动发射的尾迹统一交给 [Moci_ProjectileVisuals](../src/data/scripts/combat/Moci_ProjectileVisuals.java)。一次战斗只创建一个管理器。引擎绘制的基础弹体、MagicLib 根据 [magicTrail_data.csv](../MociShipPack/data/config/modFiles/magicTrail_data.csv) 自动发射的尾迹继续沿用原有机制。崇高无匹的超分流加农炮和机枪已纳入管理器，两者由 Java 主动投放 MagicLib 光带。

## 1. 先定参照物

同一发弹可以同时使用下面两层。判断时先想一想弹头突然转向或被拦截以后，原来的光还应该留在哪里。

| 效果 | 坐标与寿命 | 例子 |
|---|---|---|
| 随弹体移动 | 每次重画都用当前弹头位置、当前朝向和弹体亮度。命中或离场即结束，射程末端随弹体变暗 | 实体弹壳、光束亮芯、紧贴弹头的辉光、箍住弹身旋转的环、弹身表面的电弧 |
| 留在飞过的路径上 | 生成时复制世界位置、方向、时间和初速度。每段独立计时，弹头离开后仍可在原处扩张、漂移、降温和消退 | 离体激波、抛出的火星、烟、弹道残影、飞过后还在放电的电离区、导弹转弯前留下的尾烟 |

**同一形状也可以属于不同层。** 绕着弹壳转的小环随弹走，沿途脱落的大环保留自己的环心。弹头电弧的两个端点绑在弹上，残留放电的端点用世界坐标。贴身螺旋可跟随当前朝向，路径上的螺旋在采样时就确定相位，不随弹头一起平移。

给新弹体设计外观时，先让正常战斗缩放下的亮芯清楚、方向易辨。靠近弹身的部分尽量窄，离体以后再散开。每发、每股分别保存状态，避免相邻两发连成一根光带。

## 2. 统一入口和寿命

[settings.json](../MociShipPack/data/config/settings.json) 中已有 `moci_combat_bus`。[Moci_CombatBusPlugin](../src/data/scripts/combat/Moci_CombatBusPlugin.java) 接管每场战斗。[Moci_ProjectileVisuals](../src/data/scripts/combat/Moci_ProjectileVisuals.java) 首次登记时写入当前引擎的 `customData`，向 [Moci_CombatBus](../src/data/scripts/combat/Moci_CombatBus.java) 注册一次，并只向引擎挂一个分层绘制插件。无需额外配置管理器。

| 需求 | 接入方法 |
|---|---|
| 随弹重画 | 继承 `Moci_ProjectileVisuals.Effect` 并调用 `attach(engine, shot, effect)`。默认裁剪中心是弹头。按最大外径实现 `getRenderRadius()`，在 `render` 里读取弹体亮度和视口透明度 |
| 沿途留下 MagicLib 段、引擎粒子或其他独立余迹 | 继承 `Moci_ProjectileVisuals.Emitter` 并调用 `attach`。在 `advance` 中投放。发射器本身不占绘制队列。已有段由 MagicLib 或引擎独立收尾 |
| 自绘离体余迹、整批光束或多段复合效果 | 调用 `world(engine, effect)`。单个余迹用副本坐标实现 `center()`，用自己的 `isExpired()` 控制结束。跨多个位置的批绘器自行逐项做视口裁剪，管理器的 `cleanup()` 路径会调用各效果的同名方法 |
| 武器已有短光束批绘器 | 开火时 `observeRay(engine, shot)`。管理器按发射舰维护身份去重的活弹索引。批绘时用 `rays(engine, ship)`，再筛具体武器、弹体和类型。返回值只读，限当前回调使用，不能跨帧保存 |

- 同一效果实例重复登记只生效一次。开火入口仍要防止给同一发、同一层重复构造不同实例。
- 管理器在 `ORDER_VISUAL` 只推进一次，暂停时保留绘制。不要在 `render` 里累计时间、生成粒子或随机重排。新增的余迹当帧能画，下一帧开始计时。效果报错会记录 `[MOCI-PROJECTILE]` 并单独摘除。换场或收尾时释放旧场引用。
- `attach` 会在弹体造成伤害、过期或离场后停止。默认 `Emitter` 遇到 `isFading()` 停止生成新段。需要保持射程末端连续时，可像超分流那样覆写 `stopOnFade()` 返回 `false`，把新段亮度乘以 `shot.getBrightness()`。已发出段保留自己的颜色和计时。
- 特殊投射物有穿透、近炸、延迟坍塌等独立寿命时，使用 `world` 的批绘器或独立效果并明确结束条件。命中结算、武器冷却、AI、收束和伤害保持原有归属。
- 只在战斗线程登记。不要每发弹、每把枪另挂 `engine.addLayeredRenderingPlugin`、全局战斗插件或总线接收者，也不要在每帧遍历全场弹丸寻找自家子弹。

## 3. 开火挂钩

Moci 自有弹体默认把 `onFireEffect` 写在 `.proj`。回调对象由同一弹体规格共享，不能在回调类上保存逐发状态。已有开火逻辑时在原回调里登记，避免覆盖已有行为。只有一部分武器需要效果时，可给这些武器单独的弹体 ID。改不了共享弹体的外部武器，才在已有武器效果中实现 `OnFireEffectPlugin`，按弹体 ID 过滤。

脚本调用 `spawnProjectile` 时，直接登记返回的真实弹丸，不能重复登记透明触发弹。参考 [Moci_FluxShuntOnFireEffect](../src/data/scripts/weapons/misc/Moci_FluxShuntOnFireEffect.java) 的 `onFire` 和 [Moci_ExcelsiorTrails](../src/data/scripts/everyframe/Moci_ExcelsiorTrails.java) 的 `track`。使用 MagicLib 时每发每股申请自己的 ID。纯自绘可以参照 [Moci_ExcelsiorRailFx](../src/data/scripts/everyframe/Moci_ExcelsiorRailFx.java)，先用 `world` 注册余迹，再用 `attach` 登记附着层。附着层退出时只通知余迹停止采样，已有点继续老化。两层均复用本场画笔。

示意写法如下。`Body` 和 `Wake` 是武器自己的效果类，按需选择一层或两层。

```java
@Override
public void onFire(DamagingProjectileAPI shot, WeaponAPI weapon, CombatEngineAPI engine) {
    Moci_ProjectileVisuals.attach(engine, shot, new Body(shot));
    Moci_ProjectileVisuals.attach(engine, shot, new Wake(shot));
}
```

| 已有入口 | 可参考的做法 |
|---|---|
| [麦格农脉冲](../src/xi/arsenal/UnicornMagnumPulseEffect.java)、[Z 步枪](../src/xi/arsenal/ZetaRifleWeaponEffect.java) | 短光束开火登记，按舰批绘贴身光束 |
| [梵格雷](../src/data/scripts/weapons/units/Moci_Vangray_CannonEffect.java)、[咆哮炮](../src/data/scripts/weapons/misc/Moci_Weapon3Effect.java) | 前者电弧绑弹，后者在前后两个采样点之间留下放电 |
| [雷神扭曲](../src/data/scripts/combat/Moci_ProjectileDistortionPlugin.java) | 雷神炮由 `.proj` 登记，CSV 光带仍由 MagicLib 自动发射。[超分流加农炮](excelsior.md) 对 03 至 05 档实弹直接调用 `attachMjolnir`，复用同一随弹波形。旧包的同名全局注册仅用于兼容 |
| [步枪开火环](../src/data/scripts/weapons/animation/Moci_RifleFireRing.java)、[奇点](../src/data/scripts/weapons/render/Moci_SingularityRenderer.java) | 按场复用绘制数据，多处效果独立计时和裁剪 |

## 4. 画法与开销

1. 随弹层以弹头为原点，局部 +X 向前。优先取 `getTailEnd()` 指向 `getLocation()` 的方向，首帧方向不可靠时可用真实枪口方向。后伸长度取期望长度和已飞距离的较小值，出膛时不穿到炮口后面。
2. 路径层按时间或距离采样，帧间位移过大时沿实际经过的线段补点。瞬移和重新发射必须断开。继承发射舰速度或施加横向漂移时保存速度副本。不要在后续帧把历史位置改写成弹丸当前位置。
3. 颜色优先读 `fringeColor`、`coreColor`，尺寸优先读 `length`、`width`。弹芯和光晕可以分层。彩虹、火焰、分档等有自身配色逻辑的效果由对应样式定义。
4. 自绘光带用 `GL_QUAD_STRIP`，光斑可用 `GL_TRIANGLE_FAN`。中心亮、边缘透明。发光用 `GL_SRC_ALPHA, GL_ONE`，不透明弹壳和烟用普通透明混合。避免 `GL_LINES`。自绘前后在 `try/finally` 保存和还原矩阵、纹理、程序及混合状态。
5. 默认随弹层用 `ABOVE_SHIPS_AND_MISSILES_LAYER`，超分流路径层用 `CONTRAILS_LAYER`。多层通过 `getActiveLayers()` 申明，注册时缓存。新增层还须在管理器的 `LAYERS` 声明。原生弹体、引擎光源、MagicLib 和 GraphicsLib 各自执行底层绘制。
6. 热路径复用缓冲。只判断距离时比较平方。随机参数按发或按段生成，电弧按时间间隔重排。慢速重炮、中射速、高射速的自绘顶点数可分别从每发每帧 1500、500、100 以内起评估，最终以同屏实测为准。

## 5. 验收

- [ ] 对照 `.proj`、`.wpn`、自动尾迹 CSV、脚本出生点和原生命中回调，确认每层只有一个发射入口。
- [ ] 用固定镜头和跟弹镜头看出膛、转向、命中、射程末端和余迹消退，检查同屏多发、跨视口和暂停。
- [ ] 关闭、重进战斗检查旧光带、资源和注册表。看 `[MOCI-BUS]` 与 `[MOCI-PROJECTILE]` 日志。
- [ ] 更新工作区中文包 JAR 后运行 `python scripts/test_projectile_visuals.py`。涉及崇高无匹再跑 `python scripts/test_excelsior.py`，实机按实际档位核对弹丸 ID。
- [ ] 新外观先做预览，确认后再进游戏。本地《弹体拖尾样本预览》首组演示五种新效果和锁定框。《弹体拖尾试射》05 号可切换六档。《超分流加农炮六档对照》可看原图和动态近似，实机结果单独核对。
