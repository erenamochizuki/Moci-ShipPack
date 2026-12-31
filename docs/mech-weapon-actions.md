# 柯西与刹帝利的武器协同及新机体接入指南

适用于 Starsector 0.98a、Moci Beta5.7 中文包和 MechLib 1.5.0。MechLib 1.4.3 没有本文使用的 `MechActionAPI`。

**同一条手臂一次只听一个动作指挥。** 柯西左手挥刀时，右手仍能射击。要展开双臂发射导弹，就得等两只手都空出来。机体每次推进时统一判断一次，各武器不用逐一询问其他武器正在做什么。

[怎样操作](#怎样操作) · [怎样选武器](#怎样选武器) · [给新机体接入](#给新机体接入) · [排查与验证](#排查与验证)

## 怎样操作

| 想达到的效果 | 操作 | 战斗中会看到什么 |
|---|---|---|
| 柯西左刀右枪 | 让步枪组自动开火，手动选军刀组，在近处挥刀 | 左手拔刀，右手可单持点射或照射，低速也可用。后台根据目标防护选射法，切回步枪仍保留手动选的 G 键档位 |
| 柯西手动打枪、自动挥刀 | 选步枪组，打开军刀组自动开火 | 近敌进入可斩范围时左手出刀。右手照常瞄准，后台军刀不会替玩家转向或加速 |
| 柯西恢复主动举盾 | 切出军刀组，等当前一招和收剑完成，让左臂空闲 | 有可拦截的来袭时，左臂重新举盾。挥刀时盾牌仍随手臂运动，实体碰撞依然有效 |
| 刹帝利单刀配枪 | 左右刀分组，关闭右刀自动，选左刀，打开手炮组自动 | 左刀挥斩时左炮禁火，右炮有射击机会就能开火。左右互换也适用 |
| 刹帝利双刀 | 两刀同组，或在上例中打开右刀自动跟刀 | 出招时两把可用的刀加入同一条连段。若只想用单刀，检查另一把刀是否开了自动 |

切组后，已开始的一招或一轮攻击会做完。换组会撤销原组尚未开始的续招。冲突期间点按又松开的新指令不会在几秒后突然补发，持续按住则可在交接后出手。过载、排幅、强制停火、部件损毁等仍可让动作提前结束。

## 怎样选武器

引擎武器组决定玩家按一次扳机时哪些武器想开火。**协同组**把本轮一起工作的成员合成一个候选，**互斥组**声明这个候选要占哪些部位。同一机体上，两个候选只要争用同一个部位，就要分先后。其他机体即使用了相同标签也互不影响。

| 动作 | 需要的部位 | 何时交还 |
|---|---|---|
| 柯西 `XI_SABER` | 左臂和躯干 | 手动选中即拔刀，收剑结束交还。后台有近战机会才拔刀 |
| 柯西 `XI_RIFLE` | 右臂。托枪要再取得左臂和躯干 | 辅助手忙时改用单持。已开始的双手射击或处决完成后再换手 |
| 柯西 `XI_MISSILE` | 双臂和躯干 | 有效挂架全部完成且收臂结束。扫描和离筒后的制导不占手 |
| 刹帝利 `NZ_SABER` | 本招用刀的手和躯干 | 一招结束后重新申请下一招。单纯查看军刀只占选中侧 |
| 刹帝利手炮 | 各自一只手 | 原生蓄力、连射结束后交还。左右炮可并射 |
| 两机 `CHEST` | 双臂和躯干 | 米加粒子炮从蓄力到收势占手，普通冷却不占手 |
| 柯西 `GUARD` | 空闲左臂 | 拿到许可后由实体盾脚本判断有没有需要拦截的威胁 |

**以柯西的 44 枚导弹为例。** 四个六联装、四个五联装共用 `XI_MISSILE`，只竞争一次。实机全弹发射为 44 枚。让一个六联装和一个五联装处于冷却后，另外六个挂架共发射 33 枚，冷却中的两管没有扣弹。每管的弹药和发射节奏仍独立计算。

已启动的动作先完成。新请求按手动操作（500）、有效近战（300）、重武器（200）、普通射击（100）的顺序竞争。步枪还可用低优先级保持瞄准。必需部位分配完，再尝试取得可选部位，最后处理优先级 0 的后备姿态。相同条件用机体优先表决定先后，持续争用却没能实际出手时给其他候选机会。

玩家手驾时，未选中的自动组仍可提交意图。按 U 交给自动驾驶后，机体按 AI 接敌规则判断。武器获准只表示可以尝试开火，原生 AI 仍有自己的选敌、瞄准和开火条件。

## 给新机体接入

### 1. 固定武器先用标签

在 [weapon_data.csv](../MociShipPack/data/weapons/weapon_data.csv) 的 `tags` 列追加下表内容。多个标签所在的 CSV 单元格要加双引号。保留原标签、`hints`、内置武器的 `SYSTEM` 和原生 `groupTag`。

| 武器 | tags 单元格示例 |
|---|---|
| 联装炮 A 的第一管 | `"Mech_WP_GROUP_1, Mech_WP_COOP_GUN_A"` |
| 联装炮 A 的第二管 | `"Mech_WP_GROUP_1, Mech_WP_COOP_GUN_A"` |
| 与 A 共用支架的武器 B | `Mech_WP_GROUP_1` |

A 的两管可共同获得许可，B 与 A 互斥。若 A、B 只是两把独立武器，都只填 `Mech_WP_GROUP_1` 即可。

- `Mech_WP_GROUP_` 可填多个，后缀可以是数字、`ARM_L`、`ARM_R`、`BODY` 或自定义名称。所有必需部位一次取得，不会只锁住一只手等另一只。
- `Mech_WP_COOP_` 每把武器最多一个。只有协同标签时不会自动与别的武器互斥。组内按本轮有效成员的最高优先级参选，成员数不加分。
- 后缀区分大小写。协同不会自动合并弹仓、指定同一目标、强制齐射或改写玩家的联动与交替设置。同步发射、互选弹种和连段仍由各自的脚本负责。

使用 MechLib 机体身份船插的舰船会自动识别声明。普通舰船可在自己的船插 `applyEffectsAfterShipCreation` 中调用 `org.moci.mechlib.api.MechActionAPI.installIfTagged(ship)`。

### 2. 可换装武器按槽位声明

如果换上任何枪都要占用右手，就把规则写在舰体的右手槽。这样无需改动其他船包的武器数据。

Moci 已在 [providers.csv](../MociShipPack/data/config/mechlib/providers.csv) 登记[配置文件](../MociShipPack/data/config/mechlib/moci_shippack.json)。在现有 `weaponActions` 对象中增加舰体条目。独立船包在自己的 `data/config/mechlib/providers.csv` 中填写 `modId,config` 表头及本包 ID 和配置路径。

```json
{
  "weaponActions": {
    "example_mech": {
      "priority": ["CHEST", "ARM_L_SOURCE", "ARM_R_SOURCE"],
      "slots": {
        "ARM_L_SOURCE": {"groups": ["ARM_L"]},
        "ARM_R_SOURCE": {"groups": ["ARM_R"]},
        "CHEST_MEGA": {"action": "CHEST", "groups": ["ARM_L", "ARM_R", "BODY"], "heavy": true}
      }
    }
  }
}
```

将 `example_mech`、槽位 ID 换成自己 `.ship` 中的实际值。`groups` 写后缀，与武器标签合并。`action` 指定动作 ID，优先于协同标签。两者都没写时，独立动作使用槽位 ID。`priority` 填动作 ID，`heavy` 将原生自动攻击提升到重武器档。D 舰继承未损坏型号的配置，独立皮肤使用自己的舰体 ID。

### 3. 需要控制姿态或自定义发射时接 Java

普通武器做到上一步就够了。只有需要脚本决定何时启动、用哪只手、何时收势的动作，才调用 `register`。它会接管同名动作的意图提交。

下面的例子给已有左臂动作加一道检查。让现有动作控制器实现 `Motion`，每舰初始化一次 `new Moci_LeftArmAction(ship, motion)`。控制器在动作开始时设置运行状态，直到收势完成才清除。保留原有的动画推进和异常中断处理。

```java
import com.fs.starfarer.api.combat.ShipAPI;
import org.moci.mechlib.api.MechActionAPI;

final class Moci_LeftArmAction implements MechActionAPI.Driver {
    interface Motion {
        boolean wantsToStart();
        boolean runningOrReturning();
        void start();
    }

    private final Motion motion;
    private final MechActionAPI.Action action;
    private boolean requested;

    Moci_LeftArmAction(ShipAPI ship, Motion motion) {
        this.motion = motion;
        MechActionAPI api = MechActionAPI.install(ship);
        action = api.register("example_left_arm", "ARM_L");
        api.addDriver(this);
    }

    public void collect(ShipAPI ship, float dt) {
        requested = false;
        if (motion.runningOrReturning()) {
            action.commit();
        } else if (motion.wantsToStart()) {
            requested = true;
            action.request(MechActionAPI.MELEE, "BODY");
        }
    }

    public void afterDecision(ShipAPI ship, float dt) {
        if (requested && action.isGranted()) motion.start();
    }
}
```

- **收集意图。** 在 `collect` 里判断目标和自身条件。若本轮只用部分挂架，用 `action.include(weapon)` 逐个指定本舰真实实例，每步重报。完全不调用时，脚本组默认包含所有成员。
- **取得许可。** `request` 追加本次必需部位。`prefer("ARM_L", "BODY")` 申请可整组让出的辅助部位。通过 `api.owner("ARM_L")` 判断是否真的拿到了左手。
- **执行和交接。** 在 `afterDecision` 获准后才启动动作。原生武器进入自身 `advance` 前就可能已采样扳机。只在实际执行和收势期间调用 `commit()` 续用上一步的许可。要从单手切换到双手，先结束旧动作，再重新申请。停止续用或在收集时调用 `release()` 即可释放。
- **防止重复推进。** `dt` 已是本舰时间。让原有回调和新控制器中的一处负责推进。动作脚本只写自己获准的部位，不清除其他系统的禁火标记。

现有实现可从 [MechActions](../src/xi/arsenal/MechActions.java) 读起。部分挂架齐射见 [PsychoSalvoCoordinator](../src/xi/arsenal/PsychoSalvoCoordinator.java)，双手选择见 [KshatriyaSaberCombo](../src/xi/arsenal/KshatriyaSaberCombo.java)，可选托枪见 [BeamRifleModes](../src/xi/arsenal/BeamRifleModes.java)。

## 排查与验证

按需读取 `MechActionAPI.status(ship)`。先看 `owners`，再查 `actions` 中的动作。例子是左手持刀、右手步枪获准时的一种可能结果。

```json
{"owners": {"ARM_L": "XI_SABER", "BODY": "XI_SABER", "ARM_R": "XI_RIFLE"}}
```

| 现象 | 先检查什么 |
|---|---|
| 找不到某个挂架 | `members` 是否有该槽位，标签大小写、舰体 ID、配置路径是否正确。未接入的武器查询 `api.isGranted(weapon)` 也会返回真 |
| 挂架在组内但没有射击 | 看 `participants`、`granted` 和 `reason`。获准后继续检查自动组、射界、弹药、冷却和原生 AI 目标 |
| 一直不能换动作 | 查 `committed`，确认控制器没有在冷却或等待下一招时反复续用。动态换装后可调用 `api.refresh()`，下步重新绑定。缓存挂架时检查 `action.bindingVersion()` |
| 有伤害但画面穿过装甲 | 核对 [XiSaberRenderer](../src/xi/arsenal/XiSaberRenderer.java) 和 [SaberOcclusion](../src/xi/arsenal/SaberOcclusion.java)。柯西使用盾牌、左右外甲和左右底座五张遮挡贴图，刹帝利使用每侧翼部的三张。仅调整原生 `renderOrderMod` 无法改变这次自绘的遮挡 |

按[构建说明](../CONTRIBUTING.md#构建)先更新 MechLib 和 Moci 中文包。两个仓库同级时，在 Moci 根目录运行以下离线检查。

```powershell
python ../MechLib/tests/test_actions.py
python scripts/test_psycommu.py
```

有 Moci Test Lab 的开发者可在 Lab 根目录运行 `node scripts/mech-actions-check.mjs auto`，用隔离战斗核对实际发射、命中和控制权交接。要复现上图，在 Lab 根目录用 PowerShell 运行以下命令。脚本会采集待机与外斩五个时点的画面，并检查脱盾和刹帝利双剑。

```powershell
$previousFilter = $env:MOCI_SABER_FILTER
try {
    $env:MOCI_SABER_FILTER = '^(双层肩甲|左盾脱落|刹帝利双剑)$'
    node scripts/xi-saber-check.mjs auto --no-video
} finally {
    $env:MOCI_SABER_FILTER = $previousFilter
}
```

在 `.lab/reports/` 查看报告及截图，重点检查外甲未覆盖的底座区域。只有刀刃实际经过该处的画面才能验证遮挡。手头有修复前后的两份同条件报告时，可在 Lab 用 `python scripts/xi-shoulders.py <旧报告.json> <新报告.json>` 重做本文的像素对照。遇到 `review_logs` 时分别核对加载期记录和战斗异常。
