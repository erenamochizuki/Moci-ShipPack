package data.scripts.weapons.mech;

/** 原武器动作只跟随 SOURCE 与挥刀，不进入固定防御姿态。 */
public class Moci_MechProjDecoWeaponEffect_shield_arm_NoDefense extends Moci_MechProjDecoWeaponEffect_shield_arm {
    public Moci_MechProjDecoWeaponEffect_shield_arm_NoDefense() {
        super(Control.FOLLOW_ONLY);
    }
}
