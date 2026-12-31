package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.WeaponAPI;

/** The weapon is the loop identity so a second mount has its own source and fade. */
final class SaberAudio {
    private static final float IGNITION = .095f;

    private SaberAudio() {}

    static void playLoop(WeaponAPI mount, float level) {
        if (mount != null && level > 0f) {
            Global.getSoundPlayer().playLoop("moci_wpn_beam_sabre", mount, 1f, level,
                    mount.getLocation(), mount.getShip().getVelocity());
        }
    }

    // As on the NZ-666, fade in just before contact and out through 65% of the recovery.
    static float singleLevel(float t, float start, float end, float duration) {
        float u = t < end ? 1f - (start - t) * (1f / IGNITION)
                : 1f - (t - end) / (.65f * (duration - end));
        if (u <= 0f) return 0f;
        if (u >= 1f) return 1f;
        return u * u * u * (10f + u * (-15f + 6f * u));
    }
}
