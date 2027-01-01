# Moci 的随意之作 · Moci ShipPack

适用于 Starsector 0.98a。中文发布包位于 `MociShipPack/`，源码和构建说明见 [CONTRIBUTING.md](CONTRIBUTING.md)。[下载 Beta5.7.1 中文安装包](https://github.com/erenamochizuki/Moci-ShipPack/releases/tag/vBeta5.7.1)。请同时安装 [MechLib 1.5.0](https://github.com/erenamochizuki/MechLib/releases/tag/v1.5.0)、[贴膜盾前置 1.2.1](https://github.com/erenamochizuki/Moci-FilmShield/releases/tag/v1.2.1)、LazyLib、MagicLib、BoxUtil、GraphicsLib 及其依赖。升级前请备份存档，完整替换本体和 MechLib 目录，每个 Mod 只保留一份。

## Beta5.7.1 武器轮换与设置修复

- 修复夜莺、海牛、元祖高达、杰刚队长型与 Nu 高达切换武装后，旧武器留在货舱的问题。海牛右臂展开炮试装型也包含在内。
- 修复打开 LunaLib 军官设置页时的崩溃。

## Beta5.7 机体武器协同与抚子号改装

- 柯西可左手挥刀、右手持枪，步枪可在点射和照射之间切换。齐射时只有已就绪的导弹挂架参与发射。
- 刹帝利可以单刀配枪，也可以双刀连斩。手动旋斩时会跟随目标移动。
- 抚子 B 可在重力冲击和引力奔流之间换装。收炮时引力场在命中处坍缩，全部落空则在射程尽头引爆。
- 补齐武器图鉴，校正伤害与射击模式说明，精简抽卡背景、舰载 AI 图集和巨槌动作资源。

[武器互斥与协同说明](docs/mech-weapon-actions.md)介绍如何让柯西左刀右枪、让刹帝利在单刀与双刀之间切换，以及如何用标签、槽位或 Java 接入其他机体。

## Beta5.6.2 文案与船插说明

- 补齐 34 条图鉴档案，修订剧情、酒吧对话和悬赏文本。人名、星系和天体名称保留英文原名。
- 将 78 项船插和子系统说明集中到外部 JSON，修正数值、高亮和表格显示，清理重复的运行时脚本。
- 修复部分皮肤的图鉴引用、悬赏奖励 ID 和抽卡表数据。升级时请先移走旧版船包目录，再解压完整包，避免残留旧脚本。

## Beta5.6.1 修复

- 修复海牛 HWS 在盾炮瞄准或回正时，左盾被击毁可能导致战斗崩溃的问题。盾牌脱落后，盾炮会立即交还左臂，机体可继续战斗。
- 其他持盾机体也会在盾牌脱落后停止控制原盾牌。前置版本与 Beta5.6 相同。

## Beta5.6 更新

- 配套贴膜盾前置 1.2.0。支持实例化的显卡默认合并绘制舰体和武器，LunaLib 设置里可关闭贴膜法线，下一场战斗生效。
- 舰旁状态共用字体图集。I 力场浮条使用 I-Field，GN 力场破盾后只显示“重启中”。原生状态栏保留倒计时和充能进度。
- 实体盾臂共用一套持盾逻辑和战斗内武器索引，保留机体各自的变形、挥刀和手操动作。海牛 HWS 空闲时能举盾拦截，盾炮瞄准和回正期间优先控制左臂。
- 合并机体推进器的尾焰绘制。重力炮的汇聚光线到达终点后停止重复上传节点，淡出时间不变。
- 纯白骑士改用列阵版“暴走亡灵”，原系统保留为“暴走亡灵_旧”。
- 钢坦克和钢加农护卫舰的部署点、战后恢复补给及月维护补给从 8 分别调至 11 和 10。钢坦克战机版的装配点从 80 调至 45。
- 刃海的结构值从 5500 调至 5000，装配点从 180 调至 185，最高航速从 125 调至 135。

## Beta5.5 更新

- 钢坦克、钢加农、夏日花特装型和超级夏日花增加护卫舰版，在模拟器中可选。保留原战机和联队。两款炮击支援机也可为 RX-78 系列队长提供支援。
- 有盾的 MS、PT 和夏日花采用 360° 前盾。普通型、战机版和 ACE 型的基础盾效分别为 1.4、1.6 和 1.2。主角机、专用机和队长型使用 ACE 档。MA、原无盾和相位机体保留原设定。
- 刃海更新舰体贴图、法线、碰撞轮廓、武器与引擎位置。
- RX-78-2 的左右高能火箭炮改为单发 2000 高爆伤害，单发耗幅 200，冷却 5 秒。光束步枪单发耗幅 100，冷却 1 秒。三款武器均取消弹药上限。杰斯塔左臂导弹与高达火箭炮使用独立弹体，最高速度均为 1000。
- 搭配 MechLib 1.4.2 使用。队长机、NTD 和母舰查询统一使用 `AuraManager`。RX-0 主体入场时登记，共振与增强按名单变化更新。见[登记](src/xi/arsenal/UnicornSharedNtdHullmod.java)和[共振与增强](src/xi/arsenal/UnicornNtdEnhancement.java)。

## Beta5.4 更新

- 斩魂者加入动态披风、四式武器组和试机装配。雾牙龙提供三种机体、十二套预设，可在装配界面轮换武装。
- 手操巴巴托斯时，出招表随当前招式显示后续输入。巨锤命中且尾刃可用时会提示按住 S 再点右键追击。
- 崇高无匹调整相位吸收、近炸防御与自动分流的幅能预算。手动分流仍可冒险。“逆流”试飞将被击毁的增援计入结算。
- 米诺夫斯基粒子散布增加云层和跨区伤害判定。重力波天线和接收器增加覆盖边界与供能标记，修正后装接收器内置强化判定。
- 整理船插说明和参数表，修正 GN 力场回复数值显示，接入贴膜盾前置 1.1.1 的盾击判定。
- 接入 MechLib 1.4.1 的通用光环、战斗身份和舰船查询 API。队长机和 NTD 共振共用战斗管理器，返航整备、起飞母舰和炮塔停靠使用即时查询。

## Beta5.2 更新

新狼王接入爪击、可变锤、巨锤与巨剑动作。新增“猎杀雄狮”事件链和狮心王座，调整步枪与精神力浮游导弹，整理船插说明。浮游兵器支持按挂架或母舰调整出击速度、回充和攻击轮次。请同时更新 MechLib 的 JAR 和数据。

自绘弹体与手动尾迹由统一管理器处理，覆盖崇高无匹的六档加农炮和机枪。MagicLib 自动尾迹仍使用原有配置。雷神炮的扭曲效果在开火时注册。崇高无匹保留基础档弹体，重绘加农炮其余五档的光带、余迹与扭曲，最高档采用玫红色。分流目标使用紫色动态锁定框。

米诺夫斯基飞行器提供大气层适性，支持该接口的大气战插件可据此免除机动惩罚。浮游兵器现已区分发射指令与实际输出，子机和线控模块可以继承母舰的专用修正。默认武器伤害和射程保持不变。

## 使用与署名 / Use and attribution

Moci 有权授权的原创代码采用 [PolyForm Noncommercial License 1.0.0 + NO CLAUDE Exclusion](LICENSE)（保留非商业限制，并叠加源自 `MITNC-1.0` 的 NO CLAUDE 排除与文本/数据挖掘退出条款，明确排除 Anthropic, PBC 及其爬虫、模型与训练/评估流水线）。非商业 Mod（且不属于受排除方）可以调用接口。分发代码或编译结果时，向接收者提供完整的 [LICENSE](LICENSE) 文件，并保留 [NOTICE.md](NOTICE.md) 中的必需声明。中文说明也在该文件中。

Original code that Moci can license is offered under [PolyForm Noncommercial License 1.0.0 + NO CLAUDE Exclusion](LICENSE) (retaining noncommercial terms with an overriding NO CLAUDE exclusion and TDM opt-out adapted from `MITNC-1.0`, excluding Anthropic, PBC and its crawlers, models, and training/evaluation pipelines). Non-excluded noncommercial mods may use the APIs. When distributing covered code or binaries, provide the full [LICENSE](LICENSE) file and pass on the required notice in [NOTICE.md](NOTICE.md).

**Moci 的美术资源禁止商用。** 非商业 Mod 可直接引用玩家另行安装的 MechLib 中的贴图，无需申请。将原图或改图放进自己的 Mod 或补丁前，须先取得 Moci 明确的书面同意，免费发布也一样。

**Commercial use of Moci’s artwork is prohibited.** Noncommercial mods may reference textures directly from a separately installed copy of MechLib without asking. Including original or modified artwork in your own mod or patch requires Moci’s prior express written permission, even for free releases.

[素材使用许可 / Asset terms](ASSET-LICENSE.md) · [作者署名 / Credits](CREDITS.md) · [第三方声明 / Third-party notices](THIRD-PARTY-NOTICES.md)

本项目还包含第三方代码和基于其他作品制作的内容。请按文件来源核对使用条件。仅凭文件位于本仓库，无法判断是否可以另行分发。

This mod includes third-party code and adaptations of existing works. Check the terms for each source before redistributing its material.
