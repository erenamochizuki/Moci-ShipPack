package data.scripts.weapons.misc;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.OnFireEffectPlugin;
import com.fs.starfarer.api.combat.OnHitEffectPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import com.fs.starfarer.api.impl.combat.BreachOnHitEffect;
import data.scripts.everyframe.Moci_ExcelsiorTrails;
import data.subsystems.excelsior.Moci_ExcelsiorManeuvers;
import data.subsystems.excelsior.Moci_ExcelsiorMomentum;
import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.RippleDistortion;
import org.lazywizard.lazylib.MathUtils;
import org.lazywizard.lazylib.combat.entities.SimpleEntity;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/**
 * 崇高无匹（{@code Moci_excelsior}）六档幅能分流主武器的开火换弹与命中效果插件。
 *
 * <p><b>核心实现机制（“空壳触发弹 -> 瞬间移除并替换为实弹”）</b>：
 * <ol>
 *     <li>舰船上真正安装的只有两把 0 幅能消耗的实体触发器武器（加农炮 {@link #RAIL} 与机枪 {@link #ROTARY}）。</li>
 *     <li>两把武器射出的是无碰撞、全透明的“一次性触发弹”（{@code Moci_excelsiorcannon_shot.proj} /
 *         {@code Moci_excelsiormg_shot.proj}），这两个 {@code .proj} 上绑定了本类的 {@code onFireEffect}。</li>
 *     <li>在 {@link #onFire} 被触发的瞬间，代码先 {@code engine.removeEntity(trigger)} 删掉这颗空壳触发弹，
 *         再根据舰船当前幅能与击杀激励算出档位（0～5），用 {@code engine.spawnProjectile} 射出对应档位的真正实弹，
 *         并在射出后<b>扣除</b>舰船已有幅能（{@code decreaseFlux}），实现“消耗蓄积幅能强化火力”的玩法。</li>
 *     <li>六档真正实弹（{@code *_shot_0.proj} ～ {@code *_shot_60.proj}）上绑定了本类的 {@code onHitEffect}，
 *         命中时回调 {@link #onHit} 结算加农炮 EMP 电弧、机枪真实削甲以及护盾/船体粒子与音效。</li>
 * </ol>
 *
 * <p>配合说明：开火前的实时射程圈、提前量准星与 AI 射程同步，由独立的
 * {@link Moci_ExcelsiorSight}（{@code EveryFrameWeaponEffectPlugin}）负责，避免与本类合并造成引擎重复调用 {@code onFire}。
 */
public class Moci_FluxShuntOnFireEffect implements OnFireEffectPlugin, OnHitEffectPlugin {
    /** 左侧磁轨加农炮（实体触发器武器）ID。 */
    public static final String RAIL = "Moci_excelsiorcannon";
    /** 右侧转管机枪（实体触发器武器）ID。 */
    public static final String ROTARY = "Moci_excelsiormg";
    /** 加农炮高档位开火/命中时生成的蓝紫色蒸汽星云颜色。 */
    private static final Color VAPOR = new Color(65, 91, 152, 88);
    /** 机枪高档位开火/命中时生成的焦红烟尘星云颜色。 */
    private static final Color ASH = new Color(146, 69, 40, 68);

    /**
     * 根据舰船当前蓄积的幅能值，换算基础发射档位（0～5）。
     *
     * <p>档位阈值：0 档（&lt;400）、1 档（&gt;=400）、2 档（&gt;=1200）、
     * 3 档（&gt;=2400）、4 档（&gt;=4000）、5 档（&gt;=6000）。
     *
     * @param flux 舰船当前幅能点数
     * @return 基础幅能档位（{@code 0..5}）
     */
    public static int tier(float flux) {
        if (flux >= 6000f) return 5;
        if (flux >= 4000f) return 4;
        if (flux >= 2400f) return 3;
        if (flux >= 1200f) return 2;
        return flux >= 400f ? 1 : 0;
    }

    /**
     * 挂载在舰船上的机枪破盾增伤监听器（每艘船只挂一个实例，仅对六档机枪实弹生效）。
     *
     * <p>用于在伤害结算阶段为机枪实弹的“击盾伤害”叠加一笔固定破盾附伤（20～80，随档位递增），
     * 同时不改动弹丸原有的 EMP 伤害数值。
     */
    public static final class ShieldBreaker implements DamageDealtModifier {
        /** 伤害修正条目的唯一来源键。 */
        private static final String BONUS = "Moci_excelsior_rotary_shield";

        @Override
        public String modifyDamageDealt(Object param, CombatEntityAPI target, DamageAPI damage,
                                        Vector2f point, boolean shieldHit) {
            // 仅在命中护盾且伤害来源为实弹时介入
            if (!shieldHit || !(param instanceof DamagingProjectileAPI shot)) return null;
            String id = shot.getProjectileSpecId();
            Moci_ExcelsiorBand band = Moci_ExcelsiorBand.fromRound(id);
            // 过滤掉非崇高无匹实弹及加农炮实弹，只增强六档机枪实弹
            if (band == null || !band.isRotaryRound(id)) return null;
            float base = damage.getBaseDamage();
            if (base <= 0f) return null;
            // 通过等价倍率把固定破盾附伤（band.shieldBonus()）叠加到基础伤害上，
            // 这样会先于其他乘法修正生效，且不会连带放大弹丸的 EMP 伤害。
            damage.getModifier().modifyMult(BONUS, 1f + band.shieldBonus() / base);
            return BONUS;
        }
    }

    /**
     * 武器开火回调：拦截并销毁空壳触发弹，按当前幅能与击杀激励档位生成真正实弹、扣除幅能并播放枪口特效。
     *
     * @param trigger 实体武器射出的不可见触发弹
     * @param weapon  触发本次开火的实体武器实例
     * @param engine  当前战斗引擎
     */
    @Override
    public void onFire(DamagingProjectileAPI trigger, WeaponAPI weapon, CombatEngineAPI engine) {
        if (trigger == null || weapon == null || trigger.getSource() == null) return;
        ShipAPI ship = trigger.getSource();
        boolean rotary = ROTARY.equals(weapon.getId());
        if (!rotary && !RAIL.equals(weapon.getId())) return;

        // 关键防递归检查：只处理两把武器的无害触发弹（*_shot），
        // 绝不重复拦截由下方 spawnProjectile 借用同一武器槽位生成的六档实弹（*_shot_0 ~ *_shot_60）。
        if (!(weapon.getId() + "_shot").equals(trigger.getProjectileSpecId())) return;

        // 1. 开火瞬间立刻移除不可见的触发弹
        engine.removeEntity(trigger);

        // 2. 若舰船正处于眼镜蛇掉头机动（COBRA）过程中，直接吞掉本次开火不射出实弹
        if (Moci_ExcelsiorManeuvers.turning(ship)) return;

        // 3. 计算本次发射档位与扣费档位：
        //    - paid：按舰船当前幅能算出的基础档位（0..5）
        //    - level：叠加击杀激励（最多 +2 档，封顶 5 档）后的实际发射档位
        //    - chargeTier：计算幅能消耗用的档位（击杀激励溢出 5 档的部分会转为降耗）
        int paid = tier(ship.getCurrFlux());
        int level = Moci_ExcelsiorMomentum.firingTier(ship, paid);
        int chargeTier = Moci_ExcelsiorMomentum.costTier(ship, paid);
        Moci_ExcelsiorBand band = Moci_ExcelsiorBand.at(level);

        // 4. 计算枪口坐标与真实射角：
        //    注意：BALLISTIC_AS_BEAM 类型的触发弹在刚生成、首帧更新前 getFacing() 可能报告为 0，
        //    因此这里不取触发弹朝向，而是直接用武器当前朝向 weapon.getCurrAngle()（机枪再补上散布抖动）。
        Vector2f mouth = new Vector2f(weapon.getFirePoint(0));
        float spread = rotary ? weapon.getCurrSpread() * .5f : 0f;
        float angle = weapon.getCurrAngle() + (rotary ? MathUtils.getRandomNumberInRange(-spread, spread) : 0f);

        // 机枪首次开火时确保舰船已挂载破盾增伤监听器
        if (rotary && !ship.hasListenerOfClass(ShieldBreaker.class)) ship.addListener(new ShieldBreaker());

        // 5. 生成真正对应档位的实弹（传入本武器对象以继承舰船/武器加成；spawnProjectile 不会再次触发武器本身开火）
        CombatEntityAPI round = engine.spawnProjectile(ship, weapon, band.weaponId(rotary),
                mouth, angle, ship.getVelocity());
        if (!(round instanceof DamagingProjectileAPI shot)) return;

        // 6. 参考 SWP 崇高机制：生成实弹后，从舰船当前幅能中扣除对应计费档位的幅能（“花幅能打强弹”）
        float cost = Moci_ExcelsiorBand.at(chargeTier).cost(rotary);
        if (cost > 0f) ship.getFluxTracker().decreaseFlux(cost);

        // 7. 联动舰体灯效与弹道尾迹：
        //    - 加农炮开火时通知机动子系统触发对应档位的舰体发光反馈
        //    - 把新生成的实弹交给尾迹脚本追踪绘制
        if (!rotary) Moci_ExcelsiorManeuvers.railFired(ship, engine, band);
        Moci_ExcelsiorTrails.track(engine, shot, rotary, band);

        // 8. 播放对应档位的开火音效
        Vector2f velocity = ship.getVelocity();
        Global.getSoundPlayer().playSound(band.discharge(rotary), 1f, rotary ? .76f : .96f, mouth, velocity);

        // 9. 屏幕外裁剪：仅当枪口在视口附近时才生成纯视觉粒子与扭曲，节省性能
        if (!engine.getViewport().isNearViewport(mouth, 210f)) return;
        Color fringe = band.color(rotary);
        Color core = band.core(rotary);
        float size = rotary ? 9f + 1.4f * level : (19f + 5f * level) * band.cannonScale(shot);

        // 加农炮额外绘制轴向闪光、侧向喷流与散射火光
        if (!rotary) cannonFlash(engine, mouth, velocity, angle, size, level, fringe, core);
        // 通用枪口核心高亮闪光与外圈柔光
        engine.addHitParticle(mouth, velocity, size, .92f, rotary ? .05f : .088f, core);
        engine.addSmoothParticle(mouth, velocity, size * 2.2f, .44f, rotary ? .082f : .135f, fringe);

        // 2 档及以上额外喷出一股沿射向飘散的蒸汽/烟尘星云
        if (level >= 2) {
            Vector2f vent = MathUtils.getPointOnCircumference(velocity, 78f, angle);
            engine.addNebulaParticle(mouth, vent, size * .65f, 1.75f, .08f, .1f,
                    rotary ? .16f : .31f, rotary ? ASH : VAPOR);
        }

        // 10. 按六个档位逐级增强枪口火花、电弧与空间波纹（枪口电弧纯视觉，不附带额外 EMP 伤害）
        switch (band) {
            case NEEDLE -> sparks(engine, mouth, velocity, angle, 6f, rotary ? 1 : 3, 185f, core);
            case FLASH -> sparks(engine, mouth, velocity, angle, 31f, rotary ? 3 : 9, 270f, fringe);
            case SPLIT, HELIX -> {
                // 2/3 档向枪口两侧分叉喷射对称火花束
                float split = band == Moci_ExcelsiorBand.SPLIT ? 27f : 86f;
                for (int side = -1; side <= 1; side += 2) {
                    sparks(engine, mouth, velocity, angle + side * split, 7f, rotary ? 2 : 6, 238f, fringe);
                }
            }
            case ARC, SURGE -> {
                // 4/5 档：密集火花 + 枪口放电电弧；满档加农炮额外生成空间波纹与大角度侧喷火花
                boolean surge = band == Moci_ExcelsiorBand.SURGE;
                sparks(engine, mouth, velocity, angle, surge ? 64f : 25f, rotary ? 4 : 14, 318f, core);
                if (!rotary) {
                    cannonMuzzleArcs(engine, ship, mouth, surge, fringe, core);
                } else if (surge) {
                    Vector2f tip = MathUtils.getPointOnCircumference(mouth, 18f, angle);
                    var arc = engine.spawnEmpArcVisual(mouth, null, tip, null, .8f, fringe, core);
                    arc.setRenderGlowAtEnd(false);
                    arc.setSingleFlickerMode(true);
                }
                if (!rotary && surge) {
                    ripple(mouth, velocity, size * 2.12f, 6.5f);
                    for (int side = -1; side <= 1; side += 2) {
                        sparks(engine, mouth, velocity, angle + side * 102f, 6f, 7, 225f, band.tail(false));
                    }
                }
            }
        }
    }

    /**
     * 实弹命中回调：由六档真实弹丸（{@code *_shot_0.proj} ～ {@code *_shot_60.proj}）触发。
     *
     * <p>包含两部分：
     * <ol>
     *     <li><b>战斗逻辑结算（即使在屏幕外也必须执行）</b>：
     *         <ul>
     *             <li>加农炮命中无盾舰船时，按发射档位对应的概率（20%～100%）在命中点再劈一道等伤的 EMP 电弧；</li>
     *             <li>机枪命中无盾舰船时，按发射档位调用采矿爆裂炮同款 {@link BreachOnHitEffect#dealArmorDamage}
     *                 附加 5～15 点无视护甲减伤的真实削甲。</li>
     *         </ul>
     *     </li>
     *     <li><b>视觉与音效表现（仅视口附近执行）</b>：根据是否击盾、武器类型和档位强弱，生成命中光斑、
     *         飞溅火花、烟尘、波纹扭曲并播放命中音效。</li>
     * </ol>
     */
    @Override
    public void onHit(DamagingProjectileAPI shot, CombatEntityAPI target, Vector2f point, boolean shieldHit,
                      ApplyDamageResultAPI result, CombatEngineAPI engine) {
        if (point == null || shot == null) return;
        String id = shot.getProjectileSpecId();
        // 从弹丸自身 ID 反查发射时的档位，不受开火后幅能变动影响
        Moci_ExcelsiorBand band = Moci_ExcelsiorBand.fromRound(id);
        if (band == null) return;
        boolean rotary = band.isRotaryRound(id);

        // 1. 战斗逻辑结算（屏幕外也必须正常结算）：
        //    - 加农炮命中无盾舰船：按档位概率触发离子炮式 EMP 电弧
        //    - 机枪命中无盾舰船：触发采矿爆裂炮同款 5..15 点真实削甲（BreachOnHitEffect.dealArmorDamage）
        if (!shieldHit && target instanceof ShipAPI targetShip) {
            if (!rotary) {
                if (MathUtils.getRandom().nextFloat() < band.arcChance()) {
                    engine.spawnEmpArc(shot.getSource(), point, targetShip, targetShip, DamageType.ENERGY,
                            shot.getDamageAmount(), shot.getEmpAmount(), 100000f, "tachyon_lance_emp_impact",
                            10f + 2f * band.ordinal(), band.color(false), Color.WHITE);
                }
            } else {
                BreachOnHitEffect.dealArmorDamage(shot, targetShip, point, band.armorDamage());
            }
        }

        // 2. 以下均为视觉与音效表现，目标在视口外时直接跳过
        if (!engine.getViewport().isNearViewport(point, 230f)) return;
        // 将档位（0..5）归一化为 0.0..1.0 的强度权重，用于平滑放大特效
        float power = band.ordinal() * .2f;
        Vector2f velocity = target == null ? new Vector2f() : target.getVelocity();
        // 命中反溅方向：沿弹丸飞行方向的反方向（+180 度）
        float angle = shot.getFacing() + 180f;
        Color tint = band.color(rotary);
        Color center = band.core(rotary);
        float scale = (rotary ? 14f : 37f * band.cannonScale(shot)) * (.72f + power);

        // 命中中心核心光斑与外围柔光
        engine.addHitParticle(point, velocity, scale, 1f, rotary ? .07f : .13f, center);
        engine.addSmoothParticle(point, velocity, scale * 2f, .53f, rotary ? .12f : .24f, tint);

        if (shieldHit) {
            // 击中护盾：向切线两侧（±83 度）甩出偏转火花
            for (int side = -1; side <= 1; side += 2) {
                sparks(engine, point, velocity, angle + side * 83f, 9f, rotary ? 2 : 6, 235f, tint);
            }
        } else {
            // 击中装甲/船体：沿反方向呈扇面爆出大量高温火花与一团烟尘星云
            sparks(engine, point, velocity, angle, 23f + 55f * power, rotary ? 2 + band.ordinal() : 5 + 2 * band.ordinal(), rotary ? 145f : 290f, center);
            engine.addNebulaParticle(point, velocity, scale, 1.6f, .08f, .13f, rotary ? .21f : .47f, rotary ? ASH : VAPOR);
        }

        // 3 档及以上（power >= 0.6）的加农炮命中时附加空间冲击波纹
        if (!rotary && power >= .6f) ripple(point, velocity, scale * 1.65f, 4f + power * 6f);

        // 播放命中音效：加农炮每发必播；高射速机枪仅按 27% 概率抽样播放，防止高频音效叠加过吵
        if (!rotary || MathUtils.getRandom().nextFloat() < .27f) {
            Global.getSoundPlayer().playSound(band.hit(shieldHit), rotary ? 1.32f : 1f,
                    rotary ? .31f : .7f, point, velocity);
        }
    }

    /**
     * 绘制加农炮专属的枪口轴向脉冲闪光与侧向排气喷流。
     *
     * <p>说明：仅生成纯视觉爆炸光效与粒子，不会生成任何伤害判定实体或额外弹丸。
     */
    private static void cannonFlash(CombatEngineAPI engine, Vector2f muzzle, Vector2f motion, float angle,
                                    float size, int level, Color fringe, Color core) {
        Vector2f tip = MathUtils.getPointOnCircumference(muzzle, size * .38f, angle);
        float duration = .05f + .011f * level;
        // 枪口前方的瞬时视觉闪爆与柔光光晕
        engine.spawnExplosion(tip, motion, fringe, size * (1.02f + .126f * level), duration);
        engine.addSmoothParticle(tip, motion, size * (2.25f + .42f * level), .22f + .022f * level, duration, fringe);
        // 沿炮口轴线向前排布 6 颗递减尺寸的核心亮点，拉出锐利的尖锥火光
        for (int i = 1; i <= 6; i++) {
            Vector2f along = MathUtils.getPointOnCircumference(tip, size * .218f * i, angle);
            engine.addHitParticle(along, motion, size * (.80f - i * .09f), .72f, duration * .78f, core);
        }
        // 2 档及以上补加两侧制退器喷流与扇形爆裂微粒
        if (level < 2) return;
        for (int side = -1; side <= 1; side += 2) {
            Vector2f flare = MathUtils.getPointOnCircumference(muzzle, .32f * size, angle + 90f * side);
            Vector2f jet = MathUtils.getPointOnCircumference(motion, 325f, angle + 112f * side);
            engine.addHitParticle(flare, jet, size * .32f, .80f, duration, core);
            engine.addSmoothParticle(flare, jet, .65f * size, .53f, duration * 1.17f, fringe);
        }
        int count = 4 + level * 3;
        for (int i = 0; i < count; i++) {
            float axis = angle + MathUtils.getRandomNumberInRange(-110f, 110f);
            Vector2f speed = MathUtils.getPointOnCircumference(motion, MathUtils.getRandomNumberInRange(90f, 430f), axis);
            engine.addHitParticle(tip, speed, size * MathUtils.getRandomNumberInRange(.065f, .134f),
                    .94f, MathUtils.getRandomNumberInRange(.10f, .26f), (i & 1) == 0 ? core : fringe);
        }
    }

    /**
     * 4/5 档加农炮开火时在枪口周围生成的随机径向放电电弧（参考 SWP 崇高表现）。
     *
     * <p>起终点均为静止的 {@link SimpleEntity}，伤害和 EMP 伤害均为 0，仅作高能放电视觉表现。
     */
    private static void cannonMuzzleArcs(CombatEngineAPI engine, ShipAPI ship, Vector2f muzzle,
                                         boolean surge, Color fringe, Color core) {
        int count = surge ? 2 : 1;
        float maxOffset = surge ? 40f : 30f;
        float maxLength = surge ? 60f : 45f;
        float thickness = surge ? 30f : 25f;
        for (int i = 0; i < count; i++) {
            float direction = (float) Math.random() * 360f;
            float offset = (float) Math.random() * maxOffset;
            float length = (float) Math.random() * maxLength;
            Vector2f start = MathUtils.getPointOnCircumference(muzzle, offset, direction);
            Vector2f end = MathUtils.getPointOnCircumference(muzzle, offset + length, direction);
            engine.spawnEmpArc(ship, start, new SimpleEntity(start), new SimpleEntity(end),
                    DamageType.ENERGY, 0f, 0f, 1000f, null, thickness, fringe, core);
        }
    }

    /** 通过 GraphicsLib 生成一圈向外扩散并衰减的空间波纹扭曲。 */
    private static void ripple(Vector2f point, Vector2f velocity, float size, float intensity) {
        RippleDistortion ring = new RippleDistortion(point, velocity);
        ring.setIntensity(intensity);
        ring.setSize(size);
        ring.fadeInSize(.13f);
        ring.fadeOutIntensity(.21f);
        DistortionShader.addDistortion(ring);
    }

    /**
     * 在指定位置沿给定中心方向与张角随机洒出一簇高速火花粒子。
     *
     * @param engine   战斗引擎
     * @param point    粒子生成坐标
     * @param motion   基础继承速度（例如舰船或目标速度）
     * @param axis     喷射中心方向角（度）
     * @param arc      左右随机偏角上限（度）
     * @param count    火花数量
     * @param speed    相对喷射最大速率
     * @param color    火花颜色
     */
    private static void sparks(CombatEngineAPI engine, Vector2f point, Vector2f motion, float axis, float arc,
                               int count, float speed, Color color) {
        for (int i = 0; i < count; i++) {
            float a = axis + MathUtils.getRandomNumberInRange(-arc, arc);
            float v = speed * MathUtils.getRandomNumberInRange(.35f, 1f);
            Vector2f velocity = MathUtils.getPointOnCircumference(motion, v, a);
            engine.addHitParticle(point, velocity, MathUtils.getRandomNumberInRange(1.4f, 3.6f), .91f,
                    MathUtils.getRandomNumberInRange(.07f, .21f), color);
        }
    }
}
