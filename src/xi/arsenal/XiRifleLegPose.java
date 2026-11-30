package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;

/** A small visual follow-through during side-body rifle poses for the two native Xi hulls. */
final class XiRifleLegPose {
    private static final float FOLLOW = 0.30f;
    private static final float MAX_LEG_YAW = 9f;
    private static final float MIN_FORWARD_SPEED = 5f;

    static boolean supports(ShipAPI ship) {
        return XiRifleIdentity.isXi(ship);
    }

    static float yaw(ShipAPI ship, float torsoYaw) {
        var velocity = ship.getVelocity();
        double facing = Math.toRadians(ship.getFacing());
        float forwardSpeed = (float) (velocity.x * Math.cos(facing) + velocity.y * Math.sin(facing));
        return yaw(torsoYaw, ship.getEngineController().isAccelerating(), forwardSpeed);
    }

    static float yaw(float torsoYaw, boolean forwardThrust, float forwardSpeed) {
        if (forwardThrust || forwardSpeed > MIN_FORWARD_SPEED) return 0f;
        return Math.max(-MAX_LEG_YAW, Math.min(MAX_LEG_YAW, torsoYaw * FOLLOW));
    }

    private XiRifleLegPose() {}
}
