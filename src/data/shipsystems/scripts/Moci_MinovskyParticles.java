package data.shipsystems.scripts;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.Random;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE1;
import static org.lwjgl.opengl.GL13.glMultiTexCoord3f;

/** 启动喷射使用原生粒子，维持阶段只传递局部坐标、随机种子和战斗时间。 */
final class Moci_MinovskyParticles {
    private static final float TAU = (float) (Math.PI * 2);
    private static final Color[] DUST = {
            new Color(240, 255, 100), new Color(100, 255, 100), new Color(100, 255, 201)
    };
    private static final Color FLASH = new Color(218, 255, 228, 195);
    private static final Color VAPOR = new Color(91, 237, 174, 92);
    private static final float RANGE = Moci_MissileJammerSystemScript.RANGE;
    private final Random random = new Random();
    private final float seedX = random.nextFloat();
    private final float seedY = random.nextFloat();
    private float age;

    void burst(CombatEngineAPI engine, ShipAPI ship) {
        Vector2f origin = ship.getLocation(), velocity = ship.getVelocity();
        float radius = ship.getCollisionRadius();
        engine.addHitParticle(origin, velocity, radius * 2.6f, 1f, .16f, FLASH);
        float phase = random.nextFloat() * TAU;
        // 从舰体内缘同时喷出。雾团扩散得慢，细亮的粒子束先冲过雾头。
        final int jets = 24;
        for (int i = 0; i < jets; i++) {
            float angle = phase + (i + random.nextFloat() * .42f) * (TAU / jets);
            float x = (float) Math.cos(angle), y = (float) Math.sin(angle);
            float speed = 1050f + random.nextFloat() * 850f;
            Vector2f start = offset(origin, x, y, radius * .42f);
            engine.addNebulaParticle(start, offset(velocity, x, y, speed * .48f),
                    radius * .46f, 2.8f, .04f, .13f, .74f, VAPOR);
            for (int j = 0; j < 12; j++) {
                float spread = (random.nextFloat() - .5f) * .16f;
                float v = speed * (.36f + random.nextFloat() * .84f);
                Vector2f motion = offset(velocity, x - spread * y, y + spread * x, v);
                engine.addSmoothParticle(start, motion, 12f + random.nextFloat() * 27f,
                        1.45f, .28f + random.nextFloat() * .45f, j < 3 ? FLASH : DUST[random.nextInt(DUST.length)]);
            }
        }
    }

    void advance(float amount) {
        age += amount;
    }

    // 整片雾共用一个作用域，局部坐标跟随舰体平移，方向始终沿战场横轴。
    void draw(ShipAPI ship, float alpha) {
        Vector2f center = ship.getLocation();
        glColor4f(1f, 1f, 1f, alpha);
        glMultiTexCoord3f(GL_TEXTURE1, seedX, seedY, age);
        glTexCoord2f(-1f, -1f);
        glVertex2f(center.x - RANGE, center.y - RANGE);
        glTexCoord2f(1f, -1f);
        glVertex2f(center.x + RANGE, center.y - RANGE);
        glTexCoord2f(1f, 1f);
        glVertex2f(center.x + RANGE, center.y + RANGE);
        glTexCoord2f(-1f, 1f);
        glVertex2f(center.x - RANGE, center.y + RANGE);
    }

    private static Vector2f offset(Vector2f base, float x, float y, float distance) {
        return new Vector2f(base.x + x * distance, base.y + y * distance);
    }
}
