package xi.arsenal;
import com.fs.starfarer.api.combat.*;
/** Native HiNu shoulder clock remains single-owned. Its WING follower must
 * consume the shared posed torso facing, never either support-hand angle. */
public final class HiNuShoulderBraceEffect extends data.scripts.weapons.mech.Moci_MechShoulderDecoWeaponEffect implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
 @Override public void advance(float dt,CombatEngineAPI engine,WeaponAPI weapon){
  boolean bracing=RifleBracedPose.hiNuUpperBody(weapon.getShip());
  if(bracing)weapon.setCurrAngle(RifleBracedPose.hiNuTorsoFacing(weapon.getShip()));
  super.advance(dt,engine,weapon);
  if(bracing&&wing!=null)RifleBracedPose.applyHiNuWing(wing);
 }
 @Override public void advanceAfter(float dt,CombatEngineAPI engine,WeaponAPI weapon){if(engine!=null&&!engine.isPaused()){RifleFiringPose.apply(weapon);RifleBracedPose.apply(weapon);}}
}
