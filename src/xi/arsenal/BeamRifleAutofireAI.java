package xi.arsenal;

import com.fs.starfarer.api.combat.AutofireAIPlugin;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.lwjgl.util.vector.Vector2f;
import org.moci.filmshield.api.FilmShield;

/** 可见步枪负责选目标，隐藏光束只由控制器驱动。无论引擎是否推进当前选中组的自动开火，控制器每帧只采样一次。 */
public final class BeamRifleAutofireAI implements AutofireAIPlugin {
    private static final float SEARCH_INTERVAL = .1f;
    private final WeaponAPI pulse;
    private final Vector2f aim = new Vector2f();
    private final Vector2f trackerAim = new Vector2f();
    private ShipAPI target;
    private boolean contact, fire;
    private boolean xiBeam, lastBeamReady, lastPulseReady;
    private float searchIn, trackedSeconds;

    public BeamRifleAutofireAI(WeaponAPI pulse) {
        this.pulse = pulse;
    }

    static BeamRifleAutofireAI forPulse(ShipAPI ship, WeaponAPI pulse) {
        var group = ship.getWeaponGroupFor(pulse);
        if (group != null && group.getAutofirePlugin(pulse) instanceof BeamRifleAutofireAI ai) return ai;
        return new BeamRifleAutofireAI(pulse);
    }

    /** 柯西只在有目标时选射法。返回 true 时按光束跟踪，起射仍要等控制器检查跟踪时间和实际枪口。 */
    boolean updateXi(CombatEngineAPI engine, WeaponAPI beam, float dt, boolean beamReady, ShipAPI committed) {
        if (committed != null) {
            update(engine, beam, dt, true, committed);
            // 已经出光也不能横扫换目标。盾重新盖住射线时让控制器按首亮状态结算并收火。
            if (target != null && shielded(target)) {
                target = null;
                trackedSeconds = 0f;
            }
            correctXiAim();
            return true;
        }
        fire = false;
        ShipAPI previous = target;
        searchIn -= dt;
        boolean pulseReady = pulse.getCooldownRemaining() <= 0f;
        boolean search = searchIn <= 0f || lastBeamReady != beamReady || lastPulseReady != pulseReady;
        lastBeamReady = beamReady;
        lastPulseReady = pulseReady;
        target = null;
        xiBeam = false;
        ShipAPI locked = search ? pulse.getShip().getShipTarget() : null;
        boolean ready = locked != null && considerXi(engine, beam, beamReady, locked, true);
        if (!ready && previous != null && previous != locked) {
            ready = considerXi(engine, beam, beamReady, previous, search);
            if (target == null) search = true;
        }
        if (search) searchIn = SEARCH_INTERVAL;
        // 对应弹种还在冷却时继续跟枪。若另一弹种已就绪，优先寻找可立即攻击的目标。
        if (search && !ready && (target == null || beamReady || pulseReady)) {
            Vector2f at = pulse.getLocation();
            float size = Math.max(pulse.getRange(), beam.getRange()) * 2f;
            var ships = engine.getShipGrid().getCheckIterator(at, size, size);
            float best = Float.POSITIVE_INFINITY;
            while (ships.hasNext()) {
                if (!(ships.next() instanceof ShipAPI other) || other == locked || other == previous) continue;
                float dx = other.getLocation().x - at.x, dy = other.getLocation().y - at.y;
                float distance = dx * dx + dy * dy;
                if (distance < best && considerXi(engine, beam, beamReady, other, true)) best = distance;
            }
        }
        trackedSeconds = target != null && target == previous ? trackedSeconds + dt : 0f;
        correctXiAim();
        return xiBeam;
    }

    /** 原生炮塔从挂点瞄准，托枪后真正的射线从偏移的枪口出发。
     * 只校正交给跟踪器的方向，射程、友军遮挡和命中仍对真实目标点判定。 */
    private void correctXiAim() {
        if (target == null) return;
        Vector2f pivot = pulse.getLocation(), muzzle = pulse.getFirePoint(0);
        trackerAim.set(aim.x + (pivot.x - muzzle.x), aim.y + (pivot.y - muzzle.y));
        if (pulse.distanceFromArc(trackerAim) > 0f) trackerAim.set(aim);
    }

    /** 返回是否有就绪的射法。仅受冷却限制时保留第一个合法目标，供双臂继续跟踪。 */
    private boolean considerXi(CombatEngineAPI engine, WeaponAPI beam, boolean beamReady, ShipAPI other,
                               boolean checkLine) {
        ShipAPI ship = pulse.getShip();
        if (!trackable(engine, ship, other, Math.max(pulse.getRange(), beam.getRange()))) return false;
        // 战机与无人机也按实际防护选弹。对应武器未就绪或够不着时，换目标而不换错弹种。
        boolean useBeam = !shielded(other);
        boolean ready = useBeam ? beamReady : lastPulseReady;
        if (!ready && target != null) return false;
        float range = useBeam ? beam.getRange() : pulse.getRange();
        if (!inRange(other, range)) return false;
        Vector2f point = useBeam ? other.getLocation() : pulseAim(engine, other);
        if (pulse.distanceFromArc(point) > 0f || !inRange(point, range + other.getCollisionRadius())) return false;
        if (checkLine) {
            Vector2f at = pulse.getFirePoint(0);
            float dx = point.x - at.x, dy = point.y - at.y;
            // 柯西的枪口远在炮座前方。贴脸时别一直追着已经越过枪口的锁定目标。
            Vector2f pivot = pulse.getLocation();
            if (dx * (point.x - pivot.x) + dy * (point.y - pivot.y) <= 0f) return false;
            float length = (float) Math.sqrt(dx * dx + dy * dy);
            float inverse = 1f / length;
            if (!clearLine(engine, other, at, dx * inverse, dy * inverse, length)) return false;
        }
        target = other;
        xiBeam = useBeam;
        aim.set(point);
        return ready;
    }

    private Vector2f pulseAim(CombatEngineAPI engine, ShipAPI other) {
        Vector2f lead = engine.getAimPointWithLeadForAutofire(pulse.getShip(), 1f, other, pulse.getProjectileSpeed());
        return lead != null && Float.isFinite(lead.x) && Float.isFinite(lead.y) ? lead : other.getLocation();
    }

    private boolean shielded(ShipAPI other) {
        var film = FilmShield.visual(other);
        if (film != null && film.isActive()) return true;
        if (other.getFluxTracker().isOverloadedOrVenting()) return false;
        ShieldAPI shield = other.getShield();
        return shield != null && shield.isOn() && shield.getType() != ShieldAPI.ShieldType.PHASE
                && shield.getType() != ShieldAPI.ShieldType.NONE && shield.isWithinArc(pulse.getFirePoint(0));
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
        if (target != null) {
            aim.set(opening ? target.getLocation() : pulseAim(engine, target));
            trackerAim.set(aim);
        }
    }

    /** AI 切换武器组后，原生跟踪器可能停转。沿用步枪转速和射界，只补上缺失的跟踪。 */
    void trackIfNeeded(float dt) {
        if (target == null || pulse.distanceFromArc(aim) > 0f) return;
        var group = pulse.getShip().getWeaponGroupFor(pulse);
        if (group != null && group.isAutofiring() && group.getAutofirePlugin(pulse) == this) return;
        Vector2f at = pulse.getLocation();
        float desired = (float) Math.toDegrees(Math.atan2(trackerAim.y - at.y, trackerAim.x - at.x));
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
        return inRange(other.getLocation(), range + other.getCollisionRadius());
    }

    private boolean inRange(Vector2f point, float reach) {
        Vector2f at = pulse.getLocation();
        float dx = point.x - at.x, dy = point.y - at.y;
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
        return clearLine(engine, target, at, c, s, forward);
    }

    private boolean clearLine(CombatEngineAPI engine, ShipAPI intended, Vector2f at, float c, float s, float forward) {
        // 控制器直接扣扳机时也要检查射线上是否有友舰。忽略自机挂载的盾模块。
        ShipAPI ship = pulse.getShip();
        var ships = engine.getShipGrid().getCheckIterator(at, forward * 2f, forward * 2f);
        while (ships.hasNext()) {
            if (!(ships.next() instanceof ShipAPI other) || other == ship || other == intended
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
        xiBeam = lastBeamReady = lastPulseReady = false;
        searchIn = trackedSeconds = 0f;
        target = null;
    }

    // 选中联动组时引擎可能每帧 forceOff，不能在此清空目标或重置蓄力。
    @Override public void advance(float amount) { }
    @Override public void forceOff() { fire = false; }
    @Override public boolean shouldFire() {
        if (!fire) return false;
        ShipAPI ship = pulse.getShip();
        if (MechActions.managed(ship)) {
            BeamRifleModes controller = BeamRifleModes.instance(ship);
            return controller != null && controller.automaticPulseAllowed();
        }
        return ship.getShipAI() != null;
    }
    @Override public Vector2f getTarget() { return target == null ? null : trackerAim; }
    @Override public ShipAPI getTargetShip() { return target; }
    @Override public WeaponAPI getWeapon() { return pulse; }
    @Override public MissileAPI getTargetMissile() { return null; }
}
