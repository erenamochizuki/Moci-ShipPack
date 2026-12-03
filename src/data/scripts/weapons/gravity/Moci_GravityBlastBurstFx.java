package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import data.scripts.visual.Moci_BurstAtlasFx;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.concurrent.ThreadLocalRandom;

/** The short blue-white burst and sparks left by a collapsing gravity beam. */
final class Moci_GravityBlastBurstFx {
    private static final Moci_BurstAtlasFx.Style BURST = Moci_BurstAtlasFx.BLUE.withLife(0.48f);
    private static final Color ICE = new Color(154, 212, 255);

    private Moci_GravityBlastBurstFx() {}

    static void spawn(CombatEngineAPI engine, Vector2f point, float radius) {
        if (engine.isPaused() || !(radius > 0f) || !engine.getViewport().isNearViewport(point, 2.7f * radius)) return;
        FogOfWarAPI fog = engine.getFogOfWar(0);
        if (fog != null && !fog.isVisible(point)) return;

        Moci_BurstAtlasFx.spawn(engine, point, radius, BURST);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double heading = random.nextDouble(2.0 * Math.PI);
        for (int i = 0; i < 3; i++) {
            double angle = heading + i * (2.0 * Math.PI / 3.0) + random.nextDouble(-0.36, 0.36);
            float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle);
            float offset = radius * (0.55f + 0.18f * random.nextFloat());
            float speed = radius * (2.3f + 1.1f * random.nextFloat());
            Vector2f location = new Vector2f(point.x + dx * offset, point.y + dy * offset);
            Vector2f velocity = new Vector2f(dx * speed, dy * speed);
            engine.addHitParticle(location, velocity, Math.max(2f, 0.15f * radius), 0.85f,
                    0.21f + 0.12f * random.nextFloat(), ICE);
        }
    }
}
