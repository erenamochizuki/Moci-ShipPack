# MS、起降、作战小队与航空中队修复进度

每轮在这里记录基线、复现条件、处理结果和还需进游戏确认的场景。可用 `git log --oneline -- docs/ms-squad-progress.md` 追溯每次更新。

## 2026-12-12 · 第三阶段

从 `92f500c` 接续，跟踪于 [PR #24](https://github.com/erenamochizuki/Moci-ShipPack/pull/24)。第二、三阶段都在 `codex/ms-squad-lifecycle`。离线验证已通过，游戏内验收待完成。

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
- [ ] 让受损 MS 进入整备，母舰在进度未满时阵亡或离场。观察机体能否恢复显示、碰撞和控制，撤退命令能否继续执行。另测尚在接近时母舰阵亡。
- [ ] 用带可分离模块的机体弹射、返航和取消，观察脱离模块是否仍被母机隐藏、拖回或移除。记录触发阶段与机体型号。
- [ ] 用两个测试存档分别保留不同的联队装配，其中一个存档把持有改装联队的舰船指派为僚机。依次加载 A、B、A，并重启后再读 A，归还僚机复核装配。无需删除或改写公共目录。

## 2026-12-12 · 第二阶段

基线为 [PR #23](https://github.com/erenamochizuki/Moci-ShipPack/pull/23) 合入 `main` 后的 `e2faa6e`。后续修复在 `codex/ms-squad-lifecycle`，已通过隔离回归，待实机确认。接续时先用 `git log --oneline main..codex/ms-squad-lifecycle` 核对分支差异。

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
- 优先实测单甲板接收返航期间呼叫增援，再测同装配预备舰、换乘和追击。重点记录原舰是否仍可部署、实际部署点、机师和泊位释放时间。未使用玩家存档，未同步游戏目录。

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

## 第一、二阶段游戏内待验收

- [ ] 佩涅罗佩飞行装甲期间返航，分别取消和正常出舱，核对透明度、碰撞、模块和驾驶权。
- [ ] 丰饶之主接收增援时尝试集结、返航和低 CR 撤离，确认泊位能再次使用。
- [ ] 两支小队先后参战和追击，换乘低部署点队长机，检查二号机师、费用、经验及同型号预备舰。
- [ ] 在测试存档里复核变价、出售、卸载、退款和暂存僚机的保存重载。
- [ ] 观察 Excelsior 贴图叠合和舰体边界，确认 Zeta 启动注册和装配界面正常。
