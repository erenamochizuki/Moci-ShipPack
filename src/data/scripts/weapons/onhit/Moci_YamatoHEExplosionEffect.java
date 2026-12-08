package data.scripts.weapons.onhit;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ProximityExplosionEffect;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/** Visuals for the Yamato Type 3 shell's proximity burst. */
public class Moci_YamatoHEExplosionEffect implements ProximityExplosionEffect {
    private static final Color FLASH = new Color(255, 242, 195);
    private static final Color FIRE = new Color(255, 100, 29, 205);
    private static final Color HOT_CORE = new Color(255, 205, 105, 220);
    private static final Color SMOKE = new Color(87, 81, 79, 175);
    private static final Color EMBER = new Color(255, 166, 59, 230);

    @Override
    public void onExplosion(DamagingProjectileAPI explosion, DamagingProjectileAPI originalProjectile) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) return;

        Vector2f center = explosion.getLocation();
        Vector2f stationary = new Vector2f();
        engine.addSmoothParticle(center, stationary, 80f, 1f, 0.10f, FLASH);

        // Pair each fire lobe with slower-growing smoke so it cools in place.
        float rotation = MathUtils.getRandomNumberInRange(0f, 360f);
        for (int i = 0; i < 12; i++) {
            float angle = rotation + i * 30f + MathUtils.getRandomNumberInRange(-14f, 14f);
            Vector2f origin = MathUtils.getPointOnCircumference(center,
                    MathUtils.getRandomNumberInRange(3f, 18f), angle);
            Vector2f velocity = MathUtils.getPointOnCircumference(stationary,
                    MathUtils.getRandomNumberInRange(22f, 68f), angle);
            float size = MathUtils.getRandomNumberInRange(20f, 40f);
            engine.addNebulaSmokeParticle(origin, velocity, size, 2.0f, 0.21f, 0.26f,
                    MathUtils.getRandomNumberInRange(0.85f, 1.12f), SMOKE);
            engine.addSwirlyNebulaParticle(origin, velocity, size, 1.45f, 0.04f, 0.14f,
                    MathUtils.getRandomNumberInRange(0.32f, 0.55f), FIRE, true);
            engine.addSmoothParticle(origin, velocity, size * 0.55f, 0.85f,
                    MathUtils.getRandomNumberInRange(0.13f, 0.26f), HOT_CORE);
        }

        for (int i = 0; i < 20; i++) {
            Vector2f velocity = MathUtils.getPointOnCircumference(stationary,
                    MathUtils.getRandomNumberInRange(55f, 145f),
                    MathUtils.getRandomNumberInRange(0f, 360f));
            engine.addSmoothParticle(center, velocity, MathUtils.getRandomNumberInRange(2f, 5f),
                    0.9f, MathUtils.getRandomNumberInRange(0.45f, 0.88f), EMBER);
        }

        Global.getSoundPlayer().playSound("hit_heavy_energy", 1f, 1f, center, stationary);
    }
}
