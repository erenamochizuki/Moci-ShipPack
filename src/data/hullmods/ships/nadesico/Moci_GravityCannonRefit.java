package data.hullmods.ships.nadesico;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.loading.specs.BaseWeaponSpec;
import com.fs.starfarer.loading.specs.HullVariantSpec;
import data.hullmods.Moci_HullmodTooltip;

import java.awt.Color;

/**
 * 抚子(B)舰首重力波炮的切换：一个内置的控制器船插（Moci_GravityCannonMount）
 * 加一个可装可拆的改装船插（Moci_GravityStreamRefit），两者共用本类。
 * 没装改装船插时为默认的重力冲击，装上后换成引力奔流。
 */
public class Moci_GravityCannonRefit extends BaseHullMod {
    private static final String MOUNT = "Moci_GravityCannonMount";
    private static final String REFIT = "Moci_GravityStreamRefit";
    private static final String SLOT = "MAIN_01";
    private static final String DEFAULT_CANNON = "Moci_GravityBlast";
    private static final String STREAM = "Moci_GravityStream";
    // 旧版默认炮。仍可能出现在别处复制来的配装里，同样允许被替换
    private static final String LEGACY = "Moci_GravityWaveCannon";

    @Override
    public boolean showInRefitScreenModPickerFor(ShipAPI ship) {
        return isApplicableToShip(ship);
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return ship != null && ship.getHullSpec().isBuiltInMod(MOUNT);
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        ShipVariantAPI variant = stats.getVariant();
        if (!MOUNT.equals(id) || variant == null || !variant.getHullSpec().isBuiltInMod(MOUNT)) return;
        String desired = variant.hasHullMod(REFIT) ? STREAM : DEFAULT_CANNON;
        String current = variant.getWeaponId(SLOT);
        if (desired.equals(current)) return;
        if (!(DEFAULT_CANNON.equals(current) || STREAM.equals(current) || LEGACY.equals(current))) return;

        // 0.98a's public two-argument overload skips built-ins. This overload writes only
        // this variant's slot entry, preserving the hull specification and the player's groups.
        BaseWeaponSpec spec = (BaseWeaponSpec) Global.getSettings().getWeaponSpec(desired);
        ((HullVariantSpec) variant).addWeapon(SLOT, spec, true);
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return spec == null || !REFIT.equals(spec.getId());
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        if (spec == null || !REFIT.equals(spec.getId())) return;
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t01", "为 %s 换装舰首 %s ，射程与耗能沿用标准炮组。"),
                pad, new Color[]{hl, hl}, Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t02", "抚子(B)"), Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t03", "重力波炮·引力奔流"));
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t04", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t05", "%s 五束平行引力子流汇为一道持续光束，充能时于炮口形成 %s 。"),
                pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t06", "吸积奇点"));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t07", "%s 照射命中期间在目标表面持续蓄能，收炮时于末次命中点 %s 。"),
                pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t08", "坍缩爆开"));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t09", "%s 拆除本插件即可换回默认 %s 。"), pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.text("Moci_GravityStreamRefit", "tooltip.t10", "重力冲击"));
    }
}
