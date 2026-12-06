package data.scripts.weapons.units;

import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;

/** A short wing impulse on top of native thrust. Ordinary steering stays with the ship engine. */
final class Moci_NZ666ThrustBurst {
    private static final String ID = "moci.nz666.thrustBurst";
    private static final float LAUNCH_TIME = .22f, BRAKE_TIME = .18f, COAST_TIME = 2.6f;
    private static final String WING_TURN = "moci.nz666.wingTurn";
    private static final float STRAIGHT_SPEED = 300f, TURN_SPEED = 180f;
    private final Vector2f axis = new Vector2f();
    private float elapsed, duration, deltaV, speedAllowance, hold;
    private float releaseTime = 1f;
    private boolean braking, pendingReverse, hadBrake;
    private int lastForward, lastStrafe;
    private float previousFacing;

    boolean ignited;
    boolean active() { return duration > 0f && elapsed < duration; }
    float exhaustAngle() {
        return (float)Math.toDegrees(Math.atan2(-axis.y, -axis.x));
    }

    void advance(ShipAPI ship, float dt, int forward, int strafe, boolean brake, float wingFraction) {
        MutableStat speed = ship.getMutableStats().getMaxSpeed();
        speed.unmodify(ID);
        MutableStat turnRate = ship.getMutableStats().getMaxTurnRate();
        MutableStat turnAccel = ship.getMutableStats().getTurnAcceleration();
        turnRate.unmodify(WING_TURN);
        turnAccel.unmodify(WING_TURN);
        ignited = false;
        if (wingFraction <= 0f) {
            duration = speedAllowance = hold = 0f;
            pendingReverse = hadBrake = false;
            lastForward = lastStrafe = 0;
            releaseTime = 1f;
            return;
        }

        turnRate.modifyFlat(WING_TURN,80f*wingFraction);
        turnAccel.modifyFlat(WING_TURN,260f*wingFraction);
        Vector2f v = ship.getVelocity();
        float facing = ship.getFacing();
        // Use actual yaw: mouse steering, A/D and AI orders follow the same continuous curve.
        float yaw = Math.min(1f, Math.abs(ship.getAngularVelocity()) / Math.max(1f, ship.getMaxTurnRate()));
        float turnLoad = yaw*yaw*(3f-2f*yaw);
        float flightLimit = (STRAIGHT_SPEED + (TURN_SPEED-STRAIGHT_SPEED)*turnLoad)*wingFraction;
        if (forward != 0 && forward == lastForward && !braking && strafe == 0 && lastStrafe == 0) {
            // Rotate the longitudinal component carried by the four wings. External side-slip is retained.
            float maxStep = ship.getMaxTurnRate()*dt;
            float turn = (float)Math.IEEEremainder(facing-previousFacing,360f);
            turn = Math.max(-maxStep,Math.min(maxStep,turn))*wingFraction;
            double now = Math.toRadians(facing), old = Math.toRadians(facing-turn);
            float oldX = (float)Math.cos(old), oldY = (float)Math.sin(old);
            float axial = (v.x*oldX+v.y*oldY)*forward;
            if (axial > 0f) v.translate(((float)Math.cos(now)-oldX)*axial*forward,
                    ((float)Math.sin(now)-oldY)*axial*forward);
            if (active()) axis.set((float)Math.cos(now)*forward,(float)Math.sin(now)*forward);
        }
        previousFacing = facing;
        boolean moving = forward != 0 || strafe != 0;
        double angle = Math.toRadians(ship.getFacing()) + Math.atan2(strafe, forward);
        float x = (float)Math.cos(angle), y = (float)Math.sin(angle);
        float along = v.x * x + v.y * y;
        float launchSpeed = forward == 0 ? Math.min(flightLimit,275f*wingFraction) : flightLimit;
        boolean reversed = lastForward * forward < 0 || lastStrafe * strafe < 0;
        boolean start = moving && (releaseTime >= .12f || reversed);
        boolean stop = brake && !moving;
        if ((stop && !hadBrake || start && along < -45f) && v.lengthSquared() > 36f * 36f) {
            float magnitude = v.length();
            begin(-v.x / magnitude, -v.y / magnitude, magnitude * wingFraction, BRAKE_TIME, true);
            pendingReverse = !stop;
            speedAllowance = hold = 0f;
        } else if (moving && (pendingReverse && !active() || start && !pendingReverse)
                && along < launchSpeed * .55f) {
            begin(x, y, launchSpeed - Math.max(0f, along), LAUNCH_TIME, false);
            pendingReverse = false;
            hold = .95f;
            speedAllowance = Math.max(speedAllowance, launchSpeed);
        }
        if (!moving) pendingReverse = false;
        hadBrake = stop;
        releaseTime = moving ? 0f : Math.min(1f, releaseTime + dt);
        lastForward = forward;
        lastStrafe = strafe;

        if (active()) {
            float before = 1f - elapsed / duration;
            elapsed = Math.min(elapsed + dt, duration);
            float after = 1f - elapsed / duration;
            float step = deltaV * (before * before * before - after * after * after);
            if (braking) step = Math.min(step, Math.max(0f, -(v.x * axis.x + v.y * axis.y)));
            v.translate(axis.x * step, axis.y * step);
            if (!braking) speedAllowance = Math.max(speedAllowance, v.length());
        }

        float cruise = speed.getModifiedValue();
        if (moving && !braking && cruise > 0f) {
            // Let native acceleration rebuild speed as the pilot straightens out, including after a burst.
            speedAllowance = flightLimit;
            hold = .95f;
            speed.modifyMult(ID, flightLimit / cruise);
            float magnitude = v.length();
            if (magnitude > flightLimit) v.scale(flightLimit / magnitude);
            return;
        }
        speedAllowance = Math.min(speedAllowance,flightLimit);
        float decayTime = Math.max(0f, dt - hold);
        hold = Math.max(0f, hold - dt);
        if (speedAllowance > cruise + .5f && cruise > 0f) {
            speedAllowance = cruise + (speedAllowance - cruise) * (float)Math.exp(-decayTime / COAST_TIME);
            speed.modifyMult(ID, speedAllowance / cruise);
        } else {
            speedAllowance = 0f;
        }
    }

    private void begin(float x, float y, float amount, float time, boolean stop) {
        axis.set(x, y);
        deltaV = amount;
        elapsed = 0f;
        duration = time;
        braking = stop;
        ignited = true;
    }
}
