package data.scripts.campaign.missionplugin;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lwjgl.util.vector.Vector2f;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignEventListener.FleetDespawnReason;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.BattleCreationContext;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.CoreReputationPlugin.CustomRepImpact;
import com.fs.starfarer.api.impl.campaign.CoreReputationPlugin.RepActionEnvelope;
import com.fs.starfarer.api.impl.campaign.CoreReputationPlugin.RepActions;
import com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl;
import com.fs.starfarer.api.impl.campaign.econ.RecentUnrest;
import com.fs.starfarer.api.impl.campaign.fleets.FleetFactoryV3;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.ids.FleetTypes;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.Personalities;
import com.fs.starfarer.api.impl.campaign.ids.Ranks;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.impl.campaign.intel.BaseMissionIntel.MissionResult;
import com.fs.starfarer.api.impl.campaign.intel.BaseMissionIntel.MissionState;
import com.fs.starfarer.api.impl.campaign.intel.FactionCommissionIntel;
import com.fs.starfarer.api.loading.VariantSource;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.util.WeightedRandomPicker;

import data.campaign.MociFleetFlagshipHelper;
import data.campaign.MociRecoverableShipHelper;
import data.hullmods.ships.limarch.Moci_LionThrone;
import data.scripts.impl.Moci_CampaignFeedback;
import data.scripts.util.Moci_TextLoader;

/** 猎杀雄狮。战斗回调只记下结果，等战利品和通讯界面关闭后再转场。 */
public class Moci_HuntTheLionMissionPlugin extends BaseIntelPlugin implements FleetEventListener {
    private static final String TEXT_ID = "Moci_CampaignText";
    private static final String COVERT_FACTION_ID = "ML_bounty";
    private static final String FLAGSHIP_SHIP_NAME = "LGS Arthur";

    public static final String KEY_MISSION_STARTED = "$moci_hunt_lion_started";
    public static final String KEY_MISSION_RUNNING = "$moci_hunt_lion_running";
    public static final String KEY_MISSION_COMPLETED = "$moci_hunt_lion_completed";
    public static final String KEY_COMPLETED_OUTER = "$moci_hunt_lion_route_outer";
    public static final String KEY_COMPLETED_CAPITAL = "$moci_hunt_lion_route_capital";

    public static final String FLEET_TAG_COURIER = "$moci_hunt_lion_courier";
    public static final String FLEET_TAG_OUTER_MAIN = "$moci_hunt_lion_outer_flagship";
    public static final String FLEET_TAG_OUTER_REARGUARD = "$moci_hunt_lion_rearguard";
    public static final String FLEET_TAG_CAPITAL_MAIN = "$moci_hunt_lion_capital_flagship";
    public static final String FLEET_TAG_PURSUIT = "$moci_hunt_lion_pursuit";

    private static final float COURIER_DEADLINE_DAYS = 45f;
    private static final float OUTER_DEADLINE_DAYS = 45f;
    private static final float OUTER_ALERT_TRIGGER_DIST = 3200f;
    private static final float OUTER_ALERT_TRIGGER_DIST_SQ = OUTER_ALERT_TRIGGER_DIST * OUTER_ALERT_TRIGGER_DIST;
    private static final float JUMP_POINT_ARRIVAL_DIST = 320f;
    private static final float JUMP_POINT_ARRIVAL_DIST_SQ = JUMP_POINT_ARRIVAL_DIST * JUMP_POINT_ARRIVAL_DIST;
    private static final float JUMP_CHARGE_REQUIRED_DAYS = 3.5f;
    private static final float PATROL_MOBILIZE_DIST = 5000f;
    private static final float PATROL_MOBILIZE_DIST_SQ = PATROL_MOBILIZE_DIST * PATROL_MOBILIZE_DIST;

    public static final int OUTER_CREDIT_REWARD = 1000000;
    public static final int CAPITAL_CREDIT_REWARD = 2500000;
    private static final float OUTER_HEGEMONY_REP = 0.20f;
    private static final float CAPITAL_HEGEMONY_REP = 0.35f;

    public enum WorldLine {
        PRE_STANDOFF,
        HECTOR_REGIME,
        ACHILLES_REGIME,
        DIKTAT_EXILE
    }

    public enum Stage {
        COURIER_HUNT,
        OUTER_HANDOVER,
        CAPITAL_PARADE,
        CAPITAL_ESCAPE,
        COMPLETED_OUTER,
        COMPLETED_CAPITAL,
        LOST_TARGET
    }

    public enum EscalationReason {
        NONE,
        COURIER_SPOOKED,
        COURIER_TIMEOUT,
        OUTER_JUMPED_OUT,
        OUTER_TIMEOUT
    }

    private Stage stage = Stage.COURIER_HUNT;
    private EscalationReason escalationReason = EscalationReason.NONE;
    private boolean exileMode = false;

    private StarSystemAPI courierSystem;
    private SectorEntityToken courierAnchor;

    private StarSystemAPI outerSystem;
    private SectorEntityToken outerAnchor;
    private SectorEntityToken outerEscapeJumpPoint;
    private CampaignFleetAPI rearguardFleet;
    private boolean outerEscapeTriggered = false;
    private float jumpChargeStarted = -1f;

    private StarSystemAPI capitalSystem;
    private MarketAPI capitalMarket;
    private SectorEntityToken paradeAnchor;
    private final List<CampaignFleetAPI> pursuitFleets = new ArrayList<>();

    private CampaignFleetAPI targetFleet;
    private String targetMemberId;
    private boolean defeatedByPlayer;
    private float stageDaysElapsed = 0f;
    private final IntervalUtil checkInterval = new IntervalUtil(0.4f, 0.6f);

    public Moci_HuntTheLionMissionPlugin(InteractionDialogAPI dialog) {
        setImportant(true);

        if (!spawnCourierStage()) {
            setGlobalFlag(KEY_MISSION_RUNNING, false);
            return;
        }

        setGlobalFlag(KEY_MISSION_STARTED, true);
        setGlobalFlag(KEY_MISSION_RUNNING, true);
        Global.getSector().addScript(this);

        if (dialog != null && dialog.getTextPanel() != null) {
            Global.getSector().getIntelManager().addIntel(this, false, dialog.getTextPanel());
        } else {
            Global.getSector().getIntelManager().addIntel(this, false);
        }
    }

    public boolean isInitializedSuccessfully() {
        return stage == Stage.COURIER_HUNT && targetFleet != null && courierAnchor != null;
    }

    public boolean isActiveCourier(SectorEntityToken fleet) {
        return stage == Stage.COURIER_HUNT && targetFleet != null && targetFleet == fleet;
    }

    public Stage getStage() {
        return stage;
    }

    public static Moci_HuntTheLionMissionPlugin getActiveInstance() {
        if (Global.getSector() == null || Global.getSector().getIntelManager() == null) {
            return null;
        }
        for (IntelInfoPlugin plugin : Global.getSector().getIntelManager().getIntel()) {
            if (plugin instanceof Moci_HuntTheLionMissionPlugin) {
                Moci_HuntTheLionMissionPlugin mission = (Moci_HuntTheLionMissionPlugin) plugin;
                if (!mission.isEnded() && !mission.isEnding() && !mission.isCompletedStage()) {
                    return mission;
                }
            }
        }
        return null;
    }

    public static boolean hasActiveMission() {
        return getActiveInstance() != null;
    }

    public static boolean canOfferAtBar(MarketAPI market) {
        if (market == null || market.isHidden() || Global.getSector() == null) {
            return false;
        }
        String factionId = market.getFactionId();
        if (Factions.DIKTAT.equals(factionId)
                || Factions.LIONS_GUARD.equals(factionId)
                || "diktat_achilles".equals(factionId)
                || Factions.PIRATES.equals(factionId)
                || Factions.LUDDIC_PATH.equals(factionId)) {
            return false;
        }
        MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
        if (!mem.getBoolean("$sdtu_missionCompleted")) {
            return false;
        }
        // 阿斯科尼亚克隆人夺嫡内战交火期间暂停初次派单，避免与原版内战状态冲突
        if (mem.getBoolean("$askoniaStandoff")) {
            return false;
        }
        if (mem.getBoolean(KEY_MISSION_STARTED) || mem.getBoolean(KEY_MISSION_COMPLETED)) {
            return false;
        }
        return !hasActiveMission();
    }

    /**
     * 通过字符串软读取原版 0.98 / 0.98.5a 辛达剧情内存键，保证单 JAR 双版本兼容。
     */
    public static WorldLine resolveCurrentWorldLine() {
        if (Global.getSector() == null) {
            return WorldLine.PRE_STANDOFF;
        }
        MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
        MarketAPI activeCapital = resolveDiktatCapitalMarket();
        if (activeCapital == null) {
            return WorldLine.DIKTAT_EXILE;
        }
        if (mem.getBoolean("$askoniaStandoffCompleted")) {
            if (mem.getBoolean("$sdse_achillesWon")) {
                return WorldLine.ACHILLES_REGIME;
            }
            if (mem.getBoolean("$sdse_hectorWon")) {
                return WorldLine.HECTOR_REGIME;
            }
        }
        return WorldLine.PRE_STANDOFF;
    }

    /**
     * 动态定位当前辛达强权首都（兼容 0.98.5a 卡登引爆辛达迁都伏尔图、或辛达覆灭情形）。
     */
    public static MarketAPI resolveDiktatCapitalMarket() {
        if (Global.getSector() == null || Global.getSector().getEconomy() == null) {
            return null;
        }
        MemoryAPI mem = Global.getSector().getMemoryWithoutUpdate();
        if (mem.getBoolean("$sindrianDiktatCollapsed") || mem.getBoolean("$sdse_achillesWonPL")) {
            return null;
        }
        boolean sindriaDestroyed = mem.getBoolean("$cadenBlowsUpSindria");
        if (!sindriaDestroyed) {
            MarketAPI sindria = Global.getSector().getEconomy().getMarket("sindria");
            if (isActiveDiktatMarket(sindria)) {
                return sindria;
            }
        }
        MarketAPI volturn = Global.getSector().getEconomy().getMarket("volturn");
        if (isActiveDiktatMarket(volturn)) {
            return volturn;
        }
        MarketAPI cruor = Global.getSector().getEconomy().getMarket("cruor");
        if (isActiveDiktatMarket(cruor)) {
            return cruor;
        }
        return null;
    }

    private static boolean isActiveDiktatMarket(MarketAPI market) {
        return market != null
                && market.isInEconomy()
                && market.getPrimaryEntity() != null
                && market.getStarSystem() != null
                && Factions.DIKTAT.equals(market.getFactionId());
    }

    public boolean isCompletedStage() {
        return stage == Stage.COMPLETED_OUTER || stage == Stage.COMPLETED_CAPITAL;
    }

    private void trackTarget(CampaignFleetAPI fleet, FleetMemberAPI flagship) {
        targetFleet = fleet;
        targetMemberId = flagship.getId();
        defeatedByPlayer = false;
        fleet.addEventListener(this);
        Misc.makeImportant(fleet, getImportantKey());
    }

    private boolean targetStillPresent() {
        if (targetFleet == null || !targetFleet.isAlive()) return false;
        for (FleetMemberAPI member : targetFleet.getFleetData().getMembersListCopy()) {
            if (targetMemberId.equals(member.getId())) return true;
        }
        return false;
    }

    @Override
    public void reportBattleOccurred(CampaignFleetAPI fleet, CampaignFleetAPI primaryWinner, BattleAPI battle) {
        if (fleet != targetFleet || !battle.isPlayerInvolved()
                || !battle.getNonPlayerSideSnapshot().contains(fleet)) return;
        // 勤务船败退也可取得记录。后两场必须击毁原旗舰，换指挥官不算。
        if (!targetStillPresent() || (stage == Stage.COURIER_HUNT && battle.wasFleetDefeated(fleet, primaryWinner))) {
            defeatedByPlayer = true;
        }
    }

    @Override
    public void reportFleetDespawnedToListener(CampaignFleetAPI fleet, FleetDespawnReason reason, Object param) {
        if (fleet == targetFleet && reason == FleetDespawnReason.DESTROYED_BY_BATTLE
                && param instanceof BattleAPI battle && battle.isPlayerInvolved()
                && battle.getNonPlayerSideSnapshot().contains(fleet)) {
            defeatedByPlayer = true;
        }
    }

    @Override
    protected void advanceImpl(float amount) {
        if (amount <= 0f || isCompletedStage() || isEnding()) return;
        stageDaysElapsed += Global.getSector().getClock().convertToDays(amount);
        checkInterval.advance(amount);
        if (!defeatedByPlayer && !checkInterval.intervalElapsed()) return;
        CampaignUIAPI ui = Global.getSector().getCampaignUI();
        if (ui != null && ui.isShowingDialog()) return;

        CampaignFleetAPI player = Global.getSector().getPlayerFleet();
        if (stage == Stage.CAPITAL_ESCAPE) {
            if (player != null && player.isInHyperspace()) completeCapitalAssassination();
            return;
        }
        if (defeatedByPlayer) {
            switch (stage) {
                case COURIER_HUNT -> onCourierIntercepted();
                case OUTER_HANDOVER -> completeOuterAssassination();
                case CAPITAL_PARADE -> beginCapitalEscapeSequence();
                default -> { }
            }
            return;
        }
        if (targetFleet != null && targetFleet.getBattle() != null && !targetFleet.getBattle().isDone()) return;
        if (!targetStillPresent()) {
            // 未参战时的舰队消失不能计为击杀，更不能替玩家触发外交惩罚。
            if (stage == Stage.COURIER_HUNT) {
                releaseTarget(courierAnchor);
                escalateToCapitalStage(EscalationReason.COURIER_TIMEOUT);
            } else {
                endWithLostTarget();
            }
            return;
        }
        if (stage == Stage.CAPITAL_PARADE && !exileMode && capitalMarket != resolveDiktatCapitalMarket()) {
            relocateParade();
        } else if (stage == Stage.COURIER_HUNT && stageDaysElapsed >= COURIER_DEADLINE_DAYS) {
            releaseTarget(courierAnchor);
            escalateToCapitalStage(EscalationReason.COURIER_TIMEOUT);
        } else if (stage == Stage.OUTER_HANDOVER) {
            advanceOuterHandoverStage(player);
        }
    }

    private void advanceOuterHandoverStage(CampaignFleetAPI player) {
        if (stageDaysElapsed >= OUTER_DEADLINE_DAYS) {
            despawnOuterFleetsOnJump();
            escalateToCapitalStage(EscalationReason.OUTER_TIMEOUT);
            return;
        }
        if (!outerEscapeTriggered) {
            if (player != null && player.getContainingLocation() == outerSystem
                    && Misc.getDistanceSq(player.getLocation(), targetFleet.getLocation()) <= OUTER_ALERT_TRIGGER_DIST_SQ) {
                triggerOuterRearguardAndEscapeRun(player);
            }
            return;
        }
        // 使用战役时钟。玩家先离开星系也不会冻结跳跃倒计时。
        float distanceSq = Misc.getDistanceSq(targetFleet.getLocation(), outerEscapeJumpPoint.getLocation());
        if (jumpChargeStarted < 0f && distanceSq <= JUMP_POINT_ARRIVAL_DIST_SQ) {
            jumpChargeStarted = stageDaysElapsed;
            targetFleet.clearAssignments();
            targetFleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, outerEscapeJumpPoint, 10f,
                    text("hunt_lion.assign_charging", "正在为跳跃引擎充能"));
            sendUpdateIfPlayerHasIntel(Stage.OUTER_HANDOVER, false);
        }
        if (jumpChargeStarted >= 0f && stageDaysElapsed - jumpChargeStarted >= JUMP_CHARGE_REQUIRED_DAYS) {
            despawnOuterFleetsOnJump();
            escalateToCapitalStage(EscalationReason.OUTER_JUMPED_OUT);
        }
    }

    public void resolveCourierByDeception() {
        if (stage == Stage.COURIER_HUNT) onCourierIntercepted();
    }

    public void resolveCourierByDeliberateAlert() {
        if (stage != Stage.COURIER_HUNT) return;
        releaseTarget(courierAnchor);
        escalateToCapitalStage(EscalationReason.COURIER_SPOOKED);
    }

    private void releaseTarget(SectorEntityToken fallbackAnchor) {
        releaseFleetNonHostileToDespawn(targetFleet, fallbackAnchor);
        targetFleet = null;
        targetMemberId = null;
        defeatedByPlayer = false;
    }

    private void releaseFleetNonHostileToDespawn(CampaignFleetAPI fleet, SectorEntityToken fallbackAnchor) {
        if (fleet == null) return;
        fleet.removeEventListener(this);
        Misc.makeUnimportant(fleet, getImportantKey());
        MemoryAPI mem = fleet.getMemoryWithoutUpdate();
        mem.unset(FLEET_TAG_COURIER);
        mem.unset(FLEET_TAG_OUTER_MAIN);
        mem.unset(FLEET_TAG_OUTER_REARGUARD);
        mem.unset(FLEET_TAG_CAPITAL_MAIN);
        mem.unset(FLEET_TAG_PURSUIT);
        mem.unset("$highlightComms");
        mem.unset(MemFlags.FLEET_INTERACTION_DIALOG_CONFIG_OVERRIDE_GEN);
        MociRecoverableShipHelper.clearForcedRecoverableMember(fleet);
        if (!fleet.isAlive()) return;
        fleet.getStats().getFleetwideMaxBurnMod().unmodify("moci_hunt_lion_escape_burn");
        fleet.getStats().getFleetwideMaxBurnMod().unmodify("moci_hunt_lion_hunter_burn");
        mem.unset(MemFlags.MEMORY_KEY_MAKE_HOSTILE);
        mem.unset(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE);
        mem.unset(MemFlags.MEMORY_KEY_MAKE_ALWAYS_PURSUE);
        mem.unset(MemFlags.MEMORY_KEY_ALLOW_LONG_PURSUIT);
        mem.set(MemFlags.MEMORY_KEY_MAKE_NON_HOSTILE, true, 30f);
        mem.set(MemFlags.MEMORY_KEY_IGNORE_PLAYER_COMMS, true, 30f);
        fleet.setNoAutoDespawn(false);
        fleet.clearAssignments();

        if (fleet.getAI() instanceof com.fs.starfarer.api.campaign.ai.ModularFleetAIAPI) {
            ((com.fs.starfarer.api.campaign.ai.ModularFleetAIAPI) fleet.getAI())
                    .getTacticalModule().forceTargetReEval();
        }

        SectorEntityToken despawnDest = fallbackAnchor;
        if (fleet.getContainingLocation() instanceof StarSystemAPI) {
            List<JumpPointAPI> jps = findNearestJumpPoints(
                    (StarSystemAPI) fleet.getContainingLocation(), fleet.getLocation(), 1);
            if (!jps.isEmpty()) {
                despawnDest = jps.get(0);
            }
        }
        if (despawnDest != null && fleet.getContainingLocation() == despawnDest.getContainingLocation()) {
            fleet.addAssignment(FleetAssignment.GO_TO_LOCATION_AND_DESPAWN, despawnDest, 20f);
        } else {
            fleet.despawn();
        }
    }

    private void onCourierIntercepted() {
        if (stage != Stage.COURIER_HUNT) {
            return;
        }
        releaseTarget(courierAnchor);
        if (!spawnOuterHandoverStage()) {
            escalateToCapitalStage(EscalationReason.COURIER_TIMEOUT);
            return;
        }

        stage = Stage.OUTER_HANDOVER;
        stageDaysElapsed = 0f;
        notifyCampaignMessage(text("hunt_lion.msg_courier_cracked",
                "已从勤务船数据平板中提取出试航锚地坐标，目标代号确认：LGS Arthur。"),
                Misc.getHighlightColor());
        sendUpdateIfPlayerHasIntel(Stage.OUTER_HANDOVER, false);
    }

    private void triggerOuterRearguardAndEscapeRun(CampaignFleetAPI playerFleet) {
        outerEscapeTriggered = true;
        // 轨道随时间移动，警报响起时重新选择最近的出口。
        List<JumpPointAPI> exits = findNearestJumpPoints(outerSystem, targetFleet.getLocation(), 1);
        if (!exits.isEmpty()) outerEscapeJumpPoint = exits.get(0);
        if (rearguardFleet != null && rearguardFleet.isAlive()) {
            rearguardFleet.clearAssignments();
            rearguardFleet.getMemoryWithoutUpdate().unset(MemFlags.FLEET_IGNORES_OTHER_FLEETS);
            rearguardFleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_HOSTILE, true);
            rearguardFleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE, true);
            rearguardFleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_ALWAYS_PURSUE, true);
            rearguardFleet.addAssignment(FleetAssignment.INTERCEPT, playerFleet, 30f,
                    text("hunt_lion.assign_rearguard_block", "拦截接近的不明舰队"));
        }
        if (targetFleet != null && targetFleet.isAlive() && outerEscapeJumpPoint != null) {
            targetFleet.clearAssignments();
            // 逃跑途中忽略主动追击其他舰队，笔直冲向跳跃点，但被玩家追上时依然正常接战
            targetFleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_IGNORES_OTHER_FLEETS, true);
            targetFleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_MAKE_HOSTILE, true);
            targetFleet.getStats().getFleetwideMaxBurnMod().modifyFlat("moci_hunt_lion_escape_burn", 1f);
            targetFleet.addAssignment(FleetAssignment.GO_TO_LOCATION, outerEscapeJumpPoint, 30f,
                    text("hunt_lion.assign_flagship_jump", "全速驶往跳跃点"));
        }
        notifyCampaignMessage(text("hunt_lion.msg_outer_escape_alert",
                "狮心卫队护航分队正转向拦截你，主舰 LGS Arthur 已放弃交战，正全速驶向跳跃点准备撤离！"),
                Misc.getNegativeHighlightColor());
    }

    private void despawnOuterFleetsOnJump() {
        if (targetFleet != null) {
            targetFleet.removeEventListener(this);
            Misc.makeUnimportant(targetFleet, getImportantKey());
            targetFleet.despawn();
            targetFleet = null;
        }
        releaseFleetNonHostileToDespawn(rearguardFleet, outerEscapeJumpPoint);
        rearguardFleet = null;
    }

    private void endWithLostTarget() {
        releaseTarget(paradeAnchor != null ? paradeAnchor : outerAnchor);
        releaseFleetNonHostileToDespawn(rearguardFleet, outerEscapeJumpPoint);
        removeParadeOrbit();
        stage = Stage.LOST_TARGET;
        setGlobalFlag(KEY_MISSION_RUNNING, false);
        setImportant(false);
        sendUpdateIfPlayerHasIntel(stage, false);
        endAfterDelay(5f);
    }

    private void escalateToCapitalStage(EscalationReason reason) {
        this.escalationReason = reason;
        this.stageDaysElapsed = 0f;

        if (!spawnCapitalOrExileStage()) {
            endWithLostTarget();
            return;
        }
        this.stage = Stage.CAPITAL_PARADE;

        String msg = exileMode
                ? text("hunt_lion.msg_escalated_exile",
                "LGS Arthur 已与外围狮心卫队残部汇合并完成最终改装。雇主已将悬赏提高至两百五十万星币。")
                : text("hunt_lion.msg_escalated_capital",
                "LGS Arthur 已撤回 Askonia 完成最终改装并开始公开巡航。雇主发来新报价：两百五十万星币，在首都轨道当众击毁它。");
        notifyCampaignMessage(msg, Misc.getNegativeHighlightColor());
        sendUpdateIfPlayerHasIntel(Stage.CAPITAL_PARADE, false);
    }

    private void completeOuterAssassination() {
        if (isCompletedStage()) {
            return;
        }
        stage = Stage.COMPLETED_OUTER;

        releaseTarget(outerEscapeJumpPoint);
        releaseFleetNonHostileToDespawn(rearguardFleet, outerEscapeJumpPoint);
        rearguardFleet = null;

        CargoAPI cargo = Global.getSector().getPlayerFleet().getCargo();
        cargo.getCredits().add(OUTER_CREDIT_REWARD);
        adjustFactionReputation(Factions.HEGEMONY, OUTER_HEGEMONY_REP);

        setGlobalFlag(KEY_MISSION_RUNNING, false);
        setGlobalFlag(KEY_MISSION_COMPLETED, true);
        setGlobalFlag(KEY_COMPLETED_OUTER, true);
        setImportant(false);

        sendUpdateIfPlayerHasIntel(Stage.COMPLETED_OUTER, false);
        endAfterDelay(5f);
        Moci_CampaignFeedback.addMissionCompletedMessage(
                getName(),
                formatText("hunt_lion.reward_outer_summary",
                        "星币 +{credits}",
                        Moci_TextLoader.mapOf("credits", Misc.getDGSCredits(OUTER_CREDIT_REWARD))));
    }

    private void beginCapitalEscapeSequence() {
        if (stage != Stage.CAPITAL_PARADE) {
            return;
        }
        stage = Stage.CAPITAL_ESCAPE;
        stageDaysElapsed = 0f;

        releaseTarget(paradeAnchor);
        CampaignFleetAPI playerFleet = Global.getSector().getPlayerFleet();
        if (!exileMode) {
            applyPublicAssassinationFallout();
            mobilizeExistingSystemDefenders(playerFleet);
        }
        spawnMartialLawPursuitFleets(playerFleet);

        String alertMsg = exileMode
                ? text("hunt_lion.msg_escape_exile_start",
                "目标旗舰已被击毁！周边的狮心卫队残部正扑向跳跃点试图堵截你，尽快撤离当前星系！")
                : text("hunt_lion.msg_escape_capital_start",
                "Askonia 全星系警报已拉响！附近星系防御舰队正在封锁跳跃点，尽快离开当前星系！");
        notifyCampaignMessage(alertMsg, Misc.getNegativeHighlightColor());
        sendUpdateIfPlayerHasIntel(Stage.CAPITAL_ESCAPE, false);
    }

    private void applyPublicAssassinationFallout() {
        // 先撤销当前佣金，避免清理临时阵营关系时冲掉这次永久敌对。
        FactionCommissionIntel commission = Misc.getCommissionIntel();
        if (commission != null && Factions.DIKTAT.equals(Misc.getCommissionFactionId())) {
            commission.setMissionResult(new MissionResult(-1, null));
            commission.setMissionState(MissionState.COMPLETED);
            commission.endMission();
        }
        forceHostility(Factions.DIKTAT, -0.65f);
        forceHostility(Factions.LIONS_GUARD, -0.75f);

        if (capitalMarket != null) {
            RecentUnrest unrest = RecentUnrest.get(capitalMarket, true);
            if (unrest != null) {
                unrest.add(2, text("hunt_lion.unrest_reason", "狮心卫队新锐旗舰在轨道遇袭被毁"));
            }
        }
    }

    private static void forceHostility(String factionId, float ceiling) {
        FactionAPI player = Global.getSector().getPlayerFaction();
        float current = player.getRelationship(factionId);
        if (current <= ceiling) return;
        adjustFactionReputation(factionId, ceiling - current);
        if (player.getRelationship(factionId) > ceiling) {
            player.setRelationship(factionId, ceiling);
        }
    }

    private void mobilizeExistingSystemDefenders(CampaignFleetAPI playerFleet) {
        if (capitalSystem == null || playerFleet == null) {
            return;
        }
        int redirected = 0;
        for (CampaignFleetAPI fleet : capitalSystem.getFleets()) {
            if (fleet == null || !fleet.isAlive() || fleet == playerFleet || fleet == targetFleet || fleet.isStationMode()) {
                continue;
            }
            String fid = fleet.getFaction() != null ? fleet.getFaction().getId() : "";
            if (!Factions.DIKTAT.equals(fid) && !Factions.LIONS_GUARD.equals(fid)) {
                continue;
            }
            if (!Misc.isPatrol(fleet) || fleet.getBattle() != null || fleet.getMemoryWithoutUpdate().getBoolean(MemFlags.ENTITY_MISSION_IMPORTANT)) {
                continue;
            }
            MemoryAPI fMem = fleet.getMemoryWithoutUpdate();
            fMem.set(MemFlags.MEMORY_KEY_MAKE_HOSTILE, true, 30f);
            fMem.set(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE, true, 30f);
            fMem.set(MemFlags.MEMORY_KEY_ALLOW_LONG_PURSUIT, true, 30f);

            if (redirected < 3) {
                float distSq = Misc.getDistanceSq(fleet.getLocation(), playerFleet.getLocation());
                if (distSq <= PATROL_MOBILIZE_DIST_SQ) {
                    fleet.addAssignmentAtStart(FleetAssignment.INTERCEPT, playerFleet, 12f,
                            text("hunt_lion.assign_martial_hunt", "追捕袭击旗舰的敌对舰队"), null);
                    redirected++;
                }
            }
        }
    }

    private void spawnMartialLawPursuitFleets(CampaignFleetAPI playerFleet) {
        if (capitalSystem == null || playerFleet == null) {
            return;
        }
        pursuitFleets.clear();
        String pursuitFaction = exileMode ? COVERT_FACTION_ID : Factions.DIKTAT;

        // 1. 高速狮心追击编队：从首都或锚点直接全速追尾玩家
        SectorEntityToken launchOrigin = capitalMarket != null && capitalMarket.getPrimaryEntity() != null
                ? capitalMarket.getPrimaryEntity()
                : paradeAnchor;
        if (launchOrigin != null) {
            CampaignFleetAPI hunter = createPursuitFleet(
                    pursuitFaction,
                    exileMode
                            ? text("hunt_lion.fleet_exile_guard", "狮心卫队残部巡逻队")
                            : text("hunt_lion.fleet_pursuit_hunter", "狮心卫队追击编队"),
                    true);
            if (hunter != null) {
                placeFleetNearEntity(capitalSystem, hunter, launchOrigin, 180f);
                hunter.getStats().getFleetwideMaxBurnMod().modifyFlat("moci_hunt_lion_hunter_burn", 2f);
                hunter.addAssignment(FleetAssignment.INTERCEPT, playerFleet, 20f,
                        text("hunt_lion.assign_martial_hunt", "追捕袭击旗舰的敌对舰队"));
                pursuitFleets.add(hunter);
            }
        }

        // 2. 超空间跳跃点封锁特遣队：优先锁死离玩家最近的两个跳跃点
        List<JumpPointAPI> nearestJumps = findNearestJumpPoints(capitalSystem, playerFleet.getLocation(), 2);
        for (int i = 0; i < nearestJumps.size(); i++) {
            JumpPointAPI jp = nearestJumps.get(i);
            boolean primaryJump = (i == 0);
            String fleetName = exileMode
                    ? text("hunt_lion.fleet_exile_guard", "狮心卫队残部巡逻队")
                    : (primaryJump
                    ? text("hunt_lion.fleet_pursuit_blockade", "Askonia 星系防御封锁舰队")
                    : text("hunt_lion.fleet_pursuit_qrf", "Askonia 星系防御拦截舰队"));
            CampaignFleetAPI blockader = createPursuitFleet(pursuitFaction, fleetName, false);
            if (blockader != null) {
                placeFleetNearEntity(capitalSystem, blockader, jp, 140f);
                if (primaryJump) {
                    blockader.addAssignment(FleetAssignment.ORBIT_AGGRESSIVE, jp, 20f,
                            text("hunt_lion.assign_block_jump", "封锁跳跃点航道"));
                } else {
                    blockader.addAssignment(FleetAssignment.INTERCEPT, playerFleet, 18f,
                            text("hunt_lion.assign_martial_hunt", "追捕袭击旗舰的敌对舰队"));
                }
                pursuitFleets.add(blockader);
            }
        }
    }

    private void standDownPursuitFleets() {
        for (CampaignFleetAPI fleet : pursuitFleets) {
            releaseFleetNonHostileToDespawn(fleet, capitalMarket != null ? capitalMarket.getPrimaryEntity() : paradeAnchor);
        }
        pursuitFleets.clear();
        removeParadeOrbit();
    }

    private void removeParadeOrbit() {
        // 流亡线直接借用原有行星，只有首都巡航才创建临时轨道标记。
        if (!exileMode && paradeAnchor != null && paradeAnchor.getContainingLocation() != null) {
            paradeAnchor.getContainingLocation().removeEntity(paradeAnchor);
        }
        paradeAnchor = null;
    }

    private void completeCapitalAssassination() {
        if (isCompletedStage()) {
            return;
        }
        stage = Stage.COMPLETED_CAPITAL;
        standDownPursuitFleets();

        CargoAPI cargo = Global.getSector().getPlayerFleet().getCargo();
        cargo.getCredits().add(CAPITAL_CREDIT_REWARD);
        addWeaponRewardIfKnown(cargo, "gigacannon", 2);
        addWeaponRewardIfKnown(cargo, "kineticblaster", 2);
        addWeaponRewardIfKnown(cargo, "dragon", 4);
        adjustFactionReputation(Factions.HEGEMONY, CAPITAL_HEGEMONY_REP);

        setGlobalFlag(KEY_MISSION_RUNNING, false);
        setGlobalFlag(KEY_MISSION_COMPLETED, true);
        setGlobalFlag(KEY_COMPLETED_CAPITAL, true);
        setImportant(false);

        sendUpdateIfPlayerHasIntel(Stage.COMPLETED_CAPITAL, false);
        endAfterDelay(5f);
        Moci_CampaignFeedback.addMissionCompletedMessage(
                getName(),
                formatText("hunt_lion.reward_capital_summary",
                        "星币 +{credits} 及皇家截获重武箱",
                        Moci_TextLoader.mapOf("credits", Misc.getDGSCredits(CAPITAL_CREDIT_REWARD))));
    }

    private static void addWeaponRewardIfKnown(CargoAPI cargo, String weaponId, int count) {
        if (cargo != null && Global.getSettings().getWeaponSpec(weaponId) != null) {
            cargo.addWeapons(weaponId, count);
        }
    }

    // =========================================================================
    // 各阶段舰队与地点生成
    // =========================================================================

    private boolean spawnCourierStage() {
        SectorEntityToken anchor = pickOuterAnchor(null);
        if (anchor == null || !(anchor.getContainingLocation() instanceof StarSystemAPI)) {
            return false;
        }
        this.courierAnchor = anchor;
        this.courierSystem = (StarSystemAPI) anchor.getContainingLocation();

        CampaignFleetAPI fleet = createMissionBaseFleet(
                COVERT_FACTION_ID,
                FleetTypes.PATROL_MEDIUM,
                text("hunt_lion.fleet_courier", "狮心卫队勤务联络分队"),
                false,
                true);
        if (fleet == null) {
            return false;
        }
        fleet.getMemoryWithoutUpdate().set(FLEET_TAG_COURIER, true);
        fleet.getMemoryWithoutUpdate().set("$highlightComms", true);

        PersonAPI captain = createLionOfficer(
                "moci_hunt_lion_courier_cmd",
                "Cassian",
                "Vane",
                7,
                Personalities.STEADY,
                Ranks.SPACE_COMMANDER,
                false);
        FleetMemberAPI flagship = addShipIfExists(fleet, "Moci_eagle_LG_Attack", "eagle_LG_LionsHeart");
        if (flagship == null) return false;
        flagship.setShipName("LGS Messenger");
        flagship.setFlagship(true);
        flagship.setCaptain(captain);
        fleet.setCommander(captain);
        addMultipleShips(fleet, 2, "Moci_hammerhead_LG_Attack", "hammerhead_LG_LionsHeart");
        addMultipleShips(fleet, 2, "sunder_LG_LionsHeart");
        addMultipleShips(fleet, 2, "brawler_LG_LionsHeart");

        finalizeMissionFleet(fleet, flagship, false, false);
        placeFleetNearEntity(courierSystem, fleet, anchor, 220f);
        fleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, anchor, 120f,
                text("hunt_lion.assign_courier_wait", "在预定坐标待命"));

        trackTarget(fleet, flagship);
        return true;
    }

    private boolean spawnOuterHandoverStage() {
        SectorEntityToken anchor = pickOuterAnchor(courierSystem);
        if (anchor == null) anchor = pickOuterAnchor(null);
        if (anchor == null || !(anchor.getContainingLocation() instanceof StarSystemAPI)) {
            return false;
        }
        StarSystemAPI sys = (StarSystemAPI) anchor.getContainingLocation();
        List<JumpPointAPI> jps = findNearestJumpPoints(sys, anchor.getLocation(), 1);
        if (jps.isEmpty()) {
            return false;
        }

        this.outerSystem = sys;
        this.outerAnchor = anchor;
        this.outerEscapeJumpPoint = jps.get(0);
        this.outerEscapeTriggered = false;
        this.jumpChargeStarted = -1f;

        // 试航旗舰未封舱，保留原厂配置和 12 艘护航。
        CampaignFleetAPI mainFleet = createMissionBaseFleet(
                COVERT_FACTION_ID,
                FleetTypes.PATROL_LARGE,
                text("hunt_lion.fleet_outer_main", "狮心卫队接舰编队"),
                false,
                true);
        if (mainFleet == null) {
            return false;
        }
        mainFleet.getMemoryWithoutUpdate().set(FLEET_TAG_OUTER_MAIN, true);

        PersonAPI envoy = createLionOfficer(
                "moci_hunt_lion_envoy_cmd",
                "Valerius",
                "Kael",
                10,
                Personalities.STEADY,
                Ranks.SPACE_CAPTAIN,
                false);
        FleetMemberAPI flagship = addShipIfExists(mainFleet, "Moci_Limarch_LG_Base");
        if (flagship == null) {
            return false;
        }
        flagship.setShipName(FLAGSHIP_SHIP_NAME);
        flagship.setFlagship(true);
        flagship.setCaptain(envoy);
        mainFleet.setCommander(envoy);

        addMultipleShips(mainFleet, 1, "Moci_executor_Attack");
        addMultipleShips(mainFleet, 2, "Moci_Praesidium_Base");
        addMultipleShips(mainFleet, 2, "eagle_LG_LionsHeart", "Moci_eagle_LG_Attack");
        addMultipleShips(mainFleet, 3, "hammerhead_LG_LionsHeart", "Moci_hammerhead_LG_Attack");
        addMultipleShips(mainFleet, 2, "sunder_LG_LionsHeart");
        addMultipleShips(mainFleet, 2, "brawler_LG_LionsHeart");

        finalizeMissionFleet(mainFleet, flagship, true, false);
        placeFleetNearEntity(sys, mainFleet, anchor, 200f);
        mainFleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, anchor, 120f,
                text("hunt_lion.assign_outer_handover", "进行远航前船体调试"));

        // 2. 狮心卫队护航分队
        CampaignFleetAPI vanguard = createMissionBaseFleet(
                COVERT_FACTION_ID,
                FleetTypes.PATROL_MEDIUM,
                text("hunt_lion.fleet_outer_rearguard", "狮心卫队护航分队"),
                false,
                true);
        if (vanguard != null) {
            vanguard.getMemoryWithoutUpdate().set(FLEET_TAG_OUTER_REARGUARD, true);
            PersonAPI vanguardCmd = createLionOfficer(
                    "moci_hunt_lion_rearguard_cmd",
                    "Titus",
                    "Morn",
                    8,
                    Personalities.RECKLESS,
                    Ranks.SPACE_COMMANDER,
                    false);
            FleetMemberAPI vFlag = addShipIfExists(vanguard, "Moci_falcon_LG_Special", "Moci_eagle_LG_Attack");
            if (vFlag != null) {
                vFlag.setFlagship(true);
                vFlag.setCaptain(vanguardCmd);
                vanguard.setCommander(vanguardCmd);
            }
            addMultipleShips(vanguard, 2, "Moci_eagle_LG_Attack", "eagle_LG_LionsHeart");
            addMultipleShips(vanguard, 3, "Moci_hammerhead_LG_Attack", "hammerhead_LG_LionsHeart");
            addMultipleShips(vanguard, 2, "sunder_LG_LionsHeart");
            addMultipleShips(vanguard, 2, "brawler_LG_LionsHeart");

            finalizeMissionFleet(vanguard, vFlag, false, false);
            placeFleetNearEntity(sys, vanguard, anchor, 380f);
            vanguard.addAssignment(FleetAssignment.ORBIT_AGGRESSIVE, mainFleet, 120f,
                    text("hunt_lion.assign_rearguard_screen", "执行外围警戒"));
            this.rearguardFleet = vanguard;
        }

        trackTarget(mainFleet, flagship);
        return true;
    }

    private boolean selectParadeAnchor() {
        MarketAPI cap = resolveDiktatCapitalMarket();
        if (cap != null && cap.getPrimaryEntity() != null && cap.getStarSystem() != null) {
            this.exileMode = false;
            this.capitalMarket = cap;
            this.capitalSystem = cap.getStarSystem();
            SectorEntityToken primary = cap.getPrimaryEntity();
            SectorEntityToken orbitAnchor = capitalSystem.createToken(
                    primary.getLocation().x + 1280f,
                    primary.getLocation().y);
            capitalSystem.addEntity(orbitAnchor);
            orbitAnchor.setCircularOrbit(primary, (float) (Math.random() * 360.0), 1280f, 45f);
            this.paradeAnchor = orbitAnchor;
        } else {
            this.exileMode = true;
            this.capitalMarket = null;
            SectorEntityToken exileAnchor = pickOuterAnchor(outerSystem != null ? outerSystem : courierSystem);
            if (exileAnchor == null) {
                exileAnchor = pickOuterAnchor(null);
            }
            this.paradeAnchor = exileAnchor;
            this.capitalSystem = exileAnchor != null && exileAnchor.getContainingLocation() instanceof StarSystemAPI
                    ? (StarSystemAPI) exileAnchor.getContainingLocation()
                    : null;
        }

        return paradeAnchor != null && capitalSystem != null;
    }

    // 追踪期间也可能发生迁都或政权更替。保留原舰队的成员、损伤和回收标记。
    private void relocateParade() {
        removeParadeOrbit();
        if (!selectParadeAnchor()) {
            endWithLostTarget();
            return;
        }
        targetFleet.clearAssignments();
        if (exileMode) {
            targetFleet.setFaction(COVERT_FACTION_ID, false);
            targetFleet.setName(text("hunt_lion.fleet_exile_royal", "狮心卫队流亡主力"));
            targetFleet.setTransponderOn(false);
            targetFleet.getMemoryWithoutUpdate().set(MemFlags.MEMORY_KEY_NO_REP_IMPACT, true);
            targetFleet.getMemoryWithoutUpdate().set(MemFlags.FLEET_INTERACTION_DIALOG_CONFIG_OVERRIDE_GEN,
                    new HuntLionFIDConfig(true));
        }
        if (targetFleet.getContainingLocation() != capitalSystem) {
            targetFleet.getContainingLocation().removeEntity(targetFleet);
            capitalSystem.addEntity(targetFleet);
        }
        targetFleet.setLocation(paradeAnchor.getLocation().x + 120f, paradeAnchor.getLocation().y);
        orderParade(targetFleet);
        sendUpdateIfPlayerHasIntel(stage, false);
    }

    private boolean spawnCapitalOrExileStage() {
        if (!selectParadeAnchor()) return false;
        String factionId = exileMode ? COVERT_FACTION_ID : Factions.LIONS_GUARD;
        String fleetName = exileMode
                ? text("hunt_lion.fleet_exile_royal", "狮心卫队流亡主力")
                : text("hunt_lion.fleet_capital_royal", "狮心皇家卫队");

        CampaignFleetAPI royalFleet = createMissionBaseFleet(
                factionId,
                FleetTypes.PATROL_LARGE,
                fleetName,
                !exileMode,
                exileMode);
        if (royalFleet == null) {
            return false;
        }
        royalFleet.getMemoryWithoutUpdate().set(FLEET_TAG_CAPITAL_MAIN, true);

        PersonAPI lionCommander = createSupremeLionCommander();
        FleetMemberAPI flagship = addShipIfExists(royalFleet, "Moci_Limarch_LG_Special");
        if (flagship == null) {
            return false;
        }
        flagship.setShipName(FLAGSHIP_SHIP_NAME);
        installLionThronePermaMod(flagship);
        flagship.setFlagship(true);
        flagship.setCaptain(lionCommander);
        royalFleet.setCommander(lionCommander);

        // 完全体皇家近卫 48 艘护航阵容
        addMultipleShips(royalFleet, 4, "Moci_executor_Special", "Moci_executor_Attack");
        addMultipleShips(royalFleet, 2, "Moci_Arbitrager_Elite");
        addMultipleShips(royalFleet, 6, "Moci_Praesidium_Elite", "Moci_Praesidium_Base");
        addMultipleShips(royalFleet, 8, "Moci_falcon_LG_Special");
        addMultipleShips(royalFleet, 8, "Moci_eagle_LG_Special", "Moci_eagle_LG_Attack");
        addMultipleShips(royalFleet, 10, "Moci_hammerhead_LG_Special", "Moci_hammerhead_LG_Attack");
        addMultipleShips(royalFleet, 10, "Moci_sunder_LG_Special", "sunder_LG_LionsHeart");

        // 旗舰必可打捞，且打捞时自动剥离 5 个 Boss 通用 S 插，仅永久保留【狮心王座】
        finalizeMissionFleet(royalFleet, flagship, true, true);
        placeFleetNearEntity(capitalSystem, royalFleet, paradeAnchor, 120f);
        orderParade(royalFleet);
        trackTarget(royalFleet, flagship);
        return true;
    }

    private void orderParade(CampaignFleetAPI royalFleet) {
        royalFleet.addAssignment(FleetAssignment.ORBIT_PASSIVE, paradeAnchor, 1000000f,
                exileMode
                        ? text("hunt_lion.assign_exile_standby", "在隐蔽锚地集结整编")
                        : text("hunt_lion.assign_capital_parade", "沿轨道执行公开巡航"));

    }

    private static void installLionThronePermaMod(FleetMemberAPI flagship) {
        if (flagship == null || flagship.getVariant() == null) {
            return;
        }
        if (Global.getSettings().getHullModSpec(Moci_LionThrone.HULLMOD_ID) == null) {
            return;
        }
        ShipVariantAPI variant = flagship.getVariant().clone();
        variant.setSource(VariantSource.REFIT);
        // addPermaMod(id, false) 写入非 S 插内置特性，打捞清理 S 插时完好保留，且不占玩家 S 插上限
        variant.addPermaMod(Moci_LionThrone.HULLMOD_ID, false);
        flagship.setVariant(variant, false, true);
        flagship.updateStats();
    }

    private CampaignFleetAPI createPursuitFleet(String factionId, String fleetName, boolean fastStrike) {
        CampaignFleetAPI fleet = FleetFactoryV3.createEmptyFleet(factionId, FleetTypes.PATROL_LARGE, null);
        if (fleet == null) {
            return null;
        }
        fleet.setId("moci_hunt_lion_pursuit_" + Misc.genUID());
        fleet.setName(fleetName);
        fleet.setNoFactionInName(true);
        fleet.setNoAutoDespawn(true);
        fleet.setTransponderOn(!exileMode);

        MemoryAPI mem = fleet.getMemoryWithoutUpdate();
        mem.set(FLEET_TAG_PURSUIT, true);
        mem.set(MemFlags.MEMORY_KEY_MAKE_HOSTILE, true);
        mem.set(MemFlags.MEMORY_KEY_MAKE_AGGRESSIVE, true);
        mem.set(MemFlags.MEMORY_KEY_MAKE_ALWAYS_PURSUE, true);
        mem.set(MemFlags.MEMORY_KEY_ALLOW_LONG_PURSUIT, true);
        if (exileMode) mem.set(MemFlags.MEMORY_KEY_NO_REP_IMPACT, true);

        PersonAPI cmd = createLionOfficer(
                "moci_hunt_lion_pursuit_" + Misc.genUID(),
                "Severin",
                "Draco",
                10,
                Personalities.AGGRESSIVE,
                Ranks.SPACE_CAPTAIN,
                false);

        FleetMemberAPI flag;
        if (fastStrike) {
            flag = addShipIfExists(fleet, "Moci_falcon_LG_Special", "Moci_eagle_LG_Special");
            addMultipleShips(fleet, 2, "Moci_falcon_LG_Special");
            addMultipleShips(fleet, 3, "Moci_eagle_LG_Special", "Moci_eagle_LG_Attack");
            addMultipleShips(fleet, 4, "Moci_hammerhead_LG_Special", "Moci_hammerhead_LG_Attack");
            addMultipleShips(fleet, 4, "Moci_sunder_LG_Special", "sunder_LG_LionsHeart");
        } else {
            flag = addShipIfExists(fleet, "Moci_executor_Attack", "Moci_executor_Special");
            addMultipleShips(fleet, 1, "Moci_executor_Attack");
            addMultipleShips(fleet, 2, "Moci_Praesidium_Elite", "Moci_Praesidium_Base");
            addMultipleShips(fleet, 4, "eagle_LG_LionsHeart", "Moci_eagle_LG_Attack");
            addMultipleShips(fleet, 4, "hammerhead_LG_LionsHeart", "Moci_hammerhead_LG_Attack");
            addMultipleShips(fleet, 4, "brawler_LG_LionsHeart");
        }

        if (flag != null) {
            flag.setFlagship(true);
            flag.setCaptain(cmd);
            fleet.setCommander(cmd);
        }
        fleet.getFleetData().sort();
        MociFleetFlagshipHelper.syncFlagshipAndCommander(fleet, flag, cmd);
        for (FleetMemberAPI member : fleet.getMembersWithFightersCopy()) {
            member.getRepairTracker().setCR(1f);
        }
        fleet.forceSync();
        return fleet;
    }

    private static CampaignFleetAPI createMissionBaseFleet(
            String factionId,
            String fleetType,
            String name,
            boolean transponderOn,
            boolean noRepImpact) {
        String actualFaction = Global.getSector().getFaction(factionId) != null ? factionId : Factions.INDEPENDENT;
        CampaignFleetAPI fleet = FleetFactoryV3.createEmptyFleet(actualFaction, fleetType, null);
        if (fleet == null) {
            return null;
        }
        fleet.setId("moci_hunt_lion_" + Misc.genUID());
        fleet.setName(name);
        fleet.setNoFactionInName(true);
        fleet.setNoAutoDespawn(true);
        fleet.setTransponderOn(transponderOn);

        MemoryAPI mem = fleet.getMemoryWithoutUpdate();
        mem.set(MemFlags.MEMORY_KEY_MAKE_HOSTILE, true);
        mem.set(MemFlags.MEMORY_KEY_MAKE_ALWAYS_PURSUE, true);
        if (noRepImpact) {
            mem.set(MemFlags.MEMORY_KEY_NO_REP_IMPACT, true);
            mem.set(MemFlags.MEMORY_KEY_LOW_REP_IMPACT, true);
        }
        // 任务目标不主动跑离锚地。警报后仅断后队转向玩家。
        mem.set(MemFlags.FLEET_IGNORES_OTHER_FLEETS, true);
        mem.set(MemFlags.FLEET_IGNORED_BY_OTHER_FLEETS, true);
        mem.set(MemFlags.FLEET_INTERACTION_DIALOG_CONFIG_OVERRIDE_GEN, new HuntLionFIDConfig(noRepImpact));
        return fleet;
    }

    private static void finalizeMissionFleet(
            CampaignFleetAPI fleet,
            FleetMemberAPI flagship,
            boolean forceRecoverFlagship,
            boolean clearBossSModsOnRecovery) {
        fleet.getFleetData().sort();
        MociFleetFlagshipHelper.syncFlagshipAndCommander(fleet, flagship, fleet.getCommander());
        if (forceRecoverFlagship && flagship != null) {
            MociRecoverableShipHelper.prioritizeMissionShipForRecovery(fleet, flagship, clearBossSModsOnRecovery);
        }
        for (FleetMemberAPI member : fleet.getMembersWithFightersCopy()) {
            member.getRepairTracker().setCR(1f);
        }
        fleet.forceSync();
    }

    private static FleetMemberAPI addShipIfExists(CampaignFleetAPI fleet, String... variantIds) {
        if (fleet == null || variantIds == null) {
            return null;
        }
        for (String variantId : variantIds) {
            if (variantId == null || Global.getSettings().getVariant(variantId) == null) {
                continue;
            }
            FleetMemberAPI member = fleet.getFleetData().addFleetMember(variantId);
            if (member != null) {
                return member;
            }
        }
        return null;
    }

    private static void addMultipleShips(CampaignFleetAPI fleet, int count, String... variantCandidates) {
        for (int i = 0; i < count; i++) {
            addShipIfExists(fleet, variantCandidates);
        }
    }

    private static PersonAPI createLionOfficer(
            String id,
            String first,
            String last,
            int level,
            String personality,
            String rankId,
            boolean fullBossSkills) {
        FactionAPI lg = Global.getSector().getFaction(Factions.LIONS_GUARD);
        if (lg == null) {
            lg = Global.getSector().getFaction(Factions.DIKTAT);
        }
        PersonAPI officer = lg.createRandomPerson(FullName.Gender.MALE);
        officer.setId(id);
        officer.getName().setFirst(first);
        officer.getName().setLast(last);
        officer.setGender(FullName.Gender.MALE);
        officer.setPersonality(personality);
        officer.setRankId(rankId);
        officer.setPostId(Ranks.POST_FLEET_COMMANDER);
        officer.getStats().setLevel(level);

        if (fullBossSkills) {
            applySupremeLionSkills(officer);
        } else {
            officer.getStats().setSkillLevel("helmsmanship", 2f);
            officer.getStats().setSkillLevel("combat_endurance", 2f);
            officer.getStats().setSkillLevel("impact_mitigation", 2f);
            officer.getStats().setSkillLevel("target_analysis", 2f);
            officer.getStats().setSkillLevel("energy_weapon_mastery", 2f);
            officer.getStats().setSkillLevel("systems_expertise", 2f);
            officer.getStats().setSkillLevel("ordnance_expert", 2f);
            if (level >= 10) {
                officer.getStats().setSkillLevel("polarized_armor", 2f);
                officer.getStats().setSkillLevel("gunnery_implants", 2f);
                officer.getStats().setSkillLevel("tactical_drills", 1f);
            }
        }
        return officer;
    }

    private static PersonAPI createSupremeLionCommander() {
        PersonAPI lion = createLionOfficer(
                "moci_hunt_lion_andrada_arthur",
                "Philip",
                "Andrada",
                15,
                Personalities.RECKLESS,
                Ranks.FACTION_LEADER,
                true);
        String andradaSprite = Global.getSettings().getSpriteName("characters", "andrada");
        if (andradaSprite != null && !andradaSprite.trim().isEmpty()) {
            lion.setPortraitSprite(andradaSprite);
        }
        return lion;
    }

    // 沿用旧悬赏的 15 级指挥官和舰队技能，两版原版均有 14 项现行舰长战斗技能。
    private static void applySupremeLionSkills(PersonAPI officer) {
        officer.getStats().setSkillLevel("cybernetic_augmentation", 1f);
        officer.getStats().setSkillLevel("tactical_drills", 1f);
        officer.getStats().setSkillLevel("electronic_warfare", 1f);
        officer.getStats().setSkillLevel("flux_regulation", 1f);
        officer.getStats().setSkillLevel("support_doctrine", 1f);
        officer.getStats().setSkillLevel("coordinated_maneuvers", 1f);
        officer.getStats().setSkillLevel("derelict_contingent", 1f);

        officer.getStats().setSkillLevel("helmsmanship", 2f);
        officer.getStats().setSkillLevel("combat_endurance", 2f);
        officer.getStats().setSkillLevel("impact_mitigation", 2f);
        officer.getStats().setSkillLevel("damage_control", 2f);
        officer.getStats().setSkillLevel("field_modulation", 2f);
        officer.getStats().setSkillLevel("point_defense", 2f);
        officer.getStats().setSkillLevel("target_analysis", 2f);
        officer.getStats().setSkillLevel("ballistic_mastery", 2f);
        officer.getStats().setSkillLevel("systems_expertise", 2f);
        officer.getStats().setSkillLevel("missile_specialization", 2f);
        officer.getStats().setSkillLevel("gunnery_implants", 2f);
        officer.getStats().setSkillLevel("energy_weapon_mastery", 2f);
        officer.getStats().setSkillLevel("ordnance_expert", 2f);
        officer.getStats().setSkillLevel("polarized_armor", 2f);
    }

    private static SectorEntityToken pickOuterAnchor(StarSystemAPI excludedSystem) {
        WeightedRandomPicker<SectorEntityToken> picker = new WeightedRandomPicker<>();
        for (StarSystemAPI system : Global.getSector().getStarSystems()) {
            if (system == null || system == excludedSystem) {
                continue;
            }
            if (system.hasTag(Tags.THEME_CORE)
                    || system.hasTag(Tags.THEME_CORE_POPULATED)
                    || system.hasTag(Tags.THEME_HIDDEN)
                    || system.hasTag(Tags.SYSTEM_CUT_OFF_FROM_HYPER)) {
                continue;
            }
            if (!Global.getSector().getEconomy().getMarkets(system).isEmpty()) {
                continue;
            }
            List<SectorEntityToken> jumpPoints = system.getJumpPoints();
            if (jumpPoints == null || jumpPoints.stream().noneMatch(Moci_HuntTheLionMissionPlugin::isExit)) {
                continue;
            }

            float distSq = system.getLocation().lengthSquared();
            // 优先选择核心外围到深空区，无需开方直接用平方权重分级
            float weight = distSq > 400000000f ? 3f : 1.5f;
            for (PlanetAPI planet : system.getPlanets()) {
                if (planet == null || planet.isStar()) {
                    continue;
                }
                picker.add(planet, planet.isGasGiant() ? weight * 2f : weight);
            }
        }
        return picker.pick();
    }

    private static boolean isExit(SectorEntityToken token) {
        if (!(token instanceof JumpPointAPI jump)) return false;
        for (JumpPointAPI.JumpDestination entry : jump.getDestinations()) {
            SectorEntityToken destination = entry.getDestination();
            if (destination != null && destination.getContainingLocation() != null
                    && destination.getContainingLocation().isHyperspace()) return true;
        }
        return false;
    }

    private static List<JumpPointAPI> findNearestJumpPoints(StarSystemAPI system, Vector2f refLoc, int limit) {
        List<JumpPointAPI> all = new ArrayList<>();
        if (system == null) {
            return all;
        }
        for (SectorEntityToken token : system.getJumpPoints()) {
            if (isExit(token)) {
                all.add((JumpPointAPI) token);
            }
        }
        all.sort((a, b) -> Float.compare(
                Misc.getDistanceSq(a.getLocation(), refLoc),
                Misc.getDistanceSq(b.getLocation(), refLoc)));
        if (all.size() <= limit) {
            return all;
        }
        return new ArrayList<>(all.subList(0, limit));
    }

    private static void placeFleetNearEntity(LocationAPI location, CampaignFleetAPI fleet,
                                             SectorEntityToken anchor, float extraOffset) {
        location.addEntity(fleet);
        Vector2f pos = Misc.getPointAtRadius(anchor.getLocation(), anchor.getRadius() + extraOffset);
        fleet.setLocation(pos.x, pos.y);
    }

    private static void adjustFactionReputation(String factionId, float delta) {
        if (Global.getSector() == null || Global.getSector().getFaction(factionId) == null) {
            return;
        }
        CustomRepImpact impact = new CustomRepImpact();
        impact.delta = delta;
        Global.getSector().adjustPlayerReputation(
                new RepActionEnvelope(RepActions.CUSTOM, impact, null, null, true, true),
                factionId);
    }

    private static void notifyCampaignMessage(String msg, Color color) {
        CampaignUIAPI ui = Global.getSector() != null ? Global.getSector().getCampaignUI() : null;
        if (ui != null && msg != null && !msg.isEmpty()) {
            ui.addMessage(msg, color);
        }
    }

    private static void setGlobalFlag(String key, boolean value) {
        if (Global.getSector() != null) {
            Global.getSector().getMemoryWithoutUpdate().set(key, value);
        }
    }

    private String getImportantKey() {
        return "moci_hunt_the_lion_target";
    }

    private static class HuntLionFIDConfig implements FleetInteractionDialogPluginImpl.FIDConfigGen {
        private final boolean covert;

        HuntLionFIDConfig(boolean covert) {
            this.covert = covert;
        }

        @Override
        public FleetInteractionDialogPluginImpl.FIDConfig createConfig() {
            FleetInteractionDialogPluginImpl.FIDConfig config = new FleetInteractionDialogPluginImpl.FIDConfig();
            config.alwaysPursue = true;
            config.pullInStations = false;
            config.pullInEnemies = false;
            config.impactsEnemyReputation = !covert;
            config.withSalvage = true;
            config.printXPToDialog = true;
            config.delegate = new FleetInteractionDialogPluginImpl.BaseFIDDelegate() {
                @Override
                public void battleContextCreated(InteractionDialogAPI dialog, BattleCreationContext bcc) {
                    bcc.aiRetreatAllowed = false;
                    bcc.objectivesAllowed = false;
                    bcc.fightToTheLast = true;
                }
            };
            return config;
        }
    }

    // =========================================================================
    // Intel UI 展示
    // =========================================================================

    @Override
    public boolean runWhilePaused() {
        return false;
    }

    @Override
    public String getName() {
        if (stage == Stage.COURIER_HUNT) {
            return text("hunt_lion.name_stage1", "猎杀雄狮：外围线索");
        }
        if (stage == Stage.OUTER_HANDOVER) {
            return text("hunt_lion.name_stage2", "猎杀雄狮：试航锚地");
        }
        if (stage == Stage.CAPITAL_PARADE) {
            return exileMode
                    ? text("hunt_lion.name_stage3_exile", "猎杀雄狮：丧家之狮")
                    : text("hunt_lion.name_stage3_capital", "猎杀雄狮：首都巡航");
        }
        if (stage == Stage.CAPITAL_ESCAPE) {
            return text("hunt_lion.name_stage4_escape", "猎杀雄狮：撤离战区");
        }
        if (stage == Stage.LOST_TARGET) return text("hunt_lion.lost_target", "猎杀雄狮：目标失联");
        return text("hunt_lion.name_completed", "猎杀雄狮");
    }

    @Override
    public String getSortString() {
        return getName();
    }

    @Override
    public void createIntelInfo(TooltipMakerAPI info, ListInfoMode mode) {
        info.addPara(getName(), getTitleColor(mode), 0f);
        addBulletPoints(info, mode);
    }

    @Override
    protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode, boolean isUpdate, Color tc, float initPad) {
        Color h = Misc.getHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();
        bullet(info);

        if (stage == Stage.COURIER_HUNT) {
            String sysName = courierSystem != null ? courierSystem.getNameWithLowercaseTypeShort() : "未知星系";
            int left = Math.max(1, (int) Math.ceil(COURIER_DEADLINE_DAYS - stageDaysElapsed));
            info.addPara(formatText("hunt_lion.bullet_stage1",
                    "前往 {system} 调查狮心卫队勤务分队（剩余 {days} 天）",
                    Moci_TextLoader.mapOf("system", sysName, "days", String.valueOf(left))),
                    initPad, tc, h, sysName, String.valueOf(left));
        } else if (stage == Stage.OUTER_HANDOVER) {
            String sysName = outerSystem != null ? outerSystem.getNameWithLowercaseTypeShort() : "边缘星系";
            int left = outerDaysLeft();
            info.addPara(formatText("hunt_lion.bullet_stage2",
                    "前往 {system} 拦截试航中的 LGS Arthur（剩余 {days} 天）",
                    Moci_TextLoader.mapOf("system", sysName, "days", String.valueOf(left))),
                    initPad, tc, h, sysName, String.valueOf(left));
        } else if (stage == Stage.CAPITAL_PARADE) {
            String locName = getCapitalDisplayName();
            info.addPara(formatText("hunt_lion.bullet_stage3",
                    "前往 {place} 击毁 LGS Arthur（悬赏 {credits}）",
                    Moci_TextLoader.mapOf("place", locName, "credits", Misc.getDGSCredits(CAPITAL_CREDIT_REWARD))),
                    initPad, tc, h, locName, Misc.getDGSCredits(CAPITAL_CREDIT_REWARD));
        } else if (stage == Stage.CAPITAL_ESCAPE) {
            String sysName = capitalSystem != null ? capitalSystem.getNameWithLowercaseTypeShort() : "当前星系";
            info.addPara(formatText(exileMode ? "hunt_lion.bullet_escape_exile" : "hunt_lion.bullet_stage4",
                    "摆脱防卫舰队追捕，离开 {system}",
                    Moci_TextLoader.mapOf("system", sysName)),
                    initPad, bad, h, sysName);
        } else if (stage == Stage.COMPLETED_OUTER) {
            info.addPara(text("hunt_lion.bullet_done_outer", "已在试航锚地摧毁尚未完工的 LGS Arthur。"), initPad, tc, h);
        } else if (stage == Stage.COMPLETED_CAPITAL) {
            info.addPara(text("hunt_lion.bullet_done_capital", "已击毁完成改装的 LGS Arthur 并成功脱离追捕。"), initPad, tc, h);
        }

        unindent(info);
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        Color h = Misc.getHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();
        float pad = 10f;

        info.addSectionHeading(text("common.section_summary", "任务简述"), Alignment.MID, pad);
        if (stage == Stage.LOST_TARGET) {
            info.addPara(text("hunt_lion.desc_lost_target", "雇主无法核实战果，委托已撤销。"), pad, bad);
            return;
        }
        if (stage == Stage.COURIER_HUNT) {
            info.addPara(text("hunt_lion.desc_stage1_a",
                    "一位匿名的霸主雇主通过中间人找上了你。近期有数笔绕开辛达正规海军账目的资金流向了核心星域外围，一批狮心卫队军官也关闭应答器悄然离境，疑似正在秘密接收某艘重型舰艇。"), pad);
            String sysName = courierSystem != null ? courierSystem.getNameWithLowercaseType() : "外围星系";
            String anchorName = courierAnchor != null ? courierAnchor.getName() : "中转锚点";
            LabelAPI l = info.addPara(formatText("hunt_lion.desc_stage1_b",
                    "线人目前只摸到了一处中转联络点：一支狮心卫队勤务分队正在 {system} 的 {anchor} 附近待命。去截住他们，查清交接目标的底细与确切位置。",
                    Moci_TextLoader.mapOf("system", sysName, "anchor", anchorName)), pad, h, sysName, anchorName);
            l.setHighlight(sysName, anchorName);
        } else if (stage == Stage.OUTER_HANDOVER) {
            info.addPara(text(resolveCurrentWorldLine() == WorldLine.DIKTAT_EXILE ? "hunt_lion.desc_stage2_log_exile" : "hunt_lion.desc_stage2_log",
                    "从勤务船提取的工程验收单揭开了目标真容：一艘在蓝图层面大改过的 边境-级 (LG) 无畏舰，代号“LGS Arthur”。承包商在备注栏中注明，舰桥后方打通的三层主舱段虽然预留了大功率独立供能与重型医疗维生管路，但甲方拒绝在外部船坞交付核心舱段，目前舰内预留区仍为空置状态，部分武器校准亦未收尾，需待押运回 Sindria 内部船坞后再行封舱安装。"), pad);
            String sysName = outerSystem != null ? outerSystem.getNameWithLowercaseType() : "边缘星系";
            String anchorName = outerAnchor != null ? outerAnchor.getName() : "秘密锚地";
            LabelAPI l = info.addPara(formatText("hunt_lion.desc_stage2_target",
                    "接舰编队目前停泊在 {system} 的 {anchor} 附近做起航前检查。押运官显然接到了严令——一旦发现可疑舰队逼近，外围护航分队会不惜代价上来拖延，掩护 LGS Arthur 直接撤往跳跃点。",
                    Moci_TextLoader.mapOf("system", sysName, "anchor", anchorName)), pad, h, sysName, anchorName);
            l.setHighlight(sysName, anchorName);
        } else if (stage == Stage.CAPITAL_PARADE) {
            info.addPara(getEscalationNarrative(), pad);
            String place = getCapitalDisplayName();
            if (exileMode) {
                info.addPara(formatText("hunt_lion.desc_stage3_exile",
                        "由于 Askonia 政局崩盘，押运编队没有返回核心星域，而是带着“LGS Arthur”在 {place} 与拒绝投降的狮心卫队残部汇合，并利用随船撤出的封存设备完成了最后的封舱改装。雇主将赏金提到了 {credits}，要求彻底解决掉这支残军。",
                        Moci_TextLoader.mapOf("place", place, "credits", Misc.getDGSCredits(CAPITAL_CREDIT_REWARD))),
                        pad, h, place, Misc.getDGSCredits(CAPITAL_CREDIT_REWARD));
            } else {
                info.addPara(formatText("hunt_lion.desc_stage3_capital",
                        "暗杀的窗口已经错过。“LGS Arthur”在返回本土船坞完成封舱改装后，正由整支狮心皇家卫队护航，在 {place} 外围轨道高调巡航；辛达官方广播甚至宣称最高元首正在舰上亲自检阅舰队。中间人传来了雇主的新条件：赏金提高至 {credits}，在众目睽睽之下击毁这艘旗舰——至于得罪整个星系防御舰队之后怎么逃命，得由你自己想办法。",
                        Moci_TextLoader.mapOf("place", place, "credits", Misc.getDGSCredits(CAPITAL_CREDIT_REWARD))),
                        pad, bad, place, Misc.getDGSCredits(CAPITAL_CREDIT_REWARD));
            }
        } else if (stage == Stage.CAPITAL_ESCAPE) {
            String sysName = capitalSystem != null ? capitalSystem.getNameWithLowercaseType() : "目标星系";
            info.addPara(formatText(exileMode ? "hunt_lion.desc_escape_exile" : "hunt_lion.desc_stage4_escape",
                    "“LGS Arthur”已在轨道上化作残骸，但你在人家家门口动手的行为瞬间引爆了 {system} 的防卫网。多支拦截编队正赶往跳跃点试图把你堵死在星系内，带着你的战利品冲出去，进入超空间后雇主自会结清尾款。",
                    Moci_TextLoader.mapOf("system", sysName)), pad, bad, sysName);
        } else if (stage == Stage.COMPLETED_OUTER) {
            info.addPara(text("hunt_lion.desc_done_outer",
                    "接管“LGS Arthur”残骸时，你的工程人员在舰桥后方找到了验收单上提到的那处改装区：三层甲板被彻底打通，只留下一间空空荡荡的无菌舱室，成捆尚未接通的维生管路与高压电缆盘在舱壁上，舱门旁焊着一块只刻了“Arthur”字样的铭牌。没人知道狮心卫队原本打算把谁装进这里。Askonia 的公开频道对此一片死寂，一百万星币随后悄无声息地汇入了你的账户。"), pad);
        } else if (stage == Stage.COMPLETED_CAPITAL) {
            info.addPara(text(exileMode ? "hunt_lion.desc_done_exile" : "hunt_lion.desc_done_capital",
                    "脱离追捕进入超空间后，技术主管带人切开了“LGS Arthur”舰桥后方那间被彻底焊死的封闭舱室。浓重的冷却液气味扑面而来——中央的维生槽在先前的殉爆与失压中早已损毁，散落的神经接驳线缆间已无法辨认出舱内“乘员”的确切身份，只剩角落铭牌上一串模糊的内部立项编号。轮机长拆除了损毁的维生槽，将外围重铺的散热母线与装甲极化管路直接并入主舰桥。两百五十万星币如约到账；而辛达的官方新闻只宣称“成功击退了一伙流窜海盗的挑衅”，对“LGS Arthur”只字未提。"), pad);
        }

        info.addSectionHeading(text("common.section_status", "当前状态"), Alignment.MID, pad);
        if (stage == Stage.COURIER_HUNT) {
            int left = Math.max(1, (int) Math.ceil(COURIER_DEADLINE_DAYS - stageDaysElapsed));
            info.addPara(formatText("hunt_lion.status_days_left", "预计停留时间：约 {days} 天",
                    Moci_TextLoader.mapOf("days", String.valueOf(left))), pad, h, String.valueOf(left));
        } else if (stage == Stage.OUTER_HANDOVER) {
            int left = outerDaysLeft();
            info.addPara(formatText(jumpChargeStarted >= 0f ? "hunt_lion.status_charging" : "hunt_lion.status_outer_reward",
                    "委托报酬：{credits}（预计起航剩余 {days} 天）",
                    Moci_TextLoader.mapOf("credits", Misc.getDGSCredits(OUTER_CREDIT_REWARD), "days", String.valueOf(left))),
                    pad, h, Misc.getDGSCredits(OUTER_CREDIT_REWARD), String.valueOf(left));
        } else if (stage == Stage.CAPITAL_PARADE) {
            info.addPara(formatText(exileMode ? "hunt_lion.status_exile_reward" : "hunt_lion.status_capital_reward",
                    "追加报酬：{credits}（警告：在首都星系开火将招致全面围捕）",
                    Moci_TextLoader.mapOf("credits", Misc.getDGSCredits(CAPITAL_CREDIT_REWARD))),
                    pad, bad, Misc.getDGSCredits(CAPITAL_CREDIT_REWARD));
        } else if (stage == Stage.CAPITAL_ESCAPE) {
            info.addPara(text(exileMode ? "hunt_lion.status_escape_exile" : "hunt_lion.status_escaping", "当前目标：脱离追捕舰队，跃入超空间离开当前星系。"), pad, bad);
        } else {
            info.addPara(text("common.mission_completed", "任务已完成。"), pad, h);
        }
    }

    private int outerDaysLeft() {
        float left = OUTER_DEADLINE_DAYS - stageDaysElapsed;
        if (jumpChargeStarted >= 0f) {
            left = Math.min(left, JUMP_CHARGE_REQUIRED_DAYS - (stageDaysElapsed - jumpChargeStarted));
        }
        return Math.max(1, (int) Math.ceil(left));
    }

    private String getCapitalDisplayName() {
        if (!exileMode && capitalMarket != null) {
            return capitalMarket.getName() + " (" + capitalSystem.getNameWithLowercaseTypeShort() + ")";
        }
        if (paradeAnchor != null && capitalSystem != null) {
            return paradeAnchor.getName() + " (" + capitalSystem.getNameWithLowercaseTypeShort() + ")";
        }
        return "未知空域";
    }

    private String getEscalationNarrative() {
        if (escalationReason == EscalationReason.COURIER_SPOOKED) {
            return text("hunt_lion.escalate_spooked",
                    "勤务分队在遭到强行扫描后立刻发出了紧急警报，外围锚地的接舰编队随即提前拔锚撤离。");
        }
        if (escalationReason == EscalationReason.OUTER_JUMPED_OUT) {
            return text("hunt_lion.escalate_jumped",
                    "在护航分队的死命拖延下，“LGS Arthur”没有恋战，径直冲入跳跃点脱离了外围星系。");
        }
        return text("hunt_lion.escalate_timeout",
                "等你腾出手来时，外围锚地早已人去楼空，接舰编队已按原定日程完成了超空间转移。");
    }

    @Override
    public FactionAPI getFactionForUIColors() {
        if (stage == Stage.CAPITAL_PARADE || stage == Stage.CAPITAL_ESCAPE) {
            FactionAPI lg = Global.getSector().getFaction(Factions.LIONS_GUARD);
            if (lg != null) {
                return lg;
            }
        }
        FactionAPI heg = Global.getSector().getFaction(Factions.HEGEMONY);
        return heg != null ? heg : Global.getSector().getPlayerFaction();
    }

    @Override
    public String getIcon() {
        if (stage == Stage.CAPITAL_PARADE || stage == Stage.CAPITAL_ESCAPE || stage == Stage.COMPLETED_CAPITAL) {
            String andrada = Global.getSettings().getSpriteName("characters", "andrada");
            if (andrada != null && !andrada.trim().isEmpty()) {
                return andrada;
            }
        }
        if (targetFleet != null && targetFleet.getCommander() != null) {
            String portrait = targetFleet.getCommander().getPortraitSprite();
            if (portrait != null && !portrait.trim().isEmpty()) {
                return portrait;
            }
        }
        return "graphics/hullmods/special_modifications.png";
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = super.getIntelTags(map);
        tags.add(Tags.INTEL_BOUNTY);
        tags.add(Tags.INTEL_MISSIONS);
        tags.add("Moci");
        return tags;
    }

    @Override
    public SectorEntityToken getMapLocation(SectorMapAPI map) {
        if (stage == Stage.COURIER_HUNT) {
            return targetFleet != null ? targetFleet : courierAnchor;
        }
        if (stage == Stage.OUTER_HANDOVER) {
            return targetFleet != null ? targetFleet : outerAnchor;
        }
        if (stage == Stage.CAPITAL_PARADE) {
            return targetFleet != null ? targetFleet : paradeAnchor;
        }
        if (stage == Stage.CAPITAL_ESCAPE) {
            if (Global.getSector().getPlayerFleet().getContainingLocation() == capitalSystem) {
                List<JumpPointAPI> exits = findNearestJumpPoints(capitalSystem, Global.getSector().getPlayerFleet().getLocation(), 1);
                if (!exits.isEmpty()) return exits.get(0);
            }
            return capitalMarket != null ? capitalMarket.getPrimaryEntity() : paradeAnchor;
        }
        return null;
    }

    private static String text(String key, String fallback) {
        return Moci_TextLoader.getText(TEXT_ID, key, fallback);
    }

    private static String formatText(String key, String fallback, Map<String, String> replacements) {
        String raw = text(key, fallback);
        if (replacements == null) {
            return raw;
        }
        for (Map.Entry<String, String> entry : replacements.entrySet()) {
            raw = raw.replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return raw;
    }
}
