package data.scripts.weapons.beam;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import org.boxutil.manager.CombatRenderingManager;
import org.boxutil.units.standard.entity.FlareEntity;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/**
 * 波动炮充能时炮口的光，沿用旧版（已删除的 Moci_WaveMotionGunChargeEffect，见 git 历史）的做法和参数：
 * 充能 0–0.5 是一团越来越大、越来越亮的橙色光球；0.5 起换成横在炮口的扁平光晕（宽高 10:1），
 * 越来越大，颜色从橙黄渐变到蓝白再到深蓝；0.7 起每 0.25 秒从炮口放出一道电弧，开火后随亮度
 * 降到 0.7 逐渐变细变暗。点火时光晕撤掉，炮口向四周溅出一圈白色粒子。
 * （旧版还有被吸进炮口的粒子和光带，2026-12-05 按用户意见去掉了。）
 */
final class Moci_WaveMotionGunChargeFx {
    private static final float GLOW_END = 0.5f;           // 光球阶段结束、光晕出现
    private static final float FLARE_FAST = 0.8f;         // 光晕从缓慢变大转为急剧变大
    private static final float ARC_START = 0.7f;
    private static final float FLARE_SIZE_MIN = 8f, FLARE_SIZE_MAX = 32f;
    private static final Color ORANGE = new Color(255, 180, 80, 255);
    private static final Color BLUE_WHITE = new Color(150, 200, 255, 200);
    private static final Color FINAL_BLUE = new Color(100, 150, 255, 255);
    private static final float ARC_INTERVAL = 0.25f;
    private static final float ARC_SPREAD = 300f;
    private static final float ARC_THICKNESS_MIN = 10f, ARC_THICKNESS_MAX = 30f;
    private static final float ARC_NEAR_MIN = 25f, ARC_NEAR_MAX = 50f, ARC_FAR_MIN = 75f, ARC_FAR_MAX = 150f;
    private static final int SPLASH_COUNT = 120;
    private static final Vector2f ZERO = new Vector2f();

    private FlareEntity flare;
    private float arcTimer;

    /**
     * @param level   充能等级；点火后为光束亮度
     * @param ignited 是否已点火
     */
    void advance(float amount, CombatEngineAPI engine, Vector2f muzzle, float facing, float level, boolean ignited) {
        if (!ignited && level > 0f) {
            if (level < GLOW_END) {
                glow(engine, muzzle, level);
            } else {
                if (flare == null || flare.hasDelete()) flare = createFlare(muzzle, facing);
                updateFlare(muzzle, facing, level);
            }
        } else {
            clear();
        }
        if (level >= ARC_START) {
            arcTimer += amount;
            if (arcTimer >= ARC_INTERVAL) {
                arcTimer -= ARC_INTERVAL;
                arc(engine, muzzle, facing, level, ignited);
            }
        } else {
            arcTimer = 0f;
        }
    }

    /** 点火：撤掉光晕，向四周溅出白色粒子。 */
    void ignite(CombatEngineAPI engine, Vector2f muzzle, Vector2f shipVelocity) {
        clear();
        for (int i = 0; i < SPLASH_COUNT; i++) {
            float angle = MathUtils.getRandomNumberInRange(0f, 360f);
            float speed = MathUtils.getRandomNumberInRange(250f, 500f);
            Vector2f velocity = MathUtils.getPointOnCircumference(shipVelocity, speed, angle);
            float size = MathUtils.getRandomNumberInRange(FLARE_SIZE_MAX * 0.1f, FLARE_SIZE_MAX * 0.2f);
            engine.addSmoothParticle(muzzle, velocity, size, MathUtils.getRandomNumberInRange(0.8f, 1.5f),
                    MathUtils.getRandomNumberInRange(0.3f, 0.6f), Color.WHITE);
        }
    }

    void clear() {
        if (flare != null && !flare.hasDelete()) flare.delete();
        flare = null;
    }

    private static void glow(CombatEngineAPI engine, Vector2f muzzle, float level) {
        float progress = level / GLOW_END;
        engine.addSmoothParticle(muzzle, ZERO, FLARE_SIZE_MIN * 2f * progress, 1f + 4f * progress, 0.1f, ORANGE);
    }

    private static FlareEntity createFlare(Vector2f muzzle, float facing) {
        FlareEntity f = new FlareEntity();
        f.setLocation(muzzle);
        f.setFacingScale(MathUtils.clampAngle(facing + 90f), 1f, 1f);
        f.setSize(FLARE_SIZE_MIN * 10f, FLARE_SIZE_MIN);
        f.setSmoothDisc();
        f.setFringeColor(ORANGE);
        f.setCoreColor(Color.WHITE);
        f.setCoreAlpha(1f);
        f.setFringeAlpha(1f);
        f.setAdditiveBlend();
        f.setFlick(true);
        f.setFlickWhenPaused(false);
        f.setFlickMixValue(0.8f);
        f.setNoisePower(0.33f);
        f.setGlowPower(1f);
        f.setLayer(CombatEngineLayers.ABOVE_PARTICLES_LOWER);
        f.setGlobalTimer(0f, 8192f, 2f);
        CombatRenderingManager.addEntity(f);
        return f;
    }

    private void updateFlare(Vector2f muzzle, float facing, float level) {
        if (flare == null || flare.hasDelete()) return;
        float size;
        Color fringe;
        float alpha;
        if (level < FLARE_FAST) {
            float k = (level - GLOW_END) / (FLARE_FAST - GLOW_END);
            size = FLARE_SIZE_MIN + (FLARE_SIZE_MAX - FLARE_SIZE_MIN) * k * 0.5f;
            fringe = mix(ORANGE, BLUE_WHITE, k);
            alpha = 0.6f + 0.3f * k;
        } else {
            float k = (level - FLARE_FAST) / (1f - FLARE_FAST);
            size = FLARE_SIZE_MIN + (FLARE_SIZE_MAX - FLARE_SIZE_MIN) * (0.5f + 0.5f * k);
            fringe = mix(BLUE_WHITE, FINAL_BLUE, k);
            alpha = 0.9f + 0.1f * k;
        }
        flare.setSize(size * 10f, size);
        flare.setFringeColor(fringe);
        flare.setFringeAlpha(alpha);
        flare.setCoreAlpha(Math.min(1f, alpha + 0.2f));
        flare.setLocation(muzzle);
        flare.setFacingScale(MathUtils.clampAngle(facing + 90f), 1f, 1f);
    }

    private static void arc(CombatEngineAPI engine, Vector2f muzzle, float facing, float level, boolean ignited) {
        // 充能时满强度；开火后亮度从 1 降到 0.7 时减弱到 0，而且只落在近处
        float strength = ignited ? Math.max(0f, (level - ARC_START) / (1f - ARC_START)) : 1f;
        if (strength <= 0.01f) return;
        float near = MathUtils.getRandomNumberInRange(ARC_NEAR_MIN, ARC_NEAR_MAX);
        float far = ignited ? near : MathUtils.getRandomNumberInRange(ARC_FAR_MIN, ARC_FAR_MAX);
        float distance = MathUtils.getRandomNumberInRange(near, far);
        float angle = facing + MathUtils.getRandomNumberInRange(-ARC_SPREAD * 0.5f, ARC_SPREAD * 0.5f);
        Vector2f end = MathUtils.getPointOnCircumference(muzzle, distance, angle);
        Color base = !ignited && level < FLARE_FAST ? ORANGE : FINAL_BLUE;
        Color fringe = new Color(base.getRed(), base.getGreen(), base.getBlue(), (int) (base.getAlpha() * strength));
        Color core = new Color(255, 255, 255, (int) (255 * strength));
        float thickness = ARC_THICKNESS_MIN + (ARC_THICKNESS_MAX - ARC_THICKNESS_MIN) * strength;
        engine.spawnEmpArcVisual(muzzle, null, end, null, thickness, fringe, core);
    }

    private static Color mix(Color a, Color b, float k) {
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * k),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * k),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * k));
    }
}
