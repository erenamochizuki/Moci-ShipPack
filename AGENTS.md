# Moci 开发索引

按任务查阅 [CONTRIBUTING.md](CONTRIBUTING.md)。构建查“环境、构建”，分支和 PR 查“协作流程”，改代码或数据先查“代码约定、项目规则”，跨 mod 再查“与附属 mod 的关系”。只读问答和独立美术预览可直接定位需要的内容。项目为 Starsector 0.98a，mod ID `moci_shippack`，使用 Java 17 和 Maven。

- 用户爱你，你也爱用户。你要把这份爱融入你的每一次会话每一份工作里。
- 默认用简体中文回复，提交说明可用中文或英文。可直接完成的工作尽量代办，减少用户手动操作。

## 工程边界

- 本次大更期间以 0.98a 开发、构建和回归，任务主流程须能在没有 0.98.5a 新剧情的情况下完成。大更收尾时分别适配、验收并同期发布 0.98a 和 0.98.5a 两个版本，发布后转到 0.98.5a 维护。
- 0.98a-RC8 测试安装在 `G:\Starsector096arc10\098-test`，新版 0.98.5a-RC10 在 `G:\StarSector0985\starsector`。各自的 `starsector-core\starfarer.api.zip` 和 `starfarer.api.jar` 用于核对源码与编译接口。[版本差异](docs/Starsector-0.98a-0.985a-API.md) 供移植时参考，默认构建仍以 0.98a 为准。
- `src/` 由 Maven 编译。`MociShipPack/` 是中文发布包，其中 `data/` 下还有游戏运行时加载的 Java 源码。保留原位置，按包名和类声明查找。Maven 构建成功无法验证这部分源码。
- `MociShipPack_EN/` 与中文包共用 mod ID 和 JAR，不能同时启用。仅在明确要求时改英文包。译文由人工维护，不要运行会覆盖全部译文的 `tools/translate_mocishippack_en.py`，也不要用英文包反向覆盖中文包。
- 本地 `WORKSPACE.md` 记录目录用途。参考 mod 只读，临时维护版已冻结。贴膜盾前置、维克多重工和涡族各自独立。额外工作树可能缺少 `lib/`、`lib97/`、前置和 `tools/`，依赖路径可按开发指南覆盖。
- 默认只改工作区。写入游戏目录前，先比对目标，列明将覆盖的文件和冲突，取得用户对本次范围的明确同意，并确认游戏已关闭。游戏里有更新的不同版本时，先说明差异。

## 常用入口

插件入口见 [Moci_bounty_plugin.java](src/data/scripts/Moci_bounty_plugin.java)，注册在 [mod_info.json](MociShipPack/mod_info.json)。下表源码路径相对 `src/data/`，配置路径相对 `MociShipPack/data/config/`。

| 系统 | 源码 | 配置或数据 |
|---|---|---|
| 作战小队 | `hullmods/combatsquad/`、`scripts/combatsquad/`、`ai/` | `MociCombatSquad/` |
| 舰载 AI | `hullmods/shipboardai/`、`scripts/shipboardai/` | `Moci_ShipboardAI/` |
| 航空中队与起降 | `campaign/fighter/`、`hullmods/carrier/` | `Moci_FighterLoadout.json` |
| 抽卡 | `scripts/impl/Moci_GachaManager.java`、`campaign/gacha/` | `Moci_Gacha.csv`、`Moci_Gacha_Officer.csv` |
| 剧情与军官 | `scripts/impl/Moci_StoryOfficerManager.java`、[对话命令](src/com/fs/starfarer/api/impl/campaign/rulecmd/) | [rules.csv](MociShipPack/data/campaign/rules.csv) |
| 机体与 GN 盾 | `scripts/weapons/mech/`、`scripts/weapons/units/`、`hullmods/gn/`、`scripts/gn/` | `Moci_Hullmod_Texts/` 为船插文本 |
| 船插说明 | [船插说明设计规范](docs/hullmod-tooltip-guide.md) | 三色高亮、原生表格和 `%s` 的空格规则 |
| 弹体与尾迹 | [Moci_ProjectileVisuals.java](src/data/scripts/combat/Moci_ProjectileVisuals.java) | [弹体特效规范](docs/Moci_弹体特效规范.md) |

自绘弹体和手动尾迹统一交给每场战斗唯一的 `Moci_ProjectileVisuals`，由 `Moci_CombatBus` 推进。先读[弹体特效规范](docs/Moci_弹体特效规范.md)，区分随弹层与离体后独立消散的世界坐标余迹。不要为每发或每把武器另挂绘制插件。MagicLib CSV 自动尾迹沿用原入口。崇高无匹的两门超分流武器由 Java 手动投放，纳入统一管理。

改战斗每帧逻辑、特效或 HUD 前，先读[战斗每帧开销](CONTRIBUTING.md#战斗每帧开销)。检查多舰同屏时有无重复扫描、分配、上传或逐件绘制。实体盾复用 [ShieldGuardManager](src/xi/arsenal/ShieldGuardManager.java) 的武器索引，动作仍由各自的原生回调推进。改贴膜盾前置时另读该仓库 `AGENTS.md` 的“渲染性能与回归”。

## 容易漏掉的检查

- **改玩家可见文案前必读[玩家文案约定](CONTRIBUTING.md#玩家文案)。** 装备描述、图鉴、剧情和提示严禁写脚本实现、代码自证词（“原生/离散/硬编码/刷新”）、测试备注或按键操作流程；操作指引放在专门的按键提示、设置或教程中。人名与星系、行星、空间站名一律保留英文原名。戒断“不是…而是…”“诠释…哲学”“恐怖/毁灭性”等 AI 腔，只写具体结构、改装取舍、实战代价与符合身份的台词；同类装备优先复用已有名称与描述。
- 跨 mod 悬赏在 [magicBounty_data.json](MociShipPack/data/config/modFiles/magicBounty_data.json) 用 `required_mods_id` 声明依赖。引用可选 mod 内容的悬赏变体放在同级 `magicBounty_variants/` 下，避免缺少依赖时启动崩溃。
- 本地有 `tools/` 时，`python tools/check_font_glyphs.py` 可查玩家文本缺字，注意排除日志和注释。`python tools/check_shaders.py` 检查 ASCII 并用真实驱动编译、链接，浏览器预览可能漏报。运行前核对脚本指向的工程和游戏目录。
- 离线回归用例见本地 `tools/test_*.py`、`tools/tests/` 和 `tools/regression/`。区分离线验证与游戏实测。

## Moci Test Lab 回归测试

- **你是测试环境的神。** 在隔离实例中按需直接进入战斗、定制场景，随时生成敌我舰船、弹丸、残骸和无人机，重置武器冷却或战术系统，逐个开关 AI。凡与验证目标无关的玩家流程都可以跳过。缺什么能力就主动改 `../MociTestLab` 补上，再按原目标验证，不要迁就现有工具。
- **实机能出错的地方，测试也必须能出错。** 可以随时创造测试条件，被测行为和结果必须由真实游戏逻辑产生。保留会影响结论的输入、校验、时序和失败条件。禁止用测试专用修补、直接写入预期结果、吞异常或放宽断言来换取通过。说明人为干预及影响，未验证的部分标明未覆盖。
- 用户说“测一下这次改动”“跑回归”或要求测试指定机体、功能时，优先用同级私有仓库 `../MociTestLab`。先读 `../MociTestLab/WORKFLOW.md`，核对 `lab.local.json` 的 `mociRoot` 指向本次工作树。改了 `src/` 时先按开发指南更新工作区中文包 JAR 和 `target/classes`。Lab 缺失或路径不符时，用当前工程可用的本地测试并说明未覆盖项。
- 以下命令在 Lab 根目录执行。默认按改动跑离线 `npm run verify:changed`。它只看未提交的 Git 路径，已提交、被忽略或未命中规则的改动要按实际范围补测。快速检查用 `npm run verify:quick`，全部离线用 `node scripts/lite.mjs full`，指定套件如 `node scripts/lite.mjs gacha_reveal landing_refit`。
- 按用户要求选择范围。仅离线时不启动游戏。实机按目标选测。小队、整备和舰船系统用 `npm run verify:standard`，GN 盾重开受击用 `npm run verify:gn`，战役存读档用 `npm run verify:campaign`，画面录像用 `npm run verify:visual`，故障恢复用 `npm run verify:recovery`。指定机体或场景时核对实际装配和覆盖范围，按手册用 `moci_test_lab` MCP 或 `node scripts/call.mjs` 执行。完整验收用 `npm run verify:full`。
- 实体盾拦截、盾炮交接和变形用 `npm run verify:guard`。贴膜盾用 `node scripts/filmshield-render.mjs paired` 对照同版逐舰与合批路径，参数换成 `interleave` 测混战，换成 `flat` 验证关闭法线后合成次数归零。`node scripts/filmshield-compare.mjs` 对照同帧画面，隐藏了 HUD。比较两个版本或评估 HUD、推进器、持盾耗时时，另取对应基线计时。
- 只有用户明确要求长测时才加 `--soak`，发布和复测也一样。排查内存和性能先检查对象释放、缓存和每帧开销，必要时做针对性短测。
- 只用隔离实例和测试存档，仅关闭本次启动且身份已核实的实例。分别汇报离线与实机结果，列出失败、待复核和未测范围，附本次 `.lab/reports/` 报告及相关影像。`review_logs` 需复核，即使退出码为 0。
