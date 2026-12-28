# 崇高无匹（Moci_excelsior）开发与调参

[舰体](../MociShipPack/data/hulls/Moci_excelsior.ship) · [分流原型](../MociShipPack/data/variants/Moci_excelsior_Prototype.variant) · [武器表](../MociShipPack/data/weapons/weapon_data.csv) · [舰船表](../MociShipPack/data/hulls/ship_data.csv)

## 加农炮与分流标记

弹芯使用原生弹体，附加画面经 [Moci_ExcelsiorTrails](../src/data/scripts/everyframe/Moci_ExcelsiorTrails.java) 登记到 [Moci_ProjectileVisuals](../src/data/scripts/combat/Moci_ProjectileVisuals.java)。00 档与机枪保留原有 MagicLib 光带。01 至 05 档见 [Moci_ExcelsiorRailFx](../src/data/scripts/everyframe/Moci_ExcelsiorRailFx.java)，弹体退场后由世界坐标采样点继续绘制余迹。

| 档位 | 随弹 | 路径余迹 | 主迹长度（游戏单位） | 雷神扭曲 |
|---|---|---|---:|---:|
| 00 针弹 | 原生弹芯 | MagicLib 细光带 | 173.6 | 无 |
| 01 双脉冲 | 两处短闪 | 窄曳光 | 241.28 | 无 |
| 02 雷神螺旋 | 保留双闪 | 四股光带向外展开，间有短电弧 | 308.96 | 无 |
| 03 火焰彗星 | 蓝紫色热焰 | 八股火舌和独立漂移的火星 | 376.64 | 50% |
| 04 雷枪 | 紫色十字星芒 | 带分叉的闪电 | 444.32 | 75% |
| 05 光束麦格农 | 玫红光核、三股贴身电弧 | 缠绕放电，沿途留下原地扩张的激波环 | 512 | 100% |

[Moci_ExcelsiorBand](../src/data/scripts/weapons/misc/Moci_ExcelsiorBand.java) 的 `cannonTrailLife` 以原 01、05 档的主迹长度为两端，按距离等分，开火时用弹速换算采样点寿命。表中长度指直线匀速飞行时，最新点到即将完全淡出的最早点的距离。03 的火星最多留到主迹的 1.09 倍，约 411 单位，05 的激波环最远仍是 672 单位。

03 至 05 档的 `cannonDistortionScale` 以 GraphicsLib 对 `mjolnir_shot` 的 `WaveDistortion` 为基准。[attachMjolnir](../src/data/scripts/combat/Moci_ProjectileDistortionPlugin.java) 固定尺寸 50 和 `flip(true)`，强度依次为 2.5、3.75、5。波心随实弹移动，命中或开始淡出后停在末次位置，用 0.2 秒消散。机枪和 00 至 02 档加农炮不挂飞行波。枪口与命中波纹另行处理。

05 档加农炮的颜色要同时核对枚举、`Moci_excelsiorcannon_shot_60.proj` 和 `Moci_light_data.csv`。机枪使用独立配色。分流锁定框属于玩家 HUD，由 [Moci_ExcelsiorLights](../src/data/subsystems/excelsior/Moci_ExcelsiorLights.java) 按目标记录入场时间，四角在 0.28 秒内收拢，内环持续旋转。资格、范围和尺寸沿用原来的 `shuntTargets`、`range` 和 `indicatorPixels`。

## 改伤害和消耗

在 `weapon_data.csv` 搜索 `Moci_excelsiorcannon_`（左侧加农炮）或 `Moci_excelsiormg_`（右侧机枪）。每个后缀是一把用于生成实际弹丸的武器。**改对应行的 `damage/shot` 和 `energy/shot` 即可；后者填正数，表示每发从现有幅能中扣除多少点。** 二者独立，改伤害不会意外改变续航。

| 发射前幅能 | 后缀 | 加农炮伤害 / 消耗 | 机枪伤害 / 消耗 |
| ---: | --- | ---: | ---: |
| 0 | `_0` | 48 / 0 | 8 / 0 |
| 400 | `_4` | 118 / 26 | 13 / 2.5 |
| 1200 | `_12` | 189 / 52 | 19 / 5.5 |
| 2400 | `_24` | 259 / 78 | 25 / 8.5 |
| 4000 | `_40` | 330 / 104 | 32 / 12 |
| 6000 | `_60` | 400 / 130 | 38 / 15 |

上表为默认值，运行时以武器表为准。档位由每一发的发射前幅能决定，两门炮会各自结算。无后缀的两行对应实体挂点，不是第一档；它们的 `energy/shot` 要保持 **0**。否则原生开火先产生幅能，可能抬高档位，甚至在接近容量上限时卡枪。原生提示里的“不会产生幅能”指的就是这一层。实际消耗区间显示在下方的高亮行。

1. [开火与命中回调](../src/data/scripts/weapons/misc/Moci_FluxShuntOnFireEffect.java) 的 `OnFireEffectPlugin.onFire` 移除无碰撞触发弹，按档调用 `CombatEngineAPI.spawnProjectile`。成功生成实弹后才调用一次 `FluxTrackerAPI.decreaseFlux`。实弹没有递归开火回调。
2. [档位](../src/data/scripts/weapons/misc/Moci_ExcelsiorBand.java) 的 `spec` 读取 `ProjectileWeaponSpecAPI`；结算与火控共用 `getEnergyPerShot()`。机枪的 `DamageDealtModifier` 只给本舰六种机枪实弹的护盾命中加伤。加农炮的 `OnHitEffectPlugin` 只对未被盾挡下的舰体命中判定离子电弧。特效颜色、对盾加值和电弧概率在档位类里。
3. [瞄具](../src/data/scripts/weapons/misc/Moci_ExcelsiorSight.java) 的 `EveryFrameWeaponEffectPlugin` 只在换档时用 `ensureClonedSpec()` 更新这门炮的射程、弹速。装配说明的伤害、消耗和射程取六档中各自的最小值、最大值，在 `onApplicationLoad` 从各档规格生成。修改 CSV 后重启游戏。原生固定伤害、射程等栏仍来自无后缀行，改上限时可同步修改相应展示值。保留机枪主行、六个弹种的 `SYSTEM, PD_ALSO, PD`。

## 哪一层负责什么

| 入口 | 作用范围 | 行为 |
| --- | --- | --- |
| [Moci_bounty_plugin](../src/data/scripts/Moci_bounty_plugin.java) 的 `pickWeaponAutofireAI` | 每门机枪 | 只给内置 `WS0002` 的 `Moci_excelsiormg` 返回 [AutofireAIPlugin](../src/data/subsystems/excelsior/Moci_ExcelsiorRotaryAI.java)。选目标、计算提前量、检测友舰挡线、判断拦截。不开自动射击不接管玩家扳机。 |
| [协同火控](../src/data/subsystems/excelsior/Moci_ExcelsiorFireControl.java) | 每艘船 | 按护盾覆盖、迎弹面装甲格、剩余结构、加农炮冷却、相位续航决定机枪是否停火。加农炮仍使用原生瞄准，只在自动驾驶时通过 `setForceNoFireOneFrame` 短暂让枪。导弹由原武器 AI 决策。 |
| [分流](../MociShipPack/data/shipsystems/Moci_phaseshuntdrive.system) 与 [相位](../MociShipPack/data/shipsystems/Moci_excelsiorphase.system) 的 `aiScript` | 每艘船 | 两个 `CUSTOM` 入口都用 [ShipSystemAIScript](../src/data/shipsystems/scripts/ai/Moci_PhaseShuntDriveAI.java) 转给 [Tactics](../src/data/subsystems/excelsior/Moci_ExcelsiorTactics.java)，按战斗时间去重。通过 `ShipwideAIFlags`、`giveCommand`、`blockCommandForOneFrame`、`useSystem` 协调切入、防守和吸收。 |
| [穿舰转向](../src/data/subsystems/excelsior/Moci_ExcelsiorTransit.java) | 只在相位穿舰时 | 日常保留原舰船 AI。穿越时用 `ShipAIPlugin` 临时代理，避免原生避碰阻止穿舰。结束后恢复保存的实例，手动接管优先。 |
| [矢量机动组件](../src/data/subsystems/excelsior/Moci_ExcelsiorManeuvers.java) | 每艘船 | 战场视野半径固定增加 2000 点，沿用原版高精度传感器的战场视野属性，不影响战役探测。`BaseHullMod.applyEffectsAfterShipCreation` 注册两个 MagicLib 子系统，`shouldActivateAI` 读取同一套战术判断。桶滚临时切到 `CollisionClass.NONE`；响尾蛇禁火、以起始朝向为基准掉头。 |
| [实验性反应堆](../src/data/hullmods/Moci_ExcelsiorReactor.java) | 每艘船 | 非相位时，舰载 `DamageTakenModifier` 只在无盾舰体被光束直击时补充硬幅能，达到 99% 停止。[分流脚本](../src/data/shipsystems/scripts/phase/Moci_PhaseShuntDriveStats.java) 使用局部空间查询吸收弹丸。分流也能产生硬幅能。进入相位不要求先有硬幅能。 |

相位中，反应堆与 [I 力场](../src/data/hullmods/mobilesuit/Moci_IField.java) 共用光束求交。沿敌方光束查找最先命中的有效舰体，用精确轮廓截断。相位吸收将光束基础秒伤乘伤害倍率、亮度和战场帧时长，按 100% 转化为软幅能。正常相位消耗和自然耗散仍单独结算。满幅能仍会截断，溢出能量消散。反应堆不消耗 I 力场能量，也不显示额外能量条。[双弧汇流](../src/data/subsystems/excelsior/Moci_PhaseIntake.java) 由舰体灯光层绘制，最多同时显示六个接触点。更多光束照常截断和补能。

### 什么时候主动接敌

自由选敌时，如果结构至少剩余 60%，近期没有明显结构损失，周围 3200 点内只有一两艘可见的常规敌舰，优先朝近处的敌舰接近。战机不计入舰数。遇到主力舰、空间站或更大的编队时沿用常规接敌逻辑。护航、撤退、禁止追击、边界避让和局部规避仍然优先。远处接敌只查舰船网格，每 0.25 秒最多一次，不扩大原有的高频弹丸扫描范围。

### 为什么有时会等一等再防御

* [威胁扫描](../src/data/subsystems/excelsior/Moci_ExcelsiorThreats.java) 通过 `getAllObjectGrid().getCheckIterator()` 查询附近实体，用弹丸相对速度预测交点。能吸收的弹、无法吸收的攻击、持续光束、追踪导弹和友方火力分开计算。
* 对舰近炸弹按弹体行为 `PROXIMITY_FUSE` 和对舰触发距离识别。单管与双联 Flak 仍计入分流和相位决策，桶滚只计算同批来袭中的其他威胁。只对战机或导弹近炸、对舰触发距离为零的弹丸仍按直击威胁处理。已生成的爆炸交给退相路线判断。爆炸造成的结构损失仍影响撤离与入相，避免爆炸结束后才用桶滚。
* [防御决策](../src/data/subsystems/excelsior/Moci_ExcelsiorDoctrine.java) 不再看到第一颗小弹就用掉最后一次分流。区分装甲破口、受击、低结构与下一次充能时间。对还没逼近的普通直射弹持续复查，晚一点桶滚或入相，把更多保护时间留给同一轮后续弹。保留武器 AI 的发射决定。
* 自动驾驶的普通分流、桶滚中分流、退相补能和[紧急分流](../src/data/subsystems/excelsior/Moci_ExcelsiorPurge.java)都会预留原生启动费，吸收后至少留出 72 点幅能空间。紧急分流不再用预估过载时长判断能否承受自伤。下令当帧若发射导弹等武器会挤占这笔空间，[火控](../src/data/subsystems/excelsior/Moci_ExcelsiorFireControl.java)仅在这一帧阻止冲突的发射。
* 分流实际生效时，引擎已经收取启动费。自动驾驶会在移除第一枚弹之前重新核算整批目标，若空间已经不足就取消整批吸收，启动费与次数不退还。玩家手动分流保留原来的过载风险。
* [攻击航线](../src/data/subsystems/excelsior/Moci_ExcelsiorAttackRun.java) 在两敌交错时尽量让当前目标遮挡第二艘。自由攻击时短暂记住受损、高幅能或失去防御的目标，目标不可见时不跟踪射击。临近击沉时按相对接近速度、制动能力和爆炸半径提前刹车。刚离开交叉火力时不急着使用锁枪掉头。
* [相位出口](../src/data/subsystems/excelsior/Moci_ExcelsiorPhaseRoute.java) 对比当前位置与多种机动后的风险、吸收收益和掩护冷却。[绕后](../src/data/subsystems/excelsior/Moci_ExcelsiorFlank.java) 先估算目标的火力盲区、剩余相位时间以及出口是否被其他舰挡住。自动驾驶不为了反应堆电弧主动排空幅能，手动排散的效果保留。
* 分流耗尽、桶滚冷却、相位也无法及时救场时，不等对方的炮弹出膛才开始加速。近距离保持一个侧移方向，必要时倒车拉开距离，仍然跟踪目标。若已在相位内，会比较退相时各候选点在敌舰预估朝向上的暴露程度，避免把当前没有弹丸当成安全。控制优先级仍让位给玩家、舰队命令、边界避让和弹道紧急规避。
* 近距离击杀还要躲开**殉爆**。目标濒死且接近殉爆范围时优先入相。相位冷却或幅能不够时才用桶滚，判断时同时检查引擎就绪状态和相位系统的实际启动门槛。即使炮弹已经离膛，也不能只检查当前有没有来袭弹：退相有一段 `OUT` 时间。`getShipExplosionRadius()` 用于给即将被击沉的舰体留出短暂的预判区；`getExplosionSpecIfExplosion()` 用于判断已经生成的扩张爆炸，不把它当作可吸收弹。规划器分别预测直接退相和五种机动后的出口。与残骸重叠时优先向重叠较少的方向飞，不留在原地等幅能耗尽。
* 默认不开启击杀加成。手动排散电弧仍由 [反应堆](../src/data/hullmods/Moci_ExcelsiorReactor.java) 的 `advanceInCombat` 处理。

### 可选击杀奖励（默认关闭）

在 [Moci_ExcelsiorMomentum.java](../src/data/subsystems/excelsior/Moci_ExcelsiorMomentum.java) 顶部将需要的布尔值改为 `true`，然后重新构建 JAR。两个开关彼此独立；都为 `false` 时不注册击杀监听，不创建击杀状态。

| 开关 | 护卫舰 | 驱逐舰 | 巡洋舰 | 主力舰 |
| --- | --- | --- | --- | --- |
| `ENABLE_KILL_RECOVERY`：增加峰值时间 / CR | 5 秒 / 1% | 10 秒 / 2% | 15 秒 / 3% | 25 秒 / 5% |
| `ENABLE_KILL_OVERDRIVE`：双炮实弹升一档 | 5 秒 | 10 秒 | 15 秒 | 25 秒 |

只认本舰亲自造成的致命结构伤害，不计战机、友军、助攻、子模块或重复击中残骸。反应堆按需给本舰安装 `DamageDealtModifier`，命中的敌舰上共用一个 `DamageListener` 核对最后一击，不新增全局插件。峰值按实际秒数增加，已耗尽时从零恢复；CR 按百分点增加，最高 100%。升档按战场时间计算，后一次击杀按新舰级重新计时，不累加时间或档数。弹种、命中特效、音效、弹速和射程随升档变化，消耗仍按发射前的实际幅能档位结算，最高第六档。

### 相位与装甲

在 `ship_data.csv` 的 `Moci_excelsior` 行改 `phase cost` 和 `phase upkeep`。**与武器表不同，这是引擎原生带符号的幅能变化。** 默认启动为 0，持续为 −0.25，即每秒消耗基础容量 5000 的 25%（按本舰时间计算，实测 1250 点/秒）。启动、退出门槛在 `Moci_excelsiorphase.system`，不是额外扣费。若改门槛也要更新 [说明](../MociShipPack/data/strings/descriptions.csv)。

[相位驱动系统](../src/data/hullmods/Moci_PhaseDrive.java) 在相位期间取最近一艘存活敌舰的双方碰撞半径间距（相切或重叠时记为 0）。忽略战机、逃生舱、友方和残骸，多舰同时靠近只取最近一艘。间距在 400 点以内时，每靠近 100 点，原生相位维持消耗降低 12.5%，当前最高航速提高 12.5%。两项上限均为 50%。离开范围或退相后清除这两项修正。此效果不改变启动门槛、自然耗散、时间流速或光束转化率。

[相位脚本](../src/data/shipsystems/scripts/phase/Moci_ExcelsiorPhaseStats.java) 使用 `BaseShipSystemScript.apply/unapply`。续航读取 `getFluxPerUse()`、`getFluxPerSecond()`、自然耗散和当前软硬幅能；只有引擎扣除相位幅能。0.98a 可能暂时把硬幅能扣到零以下，脚本仅纠正这一栏。

每次修复脉冲从受损格中等概率选一格，按现有幅能水平全额修复并封顶，多出的量不转移；结构独立修复。仅在 `ArmorGridAPI.setArmorValue()` 写入装甲后立即调用 `ShipAPI.syncWithArmorGridState()`，0.98a 在内部也会同步武器损伤贴花。写入后重新判断修复状态，与倒计时共用同一 HUD 项。退出阶段不再修复。

### 帧动画和战斗回调

* [姿态控制](../src/data/subsystems/excelsior/Moci_ExcelsiorPose.java) 读 [帧数据](../MociShipPack/data/config/Moci_Excelsior.json)。桶滚 48 帧，响尾蛇 60 帧。巡航侧倾来自桶滚中性姿态两侧各两帧。通过 `SpriteAPI` 选择图集区域，`ShipAPI.setSprite()` 换舰体，`ShaderLib.overrideShipTexture()` 换配套法线。四个发射点使用船内坐标投影到武器自己的偏移副本，结束恢复。
* [每舰一个分层渲染器](../src/data/subsystems/excelsior/Moci_ExcelsiorLights.java) 复用 `BaseCombatLayeredRenderingPlugin`：下层喷焰、上层机身发光/相位扫光/左炮闪光、指示层的玩家准星。相位按 5 种倾角选行，在 8 个发光帧间插值；开火时按当前桶滚帧选择对应的 5 个炮身闪光样本。船离场后 `isExpired` 终止绘制。
* 不为本船额外注册全局 `EveryFrameCombatPlugin`。只有涉及跨船共享、离场清理的 [机动与相位时钟](../src/data/subsystems/excelsior/Moci_ExcelsiorBoost.java) 和 [弹体视觉管理器](../src/data/scripts/combat/Moci_ProjectileVisuals.java) 使用项目已有的 [CombatBus](../src/data/scripts/combat/Moci_CombatBus.java)。二者按需注册，每场各至多一个 `Moci_CombatSink`，不按舰船或子弹新增。战斗结束由总线调用 `close()`。附着层只处理登记过的在飞弹丸。路径余迹独立计时，最后一段消退后回收。

## 文件入口

* [武器数据](../MociShipPack/data/weapons/weapon_data.csv) 与 [描述](../MociShipPack/data/strings/descriptions.csv) 分开维护。船插的高亮文字采用 [hull_mods.csv](../MociShipPack/data/hullmods/hull_mods.csv) 的 `%s` 加 `BaseHullMod.getDescriptionParam`，百分号放在返回值里，不把带 `%` 的中文直接交给 `String.format`。
* [相位扫光](../MociShipPack/graphics/ships/excelsior/phase.png) 和 [加农炮身闪光](../MociShipPack/graphics/ships/excelsior/rail_flash.png) 由 [贴图处理脚本](../scripts/bake_excelsior_phase.py) 生成。只改 AI 或武器表不用重新生成。
* [资源检查](../scripts/test_excelsior.py) 负责装配、规格与图集；[JAR 回归](../scripts/tests/ExcelsiorRegression.java) 包括格式化、火控、相位、装甲同步和避爆决策。

## 复验

构建中文包后运行 `python scripts/test_excelsior.py`。实机用隔离实例，测试时关掉自然耗散与无关武器，分别以全软、全硬幅能在每个档位门槛、门槛前 1 点及接近容量上限处单发。核对弹种、伤害和总幅能差。另测单格受损、全满、短相位、切旗舰和中途离场，确认时间倍率、状态、挂点与贴花没有残留。
