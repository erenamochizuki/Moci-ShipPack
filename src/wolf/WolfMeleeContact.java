package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;

final class WolfMeleeContact {
    private static final String LAST_RIPPLE = "moci.wolf.lastMeleeRipple";
    private static final Color BLUE = new Color(99, 201, 255);
    private static final Color WHITE = new Color(229, 251, 255);

    enum Kind {
        CLAW(1f, 1f, .34f), HAFT(1.35f, 1.5f, .40f), HEAD(1.95f, 2.3f, .50f);

        final float reach, amplitude, seconds;

        Kind(float reach, float amplitude, float seconds) {
            this.reach = reach;
            this.amplitude = amplitude;
            this.seconds = seconds;
        }
    }

    static void flash(CombatEngineAPI engine, Vector2f at, Vector2f velocity, float strength, float scale) {
        engine.addSmoothParticle(at, velocity, (12f + 18f * strength) * scale, .64f + .28f * strength, .14f, BLUE);
        engine.addHitParticle(at, velocity, (3.6f + 4.5f * strength) * scale, .98f, .085f, WHITE);
    }

    static void hit(CombatEngineAPI engine, ShipAPI target, Vector2f point, float power, boolean blocked, Kind kind) {
        if (power <= 0f || point == null) return;
        float strength = power / (power + 90f);
        flash(engine, point, target.getVelocity(), strength, kind == Kind.HEAD ? 1.33f : 1f);
        ShieldAPI shield = target.getShield();
        if (!blocked || shield == null || !shield.isOn() || shield.isSkipRendering() || WolfShieldRip.film(target)) return;
        if (!Global.getSettings().getModManager().isModEnabled("shaderLib")) return;

        // A single rake can report many adjacent contacts in the same frame.
        float now = engine.getTotalElapsedTime(false);
        Object previous = target.getCustomData().get(LAST_RIPPLE);
        if (kind == Kind.CLAW && previous instanceof Float last && now - last < .095f) return;
        target.setCustomData(LAST_RIPPLE, now);
        ShieldRipple.add(target, shield, point, strength, kind);
    }

    private static final class ShieldRipple {
        static void add(ShipAPI target, ShieldAPI shield, Vector2f point, float strength, Kind kind) {
            var shader = org.dark.shaders.util.ShaderLib.getShaderAPI(org.dark.shaders.distortion.DistortionShader.class);
            if (shader == null || !shader.isEnabled()) return;
            Vector2f center = shield.getLocation();
            Vector2f normal = Vector2f.sub(point, center, null);
            if (normal.lengthSquared() < .01f) return;
            normal.normalise();
            float size = Math.min(shield.getRadius() * .68f, (39f + 27f * strength) * kind.reach);
            // With the source just inside the shield, the normal map displaces the rim
            // across its thickness as the pressure wave reaches it.
            normal.scale(shield.getRadius() - size * .31f);
            Vector2f source = Vector2f.add(center, normal, null);
            var ripple = new org.dark.shaders.distortion.RippleDistortion(source, target.getVelocity());
            ripple.setSize(size);
            ripple.setIntensity((7f + 10f * strength) * kind.amplitude);
            ripple.setFrameRate(org.dark.shaders.distortion.RippleDistortion.FRAMES / kind.seconds);
            ripple.fadeOutIntensity(kind.seconds);
            org.dark.shaders.distortion.DistortionShader.addDistortion(ripple);
        }
    }
}
