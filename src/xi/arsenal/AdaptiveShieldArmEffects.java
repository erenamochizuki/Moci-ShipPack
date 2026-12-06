package xi.arsenal;

import data.scripts.weapons.units.Moci_HiNuShieldCannon;
import data.scripts.weapons.units.Moci_MsRifleProfile;

import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_noHide;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_Hide;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_NoDefense;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_RX0;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_keepdef;
import data.scripts.weapons.units.Moci_MSZ006ShieldArmEffect;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPluginWithAdvanceAfter;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.weapons.*;

/** One native callback wrapper; the original arm callback keeps its animation, hiding and muzzle work. */
public final class AdaptiveShieldArmEffects implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
    private EveryFrameWeaponEffectPlugin original;
    private String weaponId;

    @Override public void advance(float amount,CombatEngineAPI engine,WeaponAPI weapon) {
        if(original==null) {
            weaponId=weapon.getId();
            original=createOriginal(AdaptiveShieldGuard.originalEffect(engine,weaponId));
        } else if(!weaponId.equals(weapon.getId()))throw new IllegalStateException("Shield arm callback was shared by different weapons");
        original.advance(amount,engine,weapon);
        AdaptiveShieldGuard.recordFrame(amount,engine,weapon);
    }
    @Override public void advanceAfter(float amount,CombatEngineAPI engine,WeaponAPI weapon) {
        if(original instanceof EveryFrameWeaponEffectPluginWithAdvanceAfter after)after.advanceAfter(amount,engine,weapon);
        if(engine!=null&&!engine.isPaused()){AdaptiveShieldGuard.applyAfter(weapon);if(leftHandOpen(weapon.getShip())&&"Moci_RX_93_v2_arm_left".equals(weapon.getId())&&weapon.getAnimation()!=null)weapon.getAnimation().setFrame(0);
            RifleFiringPose.apply(weapon);ZetaTetherPose.apply(weapon);ZetaBeamDeflection.applyPose(weapon);RifleBracedPose.apply(weapon);Moci_HiNuShieldCannon.applyArm(weapon);}
    }
    /** 右臂展开炮试装型一直张开左手；普通海牛只在双手托枪时张开左手去托护木。 */
    private static boolean leftHandOpen(ShipAPI ship){if(HiNuHandCannon.supports(ship))return true;RifleBracedPose brace=RifleBracedPose.instance(ship);return brace!=null&&brace.weight()>0&&Moci_MsRifleProfile.of(ship)==Moci_MsRifleProfile.HINU;}
    /** Structural observers may unwrap this callback; observers must never advance the returned delegate. */
    public static EveryFrameWeaponEffectPlugin originalEffect(EveryFrameWeaponEffectPlugin effect) {
        return effect instanceof AdaptiveShieldArmEffects wrapper?wrapper.original:effect;
    }
    static EveryFrameWeaponEffectPlugin createOriginal(String name) {
        return switch(name) {
            case "data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm" -> new Moci_MechProjDecoWeaponEffect_shield_arm();
            case "data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_Hide" -> new Moci_MechProjDecoWeaponEffect_shield_arm_Hide();
            case "data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_keepdef" -> new Moci_MechProjDecoWeaponEffect_shield_arm_keepdef();
            case "data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_RX0" -> new Moci_MechProjDecoWeaponEffect_shield_arm_RX0();
            case "data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_NoDefense" -> new Moci_MechProjDecoWeaponEffect_shield_arm_NoDefense();
            case "data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_noHide" -> new Moci_MechProjDecoWeaponEffect_noHide();
            case "data.scripts.weapons.units.Moci_MSZ006ShieldArmEffect" -> new Moci_MSZ006ShieldArmEffect();
            default -> throw new IllegalArgumentException("Unsupported original shield-arm callback: "+name);
        };
    }
}
