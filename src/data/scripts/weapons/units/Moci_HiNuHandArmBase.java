package data.scripts.weapons.units;

import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_noHide;
import com.fs.starfarer.api.combat.*;
/** Owned HiNu arm: prefer its actual SOURCE over the hidden MAIN cannon. */
public class Moci_HiNuHandArmBase extends Moci_MechProjDecoWeaponEffect_noHide {
 @Override public void advance(float amount,CombatEngineAPI engine,WeaponAPI weapon){
  super.advance(amount,engine,weapon);
  if(engine!=null&&!engine.isPaused()&&source!=null&&sourceMAIN!=null){
   sourceMAIN=null;weapon.setCurrAngle(source.getCurrAngle());
  }
 }
}
