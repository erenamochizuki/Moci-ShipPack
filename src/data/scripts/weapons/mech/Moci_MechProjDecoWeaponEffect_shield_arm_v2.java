package data.scripts.weapons.mech;

import com.fs.starfarer.api.combat.WeaponAPI;

/** 兼容旧版独立盖板武器。第 0 帧显示盾，第 1 帧表示破坏。 */
public class Moci_MechProjDecoWeaponEffect_shield_arm_v2 extends Moci_MechProjDecoWeaponEffect_shield_arm {
    @Override
    protected boolean prepareArm(WeaponAPI weapon) {
        if (coverWeapon != null) {
            coverWeapon.setCurrAngle(weapon.getCurrAngle());
            if (coverWeapon.getAnimation() != null) coverWeapon.getAnimation().setFrame(shieldAlive() ? 0 : 1);
        }
        return true;
    }
}
