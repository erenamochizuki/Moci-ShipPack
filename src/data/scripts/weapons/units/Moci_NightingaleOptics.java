package data.scripts.weapons.units;

import data.scripts.combat.Moci_ProjectileVisuals;

import xi.arsenal.*;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import java.awt.Color;
import java.util.*;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Vector2f;

/**
 * 夜莺（MSN-04II）米加粒子步枪与胸部扩散式米加粒子炮的特效。纯视觉：不生成实体、不碰伤害和弹道。
 *
 * <p><b>步枪</b>：蓄力时枪口聚能（光核 + 旋转十字光芒）；开火时强闪光、横纵镜头光芒、火花；
 * 弹丸本身就是原生的 BALLISTIC_AS_BEAM（和原版热脉冲炮 tpc_shot 同一种画法，尺寸颜色在 .proj 里），这里不再叠画；
 * 命中时闪光、冲击环、放射光芒。</p>
 *
 * <p><b>胸炮</b>：蓄力时胸口光球、六芒旋转光芒和不断收缩的聚能环；一轮齐射开始时大闪光加扇形扩散波；
 * 弹丸本身保留原版贴图和拖尾；近炸引信起爆（弹丸在飞完射程前消失）时补一团闪光和冲击环。</p>
 *
 * <p>每个战斗引擎一个实例，挂在 engine custom data 的 {@link #KEY}，由第一次调用惰性安装。
 * 只在战斗线程调用。</p>
 */
public final class Moci_NightingaleOptics extends Moci_ProjectileVisuals.Effect {
    public static final String KEY = "xi.arsenal.nightingaleOptics";
    public static final String RIFLE_ID = "Moci_MSN_04_2_arm_right_rifle", CHEST_ID = "Moci_MSN_04_2_body_beam";
    /** 米加粒子主色（黄绿）、亮色、白芯。 */
    static final float[] LIME = rgb(196, 255, 70), PALE = rgb(228, 255, 160), WHITE = rgb(255, 255, 255);
    private static final int MAX_EFFECTS = 256, MAX_COMETS = 96, FAN = 28, ARC = 24;
    private static final float[] COS = new float[FAN + 1], SIN = new float[FAN + 1];
    static {
        for (int i = 0; i <= FAN; i++) {
            double a = Math.PI * 2 * i / FAN;
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    private enum Kind { GLOW, STREAK, RING, FAN_WAVE }

    /** 一个有寿命的特效元件。size 从 r0 长到 r1；alpha 按 (1-t)^power 衰减。 */
    private static final class Fx {
        Kind kind; float x, y, vx, vy, cos, sin, age, life, r0, r1, width, alpha, power, spread;
        float[] color;
    }

    /** 一发胸炮弹：跟踪到消失为止；不是飞完射程淡出而是中途消失，就当近炸起爆补一团特效。 */
    private static final class Comet { DamagingProjectileAPI projectile; float x, y, vx, vy; boolean fading; }

    /** 每帧刷新的蓄力采样；超过两帧没刷新就不画。 */
    private static final class Charge { float x, y, angle, level, stamp, fadeStart = -1f; boolean chest; }
    /** 胸炮蓄力结束后的熄灭时长：一闪一闪、越闪越快地暗下去（用户 2026-12-05：原来消失得太突然）。 */
    private static final float CHEST_FADE = .7f, CHEST_FADE_INV = 1f / CHEST_FADE;

    public static float chestFadeBrightness(float elapsed) {
        if (elapsed >= CHEST_FADE) return 0f;
        float u = Math.max(0f, elapsed) * CHEST_FADE_INV;
        float blink = .5f + .5f * (float) Math.cos(Math.PI * 2 * (1.6f * u + 1.8f * u * u));
        float rest = 1f - u;
        return rest * (float) Math.sqrt(rest) * (.2f + .8f * blink * blink);
    }

    private final CombatEngineAPI engine;
    private final List<Fx> effects = new ArrayList<>();
    private final List<Comet> comets = new ArrayList<>();
    private final Map<WeaponAPI, Charge> charges = new IdentityHashMap<>();
    private final Map<WeaponAPI, Float> lastChestShot = new IdentityHashMap<>();
    private float time;

    private Moci_NightingaleOptics(CombatEngineAPI engine) { this.engine = engine; }

    public static Moci_NightingaleOptics ensure(CombatEngineAPI engine) {
        if (engine == null) throw new IllegalArgumentException("Nightingale optics require a combat engine");
        Object existing = engine.getCustomData().get(KEY);
        if (existing instanceof Moci_NightingaleOptics optics && optics.engine == engine) return optics;
        Moci_NightingaleOptics created = new Moci_NightingaleOptics(engine);
        engine.getCustomData().put(KEY, created);
        Moci_ProjectileVisuals.world(engine, created);
        return created;
    }

    // ===================== 接入点 =====================

    /** 步枪蓄力（每帧，level 0～1）。 */
    public static void rifleCharge(CombatEngineAPI engine, WeaponAPI weapon, float level) {
        if (weapon == null) return;
        Vector2f at = weapon.getFirePoint(0);
        ensure(engine).sampleCharge(weapon, at, weapon.getCurrAngle(), level, false);
    }

    /** 胸炮蓄力（每帧，level 0～1）。 */
    public static void chestCharge(CombatEngineAPI engine, WeaponAPI weapon, float level) {
        if (weapon == null) return;
        Vector2f at = weapon.getFirePoint(0);
        ensure(engine).sampleCharge(weapon, at, weapon.getCurrAngle(), level, true);
    }

    /** 步枪开火：枪口闪光。弹丸本身用原生画法（用户 2026-12-05 做减法，不再叠画光束）。 */
    public static void rifleFired(DamagingProjectileAPI projectile, WeaponAPI weapon, CombatEngineAPI engine) {
        if (projectile == null) return;
        Moci_NightingaleOptics optics = ensure(engine);
        Vector2f at = projectile.getSpawnLocation();
        Vector2f v = weapon == null || weapon.getShip() == null ? null : weapon.getShip().getVelocity();
        float facing = projectile.getFacing();
        optics.add(Kind.GLOW, at, v, facing, .26f, 60f, 140f, 0f, .85f, 1.6f, LIME);
        optics.add(Kind.GLOW, at, v, facing, .16f, 30f, 60f, 0f, 1f, 1.2f, WHITE);
        // 横向镜头光芒（垂直枪管）+ 纵向前冲光芒
        optics.add(Kind.STREAK, at, v, facing + 90f, .22f, 120f, 280f, 10f, .9f, 1.5f, PALE);
        optics.add(Kind.STREAK, at, v, facing, .18f, 80f, 210f, 14f, .8f, 1.5f, PALE);
        optics.add(Kind.STREAK, at, v, facing + 45f, .14f, 40f, 90f, 5f, .5f, 1.5f, LIME);
        optics.add(Kind.STREAK, at, v, facing - 45f, .14f, 40f, 90f, 5f, .5f, 1.5f, LIME);
        sparks(engine, at, v, facing, 70f, 14, 160f, 420f, LIME);
    }

    /** 步枪命中：闪光 + 冲击环 + 放射光芒 + 火花。 */
    public static void rifleHit(Vector2f point, CombatEntityAPI target, boolean shieldHit, CombatEngineAPI engine) {
        if (point == null) return;
        Moci_NightingaleOptics optics = ensure(engine);
        Vector2f v = target == null ? null : target.getVelocity();
        float[] tint = shieldHit ? PALE : LIME;
        optics.add(Kind.GLOW, point, v, 0f, .38f, 90f, 190f, 0f, .9f, 1.4f, tint);
        optics.add(Kind.GLOW, point, v, 0f, .2f, 50f, 80f, 0f, 1f, 1.3f, WHITE);
        optics.add(Kind.RING, point, v, 0f, .42f, 20f, 170f, 12f, .85f, 1.6f, tint);
        optics.add(Kind.RING, point, v, 0f, .3f, 10f, 100f, 6f, .6f, 1.4f, WHITE);
        for (int i = 0; i < 6; i++) {
            float a = (float) (Math.random() * 360);
            optics.add(Kind.STREAK, point, v, a, .22f + (float) Math.random() * .1f, 20f, 90f + (float) Math.random() * 90f, 5f, .7f, 1.5f, PALE);
        }
        sparks(engine, point, v, 0f, 360f, 22, 120f, 380f, LIME);
    }

    /** 胸炮每发开火：一轮齐射的第一发出大闪光和扇形扩散波，之后每发一个小闪光；登记弹丸。 */
    public static void chestFired(DamagingProjectileAPI projectile, WeaponAPI weapon, CombatEngineAPI engine) {
        if (projectile == null || weapon == null) return;
        Moci_NightingaleOptics optics = ensure(engine);
        Vector2f at = weapon.getFirePoint(0);
        Vector2f v = weapon.getShip() == null ? null : weapon.getShip().getVelocity();
        float facing = weapon.getCurrAngle();
        Float last = optics.lastChestShot.get(weapon);
        if (last == null || optics.time - last > .35f) {
            optics.add(Kind.GLOW, at, v, facing, .45f, 90f, 240f, 0f, .9f, 1.5f, LIME);
            optics.add(Kind.GLOW, at, v, facing, .25f, 40f, 90f, 0f, 1f, 1.3f, WHITE);
            optics.add(Kind.STREAK, at, v, facing + 90f, .35f, 160f, 360f, 14f, .9f, 1.4f, PALE);
            optics.add(Kind.STREAK, at, v, facing, .25f, 60f, 160f, 10f, .6f, 1.4f, PALE);
            Fx wave = optics.add(Kind.FAN_WAVE, at, v, facing, .4f, 30f, 280f, 14f, .85f, 1.3f, LIME);
            wave.spread = 50f;
            sparks(engine, at, v, facing, 110f, 26, 200f, 520f, LIME);
        }
        optics.lastChestShot.put(weapon, optics.time);
        optics.add(Kind.GLOW, projectile.getLocation(), v, facing, .12f, 18f, 46f, 0f, .7f, 1.2f, PALE);
        if (optics.comets.size() >= MAX_COMETS) optics.comets.remove(0);
        Comet comet = new Comet();
        comet.projectile = projectile;
        comet.x = projectile.getLocation().x; comet.y = projectile.getLocation().y;
        optics.comets.add(comet);
    }

    // ===================== 内部 =====================

    private void sampleCharge(WeaponAPI weapon, Vector2f at, float angle, float level, boolean chest) {
        if (at == null || !Float.isFinite(level)) return;
        Charge c = charges.computeIfAbsent(weapon, k -> new Charge());
        c.x = at.x; c.y = at.y; c.angle = angle; c.level = Math.max(0f, Math.min(1f, level)); c.stamp = time; c.chest = chest; c.fadeStart = -1f;
    }

    private Fx add(Kind kind, Vector2f at, Vector2f inherit, float angleDeg, float life, float r0, float r1,
            float width, float alpha, float power, float[] color) {
        if (effects.size() >= MAX_EFFECTS) effects.remove(0);
        Fx fx = new Fx();
        fx.kind = kind; fx.x = at.x; fx.y = at.y;
        if (inherit != null) { fx.vx = inherit.x; fx.vy = inherit.y; }
        double a = Math.toRadians(angleDeg);
        fx.cos = (float) Math.cos(a); fx.sin = (float) Math.sin(a);
        fx.life = life; fx.r0 = r0; fx.r1 = r1; fx.width = width; fx.alpha = alpha; fx.power = power; fx.color = color;
        effects.add(fx);
        return fx;
    }

    private static void sparks(CombatEngineAPI engine, Vector2f at, Vector2f inherit, float facing, float cone,
            int count, float minSpeed, float maxSpeed, float[] color) {
        Color c = new Color(color[0], color[1], color[2], 1f);
        float ix = inherit == null ? 0 : inherit.x, iy = inherit == null ? 0 : inherit.y;
        for (int i = 0; i < count; i++) {
            double a = Math.toRadians(facing + (Math.random() - .5) * cone);
            float speed = minSpeed + (float) Math.random() * (maxSpeed - minSpeed);
            Vector2f vel = new Vector2f(ix + (float) Math.cos(a) * speed, iy + (float) Math.sin(a) * speed);
            engine.addHitParticle(at, vel, 4f + (float) Math.random() * 6f, 1f, .25f + (float) Math.random() * .35f,
                    i % 3 == 0 ? Color.WHITE : c);
        }
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return EnumSet.of(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER); }
    @Override public float getRenderRadius() { return 1.0e7f; }
    @Override public boolean isExpired() { return Global.getCombatEngine() != engine; }

    @Override public void advance(float amount) {
        if (engine.isPaused() || !(amount > 0f)) return;
        time += amount;
        for (int i = effects.size() - 1; i >= 0; i--) {
            Fx fx = effects.get(i);
            fx.age += amount;
            if (fx.age >= fx.life) { effects.remove(i); continue; }
            fx.x += fx.vx * amount; fx.y += fx.vy * amount;
        }
        for (int i = comets.size() - 1; i >= 0; i--) {
            Comet c = comets.get(i);
            DamagingProjectileAPI p = c.projectile;
            if (p.isExpired() || !engine.isEntityInPlay(p)) {
                // 不是飞完射程淡出而是中途消失 = 近炸引信起爆或直接命中：在最后位置补一团特效。
                if (!c.fading) cometBurst(c);
                comets.remove(i);
                continue;
            }
            c.x = p.getLocation().x; c.y = p.getLocation().y;
            c.vx = p.getVelocity().x; c.vy = p.getVelocity().y;
            c.fading = p.isFading();
        }
        // 步枪的聚能停采样就收；胸炮停采样后先进入闪烁熄灭，熄完再移除。
        charges.values().removeIf(c -> {
            if (!c.chest) return time - c.stamp > .1f;
            if (c.fadeStart < 0f && time - c.stamp > .05f) c.fadeStart = time;
            return c.fadeStart >= 0f && time - c.fadeStart > CHEST_FADE;
        });
    }

    private void cometBurst(Comet c) {
        Vector2f at = new Vector2f(c.x, c.y);
        add(Kind.GLOW, at, null, 0f, .3f, 50f, 120f, 0f, .85f, 1.4f, LIME);
        add(Kind.GLOW, at, null, 0f, .16f, 24f, 46f, 0f, .9f, 1.3f, WHITE);
        add(Kind.RING, at, null, 0f, .32f, 15f, 125f, 7f, .75f, 1.5f, PALE);
        for (int i = 0; i < 3; i++) add(Kind.STREAK, at, null, (float) (Math.random() * 360), .16f, 15f, 70f, 4f, .6f, 1.5f, PALE);
    }

    // ===================== 渲染 =====================

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (viewport == null || effects.isEmpty() && charges.isEmpty()) return;
        float view = Math.max(0f, Math.min(1f, viewport.getAlphaMult()));
        if (view <= .001f) return;
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL20.glUseProgram(0);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            Vector2f probe = new Vector2f();
            for (Charge c : charges.values()) {
                probe.set(c.x, c.y);
                if (viewport.isNearViewport(probe, 300f)) renderCharge(c, view);
            }
            // 胸炮弹丸保留原版贴图 + 拖尾（用户 2026-12-05：原来的弹丸和拖尾是配套的），这里只跟踪它们来补近炸特效。
            for (Fx fx : effects) {
                probe.set(fx.x, fx.y);
                if (viewport.isNearViewport(probe, fx.r1 + 40f)) renderFx(fx, view);
            }
        } finally {
            GL11.glPopAttrib();
            GL20.glUseProgram(program);
        }
    }

    private void renderCharge(Charge c, float view) {
        float k = c.level, ease = k * k * (3 - 2 * k);
        float flicker = .85f + .15f * (float) Math.sin(time * 47f);
        if (!c.chest) {
            glow(c.x, c.y, 14f + 46f * ease, LIME, .55f * ease * view * flicker);
            glow(c.x, c.y, 5f + 15f * ease, WHITE, .9f * ease * view);
            float spin = time * 220f;
            streak(c.x, c.y, spin, 24f + 70f * ease, 3f + 3f * ease, PALE, .7f * ease * view);
            streak(c.x, c.y, spin + 90f, 24f + 70f * ease, 3f + 3f * ease, PALE, .7f * ease * view);
            return;
        }
        // 胸炮：光球 + 六芒旋转光芒 + 收缩的聚能环
        if (c.fadeStart >= 0f) {
            // 熄灭：整体按 (1-u)^1.5 暗下去，同时明暗交替，闪烁频率随时间加快（约每秒 2 闪加快到 7 闪）。
            view *= chestFadeBrightness(time - c.fadeStart);
            if (view <= .001f) return;
        }
        glow(c.x, c.y, 24f + 96f * ease, LIME, .6f * ease * view * flicker);
        glow(c.x, c.y, 8f + 26f * ease, WHITE, .95f * ease * view);
        float spin = time * 90f;
        for (int i = 0; i < 6; i++)
            streak(c.x, c.y, spin + i * 60f, 30f + 130f * ease, 3f + 4f * ease, PALE, .55f * ease * view);
        for (int i = 0; i < 3; i++) {
            float cycle = (time * 3.2f + i * (1f / 3f)) % 1f;
            float radius = 150f * (1f - cycle) + 18f;
            ring(c.x, c.y, radius, 3f + 3f * ease, 1f, c.angle, LIME, ease * view * (float) Math.sin(cycle * Math.PI) * .8f);
        }
    }

    private void renderFx(Fx fx, float view) {
        float t = fx.age / fx.life, inv = 1f - t;
        float fade = (float) Math.pow(inv, fx.power) * fx.alpha * view;
        if (fade <= .002f) return;
        float grow = 1f - inv * inv * inv;
        float size = fx.r0 + (fx.r1 - fx.r0) * grow;
        float angle = (float) Math.toDegrees(Math.atan2(fx.sin, fx.cos));
        switch (fx.kind) {
            case GLOW -> glow(fx.x, fx.y, size, fx.color, fade);
            case STREAK -> streak(fx.x, fx.y, angle, size, fx.width * (1f - .5f * t), fx.color, fade);
            case RING -> ring(fx.x, fx.y, size, fx.width * (1f - .6f * t) + 1f, 1f, angle, fx.color, fade);
            case FAN_WAVE -> fanWave(fx.x, fx.y, angle, fx.spread, size, fx.width * (1f - .5f * t) + 2f, fx.color, fade);
        }
    }

    // ===================== 图元 =====================

    /** 圆形辉光：中心不透明、边缘透明的扇形。 */
    private static void glow(float x, float y, float r, float[] c, float a) {
        if (a <= .002f || r <= 0f) return;
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(c[0], c[1], c[2], a);
        GL11.glVertex2f(x, y);
        GL11.glColor4f(c[0], c[1], c[2], 0f);
        for (int i = 0; i <= FAN; i++) GL11.glVertex2f(x + COS[i] * r, y + SIN[i] * r);
        GL11.glEnd();
    }

    /** 菱形镜头光芒：沿 angle 两头各伸 half 长，中间宽 width，中心最亮、四角透明。 */
    private static void streak(float x, float y, float angleDeg, float half, float width, float[] c, float a) {
        if (a <= .002f || half <= 0f) return;
        double r = Math.toRadians(angleDeg);
        float ux = (float) Math.cos(r), uy = (float) Math.sin(r), nx = -uy * width, ny = ux * width;
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(c[0], c[1], c[2], a);
        GL11.glVertex2f(x, y);
        GL11.glColor4f(c[0], c[1], c[2], 0f);
        GL11.glVertex2f(x + ux * half, y + uy * half);
        GL11.glVertex2f(x + nx, y + ny);
        GL11.glVertex2f(x - ux * half, y - uy * half);
        GL11.glVertex2f(x - nx, y - ny);
        GL11.glVertex2f(x + ux * half, y + uy * half);
        GL11.glEnd();
    }

    /** 环带：中线不透明、内外缘透明。squash 为沿 angle 方向的压扁比例（1 = 正圆）。 */
    private static void ring(float x, float y, float radius, float thickness, float squash, float angleDeg, float[] c, float a) {
        if (a <= .002f || radius <= 0f) return;
        double r = Math.toRadians(angleDeg);
        float kx = (float) Math.cos(r) * squash, ky = (float) Math.sin(r) * squash;
        float mx = -(float) Math.sin(r), my = (float) Math.cos(r);
        float inner = Math.max(0f, radius - thickness), outer = radius + thickness;
        for (int strip = 0; strip < 2; strip++) {
            float ra = strip == 0 ? inner : radius, rb = strip == 0 ? radius : outer;
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= FAN; i++) {
                float dx = kx * COS[i] + mx * SIN[i], dy = ky * COS[i] + my * SIN[i];
                GL11.glColor4f(c[0], c[1], c[2], strip == 0 ? 0f : a); GL11.glVertex2f(x + dx * ra, y + dy * ra);
                GL11.glColor4f(c[0], c[1], c[2], strip == 0 ? a : 0f); GL11.glVertex2f(x + dx * rb, y + dy * rb);
            }
            GL11.glEnd();
        }
    }

    /** 扇形扩散波：以 angle 为中心、左右各 spread 度的一段弧带，两端渐隐。 */
    private static void fanWave(float x, float y, float angleDeg, float spread, float radius, float thickness, float[] c, float a) {
        if (a <= .002f || radius <= 0f) return;
        float inner = Math.max(0f, radius - thickness), outer = radius + thickness * 1.6f;
        float start = (float) Math.toRadians(angleDeg - spread), step = (float) Math.toRadians(spread * 2) * (1f / ARC);
        for (int strip = 0; strip < 2; strip++) {
            float ra = strip == 0 ? inner : radius, rb = strip == 0 ? radius : outer;
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= ARC; i++) {
                float s = i * (1f / ARC), edge = (float) Math.sin(s * Math.PI);
                float ang = start + step * i, cx = (float) Math.cos(ang), sy = (float) Math.sin(ang);
                float mid = a * edge;
                GL11.glColor4f(c[0], c[1], c[2], strip == 0 ? 0f : mid); GL11.glVertex2f(x + cx * ra, y + sy * ra);
                GL11.glColor4f(c[0], c[1], c[2], strip == 0 ? mid : 0f); GL11.glVertex2f(x + cx * rb, y + sy * rb);
            }
            GL11.glEnd();
        }
    }

    private static float[] rgb(int r, int g, int b) { return new float[]{r / 255f, g / 255f, b / 255f}; }

    /** 排查用：当前活跃元件数。 */
    public Map<String, Object> status() {
        return Map.of("effects", effects.size(), "comets", comets.size(), "charges", charges.size());
    }
}
