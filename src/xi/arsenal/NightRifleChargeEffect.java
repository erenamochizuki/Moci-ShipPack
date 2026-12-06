package xi.arsenal;

import data.scripts.weapons.units.Moci_MsRifleModes;
import data.scripts.weapons.units.Moci_NightingaleOptics;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPluginWithAdvanceAfter;
import com.fs.starfarer.api.combat.WeaponAPI;

/**
 * Nightingale rifle charge visual. Native firing, charge, ammo and collision live elsewhere;
 * this only reports the real charge level to Moci_NightingaleOptics for the muzzle gather effect.
 * 2026-12-05 起同时是夜莺“点射 / 蓄力照射”控制器 {@link Moci_MsRifleModes} 的入口：惰性登记并在原生 advance 前后放行 / 对齐。
 */
public final class NightRifleChargeEffect implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
    public static final String WEAPON_ID="MSN_04_2_arm_right_rifle";
    private WeaponAPI boundWeapon;
    private CombatEngineAPI boundEngine;
    private float lastCharge;

    @Override public void advance(float amount,CombatEngineAPI engine,WeaponAPI weapon){
        if(engine==null||weapon==null)throw new IllegalArgumentException("Nightingale charge visual requires native engine and weapon");
        if(!WEAPON_ID.equals(weapon.getId()))throw new IllegalArgumentException("Nightingale charge visual bound to the wrong weapon");
        if(boundWeapon==null){boundWeapon=weapon;boundEngine=engine;}
        else if(boundWeapon!=weapon||boundEngine!=engine)throw new IllegalStateException("Nightingale charge visual instance changed ownership");
        if(!Float.isFinite(amount)||amount<=0f||engine.isPaused())return;
        if(weapon.getShip()!=null){Moci_MsRifleModes.ensure(weapon.getShip());Moci_MsRifleModes.beforeWeapon(weapon);}
        float charge=weapon.getChargeLevel();
        if(!Float.isFinite(charge)||!weapon.isFiring()){lastCharge=0;return;}
        charge=Math.max(0f,Math.min(1f,charge));
        // 旧的 PsychoArmamentVisuals 光学层已整体停用，蓄力聚能改由 Moci_NightingaleOptics 画。
        // 只在充能上升段画（开火后的回落段不画）。
        boolean rising=charge>lastCharge||charge>=1f&&lastCharge>=1f;lastCharge=charge;
        if(rising&&charge>=.05f)Moci_NightingaleOptics.rifleCharge(engine,weapon,charge);
    }

    @Override public void advanceAfter(float amount,CombatEngineAPI engine,WeaponAPI weapon){
        if(engine==null||weapon==null||weapon.getShip()==null||engine.isPaused())return;
        Moci_MsRifleModes.afterWeapon(weapon);
    }
}
