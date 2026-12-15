# MS、起降、作战小队与航空中队修复进度

每轮在这里记录基线、复现条件、处理结果和还需进游戏确认的场景。可用 `git log --oneline -- docs/ms-squad-progress.md` 追溯每次更新。

## 2026-12-14 · 专项第一批

[三批计划](ms-core-repair-plan.md)中的 C1–C3、A1–A2 已实现。工作区 JAR `5e79a64482e9`。离线 `verify-c5eed24bf4d8919f` 11 组通过，`lite-1797194919721` 5 组通过，覆盖有重叠。测试夹具位于开发机 `tools/tests`，覆盖同对象回写、卸载和市场退款、OP 0 到 -3、点防光束、专精与殉爆。字库扫描的既有缺字需单独处理。

- 隔离场景 `ms-1214/b59cb56f7fa9437b851ec1f52383a6cb` 确认杰刚左盾继承标记。测试桥临时调整碰撞使原生殉爆能命中，本体和左盾回调后倍率均为 0。军官和点防光束组合仅离线验证。
- `ms-accept/0f674b97f7904082958633cded6a6179/campaign.json` 使用测试母舰，采购 177，OP 预览与实际均为 -130，卸载复查和售舰重复回调各只返还 1 件。售舰通过市场交易回调测试。`campaign-check-1797194674782` 17 项通过，原生改装页 CR 标签 87/71 像素，保留复核。

## 2026-12-14 · 最终复审和隔离实测

已复审模块挂载与碰撞、起飞和返航共用甲板、编队与经验、航空改装与市场交易。以下测试使用中文包 JAR `d95a8fcecb55`，在隔离实例和测试存档中完成。原版舰船、引擎代码和 BoxUtil 保持原样。报告编号对应开发机 MociTestLab 的 `.lab/reports/`。

| 场景 | 验收结果 |
|---|---|
| 追击 | 测试桥让首轮自动结算保留 1 艘敌舰，首轮队留在预备队，第二队参加原生 `ATTACK/ESCAPE` 战斗。两次读档后每种监听器各 1 个。手操场关闭自动驾驶，测试桥控制旗舰 483 帧，队长舰体伤害为 0，两队每人各得 37.125。另一场启用自动驾驶，追击队长造成 1305.663 舰体伤害，两队分别获得 37.125、65.6384。两场均自然结束，机师与舰载 AI 的经验相符，重复回调未多发。 |
| 设置恢复 | 同一队长连续模拟战 4 次。自定义、禁用机师、固定军官、恢复自定义依次生效。第 0、1 槽恢复原 RGM-86 和 RGM-79、对应机师和 57、93 经验。两艘暂存原舰没有重复出现在舰队里。 |
| 原生卖船 | 开放市场改装扣款 177。售舰确认框显示 41322，余额由 129823 变为 171145。玩家舰队移除该舰，市场新增 1 艘，联队恢复原型，额外部件返还 1 件。 |

- 补测记录 `ms-accept/acceptance.json`。离线 `verify-2d802a4325026308` 4 项、`lite-1797189072000` 8 套通过，覆盖范围有重叠。`python tools/test_combat_loot.py` 包括旧监听器清理和分轮经验断言。
- 标准回归 `verify-6eed302ad3176f0a` 21 项通过、0 失败、1 项日志复核。仅匹配 3 条既有启动记录，任务期无匹配。
- 战役回归首轮报补给差异。Lab 在测试存档保存及载入时暂停战役计时，保留库存精确比较。复测 `campaign-check-1797188949080` 17 项通过、0 失败、1 项界面复核。保存、重载、进程重启均为 280 补给。1280×720 原生改装页“战备值 (CR)”标签测得 87 像素，控件宽 71 像素。启动日志另有既有记录和 BoxUtil 异常。未做 30 分钟长测。

## 2026-12-14 · 实测回收与追击经验修复

2026-12-13 实测记录（`ms-1213/Moci-实测记录-71ac06aa49fe.md`） 完成 21 项：19 项通过、1 项部分验证、1 项异常。第 14 项在两轮自动结算中稳定复现：胜方舰队含玩家舰队，但 `EngagementResultForFleetAPI.isPlayer()` 在胜负双方都返回 `false`，小队监听器因此取了败方参战名单，首轮参战机师未获经验。

第一次追击修复（`ms-1213/campaign-pursuit-fixed.json`，`0c7b1f2af572`）解决了漏发，但当时把 74.25 误判为通过。该场两轮无伤害加成时，每人应得 `25 × 1.35 × 1.10 = 37.125`。新战役和读档各注册一个持久监听器，旧清理逻辑只查另一套事件列表。复现记录（`ms-1214/ceb029e48e2e4e1d9b7e4521d297c171/campaign.json`） 中新档有两个实例，存读一次后有三个，每名机师得到 111.375。这个复现档后续恢复旧快照和售后查船的探针错误不计入通过项。

- [主插件](../src/data/scripts/Moci_bounty_plugin.java) 在两套事件列表清除旧实例，再各注册一个临时监听器。[小队](../src/data/scripts/combatsquad/Moci_CombatSquadBattleListener.java)和[舰载 AI](../src/data/scripts/shipboardai/Moci_ShipboardAIBattleListener.java)共用[分轮计分](../src/data/scripts/campaign/Moci_BattleExperienceListener.java)，按 `BattleAPI.isPlayerSide()` 判定阵营，只在同一场战斗结束时发奖。
- 工作区 JAR `d95a8fcecb55` 的隔离战役（`ms-1214/7f17e3d6c85c4f80ab6d5402c57f61f4/campaign.json`）连续存读两次，新档和两次重载后小队与 AI 各有一个监听器。两支小队分别只打首轮和自动追击，四名机师及两套舰载 AI 各获 37.125。重复结算未增加机师经验。此场首轮后敌方余舰为零，追击回调记录了第二队出场，有敌舰的追击见最终复审。
- 同一隔离档里，改装花费 177，市场库存从 2 减为 1。测试桥将舰船移入市场并发送两次零价售舰回调，市场船恢复原型，货舱只退回一个额外部件，余额保持 129823。原生界面成交收入见最终复审。
- 丰饶之主复测（`ms-1214/3931a0d056934bda8d242ddf8313ff74/12-recheck.json`）确认 8 个有效甲板。返航与增援同时占不同泊位，集结跳过返航机，另一架 CR 降到 9% 后撤退。增援、返航各自复用原槽，取消后预约清零。
- 大和输入和截图（`ms-1214/hud-c79ffe86f87045cd9d3e225086b725ca.json`）通过 Lab MCP 在手操旗舰选中第 2 组，B 键短按和长按各切换一次，状态栏依次显示脉冲、三式、脉冲。旧截图取景点早于原生状态栏绘制，现默认在绘制后读取。游戏 HUD 开关保持开启。同一暂停时间对照图（`ms-1214/hud-comparison.png`）与三次弹种状态（`ms-1214/yamato-modes.png`）来自最新标准回归。
- 标准回归（`verify-91c9aeb584f03a25.html`） 21 项通过、0 失败、1 项日志复核。仅启动期 `flare`、`module_hightech_decor` 和 `tooltip_followersDiplomacy` 三条既有记录。另有固定堆及重启验证（`ms-1214/mcp-fe52c0724e644145a81947013f4b564d.json`），标题、建档、保存、重载和重启均为 4096 MiB。
- 原记录中的秃鹰是 Starsector 原版 `condor.ship`，不是 Moci 舰船。用户确认不处理原版船；不创建 Moci 覆盖文件，不列为待修项。赶牛人双实体槽并行测试通过。
- BoxUtil 1.5.3 在隔离启动 `b1a60bb291e14cab94f2deb4d6ea850a` 中再次报后台线程 NPE。BoxUtil 字节码显示 `_FAILED` 在初始化同步期间可由 `clearTmpSync()` 清空，而线程 `run()` 随后直接读取，存在初始化竞争；异常栈没有 Moci 调用帧。建议由 BoxUtil 上游修复该线程同步，不在 Moci 中吞错或改第三方 JAR。
- 实测记录中的佩涅罗佩整备、模块脱离、A/B/A 存档与航空中队改装均已覆盖。未改动玩家存档。

## 2026-12-12 · 第三阶段

从 `92f500c` 接续，跟踪于 [PR #24](https://github.com/erenamochizuki/Moci-ShipPack/pull/24)。第二、三阶段都在 `codex/ms-squad-lifecycle`。离线验证和隔离实测结果见上文。

| 编号 | 复现条件 | 修复与验证 |
|---|---|---|
| C2 | 模块已清空挂载槽，旧母舰仍可通过子模块列表改写碰撞或在阵亡时清除它。 | [识别卡](../src/data/hullmods/mobilesuit/Moci_MobileSuitsIDcard.java) 和[模块同步](../src/data/hullmods/module/Moci_ModuleCollisionSync.java) 同时核对挂载槽与父舰。脱离后释放继承的无碰撞状态，保留脱离脚本指定的碰撞。 |
| C3 | 弹射隐藏在接近时结束，取消整备又恢复旧透明度或计时器。模块中途脱离时还可能留在降落动画中。 | [整备会话](../src/data/hullmods/carrier/Moci_RefitSession.java) 记录实际接管的模块，清理时核对隐藏状态归属。已测试父舰先清理、模块先清理和重新挂载。 |
| L5 | 整备中母舰失效与强制撤退同帧发生，回调次序决定机体会不会紧急出舱。 | [整备湾](../src/data/hullmods/carrier/Moci_RepairBayScript.java) 和机体共用紧急释放逻辑。入舱后先出舱再撤退，保留已完成的维修，不补足剩余进度。接近阶段仍直接取消返航。 |
| L6 | 出舱观察器被移除，机体可能一直处于出舱状态。 | 机体会话在观察器缺失时使用原有的 5 秒超时，释放泊位并结束淡入。此路径用移除监听器的故障注入验证，尚未在实际游戏观察到监听器丢失。 |
| A5 | 自定义联队只存在于僚机装配快照的子模块中，原扫描会漏存定义。 | [存档扫描](../src/data/campaign/fighter/Moci_FighterLoadoutLifecycle.java) 同时遍历[暂存原舰和快照](../src/data/hullmods/combatsquad/Moci_StoredWingmen.java)。模拟公共目录为空后重载，并核对移除最后一个引用后不再内嵌。 |
| A6 | 公共目录出现当前会话未加载的定义，或启动时暂时无法读取备份，旧内存可能覆盖较新的数据。 | [装配注册库](../src/data/campaign/fighter/Moci_FighterLoadoutStore.java) 在重写前核对主文件、备份和待提交副本。测试新增定义、临时读失败、主文件写入中断、重试同一装配和重启合并。验证模拟的是写入前已有的外部变动，不提供多进程文件锁。 |

### 第三阶段验证与实测顺序

- JDK 17 和 Maven 构建通过。等构建完成后再运行依赖 `target/classes` 或 JAR 的测试。14 套本地脚本通过，源码和 JAR 各通过 10 组核心测试，Zeta 注册 6 组通过。测试范围有重叠。
- 识别卡 74 项、整备会话 191 项、整备湾 70 项、起飞 112 项、航空改装 618 项、市场守卫 104 项、作战小队 83 + 14 + 14 项。开发机日志见 `.work/ms-squad-repairs/phase3-verified-*.log`。
- [x] 让受损 MS 进入整备，母舰在进度未满时阵亡；观察机体能否恢复显示、碰撞和控制，另测尚在接近时母舰阵亡。实测记录 03–05。
- [x] 用精神力吉翁号测试模块脱离后的返航与取消，确认组件保持存活、可见且碰撞状态正常。实测记录 10。
- [x] 用测试存档 A/B/A 交替读档并重启，验证改装联队快照及暂存僚机归还。实测记录 16–18。

## 2026-12-12 · 第二阶段

基线为 [PR #23](https://github.com/erenamochizuki/Moci-ShipPack/pull/23) 合入 `main` 后的 `e2faa6e`。后续修复在 `codex/ms-squad-lifecycle`，已通过隔离回归，实机验收见上文。

| 编号 | 已复现的问题 | 修复与验证 |
|---|---|---|
| S9 | 预备队有同装配舰时，按 ID 出场会优先调走它，且引擎在返回前就结算部署点。 | [生成逻辑](../src/data/scripts/combatsquad/Moci_CombatSquadCombatPlugin.java) 为每个槽位新建成员，先指派机师、设定阵营和船员，再刷新属性、清零部署费并生成。验证同装配预备舰保持原样、敌方归属、混编、默认 70% CR、暂存舰最大 CR 和消息开关恢复。 |
| S10 | 只剩装配快照的旧配置使用临时 ID，可能找不到原装配。 | 克隆快照或暂存舰装配。仅有失效 ID 时跳过该槽，后续机师不前移。 |
| S11 | 切换队长时，新旧加成同时生效。测试中速度从 105.6 误增到 107.8。 | [机师效果](../src/data/hullmods/combatsquad/Moci_CombatSquadPilotIntegration.java) 按实际驾驶员和当前队长交接，换乘后保持 105.6。失去资格或改变阵营后撤销小队加成，保留外部效果。 |
| L3 | 返航机接近期间的控制锁变化在中止和出舱时被覆盖。 | [整备会话](../src/data/hullmods/carrier/Moci_RefitSession.java) 在第一次接管时保存控制、系统和换乘状态。测试锁定与解锁两个方向。 |
| L4 | [首次弹射](../src/data/scripts/combat/Moci_LaunchLifecycle.java) 和[整备湾](../src/data/hullmods/carrier/Moci_RepairBayScript.java) 可重复占用同一甲板。 | 两边互查容量及物理槽位。单甲板满载时禁止从中心绕过，双甲板可用另一槽。已覆盖中止、超时、出舱释放、额外甲板和独立整备舱。 |

### 第二阶段验证与接续

- JDK 17 + Maven 构建通过。源码和工作区 JAR 各通过 10 组核心测试，另跑 14 套本地回归全部通过，两者有重叠。整备会话 179 项、整备湾 61 项、起飞 112 项、编队 83 + 14 + 14 项。Zeta 注册的 6 种场景复测通过。
- 开发机复跑可用 `python tools/test_landing_refit.py`、`python tools/test_combat_squad.py --jar`。完整运行记录在 `.work/ms-squad-repairs/phase2-final-*.log`。先按构建指南生成 `target/classes` 和工作区 JAR。
- 单甲板返航与增援、同装配预备舰、换乘和追击的实机结果见验收记录。

## 2026-12-12 · 第一阶段

从 `2aecef3` 开始。15 组问题已修复并通过本地回归，已随 [PR #23](https://github.com/erenamochizuki/Moci-ShipPack/pull/23) 合入 `main`。

| 编号 | 已验证的行为 | 主要入口 |
|---|---|---|
| C1 | 临时碰撞、相位和透明度效果在接近或整备中结束，中止或出舱时不恢复过期效果。 | `Moci_RefitSession` |
| L1–L2 | 按有效甲板数选择母舰。起飞、集结和返航互斥，强制撤退释放整备泊位。 | `Moci_LaunchLifecycle`、`Moci_RefitPolicy` |
| S1–S3 | 全局插件只注册一次。跳过超限槽位后保留机师序号，按所属队长计算加成。自定义僚机刷新属性后再清零部署费。 | `Moci_CombatSquadCombatPlugin`、`Moci_CombatSquadPilotIntegration` |
| S4–S6 | 分轮记录参战和贡献，整场结算一次。独立任务无星区时用默认小队。CR 低于 10% 或队长失效时撤退。 | `Moci_CombatSquadBattleListener`、`Moci_RetreatModule` |
| S7–S8 | 混编费用随换机刷新。发布设置保留固定 1.5 倍，动态费用仅单独测试。关闭机师或自定义编队保留原配置。 | `Moci_DynamicDeploymentCalculator`、`Moci_CustomWingmanManager` |
| A1–A4 | 退款失败回滚，成交前复核报价，成交后上报失败不重复扣款。暂存僚机持有的联队能保存和恢复。 | `Moci_FighterMarketGuard`、`Moci_FighterLoadoutService`、`Moci_StoredWingmen` |

同批合入 Excelsior 的 88×88 贴图与舰体坐标调整、Zeta 缓存装配的装饰槽校验。已校验 6 张 PNG 的尺寸、数据和校验和。Zeta 注册通过重复初始化与 5 种错误输入测试。

### 验证记录

- 按 [构建指南](../CONTRIBUTING.md) 使用 JDK 17 和 Maven 重新打包。工作区 JAR 不入库。
- 本地运行 14 套回归脚本和 10 组 JAR 测试，范围有重叠。起降会话 161 项、起飞 85 项、编队 28 + 8 + 8 项、航空改装 556 项、市场守卫 104 项通过。
- `tools/` 下的本地测试夹具和 `.work/ms-squad-repairs/` 下的日志按仓库约定留在开发机。测试使用真实生产类和模拟游戏接口，未启动游戏或写入玩家存档。

## 第一、二阶段验收（按 2026-12-13 实测记录复核，2026-12-14 更新）

- [x] 佩涅罗佩飞行装甲期间返航，分别取消和正常出舱；透明度、碰撞与驾驶状态正常。实测记录 09。
- [x] 丰饶之主增援与返航并行、集结、低 CR 撤退和泊位复用。
- [x] 两支小队分轮自动结算。部署点、预备舰见 11，低 DP 换乘与二号机师见 13。
- [x] 有剩余敌舰的手操追击及伤害加成对照。机师与自定义小队切换后恢复原机体、机师和经验。
- [x] 改装报价、采购、卸载管理船插、退款及测试存档 A/B/A 交替读档。实测记录 15–18。
- [x] 原生售舰确认价与实际入账一致，原型联队、市场库存和部件返还量正确。
- [x] Excelsior 贴图和舰体边界、Zeta 改装与模拟战。实测记录 20–21。
- [x] 大和第 2 组 B 键切换。MCP 发送按键，核对按下、松开、实际模式与 HUD 截图。

BoxUtil 启动线程 NPE 属第三方依赖问题，根因证据与处理建议见 2026-12-14 记录；暂不作为 Moci 源码待修项。
