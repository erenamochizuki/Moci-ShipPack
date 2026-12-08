package data.scripts.weapons.onhit;

import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.OnHitEffectPlugin;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;

/**
 * 大和号主炮「脉冲镭射弹」命中特效。
 * 击盾时绘制贴合目标护盾真实曲率的多层柔边折射弧、尾段压入、瞬态白炽核闪与切向离子水花；
 * 击甲时绘制紧凑的白炽穿甲闪光与蓝白离子/暖白金属溅射。
 */
public class Moci_YamatoPulseOnHitEffect implements OnHitEffectPlugin {
    private static final String PULSE_SPEC_ID = "Moci_Yamato_maingun_shot";
    private static final String RENDERER_KEY = "MOCI_YAMATO_PULSE_IMPACT_RENDERER";

    private static final Color DEEP_GLOW = new Color(11, 42, 143, 185);
    private static final Color ELECTRIC_GLOW = new Color(30, 107, 255, 200);
    private static final Color CYAN_GLOW = new Color(78, 226, 255, 225);
    private static final Color PALE_CORE = new Color(244, 252, 255, 255);
    private static final Color ARMOR_SPARK = new Color(255, 228, 175, 235);

    @Override
    public void onHit(DamagingProjectileAPI projectile, CombatEntityAPI target, Vector2f point,
                      boolean shieldHit, ApplyDamageResultAPI damageResult, CombatEngineAPI engine) {
        if (engine == null || point == null || projectile == null) {
            return;
        }
        String specId = projectile.getProjectileSpecId();
        if (specId != null && !PULSE_SPEC_ID.equals(specId)) {
            return;
        }
        if (!engine.getViewport().isNearViewport(point, 260f)) {
            return;
        }

        Vector2f baseVel = target != null ? target.getVelocity() : new Vector2f();
        Vector2f vel = new Vector2f(baseVel.x * 0.25f, baseVel.y * 0.25f);

        // 克制的钴蓝环境余辉与首帧亮核，由原生粒子补一层柔和底晕
        engine.addSmoothParticle(point, vel, shieldHit ? 82f : 62f, 0.85f, 0.34f, DEEP_GLOW);
        engine.addSmoothParticle(point, vel, shieldHit ? 48f : 38f, 0.92f, 0.24f, ELECTRIC_GLOW);
        engine.addSmoothParticle(point, vel, shieldHit ? 26f : 22f, 1.0f, 0.11f, PALE_CORE);

        if (!shieldHit) {
            // 装甲命中额外补几颗紧凑的暖白金属火花与冰青穿甲闪点
            float backAngle = projectile.getFacing() + 180f;
            for (int i = 0; i < 6; i++) {
                float spread = (hash(i * 19.3f + point.x * 0.17f) * 2f - 1f) * 65f;
                float rad = (float) Math.toRadians(backAngle + spread);
                float spd = 95f + hash(i * 31.7f + point.y * 0.13f) * 165f;
                Vector2f sv = new Vector2f(baseVel.x + (float) Math.cos(rad) * spd,
                        baseVel.y + (float) Math.sin(rad) * spd);
                engine.addHitParticle(point, sv, 3.2f + hash(i * 7.1f) * 3.5f, 0.95f,
                        0.16f + hash(i * 11.9f) * 0.14f, (i & 1) == 0 ? ARMOR_SPARK : CYAN_GLOW);
            }
        }

        PulseImpactRenderer.ensure(engine).addImpact(projectile, target, point, shieldHit);
    }

    private static float hash(float seed) {
        double v = Math.sin(seed * 78.237 + 1.39) * 43758.5453;
        return (float) (v - Math.floor(v));
    }

    /**
     * 共享分层渲染器：每个 CombatEngine 惰性安装一次，用 OpenGL 叠加混合绘制贴盾折射弧与切向离子流线。
     */
    private static final class PulseImpactRenderer extends BaseCombatLayeredRenderingPlugin {
        private static final int MAX_IMPACTS = 48;
        private static final int ARC_STEPS = 18;
        private static final int SPARK_COUNT = 18;

        private static final float TOTAL_LIFE = 0.35f;
        private static final float FEED_LIFE = 0.075f;
        private static final float ARC_LIFE = 0.26f;
        private static final float SPARK_LIFE_MAX = 0.30f;
        private static final float FLASH_LIFE = 0.15f;
        private static final float CORE_LIFE = 0.11f;

        private static final float INV_FEED_LIFE = 1f / FEED_LIFE;
        private static final float INV_ARC_LIFE = 1f / ARC_LIFE;
        private static final float INV_FLASH_LIFE = 1f / FLASH_LIFE;
        private static final float INV_CORE_LIFE = 1f / CORE_LIFE;
        private static final float INV_ARC_STEPS = 1f / ARC_STEPS;

        // 四层能量色阶 (0..1)
        private static final float ELEC_R = 30f / 255f, ELEC_G = 107f / 255f, ELEC_B = 1f;
        private static final float CYAN_R = 78f / 255f, CYAN_G = 226f / 255f, CYAN_B = 1f;
        private static final float PALE_R = 244f / 255f, PALE_G = 252f / 255f, PALE_B = 1f;

        private static final class Impact {
            float age;
            boolean shieldHit;
            ShipAPI targetShip;
            float x, y;
            float vx, vy;
            float dirX, dirY;
            float nx, ny;
            float tx, ty;
            float shieldRadius;
            float hitTheta;
            float tailLength;
            float speed;
            float seed;
        }

        private final CombatEngineAPI engine;
        private final List<Impact> impacts = new ArrayList<>();
        private final Vector2f probe = new Vector2f();

        private PulseImpactRenderer(CombatEngineAPI engine) {
            this.engine = engine;
        }

        static PulseImpactRenderer ensure(CombatEngineAPI engine) {
            Object existing = engine.getCustomData().get(RENDERER_KEY);
            if (existing instanceof PulseImpactRenderer renderer && renderer.engine == engine) {
                return renderer;
            }
            PulseImpactRenderer created = new PulseImpactRenderer(engine);
            engine.getCustomData().put(RENDERER_KEY, created);
            engine.addLayeredRenderingPlugin(created);
            return created;
        }

        void addImpact(DamagingProjectileAPI projectile, CombatEntityAPI target, Vector2f point, boolean shieldHit) {
            if (impacts.size() >= MAX_IMPACTS) {
                impacts.remove(0);
            }
            Impact imp = new Impact();
            imp.age = 0f;
            imp.shieldHit = shieldHit;
            imp.x = point.x;
            imp.y = point.y;
            if (target != null) {
                imp.vx = target.getVelocity().x;
                imp.vy = target.getVelocity().y;
            }

            double rad = Math.toRadians(projectile.getFacing());
            imp.dirX = (float) Math.cos(rad);
            imp.dirY = (float) Math.sin(rad);
            imp.speed = Math.max(900f, projectile.getMoveSpeed());
            imp.tailLength = 105f;
            imp.seed = point.x * 0.37f + point.y * 0.61f + projectile.getFacing() * 1.13f;

            boolean boundShield = false;
            if (shieldHit && target instanceof ShipAPI ship) {
                ShieldAPI shield = ship.getShield();
                if (shield != null && shield.getRadius() > 10f) {
                    Vector2f sc = shield.getLocation();
                    float dx = point.x - sc.x;
                    float dy = point.y - sc.y;
                    float distSq = dx * dx + dy * dy;
                    if (distSq > 1f) {
                        float invD = 1f / (float) Math.sqrt(distSq);
                        imp.nx = dx * invD;
                        imp.ny = dy * invD;
                        imp.tx = -imp.ny;
                        imp.ty = imp.nx;
                        imp.targetShip = ship;
                        imp.shieldRadius = shield.getRadius();
                        imp.hitTheta = (float) Math.atan2(dy, dx);
                        boundShield = true;
                    }
                }
            }
            if (!boundShield) {
                imp.nx = -imp.dirX;
                imp.ny = -imp.dirY;
                imp.tx = -imp.ny;
                imp.ty = imp.nx;
                imp.shieldRadius = 85f;
                imp.hitTheta = (float) Math.atan2(imp.ny, imp.nx);
            }

            impacts.add(imp);
        }

        @Override
        public float getRenderRadius() {
            return Float.MAX_VALUE;
        }

        @Override
        public EnumSet<CombatEngineLayers> getActiveLayers() {
            return EnumSet.of(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
        }

        @Override
        public void advance(float amount) {
            if (engine.isPaused() || impacts.isEmpty()) {
                return;
            }
            Iterator<Impact> it = impacts.iterator();
            while (it.hasNext()) {
                Impact imp = it.next();
                imp.age += amount;
                if (imp.age >= TOTAL_LIFE) {
                    it.remove();
                    continue;
                }
                if (imp.targetShip != null && imp.targetShip.isAlive() && imp.targetShip.getShield() != null) {
                    Vector2f sc = imp.targetShip.getShield().getLocation();
                    float r = imp.targetShip.getShield().getRadius();
                    if (r > 10f) {
                        imp.shieldRadius = r;
                        imp.x = sc.x + (float) Math.cos(imp.hitTheta) * r;
                        imp.y = sc.y + (float) Math.sin(imp.hitTheta) * r;
                    }
                } else {
                    imp.x += imp.vx * amount * 0.25f;
                    imp.y += imp.vy * amount * 0.25f;
                }
            }
        }

        @Override
        public void render(CombatEngineLayers layer, ViewportAPI viewport) {
            if (impacts.isEmpty() || viewport == null) {
                return;
            }
            float viewAlpha = clamp(viewport.getAlphaMult(), 0f, 1f);
            if (viewAlpha <= 0.002f) {
                return;
            }

            int prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
            try {
                GL20.glUseProgram(0);
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);

                for (int i = 0, n = impacts.size(); i < n; i++) {
                    Impact imp = impacts.get(i);
                    probe.set(imp.x, imp.y);
                    float cullRadius = imp.shieldHit ? imp.shieldRadius + 140f : 160f;
                    if (!viewport.isNearViewport(probe, cullRadius)) {
                        continue;
                    }
                    renderImpact(imp, viewAlpha);
                }
            } finally {
                GL11.glPopAttrib();
                GL20.glUseProgram(prevProgram);
            }
        }

        private static void renderImpact(Impact imp, float viewAlpha) {
            float t = imp.age;

            // 1. 尾段追尾压入 (0..0.075s)：弹体尾部继续向击点高速收束湮灭
            if (t < FEED_LIFE) {
                float u = t * INV_FEED_LIFE;
                float rem = imp.tailLength * (1f - u);
                if (rem > 4f) {
                    float fade = (1f - u * u) * viewAlpha;
                    float tailX = imp.x - imp.dirX * rem;
                    float tailY = imp.y - imp.dirY * rem;
                    drawBlade(tailX, tailY, imp.x, imp.y, imp.dirX, imp.dirY, 5.2f, ELEC_R, ELEC_G, ELEC_B, 0.72f * fade);
                    drawBlade(tailX, tailY, imp.x, imp.y, imp.dirX, imp.dirY, 3.0f, CYAN_R, CYAN_G, CYAN_B, 0.90f * fade);
                    drawBlade(tailX, tailY, imp.x, imp.y, imp.dirX, imp.dirY, 1.4f, PALE_R, PALE_G, PALE_B, 0.95f * fade);
                }
            }

            // 2. 贴盾切向折射弧 (0..0.26s)：严格贴合目标护盾圆弧，三层柔边三角带
            if (imp.shieldHit && t < ARC_LIFE) {
                renderShieldArc(imp, t, viewAlpha);
            }

            // 3. 切向高速离子飞溅流线 (0..0.30s)
            if (t < SPARK_LIFE_MAX) {
                renderIonSplash(imp, t, viewAlpha);
            }

            // 4. 瞬态压亮核 + 横向过曝星芒 (0..0.15s)
            if (t < FLASH_LIFE) {
                float u = t * INV_FLASH_LIFE;
                float f = (1f - u * u);
                f = f * (float) Math.sqrt(Math.max(0f, f)) * viewAlpha;
                float tangLen = (imp.shieldHit ? 26f + 16f * u : 18f + 10f * u);
                float normLen = (imp.shieldHit ? 9.5f - 2.4f * u : 10f - 2f * u);
                drawSoftDiamond(imp.x, imp.y, imp.tx, imp.ty, imp.nx, imp.ny, tangLen, normLen,
                        ELEC_R, ELEC_G, ELEC_B, 0.80f * f);
                drawSoftDiamond(imp.x, imp.y, imp.tx, imp.ty, imp.nx, imp.ny, tangLen * 0.72f, normLen * 0.65f,
                        CYAN_R, CYAN_G, CYAN_B, 0.90f * f);

                if (t < CORE_LIFE) {
                    float cu = t * INV_CORE_LIFE;
                    float cf = (1f - cu);
                    cf = cf * cf * viewAlpha;
                    drawSoftDiamond(imp.x, imp.y, imp.tx, imp.ty, imp.nx, imp.ny,
                            imp.shieldHit ? 11f : 9f, imp.shieldHit ? 4.2f : 5.5f,
                            PALE_R, PALE_G, PALE_B, cf);
                    // 极细横向过曝星芒 (Anamorphic Flare)
                    float flareLen = (imp.shieldHit ? 34f : 26f) * (1f - cu * 0.45f) + 4f;
                    drawSoftDiamond(imp.x, imp.y, imp.tx, imp.ty, imp.nx, imp.ny,
                            flareLen, 1.35f, PALE_R, PALE_G, PALE_B, 0.92f * cf);
                }
            }
        }

        private static void renderShieldArc(Impact imp, float t, float viewAlpha) {
            float u = t * INV_ARC_LIFE;
            float invU = 1f - u;
            // 张角随护盾半径做自适应：大盾不至于过长，小盾不至于包一圈
            float maxArcLen = 108f;
            float maxAngle = Math.min(0.88f, maxArcLen / Math.max(45f, imp.shieldRadius));
            float reach = 0.06f + maxAngle * (1f - invU * invU * (float) Math.sqrt(Math.max(0f, invU)));
            float fade = (1f - u * u) * viewAlpha;
            if (fade <= 0.003f) {
                return;
            }

            float cx = imp.x - (float) Math.cos(imp.hitTheta) * imp.shieldRadius;
            float cy = imp.y - (float) Math.sin(imp.hitTheta) * imp.shieldRadius;
            float r = imp.shieldRadius;

            float wElec = 13.5f - 4.0f * u;
            float wCyan = 6.2f - 1.8f * u;
            float wPale = 2.0f - 0.5f * u;

            drawArcBand(cx, cy, r, imp.hitTheta, reach, wElec, ELEC_R, ELEC_G, ELEC_B, fade * 0.72f, false);
            drawArcBand(cx, cy, r, imp.hitTheta, reach, wCyan, CYAN_R, CYAN_G, CYAN_B, fade * 0.95f, false);
            drawArcBand(cx, cy, r, imp.hitTheta, reach, wPale, PALE_R, PALE_G, PALE_B, fade * 0.92f, true);
        }

        private static void drawArcBand(float cx, float cy, float radius, float centerTheta, float reach,
                                        float halfWidth, float r, float g, float b, float baseAlpha, boolean waveFrontOnly) {
            // 两段三角带拼出「内缘透明 -> 弧心亮 -> 外缘透明」的柔边发光弧
            for (int strip = 0; strip < 2; strip++) {
                float rA = strip == 0 ? Math.max(1f, radius - halfWidth) : radius;
                float rB = strip == 0 ? radius : radius + halfWidth;
                GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                for (int j = -ARC_STEPS; j <= ARC_STEPS; j++) {
                    float v = j * INV_ARC_STEPS;
                    float av = Math.abs(v);
                    float body = 1f - v * v;
                    if (body < 0f) body = 0f;
                    float dv = av - 0.76f;
                    float front = (float) Math.exp(-(dv * dv) * 55f);
                    float env = waveFrontOnly ? (front * body) : (body * 0.82f + front * 0.45f * body);
                    float a = baseAlpha * env;

                    float ang = centerTheta + v * reach;
                    float ca = (float) Math.cos(ang);
                    float sa = (float) Math.sin(ang);

                    if (strip == 0) {
                        GL11.glColor4f(r, g, b, 0f);
                        GL11.glVertex2f(cx + ca * rA, cy + sa * rA);
                        GL11.glColor4f(r, g, b, a);
                        GL11.glVertex2f(cx + ca * rB, cy + sa * rB);
                    } else {
                        GL11.glColor4f(r, g, b, a);
                        GL11.glVertex2f(cx + ca * rA, cy + sa * rA);
                        GL11.glColor4f(r, g, b, 0f);
                        GL11.glVertex2f(cx + ca * rB, cy + sa * rB);
                    }
                }
                GL11.glEnd();
            }
        }

        private static void renderIonSplash(Impact imp, float t, float viewAlpha) {
            int count = imp.shieldHit ? SPARK_COUNT : 12;
            for (int j = 0; j < count; j++) {
                float n = imp.seed + j * 37.13f;
                float dt = t - 0.026f * hash(n);
                float life = 0.175f + 0.095f * hash(n + 1.7f);
                if (dt <= 0f || dt >= life) {
                    continue;
                }
                float side = (j & 1) == 0 ? 1f : -1f;
                float vt = side * (imp.shieldHit ? (115f + 235f * hash(n + 2.3f)) : (65f + 165f * hash(n + 2.3f)));
                float h3 = hash(n + 3.9f);
                float vn = imp.shieldHit ? (18f + 130f * h3 * h3) : (85f + 195f * h3);
                float vx = imp.nx * vn + imp.tx * vt;
                float vy = imp.ny * vn + imp.ty * vt;

                float speedSq = vx * vx + vy * vy;
                if (speedSq < 1f) {
                    continue;
                }
                float invSpeed = 1f / (float) Math.sqrt(speedSq);
                float ux = vx * invSpeed;
                float uy = vy * invSpeed;

                float u = dt / life;
                float travel = dt * (1f - 0.30f * u);
                float px = imp.x + vx * travel;
                float py = imp.y + vy * travel;

                float fade = Math.min(1f, dt * 180f) * (1f - u * u) * viewAlpha;
                float len = (6.5f + 11.5f * hash(n + 4.7f)) * (1f - 0.32f * u);
                float hw = (0.85f + 0.75f * hash(n + 5.9f));

                boolean bright = (j % 3 == 0);
                float cr = bright ? PALE_R : CYAN_R;
                float cg = bright ? PALE_G : CYAN_G;
                float cb = bright ? PALE_B : CYAN_B;
                drawSoftDiamond(px, py, ux, uy, -uy, ux, len, hw, cr, cg, cb, fade * 0.95f);
            }
        }

        private static void drawBlade(float x0, float y0, float x1, float y1, float ux, float uy,
                                      float halfWidth, float r, float g, float b, float alpha) {
            float px = -uy * halfWidth;
            float py = ux * halfWidth;
            float mx = x0 + (x1 - x0) * 0.65f;
            float my = y0 + (y1 - y0) * 0.65f;
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            GL11.glColor4f(r, g, b, alpha);
            GL11.glVertex2f(mx, my);
            GL11.glColor4f(r, g, b, 0f);
            GL11.glVertex2f(x0, y0);
            GL11.glVertex2f(mx + px, my + py);
            GL11.glColor4f(r, g, b, alpha * 0.7f);
            GL11.glVertex2f(x1, y1);
            GL11.glColor4f(r, g, b, 0f);
            GL11.glVertex2f(mx - px, my - py);
            GL11.glVertex2f(x0, y0);
            GL11.glEnd();
        }

        private static void drawSoftDiamond(float cx, float cy, float ax, float ay, float bx, float by,
                                            float rx, float ry, float r, float g, float b, float alpha) {
            if (alpha <= 0.002f) {
                return;
            }
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            GL11.glColor4f(r, g, b, alpha);
            GL11.glVertex2f(cx, cy);
            GL11.glColor4f(r, g, b, 0f);
            GL11.glVertex2f(cx + ax * rx, cy + ay * rx);
            GL11.glVertex2f(cx + bx * ry, cy + by * ry);
            GL11.glVertex2f(cx - ax * rx, cy - ay * rx);
            GL11.glVertex2f(cx - bx * ry, cy - by * ry);
            GL11.glVertex2f(cx + ax * rx, cy + ay * rx);
            GL11.glEnd();
        }

        private static float clamp(float v, float lo, float hi) {
            return v < lo ? lo : (v > hi ? hi : v);
        }
    }
}
