package data.scripts.weapons.units;

/** Tracks wing animation frames and the moment the exhaust reaches full ignition. */
final class Moci_NZ666PoseDrive {
    enum Mode {
        IDLE(4,4), FORWARD(8,8), REVERSE(1,1), LEFT(1,8), RIGHT(8,1);
        final int left, right;
        Mode(int left, int right) { this.left = left; this.right = right; }
        static Mode fromAxes(int longitudinal, int turn) {
            if (longitudinal > 0) return FORWARD;
            if (longitudinal < 0) return REVERSE;
            if (turn > 0) return LEFT;
            if (turn < 0) return RIGHT;
            return IDLE;
        }
    }

    int left = 4, right = 4;
    boolean powered;
    private Mode previous = Mode.IDLE;
    private float remainder;
    private final Axis leftWing = new Axis(), rightWing = new Axis();
    private float steeringTime;
    boolean steering;

    // Critically damped motion in animation-frame units, sampled at the actual game timestep.
    private static final class Axis {
        float position, velocity;

        void start(int frame) {
            position = frame;
            velocity = 0f;
        }

        void advance(int target, float dt, float rate, float decay) {
            float distance = position - target;
            float impulse = (velocity + rate * distance) * dt;
            position = target + (distance + impulse) * decay;
            velocity = (velocity - rate * impulse) * decay;
        }
    }

    void steer(Mode mode, boolean turnCommand, float dt, float response, float delay) {
        if (!steering) {
            leftWing.start(left);
            rightWing.start(right);
            steeringTime = 0f;
            remainder = 0f;
            steering = true;
        }
        if (mode != previous) steeringTime = 0f;
        previous = mode;
        float waiting = Math.min(dt, Math.max(0f, delay - steeringTime));
        if (turnCommand) steeringTime = Math.min(delay, steeringTime + dt);
        else if (steeringTime < delay) {
            // A held command bridges cursor-steering gaps, but a released tap cannot arm the wing.
            steeringTime = Math.max(0f, steeringTime - dt);
            waiting = dt;
        }

        float rate = Math.max(1f, 6.8f * response);
        if (waiting > 0f) swing(Mode.IDLE, waiting, rate);
        if (dt > waiting) swing(mode, dt - waiting, rate);
        left = Math.round(leftWing.position);
        right = Math.round(rightWing.position);
        powered = mode != Mode.IDLE && left == mode.left && right == mode.right;
        if (mode == Mode.IDLE && left == 4 && right == 4
                && Math.abs(leftWing.velocity) < .1f && Math.abs(rightWing.velocity) < .1f) steering = false;
    }

    private void swing(Mode mode, float dt, float rate) {
        float decay = (float)Math.exp(-rate * dt);
        leftWing.advance(mode.left, dt, rate, decay);
        rightWing.advance(mode.right, dt, rate, decay);
    }

    void step(Mode mode, float dt, float fps, int goalLeft, int goalRight) {
        if (steering || mode != previous) remainder = 0;
        steering = false;
        float ticks = remainder + dt*fps;
        int steps = (int)(ticks+0.00001f);
        left = toward(left, goalLeft, steps);
        right = toward(right, goalRight, steps);
        boolean ready = left == goalLeft && right == goalRight;
        remainder = ready ? 0 : Math.max(0,ticks-steps);
        powered = mode != Mode.IDLE && ready;
        previous = mode;
    }

    private static int toward(int from, int to, int steps) {
        return from + Integer.signum(to-from)*Math.min(Math.abs(to-from),steps);
    }
}
