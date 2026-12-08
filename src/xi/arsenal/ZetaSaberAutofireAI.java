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
 * Z高达单手光束军刀专用 AI（MS形态有效）：
 * - AI 驾驶时：在敌舰侧方/后方且幅能安全时主动靠近并触发单手三段连招。
 * - 玩家手操且该武器组开启自动开火时：绝不抢舵，仅当敌舰已进入前方近战挥砍范围内时自动出剑。
 */
public final class ZetaSaberAutofireAI implements AutofireAIPlugin {
    public static final String WEAPON_ID = ZetaSaberMotion.WEAPON;

    private static final float RETARGET_INTERVAL = 0.25f;
    private static final float APPROACH_GAP_MAX = 650f;
    private static final float SWING_GAP_MAX = 250f;
    private static final float FLANK_MIN_ANGLE = 55f;
    private static final float MAX_SAFE_FLUX = 0.78f;

    private final WeaponAPI weapon;
    private float retargetTimer = 0f;
    private ShipAPI target;
    private final Vector2f aim = new Vector2f();

    public ZetaSaberAutofireAI(WeaponAPI weapon) {
        this.weapon = weapon;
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
        if (!ZetaRifleModes.msForm(ship)) return;
        if (weapon.isDisabled() || weapon.isPermanentlyDisabled()) return;

        ZetaSaberMotion saber = ZetaSaberMotion.instance(ship);
        if (saber == null) return;
        WeaponGroupAPI group = ship.getWeaponGroupFor(weapon);
        if (group == null) return;

        if (isPlayerManual(engine, ship)) {
            if (!group.isAutofiring()) return;
            if (ship.controlsLocked() || ship.isPhased()
                    || ship.getFluxTracker().isOverloadedOrVenting()
                    || ship.getFluxLevel() > MAX_SAFE_FLUX) return;
            if (saber.isComboActive() && !saber.isAiAttacking()) return;
            ShipAPI nearby = pickCloseFrontTarget(engine, ship);
            if (nearby != null) {
                aim.set(nearby.getLocation());
                target = nearby;
                saber.triggerAiAttack(group, nearby);
            }
            return;
        }

        if (ship.controlsLocked() || ship.isPhased()
                || ship.getFluxTracker().isOverloadedOrVenting()
                || ship.getFluxLevel() > MAX_SAFE_FLUX) {
            target = null;
            return;
        }

        retargetTimer -= amount;
        if (retargetTimer <= 0f || !isValidFlankTarget(engine, ship, target)) {
            retargetTimer = RETARGET_INTERVAL;
            target = pickFlankTarget(engine, ship);
        }
        ShipAPI enemy = target;
        if (enemy == null) return;
        aim.set(enemy.getLocation());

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
            if (facingErr > 6f) ship.giveCommand(ShipCommand.TURN_LEFT, null, 0);
            else if (facingErr < -6f) ship.giveCommand(ShipCommand.TURN_RIGHT, null, 0);
            if (Math.abs(facingErr) < 42f) {
                ship.giveCommand(ShipCommand.ACCELERATE, null, 0);
            }
            return;
        }

        if (Math.abs(facingErr) > 55f) {
            if (facingErr > 0f) ship.giveCommand(ShipCommand.TURN_LEFT, null, 0);
            else ship.giveCommand(ShipCommand.TURN_RIGHT, null, 0);
            return;
        }

        saber.triggerAiAttack(group, enemy);
    }

    private static ShipAPI pickCloseFrontTarget(CombatEngineAPI engine, ShipAPI ship) {
        ShipAPI best = null;
        float bestDistSq = Float.MAX_VALUE;
        Vector2f origin = ship.getLocation();
        float shipR = ship.getCollisionRadius();
        for (ShipAPI other : engine.getShips()) {
            if (other == null || other.isStationModule() || !other.isAlive() || other.isHulk()
                    || other.isPiece() || other.isFighter() || other.isDrone() || other.isPhased()
                    || other.getOwner() != 1 - ship.getOwner()
                    || !engine.isEntityInPlay(other)
                    || !engine.isAwareOf(ship.getOwner(), other)) continue;
            float dx = other.getLocation().x - origin.x;
            float dy = other.getLocation().y - origin.y;
            float d2 = dx * dx + dy * dy;
            float swingMax = SWING_GAP_MAX + shipR + other.getCollisionRadius();
            if (d2 > swingMax * swingMax) continue;
            float bearing = (float) Math.toDegrees(Math.atan2(dy, dx));
            float err = Math.abs((float) Math.IEEEremainder(bearing - ship.getFacing(), 360f));
            if (err > 55f) continue;
            if (d2 < bestDistSq) {
                bestDistSq = d2;
                best = other;
            }
        }
        return best;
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
            ZetaSaberMotion saber = ZetaSaberMotion.instance(ship);
            if (saber != null && saber.isAiAttacking()) saber.clearAiControl();
        }
    }

    @Override public Vector2f getTarget() { return target == null ? null : aim; }
    @Override public ShipAPI getTargetShip() { return target; }
    @Override public WeaponAPI getWeapon() { return weapon; }
    @Override public MissileAPI getTargetMissile() { return null; }
}
