package data.hullmods;

import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.impl.hullmods.BaseLogisticsHullMod;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

import java.awt.Color;

/**
 * 重力波天线 - 重力波发生器
 * 功能：减少舰船90%的船员需求
 * 
 * 这是重力波系统的发射端，为周围的重力波接收器提供支援
 */
public class Moci_GravityAntenna extends BaseLogisticsHullMod {
    private static final String TEXT_ID = "Moci_GravityAntenna";
    
    // 船员需求减少系数
    public static final float CREW_REDUCTION_MULT = 0.1f;
    
    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 减少90%的船员需求
        stats.getMinCrewMod().modifyMult(id, CREW_REDUCTION_MULT);
    }
    
    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        // 检查是否已经安装了重力波接收器
        if (ship != null && ship.getVariant().hasHullMod("Moci_GravityReceiver")) {
            return "无法与" + Moci_HullmodTooltip.getModName("Moci_GravityReceiver", "重力波接收器") + "同时安装";
        }
        return null;
    }
    
    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        // 不能与重力波接收器同时安装
        return ship == null || !ship.getVariant().hasHullMod("Moci_GravityReceiver");
    }
    
    @Override
    public String getDescriptionParam(int index, HullSize hullSize, ShipAPI ship) {
        if (index == 0) return Moci_TextLoader.getText(TEXT_ID, "description.param_crew_reduction");
        return null;
    }
    
    @Override
    public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara("将相转移引擎产生的重力波远距辐射至友军机体，实现战场无线供能。", pad);
        tooltip.addSectionHeading("船插效果", Alignment.MID, opad);
        String receiverName = Moci_HullmodTooltip.getModName("Moci_GravityReceiver", "重力波接收器");
        tooltip.addPara("- 覆盖范围内装备 %s 的友舰将维持峰值与战备，并持续回复 %s 。",
                pad, new Color[]{hl, good}, receiverName, "备弹");
        tooltip.addPara("- 高度集成化设计使本舰最低船员需求降低 %s 。",
                pad, good, Math.round((1f - CREW_REDUCTION_MULT) * 100f) + "%");
        tooltip.addPara("- 无法与 %s 同时安装。", pad, bad, receiverName);
    }
}
