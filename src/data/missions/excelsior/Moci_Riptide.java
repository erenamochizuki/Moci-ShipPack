package data.missions.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.AdmiralAIPlugin;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetGoal;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import org.lwjgl.input.Keyboard;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/** 逆流试飞。仅由独立战役的 MissionDefinition 挂载。 */
public final class Moci_Riptide extends BaseEveryFrameCombatPlugin {
    private record Wave(String name, int points, String... variants) {}

    private static final Wave[] WAVES = {
            new Wave("征伐", 20, "lasher_Assault"),
            new Wave("锤头", 30, "hammerhead_Balanced"),
            new Wave("美杜莎", 50, "medusa_Attack"),
            new Wave("双美杜莎", 75, "medusa_Attack", "medusa_Attack"),
            new Wave("破甲与双锤头", 100, "sunder_Assault", "hammerhead_Balanced", "hammerhead_Balanced"),
            new Wave("双美杜莎、锤头与破甲", 125, "medusa_Attack", "medusa_Attack",
                    "hammerhead_Balanced", "sunder_Assault")
    };
    private static final float EDGE = 4800f;
    private static final float INTERVAL = 5f;
    private static final float CHOICE_TIME = 10f;
    private static final Color GOLD = new Color(255, 201, 114);

    public static void define(MissionDefinitionAPI api) {
        api.initFleet(FleetSide.PLAYER, "", FleetGoal.ATTACK, false);
        api.initFleet(FleetSide.ENEMY, "ISS", FleetGoal.ATTACK, true);
        api.setFleetTagline(FleetSide.PLAYER, "美不胜收 · 分流原型");
        api.setFleetTagline(FleetSide.ENEMY, "试飞靶场 · 轮换拦截队");
        api.addBriefingItem("依次击败征伐、锤头与美杜莎，分别获得 20、30、50 分。");
        api.addBriefingItem("满 100 分立即解锁势力争霸的美不胜收开局。");
        api.addBriefingItem("达标后按 Y 挑战困难三波，或等待 10 秒以胜利结束。");
        api.addToFleet(FleetSide.PLAYER, Moci_RiptideUnlock.VARIANT, FleetMemberType.SHIP, "美不胜收", true);
        api.defeatOnShipLoss("美不胜收");
        api.addToFleet(FleetSide.ENEMY, WAVES[0].variants[0], FleetMemberType.SHIP, false);
        api.initMap(-EDGE, EDGE, -EDGE, EDGE);
        api.getContext().setStandoffRange(3200f);
        api.getContext().fightToTheLast = true;
        api.getContext().aiRetreatAllowed = false;
        api.addPlugin(new Moci_Riptide());
    }

    private enum Stage { DEPLOY, FIGHT, INTERMISSION, CHOICE, FINISHED }
    private CombatEngineAPI engine;
    private ShipAPI prototype;
    private final List<ShipAPI> opponents = new ArrayList<>(4);
    private final List<FleetMemberAPI> reserves = new ArrayList<>(4);
    private Stage stage;
    private int wave;
    private int score;
    private float deploymentCR;
    private float remaining;
    private int displayedSeconds;
    private String title;
    private String detail;

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        prototype = null;
        opponents.clear();
        reserves.clear();
        wave = score = 0;
        stage = Stage.DEPLOY;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (stage == Stage.FINISHED || engine.isCombatOver() || engine.isPaused()
                || !engine.isMission() || engine.isSimulation() || engine.isInMissionSim()) return;
        if (stage == Stage.DEPLOY && !deployed()) return;
        if (!prototype.isAlive() || !engine.isEntityInPlay(prototype)) {
            finish(FleetSide.ENEMY);
            return;
        }
        if (stage == Stage.FIGHT) {
            if (waveCleared()) completeWave();
        } else {
            remaining -= amount;
            if (remaining <= 0f) {
                if (stage == Stage.CHOICE) finish(FleetSide.PLAYER);
                else deployNextWave();
            }
        }
        if (stage == Stage.FINISHED) return;
        if (stage != Stage.FIGHT) countdown();
        engine.maintainStatusForPlayerShip(this, null, title, detail, false);
    }

    // 等双方真正部署，不能把部署界面、整备模拟或空战场算作清场。
    private boolean deployed() {
        ShipAPI first = null;
        for (ShipAPI ship : engine.getShips()) {
            if (ship.getOriginalOwner() == 0 && "Moci_excelsior".equals(ship.getHullSpec().getHullId())) {
                prototype = ship;
            } else if (ship.getOriginalOwner() == 1 && "lasher".equals(ship.getHullSpec().getHullId())) {
                first = ship;
            }
        }
        if (prototype == null || first == null) return false;
        engine.setDoNotEndCombat(true);
        var fleet = engine.getFleetManager(FleetSide.ENEMY);
        fleet.getTaskManager(false).setPreventFullRetreat(true);
        // 预告下一波的真实舰只，避免空场触发引擎的“敌方已被击败”。到点才由本任务部署。
        fleet.getAdmiralAI().setDelegate(new AdmiralAIPlugin.AdmiralPluginDelegate() {
            @Override public void doAdditionalInitialDeployment() {}
            @Override public boolean allowedToDeploy(List<FleetMemberAPI> chosen, FleetMemberAPI member) {
                return !reserves.contains(member);
            }
        });
        deploymentCR = first.getCRAtDeployment();
        opponents.add(first);
        beginFight();
        return true;
    }

    private void beginFight() {
        stage = Stage.FIGHT;
        String mode = score >= Moci_RiptideUnlock.TARGET ? "困难" : "试飞";
        title = mode + " · 第 " + (wave + 1) + " 波 · " + score + " 分";
        detail = WAVES[wave].name + "  +" + WAVES[wave].points;
        if (wave + 1 < WAVES.length) {
            var fleet = engine.getFleetManager(FleetSide.ENEMY);
            for (String variant : WAVES[wave + 1].variants) {
                FleetMemberAPI member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, variant);
                member.setOwner(fleet.getOwner());
                // 工厂新建的独立成员没有船员，战备会按缺员比例降至零。按首波的标准备战。
                member.getCrewComposition().setCrew(member.getNeededCrew());
                member.getRepairTracker().setCR(deploymentCR);
                reserves.add(member);
                fleet.addToReserves(member);
            }
        }
    }

    private boolean waveCleared() {
        for (ShipAPI ship : opponents) {
            if (ship.isAlive()) return false;
        }
        return true;
    }

    private void completeWave() {
        int previous = score;
        score += WAVES[wave].points;
        title = "试飞积分 · " + score;
        displayedSeconds = -1;
        if (previous < Moci_RiptideUnlock.TARGET && score >= Moci_RiptideUnlock.TARGET) {
            // 必须先写入达标记录，再允许进入困难。不能等本局结算：加赛可能战败或主动退出。
            boolean saved = Moci_RiptideUnlock.save(score);
            title = saved ? "100 分 · 开局已解锁" : "100 分 · 记录未保存";
            message(saved ? "已解锁美不胜收！按 Y 挑战双美杜莎，或等待 10 秒返航。"
                    : "试飞合格，但保存失败。请检查存档目录。");
            stage = Stage.CHOICE;
            remaining = CHOICE_TIME;
        } else if (wave == WAVES.length - 1) {
            message("全波次通过！试飞积分：" + score);
            finish(FleetSide.PLAYER);
        } else {
            stage = Stage.INTERMISSION;
            remaining = INTERVAL;
        }
    }

    private void countdown() {
        int seconds = (int) Math.ceil(remaining);
        if (seconds == displayedSeconds) return;
        displayedSeconds = seconds;
        detail = stage == Stage.CHOICE ? "Y 挑战困难 | " + seconds + " 秒后返航"
                : seconds + " 秒后 · " + WAVES[wave + 1].name;
    }

    @Override
    public void processInputPreCoreControls(float amount, List<InputEventAPI> events) {
        if (stage != Stage.CHOICE || engine.isPaused() || engine.isUIShowingDialog()
                || engine.getCombatUI().isShowingCommandUI()) return;
        for (InputEventAPI event : events) {
            if (!event.isConsumed() && event.isKeyDownEvent() && !event.isRepeat()
                    && event.isUnmodified() && event.getEventValue() == Keyboard.KEY_Y) {
                event.consume();
                stage = Stage.INTERMISSION;
                remaining = 3f;
                displayedSeconds = -1;
                message("困难挑战开始。");
                return;
            }
        }
    }

    private void deployNextWave() {
        opponents.clear();
        wave++;
        Vector2f center = prototype.getLocation();
        // 从场内一侧来袭，靠近边界也给玩家留出退路；多舰展开而非叠在同一点。
        float angle = (float) Math.toDegrees(Math.atan2(-center.y, -center.x));
        var fleet = engine.getFleetManager(FleetSide.ENEMY);
        for (int i = 0; i < reserves.size(); i++) {
            float bearing = angle + (i - (reserves.size() - 1) * 0.5f) * 32f;
            Vector2f position = findEntry(center, bearing);
            float facing = (float) Math.toDegrees(Math.atan2(center.y - position.y, center.x - position.x));
            ShipAPI enemy = fleet.spawnFleetMember(reserves.get(i), position, (facing + 360f) % 360f, 0f);
            enemy.setCRAtDeployment(deploymentCR);
            enemy.setCurrentCR(deploymentCR);
            if (enemy.getShipAI() == null) enemy.resetDefaultAI();
            opponents.add(enemy);
        }
        reserves.clear();
        beginFight();
    }

    private Vector2f findEntry(Vector2f center, float bearing) {
        Vector2f point = new Vector2f();
        Vector2f best = new Vector2f();
        float bestGap = -1f;
        for (int step = 0; step < 24; step++) {
            double radians = Math.toRadians(bearing + step * 15f);
            point.set(center.x + 1800f * (float) Math.cos(radians), center.y + 1800f * (float) Math.sin(radians));
            if (Math.abs(point.x) > EDGE - 250f || Math.abs(point.y) > EDGE - 250f) continue;
            float gap = Float.MAX_VALUE;
            for (ShipAPI ship : engine.getShips()) {
                float dx = ship.getLocation().x - point.x;
                float dy = ship.getLocation().y - point.y;
                gap = Math.min(gap, dx * dx + dy * dy);
            }
            if (gap >= 450f * 450f) return point;
            if (gap > bestGap) {
                best.set(point);
                bestGap = gap;
            }
        }
        return best;
    }

    private void finish(FleetSide winner) {
        stage = Stage.FINISHED;
        var fleet = engine.getFleetManager(FleetSide.ENEMY);
        for (FleetMemberAPI member : reserves) fleet.removeFromReserves(member);
        reserves.clear();
        engine.setDoNotEndCombat(false);
        engine.endCombat(2f, winner);
    }

    private void message(String text) {
        engine.getCombatUI().addMessage(0, GOLD, text);
    }
}
