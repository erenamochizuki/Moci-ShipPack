package data.hullmods;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

public class Moci_legion_LXVI extends BaseHullMod {
    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getEmpDamageTakenMult().modifyMult(id,0);
        stats.getKineticArmorDamageTakenMult().modifyMult(id,2f);
        stats.getHighExplosiveDamageTakenMult().modifyMult(id,0.5f);
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        if(index==0){
            return 100+"%";
        }
        return null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = 3f;
        float opad = 10f;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();

        tooltip.addPara("第六十六军团特种复合装甲与全屏蔽电路结构。", pad);
        tooltip.addSectionHeading("特殊效果", Alignment.MID, opad);
        tooltip.addPara("%s 完全免疫 %s 伤害。", pad, new Color[]{hl, hl}, "#", "EMP");
        tooltip.addPara("%s 装甲承受的 %s 与 %s 伤害系数均修正为 %s 。",
                pad, new Color[]{hl, hl, hl, hl}, "#", "动能", "高爆", "100%");
    }
}
