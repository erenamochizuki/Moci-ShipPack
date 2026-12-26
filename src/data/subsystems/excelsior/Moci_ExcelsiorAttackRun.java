package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import data.scripts.weapons.misc.Moci_FluxShuntOnFireEffect;

/** Local intercept control. No velocity teleports or forced fire. Leave route finding to the fleet AI. */
final class Moci_ExcelsiorAttackRun {
    static final float BRAKE_HULL = .32f;
    private float dx, dy, vx, vy;
    private float radius;
    float distance, gap, closing, alignment;
    private float port;
    private float side;
    private ShipAPI orbit;
    private boolean leftOrbit;

    void clear() { orbit = null; }

    void lock(ShipAPI ship, ShipAPI target) {
        dx = target.getLocation().x - ship.getLocation().x;
        dy = target.getLocation().y - ship.getLocation().y;
        vx = target.getVelocity().x - ship.getVelocity().x;
        vy = target.getVelocity().y - ship.getVelocity().y;
        radius = target.getCollisionRadius();
        distance = (float) Math.sqrt(Math.max(1f, dx * dx + dy * dy));
        float unit = 1f / distance;
        gap = distance - radius;
        closing = -(dx * vx + dy * vy) * unit;
        double rad = Math.toRadians(ship.getFacing());
        float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
        alignment = (dx * c + dy * s) * unit;
        port = (dy * c - dx * s) * unit;
        side = vx * s - vy * c;
    }

    static float desiredGap(boolean exposed, boolean roll, boolean fast, boolean weak) {
        if (weak && !exposed && !roll) return fast ? 410f : 230f;
        if (exposed) return 210f;
        if (roll) return fast ? 235f : 132f;
        return fast ? 310f : 167f;
    }

    static boolean boostIntercept(float gap, float closing, float alignment, float flux, boolean phaseReady, float hull) {
        return phaseReady && hull > .58f && flux > 1450f && gap > 565f && gap < 1080f
                && closing < 70f && alignment > .88f;
    }

    /** Start braking before the kill. A roll can end in the time between our shot and the explosion. */
    static boolean brakeForBlast(float hull, float distance, float closing, float decel, float blast) {
        if (hull > BRAKE_HULL || blast <= 0f || closing < -35f) return false;
        float speed = Math.max(0f, closing);
        float coast = Math.min(200f, speed * speed * .5f / Math.max(80f, decel));
        return distance - coast < blast + 100f;
    }

    /** A wingman can shoot over a line drawn to a ship's edge. Aim for the solid inner part. */
    static boolean screened(float x, float y, float wx, float wy, float radius) {
        float length2 = wx * wx + wy * wy;
        float along = x * wx + y * wy;
        if (along <= 0f || along >= length2) return false;
        float cross = x * wy - y * wx;
        return cross * cross < .36f * radius * radius * length2;
    }

    /** Steer while the nose is on the target. Cut thrust early enough not to ram a braking opponent. */
    void commit(ShipAPI ship, ShipAPI target, boolean roll, boolean exposed, boolean weak, Moci_ExcelsiorThreats field, int sideChoice) {
        float desired = desiredGap(exposed, roll, target.isFrigate(), weak);
        ShipAPI wing = field.flank(target);
        boolean arcZone = field.emitter != null && field.empEdge > -330f;
        // A charged roll can finish a shieldless frigate or destroyer inside one firing cycle.
        boolean closingStrike = roll && closing > 90f && ship.getCurrFlux() >= 4000f && target.getHitpoints() < 3600f
                && !Moci_ExcelsiorFireControl.covered(target, ship.getLocation());
        if (alignment > .64f && brakeForBlast(closingStrike ? BRAKE_HULL : target.getHullLevel(), distance, closing,
                ship.getDeceleration(), target.getShipExplosionRadius())) {
            ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
            ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
            ship.giveCommand(ShipCommand.ACCELERATE_BACKWARDS, null, 0);
        } else if (arcZone && alignment > .4f) {
            // Begin braking while both targets are still moving toward us. The rotary gun
            // can reach just outside an emitter's radius; closing any farther only disables it.
            float lead = Math.max(0f, Math.min(265f, closing * .62f));
            if (field.empEdge + lead > -84f) {
                ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
                ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
                ship.giveCommand(ShipCommand.ACCELERATE_BACKWARDS, null, 0);
            } else if (field.empEdge < -165f && closing < 48f) {
                ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
                ship.giveCommand(ShipCommand.ACCELERATE, null, 0);
            }
        } else if (alignment > .64f) {
            float brake = Math.max(80f, ship.getDeceleration());
            float speed = Math.max(0f, closing);
            float coast = Math.min(200f, speed * speed * .5f / brake);
            if (gap > desired + coast + 16f || closing < -30f && gap > desired - 22f) {
                ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
                ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
                ship.giveCommand(ShipCommand.ACCELERATE, null, 0);
            } else if (gap < desired - 45f && closing > 25f || gap < 104f) {
                ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
                ship.giveCommand(ShipCommand.ACCELERATE_BACKWARDS, null, 0);
            } else if (gap > desired && closing < 65f) {
                ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
            }
        }
        // Keep a consistent tangent rather than sitting in front of a slow ship's main battery.
        boolean hasLane = false;
        if (wing != null && alignment > .65f && gap > 105f && gap < 1060f) {
            // Approach the outside of a pair. The nearer ship masks the second firing line.
            float ex = wing.getLocation().x - ship.getLocation().x;
            float ey = wing.getLocation().y - ship.getLocation().y;
            float cross = (dx * ey - dy * ex) / distance;
            if (!roll && ex * ex + ey * ey < 960f * 960f && screened(dx, dy, ex, ey, radius)) {
                // We have lined them up. Avoid steering straight out the other side
                // of cover just because the cross product flipped sign.
                float tx = dx + vx * .38f, ty = dy + vy * .38f;
                float wx = ex + (wing.getVelocity().x - ship.getVelocity().x) * .38f;
                float wy = ey + (wing.getVelocity().y - ship.getVelocity().y) * .38f;
                if (!screened(tx, ty, wx, wy, radius)) strafe(ship, tx * wy < ty * wx);
                return;
            }
            if (Math.abs(cross) > 120f && ex * ex + ey * ey < 1170f * 1170f) {
                hasLane = true;
                orbit = target;
                leftOrbit = cross < 0f;
                if ((leftOrbit ? side : -side) < (target.isFrigate() ? 144f : 190f)) strafe(ship, leftOrbit);
            }
        }
        if (hasLane) return;
        if (!target.isFrigate() && gap < 655f && gap > 90f && alignment > .77f) {
            double heading = Math.toRadians(target.getFacing());
            float nose = -(float) (dx * Math.cos(heading) + dy * Math.sin(heading)) / distance;
            if (target != orbit) {
                orbit = target;
                float cross = (float) (dx * Math.sin(heading) - dy * Math.cos(heading)) / distance;
                leftOrbit = Math.abs(side) > 68f ? side > 0f : cross < 0f;
            }
            if (sideChoice != 0 && Math.abs(side) < 55f) leftOrbit = sideChoice > 0;
            if (nose > -.72f && (!exposed || nose > .35f) && (leftOrbit ? side : -side) < 210f) strafe(ship, leftOrbit);
        } else if (gap < 610f && gap > 145f && alignment > .55f && Math.abs(side) < 86f && closing > 60f) {
            float cross = dx * target.getVelocity().y - dy * target.getVelocity().x;
            strafe(ship, Math.abs(port) > .06f ? port < 0 : cross < 0);
        }
    }

    void slip(ShipAPI ship, ShipAPI target) {
        if (target != orbit) {
            orbit = target;
            leftOrbit = Math.abs(side) > 35f ? side > 0f : port < 0f;
        }
        if (gap < 290f && closing > -45f) {
            ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
            ship.giveCommand(ShipCommand.ACCELERATE_BACKWARDS, null, 0);
        }
        ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
        strafe(ship, leftOrbit);
        face(ship);
    }

    void evade(ShipAPI ship, boolean left) {
        ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
        if (alignment > .45f) ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
        strafe(ship, left);
        face(ship);
    }

    static float leadAngle(float distance, float forward, float port, float side, float closing, float speed) {
        float dt = Math.min(.68f, Math.max(0f, distance - 34f) / Math.max(500f, speed + closing));
        return (float) Math.toDegrees(Math.atan2(port * distance - side * dt, forward * distance));
    }

    /** Turn toward the first contact before committing thrust. Keep local evasions and
     * the existing weapon lead, braking and orbit decisions for the actual attack run. */
    void closeOnContact(ShipAPI ship) {
        if (alignment > .75f && closing < ship.getMaxSpeed() + 60f) {
            ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
            ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
            ship.giveCommand(ShipCommand.ACCELERATE, null, 0);
        }
        steerNose(ship, (float) Math.toDegrees(Math.atan2(port, alignment)));
    }

    /** Keep acquiring the mark through a phase pass, even when the mark has a PD drone. */
    void face(ShipAPI ship) {
        if (gap < 1650f) {
            int paid = Moci_FluxShuntOnFireEffect.tier(ship.getCurrFlux());
            int tier = Moci_ExcelsiorMomentum.firingTier(ship, paid);
            // Lead the two narrow hardpoints together, then let each barrel refine its own aim.
            float turn = leadAngle(distance, alignment, port, side, closing, 1125f + 108f * tier);
            steerNose(ship, turn);
        }
    }

    private static void steerNose(ShipAPI ship, float turn) {
        float w = ship.getAngularVelocity();
        float stopping = .5f * w * Math.abs(w) / Math.max(1f, ship.getTurnDeceleration());
        if (Math.abs(turn) > 4.5f && (turn * w < 0f || Math.abs(turn) > Math.abs(stopping) + 2.5f)) {
            boolean left = Math.abs(turn) > 170f && Math.abs(w) > 10f ? w > 0f : turn > 0f;
            ship.blockCommandForOneFrame(left ? ShipCommand.TURN_RIGHT : ShipCommand.TURN_LEFT);
            ship.giveCommand(left ? ShipCommand.TURN_LEFT : ShipCommand.TURN_RIGHT, null, 0);
        }
    }

    private static void strafe(ShipAPI ship, boolean left) {
        ship.blockCommandForOneFrame(left ? ShipCommand.STRAFE_RIGHT : ShipCommand.STRAFE_LEFT);
        ship.giveCommand(left ? ShipCommand.STRAFE_LEFT : ShipCommand.STRAFE_RIGHT, null, 0);
    }
}
