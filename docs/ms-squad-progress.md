# MS、起降、作战小队与航空中队修复进度

每轮在这里记录基线、复现条件、处理结果和还需进游戏确认的场景。可用 `git log --oneline -- docs/ms-squad-progress.md` 追溯每次更新。

## 2026-12-12 · 第一阶段

从 `2aecef3` 开始。15 组问题已修复并通过本地回归。下一步检查僚机生成时是否占用同型号预备舰、部署点结算时机，以及返航和初次弹射的状态交接。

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

### 游戏内待验收

- [ ] 佩涅罗佩飞行装甲期间返航，分别取消和正常出舱，核对透明度、碰撞、模块和驾驶权。
- [ ] 丰饶之主接收增援时尝试集结、返航和低 CR 撤离，确认泊位能再次使用。
- [ ] 两支小队先后参战和追击，换乘低部署点队长机，检查二号机师、费用、经验及同型号预备舰。
- [ ] 在测试存档里复核变价、出售、卸载、退款和暂存僚机的保存重载。
- [ ] 观察 Excelsior 贴图叠合和舰体边界，确认 Zeta 启动注册和装配界面正常。
