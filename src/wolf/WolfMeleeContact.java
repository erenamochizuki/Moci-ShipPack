package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import java.awt.Color;
import com.fs.starfarer.api.combat.DamageType;
import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.RippleDistortion;
import org.dark.shaders.util.ShaderLib;
import org.moci.filmshield.api.FilmShield;
import org.lwjgl.util.vector.Vector2f;

final class WolfMeleeContact {
    private static final String LAST_RIPPLE = "moci.wolf.lastMeleeRipple";
    private static final Color BLUE = new Color(99, 201, 255);
    private static final Color WHITE = new Color(229, 251, 255);

    enum Kind {
        CLAW(1f), HAFT(1.35f), HEAD(1.95f);

        final float reach;
        Kind(float reach) { this.reach = reach; }
    }

    static boolean visibleShieldContact(ShipAPI target, boolean nativeContact) {
        var film = FilmShield.visual(target);
        if (film != null) return film.isActive();
        ShieldAPI shield = target.getShield();
        return nativeContact && shield != null && shield.isOn() && !shield.isSkipRendering()
                && !WolfShieldRip.film(target);
    }

    static void flash(CombatEngineAPI engine, Vector2f at, Vector2f velocity, float strength, float scale) {
        engine.addSmoothParticle(at, velocity, (12f + 18f * strength) * scale, .64f + .28f * strength, .14f, BLUE);
        engine.addHitParticle(at, velocity, (3.6f + 4.5f * strength) * scale, .98f, .085f, WHITE);
    }

    static void hit(CombatEngineAPI engine, ShipAPI target, Vector2f point, float power, boolean blocked, Kind kind) {
        hit(engine, target, point, power, blocked, kind, DamageType.ENERGY);
    }

    static void hit(CombatEngineAPI engine, ShipAPI target, Vector2f point, float power, boolean blocked,
                    Kind kind, DamageType type) {
        if (power <= 0f || point == null) return;
        float strength = power / (power + 90f);
        flash(engine, point, target.getVelocity(), strength, kind == Kind.HEAD ? 1.33f : 1f);
        if (!blocked || !Global.getSettings().getModManager().isModEnabled("shaderLib")) return;

        // Use shield-weighted strike power for the visual threshold, independently of damage resolution.
        float load = power * WolfImpactResponse.MELEE_DAMAGE_MULT * type.getShieldMult();
        if (load < 75f) return;
        float now = engine.getTotalElapsedTime(false);
        Object previous = target.getCustomData().get(LAST_RIPPLE);
        if (kind == Kind.CLAW && previous instanceof Float last && now - last < .095f) return;
        if (ShieldRipple.add(target, point, load, kind)) target.setCustomData(LAST_RIPPLE, now);
    }

    private static final Color STEEL = new Color(255, 174, 70);
    private static final Color HOT = new Color(255, 244, 195);

    // 光痕跟随盾弧和剑身的交点，只在剑锋压入期间持续。
    static void swordPressure(CombatEngineAPI engine, ShipAPI target, Vector2f edge, Vector2f tip, float load) {
        ShieldAPI field = target.getShield();
        if (field == null || !field.isOn() || field.isSkipRendering() || field.getActiveArc() <= .1f) return;
        Vector2f center = field.getLocation();
        float dx = tip.x - center.x, dy = tip.y - center.y;
        if (dx * dx + dy * dy >= field.getRadius() * field.getRadius()) return;
        Vector2f at = Misc.intersectSegmentAndCircle(edge, tip, center, field.getRadius());
        if (at == null || !field.isWithinArc(at)) return;
        Vector2f drift = target.getVelocity();
        engine.addHitParticle(at, drift, 12f + 12f * load, .78f * load, .038f, WHITE);
        engine.addSmoothParticle(at, drift, 32f + 22f * load, .46f * load, .048f, BLUE);
    }

    // 仅在剑锋实际接触时发射原生粒子。护盾沿切线散射，装甲火花沿挥剑方向迸出。
    static void sword(CombatEngineAPI engine, ShipAPI target, Vector2f point,
                      Vector2f swing, float power, boolean shield) {
        float weight = Math.min(1f, power * .04f);
        Vector2f center = shield && target.getShield() != null
                ? target.getShield().getLocation() : target.getLocation();
        float nx = point.x - center.x, ny = point.y - center.y;
        float inv = 1f / Math.max(.01f, (float)Math.hypot(nx, ny));
        nx *= inv;
        ny *= inv;
        Vector2f drift = target.getVelocity();
        float side = Math.copySign(1f, nx * swing.y - ny * swing.x);
        float x = shield ? -side * ny : swing.x + .8f * nx;
        float y = shield ? side * nx : swing.y + .8f * ny;
        float angle = (float)Math.toDegrees(Math.atan2(y, x));
        Color hot = shield ? WHITE : HOT;
        Color trail = shield ? BLUE : STEEL;
        engine.addHitParticle(point, drift, shield ? 16f + weight * 16f : 24f + weight * 36f, 1f, shield ? .055f : .09f, hot);
        engine.addSmoothParticle(point, drift, shield ? 34f + weight * 30f : 53f + weight * 52f, .82f, shield ? .09f : .15f, trail);
        int count = 8 + Math.round(13f * weight);
        if (!shield) engine.spawnDebrisSmall(point, drift, 2 + Math.round(3f * weight), angle, 58f, 22f, 34f, 160f);
        var random = com.fs.starfarer.api.util.Misc.random;
        for (int i = 0; i < count; i++) {
            float spread = (random.nextFloat() - .5f) * (shield ? 40f : 84f);
            float speed = (105f + random.nextFloat() * 280f) * (.72f + .48f * weight);
            Vector2f v = WolfGrip.rotate(speed, 0f, angle + spread + (i % 4 == 0 ? 180f : 0f));
            v.translate(drift.x, drift.y);
            engine.addSmoothParticle(point, v, 2f + random.nextFloat() * 3.2f,
                    1f, .10f + random.nextFloat() * .17f, i % 3 == 0 ? hot : trail);
        }
    }

    private static final class ShieldRipple {
        static boolean add(ShipAPI target, Vector2f point, float load, Kind kind) {
            var shader = ShaderLib.getShaderAPI(DistortionShader.class);
            if (shader == null || !shader.isEnabled()) return false;
            var film = FilmShield.visual(target);
            Vector2f center = film == null ? target.getShield().getLocation() : target.getLocation();
            float radius = film == null ? target.getShield().getRadius() : target.getCollisionRadius();
            float dx = point.x - center.x, dy = point.y - center.y;
            if (dx*dx + dy*dy < .01f) return false;

            // FilmShieldController.createHitRipple: two complementary GraphicsLib arcs.
            float size = 8f * (float)Math.cbrt(load) * kind.reach;
            float seconds = .1f * (float)Math.sqrt(Math.sqrt(load));
            float arc = 90f - 14.54136f * Math.min(size / Math.max(1f, radius), 1f);
            float normal = (float)Math.toDegrees(Math.atan2(dy, dx));
            float start = (normal - arc + 360f) % 360f;
            float end = (normal + arc + 360f) % 360f;
            arc(point, target.getVelocity(), size, seconds, start, end, .2f);
            arc(point, target.getVelocity(), size, seconds, end, start, .05f);
            return true;
        }

        private static void arc(Vector2f point, Vector2f velocity, float size, float seconds,
                                float start, float end, float intensity) {
            RippleDistortion ripple = new RippleDistortion(point, velocity);
            ripple.setSize(size);
            ripple.setIntensity(size * intensity);
            ripple.setFrameRate(RippleDistortion.FRAMES / seconds);
            ripple.fadeInSize(seconds * 1.2f);
            ripple.fadeOutIntensity(seconds);
            ripple.setSize(size * .2f);
            ripple.setArc(start, end);
            DistortionShader.addDistortion(ripple);
        }
    }
}
