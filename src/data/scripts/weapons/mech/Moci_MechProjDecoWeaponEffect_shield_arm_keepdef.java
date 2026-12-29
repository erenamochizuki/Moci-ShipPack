package data.scripts.weapons.mech;

/** 乍得·多加专用。开启能量盾时仍可进入预备姿态，原武器开火时让出控制。 */
public class Moci_MechProjDecoWeaponEffect_shield_arm_keepdef extends Moci_MechProjDecoWeaponEffect_shield_arm {
    public Moci_MechProjDecoWeaponEffect_shield_arm_keepdef() {
        super(Control.KEEP_DEFENSE);
    }
}
