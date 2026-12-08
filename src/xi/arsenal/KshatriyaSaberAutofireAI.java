package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.AutofireAIPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatUIAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.WeaponGroupAPI;
import org.lwjgl.util.vector.Vector2f;

/**
 * 刹帝利光剑专用 AI：
 * 仅在 AI 驾驶（或玩家开启自动驾驶）时工作；当刹帝利处于敌舰侧方或后方（避开敌舰正面主火力弧）
 * 且幅能安全时，主动驱动靠近敌舰并在挥砍距离内通过 KshatriyaSaberCombo 触发光剑连段。
 */
public final class KshatriyaSaberAutofireAI implements AutofireAIPlugin {
    public static final String WEAPON_ID = "Moci_NZ_666_beam_saber";
    private static final String STATE_KEY = "xi.arsenal.kshatriya.saberAiState";

    private static final float RETARGET_INTERVAL = 0.25f;
    private static final float APPROACH_GAP_MAX = 780f;
    private static final float SWING_GAP_MAX = 320f;
    private static final float FLANK_MIN_ANGLE = 55f;
    private static final float MAX_SAFE_FLUX = 0.78f;

    private static final class SharedState {
        float lastTickTime = -1f;
        float retargetTimer = 0f;
        ShipAPI target;
        final Vector2f aim = new Vector2f();
    }

    private final WeaponAPI weapon;

    public KshatriyaSaberAutofireAI(WeaponAPI weapon) {
        this.weapon = weapon;
    }

    private static SharedState stateOf(ShipAPI ship) {
        Object obj = ship.getCustomData().get(STATE_KEY);
        if (obj instanceof SharedState state) return state;
        SharedState created = new SharedState();
        ship.setCustomData(STATE_KEY, created);
        return created;
    }

    private static boolean isPlayerManual(CombatEngineAPI engine, ShipAPI ship) {
        if (ship != engine.getPlayerShip()) return false;
        CombatUIAPI ui = engine.getCombatUI();
        return ui != null && !ui.isAutopilotOn();
    }

    @Override
    public void advance(float amount) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused() || weapon == null) return;
        ShipAPI ship = weapon.getShip();
        if (ship == null || !ship.isAlive() || ship.isHulk() || !engine.isEntityInPlay(ship)) return;

        KshatriyaSaberCombo combo = KshatriyaSaberCombo.current(ship);
        WeaponGroupAPI group = ship.getWeaponGroupFor(weapon);
        boolean playerManual = isPlayerManual(engine, ship);
        if (playerManual) {
            if (group == null || group == ship.getSelectedGroupAPI() || !group.isAutofiring()
                    || ship.isHoldFire() || ship.isHoldFireOneFrame()) return;
            if (weapon.isDisabled() || weapon.isPermanentlyDisabled()) return;
            if (ship.controlsLocked() || ship.isPhased()
                    || ship.getFluxTracker().isOverloadedOrVenting()
                    || ship.getFluxLevel() > MAX_SAFE_FLUX) return;
            if (combo == null || (combo.active() && !combo.isAiAttacking())) return;
            // 玩家手操且该光剑组开启自动开火：不抢舵，仅当敌舰已进入前方近战挥砍范围内时自动出剑
            ShipAPI nearby = pickCloseFrontTarget(engine, ship);
            if (nearby != null) {
                combo.triggerAiAttack(group, nearby);
            }
            return;
        }

        // 若本把光剑已损坏则让另一把完好的光剑接手决策
        if (weapon.isDisabled() || weapon.isPermanentlyDisabled()) return;

        // 每帧同一艘船只做一次战术决策，避免左右两把光剑实例重复驱动
        SharedState state = stateOf(ship);
        float now = engine.getTotalElapsedTime(false);
        if (Math.abs(now - state.lastTickTime) < 1e-5f) return;
        state.lastTickTime = now;

        if (ship.controlsLocked() || ship.isPhased()
                || ship.getFluxTracker().isOverloadedOrVenting()
                || ship.getFluxLevel() > MAX_SAFE_FLUX) {
            state.target = null;
            return;
        }

        state.retargetTimer -= amount;
        if (state.retargetTimer <= 0f || !isValidFlankTarget(engine, ship, state.target)) {
            state.retargetTimer = RETARGET_INTERVAL;
            state.target = pickFlankTarget(engine, ship);
        }

        ShipAPI enemy = state.target;
        if (enemy == null) return;
        state.aim.set(enemy.getLocation());

        float dx = enemy.getLocation().x - ship.getLocation().x;
        float dy = enemy.getLocation().y - ship.getLocation().y;
        float distSq = dx * dx + dy * dy;
        float combinedR = ship.getCollisionRadius() + enemy.getCollisionRadius();
        float approachMax = APPROACH_GAP_MAX + combinedR;
        if (distSq > approachMax * approachMax) return;

        float bearingToEnemy = (float) Math.toDegrees(Math.atan2(dy, dx));
        float facingErr = (float) Math.IEEEremainder(bearingToEnemy - ship.getFacing(), 360f);

        float swingMax = SWING_GAP_MAX + combinedR;
        if (distSq > swingMax * swingMax) {
            // 位于敌舰侧方/后方但尚在光剑距离外：主动转向并加速靠近
            if (facingErr > 6f) ship.giveCommand(ShipCommand.TURN_LEFT, null, 0);
            else if (facingErr < -6f) ship.giveCommand(ShipCommand.TURN_RIGHT, null, 0);
            if (Math.abs(facingErr) < 42f) {
                ship.giveCommand(ShipCommand.ACCELERATE, null, 0);
            }
            return;
        }

        // 进入挥砍接敌范围：对准并触发光剑连段
        if (Math.abs(facingErr) > 55f) {
            if (facingErr > 0f) ship.giveCommand(ShipCommand.TURN_LEFT, null, 0);
            else ship.giveCommand(ShipCommand.TURN_RIGHT, null, 0);
            return;
        }

        if (combo != null && group != null) {
            combo.triggerAiAttack(group, enemy);
        }
    }

    private static ShipAPI pickCloseFrontTarget(CombatEngineAPI engine, ShipAPI ship) {
        ShipAPI best = null;
        float bestDistSq = Float.MAX_VALUE;
        Vector2f origin = ship.getLocation();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.isStationModule() || !other.isAlive() || other.isHulk()
                    || other.isPiece() || other.isFighter() || other.isDrone() || other.isPhased()
                    || other.getOwner() != 1 - ship.getOwner()
                    || !engine.isEntityInPlay(other)
                    || !engine.isAwareOf(ship.getOwner(), other) || !inSwingArc(ship, other)) continue;
            float dx = other.getLocation().x - origin.x;
            float dy = other.getLocation().y - origin.y;
            float d2 = dx * dx + dy * dy;
            if (d2 < bestDistSq) {
                bestDistSq = d2;
                best = other;
            }
        }
        return best;
    }

    static boolean inSwingArc(ShipAPI ship, ShipAPI enemy) {
        float dx = enemy.getLocation().x - ship.getLocation().x;
        float dy = enemy.getLocation().y - ship.getLocation().y;
        float reach = SWING_GAP_MAX + ship.getCollisionRadius() + enemy.getCollisionRadius();
        if (dx * dx + dy * dy > reach * reach) return false;
        float bearing = (float) Math.toDegrees(Math.atan2(dy, dx));
        return Math.abs(Math.IEEEremainder(bearing - ship.getFacing(), 360f)) <= 55f;
    }

    private static boolean isValidFlankTarget(CombatEngineAPI engine, ShipAPI ship, ShipAPI enemy) {
        if (enemy == null || !enemy.isAlive() || enemy.isHulk() || enemy.isPiece()
                || enemy.isFighter() || enemy.isDrone() || enemy.isPhased()
                || enemy.getOwner() != 1 - ship.getOwner()
                || !engine.isEntityInPlay(enemy)
                || !engine.isAwareOf(ship.getOwner(), enemy)) {
            return false;
        }
        float dx = ship.getLocation().x - enemy.getLocation().x;
        float dy = ship.getLocation().y - enemy.getLocation().y;
        float maxDist = APPROACH_GAP_MAX + ship.getCollisionRadius() + enemy.getCollisionRadius();
        if (dx * dx + dy * dy > maxDist * maxDist) return false;
        float bearingFromEnemy = (float) Math.toDegrees(Math.atan2(dy, dx));
        float flankAngle = Math.abs((float) Math.IEEEremainder(bearingFromEnemy - enemy.getFacing(), 360f));
        return flankAngle >= FLANK_MIN_ANGLE;
    }

    private static ShipAPI pickFlankTarget(CombatEngineAPI engine, ShipAPI ship) {
        ShipAPI primary = ship.getShipTarget();
        if (isValidFlankTarget(engine, ship, primary)) return primary;
        ShipAPI best = null;
        float bestDistSq = Float.MAX_VALUE;
        Vector2f origin = ship.getLocation();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.isStationModule() || !isValidFlankTarget(engine, ship, other)) continue;
            float dx = other.getLocation().x - origin.x;
            float dy = other.getLocation().y - origin.y;
            float d2 = dx * dx + dy * dy;
            if (d2 < bestDistSq) {
                bestDistSq = d2;
                best = other;
            }
        }
        return best;
    }

    @Override public boolean shouldFire() { return false; }
    @Override public void forceOff() {
        ShipAPI ship = weapon == null ? null : weapon.getShip();
        if (ship != null) {
            KshatriyaSaberCombo combo = KshatriyaSaberCombo.current(ship);
            if (combo != null && combo.isAiAttacking()) combo.clearAiControl();
        }
    }
    @Override public Vector2f getTarget() {
        ShipAPI ship = weapon == null ? null : weapon.getShip();
        if (ship == null) return null;
        SharedState s = stateOf(ship);
        return s.target == null ? null : s.aim;
    }
    @Override public ShipAPI getTargetShip() {
        ShipAPI ship = weapon == null ? null : weapon.getShip();
        return ship == null ? null : stateOf(ship).target;
    }
    @Override public WeaponAPI getWeapon() { return weapon; }
    @Override public MissileAPI getTargetMissile() { return null; }
}
