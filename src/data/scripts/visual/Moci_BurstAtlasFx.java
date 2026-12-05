package data.scripts.visual;

import java.awt.Color;
import java.util.List;
import java.util.Random;

import org.apache.log4j.Logger;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;

/**
 * 图集爆炸特效：先一下白闪，光球长大、停留，然后从一侧被“咬”成月牙并淡出。
 * <p>
 * 核心与辉光各用一张 5x5 图集，均从左上角按行播放。开头白闪使用独立贴图。
 * <p>
 * 移植自 NXN_ShipPack 的 {@code NXN_SanbaoBurst}，只保留用图集的那条渲染路径
 * （原 mod 另有 40% 概率改画等离子着色器版本，那部分没有搬过来）。
 * <p>
 * 用法：在任何战斗代码里调用 {@link #spawn(Vector2f, float)} / {@link #spawn(Vector2f, float, Style)}。
 * 不需要在 settings.json 的 plugins 里注册，第一次调用时会自动挂到当前战斗引擎上。
 */
public final class Moci_BurstAtlasFx extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(Moci_BurstAtlasFx.class);
    private static final String LOG_PREFIX = "[MOCI-BURST-FX] ";
    private static final String KEY = "Moci_BurstAtlasFx";
    private static final String SPRITE_CATEGORY = "mociBurst";

    /** 原 mod 散雹弹用的半径。 */
    public static final float RADIUS_LARGE = 70f;
    /** 原 mod 防空炮用的半径。 */
    public static final float RADIUS_SMALL = 22.5f;

    // ---- 图集布局 ----
    private static final int GRID = 5;
    private static final int FRAMES = GRID * GRID;
    // 相对于原始 256 像素帧的居中裁切范围，用来保持游戏内尺寸。
    private static final float CORE_CROP = 204f / 256f;
    private static final float GLOW_CROP = 216f / 256f;
    /** 前 18 帧是镂空过程，之后是收尾。 */
    private static final int HOLLOW_LAST = 18;
    /** 光球在格子里只占 60%，画的时候要放大回去。 */
    private static final float BALL_FILL = 0.60f;
    private static final float GLOW_OUTER = 1.60f;
    private static final float FLASH_FILL = 0.9f;
    private static final float FLASH_ALPHA = 0.9f;

    // ---- 时间线：原版以 1.5 秒为基准，这里换成占寿命的比例，方便改寿命 ----
    private static final float BASE_LIFE = 1.50f;
    private static final float T_FLASH_END = 0.06f / BASE_LIFE;
    private static final float T_FLASH_FADE = 0.18f / BASE_LIFE;
    private static final float T_GROW_END = 0.24f / BASE_LIFE;
    private static final float T_HOLD = 0.60f / BASE_LIFE;
    private static final float T_HOLLOW_END = 1.26f / BASE_LIFE;
    private static final float T_FADE_START = 1.42f / BASE_LIFE;

    // ---- 数量上限 ----
    private static final int POOL = 128;
    /** 同屏超过这么多个时，新爆炸不画开头的白闪，省一点填充率。 */
    private static final int LOD_NO_FLASH = 64;

    /** 爆炸的配色与寿命。 */
    public static final class Style {
        /** 核心颜色（光球本体，接近白色效果最好）。 */
        public final Color core;
        /** 外圈辉光颜色（决定爆炸的主色调）。 */
        public final Color glow;
        /** 开头白闪的颜色。 */
        public final Color flash;
        /** 辉光不透明度，0~1。 */
        public final float glowAlpha;
        /** 总时长（秒），各阶段按比例缩放。 */
        public final float life;

        public Style(Color core, Color glow, Color flash) {
            this(core, glow, flash, 0.9f, BASE_LIFE);
        }

        public Style(Color core, Color glow, Color flash, float glowAlpha, float life) {
            this.core = core != null ? core : Color.WHITE;
            this.glow = glow != null ? glow : Color.WHITE;
            this.flash = flash != null ? flash : Color.WHITE;
            this.glowAlpha = clamp01(glowAlpha);
            this.life = Math.max(0.1f, life);
        }

        /** 同样的配色，换一个总时长。 */
        public Style withLife(float newLife) {
            return new Style(core, glow, flash, glowAlpha, newLife);
        }
    }

    /** 蓝白色（原 mod 散雹弹）。 */
    public static final Style BLUE = new Style(
            new Color(235, 245, 255), new Color(110, 170, 255), new Color(230, 242, 255));
    /** 橙黄色（原 mod 防空炮）。 */
    public static final Style ORANGE = new Style(
            new Color(255, 250, 235), new Color(255, 190, 90), new Color(255, 245, 220));

    // ------------------------------------------------------------------
    // 对外接口
    // ------------------------------------------------------------------

    /** 在当前战斗里生成一个蓝白色爆炸。 */
    public static void spawn(Vector2f at, float radius) {
        spawn(Global.getCombatEngine(), at, radius, BLUE);
    }

    /** 在当前战斗里生成一个指定样式的爆炸。 */
    public static void spawn(Vector2f at, float radius, Style style) {
        spawn(Global.getCombatEngine(), at, radius, style);
    }

    /**
     * 生成一个爆炸。
     *
     * @param engine 战斗引擎，为 null 时什么也不做
     * @param at     爆炸中心（世界坐标，会复制一份，之后改这个向量不影响特效）
     * @param radius 光球半径（像素）；辉光会画到约 1.6 倍半径
     * @param style  配色与时长，为 null 时用 {@link #BLUE}
     */
    public static void spawn(CombatEngineAPI engine, Vector2f at, float radius, Style style) {
        if (engine == null || at == null || radius <= 0f) return;
        get(engine).add(at, radius, style != null ? style : BLUE);
    }

    // ------------------------------------------------------------------
    // 实现
    // ------------------------------------------------------------------

    private final CombatEngineAPI engine;
    private final Random rng = new Random();
    private SpriteAPI coreAtlas, glowAtlas, flashSprite;
    private boolean spritesTried;

    private final float[] x = new float[POOL];
    private final float[] y = new float[POOL];
    private final float[] t = new float[POOL];
    private final float[] radius = new float[POOL];
    private final float[] facing = new float[POOL];
    private final boolean[] noFlash = new boolean[POOL];
    private final Style[] style = new Style[POOL];
    private int alive;

    private final Vector2f cullAt = new Vector2f();
    private final int[] order = new int[POOL];

    private Moci_BurstAtlasFx(CombatEngineAPI engine) {
        this.engine = engine;
        for (int i = 0; i < POOL; i++) t[i] = -1f;
    }

    private static Moci_BurstAtlasFx get(CombatEngineAPI engine) {
        Object o = engine.getCustomData().get(KEY);
        if (o instanceof Moci_BurstAtlasFx && ((Moci_BurstAtlasFx) o).engine == engine) {
            return (Moci_BurstAtlasFx) o;
        }
        Moci_BurstAtlasFx fx = new Moci_BurstAtlasFx(engine);
        engine.getCustomData().put(KEY, fx);
        engine.addPlugin(fx);
        return fx;
    }

    private void add(Vector2f at, float r, Style s) {
        int i = freeSlot();
        boolean heavy = alive >= LOD_NO_FLASH;
        if (t[i] < 0f) alive++;
        x[i] = at.x;
        y[i] = at.y;
        t[i] = 0f;
        radius[i] = r;
        facing[i] = rng.nextFloat() * 360f;
        noFlash[i] = heavy;
        style[i] = s;
    }

    /** 有空位用空位，没有就顶掉最老的那个。 */
    private int freeSlot() {
        int oldestSlot = 0;
        float oldest = -1f;
        for (int i = 0; i < POOL; i++) {
            if (t[i] < 0f) return i;
            float age = t[i] / style[i].life;
            if (age > oldest) {
                oldest = age;
                oldestSlot = i;
            }
        }
        return oldestSlot;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (engine != Global.getCombatEngine()) {
            engine.removePlugin(this);
            engine.getCustomData().remove(KEY);
            return;
        }
        if (engine.isPaused() || alive <= 0) return;
        int n = 0;
        for (int i = 0; i < POOL; i++) {
            if (t[i] < 0f) continue;
            t[i] += amount;
            if (t[i] >= style[i].life) {
                t[i] = -1f;
                style[i] = null;
            } else {
                n++;
            }
        }
        alive = n;
    }

    private static SpriteAPI loadSprite(String key) {
        try {
            SpriteAPI sprite = Global.getSettings().getSprite(SPRITE_CATEGORY, key);
            if (sprite == null) LOG.warn(LOG_PREFIX + "找不到贴图 " + SPRITE_CATEGORY + "/" + key);
            return sprite;
        } catch (RuntimeException e) {
            LOG.warn(LOG_PREFIX + "加载贴图失败 " + SPRITE_CATEGORY + "/" + key, e);
            return null;
        }
    }

    @Override
    public void renderInWorldCoords(ViewportAPI viewport) {
        if (alive <= 0) return;
        int n = collect(viewport);
        if (n <= 0) return;
        if (!spritesTried) {
            spritesTried = true;
            coreAtlas = loadSprite("core");
            glowAtlas = loadSprite("glow");
            flashSprite = loadSprite("flash");
        }
        sortOldestFirst(n);

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            for (int k = 0; k < n; k++) drawBurst(order[k]);
        } catch (Throwable e) {
            LOG.warn(LOG_PREFIX + "渲染失败", e);
        } finally {
            GL11.glPopAttrib();
        }
    }

    /** 收集屏幕附近的爆炸。 */
    private int collect(ViewportAPI viewport) {
        int n = 0;
        for (int i = 0; i < POOL; i++) {
            if (t[i] < 0f) continue;
            cullAt.set(x[i], y[i]);
            if (!viewport.isNearViewport(cullAt, radius[i] * GLOW_OUTER / BALL_FILL)) continue;
            order[n++] = i;
        }
        return n;
    }

    /** 老的先画、新的盖在上面（插入排序，数量很少）。 */
    private void sortOldestFirst(int n) {
        for (int a = 1; a < n; a++) {
            int idx = order[a];
            float age = t[idx] / style[idx].life;
            int b = a - 1;
            while (b >= 0 && t[order[b]] / style[order[b]].life < age) {
                order[b + 1] = order[b];
                b--;
            }
            order[b + 1] = idx;
        }
    }

    private void drawBurst(int i) {
        Style s = style[i];
        float life = s.life;
        float ti = t[i];
        float r = radius[i];
        float growEnd = T_GROW_END * life;
        float crescentStart = growEnd + T_HOLD * life;
        float hollowEnd = T_HOLLOW_END * life;
        float fadeStart = T_FADE_START * life;
        float flashEnd = T_FLASH_END * life;
        float flashFade = T_FLASH_FADE * life;

        // 长大：从 0.65 倍缓出到 1 倍
        float kg = clamp01(ti / growEnd);
        float growSize = lerp(0.65f, 1f, 1f - (1f - kg) * (1f - kg) * (1f - kg)) * r;

        // 帧位置：长大和停留阶段停在第 0 帧，然后镂空、收尾
        float size = r, fpos;
        if (ti < growEnd) {
            size = growSize;
            fpos = 0f;
        } else if (ti < crescentStart) {
            fpos = 0f;
        } else if (ti < hollowEnd) {
            fpos = (ti - crescentStart) / (hollowEnd - crescentStart) * HOLLOW_LAST;
        } else {
            float k = Math.min(1f, (ti - hollowEnd) / (life - hollowEnd));
            fpos = HOLLOW_LAST + k * (FRAMES - 1 - HOLLOW_LAST);
        }
        float bright = 1f;
        if (ti > fadeStart) bright = Math.max(0f, 1f - (ti - fadeStart) / (life - fadeStart));

        // 相邻两帧交叉淡化，避免跳帧感
        int f0 = Math.min(FRAMES - 1, (int) fpos);
        float w = Math.min(1f, fpos - f0);
        boolean next = f0 + 1 < FRAMES && w > 0f;
        int fa = next ? f0 + 1 : f0;
        float aTop = bright * (1f - w);
        float half = size / BALL_FILL;
        float ang = facing[i];

        drawLayer(glowAtlas, GRID, i, half * GLOW_CROP, ang, s.glow,
                f0, aTop * s.glowAlpha, fa, next ? bright * w * s.glowAlpha : 0f);
        drawLayer(coreAtlas, GRID, i, half * CORE_CROP, ang, s.core,
                fa, bright, f0, next ? aTop : 0f);

        // 开头白闪（不旋转）
        if (!noFlash[i] && ti < flashFade) {
            float a = ti < flashEnd ? 1f : 1f - (ti - flashEnd) / (flashFade - flashEnd);
            drawLayer(flashSprite, 1, i, growSize / FLASH_FILL, 0f, s.flash,
                    0, a * FLASH_ALPHA, 0, 0f);
        }
    }

    /** 同一层的两帧共享一次纹理绑定；各爆炸仍按原叠加顺序逐个画完。 */
    private void drawLayer(SpriteAPI texture, int grid, int i, float half, float angleDeg, Color color,
                           int firstCell, float firstAlpha, int secondCell, float secondAlpha) {
        if (texture == null || (firstAlpha <= 0.003f && secondAlpha <= 0.003f)) return;
        float cw = texture.getTextureWidth() / grid;
        float vMax = texture.getTextureHeight();
        float ch = vMax / grid;
        double angle = Math.toRadians(angleDeg);
        float cs = (float) Math.cos(angle) * half, sn = (float) Math.sin(angle) * half;
        texture.bindTexture();
        GL11.glBegin(GL11.GL_QUADS);
        try {
            quad(firstCell, grid, x[i], y[i], cs, sn, color, firstAlpha, cw, ch, vMax);
            quad(secondCell, grid, x[i], y[i], cs, sn, color, secondAlpha, cw, ch, vMax);
        } finally {
            GL11.glEnd();
        }
    }

    private static void quad(int cell, int grid, float cx, float cy, float cs, float sn, Color c,
                             float alpha, float cw, float ch, float vMax) {
        if (alpha <= 0.003f) return;
        int col = cell % grid, row = cell / grid;
        float u0 = col * cw, u1 = u0 + cw;
        float v0 = vMax - row * ch, v1 = v0 - ch;

        GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, Math.min(1f, alpha));
        GL11.glTexCoord2f(u0, v0);
        GL11.glVertex2f(cx - cs - sn, cy - sn + cs);
        GL11.glTexCoord2f(u1, v0);
        GL11.glVertex2f(cx + cs - sn, cy + sn + cs);
        GL11.glTexCoord2f(u1, v1);
        GL11.glVertex2f(cx + cs + sn, cy + sn - cs);
        GL11.glTexCoord2f(u0, v1);
        GL11.glVertex2f(cx - cs + sn, cy - sn - cs);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    private static float lerp(float a, float b, float k) {
        return a + (b - a) * k;
    }
}
