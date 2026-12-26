package data.scripts.weapons.misc;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import java.awt.Color;

/**
 * 崇高无匹（{@code Moci_excelsior}）主武器的六档幅能分流（Flux Shunt）弹种配置枚举。
 *
 * <p>崇高无匹的左侧磁轨加农炮（{@code rail}）和右侧转管机枪（{@code rotary}）会根据舰船当前幅能（叠加击杀激励）
 * 分为 6 个档位（对应后缀 {@code _0}、{@code _4}、{@code _12}、{@code _24}、{@code _40}、{@code _60}，
 * 分别对应幅能阈值 0 / 400 / 1200 / 2400 / 4000 / 6000）。
 *
 * <p>设计要点：<b>弹种身份跟着已经射出的弹丸走</b>。即使弹丸飞在半空时舰船幅能变化、降档甚至击沉，
 * 命中时仍能通过弹丸自身的 {@code projectileSpecId}（见 {@link #fromRound(String)}）反查到它发射时所属的档位，
 * 从而稳定结算该档位对应的 EMP 电弧概率、护盾附伤、特效颜色与音效。
 */
public enum Moci_ExcelsiorBand {
    // 枚举参数顺序：(武器/弹丸后缀, 加农主色, 机枪主色, 加农核心色, 机枪核心色, 加农尾迹色, 机枪尾迹色)
    /** 第 0 档：幅能 &lt; 400（基础档，蓝/黄） */
    NEEDLE("_0", 0x279aff, 0xffe42b, 0xa9deff, 0xfff5a0, 0x1747ef, 0xff960b),
    /** 第 1 档：幅能 &gt;= 400 */
    FLASH("_4", 0x4384ff, 0xffb91c, 0xb0cdff, 0xffe786, 0x2933f3, 0xff6a03),
    /** 第 2 档：幅能 &gt;= 1200 */
    SPLIT("_12", 0x6277ff, 0xff9013, 0xbfb4ff, 0xffd373, 0x4825ff, 0xff4904),
    /** 第 3 档：幅能 &gt;= 2400 */
    HELIX("_24", 0x8472ff, 0xff6612, 0xcab9ff, 0xffba62, 0x602ae6, 0xf12601),
    /** 第 4 档：幅能 &gt;= 4000 */
    ARC("_40", 0xa46fff, 0xff4014, 0xd7b5ff, 0xff9350, 0x7546ec, 0xe30c06),
    /** 第 5 档（最高档）：幅能 &gt;= 6000（玫红/赤红） */
    SURGE("_60", 0xff3e5f, 0xff1810, 0xffcbd4, 0xff6a38, 0xcd1949, 0xc90708);

    /** 缓存全部枚举值数组，避免高频按档位下标查询时反复调用 {@code values()} 分配新数组。 */
    private static final Moci_ExcelsiorBand[] BANDS = values();

    /** 该档位对应的真实实弹武器规格 ID（加农炮 / 机枪），供 {@code spawnProjectile} 生成实弹使用。 */
    private final String railWeapon, rotaryWeapon;
    /** 该档位对应的真实弹丸规格 ID（加农炮 / 机枪，带 {@code _shot}），供命中回调与护盾增伤监听反查档位。 */
    private final String railRound, rotaryRound;
    /** 加农炮命中裸船体时触发额外 EMP 电弧的概率（0 档 20% 起，每升一档 +16%，满档 100%）。 */
    private final float arcChance;
    /** 机枪命中护盾时附加的固定额外破盾伤害（0 档 +20 起，每升一档 +12，满档 +80）。 */
    private final float shieldBonus;
    /** 机枪命中无盾舰船时附加的采矿爆裂炮同款真实削甲伤害（0 档 5 起，每升一档 +2，满档 15）。 */
    private final float armorDamage;
    /** 开火与命中特效配色：主边缘色（rail/rotary）、高亮核心色（*Core）、尾迹色（*Tail）。 */
    private final Color rail, rotary, railCore, rotaryCore, railTail, rotaryTail;
    /** 各档位对应的开火音效（cannon/rotary）与命中音效（打盾 shield / 打船体 impact）。 */
    private final String cannonSound, rotarySound, shieldSound, impactSound;

    /**
     * 按档位后缀与颜色表预拼装好所有武器 ID、弹丸 ID、数值系数及音效 ID。
     */
    Moci_ExcelsiorBand(String suffix, int rail, int rotary, int railCore, int rotaryCore, int railTail, int rotaryTail) {
        railWeapon = Moci_FluxShuntOnFireEffect.RAIL + suffix;
        rotaryWeapon = Moci_FluxShuntOnFireEffect.ROTARY + suffix;
        railRound = Moci_FluxShuntOnFireEffect.RAIL + "_shot" + suffix;
        rotaryRound = Moci_FluxShuntOnFireEffect.ROTARY + "_shot" + suffix;
        // 0..5 档依次为：20%, 36%, 52%, 68%, 84%, 100%
        arcChance = (.01f * (20 + 16 * ordinal()));
        // 0..5 档依次为：20, 32, 44, 56, 68, 80
        shieldBonus = 20f + 12f * ordinal();
        // 0..5 档依次为：5, 7, 9, 11, 13, 15
        armorDamage = 5f + 2f * ordinal();
        this.rail = new Color(rail);
        this.rotary = new Color(rotary);
        this.railCore = new Color(railCore);
        this.rotaryCore = new Color(rotaryCore);
        this.railTail = new Color(railTail);
        this.rotaryTail = new Color(rotaryTail);
        cannonSound = "moci_wpn_excelsior_rail" + suffix;
        rotarySound = "moci_wpn_excelsior_rotary" + suffix;
        shieldSound = "moci_fx_excelsior_shield" + suffix;
        impactSound = "moci_fx_excelsior_impact" + suffix;
    }

    /** 按档位下标（{@code 0..5}）获取对应枚举常量。 */
    public static Moci_ExcelsiorBand at(int tier) { return BANDS[tier]; }

    /** 获取本档位对应的实弹武器 ID（{@code rotary=true} 返回机枪，否则返回加农炮）。 */
    public String weaponId(boolean rotary) { return rotary ? rotaryWeapon : railWeapon; }

    /**
     * 读取本档位实弹的武器规格（{@link ProjectileWeaponSpecAPI}）。
     *
     * <p>说明：装在船体上的两把本体武器只是零耗能的空壳触发器；真正记录单发幅能消耗、伤害、射程、弹速的，
     * 是这里查出来的六档实弹武器规格。
     */
    public ProjectileWeaponSpecAPI spec(boolean rotary) {
        return (ProjectileWeaponSpecAPI) Global.getSettings().getWeaponSpec(weaponId(rotary));
    }

    /** 读取本档位发射一发实弹需要从舰船当前幅能中扣除的幅能点数（对应 weapon_data.csv 中的 {@code energy/shot}）。 */
    public float cost(boolean rotary) {
        return spec(rotary).getEnergyPerShot();
    }

    /**
     * 根据弹丸的 {@code projectileSpecId} 反查它属于哪一个档位。
     *
     * @param spec 弹丸规格 ID（例如 {@code Moci_excelsiorcannon_shot_24}）
     * @return 匹配到的档位；若不是崇高无匹的六档实弹之一则返回 {@code null}
     */
    public static Moci_ExcelsiorBand fromRound(String spec) {
        if (spec != null) {
            for (Moci_ExcelsiorBand band : BANDS) {
                if (spec.equals(band.railRound) || spec.equals(band.rotaryRound)) return band;
            }
        }
        return null;
    }

    /**
     * 按实弹 {@code .proj} 里实际配置的弹体宽度，计算加农炮枪口与命中特效的缩放系数。
     *
     * <p>说明：最初设计基准宽度为各档 9、11、13、15、17、19；若后续直接调了 {@code .proj} 的 {@code width}，
     * 运行时粒子尺寸会自动按比例缩放（限制在 0.35x～3.0x 之间），无需回 Java 里手改特效大小。
     */
    public float cannonScale(DamagingProjectileAPI shot) {
        var spec = shot.getProjectileSpec();
        return spec == null ? 1f : Math.max(.35f, Math.min(3f, spec.getWidth() / (9f + 2f * ordinal())));
    }

    /** 主迹按距离等分，保留原 01、05 的最短和最长距离。只在开火时按弹速换算一次。 */
    public float cannonTrailLife(float speed) {
        float length = 173.6f + (512f - 173.6f) * ordinal() / (BANDS.length - 1);
        // 刚生成的弹丸若尚未写入速度，使用 weapon_data.csv 的本档基础弹速。
        return length / (speed > 0f && Float.isFinite(speed) ? speed : 1000f + 120f * ordinal());
    }

    /** 相对于 GraphicsLib 原版雷神炮的随弹扭曲强度，独立于枪口及命中波纹。 */
    public float cannonDistortionScale() {
        return switch (this) {
            case HELIX -> .5f;
            case ARC -> .75f;
            case SURGE -> 1f;
            default -> 0f;
        };
    }

    /** 加农炮命中无盾船体时触发额外 EMP 电弧的概率（0.20～1.00）。 */
    public float arcChance() { return arcChance; }

    /** 机枪命中护盾时附加的固定护盾增伤数值（20～80）。 */
    public float shieldBonus() { return shieldBonus; }

    /** 机枪命中无盾舰船时附加的真实削甲数值（5～15，采矿爆裂炮同款 5×5 去角护甲网格直伤）。 */
    public float armorDamage() { return armorDamage; }

    /** 判断给定弹丸规格 ID 是否属于本档位的机枪实弹。 */
    public boolean isRotaryRound(String spec) { return rotaryRound.equals(spec); }

    /** 获取主特效边缘色（{@code mg=true} 为机枪配色，否则为加农炮配色）。 */
    public Color color(boolean mg) { return mg ? rotary : rail; }

    /** 获取高亮核心色。 */
    public Color core(boolean mg) { return mg ? rotaryCore : railCore; }

    /** 获取弹道尾迹色。 */
    public Color tail(boolean mg) { return mg ? rotaryTail : railTail; }

    /** 获取开火音效 ID。 */
    public String discharge(boolean mg) { return mg ? rotarySound : cannonSound; }

    /** 获取命中音效 ID（{@code shield=true} 为击盾音效，否则为击中船体音效）。 */
    public String hit(boolean shield) { return shield ? shieldSound : impactSound; }
}
