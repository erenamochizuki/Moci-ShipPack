package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

public class Moci_ShroudedLaboratory extends BaseHullMod {

    public static final String ID = "Moci_legion_VIII_shrouded_lab";
    private static final float RANGE_BONUS = 20f;
    private static final float RATE_OF_FIRE_MULT = 1.2f;
    private static final float DAMAGE_MULT = 0.8f;
    private static final float ARMOR_MULT = 0.8f;

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getBallisticWeaponRangeBonus().modifyPercent(id, RANGE_BONUS);
        stats.getEnergyWeaponRangeBonus().modifyPercent(id, RANGE_BONUS);
        stats.getMissileWeaponRangeBonus().modifyPercent(id, RANGE_BONUS);
        stats.getBallisticRoFMult().modifyMult(id, RATE_OF_FIRE_MULT);
        stats.getEnergyRoFMult().modifyMult(id, RATE_OF_FIRE_MULT);
        stats.getMissileRoFMult().modifyMult(id, RATE_OF_FIRE_MULT);
        stats.getBallisticWeaponDamageMult().modifyMult(id, DAMAGE_MULT);
        stats.getEnergyWeaponDamageMult().modifyMult(id, DAMAGE_MULT);
        stats.getMissileWeaponDamageMult().modifyMult(id, DAMAGE_MULT);
        stats.getArmorBonus().modifyMult(id, ARMOR_MULT);
    }

    public static boolean hasLaboratory(ShipAPI ship) {
        return ship != null && ship.getVariant() != null && ship.getVariant().hasHullMod(ID);
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        return index >= 0 && index < 4 ? "20%" : null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_legion_VIII_shrouded_lab", "tooltip.t01", "第八战斗群-隐匿实验室更倾向于在远距离进行火力投射。"), pad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_legion_VIII_shrouded_lab", "tooltip.t02", "所有武器射程提高 %s ，所有武器射速提高 %s 。"),
                opad, new Color[]{good, good},
                Math.round(RANGE_BONUS) + "%",
                Math.round((RATE_OF_FIRE_MULT - 1f) * 100f) + "%");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_legion_VIII_shrouded_lab", "tooltip.t03", "所有武器单发伤害降低 %s ，舰体装甲值降低 %s 。"),
                pad, new Color[]{bad, bad},
                Math.round((1f - DAMAGE_MULT) * 100f) + "%",
                Math.round((1f - ARMOR_MULT) * 100f) + "%");
    }
}
