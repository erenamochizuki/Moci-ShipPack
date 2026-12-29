# Moci 船插说明设计规范

面向 `moci_shippack`（Starsector 0.98a 中文发布包）的所有玩家可见船插说明。本规范综合了项目内两款标杆实现：

- [Moci_MobileSuitsIDcard.java](../src/data/hullmods/mobilesuit/adapter/Moci_MobileSuitsIDcard.java)：三色语义高亮、单行短句、按当前舰船动态显隐。
- [Moci_MissileReload.java](../src/data/hullmods/Moci_MissileReload.java)：红底警示栏、清晰分区标题、多舰级数据用原生表格呈现。

---

## 1. 适用范围

- **复杂 / 核心 / 内置特色船插**（含多项属性、条件规则、代价限制或多档/多舰级数值）：必须遵循本规范，使用 `addPostDescriptionSection(...)` 渲染。
- **单行开关 / 武器切换类船插**（20~35 字的单句说明）：保持简洁 CSV 描述即可，不必强行加标题或表格。

---

## 2. 推荐四段结构（按需裁剪）

1. **顶部导语与常驻纯数值属性（无小节标题、无 `#`）**
   - 复杂船插推荐在 `MociShipPack/data/hullmods/hull_mods.csv` 的 `desc` 列填写 `<Tooltip created in script>`，并在对应船插类重写 `shouldAddDescriptionToTooltip(...)` 返回 `false`（**漏写会把 `<Tooltip created in script>` 字面显示出来**），全部内容由 `addPostDescriptionSection` 统一三色渲染，避免顶部纯白 CSV 段落与下方彩色区视觉割裂。
   - **纯数值加减（如幅能容量/耗散、航速/机动、射程/射速/伤害增减、部署点与月维护消耗等常驻属性）一律直接写在顶部风味导语下方，不加 `特殊效果` 标题，也不用 `#` 前缀**。若某船插只有风味导语与常驻纯数值加减，则整张说明无需任何小节标题；只有真正的非纯数值特殊机制才放进下方的 `特殊效果` 等小节标题下。
   - **严禁把内部实现细节写给玩家看**：包括“隐藏外置导弹/挂点贴图外观”、“非装饰武器”、“本舰及子模块 / 模块需各自安装”等为保证视觉效果或多模块结算正确而做的底层工程处理，一律不得出现在玩家可见说明中。
2. **红底警示栏（仅存在重要坑点或硬性限制时使用）**
   - 用于高优先级提醒（如非直击不触发、重大副作用）：
   ```java
   tooltip.addSectionHeading("注意",
           new Color(255, 150, 150, 255),
           new Color(200, 0, 0, 150),
           Alignment.MID, opad);
   ```
3. **机制分区与单行短句（`addSectionHeading` + `addPara`）**
   - 使用 `tooltip.addSectionHeading("小节标题", Alignment.MID, opad)` 划分模块（`opad = 8f~10f`）。常用标题优先统一为 **`特殊效果`** 与 **`特殊规则`**（王牌机师系列可用 **`王牌特化`**）；仅在相位状态下生效的机制分区统一使用 `Moci_HullmodTooltip.addPhaseSectionHeading(tooltip, "特殊效果", opad)`（紫色相位标题）；仅在战术系统启动期间或启动瞬间生效的机制分区统一使用 `Moci_HullmodTooltip.addSystemSectionHeading(tooltip, "战术系统启动时生效", opad)`（塞克缪同款绿色标题），让玩家一眼区分生效条件。
   - **一条机制一行**（`pad = 3f`），单条尽量不超过 2 行，禁止 50 字以上的长复合句。涉及时间流速效果时直接写 `1.2倍 时流`，不写“本舰时流加速”或“本舰×A、世界/全局×B”等底层实现拆分。
   - 特殊效果与细则条目前缀统一使用黄色高亮的 `#`（格式串以 `"%s "` 开头并传入 `hl` + `"#"`），替代纯白 `- `，增强列表锚点。
4. **多档 / 多舰级数据表格（`beginTable` / `addRow` / `addTable`）**
   - 凡是按**舰级（护卫/驱逐/巡洋/主力）**、**武器尺寸（小/中/大）**或**多主动技能/多模式对比**给出的数值，**一律用原生表格**，不要在正文里拼 `10/15/20/30` 之类的斜杠串。
   - 表格列宽总和等于 `width`，推荐用 `Misc.getBasePlayerColor()`、`Misc.getDarkPlayerColor()`、`Misc.getBrightPlayerColor()`（无 `Sector` 时兜底默认蓝青色），行高 `20f`，并可为不同列传入 `Alignment.MID` 与语义颜色。
   - **间距控制**：`addTable("", 0, 6f)` 的第三个参数是表格**上方**间距；紧跟在表格**下方**的第一段 `addPara(...)` 必须使用 `opad`（`10f`）留出呼吸空间，不要用 `3f` 导致文字紧贴表格底边。
   - **避免孤立标点换行**：调整句式或字数，不要让 ` %s 。` / ` %s ，` 刚好落在行尾，防止空格触发换行把单个标点挤到下一行行首。
5. **底部限制 / 代价 / 动态状态**
   - 不兼容船插、惩罚项、S 插强化或按 `ship != null` 判定的当前生效状态收口在底部，无关条件不显示。

---

## 3. 三色语义高亮铁律

不要把所有高亮全部涂成同一种黄色。统一按以下语义区分：

| 颜色 | API | 用途 |
|---|---|---|
| **绿色（增益）** | `Misc.getPositiveHighlightColor()` | 正面数值加成、减伤、回复、免疫、特殊优势 |
| **红橙色（负面）** | `Misc.getNegativeHighlightColor()` | 代价、惩罚、衰减、禁用动作（如 `无法开火`）、互斥谓词 `不兼容` |
| **黄色（中性）** | `Misc.getHighlightColor()` | 机制名、技能名、客观状态/资源名词（如 `光束`、`相位`、`硬幅能`、`软幅能`、`幅能等级`）、其他船插名称（含不兼容列表中的船插名）、对象类型、触发条件、舰级名、时间/冷却等中性参数，以及列表前缀 `#` |

同一段需要混色时，使用 `tooltip.addPara(fmt, pad, new Color[]{...}, highlights...)`，且颜色数组长度必须与 `%s` 数量严格一致。

---

## 4. Starsector 中文高亮渲染硬规则

实机验证结论（违反会导致游戏内高亮直接失效变白字或换行断裂）：

1. **每个 `%s` 两侧必须有半角空格**
   - 正确：`过载时间缩短 %s ，主动排散速度提高 %s 。`
   - 错误：`过载时间缩短 %s，主动排散速度提高 %s。`（右侧紧贴中文标点，游戏内不亮）
   - 说明：`{%s}` / `}%s}` 依赖 `insignia15LTaa`、`insignia21LTaa` 汉化字库中 `{}` 透明字形的旧写法，换用其他字体或英文端会直接露出花括号；新改文案统一使用标准半角空格 ` %s `。
2. **引用原版或其他船插名称时，运行时动态读取译名**
   - 互斥、前置或冲突提示（含 `addPostDescriptionSection` 与 `getUnapplicableReason`）不要硬编码手写译名，统一调用 `Moci_HullmodTooltip.getModName(hullModId, fallback)`（底层读取 `Global.getSettings().getHullModSpec(id).getDisplayName()`），确保与游戏当前语言环境的真实译名完全一致。
3. **高亮词内部不要放空格**
   - 正确：`+10秒`、`1.25倍`、`+2档`、`2/1`
   - 错误：`+2 档`、`0.75 倍`、`10 / 15 / 20 / 30`（撞到行尾会被拆成两行，破坏观感与高亮）
4. **括号统一用英文半角 `()`**
   - 中文字库中的全角括号 `（）` 左右留白过宽且容易诱发异常折行，船插说明统一写 `(CR)`、`(最少 1发 )` 等英文半角括号。
5. **字库、文本管理与 CSV 百分号转义**
   - **人名与星系/天体名铁律**：凡在文案中提及人物姓名或星系、行星、空间站名称，一律使用英文原名，不得翻译为中文。
   - 禁止使用游戏位图字库缺失字符（见 [CONTRIBUTING.md](../CONTRIBUTING.md) 字符规范），改动后检查 8 套字库 0 缺字。
   - `hull_mods.csv` 的 `desc` 与 `sModDesc` 列在游戏内会走 `String.format`，凡在 CSV 描述中直接写出字面量 `%`（如 `15%%`）必须双写为 `%%`，否则悬停船插会直接报 `UnknownFormatConversionException`！
   - 新增或大改多段说明时，优先将文案集中维护在 `MociShipPack/data/config/Moci_Hullmod_Texts/Moci_Hullmod_Texts.json` 并通过 `Moci_TextLoader` 读取。

---

## 5. 标准代码模板

```java
@Override
public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
    return false;
}

@Override
public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize,
                                      ShipAPI ship, float width, boolean isForModSpec) {
    float pad = 3f;
    float opad = 10f;
    Color hl = Misc.getHighlightColor();
    Color good = Misc.getPositiveHighlightColor();
    Color bad = Misc.getNegativeHighlightColor();

    tooltip.addPara("核心增益提高 %s ，但冷却延长 %s 。",
            pad, new Color[]{good, bad}, "30%", "2秒");

    tooltip.addSectionHeading("按舰级结算", Alignment.MID, opad);
    // 统一走 Moci_HullmodTooltip.beginTable（无 Sector 自动兜底蓝青配色）；
    // 仅相位状态下生效的机制分区改用 Moci_HullmodTooltip.addPhaseSectionHeading(tooltip, "特殊效果", opad);
    Moci_HullmodTooltip.beginTable(tooltip, width,
            "舰船级别", 0.30f,
            "持续时间", 0.35f,
            "战备回复", 0.35f
    );
    tooltip.addRow(Alignment.MID, hl, "护卫舰", Alignment.MID, good, "+10秒", Alignment.MID, good, "+2%");
    tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);

    tooltip.addPara("%s %s %s 。", opad, new Color[]{hl, bad, hl},
            "#", "不兼容", Moci_HullmodTooltip.getModName(HullMods.SAFETYOVERRIDES, "安全协议超驰"));
}
```

---

## 6. 样板参考与改造进度

- **已完成按本规范改造（累计 68 个玩家可见复杂船插）**：
  - **样板（3 个）**：`Moci_excelsiorreactor`、`Moci_excelsior_maneuvers`、`Moci_phasedrive`（崇高无匹三件套）。
  - **P0 根治**：共享工具类 [Moci_HullmodTooltip.java](../src/data/hullmods/Moci_HullmodTooltip.java) 统一无 `Sector` 判空表格/标题配色与 `getModName(...)` 动态读取原版/模组译名；修复 `Moci_MissileReload`、`Moci_BTS`、`Moci_ArmorToHull` 无 `Sector` NPE 与表下间距。
  - **P1 批（23 个）**：超长 CSV 文字墙翻新（海牛 HWS、柯西/佩涅罗佩、狼王武装、大和/瞬岚/余烬、重力波天线/引力奔流、欧米伽引擎、不稳定弹药、连锁雷暴电容、高散射、I力场、激进改装、第十四战斗群等）。
  - **P2 批（21 个）**：中长纯 CSV 船插升级三色脚本说明（NTD、GN护盾、抗光束偏折涂层、裂隙排幅、雷暴调谐双件套、量子信号畸变器、第八/六十六军团、余烬王冠、原生种、零式武装、增压弹膛、米诺夫斯基飞行器、舰载机AI升级、抗光束涂层、制导雷达、先进装配、超合金装甲、超级弹仓）。
  - **P3 批（22 个）**：已有脚本的老复杂船插收口并改原生表格（实弹/能量武器协调系统、高速导弹挂架、紧急导弹工厂、高能聚焦、战机后备部署、开放式维修龙门架、广域作战雷达、货船改装航母甲板、塞克谬/生物传感器、赤色彗星、真红闪电、白狼、黑色三连星、熵抑制器、自适应武器系统、临界核反应堆、重力波接收器、相位潜射、磁流体控制系统、次元歪曲防壁）。
- **保持简洁不折腾**：单行武器/系统切换开关（`WeaponSwap_*`、`hiryu_system_*` 等）及自带专属动态面板的舰载 AI 系列。
