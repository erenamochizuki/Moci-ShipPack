package data.hullmods;

import java.awt.Color;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

public class Moci_HighEnergyFocus extends BaseHullMod {
    private static final String TEXT_ID = "Moci_high_energy_focus";
    
    private static final float ENERGY_DAMAGE_BONUS = 0.5f; // 能量武器伤害提高50%
    private static final float ENERGY_FLUX_MULT = 1.5f; // 能量武器辐能消耗提高50%

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 提高能量武器伤害
        stats.getEnergyWeaponDamageMult().modifyMult(id, 1f + ENERGY_DAMAGE_BONUS);
        // 提高能量武器辐能消耗
        stats.getEnergyWeaponFluxCostMod().modifyMult(id, ENERGY_FLUX_MULT);
    }


    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        if (!ship.hasListenerOfClass(HighEnergyFocusScript.class)) {
            ship.addListener(new HighEnergyFocusScript(ship));
        }
    }

    public static class HighEnergyFocusScript implements AdvanceableListener {
        private final ShipAPI ship;

        public HighEnergyFocusScript(ShipAPI ship) {
            this.ship = ship;
        }

        @Override
        public void advance(float amount) {
            if (ship == null) return;
            
            ShipSystemAPI system = ship.getSystem();
            if (system != null) {
                // 强制禁用系统
                ship.setShipSystemDisabled(true);
            }
        }
    }


    @Override
    public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize, ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_high_energy_focus", "tooltip.t01", "集成化的高能聚焦系统，通过额外的武器供能管线使能量武器发挥出远超原本的性能。"), pad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_high_energy_focus", "tooltip.t02", "所有能量武器伤害提高 %s ，幅能消耗增加 %s 。"),
                opad, new Color[]{good, bad},
                Math.round(ENERGY_DAMAGE_BONUS * 100f) + "%",
                Math.round((ENERGY_FLUX_MULT - 1f) * 100f) + "%");

        Moci_HullmodTooltip.addWarningHeading(tooltip, Moci_HullmodTooltip.text("Moci_high_energy_focus", "tooltip.t03", "注意"), opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_high_energy_focus", "tooltip.t04", "%s %s 舰船的 %s 。"), pad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_high_energy_focus", "tooltip.t05", "完全禁用"), Moci_HullmodTooltip.text("Moci_high_energy_focus", "tooltip.t06", "战术系统"));
    }
}
