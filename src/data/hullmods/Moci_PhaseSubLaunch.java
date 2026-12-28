package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;
import data.shipsystems.scripts.deepdive.Moci_DeepDiveWeaponControl;

import java.awt.Color;

public class Moci_PhaseSubLaunch extends BaseHullMod {
    public static final String HULLMOD_ID = "Moci_PhaseSubLaunch";
    private static final String TEXT_ID = HULLMOD_ID;
    private static final String TARGET_HULL_ID = "Moci_TDD_1";

    private static final float SUB_LAUNCH_BONUS = 1.2f;

    /** 由潜射管理器在成功登记时调用一次；退潜后保留发射加成。 */
    public static void applySubLaunchBonus(MissileAPI missile) {
        ShipAPI source = missile.getSourceAPI();
        if (source == null || source.getVariant() == null
                || !source.getVariant().hasHullMod(HULLMOD_ID)) {
            return;
        }
        missile.getEngineStats().getMaxSpeed().modifyMult(HULLMOD_ID, SUB_LAUNCH_BONUS);
        missile.updateMaxSpeed();
        missile.setMaxFlightTime(missile.getMaxFlightTime() * SUB_LAUNCH_BONUS);
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        if (Moci_DeepDiveWeaponControl.isTdd(ship)) {
            Moci_DeepDiveWeaponControl.attach(ship);
        }
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        if (ship == null || ship.getHullSpec() == null) {
            return false;
        }
        return TARGET_HULL_ID.equals(ship.getHullSpec().getBaseHullId());
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        return Moci_TextLoader.getText(TEXT_ID, "description.unapplicable_reason");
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
        int bonusPct = Math.round((SUB_LAUNCH_BONUS - 1f) * 100f);

        tooltip.addPara("这艘舰船使用了非常规的相位系统，进入 P 空间时雷达信号会完全消失，并允许部分武器在相位空间中发射。", pad);
        Moci_HullmodTooltip.addPhaseSectionHeading(tooltip, "特殊效果", opad);
        tooltip.addPara("%s 处于 %s 时，由内置或隐藏挂点发射的导弹同步进入 %s 潜航，逼近敌舰后再脱离现形。",
                pad, new Color[]{hl, hl, hl}, "#", "深潜状态", "相位");
        tooltip.addPara("%s 深潜期间发射的导弹，飞行速度与最大续航时间各提高 %s 。",
                pad, new Color[]{hl, good}, "#", bonusPct + "%");
        tooltip.addPara("%s 深潜期间，非内置或隐藏挂点的外置武器 %s 。", pad, new Color[]{hl, bad}, "#", "无法开火");
    }
}
