package data.hullmods.mobilesuit;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;

import java.awt.Color;

public final class Moci_PsycommuControl extends BaseHullMod {
    public static final String RESPONSE = "moci_psycommu_control_response";
    private static final int PEAK = 25, DECAY = 50, TRACKING = 35, CONTROL = 25;

    @Override public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        stats.getPeakCRDuration().modifyPercent(id, PEAK);
        stats.getCRLossPerSecondPercent().modifyPercent(id, DECAY);
        stats.getWeaponTurnRateBonus().modifyPercent(id, TRACKING);
        stats.getBeamWeaponTurnRateBonus().modifyPercent(id, TRACKING);
        stats.getAutofireAimAccuracy().modifyFlat(id, 1f);
        stats.getDynamic().getMod(Stats.PD_BEST_TARGET_LEADING).modifyFlat(id, 1f);
        stats.getAcceleration().modifyPercent(id, CONTROL);
        stats.getDeceleration().modifyPercent(id, CONTROL);
        stats.getTurnAcceleration().modifyPercent(id, CONTROL);
        stats.getDynamic().getMod(RESPONSE).modifyPercent(id, CONTROL);
    }

    @Override public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        for (WeaponAPI w : ship.getAllWeapons()) {
            if (w.isDecorative()) continue;
            w.setPDAlso(true);
        }
    }

    @Override public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize size, ShipAPI ship, boolean forSpec) {
        return false;
    }

    @Override public void addPostDescriptionSection(TooltipMakerAPI tip, ShipAPI.HullSize size,
            ShipAPI ship, float width, boolean forSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tip.addPara("面向 %s 的脑波操控与感知系统，将意念直连机体与武器。", pad, hl, "NewType");
        tip.addSectionHeading("船插效果", Alignment.MID, opad);
        tip.addPara("- 峰值时间提高 %s ，但战备(CR)衰减速率加快 %s 。",
                pad, new Color[]{good, bad}, PEAK + "%", DECAY + "%");
        tip.addPara("- 武器转向速度提高 %s ，显著增强自动瞄准与点防提前量。",
                pad, good, TRACKING + "%");
        tip.addPara("- 所有非装饰武器均具备 %s 能力。", pad, good, "点防御");
        tip.addPara("- 加减速、转向加速度与机体行动响应速度提高 %s 。",
                pad, good, CONTROL + "%");
    }
}
