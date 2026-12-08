package data.scripts.weapons.units;

import com.fs.starfarer.api.AnimationAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.WeaponAPI;

import java.util.List;

public class Moci_NZ666WingCoverEffect implements EveryFrameWeaponEffectPlugin {
    private static final String BONUS_PREFIX = "moci.nz666.wingBonus.";
    private static final float WING_SPEED_BONUS = 25f;
    private static final float WING_MANEUVER_PERCENT = 10f;

    private boolean controllerActive;
    private String moduleSlotId;
    private String bonusId;
    private ShipAPI module;
    private Moci_NZ666HullPose pose;

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null || weapon.getShip() == null
                || weapon.getSlot() == null || weapon.getAnimation() == null) {
            return;
        }
        ShipAPI parent = weapon.getShip();
        if (!parent.isAlive() || parent.isHulk()) {
            clearWingBonus(parent);
            return;
        }
        if (engine.isPaused()) {
            return;
        }
        if (!controllerActive) {
            sync(weapon, parent.getChildModulesCopy(), Moci_NZ666FullBodyAnimationController.NEUTRAL_MOVEMENT_FRAME);
        } else if (!isLiveInSlot(module, parent)) {
            showFrame(weapon.getAnimation(), weapon.getAnimation().getNumFrames() - 1);
            clearWingBonus(parent);
        } else if (isWingPropulsionOnline(module)) {
            applyWingBonus(parent);
        } else {
            clearWingBonus(parent);
        }
    }

    void setMovementFrame(WeaponAPI cover, List<ShipAPI> children, int frame) {
        controllerActive = true;
        sync(cover, children, frame);
    }

    private void sync(WeaponAPI cover, List<ShipAPI> children, int frame) {
        AnimationAPI animation = cover.getAnimation();
        if (animation == null || animation.getNumFrames() < 2) return;
        if (moduleSlotId == null) {
            String coverSlot = cover.getSlot().getId();
            if (!coverSlot.endsWith("_COVER")) return;
            moduleSlotId = coverSlot.substring(0, coverSlot.length() - "_COVER".length());
            bonusId = BONUS_PREFIX + moduleSlotId;
        }

        ShipAPI parent = cover.getShip();
        ShipAPI match = null;
        for (ShipAPI child : children) {
            if (isLiveInSlot(child, parent)) {
                match = child;
                break;
            }
        }
        int blank = animation.getNumFrames() - 1;
        if (match == null) {
            module = null;
            clearWingBonus(parent);
            showFrame(animation, blank);
            return;
        }
        if (isWingPropulsionOnline(match)) {
            applyWingBonus(parent);
        } else {
            clearWingBonus(parent);
        }
        if (match != module) {
            module = match;
            pose = Moci_NZ666WingPose.forModule(moduleSlotId, match.getHullSpec().getHullId());
        }
        if (frame < 0 || frame >= blank) return;
        showFrame(animation, pose == null ? frame : pose.apply(module, frame));
    }

    /**
     * 翅膀推进单元/引擎是否在线：
     * 模块存活且未过载散热、原生引擎未熄火瘫痪，且 WING_UNIT 推进单元未被摧毁/EMP下线。
     */
    private static boolean isWingPropulsionOnline(ShipAPI wingModule) {
        if (wingModule == null || wingModule.isPhased()) {
            return false;
        }
        if (wingModule.getFluxTracker() != null && wingModule.getFluxTracker().isOverloadedOrVenting()) {
            return false;
        }
        ShipEngineControllerAPI engines = wingModule.getEngineController();
        if (engines != null && (engines.isFlamedOut() || engines.isDisabled())) {
            return false;
        }
        boolean foundUnit = false;
        for (WeaponAPI w : wingModule.getAllWeapons()) {
            if (w != null && w.getSlot() != null && "WING_UNIT".equals(w.getSlot().getId())) {
                foundUnit = true;
                if (w.isDisabled() || w.isPermanentlyDisabled()) {
                    return false;
                }
            }
        }
        return foundUnit;
    }

    private void applyWingBonus(ShipAPI parent) {
        if (parent == null || bonusId == null) return;
        MutableShipStatsAPI stats = parent.getMutableStats();
        stats.getMaxSpeed().modifyFlat(bonusId, WING_SPEED_BONUS);
        stats.getAcceleration().modifyPercent(bonusId, WING_MANEUVER_PERCENT);
        stats.getDeceleration().modifyPercent(bonusId, WING_MANEUVER_PERCENT);
        stats.getMaxTurnRate().modifyPercent(bonusId, WING_MANEUVER_PERCENT);
        stats.getTurnAcceleration().modifyPercent(bonusId, WING_MANEUVER_PERCENT);
    }

    private void clearWingBonus(ShipAPI parent) {
        if (parent == null || bonusId == null) return;
        MutableShipStatsAPI stats = parent.getMutableStats();
        stats.getMaxSpeed().unmodify(bonusId);
        stats.getAcceleration().unmodify(bonusId);
        stats.getDeceleration().unmodify(bonusId);
        stats.getMaxTurnRate().unmodify(bonusId);
        stats.getTurnAcceleration().unmodify(bonusId);
    }

    private boolean isLiveInSlot(ShipAPI child, ShipAPI parent) {
        return child != null && child.getParentStation() == parent && child.getStationSlot() != null
                && moduleSlotId.equals(child.getStationSlot().getId())
                && child.isAlive() && !child.isHulk() && child.getHitpoints() > 0f;
    }

    private static void showFrame(AnimationAPI animation, int frame) {
        animation.pause();
        if (animation.getFrame() != frame) animation.setFrame(frame);
    }
}
