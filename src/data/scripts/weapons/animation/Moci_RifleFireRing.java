package data.scripts.weapons.animation;

import data.scripts.combat.Moci_ProjectileVisuals;

import xi.arsenal.*;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Vector2f;

/**
 * 步枪通用开火环：每次开火在枪口炸开一圈“立体倾斜”的冲击环。
 *
 * <p>环所在的平面垂直于射击方向（垂直于枪管），从上往下斜着看就成了一个沿射击方向压扁的椭圆；
 * 主环贴着枪口原地扩散，第二道回声环稍晚一点、固定在稍前一点的位置原地扩散（两道都不往前飘）。
 * 朝射击方向的那半圈更亮，给出前后的纵深感。大小和可见度随这一发的伤害倍率变化：
 * 点射是 1×，蓄力 1～2.5×，处决再 ×2，增伤效果也算在内。颜色取弹丸的外焰色（fringe），没有就取武器的 glowColor，再没有就用
 * {@link #DEFAULT_COLOR}；光束取光束当帧的外焰色。纯视觉，不生成任何实体、不碰伤害。</p>
 *
 * <p>每个战斗引擎一个实例（挂在 engine custom data 的 {@link #KEY}），由第一次开火惰性安装。
 * 接入点：弹丸步枪在各自的 onFire 里调 {@link #projectileFired}，或者在 .proj 里直接写
 * {@code "onFireEffect":"data.scripts.weapons.animation.Moci_RifleFireRingOnFire"}；光束步枪在每帧回调里放一个 {@link BeamEdge}。</p>
 */
public final class Moci_RifleFireRing extends Moci_ProjectileVisuals.Effect {
    public static final String KEY = "xi.arsenal.rifleFireRing";
    /** 取不到弹丸/光束颜色时的默认色：偏冷的米诺夫斯基蓝。 */
    public static final Color DEFAULT_COLOR = new Color(120, 200, 255);
    private static final int MAX_RINGS = 64, SEGMENTS = 48;
    /** 主环寿命、回声环延迟与寿命（秒）。 */
    private static final float LIFE = .34f, ECHO_DELAY = .05f, ECHO_LIFE = .30f;
    private static final float INV_LIFE = 1f / LIFE, INV_ECHO_LIFE = 1f / ECHO_LIFE;
    /** 环平面垂直于射击方向，俯视时沿射击方向压扁到这个比例。 */
    private static final float FLATTEN = .34f;
    /** 椭圆轴的偏转角。0 = 环面严格垂直于枪管（用户 2026-12-05 要求）；立体感只靠压扁和前亮后暗。 */
    private static final float TILT_DEGREES = 0f;
    private static final float TILT_COS = (float) Math.cos(Math.toRadians(TILT_DEGREES));
    private static final float TILT_SIN = (float) Math.sin(Math.toRadians(TILT_DEGREES));
    private static final float[] COS = new float[SEGMENTS + 1], SIN = new float[SEGMENTS + 1];
    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double a = Math.PI * 2 * i / SEGMENTS;
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    /** 两道环相对枪口的固定前移量（乘 strength）：只在原地扩散，不随时间往前推。 */
    private static final float MAIN_FORWARD = 6f, ECHO_FORWARD = 20f;

    private static final class Ring {
        float x, y, vx, vy, ux, uy, age, strength, visibility;
        float r, g, b, cr, cg, cb;
    }

    private final CombatEngineAPI engine;
    private final List<Ring> rings = new ArrayList<>();
    private long spawned;

    private Moci_RifleFireRing(CombatEngineAPI engine) { this.engine = engine; }

    public static Moci_RifleFireRing ensure(CombatEngineAPI engine) {
        if (engine == null) throw new IllegalArgumentException("Rifle fire ring requires a combat engine");
        Object existing = engine.getCustomData().get(KEY);
        if (existing instanceof Moci_RifleFireRing ring && ring.engine == engine) return ring;
        Moci_RifleFireRing created = new Moci_RifleFireRing(engine);
        engine.getCustomData().put(KEY, created);
        Moci_ProjectileVisuals.world(engine, created);
        return created;
    }

    /**
     * 弹丸开火：位置取弹丸出生点，方向取弹丸朝向。基础大小按武器原始单发伤害分档（夜莺 1250 比海牛 250 大一圈），
     * 倍率 = 实际单发伤害 / 原始单发伤害（增伤、处决点射都会让它大于 1）。
     */
    public static void projectileFired(DamagingProjectileAPI projectile, WeaponAPI weapon, CombatEngineAPI engine) {
        if (projectile == null || engine == null) return;
        ProjectileSpecAPI spec = projectile.getProjectileSpec();
        Color color = pick(spec == null ? null : spec.getFringeColor(),
                weapon == null || weapon.getSpec() == null ? null : weapon.getSpec().getGlowColor());
        float actual = projectile.getDamageAmount();
        float base = projectile.getDamage() == null ? actual : projectile.getDamage().getBaseDamage();
        if (!(base > 0f) || !Float.isFinite(base)) base = actual;
        float multiplier = base > 0f && Float.isFinite(actual) ? actual / base : 1f;
        ShipAPI ship = weapon == null ? null : weapon.getShip();
        spawn(engine, projectile.getSpawnLocation(), projectile.getFacing(), ship == null ? null : ship.getVelocity(),
                color, clamp(.75f + base * .0005f, .8f, 1.5f), multiplier);
    }

    /**
     * 直接生成一圈。facing 为射击方向（度），inherit 为继承的速度（可为 null）；
     * base 为基础大小（约 0.8～1.5），multiplier 为这一发的伤害倍率（1 = 普通）。
     * 倍率每多 1，环大 35％，最多 2.4 倍；可见度从 1× 的 0.65 涨到 2.5× 的满亮。
     */
    public static void spawn(CombatEngineAPI engine, Vector2f at, float facing, Vector2f inherit, Color color,
            float base, float multiplier) {
        if (engine == null || at == null || !Float.isFinite(facing) || !Float.isFinite(at.x) || !Float.isFinite(at.y)) return;
        float m = Float.isFinite(multiplier) ? clamp(multiplier, .5f, 5f) : 1f;
        float strength = clamp(base * clamp(1f + .35f * (m - 1f), .8f, 2.4f), .5f, 3.2f);
        float visibility = clamp(.65f + .27f * (m - 1f), .5f, 1f);
        ensure(engine).add(at, facing, inherit, color == null ? DEFAULT_COLOR : color, strength, visibility);
    }

    private void add(Vector2f at, float facing, Vector2f inherit, Color color, float strength, float visibility) {
        if (rings.size() >= MAX_RINGS) rings.remove(0);
        Ring ring = new Ring();
        ring.x = at.x; ring.y = at.y;
        if (inherit != null) { ring.vx = inherit.x; ring.vy = inherit.y; }
        double a = Math.toRadians(facing);
        ring.ux = (float) Math.cos(a); ring.uy = (float) Math.sin(a);
        ring.strength = strength;
        ring.visibility = visibility;
        float inv255 = 1f / 255f;
        ring.r = color.getRed() * inv255; ring.g = color.getGreen() * inv255; ring.b = color.getBlue() * inv255;
        // 内芯偏白：保留一点本色，不然看着像纯白的圈。
        ring.cr = ring.r + (1 - ring.r) * .55f; ring.cg = ring.g + (1 - ring.g) * .55f; ring.cb = ring.b + (1 - ring.b) * .55f;
        rings.add(ring);
        spawned++;
    }

    /** 颜色挑选：近黑（三通道都很暗）视为没给，依次退到下一个候选，最后用默认色。只取 RGB，忽略原 alpha。 */
    static Color pick(Color first, Color second) {
        Color c = usable(first) ? first : usable(second) ? second : DEFAULT_COLOR;
        return new Color(c.getRed(), c.getGreen(), c.getBlue());
    }
    private static boolean usable(Color c) {
        return c != null && Math.max(c.getRed(), Math.max(c.getGreen(), c.getBlue())) >= 40;
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return EnumSet.of(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER); }
    @Override public float getRenderRadius() { return 1.0e7f; }
    @Override public boolean isExpired() { return Global.getCombatEngine() != engine; }

    @Override public void advance(float amount) {
        if (engine.isPaused() || !(amount > 0f) || rings.isEmpty()) return;
        for (int i = rings.size() - 1; i >= 0; i--) {
            Ring ring = rings.get(i);
            ring.age += amount;
            if (ring.age >= ECHO_DELAY + ECHO_LIFE && ring.age >= LIFE) { rings.remove(i); continue; }
            ring.x += ring.vx * amount; ring.y += ring.vy * amount;
        }
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (rings.isEmpty() || viewport == null) return;
        float view0 = clamp(viewport.getAlphaMult(), 0f, 1f);
        if (view0 <= .001f) return;
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL20.glUseProgram(0);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            Vector2f probe = new Vector2f();
            for (Ring ring : rings) {
                float s = ring.strength;
                probe.set(ring.x, ring.y);
                if (!viewport.isNearViewport(probe, 160f * s)) continue;
                float view = view0 * ring.visibility;
                // 主环：贴着枪口原地扩散。
                float t = clamp(ring.age * INV_LIFE, 0f, 1f);
                if (t < 1f) {
                    float e = easeOut(t), fade = (1 - t) * (float) Math.sqrt(1 - t);
                    float alpha = view * fade * clamp(ring.age * 25f, 0f, 1f);
                    drawLayer(ring, (8f + 62f * e) * s, (2f + 9f * (1 - .55f * t)) * s, MAIN_FORWARD * s, alpha);
                }
                // 回声环：晚一点出、更小、固定在稍前一点，拉出冲击锥的纵深。
                float te = clamp((ring.age - ECHO_DELAY) * INV_ECHO_LIFE, 0f, 1f);
                if (ring.age > ECHO_DELAY && te < 1f) {
                    float e = easeOut(te), fade = (1 - te) * (1 - te);
                    drawLayer(ring, (6f + 40f * e) * s, (1.5f + 6f * (1 - .5f * te)) * s, ECHO_FORWARD * s, view * fade * .6f);
                }
            }
        } finally {
            GL11.glPopAttrib();
            GL20.glUseProgram(program);
        }
    }

    /** 画一层：外圈柔光带 + 内芯亮线，各一条三圈顶点的环带。 */
    private static void drawLayer(Ring ring, float radius, float thickness, float forward, float alpha) {
        if (alpha <= .002f || radius <= 0f) return;
        float cx = ring.x + ring.ux * forward, cy = ring.y + ring.uy * forward;
        // 压扁轴 k（射击方向）和长轴 m（垂直方向）一起转 TILT，得到斜立的椭圆。
        float nx = -ring.uy, ny = ring.ux;
        float kx = ring.ux * TILT_COS + nx * TILT_SIN, ky = ring.uy * TILT_COS + ny * TILT_SIN;
        float mx = nx * TILT_COS - ring.ux * TILT_SIN, my = ny * TILT_COS - ring.uy * TILT_SIN;
        float kxF = kx * FLATTEN, kyF = ky * FLATTEN;
        // 柔光带：宽、淡，用本色。
        band(cx, cy, kxF, kyF, mx, my, radius - thickness * 2.5f, radius, radius + thickness * 3f,
                ring.r, ring.g, ring.b, ring.r, ring.g, ring.b, alpha * .38f);
        // 内芯：窄、亮，偏白。
        band(cx, cy, kxF, kyF, mx, my, radius - thickness, radius, radius + thickness * .7f,
                ring.r, ring.g, ring.b, ring.cr, ring.cg, ring.cb, alpha);
    }

    /** 三圈顶点（内缘透明、中线不透明、外缘透明）的两条三角带；朝射击方向那半圈更亮。 */
    private static void band(float cx, float cy, float kx, float ky, float mx, float my,
            float inner, float mid, float outer, float er, float eg, float eb, float mr, float mg, float mb, float alpha) {
        inner = Math.max(0f, inner);
        for (int strip = 0; strip < 2; strip++) {
            float ra = strip == 0 ? inner : mid, rb = strip == 0 ? mid : outer;
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= SEGMENTS; i++) {
                float c = COS[i], sn = SIN[i];
                float depth = .5f + .5f * c, a = alpha * (.45f + .55f * depth);
                float dx = kx * c + mx * sn, dy = ky * c + my * sn;
                if (strip == 0) {
                    GL11.glColor4f(er, eg, eb, 0f); GL11.glVertex2f(cx + dx * ra, cy + dy * ra);
                    GL11.glColor4f(mr, mg, mb, a); GL11.glVertex2f(cx + dx * rb, cy + dy * rb);
                } else {
                    GL11.glColor4f(mr, mg, mb, a); GL11.glVertex2f(cx + dx * ra, cy + dy * ra);
                    GL11.glColor4f(er, eg, eb, 0f); GL11.glVertex2f(cx + dx * rb, cy + dy * rb);
                }
            }
            GL11.glEnd();
        }
    }

    private static float easeOut(float t) { float u = 1 - t; return 1 - u * u * u; }
    private static float clamp(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }

    public long spawnedCount() { return spawned; }

    /**
     * 光束开火的上升沿：光束从不亮到亮起的那一帧生成一圈，熄灭后才会再生成。
     * 放在光束武器的每帧回调里，每把武器一个实例。
     */
    public static final class BeamEdge {
        private static final float ON = .05f, OFF = .01f;
        private boolean lit;

        /** base 为光束开火环的基础大小（蓄力光束一般 1.2～1.4）；multiplier 为这一发的伤害倍率（蓄力、处决）。 */
        public void advance(CombatEngineAPI engine, WeaponAPI weapon, float base, float multiplier) {
            if (engine == null || weapon == null || engine.isPaused()) return;
            BeamAPI brightest = null;
            float bright = 0f;
            for (BeamAPI beam : weapon.getBeams()) {
                if (beam != null && beam.getBrightness() > bright) { bright = beam.getBrightness(); brightest = beam; }
            }
            if (lit) { if (bright <= OFF) lit = false; return; }
            if (brightest == null || bright < ON) return;
            lit = true;
            Vector2f from = brightest.getFrom(), to = brightest.getTo();
            float facing = weapon.getCurrAngle();
            if (from != null && to != null) {
                float dx = to.x - from.x, dy = to.y - from.y;
                if (dx * dx + dy * dy > 1f) facing = (float) Math.toDegrees(Math.atan2(dy, dx));
            }
            Vector2f at = from != null ? from : weapon.getFirePoint(0);
            spawn(engine, at, facing, weapon.getShip() == null ? null : weapon.getShip().getVelocity(),
                    pick(brightest.getFringeColor(), weapon.getSpec() == null ? null : weapon.getSpec().getGlowColor()),
                    base, multiplier);
        }
    }
}
