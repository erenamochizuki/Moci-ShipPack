package xi.arsenal;

import com.fs.starfarer.api.combat.AutofireAIPlugin;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.lwjgl.util.vector.Vector2f;

/** 可见步枪负责选目标，隐藏光束只由控制器驱动。无论引擎是否推进当前选中组的自动开火，控制器每帧只采样一次。 */
public final class BeamRifleAutofireAI implements AutofireAIPlugin {
    private static final float SEARCH_INTERVAL = .1f;
    private final WeaponAPI pulse;
    private final Vector2f aim = new Vector2f();
    private ShipAPI target;
    private boolean contact, fire;
    private float searchIn, trackedSeconds;

    public BeamRifleAutofireAI(WeaponAPI pulse) {
        this.pulse = pulse;
    }

    static BeamRifleAutofireAI forPulse(ShipAPI ship, WeaponAPI pulse) {
        var group = ship.getWeaponGroupFor(pulse);
        if (group != null && group.getAutofirePlugin(pulse) instanceof BeamRifleAutofireAI ai) return ai;
        return new BeamRifleAutofireAI(pulse);
    }

    void update(CombatEngineAPI engine, WeaponAPI beam, float dt, boolean opening, ShipAPI committed) {
        fire = false;
        ShipAPI ship = pulse.getShip();
        float range = Math.max(pulse.getRange(), beam.getRange());
        ShipAPI previous = target;
        searchIn -= dt;
        if (committed != null) {
            // 单次照射期间不随舰船锁定切换而横扫。
            target = trackable(engine, ship, committed, beam.getRange()) ? committed : null;
            searchIn = 0f;
        } else if (searchIn <= 0f || target != null && !trackable(engine, ship, target, range)) {
            searchIn = SEARCH_INTERVAL;
            pick(engine, ship, range, opening);
        }
        trackedSeconds = target != null && target == previous ? trackedSeconds + dt : 0f;
        if (target == null) return;
        aim.set(target.getLocation());
        if (!opening) {
            Vector2f lead = engine.getAimPointWithLeadForAutofire(ship, 1f, target, pulse.getProjectileSpeed());
            if (lead != null && Float.isFinite(lead.x) && Float.isFinite(lead.y)) aim.set(lead);
        }
    }

    /** AI 切换武器组后，原生跟踪器可能停转。沿用步枪转速和射界，只补上缺失的跟踪。 */
    void trackIfNeeded(float dt) {
        if (target == null || pulse.distanceFromArc(aim) > 0f) return;
        var group = pulse.getShip().getWeaponGroupFor(pulse);
        if (group != null && group.isAutofiring() && group.getAutofirePlugin(pulse) == this) return;
        Vector2f at = pulse.getLocation();
        float desired = (float) Math.toDegrees(Math.atan2(aim.y - at.y, aim.x - at.x));
        float turn = BimanualRifleKinematics.shortest(pulse.getCurrAngle(), desired);
        float limit = pulse.getTurnRate() * dt;
        pulse.setCurrAngle(pulse.getCurrAngle() + Math.max(-limit, Math.min(limit, turn)));
    }

    private void pick(CombatEngineAPI engine, ShipAPI ship, float range, boolean opening) {
        ShipAPI locked = ship.getShipTarget();
        contact = false;
        target = null;
        if (trackable(engine, ship, locked, range)) {
            contact = true;
            if (pulse.distanceFromArc(locked.getLocation()) <= 0f && (opening || inRange(locked, pulse.getRange()))) {
                target = locked;
                return;
            }
        }
        // 射界外的近敌也打断空场预蓄。判断射界用固定炮座，不能拿尚未转到位的枪口作中心。
        Vector2f at = pulse.getLocation();
        float best = Float.POSITIVE_INFINITY;
        boolean bestInRange = false;
        var ships = engine.getShipGrid().getCheckIterator(at, range * 2f, range * 2f);
        while (ships.hasNext()) {
            if (!(ships.next() instanceof ShipAPI other) || !trackable(engine, ship, other, range)) continue;
            contact = true;
            if (pulse.distanceFromArc(other.getLocation()) > 0f) continue;
            float dx = other.getLocation().x - at.x, dy = other.getLocation().y - at.y;
            float distance = dx * dx + dy * dy;
            boolean inRange = opening || inRange(other, pulse.getRange());
            if (inRange != bestInRange ? inRange : distance < best) {
                bestInRange = inRange;
                best = distance;
                target = other;
            }
        }
    }

    private boolean trackable(CombatEngineAPI engine, ShipAPI ship, ShipAPI other, float range) {
        if (!ContentTargetLocks.legal(engine, ship, other) || other.wasRemoved() || other.isShuttlePod()
                || !inRange(other, range)) return false;
        var fog = engine.getFogOfWar(ship.getOwner());
        return fog == null || fog.isVisible(other);
    }

    private boolean inRange(ShipAPI other, float range) {
        float reach = range + other.getCollisionRadius();
        Vector2f at = pulse.getLocation();
        float dx = other.getLocation().x - at.x, dy = other.getLocation().y - at.y;
        return dx * dx + dy * dy <= reach * reach;
    }

    boolean canHit(CombatEngineAPI engine, float range) {
        if (target == null || !inRange(target, range) || pulse.distanceFromArc(aim) > 0f) return false;
        Vector2f at = pulse.getFirePoint(0);
        float dx = aim.x - at.x, dy = aim.y - at.y;
        double radians = Math.toRadians(pulse.getCurrAngle());
        float c = (float) Math.cos(radians), s = (float) Math.sin(radians);
        float forward = dx * c + dy * s;
        if (forward <= 0 || Math.abs(dy * c - dx * s) > Math.max(20f, target.getCollisionRadius() * .6f)) return false;
        // 控制器直接扣扳机时也要检查射线上是否有友舰。忽略自机挂载的盾模块。
        ShipAPI ship = pulse.getShip();
        var ships = engine.getShipGrid().getCheckIterator(at, forward * 2f, forward * 2f);
        while (ships.hasNext()) {
            if (!(ships.next() instanceof ShipAPI other) || other == ship || other == target
                    || other.getOwner() != ship.getOwner() || other.getParentStation() == ship
                    || other.isFighter() || other.isPhased() || other.getCollisionClass() == CollisionClass.NONE) continue;
            float x = other.getLocation().x - at.x, y = other.getLocation().y - at.y;
            float along = x * c + y * s;
            if (along > 0 && along < forward && Math.abs(y * c - x * s) < other.getCollisionRadius() + 5f) return false;
        }
        return true;
    }

    boolean hasContact() { return contact; }
    // 远距离视野边缘可能只亮一帧，至少连续跟住一个寻敌周期再消耗预蓄。
    boolean stableTarget() { return target != null && trackedSeconds >= SEARCH_INTERVAL; }
    void allowPulse(boolean allowed) { fire = allowed; }

    void reset() {
        fire = contact = false;
        searchIn = trackedSeconds = 0f;
        target = null;
    }

    // 选中联动组时引擎可能每帧 forceOff，不能在此清空目标或重置蓄力。
    @Override public void advance(float amount) { }
    @Override public void forceOff() { fire = false; }
    @Override public boolean shouldFire() { return fire && pulse.getShip().getShipAI() != null; }
    @Override public Vector2f getTarget() { return target == null ? null : aim; }
    @Override public ShipAPI getTargetShip() { return target; }
    @Override public WeaponAPI getWeapon() { return pulse; }
    @Override public MissileAPI getTargetMissile() { return null; }
}
