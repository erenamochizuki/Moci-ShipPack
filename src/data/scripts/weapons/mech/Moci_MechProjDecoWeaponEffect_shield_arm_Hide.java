package data.scripts.weapons.mech;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.WeaponAPI;

/** 隐藏 SOURCE 的机型只需额外同步一次开火点，暂停时也维持隐藏。 */
public class Moci_MechProjDecoWeaponEffect_shield_arm_Hide extends Moci_MechProjDecoWeaponEffect_shield_arm {
    private boolean firePointSynced;

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        super.advance(amount, engine, weapon);
        if (engine == null || source == null) return;
        if (!engine.isPaused() && !firePointSynced) {
            syncMuzzle(weapon, source);
            firePointSynced = true;
        }
        hideWeapon(source);
    }
}
