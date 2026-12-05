package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.BeamEffectPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EmpArcEntityAPI;
import com.fs.starfarer.api.combat.EmpArcEntityAPI.EmpArcParams;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.impl.combat.dweller.RiftLightningEffect;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.concurrent.ThreadLocalRandom;

/** 九条原生射线各自计时并生成开火电弧。 */
public final class Moci_GravityBlastRayEffect implements BeamEffectPlugin {
    // 每束独立计时，单位为战斗秒；概率为 0～1，每次成功只生成一条电弧。
    private static final double ARC_INTERVAL = 0.10;
    private static final float ARC_CHANCE = 0.25f;
    // 以下取自原版 AbyssalGlareEffect 的开火电弧。距离和宽度均为战斗单位。
    private static final float MIN_RAY_LENGTH = 100f; // 有效长度必须大于此值
    private static final float MISS_RANGE_FRACTION = 0.9f; // 未命中时至少展开到射程的九成
    private static final float ARC_WIDTH = 80f, CORE_WIDTH = 40f; // 电弧总宽、亮芯宽
    private static final float SEGMENT_LENGTH_MULT = 8f, ZIGZAG_REDUCTION = 0.15f; // 折线段长度倍率、弯折收敛系数
    private static final float FADE_DISTANCE = 50f, MIN_FADE_MULT = 10f; // 起点渐入距离，同时最多占全长的 1/10
    private static final float FLICKER_RATE_MULT = 0.3f; // 闪烁速率倍率
    private static final float BRIGHT_LENGTH = 300f, MAX_BRIGHT_FRACTION = 0.33f; // 全亮段和渐隐段各自的长度上限、占比上限
    private static final float MIN_TRAVEL_TIME = 0.05f; // 最短传播时间（秒）；速度直接取原版 RIFT_LIGHTNING_SPEED
    private static final Color FRINGE = new Color(125, 147, 255); // 蓝紫外缘，沿用原版电弧的不透明度
    private static final Color CORE = new Color(210, 246, 255);   // 冰白亮芯

    private double arcElapsed;

    @Override
    public void advance(float amount, CombatEngineAPI engine, BeamAPI beam) {
        if (engine.isPaused() || beam == null || beam.getSource() == null) return;
        WeaponAPI weapon = beam.getWeapon();
        if (weapon == null) return;

        // 扳机属于武器。蓄力时引擎已创建射线，只在实际满功率发射时进行电弧判定。
        if (!weapon.isFiring() || weapon.isDisabled() || weapon.getCooldownRemaining() > 0f
                || beam.getBrightness() < 1f) {
            arcElapsed = 0;
            return;
        }
        if (!(amount > 0f) || !Float.isFinite(amount)) return;
        arcElapsed += Math.min(amount, weapon.getSpec().getBurstDuration());
        int checks = (int) ((arcElapsed + 1e-7) / ARC_INTERVAL);
        if (checks == 0) return;
        arcElapsed = Math.max(0, arcElapsed - checks * ARC_INTERVAL);
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < checks; i++) {
            if (random.nextFloat() < ARC_CHANCE) spawnFiringArc(engine, beam);
        }
    }

    private static void spawnFiringArc(CombatEngineAPI engine, BeamAPI beam) {
        Vector2f from = beam.getFrom();
        // 与原版一样，取上一帧碰撞端点和本帧束尾中距炮口较近的一个。
        Vector2f to = beam.getRayEndPrevFrame();
        float length = Misc.getDistance(from, to);
        Vector2f currentEnd = beam.getTo();
        float currentLength = Misc.getDistance(from, currentEnd);
        if (currentLength < length) {
            to = currentEnd;
            length = currentLength;
        }
        if (!(length > MIN_RAY_LENGTH) || !Float.isFinite(length)) return;
        if (beam.getDamageTarget() == null && length < beam.getWeapon().getRange() * MISS_RANGE_FRACTION) return;
        FogOfWarAPI fog = engine.getFogOfWar(0);
        if (fog != null && (!fog.isVisible(from) || !fog.isVisible(to))) return;

        EmpArcParams params = new EmpArcParams();
        params.segmentLengthMult = SEGMENT_LENGTH_MULT;
        params.zigZagReductionFactor = ZIGZAG_REDUCTION;
        params.fadeOutDist = FADE_DISTANCE;
        params.minFadeOutMult = MIN_FADE_MULT;
        params.flickerRateMult = FLICKER_RATE_MULT;
        float fraction = Math.min(MAX_BRIGHT_FRACTION, BRIGHT_LENGTH / length);
        params.brightSpotFullFraction = fraction;
        params.brightSpotFadeFraction = fraction;
        params.movementDurOverride = Math.max(MIN_TRAVEL_TIME, length / RiftLightningEffect.RIFT_LIGHTNING_SPEED);

        ShipAPI ship = beam.getSource();
        EmpArcEntityAPI arc = engine.spawnEmpArcVisual(from, ship, to, ship, ARC_WIDTH, FRINGE, CORE, params);
        arc.setCoreWidthOverride(CORE_WIDTH);
        arc.setRenderGlowAtStart(false);
        arc.setFadedOutAtStart(true);
        arc.setSingleFlickerMode(true);
    }
}
