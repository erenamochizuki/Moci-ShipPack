package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.Misc;
import data.scripts.weapons.melee.Moci_MeleeDamage;
import data.scripts.weapons.melee.Moci_MeleeHitEffects;
import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import org.lazywizard.lazylib.CollisionUtils;
import org.lwjgl.util.vector.Vector2f;

/** One candidate query and one hit budget per weapon stroke, with a separate contact path per end. */
abstract class SaberSweep<M> {
    static final float IDLE_GLOW = 9f, IDLE_WIDTH = .5f;
    private static final float SAMPLES_PER_SECOND = 500f;
    final WeaponAPI blade;
    private final Color fringe;
    private final float halfGrip, rearReach;
    private final Set<CombatEntityAPI> hit = new HashSet<>();
    private final ArrayList<CombatEntityAPI> nearby = new ArrayList<>();
    private final Edge front = new Edge();
    private final Edge rear;

    SaberSweep(WeaponAPI blade, Color fringe, float halfGrip, float rearReach) {
        this.blade = blade;
        this.fringe = fringe;
        this.halfGrip = halfGrip;
        this.rearReach = rearReach;
        this.rear = rearReach > 0f ? new Edge() : null;
    }

    void reset() {
        hit.clear();
        nearby.clear();
        front.effects.endSwing();
        if (rear != null) rear.effects.endSwing();
    }

    /** Single-ended blades supply their emitter as root. Double-ended blades supply the grip center. */
    interface Mount {
        Vector2f root();
        float angle();
    }

    abstract Mount sample(M motion, float t, float fraction, float x, float y, float facing);
    abstract float strokeProgress(M motion, float t);
    float extension(M motion, float t) { return 1f; }

    float visibleLength(Vector2f root, float ux, float uy, float reach) {
        if (nearby.isEmpty()) return reach;
        Vector2f tip=new Vector2f(root.x+ux*reach,root.y+uy*reach);
        float length=reach;
        for (CombatEntityAPI target : nearby) {
            if (!(target instanceof ShipAPI ship) || !collidable(ship)) continue;
            Vector2f edge=surface(ship,root,tip);
            if (edge!=null) length=Math.min(length,Misc.getDistance(root,edge));
        }
        return length;
    }

    // An idle blade clips to current surfaces but never runs the damage or effects path.
    final void prepareDisplay(CombatEngineAPI engine, float radius) {
        nearby.clear();
        ShipAPI ship = blade.getShip();
        float width = (radius + 400f) * 2f; // Extra margin for shields extending beyond a grid entry.
        Iterator<Object> candidates = engine.getShipGrid().getCheckIterator(ship.getLocation(), width, width);
        while (candidates.hasNext()) {
            if (candidates.next() instanceof ShipAPI target) consider(engine, ship, target, radius, 0f);
        }
    }

    // Hulks and separated hull pieces can be neutral and no longer count as live ships.
    // They obstruct a physical cut without becoming valid AI targets.
    private static boolean wreck(ShipAPI ship) { return ship.isHulk() || ship.isPiece(); }

    private static boolean collidable(ShipAPI ship) {
        return ship.getCollisionClass() != CollisionClass.NONE && !ship.isPhased()
                && !ship.wasRemoved() && !ship.isExpired();
    }

    private void consider(CombatEngineAPI engine, ShipAPI ship, ShipAPI target, float reach, float dt) {
        if (target == ship || !collidable(target)) return;
        boolean wreck = wreck(target);
        if (!wreck && (target.getOwner() != 1 - ship.getOwner() || !target.isAlive())) return;
        float radius = target.getCollisionRadius();
        ShieldAPI shield = wreck ? null : target.getShield();
        if (shield != null && shield.isOn()) {
            radius = Math.max(radius, shield.getRadius() + Misc.getDistance(target.getLocation(), shield.getLocation()));
        }
        float range = reach + radius;
        if (dt > 0f) range += target.getVelocity().length() * dt;
        if (distanceSquared(target.getLocation(), ship.getLocation()) <= range * range
                && (!wreck || engine.isEntityInPlay(target))) nearby.add(target);
    }

    final void sweep(M motion, CombatEngineAPI engine, float first, float last, float tickStart, float dt,
                     Vector2f previous, float previousFacing, float reach, float mountRadius, boolean missiles) {
        if (dt <= 0f || last < first) return;
        ShipAPI ship = blade.getShip();
        Vector2f now = ship.getLocation();
        float radius = Math.max(reach, rearReach) + halfGrip + mountRadius + Misc.getDistance(now, previous);
        // The velocity and offset-shield allowance is target-specific. A fixed grid radius here could miss
        // a target which has already crossed the blade by the end of a long simulation step.
        nearby.clear();
        for (ShipAPI target : engine.getShips()) consider(engine, ship, target, radius, dt);
        if (missiles) for (MissileAPI m : engine.getMissiles()) {
            if (m.getOwner() != 1 - ship.getOwner() || m.isFlare() || m.isFizzling() || m.isFading()
                    || m.getCollisionClass() == CollisionClass.NONE || hit.contains(m) || !engine.isMissileAlive(m)) continue;
            float range = radius + m.getCollisionRadius() + m.getVelocity().length() * dt;
            if (distanceSquared(m.getLocation(), now) <= range * range) nearby.add(m);
        }
        if (nearby.isEmpty()) {
            front.effects.endSwing();
            if (rear != null) rear.effects.endSwing();
            return;
        }

        float rotation = (float) Math.IEEEremainder(ship.getFacing() - previousFacing, 360);
        int steps = Math.max(1, (int) Math.ceil((last - first) * SAMPLES_PER_SECOND));
        float step = (last - first) / steps;
        float invDt = 1f / dt;
        float worldDt = dt / Math.max(.001f, ship.getMutableStats().getTimeMult().getModifiedValue());
        front.previousRoot = null;
        if (rear != null) rear.previousRoot = null;
        for (int i = 0; i <= steps; i++) {
            float t = i == steps ? last : first + step * i;
            float fraction = Math.max(0f, Math.min(1f, (tickStart + t) * invDt));
            float scale = extension(motion, t);
            if (reach * scale < 1f) continue;
            Mount p = sample(motion, t, fraction, previous.x + (now.x - previous.x) * fraction,
                    previous.y + (now.y - previous.y) * fraction, previousFacing + rotation * fraction);
            float age = (1f - fraction) * worldDt;
            float progress = strokeProgress(motion, t);
            float elapsed = i == 0 ? 0f : step;
            double angle = Math.toRadians(p.angle());
            float ux = (float) Math.cos(angle), uy = (float) Math.sin(angle);
            Vector2f root = p.root();
            front.trace(engine, halfGrip == 0f ? root : offset(root, ux, uy, halfGrip),
                    offset(root, ux, uy, halfGrip + reach * scale), age, elapsed, progress);
            if (rear != null) {
                rear.trace(engine, offset(root, ux, uy, -halfGrip),
                        offset(root, ux, uy, -halfGrip - rearReach * scale), age, elapsed, progress);
            }
        }
    }

    private static Vector2f offset(Vector2f center, float ux, float uy, float by) {
        return new Vector2f(center.x + ux * by, center.y + uy * by);
    }

    private static float distanceSquared(Vector2f a, Vector2f b) {
        float dx = a.x - b.x, dy = a.y - b.y;
        return dx * dx + dy * dy;
    }

    private final class Edge {
        final Moci_MeleeHitEffects effects = new Moci_MeleeHitEffects();
        private Vector2f previousRoot, previousTip;
        private float previousAge;

        void trace(CombatEngineAPI engine, Vector2f root, Vector2f tip, float age, float elapsed, float progress) {
            CombatEntityAPI nearest = null;
            Vector2f nearestPoint = null;
            float nearestRange = Float.POSITIVE_INFINITY;
            for (int j = nearby.size() - 1; j >= 0; j--) {
                CombatEntityAPI target = nearby.get(j);
                Vector2f rootNow = inTargetFrame(root, target, age);
                Vector2f tipNow = inTargetFrame(tip, target, age);
                Vector2f point = surface(target, rootNow, tipNow);
                if (point == null && previousRoot != null) {
                    Vector2f lastTip = inTargetFrame(previousTip, target, previousAge);
                    Vector2f lastRoot = inTargetFrame(previousRoot, target, previousAge);
                    point = surface(target, lastTip, tipNow);
                    if (point == null) point = surface(target, lastRoot, rootNow);
                    if (point == null) point = surface(target, lastRoot, tipNow);
                }
                if (point == null) continue;
                float range = distanceSquared(rootNow, point);
                if (range < nearestRange) {
                    nearest = target;
                    nearestRange = range;
                    nearestPoint = point;
                }
            }
            if (elapsed > 0f) {
                Vector2f from = nearest == null ? root : inTargetFrame(root, nearest, age);
                boolean hullContact = nearest instanceof ShipAPI && !shieldCovers(nearest, nearestPoint);
                effects.advanceContact(elapsed, engine, from, nearest == null ? tip : nearestPoint,
                        nearest, hullContact, fringe, progress);
            }
            if (nearest != null && hit.add(nearest)) {
                strike(engine, nearest, nearestPoint);
                // Damage can finish a wreck in the middle of a sweep. Do not block subsequent samples with it.
                if (nearest instanceof ShipAPI target && (!collidable(target) || !engine.isEntityInPlay(target)))
                    nearby.remove(target);
            }
            previousRoot = root;
            previousTip = tip;
            previousAge = age;
        }
    }

    private void strike(CombatEngineAPI engine, CombatEntityAPI target, Vector2f point) {
        float damage = Moci_MeleeDamage.calculateFullDamage(blade,1f);
        float emp = target instanceof ShipAPI ? damage : 0f;
        engine.applyDamage(blade,target,point,damage,blade.getDamageType(),emp,false,false,blade.getShip(),true);
        if (!engine.isInFastTimeAdvance()) {
            Global.getSoundPlayer().playSound("moci_wpn_beam_sabre_hit", 1f, .5f, point, target.getVelocity());
        }
    }

    private static Vector2f inTargetFrame(Vector2f point,CombatEntityAPI target,float age) {
        Vector2f v=target.getVelocity();
        Vector2f now=new Vector2f(point.x+v.x*age,point.y+v.y*age);
        if (age>0f && target.getAngularVelocity()!=0f) {
            Vector2f center=target.getLocation();
            float x=now.x-center.x, y=now.y-center.y;
            double a=Math.toRadians(target.getAngularVelocity()*age);
            now.set(center.x+(float)(x*Math.cos(a)-y*Math.sin(a)),center.y+(float)(x*Math.sin(a)+y*Math.cos(a)));
        }
        return now;
    }

    private static boolean shieldCovers(CombatEntityAPI target, Vector2f point) {
        if (target instanceof ShipAPI ship && wreck(ship)) return false;
        ShieldAPI shield=target.getShield();
        return shield!=null && shield.isOn() && shield.isWithinArc(point)
                && distanceSquared(point,shield.getLocation())<=(shield.getRadius()+1f)*(shield.getRadius()+1f);
    }

    static Vector2f surface(CombatEntityAPI target,Vector2f from,Vector2f to) {
        if (target instanceof MissileAPI)
            return Misc.intersectSegmentAndCircle(from,to,target.getLocation(),target.getCollisionRadius());
        Vector2f hull;
        if (target.getExactBounds()!=null) {
            target.getExactBounds().update(target.getLocation(),target.getFacing());
            hull=CollisionUtils.getCollisionPoint(from,to,target);
        } else {
            hull=distanceSquared(from,target.getLocation())<=target.getCollisionRadius()*target.getCollisionRadius() ? from :
                    Misc.intersectSegmentAndCircle(from,to,target.getLocation(),target.getCollisionRadius());
        }
        if (target instanceof ShipAPI ship && wreck(ship)) return hull;
        ShieldAPI shield = target.getShield();
        if (shield==null || !shield.isOn()) return hull;
        Vector2f edge = Misc.intersectSegmentAndCircle(from,to,shield.getLocation(),shield.getRadius());
        if (edge!=null && shield.isWithinArc(edge)
                && (hull==null || distanceSquared(from,edge)<=distanceSquared(from,hull))) return edge;
        return hull;
    }
}
