package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.AutofireAIPlugin;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.lwjgl.util.vector.Vector2f;

/** WS0002 only. Track the pilot's mark, with a short-range intercept override and independent trigger. */
public final class Moci_ExcelsiorRotaryAI implements AutofireAIPlugin {
    private final WeaponAPI gun;
    private final Vector2f aim = new Vector2f();
    private CombatEntityAPI mark;
    private boolean fire;
    private float nextScan;

    public Moci_ExcelsiorRotaryAI(WeaponAPI gun) {
        this.gun = gun;
    }

    @Override public WeaponAPI getWeapon() { return gun; }
    @Override public ShipAPI getTargetShip() { return mark instanceof ShipAPI s ? s : null; }
    @Override public MissileAPI getTargetMissile() { return mark instanceof MissileAPI m ? m : null; }
    @Override public Vector2f getTarget() { return mark == null ? null : aim; }
    @Override public boolean shouldFire() { return fire; }
    @Override public void forceOff() {
        mark = null;
        fire = false;
        nextScan = 0f;
    }

    @Override
    public void advance(float amount) {
        CombatEngineAPI engine = Global.getCombatEngine();
        ShipAPI ship = gun.getShip();
        if (engine == null || ship == null || !ship.isAlive() || ship.isPhased() || ship.isHoldFire()
                || gun.isDisabled() || gun.isForceDisabled()) {
            forceOff();
            return;
        }
        boolean turning = Moci_ExcelsiorManeuvers.turning(ship);
        if (turning && !Moci_ExcelsiorManeuvers.canAimDuringTurn(ship)) {
            forceOff();
            return;
        }
        if (amount <= 0f || engine.isPaused()) return;
        fire = false;
        float now = engine.getTotalElapsedTime(false);
        FogOfWarAPI fog = engine.getFogOfWar(ship.getOwner());
        Vector2f from = gun.getFirePoint(0);
        if (now >= nextScan || mark != null && !valid(ship, mark, fog)) {
            mark = acquire(engine, ship, from, fog);
            nextScan = now + .065f;
        }
        if (mark == null) return;
        // The sight updates speed for each band; the muzzle itself moves during a roll.
        Vector2f lead = engine.getAimPointWithLeadForAutofire(ship, 1f, mark, gun.getProjectileSpeed());
        aim.set(lead == null ? mark.getLocation() : lead);
        if (!Float.isFinite(aim.x) || !Float.isFinite(aim.y)) {
            forceOff();
            return;
        }
        if (turning || ship.isHoldFireOneFrame() || gun.isForceNoFireOneFrame()) return;
        float dx = aim.x - from.x, dy = aim.y - from.y;
        float radius = Math.max(5f, mark.getCollisionRadius() * .61f);
        ShipAPI target = getTargetShip();
        if (target != null && Moci_ExcelsiorFireControl.covered(target, from))
            radius = Math.max(radius, target.getShield().getRadius() * .86f);
        float reach = gun.getRange() + radius;
        if (dx * dx + dy * dy > reach * reach) return;
        double angle = Math.toRadians(gun.getCurrAngle());
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float along = dx * c + dy * s;
        if (along <= 0f || Math.abs(dx * s - dy * c) > radius || !clearLane(engine, ship, from, c, s, along)) return;
        var budget = Moci_ExcelsiorManeuvers.weapons(ship);
        fire = target == null || budget == null || budget.permit(ship, target, from, now);
    }

    private static boolean valid(ShipAPI ship, CombatEntityAPI enemy, FogOfWarAPI fog) {
        if (enemy == ship || enemy.getOwner() == ship.getOwner() || enemy.getOwner() == 100 || enemy.isExpired()
                || enemy.getCollisionClass() == CollisionClass.NONE || fog != null && !fog.isVisible(enemy)) return false;
        if (enemy instanceof ShipAPI s) return s.isAlive() && s.isTargetable() && !s.isPhased() && !s.isShuttlePod();
        return enemy instanceof MissileAPI m && !m.isFlare() && !m.isDecoyFlare() && !m.isFizzling() && !m.didDamage();
    }

    private CombatEntityAPI acquire(CombatEngineAPI engine, ShipAPI ship, Vector2f from, FogOfWarAPI fog) {
        float range = gun.getRange();
        float width = (range + 180f) * 2f;
        var contacts = engine.getAllObjectGrid().getCheckIterator(from, width, width);
        CombatEntityAPI best = null;
        float high = -Float.MAX_VALUE;
        while (contacts.hasNext()) {
            Object item = contacts.next();
            if (!(item instanceof ShipAPI) && !(item instanceof MissileAPI)) continue;
            CombatEntityAPI unit = (CombatEntityAPI) item;
            if (!valid(ship, unit, fog)) continue;
            float dx = unit.getLocation().x - from.x, dy = unit.getLocation().y - from.y;
            float d2 = dx * dx + dy * dy, limit = range + unit.getCollisionRadius();
            if (d2 > limit * limit) continue;
            float outside = gun.distanceFromArc(unit.getLocation());
            if (outside > 22f) continue;
            float score = -d2 * .001f - outside * 34f;
            if (unit instanceof ShipAPI s) {
                if (!s.isFighter()) score += 750f;
                if (ship.getShipTarget() == s) score += 360f;
                if (s.getHullLevel() < .22f || s.getFluxLevel() > .8f) score += 180f;
            } else {
                MissileAPI m = (MissileAPI) unit;
                float vx = m.getVelocity().x - ship.getVelocity().x;
                float vy = m.getVelocity().y - ship.getVelocity().y;
                // Intercept on a collision course; don't chase a departing missile or steal the next shunt.
                if (!incoming(dx, dy, vx, vy, ship.getCollisionRadius() + m.getCollisionRadius())) continue;
                if (ship.getSystem() != null && ship.getSystem().isChargeup()) continue;
                if (d2 < 260f * 260f && m.getDamageAmount() >= 200f && !Moci_ExcelsiorManeuvers.maneuvering(ship))
                    score += 1600f;
            }
            if (unit == mark) score += 60f;
            if (score > high) {
                best = unit;
                high = score;
            }
        }
        return best;
    }

    static boolean incoming(float dx, float dy, float vx, float vy, float radius) {
        float cross = dx * vy - dy * vx;
        return dx * vx + dy * vy < 0f && cross * cross <= radius * radius * (vx * vx + vy * vy);
    }

    private boolean clearLane(CombatEngineAPI engine, ShipAPI ship, Vector2f from, float c, float s, float distance) {
        float width = (distance + 200f) * 2f;
        var ships = engine.getShipGrid().getCheckIterator(from, width, width);
        while (ships.hasNext()) {
            if (!(ships.next() instanceof ShipAPI other) || other == ship || other == mark || other.isPhased()
                    || other.getCollisionClass() == CollisionClass.NONE || other.isFighter()
                    || other.getOwner() != ship.getOwner() && !other.isHulk()) continue;
            float dx = other.getLocation().x - from.x, dy = other.getLocation().y - from.y;
            float along = dx * c + dy * s;
            if (along > 0f && along < distance && Math.abs(dx * s - dy * c) < other.getCollisionRadius() + 5f)
                return false;
        }
        return true;
    }
}
