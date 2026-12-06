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

    void step(Mode mode, float dt, float fps, int goalLeft, int goalRight) {
        if (mode != previous) remainder = 0;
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
