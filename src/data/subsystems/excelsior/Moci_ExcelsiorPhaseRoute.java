package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import data.scripts.util.Moci_ExcelsiorUtil;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;
import org.lwjgl.util.vector.Vector2f;

/** Short-horizon exit planner. World time moves threats, local time moves and fuels the ship. */
final class Moci_ExcelsiorPhaseRoute {
    private static final float RECHECK = .026f;
    private final Vector2f velocity = new Vector2f();
    private final Site exit = new Site(null);
    private final Site[] routes = {new Site(ShipCommand.ACCELERATE), new Site(ShipCommand.STRAFE_LEFT),
            new Site(ShipCommand.STRAFE_RIGHT), new Site(ShipCommand.DECELERATE), new Site(ShipCommand.ACCELERATE_BACKWARDS)};
    private float next, clearAfter;
    private Site best;
    private boolean guide;

    static boolean release(float seconds, boolean overlap, boolean danger, boolean repair, boolean ready,
                           boolean shot, float elapsed) {
        if (seconds < .10f) return true;
        if (overlap) return false;
        if (danger) return false;
        if (seconds < .30f) return true;
        if (ready && elapsed >= .09f) return true;
        if (repair && seconds > .95f) return false;
        return elapsed >= (shot ? .11f : .26f);
    }

    /** Time to run down a linear local-time cloak ramp, measured on the combat clock. */
    static float coastTime(float duration, float speed) {
        return speed <= 1.001f ? duration : duration * (float) Math.log(speed) / (speed - 1f);
    }

    /** A near-dead hull can explode during OUT. Give shots already in flight time to land,
     *  but don't stay phased waiting for a target that still needs us to finish it. */
    static boolean watchBlast(float hull, float elapsed, float remaining) {
        return hull > 0f && hull <= Moci_ExcelsiorAttackRun.BRAKE_HULL && elapsed < .60f && remaining > .75f;
    }

    static boolean waitForCover(float available, float down, float roll, float shunt, boolean exposed) {
        // Recharging the next defense is only worth it if we can afford the whole gap.
        float gap = Math.min(roll, shunt) - down;
        float reserve = shunt < roll ? .36f : .65f;
        // At high fuel a slightly longer hold is still affordable. Don't strand
        // the ship at low power just to wait out a long cooldown.
        if (gap >= 1.33f) reserve = Math.max(reserve, .80f);
        return exposed && gap > .025f && gap < 2.15f && available > gap + reserve;
    }

    private static boolean coverSoon(ShipAPI ship, ShipAPI target, Moci_ExcelsiorThreats field, float remaining) {
        if (target == null || field.closeHostiles == 0) return false;
        // A disabled primary is not cover against a second free shooter.
        if (field.closeHostiles == 1 && field.nearest == target && (target.getHullLevel() < .22f
                || target.getFluxTracker().isOverloadedOrVenting())) return false;
        var system = ship.getSystem();
        float shunt = system.getCooldownRemaining();
        if (system.isOutOfAmmo()) shunt = Math.max(shunt, field.reloadDelay);
        float dx = ship.getLocation().x - target.getLocation().x;
        float dy = ship.getLocation().y - target.getLocation().y;
        double angle = Math.toRadians(target.getFacing());
        boolean exposed = field.closeHostiles > 1 || field.nearest != target
                || dx * Math.cos(angle) + dy * Math.sin(angle) > 0f;
        return waitForCover(remaining, ship.getPhaseCloak().getChargeDownDur(),
                Moci_ExcelsiorManeuvers.rollCooldown(ship), shunt, exposed);
    }

    void reset() {
        best = null;
        next = clearAfter = 0f;
    }

    /** Check the actual exit separately. A promising lateral destination is not permission to unphase here. */
    boolean plan(CombatEngineAPI engine, ShipAPI ship, ShipAPI target, boolean steer, boolean repair,
                 float now, float elapsed, float remaining, Moci_ExcelsiorThreats field) {
        if (remaining < .10f) return true;
        if (now < next && best != null) {
            if (steer && guide) best.fly(ship);
            return false; // Never authorize an exit using stale projectile positions.
        }
        next = now + RECHECK;
        float local = Math.min(.60f, Math.max(.14f, remaining * .42f));
        float coast = Math.max(.01f, ship.getPhaseCloak().getChargeDownDur());
        float scale = Math.max(1f, ship.getMutableStats().getTimeMult().getModifiedValue());
        float world = local / scale;
        float fall = coastTime(coast, scale);
        double heading = Math.toRadians(ship.getFacing());
        float c = (float) Math.cos(heading), s = (float) Math.sin(heading);
        float range = Moci_PhaseShuntDriveStats.range(ship);
        float thrust = Math.min(ship.getMaxSpeed() * local * .62f, ship.getAcceleration() * local * local * .5f);
        exit.init(ship, coast, fall, 0f, 0f, 0f);
        for (Site site : routes) site.init(ship, coast + local, fall + world, c, s, thrust);
        float reach = Math.max(1350f, range + 770f);
        var scan = engine.getAllObjectGrid().getCheckIterator(ship.getLocation(), reach * 2f, reach * 2f);
        while (scan.hasNext()) {
            if (!(scan.next() instanceof CombatEntityAPI obj) || obj == ship || obj.isExpired()) continue;
            float vx = obj.getVelocity().x, vy = obj.getVelocity().y;
            float power = 0f, risk = 0f;
            boolean solid = false, friend = false;
            if (obj instanceof DamagingProjectileAPI p) {
                if (p.getSource() == ship || p.getCollisionClass() == CollisionClass.NONE) continue;
                var explosion = p.getExplosionSpecIfExplosion();
                if (explosion != null) {
                    // An expanding blast is not a point projectile and can't be collected.
                    boolean friendly = p.getOwner() == ship.getOwner();
                    if (explosion.getMaxDamage() >= 55f && (!friendly
                            || p.getCollisionClass() == CollisionClass.PROJECTILE_FF
                            || p.getCollisionClass() == CollisionClass.MISSILE_FF
                            || p.getCollisionClass() == CollisionClass.HITS_SHIPS_ONLY_FF)) {
                        blast(obj, explosion.getRadius());
                    }
                    continue;
                }
                if (p.didDamage()) continue;
                Moci_ExcelsiorUtil.projectileVelocity(p, velocity);
                vx = velocity.x;
                vy = velocity.y;
                friend = p.getOwner() == ship.getOwner();
                float value = Moci_ExcelsiorUtil.shuntValue(p);
                if (Moci_ExcelsiorUtil.canShunt(ship, p)) power = value;
                if (!friend && !p.isFading() && !(p instanceof MissileAPI m && (m.isFlare() || m.isFizzling()))) risk = value;
            } else if (obj.getCollisionClass() == CollisionClass.ASTEROID) {
                solid = true;
                power = Moci_ExcelsiorUtil.shuntValue(obj);
            } else if (obj instanceof ShipAPI unit && !unit.isFighter() && !unit.isPhased()
                    && unit.getCollisionClass() != CollisionClass.NONE) {
                solid = true;
                if (unit.isAlive() && watchBlast(unit.getHullLevel(), elapsed, remaining)) {
                    blast(unit, unit.getShipExplosionRadius());
                }
            } else continue;
            exit.count(obj, vx, vy, range, risk, power, solid, friend);
            for (Site site : routes) site.count(obj, vx, vy, range, risk, power, solid, friend);
        }
        for (BeamAPI beam : engine.getBeams()) {
            if (beam.getBrightness() < .15f || beam.getSource() == null || beam.getSource().getOwner() == ship.getOwner()) continue;
            exit.beam(beam);
            for (Site site : routes) site.beam(beam);
        }
        // With no interception and no roll, a quiet patch in front of a ready heavy
        // weapon is not a safe exit. Prefer a flank to standing still for its reload.
        boolean uncovered = steer && target != null && ship.getSystem().isOutOfAmmo()
                && field.reloadDelay > .55f && Moci_ExcelsiorManeuvers.rollCooldown(ship) > .55f
                && !target.getFluxTracker().isOverloadedOrVenting() && target.getHullLevel() > .18f
                && target.getFluxLevel() < .89f && remaining > .42f && elapsed < .58f;
        if (uncovered) {
            exit.arc(target);
            for (Site site : routes) site.arc(target);
        }
        exit.score(ship, target, field);
        best = routes[0];
        for (Site site : routes) {
            site.score(ship, target, field);
            if (site.score > best.score) best = site;
        }
        // A narrow gap between adjacent volleys is not a safe materialization window.
        boolean danger = exit.risk >= 55f || exit.beamDanger || exit.arcDanger || exit.blastDepth > 0f;
        if (danger || field.imminent >= 150f && field.gain > 1800f
                || field.pursuit >= 280f && exit.collectible < 180f) clearAfter = now + .065f;
        boolean recover = exit.collectible >= (ship.getCurrFlux() > 3300f ? 410f : 180f);
        boolean moveForGain = !recover && best.collectible > 380f && !best.blocked && best.risk < 55f
                && remaining > .85f && elapsed < .5f;
        boolean dodgeCrossfire = steer && !recover && remaining > 1.15f && elapsed < .62f
                && best.exposure + 50f < exit.exposure && !best.blocked && best.risk < 55f;
        boolean backup = steer && !recover && coverSoon(ship, target, field, remaining);
        if (uncovered && exit.bowExposure > 100f && !best.blocked && best.risk < 55f
                && best.bowExposure + 14f < exit.bowExposure) backup = true;
        boolean leave = release(remaining, field.overlap || exit.blocked, now < clearAfter || moveForGain || dodgeCrossfire || backup,
                repair, recover, exit.inRange, elapsed);
        // A killed mark can become a wreck while we're inside it. Even when all short
        // routes still overlap, keep moving toward the shallowest part instead of waiting.
        guide = field.overlap || exit.blocked || !best.blocked
                && (target != null || field.gain > 0f || field.beams > 0f || exit.blastDepth > 0f);
        if (!leave && steer && guide) best.fly(ship);
        return leave;
    }

    private void blast(CombatEntityAPI source, float radius) {
        if (radius <= 0f) return;
        exit.blast(source, radius);
        for (Site site : routes) site.blast(source, radius);
    }

    /** Distance check covers both sides of the expected transition, including the first visible frame. */
    static boolean crossesExit(float dx, float dy, float vx, float vy, float radius) {
        float v2 = vx * vx + vy * vy;
        float t = Math.max(-.045f, Math.min(.155f, -(vx * dx + vy * dy) / Math.max(1f, v2)));
        dx += vx * t;
        dy += vy * t;
        return dx * dx + dy * dy <= radius * radius;
    }

    private static final class Site {
        final ShipCommand direction;
        final Vector2f point = new Vector2f();
        float time, score, risk, available, collectible, exitVx, exitVy, exposure;
        float blastDepth, depth, bowExposure;
        boolean blocked, ally, beamDanger, arcDanger, inRange;
        Site(ShipCommand direction) { this.direction = direction; }

        void init(ShipAPI ship, float travel, float time, float c, float s, float push) {
            this.time = time;
            float x = ship.getVelocity().x * travel, y = ship.getVelocity().y * travel;
            if (direction == ShipCommand.ACCELERATE) { x += c * push; y += s * push; }
            if (direction == ShipCommand.ACCELERATE_BACKWARDS) { x -= c * push; y -= s * push; }
            if (direction == ShipCommand.STRAFE_LEFT) { x -= s * push; y += c * push; }
            if (direction == ShipCommand.STRAFE_RIGHT) { x += s * push; y -= c * push; }
            if (direction == ShipCommand.DECELERATE) { x *= .48f; y *= .48f; }
            float inverse = 1f / travel;
            exitVx = x * inverse;
            exitVy = y * inverse;
            point.set(ship.getLocation().x + x, ship.getLocation().y + y);
            blocked = ally = beamDanger = arcDanger = inRange = false;
            score = risk = available = collectible = exposure = blastDepth = depth = bowExposure = 0f;
        }

        void blast(CombatEntityAPI source, float radius) {
            float dx = point.x - source.getLocation().x - source.getVelocity().x * time;
            float dy = point.y - source.getLocation().y - source.getVelocity().y * time;
            float limit = radius + 62f;
            float inside = limit * limit - dx * dx - dy * dy;
            if (inside > 0f) blastDepth = Math.max(blastDepth, inside / limit);
        }

        void count(CombatEntityAPI obj, float vx, float vy, float range, float damage, float power,
                   boolean solid, boolean friend) {
            float dx = obj.getLocation().x + vx * time - point.x;
            float dy = obj.getLocation().y + vy * time - point.y;
            float d2 = dx * dx + dy * dy;
            if (solid) {
                float margin = obj.getCollisionRadius() + 66f;
                if (d2 < margin * margin) {
                    blocked = true;
                    depth = Math.max(depth, (margin * margin - d2) / margin);
                }
            }
            if (power > 0f && d2 < range * range) {
                available += power;
                if (friend) ally = true;
            }
            if (damage <= 0f) return;
            float r = 58f + Math.min(25f, obj.getCollisionRadius());
            if (crossesExit(dx, dy, vx - exitVx, vy - exitVy, r)) risk += damage;
        }

        void arc(ShipAPI unit) {
            float dx = point.x - unit.getLocation().x - unit.getVelocity().x * time;
            float dy = point.y - unit.getLocation().y - unit.getVelocity().y * time;
            float d2 = dx * dx + dy * dy;
            if (d2 > 730f * 730f) return;
            double a = Math.toRadians(unit.getFacing() + unit.getAngularVelocity() * time);
            float dot = dx * (float) Math.cos(a) + dy * (float) Math.sin(a);
            if (dot > 0f) bowExposure = dot * dot / Math.max(1f, d2) * 500f;
        }

        void beam(BeamAPI beam) {
            if (Moci_ExcelsiorThreats.intersects(beam, point)) beamDanger = true;
        }

        void score(ShipAPI ship, ShipAPI target, Moci_ExcelsiorThreats field) {
            var system = ship.getSystem();
            if (!ally && !system.isOutOfAmmo() && system.getCooldownRemaining() <= time
                    && available < ship.getMaxFlux() - ship.getCurrFlux() - field.pulseCost - 90f) collectible = available;
            score = Math.min(1300f, collectible) * .36f - risk * 3f - (blocked ? 9000f + depth * 22f : 0f)
                    - (beamDanger ? 700f : 0f) - blastDepth * 12f - bowExposure;
            if (field.emitter != null) {
                var src = field.emitter;
                float dx = point.x - src.getLocation().x - src.getVelocity().x * time;
                float dy = point.y - src.getLocation().y - src.getVelocity().y * time;
                float inside = src.getSystem().getSpecAPI().getRange(src.getMutableStats()) + 46f
                        - (float) Math.sqrt(dx * dx + dy * dy);
                arcDanger = inside > 0f && src.getSystem().isActive();
                score -= Math.max(0f, inside) * 4f;
            }
            if (target != null) {
                float x = point.x - (target.getLocation().x + target.getVelocity().x * time);
                float y = point.y - (target.getLocation().y + target.getVelocity().y * time);
                float distance = (float) Math.sqrt(Math.max(1f, x * x + y * y));
                float gap = distance - target.getCollisionRadius();
                inRange = gap < 595f;
                score -= Math.abs(gap - (target.isFrigate() ? 340f : 215f)) * .66f;
                if (!target.isFrigate()) {
                    double a = Math.toRadians(target.getFacing() + target.getAngularVelocity() * time);
                    float front = (float) (x * Math.cos(a) + y * Math.sin(a)) / distance;
                    score -= front * 148f;
                }
                ShipAPI wing = field.flank(target);
                if (wing != null) {
                    float wx = point.x - wing.getLocation().x - wing.getVelocity().x * time;
                    float wy = point.y - wing.getLocation().y - wing.getVelocity().y * time;
                    float separation = (float) Math.sqrt(wx * wx + wy * wy) - wing.getCollisionRadius();
                    // Put the mark between us and its wingman, rather than exiting in a crossfire.
                    exposure = Math.max(0f, 775f - separation) * .66f;
                    if (x * wx + y * wy < 0f) exposure *= 1.6f;
                    else if (Moci_ExcelsiorAttackRun.screened(x, y, wx, wy, target.getCollisionRadius())) exposure *= .15f;
                    score -= exposure;
                }
            }
        }

        void fly(ShipAPI ship) {
            if (direction == ShipCommand.ACCELERATE) ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
            if (direction == ShipCommand.STRAFE_LEFT) ship.blockCommandForOneFrame(ShipCommand.STRAFE_RIGHT);
            if (direction == ShipCommand.STRAFE_RIGHT) ship.blockCommandForOneFrame(ShipCommand.STRAFE_LEFT);
            if (direction == ShipCommand.ACCELERATE_BACKWARDS) ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
            if (direction == ShipCommand.DECELERATE) {
                ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
                ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
            } else ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
            ship.giveCommand(direction, null, 0);
        }
    }
}
