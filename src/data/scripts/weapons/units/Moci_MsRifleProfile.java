package data.scripts.weapons.units;

import xi.arsenal.*;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import java.awt.Color;
import java.util.List;
import org.lwjgl.util.vector.Vector2f;

/**
 * 海牛、夜莺的“点射 + 蓄力照射”机型参数（用户 2026-12-05 定：规则与柯西/Z 一致）。
 *
 * <p>点射用 ARM_R_SOURCE 上原有的可见步枪；蓄力照射用同一位置隐藏槽 {@link #BEAM_SLOT} 里的原生连续光束，
 * 两者共用一个弹仓。只认本表列出的船体，海牛 HWS 和右臂展开炮试装型都不在内。</p>
 */
public enum Moci_MsRifleProfile {
    /** 普通海牛：双手托枪 + 蓄力站稳 + 处决甩枪，全套沿用柯西的姿态骨架（右臂与步枪同一张 52×260 画布）。
     *  照射用 Z 同款（用户 2026-12-05）：Z 的光束宽度 34～48、Z 的品红光学层、Z 的首亮音效。 */
    HINU("Moci_RX_93_v2", "Moci_RX_93_v2_arm_right_gun_rifle", "Moci_fw_hinu_rifle_charge", "Hi-v光束步枪",
            4, true, true,
            new Color(255, 48, 174), new Color(255, 190, 232), new Color(221, 105, 255),
            34f, 48f, "moci_wpn_magnum_03", .25f),
    /** 夜莺：两肩相距 107 像素、手臂只有 40 像素，够不到双手托枪；船体底图又是腿，不能借用会隐藏底图的姿态。
     *  所以单手持枪，处决时整机转向目标后照射，不甩枪。
     *  照射用柯西同款（用户 2026-12-05）：柯西的光束宽度 42～60、柯西的光学层与首亮音效，颜色取点射弹丸同款黄绿。 */
    NIGHTINGALE("Moci_MSN_04_2", "Moci_MSN_04_2_arm_right_rifle", "Moci_fw_night_rifle_charge", "夜莺米加粒子步枪",
            0, false, false,
            new Color(196, 255, 70), new Color(232, 255, 175), new Color(160, 255, 110),
            42f, 60f, "Moci_fw_arsenal_beam_rifle_shot", .9f);

    /** 两台机体共用的隐藏照射槽名，位置与 ARM_R_SOURCE 重合。 */
    public static final String BEAM_SLOT = "MS_RIFLE_CHARGE";
    public static final String SOURCE_SLOT = "ARM_R_SOURCE";

    public final String hullId, pulseId, beamId, label;
    /** 原Mod站腿帧（海牛 4）；夜莺不用站腿，填 0。 */
    public final int standingLegFrame;
    /** 是否用柯西的托枪 / 甩枪骨架。 */
    public final boolean braced, whip;
    /**
     * 照射光束外面那层光学叠加（光带、枪口 / 命中光斑）的颜色：primary 外层，inner 内芯，spark 火花。
     * 原生光束本身的颜色、贴图在 data/weapons/&lt;beamId&gt;.wpn 的 fringeColor / coreColor / glowColor / textureType 里。
     */
    public final Color primary, inner, spark;
    /** 照射光束宽度：蓄力 0.2 秒时为 minWidth，蓄满 3 秒为 maxWidth（世界单位，会覆盖 .wpn 的 width）。 */
    public final float minWidth, maxWidth;
    /** 照射首亮那一刻播放的音效 id（在 data/config/sounds.json 里定义）和音量。 */
    public final String fireSound;
    public final float fireVolume;

    Moci_MsRifleProfile(String hullId, String pulseId, String beamId, String label, int standingLegFrame,
            boolean braced, boolean whip, Color primary, Color inner, Color spark,
            float minWidth, float maxWidth, String fireSound, float fireVolume) {
        this.hullId = hullId; this.pulseId = pulseId; this.beamId = beamId; this.label = label;
        this.standingLegFrame = standingLegFrame; this.braced = braced; this.whip = whip;
        this.primary = primary; this.inner = inner; this.spark = spark;
        this.minWidth = minWidth; this.maxWidth = maxWidth; this.fireSound = fireSound; this.fireVolume = fireVolume;
    }

    /** 本表机型且右手确实拿着对应步枪（换装成火箭炮、大炮时返回 null）。 */
    public static Moci_MsRifleProfile of(ShipAPI ship) {
        if (ship == null || ship.getHullSpec() == null) return null;
        String hull = ship.getHullSpec().getHullId();
        for (Moci_MsRifleProfile profile : values()) {
            if (!profile.hullId.equals(hull)) continue;
            WeaponAPI pulse = find(ship, SOURCE_SLOT, profile.pulseId), beam = find(ship, BEAM_SLOT, profile.beamId);
            return pulse != null && beam != null ? profile : null;
        }
        return null;
    }

    /** 海牛托枪骨架适用的船体：右臂展开炮试装型，或装着光束步枪的普通海牛。 */
    public static boolean hiNuRig(ShipAPI ship) {
        return HiNuHandCannon.supports(ship) || of(ship) == HINU;
    }

    public static boolean isBeam(WeaponAPI weapon) {
        if (weapon == null) return false;
        for (Moci_MsRifleProfile profile : values()) if (profile.beamId.equals(weapon.getId())) return true;
        return false;
    }

    public static boolean isPulse(WeaponAPI weapon) {
        if (weapon == null) return false;
        for (Moci_MsRifleProfile profile : values()) if (profile.pulseId.equals(weapon.getId())) return true;
        return false;
    }

    /** 按槽位取武器（不限武器 id）。 */
    public static WeaponAPI slot(ShipAPI ship, String slot) {
        for (WeaponAPI weapon : ship.getAllWeapons()) if (weapon.getSlot() != null && slot.equals(weapon.getSlot().getId())) return weapon;
        return null;
    }

    /** 原生 spec 克隆只浅拷贝开火偏移向量；改写前先给这把武器换成自己的副本。 */
    public static void detachFireOffsets(WeaponAPI weapon) {
        weapon.ensureClonedSpec();
        for (List<Vector2f> offsets : List.of(weapon.getSpec().getTurretFireOffsets(), weapon.getSpec().getHardpointFireOffsets(), weapon.getSpec().getHiddenFireOffsets()))
            for (int i = 0; i < offsets.size(); i++) offsets.set(i, new Vector2f(offsets.get(i)));
    }

    /** 把这把武器所有开火偏移都指到同一个世界坐标（须先 {@link #detachFireOffsets}）。 */
    public static void setFirePoint(WeaponAPI weapon, Vector2f world) {
        Vector2f relative = Vector2f.sub(world, weapon.getLocation(), null);
        double a = Math.toRadians(-weapon.getCurrAngle());
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        float x = relative.x * c - relative.y * s, y = relative.x * s + relative.y * c;
        for (List<Vector2f> offsets : List.of(weapon.getSpec().getTurretFireOffsets(), weapon.getSpec().getHardpointFireOffsets(), weapon.getSpec().getHiddenFireOffsets()))
            for (Vector2f offset : offsets) offset.set(x, y);
    }

    public static WeaponAPI find(ShipAPI ship, String slot, String id) {
        for (WeaponAPI weapon : ship.getAllWeapons())
            if (weapon.getSlot() != null && slot.equals(weapon.getSlot().getId()) && id.equals(weapon.getId())) return weapon;
        return null;
    }
}
