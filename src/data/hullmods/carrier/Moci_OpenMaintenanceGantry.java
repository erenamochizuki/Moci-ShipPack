package data.hullmods.carrier;

import java.awt.Color;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.listeners.FighterOPCostModifier;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import data.scripts.util.Moci_TextLoader;

public class Moci_OpenMaintenanceGantry extends BaseHullMod implements FighterOPCostModifier {
    private static final String TEXT_ID = "Moci_open_maintenance_gantry";

    /** 维修速度提升百分比 (20%) */
    public static final float REPAIR_BONUS = 0.20f;
    
    /** CR恢复速率提升百分比 (20%) */
    public static final float CR_RECOVERY_BONUS = 0.20f;
    
    /** 补给消耗降低百分比 (10%) */
    public static final float SUPPLY_REDUCTION = 0.10f;
    
    /** 战斗机OP成本增加数值 */
    private static final int FIGHTER_OP_INCREASE = 5;

    @Override
    public boolean affectsOPCosts() {
        return true;
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 添加战斗机OP成本修改器监听器
        stats.addListener(this);
    }

    @Override
    public int getFighterOPCost(MutableShipStatsAPI stats, FighterWingSpecAPI fighter, int currCost) {
        if (currCost <= 0) {
            return currCost + 5; // 0成本战斗机增加5点
        } else if (currCost == 1) {
            return currCost + 4; // 1成本战斗机增加4点
        } else if (currCost == 2) {
            return currCost + 3; // 2成本战斗机增加3点
        } else if (currCost == 3) {
            return currCost + 2; // 3成本战斗机增加2点
        } else if (currCost == 4) {
            return currCost + 1; // 4成本战斗机增加1点
        } else {
            return currCost; // 5成本及以上战斗机不增加
        }
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        if (index == 0) return "" + (int)(REPAIR_BONUS * 100) + "%"; // 维修速度提升
        if (index == 1) return "" + (int)(CR_RECOVERY_BONUS * 100) + "%"; // CR恢复提升
        if (index == 2) return "" + (int)(SUPPLY_REDUCTION * 100) + "%"; // 补给消耗降低
        if (index == 3) return "" + FIGHTER_OP_INCREASE; // 战斗机OP成本增加
        return null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize, ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_open_maintenance_gantry", "tooltip.t01", "这艘舰船庞大的后勤港口可兼作飞行甲板使用，大幅加强了整支舰队的整备能力，但搭载舰载机时也会增加后勤压力。"), pad);
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_open_maintenance_gantry", "tooltip.t02", "舰队后勤与限制"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_open_maintenance_gantry", "tooltip.t03", "%s 舰队每有一艘配备本插件的舰船，全舰队维修速度提高 %s ，战备回复提高 %s ，补给消耗降低 %s 。"),
                pad, new Color[]{hl, good, good, good},
                "#",
                Math.round(REPAIR_BONUS * 100f) + "%",
                Math.round(CR_RECOVERY_BONUS * 100f) + "%",
                Math.round(SUPPLY_REDUCTION * 100f) + "%");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_open_maintenance_gantry", "tooltip.t04", "%s 舰队后勤加成最多叠加 %s 艘。"),
                pad, new Color[]{hl, hl},  "#", String.valueOf(Moci_OpenMaintenanceGantryFleetEffect.MAX_FLEET_GANTRY));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_open_maintenance_gantry", "tooltip.t05", "%s 搭载舰载机联队时，其装配点消耗最低提高至 %s 。"),
                pad, new Color[]{hl, bad},  "#", FIGHTER_OP_INCREASE + "点");
    }
}
