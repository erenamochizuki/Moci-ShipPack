package data.scripts.visual;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import java.util.EnumSet;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 月牙爆炸：白热火球迅速张开，随后从一侧被“咬”成越来越细的月牙，最后碎成一圈火星散去。
 * 六帧贴图取自机战 V 原作动画（graphics/fx/Moci_crescent_burst.png，3×2 图集），按寿命逐帧交叉淡化播放。
 * <p>
 * 用法：{@link #spawn(CombatEngineAPI, Vector2f, float, float)}。第一次调用时自动挂到当前战斗引擎上，
 * 不需要在 settings.json 的 plugins 里注册（贴图在 graphics 的 mociCrescentBurst 分类里）。
 */
public final class Moci_CrescentBurstFx extends BaseCombatLayeredRenderingPlugin {
    private static final String KEY = "Moci_CrescentBurstFx";
    private static final EnumSet<CombatEngineLayers> LAYERS = EnumSet.of(CombatEngineLayers.ABOVE_PARTICLES);
    private static final int POOL = 128;
    // 图集：3 列 2 行，每格 128 像素；火球直径约 102 像素，即格子半宽的 0.8
    private static final int COLS = 3, FRAMES = 6;
    private static final float BALL_FILL = 0.8f;
    // 时间线（占寿命的比例）：先从 0.55 倍长到原大小，第 0 帧停一下，再依次播到最后一帧并淡出
    private static final float GROW_END = 0.14f, PLAY_START = 0.18f, FADE_START = 0.82f;

    private final CombatEngineAPI engine;
    private final float[] x = new float[POOL], y = new float[POOL], radius = new float[POOL];
    private final float[] age = new float[POOL], life = new float[POOL], spin = new float[POOL];
    private final boolean[] mirror = new boolean[POOL];
    private int alive;
    private SpriteAPI atlas;
    private boolean spriteTried;

    private Moci_CrescentBurstFx(CombatEngineAPI engine) {
        this.engine = engine;
        for (int i = 0; i < POOL; i++) age[i] = -1f;
    }

    /**
     * 生成一个月牙爆炸。
     *
     * @param at       中心（世界坐标，会复制一份）
     * @param radius   火球半径
     * @param lifetime 总时长（秒）
     */
    public static void spawn(CombatEngineAPI engine, Vector2f at, float radius, float lifetime) {
        if (engine == null || at == null || !(radius > 0f) || !(lifetime > 0f)) return;
        get(engine).add(at, radius, lifetime);
    }

    private static Moci_CrescentBurstFx get(CombatEngineAPI engine) {
        Object o = engine.getCustomData().get(KEY);
        if (o instanceof Moci_CrescentBurstFx && ((Moci_CrescentBurstFx) o).engine == engine) {
            return (Moci_CrescentBurstFx) o;
        }
        Moci_CrescentBurstFx fx = new Moci_CrescentBurstFx(engine);
        engine.getCustomData().put(KEY, fx);
        engine.addLayeredRenderingPlugin(fx);
        return fx;
    }

    private void add(Vector2f at, float r, float lifetime) {
        // 有空位用空位，没有就顶掉进度最靠后的那个
        int slot = -1;
        float oldest = -1f;
        for (int i = 0; i < POOL; i++) {
            if (age[i] < 0f) {
                slot = i;
                break;
            }
            float k = age[i] / life[i];
            if (k > oldest) {
                oldest = k;
                slot = i;
            }
        }
        if (age[slot] < 0f) alive++;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        x[slot] = at.x;
        y[slot] = at.y;
        radius[slot] = r;
        age[slot] = 0f;
        life[slot] = lifetime;
        spin[slot] = random.nextFloat() * 360f;
        mirror[slot] = random.nextBoolean();
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return LAYERS; }
    // 爆炸散在整个战场上，自己按视口逐个剔除
    @Override public float getRenderRadius() { return Float.MAX_VALUE; }
    @Override public boolean isExpired() { return engine != Global.getCombatEngine(); }

    @Override
    public void advance(float amount) {
        if (engine.isPaused() || alive <= 0) return;
        int n = 0;
        for (int i = 0; i < POOL; i++) {
            if (age[i] < 0f) continue;
            age[i] += amount;
            if (age[i] >= life[i]) age[i] = -1f;
            else n++;
        }
        alive = n;
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (alive <= 0) return;
        if (!spriteTried) {
            spriteTried = true;
            atlas = Global.getSettings().getSprite("mociCrescentBurst", "atlas");
        }
        float alpha = viewport.getAlphaMult();
        if (atlas == null || alpha <= 0f) return;
        Vector2f at = new Vector2f();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            atlas.bindTexture();
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < POOL; i++) {
                if (age[i] < 0f) continue;
                at.set(x[i], y[i]);
                if (!viewport.isNearViewport(at, radius[i] * 1.3f)) continue;
                drawBurst(i, alpha);
            }
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
        }
    }

    private void drawBurst(int i, float alpha) {
        float k = age[i] / life[i];
        float grow = Math.min(1f, k / GROW_END);
        float scale = 0.55f + 0.45f * (1f - (1f - grow) * (1f - grow) * (1f - grow)) + 0.12f * k;
        float pos = k <= PLAY_START ? 0f : (k - PLAY_START) / (1f - PLAY_START) * (FRAMES - 1);
        int f0 = Math.min(FRAMES - 1, (int) pos);
        float w = Math.min(1f, pos - f0);
        float fade = k <= FADE_START ? 1f : Math.max(0f, 1f - (k - FADE_START) / (1f - FADE_START));
        float half = radius[i] * scale / BALL_FILL;
        // 相邻两帧交叉淡化，避免跳帧感
        cell(i, f0, half, alpha * fade * (1f - w));
        if (f0 + 1 < FRAMES && w > 0f) cell(i, f0 + 1, half, alpha * fade * w);
    }

    private void cell(int i, int frame, float half, float a) {
        if (a <= 0.003f) return;
        float tw = atlas.getTextureWidth(), th = atlas.getTextureHeight();
        float cw = tw / COLS, ch = th / 2f;
        int col = frame % COLS, row = frame / COLS;
        float u0 = col * cw, u1 = u0 + cw;
        // 贴图的 v 从下往上数：第 0 行在图片顶端
        float v0 = th - row * ch, v1 = v0 - ch;
        if (mirror[i]) {
            float t = u0;
            u0 = u1;
            u1 = t;
        }
        double angle = Math.toRadians(spin[i]);
        float cs = (float) Math.cos(angle) * half, sn = (float) Math.sin(angle) * half;
        float cx = x[i], cy = y[i];
        GL11.glColor4f(1f, 1f, 1f, Math.min(1f, a));
        GL11.glTexCoord2f(u0, v0);
        GL11.glVertex2f(cx - cs - sn, cy - sn + cs);
        GL11.glTexCoord2f(u1, v0);
        GL11.glVertex2f(cx + cs - sn, cy + sn + cs);
        GL11.glTexCoord2f(u1, v1);
        GL11.glVertex2f(cx + cs + sn, cy + sn - cs);
        GL11.glTexCoord2f(u0, v1);
        GL11.glVertex2f(cx - cs + sn, cy - sn - cs);
    }
}
