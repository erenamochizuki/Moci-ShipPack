# Starsector 0.98a 与 0.98.5a 的 API 差异

对照本机 **0.98a-RC8** 与 **0.98.5a-RC10**。工程仍以 0.98a 编译。《猎杀雄狮》可以通过共有接口读取新剧情状态。**整个 Moci 包迁移前还要处理混淆类和前置依赖**，单独编译任务链无法验证这些部分。

## 用发布日志核对最终版本

以下 L 编号对应用户提供的 872 行更新日志，顶部是 2026 年 12 月 8 日的 RC10 热修，后面依次有早期热修和 11 月、10 月、4 月的开发记录。同一项可能出现多次。先用日志找玩法意图，再用 RC10 的数据、签名和方法体确定实际行为。下列数值按本机原版默认设置计算，其他 Mod 可以覆盖设置。

### 军官可以入队，不一定能上岗

日志 L233–238 的 **Survival Mode（生存模式）** 在 Java 中沿用 `Misc.isExtended()` 和 `SectorAPI.isExtMode()`。有些新规则同时影响普通模式。L567–586 明确区分拥有和激活军官，基础现役上限从 8 调到 9，军官管理技能从加 2 调到加 3。标准配置下可有 12 名现役军官，名单还能继续增长。

**一个可复现的边界条件**　无军官管理技能，9 名非雇佣军官中 8 人在职、1 人停用，且其他剧情条件全部满足。RC10 的 `Misc.getNumNonMercOfficers` 仍返回 9，`getNumActiveNonMercOfficers` 返回 8。[剧情招募](../src/data/scripts/impl/Moci_StoryOfficerManager.java#L173) 以总人数对比现役上限，仍会显示编制已满。[抽卡发放](../src/data/scripts/impl/Moci_GachaManager.java#L628) 则直接调用 `addOfficer`。移植时应分开验证取得军官、是否激活、能否指派、入库后重新取船四步。单换一个计数函数仍会拦截现役满员时的超额收藏。另查 [弗拉纳冈研究所](../src/data/scripts/campaign/Moci_FlanaganInstituteDialogPlugin.java#L244) 的停用军官展示。

| 月度派系津贴 | 计算依据 | 玩家 10 级、9 名在职非雇佣军官 |
| --- | --- | ---: |
| 0.98a-RC8 | 20,000 + 5,000 × 玩家等级 | 70,000 |
| 10 月日志 L299–302 所述 | 10,000 + 2,500 × 在职非雇佣人数 | 32,500 |
| 0.98.5a-RC10 普通 | 15,000 + 3,500 × 在职非雇佣人数 | 46,500 |
| 0.98.5a-RC10 生存 | 普通结果 × 0.1 | 4,650 |

旧版 `FactionCommissionIntel.computeStipend` 第 213–217 行与新版第 223–237 行分别读取各版设置。RC10 的 `data/config/settings.json` 第 222、883–884 行给出最终值。该收入与发给军官的工资、战斗津贴分开记账。生存模式的 `ext_officerCombatPay` 已为 0.5、1、2、8，L121 的减半无需再算一次。以在玩家名单中的 5 级普通现役军官为例，在有合格市场的星系月薪按 2,500 × 0.1 计，驾驶主力舰符合一次战斗津贴条件时按 2,500 × 8 计。L169 还修正了撤退时漏计津贴的情况。

### 只有一名驾驶员，月薪也可能很高

RC10 的 `ShipHullSpreadsheetLoader` 先根据舰级和月补给计算在舰船员基础工资。默认每点月补给按护卫、驱逐、巡洋、主力依次计 50、50、75、150 星币，乘 `salMult` 后取整，显式 `salary` 可覆盖。每个 D 插的默认规格零件数取基础价格除以 15,000 四舍五入与舰级下限 1、2、4、8 的较大值。L312–316、328–342、508–512 对应这些变化。[中文船表](../MociShipPack/data/hulls/ship_data.csv) 当前未指定三个新列。

| 船体 | 最低人数 | 月补给 | 普通基础工资 | 生存基础工资 | 每个 D 插的规格零件数 |
| --- | ---: | ---: | ---: | ---: | ---: |
| [杰刚](../MociShipPack/data/hulls/ship_data.csv#L144) | 1 | 20 | 1,000 | 3,000 | 4 |
| [柯西高达](../MociShipPack/data/hulls/ship_data.csv#L270) | 1 | 30 | 1,500 | 4,500 | 67 |
| [Alpha 瓦索龙](../MociShipPack/data/hulls/ship_data.csv#L211) | 1 | 60 | 9,000 | 27,000 | 67 |
| [边境 (LG)](../MociShipPack/data/hulls/ship_data.csv#L92) | 2,000 | 65 | 9,750 | 29,250 | 117 |
| [长城](../MociShipPack/data/hulls/ship_data.csv#L69) | 10,000 | 120 | 18,000 | 54,000 | 5,000 |

表中只估算单舰基础规格，按满员、不含军官、储备、模块、技能、船插及其他修正。不能把零件数当作所有损坏都可修复的保证。长城的 5,000 来自 7,500 万基础价格，值得单独决定是否覆盖默认值。两种模式默认都启用零件修复。L137 和 L10 应合读，拆解返还比例为普通 75%、生存 50%，RC10 修复了提示返还却没有实际入舱的问题。

原版 `Misc.computeFleetMemberCrewSalary` 第 7200–7215 行还会应用动态工资倍率、船员需求修正和配员率。[MA 船插](../src/data/hullmods/mobilesuit/Moci_MobileArmour.java#L66) 缺少军官时将最低人数乘 30。工资公式中的需求比最高取 5，这个上限仅约束工资。安全协议超驰另有危险津贴和与峰值作战时间相关的额外伤亡（L398–400），适合用 [锤头 LG 特装](../MociShipPack/data/variants/Bounty/Moci_hammerhead_LG_Special.variant#L9) 做回归。

### 用一场决战看几项更新怎样叠加

1. [皇家卫队](../src/data/scripts/campaign/missionplugin/Moci_HuntTheLionMissionPlugin.java#L992) 编制仍是旗舰加 48 艘护航。只看 [10 艘锤头 LG](../MociShipPack/data/variants/Bounty/Moci_hammerhead_LG_Special.variant) 和 [10 艘破甲 LG](../MociShipPack/data/variants/Bounty/Moci_sunder_LG_Special.variant)，两者均挂 12 OP 的 `sarissa_wing`。改装机库附加部署点由向上取整的 12/5 改为 12/6，即 3 降至 2。锤头 LG 基础部署点还从 10 降到 9，破甲 LG 仍为 11。仅计这两项，这 20 艘小计从 270 降至 240。实际部署还受技能、D 插、战场上限和 AI 决策影响（L442–448、690）。
2. [Philip 的技能](../src/data/scripts/campaign/missionplugin/Moci_HuntTheLionMissionPlugin.java#L1223) 含 `derelict_contingent`。4 艘 Executor 和 8、8、10、10 艘四种 LG 特装共 40 艘，预设各含 3 个 D 插，船体还有带 `dmod` 标签的 `andrada_mods`。RC10 的 `DerelictContingent.Level1` 使用含内置项的 `DModManager.getNumDMods`。若实际战斗保留这 4 项且技能生效，该技能单独增加 40% 结构值、40% 武器与引擎维修速率，维修耗时约为原来的 71.4%。上限 5 项。该项是静态推算，尚未核对新版本实战舰队（L370–375）。
3. 锤头特装每艘两门 `amblaster`。L468 的 10 发在 L249 改为 14 发。实装单发伤害从 1,400 降至 1,200，单发幅能从 1,500 降至 1,300。L112 修订了部分原版装配，固定的 Moci 装配仍需自行检查多出的 OP。
4. L620–622 的安全脱离允许找回己方损失，敌舰与战利品不在这条路径。想打捞 Arthur 应进入正常胜利界面。生存模式的 20% 是普通敌舰的一道额外筛选。[任务标记](../src/data/campaign/MociRecoverableShipHelper.java#L55) 可使 Arthur 跳过这道筛选，仍须满足其他回收条件。[王座](../src/data/scripts/campaign/missionplugin/Moci_HuntTheLionMissionPlugin.java#L1026) 是非 S 永久改装。L767、L588–591、L71–72、L16 提示应测试更换 S 插、取消和重载，检查王座保留、5 个战斗 S 插不复现。

### 接口名和注册位置要回到源码核实

| 日志行号 | RC10 实装与 Moci 用法 |
| --- | --- |
| L257 | `loading.ProjectileWeaponSpecAPI.getBarrelModeString()` 在武器规格上。 |
| L510–512 | 每个 D 插的零件数由 `combat.ShipHullSpecAPI.getPartsPerDmod()` 提供，可经 `ship.getHullSpec()` 获取。 |
| L533 | `SettingsAPI.createDataGrid(String font, float width, float itemWidth, float forUnits, float rowHeight)` 需要五个参数。 |
| L528–530 | 整舰创建时，全部船插第一轮执行完才进入第二轮。中途添加船插时只对新加入的船插执行这两轮。不要依赖其他船插自动重跑。 |
| L804–807 | `ShipRenderListener` 注册到 `engine.getListenerManager()`，回调内筛选船和图层。RC10 的 `CombatListenerUtil` 第 196–209 行从引擎监听器管理器取列表。 |
| L516–518 | RC10 的 `settings.json` 第 1300–1303 行指定两个原版规则表，跨表 ID 冲突。中文包 85 条有效规则中有 11 条猎狮规则，均未与这两个表重名。保留单表可继续支持旧版，不要清空原版规则数组。 |
| L553、757 | 原版雷达阵列在启动时给部分武器调用 `forceIdle()` 并禁火一帧，前者仅适用于弹丸武器。核对 [征服者侧舷雷达](../src/data/shipsystems/scripts/Moci_BroadsideLidarArrayStats.java#L234) 启动前的蓄力。镜头跟随目标的修复还会影响 [纯白骑士闪现](../src/data/scripts/util/Moci_Util.java#L2676) 的提前返回条件。 |

### 其他值得实测的组合

- L650–653 的舰载机技能看母舰舰长是否为默认人物。RC10 的 `FighterUplink` 给战机发射的导弹增加耐久，8 个有效机库以内基础上限为 50%，舰长条件成立后乘 1.5 可到 75%。`CarrierGroup` 改为降低战机结构、装甲、盾和 EMP 承伤，最高为 40% 或 60%。[舰载 AI](../src/data/hullmods/shipboardai/Moci_ShipboardAIManager.java#L154) 会写入舰长人物，建议对比空位、AI 接管、真人军官三组，另核对战斗津贴的人员名单条件。
- L408–414 的回收穿梭机按舰队汇总，有效舰船无需出战，须未封存且 CR 至少 10%。驱逐舰兀鹫提供普通 20、S 插 30 的额度。原版每笔额外救回飞行员人数还受该笔损失 80% 和剩余额度限制。
- L471–473 的战术激光会使命中目标的装甲与结构承伤增加 3%、6%、8%、10%。[Alpha 瓦索龙赏金版](../MociShipPack/data/variants/Bounty/Moci_NZ_333_Elite.variant#L46) 左右各 4 门，按同一目标最近约 1 秒有效命中的独立武器数计算，4 门封顶，不提高盾伤。

## 对《猎杀雄狮》的影响

| 场景 | 两版原版行为与接入方式 |
| --- | --- |
| 酒吧前置 | 两版 `TheUsurpers.java` 都把 `$sdtu_missionCompleted` 写进全局内存。新版 `SDResolution.java` 在对峙期间设置 `$askoniaStandoff`，结束时清除它并设置 `$askoniaStandoffCompleted`。对峙期间暂停发放新委托。 |
| 胜方与首都 | 新版的 `$sdse_hectorWon` 和 `$sdse_achillesWon` 表示胜方。优先处理 `$sindrianDiktatCollapsed` 与 `$sdse_achillesWonPL`，再按实际市场归属选首都。若 `$cadenBlowsUpSindria` 成立，Achilles 独立执政时可能迁至 Volturn，Hector 获胜时原版会判定政权崩溃。0.98a 没有这些新剧情键，读取时按未置位处理。 |
| 舰队通讯 | 新版 `FleetInteractionDialogPluginImpl.optionSelected` 在通讯回调返回后检查 `dialog.isBeingDismissed2()`，对话关闭时会执行 `cleanUpBattle()`。通讯规则里若再同步转发离开舰队的动作，有重复清理遭遇的风险。 |
| 战后打捞 | 两版正常胜利路径都调用 `FleetEncounterContext.getRecoverableShips(battle, winningFleet, otherFleet)`。新版另有四参重载，末参为 `true` 时只处理己方。应保留 [三参覆盖](../src/data/campaign/MociRecoverableShipEncounterContext.java)，分别核对普通和故事点回收池。 |
| S 插和内置特性 | 两版 `prepareShipForRecovery` 都会考虑保留 S 插的标签。应只清理任务旗舰的战斗专用 S 插，保留非 S 插的永久改装，尤其是 `Moci_lion_throne`。 |
| 辛达佣金 | 0.98a 的 `Commission.resign(boolean)` 是受保护的实例方法，新版为静态 `resign(boolean, InteractionDialogAPI)`。两版都能通过 `Misc.getCommissionIntel()` 找到现役佣金，设置结果、状态并调用 `endMission()`。解约会还原部分关系，敌对值应在解约后复核。 |
| 军官和船插 | 两版 `skill_data.csv` 都只有 14 项未弃用且可精英化的舰长战斗技能。等级 15 与精英技能数量是两个指标。技能 ID `polarized_armor` 保留，新版按硬幅能增加航速，旧版增加等效装甲。两版都提供 EMP 抗性，新版精英效果另减过载时间。[狮心王座](../src/data/hullmods/ships/limarch/Moci_LionThrone.java) 自行提供等效装甲加成，不修改护甲减伤上限。 |

任务涉及的 17 个装配 ID 在两套原版数据加中文包中均能找到。两版原版也都包含 `gigacannon`、`kineticblaster` 和 `dragon`。这些是静态检查，战斗后能否正确结算仍需实机验证。

**主炮阈值**  [主炮脚本](../src/data/scripts/weapons/onhit/Moci_Hyper_Tpc_OnHitEffect.java) 按最大幅能的 1/15 计算，每门在 2,600 时达到最宽光束和 5 道电弧，对应全舰 39,000 幅能。按两版默认电容参数，单看船体、50 个电容和王座，容量为 `(22,000 + 50 × 200) × 1.2 = 38,400`，对应 4 道电弧。决战装配的 S 插 `fluxcoil` 可越过阈值。打捞移除 S 插后，需额外容量加成才能达到相同效果。

## 升级时最容易出错的签名

| 0.98a | 0.98.5a | 迁移要点 |
| --- | --- | --- |
| `ShipAPI.isBeingIgnored()` | `isBeingIgnored(boolean byAlly)` | 判断敌方是否执行忽略命令时传 `false`。新版注释说明传 `true` 总返回 `false`。 |
| `CampaignTerrainPlugin.renderOnMapAbove(float, float)` | 新增第三参 `boolean radarMode` | 同步检查 `BaseTerrain` 子类的覆盖方法，防止旧实现失去回调。 |
| `Misc.getOfficerSalary(PersonAPI)` | 保留双参，增加四参 | 单参消失。**双参也有语义变化**，布尔值从“是否雇佣军”变为“是否检查身处有人居住的星系”。新版四参依次为军官、是否雇佣军、是否检查有人居住的星系、是否检查在职状态。 |
| `UIComponentAPI.processInput(List)` | 从新父接口 `UILogicAPI` 继承 | 原调用仍可用。自建界面组件须核对新增抽象方法，如 `focusLost()`。 |
| `FleetEncounterContext.computeLossFraction(...)` 返回 `float` | 返回 `CrewLossFraction` | 另移除了 `computeRecoverableFraction`，`getDeployCost(FleetMemberAPI)` 改为静态。需检查自定义遭遇逻辑和旧二进制调用。 |
| `FleetInteractionDialogPluginImpl.restoreOrigCaptains()` | 接受 `List<FleetMemberAPI>` | 检查自定义交战对话的父类调用。 |
| `Objectives.build(String, String)` 返回 `void` | 返回 `SectorEntityToken` | 即使源码忽略返回值，旧二进制调用仍可能报 `NoSuchMethodError`。相同风险还包括 `StarSystemGenerator.addStableLocations` 改为返回列表。 |

扫描本体 `src/` 和中文包 `data/` 下的 Java，未发现直接调用上述旧的单参薪资、无参忽略判断或两参地形绘制方法。要额外检查前置 JAR 以及通过字符串间接查找的实现类。

## 新版值得使用的接口

| 领域 | 0.98.5a 新增的主要能力 |
| --- | --- |
| 战役与经济 | `SectorAPI.isExtMode()`、`Misc.isExtended()`、`OfficerDataAPI.isActivated()` 支持区分模式和军官在职状态。新增船员月薪、战斗津贴、分成及零件修理相关方法。原版 `ship_data.csv` 新增 `parts/dmod`、`salary`、`salMult`，对应 `ShipHullSpecAPI` 的修理零件数、月薪和默认倍率。 |
| 战役事件 | 新增 `DModRepairListener`、`AppliedPostCombatCRLossToPlayerFleetMemberListener`、`CustomProductionListener`、`IndustryApplyListener` 和 `IndustryMaxDeficitModifierListener`。可监听战后战备扣除、D 插修复、定制生产及产业更新。 |
| 对话与界面 | `InteractionDialogAPI.showSkillPickerDialog`、`CargoPickerListener` 的过滤与重置回调、`SettingsAPI.createDataGrid/createSlider/createScroller`、`Global.getFocusManager()` 和 `SectorMapAPI.addPing`。滚动面板可保存并恢复滚动位置，`CoreUIAPI` 继承 `UIPanelAPI`。 |
| 战斗与 AI | `CombatEngineAPI.getPluginOfClass/getPlugins` 可查询战斗插件。`AdmiralAIConfig` 支持按舰体或筛选器设置同时部署数量的软上限，AI 不保证遵守。`BattleCreationContext` 新增地图宽高增量，`ShipAPI` 增加命令列表、拦截列表与 `isReallyPhaseShip()`。 |
| 机体与渲染 | `CombatUIAPI.getViewMouseOffset()` 返回 `CombatViewOffsetAPI`，支持 `setCurr/setDest/nudge`。`ShipRenderListener` 提供舰体、D 型覆盖层与额外覆盖层的绘制回调。`HullModEffect.applyEffectsAfterShipCreation2ndPass` 提供第二轮创建后处理。 |
| 武器与装配 | `SettingsAPI` 可枚举及按 ID 读取投射物和导弹规格。`WeaponAPI` 新增 `forceIdle/getPivotFacing`，`DamagingProjectileAPI` 可设置来源武器，`ShipVariantAPI` 可分别清除武器和联队。 |

## 整包试编结果

用 JDK 17 对工作区 `src/` 单独试编，把所有游戏核心 JAR 换成 0.98.5a-RC10，其余前置仍用本工程的开发依赖，输出写入独立目录。共 **15 个源码文件、68 条编译错误**。其中许多是缺失同一类型引起的连锁报错。这个结果衡量当前源码直接换引擎的工作量，并未覆盖新版前置的适配或游戏加载。

| 位置 | 报错数 | 首先检查 |
| --- | ---: | --- |
| [狼系武器与装甲](../src/wolf/) | 30 | `WolfArmaments`、`WolfArmorWear`、`WolfDamagedParts` 引用的武器规格和装甲损伤内部类。 |
| [机体武器](../src/xi/arsenal/) | 36 | `HiNuHandGroups`、`HiNuShieldCombat`、`HiNuUnarmedPose`、`LeftArmAttachments`、`RifleBracedPose`、`RifleFiringPose`、`RifleUnifiedGroup`、`UnicornMagnumGroups`、`XiSingleHandRecoil`、`ZetaWeaponGroups` 的编组、姿势和武器控制。 |
| [彩色提示框](../src/data/campaign/intel/ui/Moci_UIColoredTooltip.java#L32) | 1 | `TooltipMakerAPI` 的父接口新增了抽象方法，编译器首先提示 `UIPanelAPI.getChildrenCopy2()`。补全委托时还需检查其他新增方法。 |
| [光束偏转](../src/data/scripts/combat/optics/Moci_BeamDeflection.java#L346) | 1 | 原光束拖尾绘制调用的内部方法签名失效。 |

单测新任务时可在 0.98a 工作区完成构建后运行 `python scripts/test_hunt_lion.py --core "G:/StarSector0985/starsector/starsector-core"`，也可换为旧版核心目录。脚本对所选引擎单独编译任务、酒吧命令、打捞与船插代码，并使用接口替身测试，不向游戏安装目录写入文件。两版均通过。新版安装还缺少本项目依赖的 LazyLib、MechLib、贴膜盾前置和 Nexerelin，未进行 0.98.5a 实机验证。

## 本体迁移优先级

1. **先处理无法解析的旧内部类。** 在 `src/xi/arsenal` 与 `src/wolf` 中，13 个源文件的 15 条导入引用了新版核心包已不存在的 7 个类型。涉及 `combat.systems.o00O`、`settings.OoOO`、`loading.specs.Q/g/W/nullsuper` 和 `renderers.damage.E`。先检查武器分组、手臂附件、武器规格和装甲损伤。还要检查 [光束偏转](../src/data/scripts/combat/optics/Moci_BeamDeflection.java) 等类中同名内部类的方法签名变化。
2. **替换间接绑定。** [镜头逻辑](../src/data/scripts/util/Moci_Util.java) 使用旧版内部接口和方法名。新版可改用公开的 `CombatViewOffsetAPI`。同名内部类可能换了含义，单看类能否加载会漏报。
3. **单独核对新版前置。** 工作区 `lib/ExerelinCore.jar` 中的 `PlayerSpecialForcesIntel` 仍引用单参薪资方法，`RemnantBrawl` 仍引用返回 `void` 的 `Objectives.build`。需要匹配新版的前置，更新 API JAR 无法修复已编译的旧调用。
4. **分版本验收。** 使用独立依赖目录编译，避免把新版 API 和旧核心包混入同一次验证。还需加载中文包内的运行时 Java，实测武器分组、镜头、战后回收和佣金结算。新剧情要覆盖对峙中、两方独立胜出、首都被毁以及政权崩溃或附庸等状态。

## 比对依据

| 检查范围 | 0.98a-RC8 | 0.98.5a-RC10 | 原有类型的成员声明增减 |
| --- | ---: | ---: | ---: |
| `com.fs.starfarer.api` 下除 `impl` 外 | 656 个类型 | 674 个类型 | 增 248，减 4 |
| `com.fs.starfarer.api.impl` | 2,411 个类型 | 2,491 个类型 | 增 304，减 18 |

版本来自各自 `starsector-core/starfarer_obf.jar` 的 `com.fs.starfarer.Version.versionOnly`。对比 `starfarer.api.jar` 的公开类和接口，包含公开嵌套类型，排除合成类型和合成成员。按成员名与 JVM 描述符比较公开和受保护的字段、构造器、方法，新增类型的成员不计入最后一列。继承位置变化计入声明增减，单纯的参数含义或方法体变化无法通过此统计发现。

本机 0.98a 安装的 API、核心和通用库与工作区 `lib/` 中的同名 JAR 逐一比对一致。两版源码依据为各自的 `starfarer.api.zip`，重点核对 `impl/campaign/intel/events/sd/SDResolution.java`、`impl/campaign/FleetEncounterContext.java`、`impl/campaign/FleetInteractionDialogPluginImpl.java`、`impl/campaign/intel/FactionCommissionIntel.java`、`util/Misc.java` 及 `impl/campaign/skills/PolarizedArmor.java`。数据依据为各自的 `data/characters/skills/`、`data/hulls/ship_data.csv`、`data/config/settings.json` 和变体、武器数据。本文只记录本机这两个版本的静态差异。
