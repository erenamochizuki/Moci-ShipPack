package xi.arsenal;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;
/** Keep original Xi adapters; explicitly declare the two new native gun layers. */
public final class RifleScaledMount {
 private RifleScaledMount(){}
 public static SpriteAPI sprite(WeaponAPI gun){
  var p=RifleBraceProfile.forWeapon(gun);
  return p==RifleBraceProfile.ZETA?gun.getSprite():p==RifleBraceProfile.HINU?HiNuGripAnchors.nativePart(gun):BeamRifleMount.visibleGunSprite(gun);
 }
 public static Vector2f baseCenter(WeaponAPI gun){var p=RifleBraceProfile.forWeapon(gun);SpriteAPI s=sprite(gun);return p!=null&&p.scaledRig()?new Vector2f(s.getWidth()/2,s.getHeight()/2):BeamRifleMount.baseGunCenter(gun);}
 public static float recoil(WeaponAPI gun){if(HiNuGripAnchors.BAZOOKA.weaponId().equals(gun.getId()))return 0;var p=RifleBraceProfile.forWeapon(gun);return p!=null&&p.scaledRig()?gun.getCooldown()>0?6*Math.max(0,Math.min(1,gun.getCooldownRemaining()/gun.getCooldown())):0:BeamRifleMount.nativeRecoilPixels(gun);}
 public static void reconcile(WeaponAPI gun){if(RifleBraceProfile.forWeapon(gun)==RifleBraceProfile.ZETA)ZetaRifleWeaponEffect.reconcile(gun);else if(gun.getEffectPlugin() instanceof HiNuRifleBraceEffect effect)effect.reconcile();}
}
