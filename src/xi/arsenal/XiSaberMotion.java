package xi.arsenal;

import org.lwjgl.util.vector.Vector2f;

/** Local joint angles in degrees, positive to port. Time is ship-local seconds. */
final class XiSaberMotion {
    static final float DRAW = .52f, RETURN = .42f, END = 1.66f;
    static final float GUN_AWAY = .52f;
    static final float LINK_WINDOW = .65f;
    record Cut(float start, float end) {}
    static final Cut LEFT = new Cut(.18f, .46f);
    static final Cut RIGHT = new Cut(.53f, .81f);
    static final Cut CROSS_L = new Cut(1.01f, 1.29f);
    static final Cut CROSS_R = new Cut(1.055f, 1.335f);

    enum Move {
        IDLE(0, null), DUAL(END, null),
        OUTWARD(.56f, new Cut(.16f, .41f)),
        RETURN_CUT(.56f, new Cut(.12f, .39f)),
        THRUST(.76f, new Cut(.22f, .47f));

        final float duration;
        final Cut single;
        Move(float duration, Cut single) { this.duration = duration; this.single = single; }

        Move next() {
            return switch (this) {
                case OUTWARD -> RETURN_CUT;
                case RETURN_CUT -> THRUST;
                default -> OUTWARD;
            };
        }

        float ignition(float t) {
            if (this == IDLE) return 0f;
            return single == null ? 1f : SaberAudio.singleLevel(t, single.start, single.end, duration);
        }

        float visibleExtension(float t, float level) {
            return lerp(SaberSweep.IDLE_GLOW * (1f / XiSaberSweep.FRONT), projection(t), level);
        }

        float projection(float t) {
            // Tilt the blade toward the viewer on the draw, then extend it back into the combat plane.
            if (this != THRUST) return 1f;
            return 1f - .38f * ease(t * (1f / .22f)) * (1f - ease((t - .22f) * (1f / .16f)));
        }
    }

    record Joint(float arm, float blade, float forward) {
        Joint(float arm, float blade) { this(arm, blade, 0f); }
        Joint mix(Joint other, float t) {
            return new Joint(lerp(arm, other.arm, t), lerp(blade, other.blade, t), lerp(forward, other.forward, t));
        }
    }
    private record Key(float at, float arm, float blade, float forward) {
        Key(float at, float arm, float blade) { this(at, arm, blade, 0f); }
    }
    // Lead with the forearm. The wrist catches up through the centre line and follows through.
    private static final Key[] PORT = {
            new Key(0, 14, 36), new Key(.18f, 47, 94), new Key(.46f, -32, -64),
            new Key(.62f, -24, -43), new Key(1.01f, 43, 85), new Key(1.29f, -36, -57),
            new Key(1.38f, -34, -55), new Key(END, 14, 36)
    };
    private static final Key[] STARBOARD = {
            new Key(0, -14, -36), new Key(.24f, -18, -49), new Key(.53f, -48, -99),
            new Key(.81f, 32, 62), new Key(1.055f, -43, -85), new Key(1.335f, 36, 57),
            new Key(1.40f, 34, 55), new Key(END, -14, -36)
    };

    // Single-hand cuts are mirrored. The first opens a lane, the second closes it.
    // On the third beat bring the tip inboard to compensate for the shoulder's lateral offset.
    private static final Key[] OPEN = {
            new Key(0, 14, 36), new Key(.16f, -45, -66, -7),
            new Key(.41f, 49, 97, 3), new Key(.445f, 51, 100, 1), new Key(.56f, 14, 36)
    };
    private static final Key[] BACK = {
            new Key(0, 14, 36), new Key(.12f, 43, 89, -6), new Key(.39f, -49, -71, 10),
            new Key(.425f, -50, -73, 8), new Key(.56f, 14, 36)
    };
    private static final Key[] POINT = {
            new Key(0, 14, 36), new Key(.16f, 38, -15, -19), new Key(.22f, 40, -19, -23),
            new Key(.38f, -21, -17, 33), new Key(.47f, -24, -14, 31),
            new Key(.60f, -9, -11, -4), new Key(.76f, 14, 36)
    };

    private XiSaberMotion() {}

    static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    static float ease(float fraction) {
        float t = Math.min(1f, Math.max(0f, fraction));
        return t * t * (3f - 2f * t);
    }

    static float extension(boolean left, float swap) {
        return ease((swap - (left ? .48f : .72f)) * (1f / .26f));
    }

    static Joint draw(boolean left, float from, float swap) {
        float fold = ease(swap * (1f / .45f));
        float unfold = ease((swap - .40f) * (1f / .6f));
        float arm = lerp(lerp(from, left ? 28f : -43f, fold), left ? 14f : -14f, unfold);
        float turn = (left ? 22f : -22f) * ease((swap - (left ? .26f : .52f)) * (1f / .42f));
        return new Joint(arm, arm + turn);
    }

    static Joint attack(boolean left, Move move, float t, float aim) {
        Key[] keys = switch (move) {
            case OUTWARD -> OPEN;
            case RETURN_CUT -> BACK;
            case THRUST -> POINT;
            case DUAL -> left ? PORT : STARBOARD;
            case IDLE -> throw new IllegalArgumentException("No attack in idle pose");
        };
        float sign = move == Move.DUAL || left ? 1f : -1f;
        float start = move == Move.DUAL ? LEFT.start : move.single.start;
        float end = move == Move.DUAL ? CROSS_R.end : move.single.end;
        for (int i = 1; i < keys.length; i++) {
            Key b = keys[i];
            if (t > b.at) continue;
            Key a = keys[i - 1];
            float phase = (t - a.at) / (b.at - a.at);
            float follow = ease(phase - .36f * phase * (1f - phase));
            float offset = aim * ease(t / start) * ease((move.duration - t) / (move.duration - end));
            float step = ease(phase);
            float advance = lerp(a.forward, b.forward, step);
            if (move == Move.OUTWARD && a.at == start) advance += 56f * step * (1f - step);
            return new Joint(sign * lerp(a.arm, b.arm, step) + .45f * offset,
                    sign * lerp(a.blade, b.blade, follow) + offset,
                    advance);
        }
        return draw(left, 0, 1);
    }

    /** Lower the rifle clear of the short return blade. Keep the off-hand shield facing the enemy. */
    static Joint reserve(boolean port, float from, float drawn, Move move, float t) {
        float turn = move.single == null ? 0 : ease(t / move.single.start)
                * ease((move.duration - t) / (move.duration - move.single.end));
        float clear = move == Move.THRUST ? 28f : 21f;
        float angle = lerp(from, port ? 14f - 12f * turn : -14f - clear * turn, ease(drawn));
        return new Joint(angle, angle);
    }

    /** Forward/port axes. The wrist rotates about the cuff, never about the canvas centre.
     * 102 x 360 PNGs: wrist (53/49,144), grip (59/43,140), emitters at y=130 and 150.
     * The original rifle hand sits seven pixels higher than the split right arm.
     */
    static float lift(boolean left, float swap) {
        return left ? 0f : 7f * (1f - ease((swap - .32f) * (1f / .44f)));
    }

    static XiSaberSweep.Pose pose(boolean left, Vector2f slot, Joint joint, float swap,
                                  float x, float y, float facing) {
        float side = left ? 1f : -1f;
        Vector2f grip = new Vector2f(x, y);
        translate(grip, facing, slot.x + joint.forward, slot.y);
        translate(grip, facing + joint.arm, 36f + lift(left, swap), -2f * side);
        translate(grip, facing + joint.blade, 4f, -6f * side);
        return new XiSaberSweep.Pose(grip, facing + joint.blade);
    }

    static void translate(Vector2f at, float angle, float forward, float port) {
        double a = Math.toRadians(angle);
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        at.translate(c * forward - s * port, s * forward + c * port);
    }
}
