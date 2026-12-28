package data.scripts.weapons.mech.vaisaga;

import java.util.Arrays;

/** Verify clip membership and release ticks even if an advance skips the actual release frame. */
public final class VaisagaMoveRegression {
    public static void main(String[] args) {
        boolean[] painted = new boolean[Moci_VaisagaMove.POSES];
        int[][] releases = {{7}, {16, 19}, {32}, {42}};
        for (Moci_VaisagaMove move : Moci_VaisagaMove.values()) {
            if (move != Moci_VaisagaMove.of(move.id)) throw new AssertionError(move.id);
            if (move.poses[0] != 0 || move.poses[move.poses.length - 1] != 0) throw new AssertionError("Idle endpoints");
            for (int pose : move.poses) painted[pose] = true;
            for (float dt : new float[]{1f/240, 1f/60, 1f/20, .13f, .41f, 2f}) {
                int last = -1, count = 0;
                int[] actual = new int[releases[move.ordinal()].length];
                for (float t = dt; last < move.poses.length - 1; t += dt) {
                    int next = Math.min(move.tick(t), move.poses.length - 1);
                    while (last < next) if (move.fires(++last)) actual[count++] = move.poses[last];
                }
                if (!Arrays.equals(actual, releases[move.ordinal()])) throw new AssertionError(move + " dt=" + dt);
            }
        }
        for (int i=0; i<painted.length; i++) if (!painted[i]) throw new AssertionError("Missing pose " + i);
        if (Moci_VaisagaMove.of("Moci_Vaisaga_claw_round") != null) throw new AssertionError("Recursive attack");
        System.out.println("Vaisaga moves: all 45 poses, 4 routes and release timing passed");
    }
}
