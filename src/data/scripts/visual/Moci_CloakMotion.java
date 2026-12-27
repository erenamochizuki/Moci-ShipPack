package data.scripts.visual;

/** A fixed-time ring of pose samples. Screen-space yaw is clockwise from the bow pointing up. */
final class Moci_CloakMotion {
    static final float TAU = (float) (2.0 * Math.PI);
    private static final int MASK = 63;
    private static final float RATE = 60f;
    private static final float STEP = 1f / RATE;

    static final class Pose {
        float yaw, wind, drive, tuck, flare, stop, recover;

        void interpolate(Pose a, Pose b, float f) {
            yaw = a.yaw + (b.yaw - a.yaw) * f;
            wind = a.wind + (b.wind - a.wind) * f;
            drive = a.drive + (b.drive - a.drive) * f;
            tuck = a.tuck + (b.tuck - a.tuck) * f;
            flare = a.flare + (b.flare - a.flare) * f;
            stop = a.stop + (b.stop - a.stop) * f;
            recover = a.recover + (b.recover - a.recover) * f;
        }
    }

    final Pose now = new Pose();
    private final Pose previous = new Pose();
    private final Pose[] history = new Pose[MASK + 1];
    private int cursor;
    private float remainder;
    private float lastX, lastY, lastDrive, brakeAge = 2f;
    private boolean initialized;
    float phase;

    Moci_CloakMotion(float phase) {
        this.phase = phase;
        for (int i = 0; i < history.length; i++) history[i] = new Pose();
    }

    static float clamp(float v) { return Math.min(1f, Math.max(0f, v)); }

    static float smooth(float v) {
        float f = clamp(v);
        return f * f * (3f - 2f * f);
    }

    void advance(float dt, float x, float y, float yaw, float forward, float right,
                 boolean braking, float gather, float flare) {
        float dx = x - lastX, dy = y - lastY;
        boolean reset = !initialized || dt > .25f || dx * dx + dy * dy > 180f * 180f;
        if (!reset && !(dt > 0f)) return;
        lastX = x;
        lastY = y;
        float drive = smooth((forward - .07f) * 1.08f);
        float wind = .97f * Math.max(-1f, Math.min(1f, right));
        float retreat = smooth(-forward * 1.6f);
        float gatherTarget = Math.max(gather, .9f * retreat);
        if (reset) {
            now.yaw = yaw;
            now.wind = wind;
            now.drive = drive;
            now.tuck = gatherTarget;
            now.flare = flare;
            now.stop = now.recover = 0f;
            for (Pose sample : history) sample.interpolate(now, now, 0f);
            remainder = 0f;
            lastDrive = drive;
            brakeAge = 2f;
            initialized = true;
            return;
        }
        previous.interpolate(now, now, 0f);
        phase = (phase + dt * (TAU * .125f)) % TAU;
        // At 359 -> 0 degrees keep following the short arc. Unwrapped yaw keeps history continuous.
        now.yaw += (float) Math.IEEEremainder(yaw - now.yaw, TAU);
        float easing = (float) -Math.expm1(-dt * 8f);
        now.wind += (wind - now.wind) * easing;
        now.drive += (drive - now.drive) * easing;
        now.tuck += (gatherTarget - now.tuck) * (float) -Math.expm1(-dt * 19f);
        now.flare = flare;
        // Trigger once per deceleration, including loss of thrust at the end of a boost.
        if (drive > lastDrive) lastDrive = drive;
        if (lastDrive > .5f && ((braking && drive < lastDrive - .03f) || lastDrive - drive > .37f)) {
            if (brakeAge > .85f) brakeAge = 0f;
            lastDrive = drive;
        }
        if (drive < .1f) lastDrive = drive;
        brakeAge += dt;
        now.stop = smooth(brakeAge * 4f) - smooth((brakeAge - .28f) * 2.6f);
        now.recover = smooth((brakeAge - .28f) * 2.9f) - smooth((brakeAge - .68f) * 1.6f);

        float inv = 1f / dt;
        remainder += dt;
        while (remainder >= STEP) {
            remainder -= STEP;
            cursor = (cursor + 1) & MASK;
            history[cursor].interpolate(previous, now, clamp(1f - remainder * inv));
        }
    }

    void sample(float delay, Pose out) {
        if (delay <= remainder) {
            out.interpolate(now, history[cursor], remainder > 0f ? delay / remainder : 0f);
            return;
        }
        float index = (delay - remainder) * RATE;
        int whole = (int) index;
        out.interpolate(history[(cursor - whole) & MASK], history[(cursor - whole - 1) & MASK], index - whole);
    }
}
