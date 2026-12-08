package xi.arsenal;

import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_noHide;

/** Exactly one original arm callback, then a pure shared release-pose/muzzle reconciliation. */
public final class ZetaRifleArmEffect extends Moci_MechProjDecoWeaponEffect_noHide implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
    private WeaponAPI rifle, wrist;

    @Override protected boolean shouldApplyRecoil(WeaponAPI weapon){RifleBracedPose p=RifleBracedPose.instance(weapon.getShip());return (p==null||p.weight()==0)&&super.shouldApplyRecoil(weapon);}
    @Override public void advance(float amount,CombatEngineAPI engine,WeaponAPI arm){if(engine==null||engine.isPaused())return;ZetaRifleModes.alignInactiveSource(arm.getShip());super.advance(amount,engine,arm);}
    @Override public void advanceAfter(float amount,CombatEngineAPI engine,WeaponAPI arm){
        if(engine==null||engine.isPaused()||!ZetaRifleModes.msForm(arm.getShip()))return;ZetaRifleModes.alignInactiveSource(arm.getShip());
        if (rifle == null) {
            rifle = ZetaRifleMount.slot(arm.getShip(), ZetaRifleModes.SOURCE_SLOT);
            wrist = ZetaRifleMount.slot(arm.getShip(), ZetaWristMount.RIGHT_SLOT);
        }
        if (rifle != null) {
            if (ZetaWristMount.aimsArm(wrist)) rifle.setCurrAngle(wrist.getCurrAngle());
            arm.setCurrAngle(rifle.getCurrAngle());
        }
        RifleFiringPose.apply(arm);ZetaTetherPose.apply(arm);ZetaBeamDeflection.applyPose(arm);RifleBracedPose.apply(arm);ZetaRifleModes.alignInactiveSource(arm.getShip());
    }
}
