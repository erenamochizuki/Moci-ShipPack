package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShieldAPI.ShieldType;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

import java.awt.Color;

/**
 * 广域作战雷达船插
 * 
 * 效果：
 * - 战斗视野+50%
 * - 舰载机交战距离+100%
 * - 禁用零幅能加速
 * - 禁用护盾
 * - 排幅速度×0（完全禁止排幅）
 */
public class Moci_WideAreaRadar extends BaseHullMod {
    private static final String TEXT_ID = "Moci_WideAreaRadar";

    // 战斗视野加成
    public static final float SIGHT_RADIUS_BONUS = 50f;

    // 舰载机交战距离加成
    public static final float FIGHTER_RANGE_BONUS = 100f;

    // 排幅速度乘数
    public static final float VENT_RATE_MULT = 0f;

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 增加战斗视野
        stats.getSightRadiusMod().modifyPercent(id, SIGHT_RADIUS_BONUS);

        // 增加舰载机交战距离 
        stats.getFighterWingRange().modifyPercent(id, FIGHTER_RANGE_BONUS);

        // 禁用零幅能加速 
        stats.getZeroFluxSpeedBoost().modifyMult(id, 0f);

        // 禁用强制排幅
        stats.getVentRateMult().modifyMult(id, VENT_RATE_MULT);
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        // 禁用护盾
        ship.setShield(ShieldType.NONE, 0f, 1f, 1f);
    }

    @Override
    public String getDescriptionParam(int index, HullSize hullSize) {
        if (index == 0)
            return (int) SIGHT_RADIUS_BONUS + "%";
        if (index == 1)
            return (int) FIGHTER_RANGE_BONUS + "%";
        return null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize, ShipAPI ship, float width,
            boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_WideAreaRadar", "tooltip.t01", "加装额外的战斗雷达，使航母的舰载机能够在更远的范围内交战；但安装庞大雷达需拆除护盾等部分原有系统。"), pad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_WideAreaRadar", "tooltip.t02", "战场视野范围扩大 %s ，舰载机交战距离提高 %s 。"),
                opad, new Color[]{good, good}, (int) SIGHT_RADIUS_BONUS + "%", (int) FIGHTER_RANGE_BONUS + "%");

        Moci_HullmodTooltip.addWarningHeading(tooltip, Moci_HullmodTooltip.text("Moci_WideAreaRadar", "tooltip.t03", "限制"), opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_WideAreaRadar", "tooltip.t04", "%s %s %s 、 %s 与 %s 。"),
                pad, new Color[]{hl, bad, hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_WideAreaRadar", "tooltip.t05", "完全禁用"), Moci_HullmodTooltip.text("Moci_WideAreaRadar", "tooltip.t06", "护盾"), Moci_HullmodTooltip.text("Moci_WideAreaRadar", "tooltip.t07", "主动排幅"), Moci_HullmodTooltip.text("Moci_WideAreaRadar", "tooltip.t08", "零幅能加速"));
    }
}
