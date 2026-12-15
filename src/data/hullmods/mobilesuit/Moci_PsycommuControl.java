package data.hullmods.mobilesuit;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.Alignment;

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

    @Override public void addPostDescriptionSection(TooltipMakerAPI tip, ShipAPI.HullSize size,
            ShipAPI ship, float width, boolean forSpec) {
        tip.addPara("精神发讯器（PsycoCommunicator）简称赛可缪。", 5f);
        tip.addSectionHeading("核心功能", Alignment.MID, 8f);
        tip.addPara("脑波操控：接收NewType发出的“感应波”（Psycho Wave）并将其转换为电信号，实现仅凭意念操作MS/MA或武器。", 4f);
        tip.addPara("感知增强：提升驾驶员的洞察力、空间感知力和反应速度。", 4f);
        tip.addSectionHeading("船插效果", Alignment.MID, 8f);
        tip.addPara("增加舰船峰值时间，但峰值下降速度加快，舰船能更快的锁定瞄准敌人，同时所有武器均可进行点防御操作，并且增加机体行动的响应速度。", 4f);
    }
}
