package xi.arsenal;
import com.fs.starfarer.api.combat.*;
/** Visible manual command only; the real fist sweep owns damage, never a dummy projectile. */
public final class HiNuUnarmedWeaponEffect implements EveryFrameWeaponEffectPlugin {
 public void advance(float amount,CombatEngineAPI engine,WeaponAPI weapon){weapon.setForceNoFireOneFrame(true);weapon.stopFiring();}
}
