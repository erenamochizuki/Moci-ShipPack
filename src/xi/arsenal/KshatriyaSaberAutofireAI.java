package xi.arsenal;

import com.fs.starfarer.api.combat.AutofireAIPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.lwjgl.util.vector.Vector2f;

/** 原生剑组只提供目标查询。两把剑共用一次选敌，操作机体和挥砍由整机裁决后分别执行。 */
public final class KshatriyaSaberAutofireAI implements AutofireAIPlugin {
    public static final String WEAPON_ID = "Moci_NZ_666_beam_saber";

    private static final float RETARGET_INTERVAL = 0.25f;
    private static final float APPROACH_GAP_MAX = 780f;
    private static final float SWING_GAP_MAX = 320f;
    private static final float FLANK_MIN_ANGLE = 55f;
    private static final float MAX_SAFE_FLUX = 0.78f;

    private final WeaponAPI weapon;

    public KshatriyaSaberAutofireAI(WeaponAPI weapon) {
        this.weapon = weapon;
    }

    static final class Aim {
        private float retargetTimer;
        private boolean background;
        private ShipAPI target;
        private final Vector2f point = new Vector2f();

        void clear() {
            target = null;
            retargetTimer = 0f;
        }

        void track(CombatEngineAPI engine, ShipAPI ship) {
            if (target == null) return;
            if (eligible(engine, ship, target)) point.set(target.getLocation());
            else clear();
        }

        ShipAPI update(CombatEngineAPI engine, ShipAPI ship, boolean pilot, float dt) {
            if (ship.getFluxLevel() > MAX_SAFE_FLUX) {
                clear();
                return null;
            }
            if (background != pilot || target != null && !(pilot ? closeTarget(engine, ship, target)
                    : isValidFlankTarget(engine, ship, target))) clear();
            background = pilot;
            retargetTimer -= dt;
            // 空场也保留搜索间隔，避免两把自动剑每帧重复遍历舰船。
            if (retargetTimer <= 0f) {
                retargetTimer = RETARGET_INTERVAL;
                target = pilot ? pickCloseFrontTarget(engine, ship) : pickFlankTarget(engine, ship);
            }
            if (target != null) point.set(target.getLocation());
            return target;
        }

        void approach(ShipAPI ship) {
            if (background || target == null) return;
            float dx = point.x - ship.getLocation().x, dy = point.y - ship.getLocation().y;
            float bearing = (float) Math.toDegrees(Math.atan2(dy, dx));
            float error = (float) Math.IEEEremainder(bearing - ship.getFacing(), 360f);
            if (error > 6f) ship.giveCommand(ShipCommand.TURN_LEFT, null, 0);
            else if (error < -6f) ship.giveCommand(ShipCommand.TURN_RIGHT, null, 0);
            float reach = SWING_GAP_MAX + ship.getCollisionRadius() + target.getCollisionRadius();
            if (Math.abs(error) < 42f && dx * dx + dy * dy > reach * reach) {
                ship.giveCommand(ShipCommand.ACCELERATE, null, 0);
            }
        }
    }

    private static boolean eligible(CombatEngineAPI engine, ShipAPI ship, ShipAPI enemy) {
        return enemy != null && enemy.isAlive() && !enemy.isHulk() && !enemy.isPiece() && !enemy.isFighter()
                && !enemy.isDrone() && !enemy.isPhased() && enemy.getOwner() == 1 - ship.getOwner()
                && engine.isEntityInPlay(enemy) && engine.isAwareOf(ship.getOwner(), enemy);
    }

    private static boolean closeTarget(CombatEngineAPI engine, ShipAPI ship, ShipAPI enemy) {
        return eligible(engine, ship, enemy) && !enemy.isStationModule() && inSwingArc(ship, enemy);
    }

    private static ShipAPI pickCloseFrontTarget(CombatEngineAPI engine, ShipAPI ship) {
        ShipAPI best = null;
        float bestDistSq = Float.MAX_VALUE;
        Vector2f origin = ship.getLocation();
        for (ShipAPI other : engine.getShips()) {
            if (!closeTarget(engine, ship, other)) continue;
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
        if (!eligible(engine, ship, enemy)) return false;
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

    // AutofireAIPlugin.advance is skipped on an AI pilot's selected group.
    // The ship listener updates the shared aim for both that path and background fire.
    @Override public void advance(float amount) {}
    @Override public boolean shouldFire() { return false; }
    @Override public void forceOff() {
        KshatriyaSaberCombo combo = combo();
        if (combo != null) combo.cancelAutomaticRequest(weapon);
    }
    private KshatriyaSaberCombo combo() {
        return KshatriyaSaberCombo.current(weapon == null ? null : weapon.getShip());
    }
    @Override public Vector2f getTarget() {
        KshatriyaSaberCombo combo = combo();
        return combo == null || combo.aim.target == null ? null : combo.aim.point;
    }
    @Override public ShipAPI getTargetShip() {
        KshatriyaSaberCombo combo = combo();
        return combo == null ? null : combo.aim.target;
    }
    @Override public WeaponAPI getWeapon() { return weapon; }
    @Override public MissileAPI getTargetMissile() { return null; }
}
