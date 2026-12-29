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

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_PhaseSubLaunch", "tooltip.t01", "采用非常规相位隐匿架构，潜入相位空间期间雷达特征完全归零，并允许内埋发射井在潜航状态下投射制导鱼雷。"), pad);
        Moci_HullmodTooltip.addPhaseSectionHeading(tooltip, Moci_HullmodTooltip.text("Moci_PhaseSubLaunch", "tooltip.t02", "特殊效果"), opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_PhaseSubLaunch", "tooltip.t03", "%s 处于 %s 时，由舰体内埋发射井投射的导弹同步进入 %s 潜航，逼近敌舰后再脱离现形。"),
                pad, new Color[]{hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_PhaseSubLaunch", "tooltip.t04", "深潜状态"), Moci_HullmodTooltip.text("Moci_PhaseSubLaunch", "tooltip.t05", "相位"));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_PhaseSubLaunch", "tooltip.t06", "%s 深潜期间发射的导弹，飞行速度与最大续航时间各提高 %s 。"),
                pad, new Color[]{hl, good},  "#", bonusPct + "%");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_PhaseSubLaunch", "tooltip.t07", "%s 深潜期间，其余外置挂载武器 %s 。"), pad, new Color[]{hl, bad},  "#", Moci_HullmodTooltip.text("Moci_PhaseSubLaunch", "tooltip.t08", "无法开火"));
    }
}
