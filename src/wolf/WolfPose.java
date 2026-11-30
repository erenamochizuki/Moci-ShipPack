package wolf;

import static wolf.WolfCombat.Style;

final class WolfPose {
    private final int maceCount;
    private Style shown = Style.IDLE;
    private int frame;
    private boolean closing;
    private float elapsed;
    private float cannonHandMs = -1f;
    WolfPose(int maceCount) { this.maceCount = maceCount; }
    private int last() {
        switch (shown) {
            case CLAW: return closing ? 18 : 15;
            case CANNON: return 3;
            case MACE: return 0;
            default: return 0;
        }
    }
    boolean ready(Style wanted) { return shown == wanted && !closing && frame == last(); }
    boolean usesHandRig() { return shown != Style.MACE; }
    String bodyKey() {
        if (shown == Style.CANNON) return "gun" + frame;
        return usesHandRig() ? "wrist" : key();
    }
    void cannonGesture() {
        if (ready(Style.CANNON) && cannonHandMs < 0f) cannonHandMs = 0f;
    }
    boolean closingHand() {
        return shown == Style.CANNON ? cannonHandMs >= 430f : shown == Style.CLAW && closing;
    }
    float handTimeMs() {
        if (shown == Style.CANNON && cannonHandMs >= 0f) {
            return closingHand() ? cannonHandMs-430f : Math.min(300f, cannonHandMs);
        }
        if (shown != Style.CLAW) return 0f;
        return frame * 20f + (frame < last() ? elapsed * 1000f : 0f);
    }
    String key() {
        switch (shown) {
            case CLAW: return (closing ? "claw_close" : "claw_open") + frame;
            case CANNON: return "cannon" + frame;
            case MACE: return "mace" + frame;
            default: return "claw_open0";
        }
    }
    void advance(float seconds, Style wanted) {
        if (cannonHandMs >= 0f) {
            cannonHandMs += seconds * 1000f;
            if (cannonHandMs >= 790f) cannonHandMs = -1f;
        }
        if (wanted == Style.MACE || shown == Style.MACE && wanted != shown) {
            shown=wanted; frame=0; closing=false; elapsed=0f; cannonHandMs=-1f; return;
        }
        if (shown == Style.IDLE) {
            shown = wanted; frame = 0; elapsed = 0f; closing = false; return;
        }
        if (!closing && frame == last() && wanted != shown) {
            if (shown == Style.CANNON && cannonHandMs >= 0f) return;
            closing = true;
            if (shown == Style.CLAW) frame = 0;
            elapsed = 0f;
            return;
        }
        if (ready(wanted)) { elapsed = 0f; return; }
        float interval = shown == Style.CLAW ? .020f : shown == Style.CANNON ? .09f : .065f;
        elapsed += seconds;
        if (elapsed + .000001f < interval) return;
        elapsed = Math.min(interval, Math.max(0f, elapsed-interval));
        boolean backwards = closing && shown != Style.CLAW;
        if (closing && (backwards ? frame == 0 : frame == last())) {
            shown = Style.IDLE; closing = false; frame = 0; elapsed = 0f;
        } else {
            frame += backwards ? -1 : 1;
        }
    }
}
