package xi.arsenal;

/** Shared pulse/charge stance selection in native combat world units. */
public final class RifleStancePolicy {
    public static final float MAX_BRACED_SPEED = 120f;
    public static final float EXECUTION_HULL = 2000f;
    private boolean flying;

    public boolean update(float speed) {
        if (!Float.isFinite(speed) || speed < 0f) {
            throw new IllegalArgumentException("Invalid speed");
        }
        flying = speed > MAX_BRACED_SPEED;
        return flying;
    }

    public boolean flying() {
        return flying;
    }

    public static boolean weak(boolean overloaded, float hitpoints) {
        return overloaded || Float.isFinite(hitpoints) && hitpoints > 0f && hitpoints < EXECUTION_HULL;
    }
}
