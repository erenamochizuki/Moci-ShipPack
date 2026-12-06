package data.scripts.weapons.animation;

import xi.arsenal.*;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.OnFireEffectPlugin;
import com.fs.starfarer.api.combat.WeaponAPI;

/** .proj 里直接挂的开火环（没有自己 onFire 的步枪弹丸用）：{@code "onFireEffect":"data.scripts.weapons.animation.Moci_RifleFireRingOnFire"}。 */
public final class Moci_RifleFireRingOnFire implements OnFireEffectPlugin {
    @Override public void onFire(DamagingProjectileAPI projectile, WeaponAPI weapon, CombatEngineAPI engine) {
        Moci_RifleFireRing.projectileFired(projectile, weapon, engine);
    }
}
