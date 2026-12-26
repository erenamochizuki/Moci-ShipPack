package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.GuidedMissileAI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.loading.BeamWeaponSpecAPI;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import data.scripts.util.Moci_ExcelsiorUtil;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;
import org.lwjgl.util.vector.Vector2f;

/** Reused by the drive and both flight subsystems. All distances are in world units. */
final class Moci_ExcelsiorThreats {
    static final float CONTACT_RANGE = 3200f;
    private final Vector2f velocity = new Vector2f();
    float gain, entering, incoming, interceptable, imminent, beams, bypass;
    float kinetic;
    // Keep fuse rounds in the shunt and phase budgets, but not in the roll thresholds.
    float fuseIncoming, fuseBypass;
    boolean blastPressure;
    float lateral;
    float guided, pursuit, residual, pulseCost, trailing, urgent, reloadDelay;
    int seekers;
    boolean friendlyFire, overlap, crowded, breached;
    ShipAPI nearest, second, opening, emitter;
    float openingScore, empEdge;
    boolean obstacle;
    int closeHostiles;

    void scan(CombatEngineAPI engine, ShipAPI ship, boolean unprotected) {
        lateral = kinetic = 0f;
        fuseIncoming = fuseBypass = 0f;
        gain = entering = incoming = interceptable = imminent = beams = bypass = 0f;
        guided = pursuit = residual = trailing = urgent = 0f;
        var drive = ship.getSystem();
        pulseCost = Math.max(0f, drive.getFluxPerUse());
        reloadDelay = drive.getAmmoPerSecond() > 0f
                ? (1f - drive.getAmmoReloadProgress()) / drive.getAmmoPerSecond() : Float.MAX_VALUE;
        seekers = 0;
        friendlyFire = overlap = crowded = false;
        nearest = second = opening = emitter = null;
        openingScore = -Float.MAX_VALUE;
        empEdge = 0f;
        obstacle = false;
        closeHostiles = 0;
        double angle = Math.toRadians(ship.getFacing());
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        float drift = ship.getVelocity().y * c - ship.getVelocity().x * s;
        Vector2f here = ship.getLocation();
        float range = Moci_PhaseShuntDriveStats.range(ship);
        float reach = Math.max(1550f, range + 160f);
        float closest = 1550f * 1550f;
        float runnerUp = closest;
        FogOfWarAPI fog = engine.getFogOfWar(ship.getOwner());
        var nearby = engine.getAllObjectGrid().getCheckIterator(here, reach * 2f, reach * 2f);
        while (nearby.hasNext()) {
            if (!(nearby.next() instanceof CombatEntityAPI object) || object == ship || object.isExpired()) continue;
            float dx = object.getLocation().x - here.x, dy = object.getLocation().y - here.y;
            float d2 = dx * dx + dy * dy;
            if (object instanceof ShipAPI other) {
                if (other.isFighter() || other.isPhased() || other.getCollisionClass() == CollisionClass.NONE) continue;
                float gap = other.getCollisionRadius() + ship.getCollisionRadius();
                if (d2 < gap * gap) overlap = true;
                if (d2 < (gap + 125f) * (gap + 125f)) crowded = true;
                if (valid(ship, other, fog)) {
                    if (d2 < 760f * 760f) closeHostiles++;
                    if (d2 < closest) {
                        runnerUp = closest;
                        second = nearest;
                        closest = d2;
                        nearest = other;
                    } else if (d2 < runnerUp) {
                        runnerUp = d2;
                        second = other;
                    }
                    if (d2 < 850f * 850f) {
                        float dist = Math.max(1f, (float) Math.sqrt(d2));
                        float score = opportunity(other, dist - other.getCollisionRadius(), (dx * c + dy * s) / dist);
                        if (score > openingScore) {
                            openingScore = score;
                            opening = other;
                        }
                        float zone = empRange(other);
                        if (zone > 0f && (emitter == null || zone - dist > empEdge)) {
                            emitter = other;
                            empEdge = zone - dist;
                        }
                    }
                } else if (dx * c + dy * s > 0f && d2 < (gap + 345f) * (gap + 345f)
                        && Math.abs(dx * s - dy * c) < gap + 48f) obstacle = true;
            } else if (object instanceof DamagingProjectileAPI p) {
                // A detonated flak round reappears as a nameless stationary explosion.
                // Its expanding area is handled by PhaseRoute, never project it as a second shell.
                if (p.getExplosionSpecIfExplosion() != null) continue;
                if (p.didDamage() || p.getSource() == ship || p.getCollisionClass() == CollisionClass.NONE) continue;
                // Budget the whole pulse, including objects not on an intercept course.
                boolean absorbable = Moci_ExcelsiorUtil.canShunt(ship, p);
                boolean inPulse = absorbable && d2 <= range * range;
                Moci_ExcelsiorUtil.projectileVelocity(p, velocity);
                float vx = velocity.x - ship.getVelocity().x, vy = velocity.y - ship.getVelocity().y;
                boolean enteringPulse = absorbable && !inPulse && Moci_ExcelsiorUtil.intersects(dx, dy, vx, vy, .075f, range);
                float value = Moci_ExcelsiorUtil.shuntValue(p);
                if (inPulse) gain += value;
                if (enteringPulse) entering += value;
                if (p.getOwner() == ship.getOwner()) {
                    if ((inPulse || enteringPulse) && value > 0f) friendlyFire = true;
                    continue;
                }
                if (p.isFading() || value <= 0f || p instanceof MissileAPI m && (m.isFlare() || m.isFizzling())) continue;
                if (absorbable && !inPulse && Moci_ExcelsiorUtil.intersects(dx, dy, vx, vy, .185f, range)) trailing += value;
                float radius = 39f + Math.min(27f, p.getCollisionRadius());
                boolean pursuing = p instanceof MissileAPI missile && tracking(ship, missile, d2);
                if (unprotected && !pursuing && value >= 60f) {
                    lateral += dodge(dx, dy, vx, vy, c, s, drift, radius, value);
                }
                if (pursuing) {
                    float closing = -(dx * vx + dy * vy);
                    // A seeker can turn while closing. Do not wait until its instantaneous
                    // straight-line trajectory intersects the exact ship silhouette.
                    float speed = ((MissileAPI) p).getMaxSpeed();
                    float horizon = 91f + Math.max(speed, closing / (float) Math.sqrt(Math.max(1f, d2))) * .36f;
                    if (d2 < horizon * horizon && (closing > 0f || d2 < 115f * 115f)) pursuit += value;
                }
                if (pursuing && inPulse) {
                    guided += value;
                    seekers++;
                }
                if (!inPulse && (pursuing || Moci_ExcelsiorUtil.intersects(dx, dy, vx, vy, 2.7f, radius + 45f))) {
                    residual += value;
                }
                if (!Moci_ExcelsiorUtil.intersects(dx, dy, vx, vy, .38f, radius)) continue;
                float risk = value * (p.getDamageType() == DamageType.HIGH_EXPLOSIVE ? 1.35f : 1f);
                incoming += risk;
                if (proximityRound(p)) {
                    fuseIncoming += risk;
                    if (!absorbable) fuseBypass += risk;
                }
                if (p.getDamageType() == DamageType.KINETIC && p.getEmpAmount() <= 0f) kinetic += risk;
                if (inPulse) interceptable += risk;
                else if (!absorbable) bypass += risk;
                if (Moci_ExcelsiorUtil.intersects(dx, dy, vx, vy, .16f, radius)) imminent += risk;
                if (Moci_ExcelsiorUtil.intersects(dx, dy, vx, vy, .095f, radius)) urgent += risk;
            } else if (d2 <= range * range && object.getCollisionClass() == CollisionClass.ASTEROID) {
                gain += Moci_ExcelsiorUtil.shuntValue(object);
            }
        }
        for (BeamAPI beam : engine.getBeams()) {
            if (beam.getWeapon() == null || beam.getSource() == null || beam.getSource().getOwner() == ship.getOwner()) continue;
            if (beam.getDamageTarget() != ship && !(ship.isPhased() && intersects(beam, here))) continue;
            var stats = beam.getWeapon().getDerivedStats();
            // Sustained weapon DPS includes cooldown. A burst beam can remove most
            // of our armor before the average DPS ever crosses the dodge threshold.
            float active = stats.getDps();
            if (beam.getWeapon().isBurstBeam() && beam.getWeapon().getSpec() instanceof BeamWeaponSpecAPI spec) {
                active = Math.max(active, spec.getDamagePerSecond());
            }
            beams += (active + .25f * stats.getEmpPerSecond()) * beam.getBrightness();
        }
    }

    /** A separate, infrequent ship-only query. Expanding the projectile scan to sight range
     * would charge every nearby projectile for a decision that only needs visible ships. */
    static ShipAPI smallEngagement(CombatEngineAPI engine, ShipAPI ship, FogOfWarAPI fog) {
        Vector2f here = ship.getLocation();
        var nearby = engine.getShipGrid().getCheckIterator(here, CONTACT_RANGE * 2f, CONTACT_RANGE * 2f);
        ShipAPI best = null;
        float closest = CONTACT_RANGE * CONTACT_RANGE;
        int count = 0;
        while (nearby.hasNext()) {
            if (!(nearby.next() instanceof ShipAPI other) || !valid(ship, other, fog)) continue;
            float dx = other.getLocation().x - here.x, dy = other.getLocation().y - here.y;
            float d2 = dx * dx + dy * dy;
            if (d2 > CONTACT_RANGE * CONTACT_RANGE) continue;
            if (++count > 2 || other.isCapital() || other.isStation() || other.isStationModule()) return null;
            if (d2 <= closest) {
                closest = d2;
                best = other;
            }
        }
        return best;
    }

    /** Read the actual round, not a PD hint, damage type or a name containing "flak". */
    static boolean proximityRound(DamagingProjectileAPI shot) {
        // Mines and guided ordnance still require a separate defense.
        if (shot instanceof MissileAPI) return false;
        ProjectileSpecAPI spec = shot.getProjectileSpec();
        if (spec == null) return false;
        var behavior = spec.getBehaviorSpec();
        var params = spec.getBehaviorJSON();
        if (params == null && behavior != null) params = behavior.getParams();
        String type = behavior == null ? null : behavior.getBehavorString();
        if (type == null && params != null) type = params.optString("behavior");
        // A zero ship trigger (e.g. type 3 flak vs fighters only) is a direct shot against us.
        return "PROXIMITY_FUSE".equals(type) && (params == null || params.optDouble("range", 1d) > 0d);
    }

    /** Signed lateral thrust from a projected miss, in ship space. Positive is port. */
    static float dodge(float dx, float dy, float vx, float vy, float c, float s,
                       float drift, float radius, float value) {
        float speed2 = vx * vx + vy * vy;
        float along = c * vx + s * vy;
        // Crossing shots need a longitudinal correction. Don't strafe into them.
        if (speed2 < 1f || along * along < .40f * speed2) return 0f;
        float t = -(dx * vx + dy * vy) / speed2;
        if (t < .09f || t > .82f) return 0f;
        float x = dx + vx * t, y = dy + vy * t;
        if (x * x + y * y > radius * radius) return 0f;
        float port = y * c - x * s;
        boolean left = Math.abs(port) < 2f ? drift >= 0f : port < 0f;
        // Several shots may bracket us. Weight both lanes rather than obeying
        // whichever projectile happened to be visited last in the grid.
        return (left ? value : -value) / (1f + t);
    }

    static boolean tracking(ShipAPI ship, MissileAPI missile, float d2) {
        if (!missile.isGuided() || missile.isDecoyFlare() || missile.isMine()) return false;
        if (missile.getUnwrappedMissileAI() instanceof GuidedMissileAI seeker && seeker.getTarget() != null) {
            return seeker.getTarget() == ship;
        }
        // Some guided rounds expose no target. Count them only on a converging trajectory.
        return d2 < 750f * 750f && Moci_ExcelsiorUtil.approaching(ship, missile, 1.65f, 82f);
    }

    /** An arc emitter is a persistent danger, not a projectile the drive can pick up. */
    static float empRange(ShipAPI unit) {
        var system = unit.getSystem();
        if (system == null || !system.isActive() && (system.getCooldownRemaining() > 1.15f
                || system.getMaxAmmo() > 0 && system.isOutOfAmmo())) return 0f;
        var spec = system.getSpecAPI();
        if (spec == null || !("emp".equals(system.getId())
                || spec.getSpecJson() != null && "EMP".equals(spec.getSpecJson().optString("type")))) return 0f;
        return spec.getRange(unit.getMutableStats());
    }

    ShipAPI flank(ShipAPI target) {
        return nearest == target ? second : nearest;
    }

    static float opportunity(ShipAPI target, float gap, float alignment) {
        return opportunity(target.getHullLevel(), target.getFluxLevel(),
                target.getFluxTracker().isOverloadedOrVenting(), gap, alignment);
    }

    static float opportunity(float hull, float flux, boolean disabled, float gap, float alignment) {
        float exposed = disabled ? 320f : Math.max(0f, flux - .65f) * 520f;
        return 260f * alignment + 230f * (1f - hull) + exposed
                - Math.max(0f, gap - 370f) * 1.15f;
    }

    static boolean intersects(BeamAPI beam, Vector2f point) {
        Vector2f a = beam.getFrom(), b = beam.getTo();
        float dx = b.x - a.x, dy = b.y - a.y, x = point.x - a.x, y = point.y - a.y;
        float t = Math.min(1f, Math.max(0f, (x * dx + y * dy) / Math.max(1f, dx * dx + dy * dy)));
        x -= dx * t;
        y -= dy * t;
        return x * x + y * y < 42f * 42f;
    }

    static boolean valid(ShipAPI ship, ShipAPI other, FogOfWarAPI fog) {
        return other != null && other != ship && other.getOwner() != ship.getOwner() && other.getOwner() != 100
                && other.isAlive() && !other.isHulk() && !other.isFighter() && !other.isShuttlePod()
                && !other.isPhased() && !other.isExpired() && (fog == null || fog.isVisible(other));
    }
}
