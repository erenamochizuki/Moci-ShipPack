package data.shipsystems.scripts;

import static data.shipsystems.scripts.Moci_RX104FFFlightArmorStats.*;

public final class PenelopeRollRegression {
    public static void main(String[] args) {
        int count = 0;
        for (float cruise : new float[]{220f, 390f}) {
            for (float entry : new float[]{-180f, 0f, 155f}) {
                for (float forward : new float[]{-145f, 0f, 182f, 315f}) {
                    RollMotion roll = new RollMotion(entry, forward, cruise);
                    if (Math.abs(roll.speed(0) - entry) > .001f || Math.abs(roll.speed(1) - roll.exit) > .001f
                            || roll.exit < Math.max(entry, 0f)) throw new AssertionError("Roll exit discontinuity");
                    for (int hz : new int[]{30, 60, 120, 240}) {
                        int steps = Math.round(DURATION * hz);
                        double distance = 0;
                        for (int i = 0; i < steps; i++) distance += roll.speed((i + .5f) / steps) / hz;
                        if (!(Math.abs(distance - DODGE_DISTANCE) < .2))
                            throw new AssertionError("Unexpected roll displacement at " + hz + " Hz: " + distance);
                        count++;
                    }
                }
            }
        }
        System.out.println("Penelope: " + count + " lateral profiles passed.");
    }
}
