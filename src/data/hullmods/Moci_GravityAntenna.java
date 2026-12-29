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
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        // 即便尚无接收舰，驾驶天线舰时也能预览最大供能距离。
        Moci_GravityReceiver.ensureManager();
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        // 检查是否已经安装了重力波接收器
        if (ship != null && ship.getVariant().hasHullMod("Moci_GravityReceiver")) {
            return String.format(Moci_HullmodTooltip.text("Moci_GravityAntenna", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName("Moci_GravityReceiver", "重力波接收器"));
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

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityAntenna", "tooltip.t01", "借由相转移引擎向外发射定向重力波束，为作用范围内配备接收器的友军单位无线供能与补给。"), pad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityAntenna", "tooltip.t02", "最低船员需求降低 %s 。"),
                opad, good, Math.round((1f - CREW_REDUCTION_MULT) * 100f) + "%");
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_GravityAntenna", "tooltip.t03", "特殊效果"), Alignment.MID, opad);
        String receiverName = Moci_HullmodTooltip.getModName("Moci_GravityReceiver", "重力波接收器");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityAntenna", "tooltip.t04", "%s 覆盖范围内装备 %s 的友舰将维持峰值与战备，并持续回复 %s 。"),
                pad, new Color[]{hl, hl, hl},  "#", receiverName, Moci_HullmodTooltip.text("Moci_GravityAntenna", "tooltip.t05", "备弹"));
        tooltip.addPara("%s %s %s 。", pad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_GravityAntenna", "tooltip.t06", "不兼容"), receiverName);
    }
}
