package xi.arsenal;
import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;
/** Transform the authored wing root before its one native drone-controller tick. */
public final class HiNuWingBraceEffect extends data.scripts.weapons.animation.Moci_HSITunnelController_new implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
 @Override protected Vector2f dockingOrigin(WeaponAPI weapon){return RifleBracedPose.hiNuWingOrigin(weapon);}
 @Override public void advance(float dt,CombatEngineAPI engine,WeaponAPI weapon){
  if(engine!=null&&!engine.isPaused())RifleBracedPose.applyHiNuWing(weapon);
  super.advance(dt,engine,weapon);
 }
 @Override public void advanceAfter(float dt,CombatEngineAPI engine,WeaponAPI weapon){if(engine!=null&&!engine.isPaused())RifleBracedPose.applyHiNuWing(weapon);}
}
