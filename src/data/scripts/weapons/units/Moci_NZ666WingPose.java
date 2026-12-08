package data.scripts.weapons.units;

final class Moci_NZ666WingPose {
    private enum Outline {
        // Frames 01-08 of the left wings, in (forward, left) pairs. Frame 00 comes from the module.
        FRONT(new float[][] {
                {28.5f, -11.5f, 87.5f, 57.5f, 39, 42.5f, 7.5f, 27.5f, -1.5f, 4.5f, 1.5f, -2.5f},
                {29.5f, -11.5f, 80.5f, 56.5f, 22.5f, 41.5f, 0.5f, 24, -2.5f, 6, 5.5f, -3.5f},
                {30, -9.5f, 72.5f, 65, 8.5f, 37, -0.5f, 27.5f, -3.5f, 5.5f, 5.5f, -3.5f},
                {44.5f, 12.5f, 60.5f, 76.5f, 4.5f, 50.5f, -8.5f, 34.5f, -4.5f, 7.5f, 7.5f, -3.5f},
                {42.5f, 18.5f, 47.5f, 83.5f, -7.5f, 44.5f, -13.5f, 30.5f, -4.5f, 4.5f, 29.5f, -2.5f},
                {33.5f, 21.5f, 30.5f, 91.5f, -7.5f, 46.5f, -17.5f, 19.5f, -3.5f, 2.5f, 11.5f, -2.5f},
                {28.5f, 28.5f, 11.5f, 96.5f, -17.5f, 43.5f, -20.5f, 17.5f, -0.5f, 1.5f, 10.5f, -0.5f},
                {19.5f, 33.5f, -11.5f, 103.5f, -26.5f, 38.5f, -22.5f, 14.5f, 1, 0.5f, 11.5f, 2}
        }),
        BACK(new float[][] {
                {26.5f, 15.5f, 22.5f, 42.5f, -6.5f, 94.5f, -21.5f, 19.5f, -5.5f, -1.5f, 6.5f, -0.5f},
                {23.5f, 17.5f, 7.5f, 48.5f, -24.5f, 89.5f, -24.5f, 11.5f, -2.5f, -4.5f, 8, -0.5f},
                {19.5f, 25.5f, 9.5f, 45.5f, -43.5f, 80.5f, -23.5f, -4.5f, -1.5f, -4.5f, 6.5f, 1.5f},
                {14.5f, 32.5f, -2.5f, 48.5f, -57.5f, 71.5f, -22.5f, -7.5f, 0.5f, -4.5f, 8.5f, 3.5f},
                {7.5f, 22.5f, -8.5f, 38.5f, -68.5f, 61.5f, -23.5f, -11.5f, 0.5f, -6.5f, 9.5f, 3.5f},
                {3.5f, 25.5f, -17.5f, 39.5f, -75.5f, 53.5f, -22.5f, -13.5f, 0.5f, -5.5f, 8.5f, 4.5f},
                {0.5f, 23.5f, -32.5f, 40.5f, -82.5f, 53.5f, -22.5f, -13.5f, 3.5f, -5.5f, 8.5f, 3.5f},
                {-5.5f, 26.5f, -38.5f, 38.5f, -86.5f, 46.5f, -43.5f, -4.5f, 2.5f, -5.5f, 6.5f, 1.5f}
        });

        private final float[][] frames;

        Outline(float[][] frames) { this.frames = frames; }
    }

    static Moci_NZ666HullPose forModule(String slotId, String hullId) {
        return switch (slotId) {
            case "WING_LF" -> bind(hullId, "left_front", Outline.FRONT, false);
            case "WING_RF" -> bind(hullId, "right_front", Outline.FRONT, true);
            case "WING_LB" -> bind(hullId, "left_back", Outline.BACK, false);
            case "WING_RB" -> bind(hullId, "right_back", Outline.BACK, true);
            default -> null;
        };
    }

    private static Moci_NZ666HullPose bind(String hullId, String part, Outline outline, boolean mirrored) {
        if (!("Moci_NZ_666_wing_" + part).equals(hullId)) return null;
        return new Moci_NZ666HullPose("graphics/ships/Mobile_Suit/NZ_666/wings/NZ_666_wing_" + part + "_0",
                outline.frames, mirrored);
    }
}
