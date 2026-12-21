package data.scripts.weapons.misc;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import data.subsystems.excelsior.Moci_ExcelsiorMomentum;

/**
 * 崇高无匹（{@code Moci_excelsior}）主武器的动态瞄具与装配提示同步插件。
 *
 * <p>本类承担两项职责：
 * <ol>
 *     <li><b>启动期生成武器高亮提示</b>：由 {@link #loadTooltips()} 在游戏加载时汇总六档实弹的伤害、幅能消耗与射程区间，
 *     写入两把实体触发器武器的自定义高亮行，避免手动维护描述文本与 CSV 数值脱节。</li>
 *     <li><b>战斗期每帧同步射程与弹速</b>：在 {@link #advance} 中跟踪舰船当前幅能与击杀激励叠加后的实际发射档位，
 *     仅在档位变化时为当前武器实例克隆独立规格并更新最大射程与弹速，使玩家的提前量准星与自动开火射程始终匹配即将射出的实弹。</li>
 * </ol>
 *
 * <p><b>独立分拆原因</b>：Starsector 引擎在武器开火时，如果武器绑定的 {@code everyFrameEffect} 同时也实现了
 * {@code OnFireEffectPlugin}，引擎会一并调用其开火回调。因此必须将本类与 {@link Moci_FluxShuntOnFireEffect} 分开，
 * 防止开火逻辑被重复触发。
 */
public final class Moci_ExcelsiorSight implements EveryFrameWeaponEffectPlugin {
    /**
     * 上一次已同步到本武器实例规格中的发射档位（有效范围 {@code 0..5}）。
     * 初始值 {@code -1} 表示尚未完成首次同步；用于避免档位未变化时每帧重复克隆和写入规格。
     */
    private int lastTier = -1;

    /**
     * 在游戏启动阶段（{@code onApplicationLoad}）读取六档实弹武器规格，计算并写入装配界面展示的高亮区间文本。
     *
     * <p>注意：此方法<b>只更新</b>两把实体触发器武器（无后缀的加农炮与机枪）的 {@code customPrimaryHL} 展示文本，
     * 绝不修改它们全局共享的射击属性（例如触发器本身的幅能消耗必须保持为 0，否则原生开火会先产生幅能，
     * 导致发射档位异常抬高或在接近幅能上限时卡枪）。
     */
    public static void loadTooltips() {
        // 分别处理左侧加农炮（RAIL）和右侧机枪（ROTARY）两把实体触发器武器
        for (String id : new String[]{Moci_FluxShuntOnFireEffect.RAIL, Moci_FluxShuntOnFireEffect.ROTARY}) {
            var trigger = (ProjectileWeaponSpecAPI) Global.getSettings().getWeaponSpec(id);
            boolean rotary = Moci_FluxShuntOnFireEffect.ROTARY.equals(id);

            // 记录六档实弹中幅能消耗、单发伤害、最大射程的最小值与最大值
            float low = Float.MAX_VALUE, high = 0f;
            float minDamage = Float.MAX_VALUE, maxDamage = 0f;
            float minRange = Float.MAX_VALUE, maxRange = 0f;

            // 遍历全部六个幅能档位（_0 ~ _60），汇总各档实际弹种的规格范围
            for (var band : Moci_ExcelsiorBand.values()) {
                var spec = band.spec(rotary);

                // 校验单发幅能消耗（正数表示开火后从舰船当前幅能中扣除的点数），配置非法时直接抛异常暴露问题
                float cost = spec.getEnergyPerShot();
                if (!Float.isFinite(cost) || cost < 0f)
                    throw new IllegalArgumentException("Invalid energy/shot: " + band.weaponId(rotary));

                low = Math.min(low, cost);
                high = Math.max(high, cost);

                // 读取引擎派生统计中的单发伤害（与武器表 damage/shot 对应）
                float damage = spec.getDerivedStats().getDamagePerShot();
                minDamage = Math.min(minDamage, damage);
                maxDamage = Math.max(maxDamage, damage);

                // 统计各档实弹的最大射程上下限
                minRange = Math.min(minRange, spec.getMaxRange());
                maxRange = Math.max(maxRange, spec.getMaxRange());
            }

            // 按“伤害区间 | 幅能消耗区间 | 射程区间”的顺序拼接高亮参数，供武器描述模板中的占位符显示
            trigger.setCustomPrimaryHL(span(minDamage, maxDamage) + " | " + span(low, high)
                    + " | " + span(minRange, maxRange));
        }
    }

    /**
     * 将下限与上限格式化为展示用的区间文本。
     *
     * @param low  所有档位中的最小值
     * @param high 所有档位中的最大值
     * @return 上下限相同时返回单个数值，否则返回 {@code "最小值 至 最大值"}
     */
    private static String span(float low, float high) {
        return low == high ? number(low) : number(low) + " 至 " + number(high);
    }

    /**
     * 将浮点数格式化为简洁的展示字符串。
     * 若数值本身可无损表示为整数（例如 {@code 400.0f}），则省略小数点后缀，避免界面出现多余的 {@code .0}。
     *
     * @param value 待格式化的数值
     * @return 格式化后的数字字符串
     */
    private static String number(float value) {
        return value == (int) value ? Integer.toString((int) value) : Float.toString(value);
    }

    /**
     * 战斗中每帧执行，检查当前实际发射档位是否变化，并同步本武器实例的射程与弹速。
     *
     * <p>说明：两把实体武器发射的只是不可见的触发弹，真正飞出的是由 {@link Moci_FluxShuntOnFireEffect}
     * 按当前档位生成的实弹。通过同步实体武器副本规格的射程和弹速，可以让原版提前量指示器、武器射程圈以及自动开火 AI
     * 准确感知当前档位实弹的弹道特性。
     *
     * @param amount 本帧经过的战斗时间（秒）
     * @param engine 当前战斗引擎实例
     * @param weapon 当前挂载的武器实例
     */
    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        // 守卫检查：跳过空对象、非内置槽位（如假武器预览或外部误装）以及战斗暂停状态
        if (weapon == null || weapon.getShip() == null || weapon.getSlot() == null
                || !weapon.getSlot().isBuiltIn() || engine == null || engine.isPaused()) return;

        // 先按舰船当前幅能确定基础档位，再叠加击杀激励（最多临时升 2 档，封顶第 5 档）
        int paid = Moci_FluxShuntOnFireEffect.tier(weapon.getShip().getCurrFlux());
        int level = Moci_ExcelsiorMomentum.firingTier(weapon.getShip(), paid);

        // 档位未发生变化时直接返回，避免每帧重复克隆和覆写武器规格
        if (level == lastTier) return;

        // 为当前这门武器克隆独立规格副本，防止改动污染全局共享的 WeaponSpecAPI（影响其他舰船或装配界面）
        weapon.ensureClonedSpec();

        // 根据武器 ID 区分机枪与加农炮，读取目标档位实际弹种的规格并同步射程和基础弹速
        boolean rotary = Moci_FluxShuntOnFireEffect.ROTARY.equals(weapon.getId());
        var round = Moci_ExcelsiorBand.at(level).spec(rotary);
        weapon.getSpec().setMaxRange(round.getMaxRange());
        // 传入 (null, null) 读取实弹规格的基础弹速，再由引擎叠加舰船自身的弹速修正
        weapon.getSpec().setProjectileSpeed(round.getProjectileSpeed(null, null));

        // 记录本次同步后的档位，供后续帧做变更比对
        lastTier = level;
    }
}
