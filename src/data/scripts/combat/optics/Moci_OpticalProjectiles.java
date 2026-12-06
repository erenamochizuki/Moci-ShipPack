package data.scripts.combat.optics;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.ProjectileSpawnType;
import org.lwjgl.util.vector.Vector2f;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/** A travelling optical packet is separate from the engine's continuous BeamAPI rays. */
public final class Moci_OpticalProjectiles {
    private static final String SPENT = "moci.ifield.refracted";

    public static boolean qualifies(DamagingProjectileAPI p) {
        if (p instanceof MissileAPI || p.isFromMissile() || p.getExplosionSpecIfExplosion() != null) return false;
        var spec = p.getProjectileSpec();
        if (spec == null) return false;
        var type = spec.getSpawnType();
        if ("gauss_shot".equals(spec.getId()) || type == ProjectileSpawnType.BEAM) return true;
        // Machine-gun tracers also use BALLISTIC_AS_BEAM. Their optical trail is cosmetic.
        boolean energy = p.getDamageType() == DamageType.ENERGY ||
                (p.getWeapon() != null && p.getWeapon().getType() == WeaponAPI.WeaponType.ENERGY);
        return energy && (type == ProjectileSpawnType.BALLISTIC_AS_BEAM || type == ProjectileSpawnType.PLASMA
                || type == ProjectileSpawnType.BALLISTIC);
    }

    public static boolean spent(DamagingProjectileAPI p) { return p.getCustomData().containsKey(SPENT); }

    public static Vector2f start(DamagingProjectileAPI p, float dt) {
        if (p.getSpawnLocation() != null && p.getElapsed() <= dt*1.5f) return new Vector2f(p.getSpawnLocation());
        Vector2f at = p.getLocation(), v = p.getVelocity();
        return new Vector2f(at.x - v.x * dt, at.y - v.y * dt);
    }

    public static void refract(DamagingProjectileAPI p, Contact hit) {
        if (spent(p)) return;
        p.setCustomData(SPENT, Boolean.TRUE);
        Moci_BeamDeflection.forSurface(hit.surface).contactBolt(p,hit.point,hit.incidence,p.getDamageAmount());
    }

    public record Contact(ShipAPI surface, Vector2f point, float incidence) {}
    public interface FieldBoundary {
        Contact intercept(DamagingProjectileAPI p, Vector2f from, Vector2f to);
    }

    /** Both the swept segment and the native impact callback go through the same first-contact rule. */
    public static final class Tracker {
        private final IdentityHashMap<DamagingProjectileAPI,Vector2f> previous = new IdentityHashMap<>();
        private final FieldBoundary boundary;
        public Tracker(FieldBoundary boundary) { this.boundary = boundary; }
        public void clear() { previous.clear(); }
        public void advance(CombatEngineAPI engine) {
            previous.keySet().removeIf(p -> !engine.isEntityInPlay(p));
            for (DamagingProjectileAPI p : new ArrayList<>(engine.getProjectiles())) {
                if (!qualifies(p) || !engine.isEntityInPlay(p)) continue;
                if (!spent(p) && (p.isFading() || p.didDamage() || p.getCollisionClass()==CollisionClass.NONE)) continue;
                if (intercept(engine, p, p.getLocation())) {
                    engine.removeEntity(p);
                    previous.remove(p);
                } else previous.get(p).set(p.getLocation());
            }
        }
        public boolean intercept(CombatEngineAPI engine, DamagingProjectileAPI p, Vector2f to) {
            if (spent(p)) return true;
            Vector2f from = previous.computeIfAbsent(p, shot -> start(shot,engine.getElapsedInLastFrame()));
            Contact contact = boundary.intercept(p, from, to);
            if (contact == null) return false;
            refract(p,contact);
            return true;
        }
    }
}
