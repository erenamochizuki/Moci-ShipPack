package data.missions.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.AdmiralAIPlugin;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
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
    record Threat(String variant, int points) {}
    // 首舰已由任务登记；增援保留实际部署的成员，结算时才能匹配引擎记录的战损。
    private record Opponent(ShipAPI ship, Threat type, FleetMemberAPI reinforcement) {}
    private record Tier(int threshold, int limit, float interval, Threat... roster) {}

    private static final Threat LASHER = new Threat("lasher_Assault", 100);
    private static final Threat WOLF = new Threat("wolf_Assault", 125);
    private static final Threat BRAWLER = new Threat("brawler_Assault", 150);
    private static final Threat HAMMER = new Threat("hammerhead_Balanced", 200);
    private static final Threat SUNDER = new Threat("sunder_Assault", 200);
    private static final Threat MEDUSA = new Threat("medusa_Attack", 250);
    private static final Threat TEMPEST = new Threat("tempest_Attack", 200);
    private static final Threat FALCON = new Threat("falcon_Attack", 325);
    private static final Threat EAGLE = new Threat("eagle_Balanced", 400);
    private static final Threat AURORA = new Threat("aurora_Assault", 500);
    private static final Threat CHAMPION = new Threat("champion_Elite", 500);
    private static final Threat HYPERION = new Threat("hyperion_Attack", 325);
    private static final Threat ODYSSEY = new Threat("odyssey_Balanced", 750);
    private static final Threat ONSLAUGHT = new Threat("onslaught_Elite", 850);
    private static final Threat PARAGON = new Threat("paragon_Elite", 1000);

    // The opening roster totals 1000 in any kill order. The Medusa is the first reinforcement after qualification.
    private static final Threat[] OPENING = {LASHER, WOLF, LASHER, BRAWLER, HAMMER, WOLF, SUNDER};
    private static final Tier[] TIERS = {
            new Tier(0, 2, 9f, OPENING),
            new Tier(Moci_RiptideUnlock.TARGET, 2, 7.5f, MEDUSA, TEMPEST, SUNDER, MEDUSA, HAMMER),
            new Tier(2000, 3, 7f, FALCON, MEDUSA, EAGLE, TEMPEST, SUNDER),
            new Tier(3500, 4, 6f, AURORA, MEDUSA, CHAMPION, HYPERION, EAGLE),
            new Tier(5500, 4, 5f, ODYSSEY, CHAMPION, MEDUSA, ONSLAUGHT, HYPERION, AURORA),
            new Tier(8500, 5, 4.5f, PARAGON, HYPERION, ODYSSEY, CHAMPION, ONSLAUGHT, AURORA, MEDUSA),
            new Tier(12500, 6, 4f, PARAGON, AURORA, ODYSSEY, HYPERION, ONSLAUGHT, CHAMPION)
    };
    private static final String CR_KEY = "moci_riptide_endurance";
    private static final float EDGE = 4800f;
    private static final float[] APPROACH = {0f, 54f, -54f, 95f, -95f, 24f, -24f};
    private static final Color GOLD = new Color(255, 201, 114);

    public static void define(MissionDefinitionAPI api) {
        api.initFleet(FleetSide.PLAYER, "", FleetGoal.ATTACK, false);
        api.initFleet(FleetSide.ENEMY, "ISS", FleetGoal.ATTACK, true);
        api.setFleetTagline(FleetSide.PLAYER, "崇高无匹 · 分流原型");
        api.setFleetTagline(FleetSide.ENEMY, "试飞靶场 · 持续增援");
        api.addBriefingItem("每击毁一艘敌舰立即得分。敌舰会持续增援，不必等到清场。");
        api.addBriefingItem("击毁前七艘共得 1000 分，解锁崇高无匹开局。美杜莎随即入场。");
        api.addBriefingItem("继续挑战更强的敌舰，或在达标后按 Y 返航。试飞期间战备不随时间下降。");
        api.addToFleet(FleetSide.PLAYER, Moci_RiptideUnlock.VARIANT, FleetMemberType.SHIP, "崇高无匹", true);
        api.defeatOnShipLoss("崇高无匹");
        api.addToFleet(FleetSide.ENEMY, OPENING[0].variant, FleetMemberType.SHIP, false);
        api.initMap(-EDGE, EDGE, -EDGE, EDGE);
        api.getContext().setStandoffRange(3200f);
        api.getContext().fightToTheLast = true;
        api.getContext().aiRetreatAllowed = false;
        api.addPlugin(new Moci_Riptide(api));
    }

    // One run owns its score. A formation need not be cleared before a kill counts.
    static final class Run {
        int kills;
        long score;
        private int tier;
        private int cursor = 1; // The mission definition deploys the first Lasher.

        Threat next() {
            if (tier == 0) return cursor < OPENING.length ? OPENING[cursor] : MEDUSA;
            return TIERS[tier].roster[cursor];
        }

        void launched() {
            cursor++;
            if (tier > 0) cursor %= TIERS[tier].roster.length;
        }

        boolean destroyed(Threat type) {
            boolean previouslyQualified = qualified();
            score += type.points;
            kills++;
            if (tier + 1 < TIERS.length && score >= TIERS[tier + 1].threshold) {
                tier++;
                cursor = 0;
            }
            return !previouslyQualified && qualified();
        }

        boolean qualified() { return score >= Moci_RiptideUnlock.TARGET; }
        boolean canLaunch(int active) {
            return active < TIERS[tier].limit && (tier > 0 || cursor < OPENING.length);
        }
        float interval() { return TIERS[tier].interval; }
    }

    private final MissionDefinitionAPI mission;
    private CombatEngineAPI engine;
    private CombatFleetManagerAPI fleet;
    private ShipAPI prototype;
    private final List<Opponent> opponents = new ArrayList<>(6);
    private Run run;
    private FleetMemberAPI reserve;
    private Threat pending;
    private int approach;
    private float deploymentCR, remaining;
    private boolean finished;
    private long best;
    private int displayedSeconds;
    private String title, detail;

    private Moci_Riptide(MissionDefinitionAPI mission) {
        this.mission = mission;
    }

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        prototype = null;
        fleet = null;
        reserve = null;
        pending = null;
        opponents.clear();
        run = new Run();
        finished = false;
        approach = 0;
        displayedSeconds = -1;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (finished || engine.isPaused() || !engine.isMission() || engine.isSimulation()
                || engine.isInMissionSim()) return;
        if (fleet == null && (engine.isCombatOver() || !deployed())) return;
        for (int i = opponents.size() - 1; i >= 0; i--) {
            Opponent opponent = opponents.get(i);
            ShipAPI ship = opponent.ship;
            if (ship.isAlive() && engine.isEntityInPlay(ship)) continue;
            opponents.remove(i);
            if (ship.isHulk() || ship.getHitpoints() <= 0f || destroyedMember(ship)) {
                award(opponent);
            } else if (!engine.isCombatOver() && prototype.isAlive()) {
                // A live ship leaving the map is not a kill. Replace the same ticket,
                // without advancing the opening sequence or granting free points.
                opponents.add(spawn(member(opponent.type), opponent.type));
            }
        }
        if (!prototype.isAlive() || !engine.isEntityInPlay(prototype) || engine.isCombatOver()) {
            finish(FleetSide.ENEMY);
            return;
        }

        if (pending != run.next()) prepareNext();
        if (run.canLaunch(opponents.size())) {
            remaining -= amount;
            if (remaining <= 0f) {
                opponents.add(spawn(reserve, pending));
                reserve = null;
                run.launched();
                remaining = run.interval();
                prepareNext();
            }
        }
        updateStatus();
    }

    private boolean destroyedMember(ShipAPI ship) {
        FleetMemberAPI member = ship.getFleetMember();
        return member != null && (fleet.getDisabledCopy().contains(member) || fleet.getDestroyedCopy().contains(member));
    }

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
        prototype.getMutableStats().getCRLossPerSecondPercent().modifyMult(CR_KEY, 0f);
        fleet = engine.getFleetManager(FleetSide.ENEMY);
        fleet.getTaskManager(false).setPreventFullRetreat(true);
        // One real enemy in reserve prevents the native victory check between spawns.
        fleet.getAdmiralAI().setDelegate(new AdmiralAIPlugin.AdmiralPluginDelegate() {
            @Override public void doAdditionalInitialDeployment() {}
            @Override public boolean allowedToDeploy(List<FleetMemberAPI> chosen, FleetMemberAPI member) {
                return member != reserve;
            }
        });
        deploymentCR = first.getCRAtDeployment();
        opponents.add(new Opponent(first, OPENING[0], null));
        best = Moci_RiptideUnlock.best();
        remaining = run.interval();
        prepareNext();
        return true;
    }

    private FleetMemberAPI member(Threat type) {
        FleetMemberAPI member = Global.getFactory().createFleetMember(FleetMemberType.SHIP, type.variant);
        member.setOwner(fleet.getOwner());
        member.getCrewComposition().setCrew(member.getNeededCrew());
        member.getRepairTracker().setCR(deploymentCR);
        return member;
    }

    private void prepareNext() {
        if (reserve != null) fleet.removeFromReserves(reserve);
        pending = run.next();
        reserve = member(pending);
        fleet.addToReserves(reserve);
        displayedSeconds = -1;
    }

    private void award(Opponent enemy) {
        // 原生结算只遍历任务舰队。预备队与战场部署不会自动入册，也不会回填战斗中的舰名。
        if (enemy.reinforcement != null) {
            enemy.reinforcement.setShipName(enemy.ship.getName());
            mission.addFleetMember(FleetSide.ENEMY, enemy.reinforcement);
        }
        boolean unlocked = run.destroyed(enemy.type);
        engine.addFloatingText(new Vector2f(enemy.ship.getLocation()), "+" + enemy.type.points,
                28f, GOLD, null, 0f, 0f);
        if (unlocked) {
            message(Moci_RiptideUnlock.save(run.score)
                    ? "1000 分！崇高无匹开局已解锁。美杜莎正在接近，按 Y 可返航。"
                    : "试飞合格，但保存失败。请检查存档目录。");
        }
        remaining = Math.min(remaining, opponents.isEmpty() ? 1.25f : 2.5f);
        displayedSeconds = -1;
    }

    private void updateStatus() {
        int seconds = run.canLaunch(opponents.size()) ? (int) Math.ceil(remaining) : 0;
        if (seconds != displayedSeconds) {
            displayedSeconds = seconds;
            title = run.score + (run.qualified() ? " 分" : " / 1000 分") + " | 击毁 " + run.kills;
            detail = seconds == 0 ? "在场 " + opponents.size() + " 艘"
                    : seconds + " 秒后 " + reserve.getHullSpec().getHullName();
            if (run.qualified()) detail += " | Y 返航";
            else if (best > 0) detail += " | 纪录 " + best;
        }
        engine.maintainStatusForPlayerShip(this, null, title, detail, false);
    }

    @Override
    public void processInputPreCoreControls(float amount, List<InputEventAPI> events) {
        if (finished || fleet == null || !run.qualified() || engine.isCombatOver() || engine.isPaused()
                || !prototype.isAlive() || engine.isUIShowingDialog() || engine.getCombatUI().isShowingCommandUI()) return;
        for (InputEventAPI event : events) {
            if (!event.isConsumed() && event.isKeyDownEvent() && !event.isRepeat()
                    && event.isUnmodified() && event.getEventValue() == Keyboard.KEY_Y) {
                event.consume();
                finish(FleetSide.PLAYER);
                return;
            }
        }
    }

    private Opponent spawn(FleetMemberAPI member, Threat type) {
        Vector2f center = prototype.getLocation();
        float angle = (float) Math.toDegrees(Math.atan2(-center.y, -center.x)) + APPROACH[approach];
        approach = (approach + 1) % APPROACH.length;
        Vector2f position = findEntry(center, angle, member.getHullSpec().getCollisionRadius());
        float facing = (float) Math.toDegrees(Math.atan2(center.y - position.y, center.x - position.x));
        ShipAPI enemy = fleet.spawnFleetMember(member, position, (facing + 360f) % 360f, 0f);
        enemy.setCRAtDeployment(deploymentCR);
        enemy.setCurrentCR(deploymentCR);
        if (enemy.getShipAI() == null) enemy.resetDefaultAI();
        return new Opponent(enemy, type, member);
    }

    private Vector2f findEntry(Vector2f center, float bearing, float radius) {
        Vector2f point = new Vector2f();
        Vector2f best = new Vector2f();
        float bestGap = -Float.MAX_VALUE;
        float extent = EDGE - Math.max(250f, radius + 60f);
        for (int step = 0; step < 24; step++) {
            double radians = Math.toRadians(bearing + step * 15f);
            point.set(center.x + 1800f * (float) Math.cos(radians), center.y + 1800f * (float) Math.sin(radians));
            if (Math.abs(point.x) > extent || Math.abs(point.y) > extent) continue;
            float gap = Float.MAX_VALUE;
            for (ShipAPI ship : engine.getShips()) {
                float dx = ship.getLocation().x - point.x, dy = ship.getLocation().y - point.y;
                float clearance = Math.max(450f, radius + ship.getCollisionRadius() + 100f);
                gap = Math.min(gap, dx * dx + dy * dy - clearance * clearance);
            }
            if (gap >= 0f) return point;
            if (gap > bestGap) {
                best.set(point);
                bestGap = gap;
            }
        }
        return best;
    }

    private void finish(FleetSide winner) {
        finished = true;
        if (reserve != null) fleet.removeFromReserves(reserve);
        reserve = null;
        prototype.getMutableStats().getCRLossPerSecondPercent().unmodify(CR_KEY);
        boolean record = run.score > best && Moci_RiptideUnlock.saveBest(run.score);
        message("击毁 " + run.kills + " 艘，得分 " + run.score + (record ? "，刷新个人纪录！" : "。"));
        engine.setDoNotEndCombat(false);
        if (!engine.isCombatOver()) engine.endCombat(2f, winner);
    }

    private void message(String text) {
        engine.getCombatUI().addMessage(0, GOLD, text);
    }
}
