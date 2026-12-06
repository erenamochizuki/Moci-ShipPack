package data.hullmods.mobilesuit;

import data.scripts.combat.Moci_DrivingView;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.Alignment;

public final class Moci_PsycommuControl extends BaseHullMod {
    public static final String RESPONSE = "moci_psycommu_control_response";
    private static final String CAMERA_ON = "Moci_PsycommuCameraOn", CAMERA_OFF = "Moci_PsycommuCameraOff";
    private static final String LAST_ON = "moci_psycommu_last_on", LAST_OFF = "moci_psycommu_last_off";
    private static final String SUSPENDED = "moci_driving_view_unavailable";
    private static final int PEAK = 25, DECAY = 50, TRACKING = 35, CONTROL = 25;

    @Override public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        updateCameraMode(stats.getVariant());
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

    // Refit can remove the current entry or install its opposite. Remember the committed choice.
    private static void updateCameraMode(ShipVariantAPI variant) {
        if (variant == null) return;
        boolean on = variant.hasHullMod(CAMERA_ON);
        boolean off = variant.hasHullMod(CAMERA_OFF);
        if (!Moci_DrivingView.available()) {
            if (on != off) {
                variant.addTag(on ? LAST_ON : LAST_OFF);
                variant.removeTag(on ? LAST_OFF : LAST_ON);
            }
            if (on) variant.removeMod(CAMERA_ON);
            if (off) variant.removeMod(CAMERA_OFF);
            if (!variant.hasTag(SUSPENDED)) variant.addTag(SUSPENDED);
            return;
        }
        if (variant.hasTag(SUSPENDED)) {
            variant.removeTag(SUSPENDED);
            if (!on && !off) {
                on = !variant.hasTag(LAST_OFF);
                off = !on;
                variant.addMod(on ? CAMERA_ON : CAMERA_OFF);
            }
        }
        if (on && off) {
            on = variant.hasTag(LAST_OFF);
            variant.removeMod(on ? CAMERA_OFF : CAMERA_ON);
        } else if (!on && !off) {
            on = !variant.hasTag(LAST_ON);
            variant.addMod(on ? CAMERA_ON : CAMERA_OFF);
        }
        String current = on ? LAST_ON : LAST_OFF;
        if (!variant.hasTag(current)) variant.addTag(current);
        variant.removeTag(on ? LAST_OFF : LAST_ON);
    }

    /** Built-in controller for ships that only use the refit camera switch. */
    public static final class CameraController extends BaseHullMod {
        @Override public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
            updateCameraMode(stats.getVariant());
        }
    }

    public static final class CameraMode extends BaseHullMod {
        @Override public boolean isApplicableToShip(ShipAPI ship) {
            if (ship == null || ship.getVariant() == null || !Moci_DrivingView.available()) return false;
            ShipVariantAPI variant = ship.getVariant();
            return variant.hasHullMod("Moci_PsycommuCameraController") || variant.hasHullMod("Moci_PsycommuControl");
        }
        @Override public boolean showInRefitScreenModPickerFor(ShipAPI ship) { return isApplicableToShip(ship); }
        @Override public int getDisplayCategoryIndex() { return 2; }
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
        if (Moci_DrivingView.available()) tip.addPara("在装配界面选择“机体第一视角驾驶（开）”或“机体第一视角驾驶（关）”即可切换视角。", 8f);
    }
}
