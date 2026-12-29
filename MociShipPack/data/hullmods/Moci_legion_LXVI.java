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
        String textId =  "Moci_legion_LXVI";
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text(textId,  "tooltip.intro",
                "第六十六卫队特种复合装甲与全屏蔽电路结构。"), pad);
        tooltip.addSectionHeading(Moci_HullmodTooltip.text(textId, "tooltip.heading_special", "特殊效果"),
                Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text(textId, "tooltip.effect_emp", "%s %s %s 伤害。"),
                pad, new Color[]{hl, good, hl},  "#",
                Moci_HullmodTooltip.text(textId, "tooltip.immune", "完全免疫"),  "EMP");
        tooltip.addPara(Moci_HullmodTooltip.text(textId,  "tooltip.effect_damage",
                "%s 装甲承受的 %s 伤害系数修正为 %s ，全舰承受的 %s 伤害降低 %s 。"),
                pad, new Color[]{hl, hl, hl, hl, good},  "#",
                Moci_HullmodTooltip.text(textId, "tooltip.kinetic", "动能"),  "100%",
                Moci_HullmodTooltip.text(textId, "tooltip.he", "高爆"),  "50%");
    }
}
