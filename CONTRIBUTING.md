# 参与开发指南

「Moci的随意之作」（mod id `moci_shippack`）的协作说明：环境搭建、构建、分支流程和项目规则。
使用 AI 编程工具的话，请让它按任务查阅本文件的相关章节（Codex 等工具会自动读根目录的 `AGENTS.md`，那里指向本文件）。

## 仓库里有什么

| 目录 / 文件 | 内容 |
|---|---|
| `src/` | Maven 编译的 Java 源码。`MociShipPack/data/` 下另有游戏运行时加载的 Java 脚本 |
| `MociShipPack/` | 中文版发布包：`mod_info.json`、`data/`、`graphics/`、`sounds/`。**`jars/` 不进 git**，由构建产物生成 |
| `pom.xml` | Maven 构建（依赖路径可配置，见下文） |
| `scripts/setup_libs.py` | 从游戏目录收集编译依赖 |

不在仓库里的：编译依赖 jar（`lib/`、`lib97/`）、贴膜盾前置（独立仓库/独立 mod）、英文版发布包、美术源文件与动作制作工具。
`.gitignore` 是白名单：根目录默认全部忽略，需要跟踪新的顶层目录时要在 `.gitignore` 里放行。

## 环境

- **JDK 17**（`release 17`）。用 JDK 21 编译产物也能运行，但会少一批 `Outer$1` 合成类，和正式发布的 jar 不一致，建议统一用 17。
- **Maven 3.8+**。
- **MechLib 1.5.0 或兼容后续版**。船包通过 `MechActionAPI` 协调武器与机体动作，并使用 `AuraManager`、`AtmosphereAPI`、`FunnelAPI` 和 `FunnelSortieStats`。先构建同级 `../MechLib` 工程，或将相应的 `MechLib.jar` 放入 `lib/`。可用 `-Dmoci.mechlib.jar=D:/path/to/MechLib.jar` 覆盖。游戏安装时同时更新 MechLib 的 JAR 和数据。内容注册见 `MociShipPack/data/config/mechlib/`，详见 MechLib 的 `docs/接入指南.md`。
- **Starsector 0.98a**，并安装这些前置 mod：LazyLib、MagicLib、LunaLib、GraphicsLib、BoxUtil、Nexerelin、**独立版 Moci的贴膜盾前置 1.2.0**（`moci_filmshield`，须包含 `ShieldProfile.Builder.nativeShieldArc` 接口）。

## 构建

```bash
# 1. 第一次：从游戏目录收集编译依赖到 lib/、lib97/（换了游戏版本或前置版本时重跑）
python scripts/setup_libs.py "D:/Games/Starsector"

# 2. 打包，产物是 target/moci-1.0-SNAPSHOT.jar
mvn package

# 3. 拷成发布包里的 jar（文件名固定）
#    target/moci-1.0-SNAPSHOT.jar  ->  MociShipPack/jars/MociShipPack.jar
```

- 依赖放在别处时，用命令行覆盖：`mvn package -Dmoci.lib=D:/x/lib -Dmoci.lib97=D:/x/lib97 -Dmoci.filmshield.jar=D:/x/FilmShield.jar`。
- 贴膜盾 jar：工作区里有同级目录 `Moci的贴膜盾前置/jars/FilmShield.jar` 时用它，没有时自动改用 `lib/FilmShield.jar`（`setup_libs.py` 会从游戏里拷过来）。
- VS Code 的 Java 插件会抢写 `target/classes`，偶尔导致 Maven 报 “Nothing to compile” 并打进不完整的类。出现奇怪的 `Unresolved compilation problem` 时，先 `mvn clean package`。
- 测试：把 `MociShipPack/` 放进游戏的 `mods/` 目录（文件夹名任意，例如 `Moci的随意之作`）。**替换 jar 前先关掉游戏**，运行中覆盖 jar 会导致 `NoClassDefFoundError … ZipFile invalid LOC header`。

## 协作流程

- **不要直接往 `main` 推送。** 每项工作开一个分支，完成后发 Pull Request 合进 `main`，由另一方审一遍再合。
- `main` 要始终能编译、能进游戏。PR 说明里写清楚改了什么、在游戏里测了哪些情况、哪些还没测。
- 一个 PR 只做一件事。数据表（`ship_data.csv`、`weapon_data.csv`、`hull_mods.csv` 等）多人同时改容易冲突，只改自己需要的行，不要整表重排或重新保存成别的格式。
- 合并前先 `git pull --rebase origin main`（或把 `main` 合进自己的分支）解决冲突，再提交 PR。

## 代码约定

- **直接改源码。** 不交付「上游 jar + 字节码补丁」，不用 ASM 等工具改编译后的 class；要改的行为直接写进对应的 `.java`。
- **不复制改名。** 不为了和旧版并存而复制出 `MociR95_*` 这类改名副本；直接改原类，数据文件里的类名保持不变。
- **包结构。** 新类按功能放进 `src/data/...` 下对应子包（`hullmods/<功能>/`、`scripts/weapons/<mech|units|melee|beam|...>/` 等），不要往根目录平铺。类名以 `Moci_` 开头；例外：`xi.arsenal` 包、`wolf` 包沿用各自的命名。
- **全限定类名写在数据里。** `.wpn`、`.ship`、`.system`、`hull_mods.csv`、`settings.json` 等引用的是完整类名，挪包或改名时要同步改数据，并用编译结果核对。
- **音效 ID** 用 `sounds.json` 里的现行名字；新增音效用 `moci_<类别>_<名字>` 小写格式（类别如 `wpn`、`fx`、`sys`、`gacha`、`oth`）。
- 不要往 `src/`、`MociShipPack/` 里放 `_old`、`_backup`、`- 副本`、`.bak`、PSD 等文件：`src/` 里的会被编进 jar，`MociShipPack/` 里的会随发布包发给玩家。旧版本靠 git 历史保留。

### Map 的返回值与写入权限

- 字段、参数和返回值优先声明为 `Map<K, V>`。创建对象时再按需要选择 `HashMap`、`LinkedHashMap` 等实现。需要保持遍历顺序时，在接口注释里写明。
- 公开查询方法不要直接返回内部可写的 Map。声明成 `Map` 或给字段加 `final` 都无法阻止调用方执行 `put`、`remove` 或 `clear`。需要修改状态时提供注册、更新或移除方法。引擎接口要求共享可写数据时，注明由谁维护、允许谁写入。
- 需要跟随内部变化时可返回只读视图 `Collections.unmodifiableMap(source)`。需要保留查询时的内容和顺序时可返回只读快照 `Collections.unmodifiableMap(new LinkedHashMap<>(source))`。允许调用方编辑草稿时，返回独立副本并说明修改如何生效。
- 上述做法只保护外层。值中含有可变的 Map、List 或配置对象时，逐层复制或在构造时固定内容。需要共享战斗实体引用时，说明哪些对象仍然是实时实例。
- 每帧逻辑复用内部数据。武器分组、固定方向等可在注册时缓存到所属舰船，保留后注册的入口。射程、朝向等动态值按需读取。参考 [雷达注册与查询](src/data/shipsystems/scripts/Moci_Lidararray.java)。

更新工作区 JAR 后可运行 `python scripts/test_ms_core.py`，检查快照隔离、嵌套集合、内部写入和雷达注册顺序。

### 机体武器互斥与协同

先看[操作示例、标签配置与 Java 接入](docs/mech-weapon-actions.md)。文末列出了自动开火、动作交接和肩甲遮挡的检查方法。

柯西与刹帝利使用 MechLib 1.5.0 的 `MechActionAPI`。在 `weapon_data.csv` 的 `tags` 中填写 `Mech_WP_GROUP_部位名` 表示占用，可以同时占用多个部位。填写同一个 `Mech_WP_COOP_动作名` 的武器按一次动作申请许可。保持原生 `hints`、`groupTag` 和玩家编组。可换装的手部武器在[船包注册表](MociShipPack/data/config/mechlib/moci_shippack.json)的 `weaponActions` 中按槽位声明。

- [MechActions](src/xi/arsenal/MechActions.java) 按舰在武器组之前收集意图并执行获准动作。原生武器由库预禁火。脚本动作在 `collect` 中申报参与者、必需及可选部位，在 `afterDecision` 后使用许可。已启动的动作续用至收势结束，下一招重新申请。
- 柯西的八个导弹挂架共享 `XI_MISSILE`，只计本轮有发射任务的挂架。步枪的两种射法共用 `XI_RIFLE`，左手忙时仍可单持。刹帝利的 `NZ_SABER` 按本次实际用刀的手申请，保留同组与自动跟刀规则。
- 接入示例见同级 MechLib 的 `docs/WeaponActions.md`。诊断时按需读取 `MechActionAPI.status(ship)`。离线运行 `python scripts/test_psycommu.py` 和 `python ../MechLib/tests/test_actions.py`。两个工作区 JAR 均更新后，在 MociTestLab 运行 `node scripts/mech-actions-check.mjs auto`。

### 战斗每帧开销

改 `advance`、`advanceAfter`、`render` 或 HUD 时，先算一帧要重复多少次。重点检查随舰数、武器数、在场弹丸数或字数增长的扫描、分配、上传和绘制提交。

| 改动 | 需要保留的做法 |
|---|---|
| 武器和模块查询 | 同一帧复用有效的名单，避免每个部件或绘制通道各调一次 `getAllWeapons()`、`getChildModulesCopy()`。跨帧缓存武器名单时，换舰体或变体要重建，同一变体增删武器也要能刷新。位置、朝向、损坏、显隐和动态射程在使用时读取。离场或战斗结束后清理实体引用。 |
| 实体盾选敌 | 每场战斗通过 [ShieldGuardManager](src/xi/arsenal/ShieldGuardManager.java) 共享武器索引。先筛开火或蓄力状态和炮口方向，再查动态射程。各盾臂保留自己的查询范围、遍历顺序和截断上限。 |
| 实体盾动作 | 在武器原生 `advanceAfter` 中调用 [AdaptiveShieldGuard.applyAfter](src/xi/arsenal/AdaptiveShieldGuard.java)，保留本舰时流和盾炮、挥刀、变形等动作优先级。写姿态前复核盾牌仍挂在对应槽位。 |
| 特效与舰旁文字 | 先判断可见性。图层、材质和混合状态兼容且遮挡顺序不变时合批，按批次保护和恢复 GL 状态。[推进器的 `drawFlames`](src/data/scripts/weapons/render/Moci_Kratogen_EngineSimulator.java) 一次画完同一喷口的六束尾焰。[Moci_FieldLabel](src/data/scripts/gn/Moci_FieldLabel.java) 复用字体图集和固定文字排版。缓存动态文字时要限制条目数。 |
| 几何数据上传 | 复用缓冲。几何定型且最后一次上传成功后，停止重复上传。提交失败要能重试。继续推进淡出和材质动画，到期释放资源。参考[重力炮汇聚光线](src/data/scripts/weapons/gravity/Moci_GravityCannonChargeGlow.java)的 `AccretionTrailWrapper`。 |

视口裁剪只跳过绘制，仍按原时序推进动画和战斗逻辑。优化要保留特效数量、外观、拦截时机和伤害结算。是否采用 GPU 实例化看实际瓶颈和兼容性，保留可用的回退路径。

**评审与验证**

- 新增高频逻辑时，在 PR 里说明调用频率、哪些对象增多会放大开销、哪些工作可以复用。新增缓存要说明由谁维护、何时失效和清理。
- 能稳定计数的重复工作，优先用回归测试约束调用次数。例如 `python scripts/test_ms_core.py` 会运行 [ShieldGuardRegression](scripts/tests/ShieldGuardRegression.java)，检查两个防御者查询同一敌舰时只取一次武器名单，炮口朝向不符时不查射程。
- 先验证行为和画面。改选敌时给定相同输入，对照目标和触发时机。改绘制时对照同帧画面，检查遮挡、边缘和回退。核对可见部件数、实际命中数等，避免把漏画、漏判当成收益。
- 报告提速时注明基线与改动版本，固定装配、镜头、画质、帧率上限和垂直同步设置。预热后尽量同场交替采样，截图放在计时段外。多舰固定场景和 AI 混战分开报告。
- 按改动列出每帧扫描或绘制提交次数、相关回调耗时和整帧耗时（含 P95）。GPU 时间与回调时间可能重叠，不能相加。未计时就说明未测，历史帧率和批次数不作为统一门槛。

### 玩家文案

面向所有玩家可见文本（图鉴 `descriptions.csv`、武器与舰船表、船插说明、战役对话与悬赏、战斗状态栏与提示）。船插排版另见[船插说明设计规范](docs/hullmod-tooltip-guide.md)。

- **语境与锚点**：沿用英仙座冷硬军工档案与黑色幽默口吻。大崩塌后无跨星系“星网”（仅有星系内中继器与速子数据平板），旧时代称“人之领时期 / 旧世代”而非泛称“古代”。**人名与星系、行星、空间站名称一律保留英文原名**（如 `Philip Andrada`、`Askonia`、`Von Braun`），禁止音译；统一术语（`幅能`、`星币`、`泽克诺瓦`、`作战小队`）。同类装备先核对并复用已有名称、通用描述与真实数值。
- **严禁工程泄露与越界教程**：不写脚本实现、代码自证黑话（`原生发射`、`离散光束`、`真实步枪`、`硬编码`、`刷新`、`BUFF`、`塞满武器槽`）、调试开关或分镜批注；不残留 `机体_部位` 下划线占位名、尾部空格或 `主要作用：未知`。装备图鉴与背景介绍不写按键教学或逐步动作演示；按键、编组与操作顺序放在专门的操作提示、设置或教程中。
- **反 AI 腔硬禁令（写完逐句自检）**：
  - **禁套路句式**：禁用“不是 A，而是 B / 并非…而是…”“对 X 而言从来不是…”“与其说…不如说…”“有人在 A，有人在 B，还有人…”“不仅…更…”叠用。
  - **禁申论拔高与水词通胀**：禁用“诠释着…哲学”“精神图腾”“科技梦魇”“标杆之作”“无不体现着”“击碎刻板认知”“恐怖的”“毁灭性的”“令人战栗”“威力巨大，能爆发出惊人的威力”，禁用感叹号怼脸煽情，禁用“这个武器 / 会被…所影响 / 你被告知”等生硬翻译腔。
  - **用事实、代价与台词替代形容词**：装备只写**物理结构（膛压、磁约束、供弹/散热）、改装来历与实战代价（幅能负荷、射界、装填真空）**；剧情与悬赏用**符合身份的直接对白、番号与账单细节**推进，禁止用零台词的工单摘要或“他军事素养极高”式旁白按头总结。
  - **正反对照**：
    - 差（AI 腔）：*“这门主炮追求的不是单纯的火力，而是极致的压制哲学，其恐怖的光束能造成毁灭性打击，成为撕裂防线的标杆之作！”*
    - 好（本包标杆）：*“直连中央主反应堆的脊轴高能主炮。激发回路本身并不算繁复，但唯有将整艘无畏舰的龙骨与电网都围绕炮身排布，才能承受单次齐射时的峰值功率。”*
- **字段边界与高亮校验**：
  - **LunaLib 设置** [LunaSettings.csv](MociShipPack/data/config/LunaSettings.csv) 的 `fieldDescription` 中，百分比统一写全角 `％`（如 `75％，`）。批量整理标点时保留全角百分号。LunaLib 用空参数调用 `addPara` 格式化说明，单个半角 `%`（如 `75%，`）或占位符 `%s` 都会导致打开对应设置页时崩溃。改完运行 `rg -n '%' MociShipPack/data/config/LunaSettings.csv`，确认说明列没有半角百分号。
  - **武器表** `weapon_data.csv`：`primaryRoleStr` 优先沿用原版标准短词（`反护盾`、`反装甲`、`通用`、`点防御`、`打击`、`终结打击`、`远程支援`、`鱼雷`、`近战`），机制细节放入 `customPrimary` / `customAncillary` 且数值须与代码/CSV 一致。
  - **战术系统** `descriptions.csv`（`SHIP_SYSTEM`）：`text1` 写完整战术效果与代价（不写按键教学或分镜外观说明），`text2` 必填分类标签（`进攻`、`防御`、`特殊`、`移动`、`防御/移动`、`战术`、`旅行驱动`），`text3` 必填供舰船悬浮窗显示的一句精炼摘要（不留空、不原样塞入百字长文）；战斗左下角 `StatusData` 与准星提示 `getInfoText` 统一用简明中文，不留英文占位词。
  - **高亮与字库**：所有 `%s` 两侧必须留半角空格（` %s `）并与高亮项数量严格相等；`hull_mods.csv` 字面量 `%` 双写为 `%%`；改完运行 `python tools/check_font_glyphs.py` 确认 0 缺字。

## 项目规则

- **自绘弹体与手动尾迹共用一个管理器。** 按[弹体特效规范](docs/Moci_弹体特效规范.md)区分随弹层和路径余迹，都交给 `Moci_ProjectileVisuals`。MagicLib 的 CSV 自动尾迹保持原有入口。崇高无匹两门超分流武器由 Java 手动发射尾迹，纳入统一管理。
- 编写玩家可见的船插说明时，按[船插说明设计规范](docs/hullmod-tooltip-guide.md)处理三色高亮、表格和 `%s` 两侧的空格。
- **内置武器的 `hints` 必须包含 `SYSTEM`。** 新增或修改舰体、皮肤、内置槽装配方案或脚本注册的内置武器时，核对本 mod 的 `data/weapons/weapon_data.csv`，保留原有瞄准、点防御和开火提示。可自由拆装的预装武器使用普通武器 ID；同一火炮兼有内置和可拆装用途时，内置版单独注册 ID，可复用贴图和弹体。
- **禁止用 `devMode` 当开关。** 不要用 `Global.getSettings().isDevMode()`（或 `ENABLE_DEBUG_LOGS || devMode`）控制功能、关键逻辑或排查日志。需要常驻排查日志时，用项目内的明确开关或专用日志前缀（例如 `[MOCI-ENGINE]`）。
- **反射能不用尽量不用。** 先找公开 API 的做法。游戏会拦截 mod 使用 `java.lang.reflect`（编译能过，进游戏才报 `SecurityException: File access and reflection are not allowed to scripts`）。非用不可时走 `java.lang.invoke.MethodHandles`（`Moci_Util` 里有现成写法），并做好查找失败时的降级，不能让战斗崩溃。
- **混淆的类、字段、方法能不用尽量不用**（`com.fs.starfarer.*` 实现类里 `Ó00000`、`o00000`、`W` 这类名字）。游戏版本更新会让混淆名变化，届时功能失效或报错。非用不可时集中写在一处，注明依赖的游戏版本（当前 0.98a），查找失败要降级并写带前缀的日志。
- **武器效果类的 `init` 遇到非专用槽位不能抛异常。** 改成不绑定、保持不工作，`advance` 等后续回调对未绑定的实例直接返回。游戏的 `createFakeWeapon` 会用 ID 为 `blah` 的假槽位构造武器并调用 `WeaponEffectPluginWithInit.init`，原版和其他 mod 都会用它（AshLib 在标题画面对全部武器这么做），这时抛异常会让游戏直接崩溃。参考写法：`xi.arsenal.ZetaRearRocketEffect`、`xi.arsenal.ZetaWristMount`。
- **不要用 `try/catch` 把异常吞掉让游戏继续跑。** 宁可崩溃，出问题时能立刻看到并定位；吞掉异常只会让问题变成“某个效果不声不响地停了”，更难排查。要解决某个崩溃，就去修导致异常的根因（比如上一条：让 `init` 正确处理假槽位）。
- **游戏里显示的文字只能用字库里有的字符**，否则显示成 `?`。适用于状态栏、HUD、对话、提示等显示给玩家的字符串和 `MociShipPack/data` 里的文本；日志和注释不受限。
  - 不要用：全角空格、全角 `＋` `｜`、`「」『』《》`、箭头 `→←↑↓`、`✓✗` 等符号和表情、`± ² ≥ ≈`、数学减号 `−`、短破折号 `–`、零宽字符，以及部分生僻字（已知 `晖`、`內`、`舾`、`舯`）。
  - 可以用：半角空格、`+`、`|`、`“”` `‘’` `【】`、`·`、`×` `÷`、`～`、`°`、`％`、`—`、`…`，以及常用中文标点 `：；，。！？（）、`。
- **着色器文件（`MociShipPack/data/shaders/*.frag`、`*.vert`）只能写 ASCII，注释也用英文。** 游戏按 UTF-8 读入，中文注释会让 NVIDIA 驱动编译失败（`syntax error, unexpected $undefined`），整段特效不显示，游戏日志里是 `[MOCI_SHADER] Compile failed`。
- **能写成乘法就不用除法。** 着色器和每帧都跑的代码（`advance`、`render`、逐像素、逐粒子）里，除以常数直接写成乘它的倒数（`x / 90.0` 写成 `x * 0.0111111`）；除数是变量但在一段计算里重复用到时，先算一次倒数再乘。除法明显慢于乘法，片段着色器里每个像素都要算一遍。
- **比较距离用平方，不开方。** 只是判断“够不够近”“在不在圈里”时，比较距离的平方（`dot(v, v) < r * r`，Java 里 `MathUtils.getDistanceSquared` 或 `dx * dx + dy * dy`），不要先 `length` / `sqrt` 再比。只有距离本身要参与线性计算（比如环的位置 `d - r`）时才开方。
- **数据驱动优先。** 作战小队、舰载 AI、抽卡等系统读 `MociShipPack/data/config/` 下的 CSV/JSON，新增条目优先改配置而不是改代码。
- 不考虑旧存档兼容。

## 与附属 mod 的关系

维克多重工（`moci_shippack_expand_vectorindustries`）和涡族（`MociShipPackExpand_VortexClan`）是独立 mod，不在本仓库。往本体删改内容前，先确认这两个 mod 没在用；附属 mod 的文本不能和本体放在同一路径（游戏同路径只读一份）。
