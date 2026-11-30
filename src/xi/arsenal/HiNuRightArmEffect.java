package xi.arsenal;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPluginWithAdvanceAfter;
import com.fs.starfarer.api.combat.WeaponAPI;

/**
 * Sole native callback for the owned ordinary Hi-Nu arm. The engine invokes the
 * inherited Moci advance once, preserving its source linkage and recoil. Our
 * after hook selects only this new arm's pose after native weapon operations.
 */
public final class HiNuRightArmEffect
        extends data.scripts.weapons.units.Moci_HiNuHandArmBase
        implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
    @Override protected boolean shouldApplyRecoil(WeaponAPI weapon){RifleBracedPose p=RifleBracedPose.instance(weapon.getShip());return (p==null||p.weight()==0)&&super.shouldApplyRecoil(weapon);}
    @Override
    public void advanceAfter(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null || weapon.getShip() == null) return;
        HiNuHandCannon owner = HiNuHandCannon.instance(weapon.getShip());
        if (owner != null) owner.applyArmPose();
        RifleBracedPose.apply(weapon);
    }
}
