package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

public class Moci_SuperAlloyArmor extends BaseHullMod {
    // 装甲最低值增加量
    private static final float MIN_ARMOR_BONUS = 150f;

    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getMinArmorFraction().modifyFlat(id, MIN_ARMOR_BONUS);  //最小装甲
        stats.getDynamic().getMod("individual_ship_recovery_mod").modifyFlat(id, 1000.0F); //打捞恢复概率
    }
    
    @Override
    public String getDescriptionParam(int index, HullSize hullSize) {
        if (index == 0) {
            return String.format("%d", (int)MIN_ARMOR_BONUS);
        }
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
        Color good = Misc.getPositiveHighlightColor();

        tooltip.addPara("以特殊结晶超合金锻造的机体装甲，即使表层严重损毁仍能维持极高防线。", pad);
        tooltip.addSectionHeading("装甲特性", Alignment.MID, opad);
        tooltip.addPara("- 最低装甲值提高 %s 。", pad, good, "+" + (int) MIN_ARMOR_BONUS);
        tooltip.addPara("- 舰船战损后 %s 可打捞回收。", pad, good, "必定");
    }
    
    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return ship != null;
    }
} 