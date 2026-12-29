package data.hullmods.carrier;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import data.scripts.util.Moci_TextLoader;

import java.awt.*;
import java.util.Map;

public class Moci_CargoCarrierDeck extends BaseHullMod {
    private static final String TEXT_ID = "Moci_cargo_carrier_deck";

    private static final float REFIT_TIME_MULT = 1.5f; // 整备时间增加50%
    private static final float REARM_TIME_FRACTION = 0.4f; // 40%基础整备时间
    private static final float OP_PER_CARGO = 5f; // 每5点OP减少5%货舱
    private static final float MAX_CARGO_REDUCTION = 0.8f; // 最大减少80%

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 应用整备时间惩罚
        stats.getFighterRefitTimeMult().modifyMult(id, REFIT_TIME_MULT);

        // 应用重新起飞时间惩罚
        stats.getDynamic().getMod("fighter_rearm_time_extra_fraction_of_base_refit_time_mod").modifyFlat(id, REARM_TIME_FRACTION);

        // 计算货舱容量惩罚
        float opCost = 0f;
        for (String wingId : stats.getVariant().getFittedWings()) {
            FighterWingSpecAPI spec = Global.getSettings().getFighterWingSpec(wingId);
            opCost += spec.getOpCost(stats);
        }

        // 应用货舱容量惩罚
        float cargoReduction = Math.min(opCost / OP_PER_CARGO * 0.05f, MAX_CARGO_REDUCTION);
        stats.getCargoMod().modifyMult(id, 1f - cargoReduction);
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
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_cargo_carrier_deck", "tooltip.t01", "将货舱空间临时改造为舰载机维护区。这种非专业改造会降低机库作业效率，并占用原本的载货空间。"), pad);
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_cargo_carrier_deck", "tooltip.t02", "改装代价"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_cargo_carrier_deck", "tooltip.t03", "%s 舰载机整备时间延长 %s ，返航重装额外消耗 %s 基础整备时间。"),
                pad, new Color[]{hl, bad, bad},
                "#",
                Math.round((REFIT_TIME_MULT - 1f) * 100f) + "%",
                Math.round(REARM_TIME_FRACTION * 100f) + "%");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_cargo_carrier_deck", "tooltip.t04", "%s 搭载的舰载机每消耗 %s 装配点，本舰货舱容量减少 %s (上限 %s )。"),
                pad, new Color[]{hl, hl, bad, bad},
                "#",
                (int) OP_PER_CARGO + "点",  "5%", Math.round(MAX_CARGO_REDUCTION * 100f) + "%");

        if (!isForModSpec && ship != null && ship.getVariant() != null) {
            MutableShipStatsAPI stats = ship.getMutableStats();
            float opCost = 0f;
            for (String wingId : ship.getVariant().getFittedWings()) {
                FighterWingSpecAPI spec = Global.getSettings().getFighterWingSpec(wingId);
                opCost += spec.getOpCost(stats);
            }
            float cargoReduction = Math.min(opCost / OP_PER_CARGO * 0.05f, MAX_CARGO_REDUCTION);
            if (cargoReduction > 0f) {
                tooltip.addPara(Moci_HullmodTooltip.text("Moci_cargo_carrier_deck", "tooltip.t05", "%s 当前搭载联队已使货舱容量减少 %s 。"),
                        pad, new Color[]{hl, bad},  "#", Math.round(cargoReduction * 100f) + "%");
            }
        }
    }
}
