package data.scripts.weapons.units;

import data.scripts.weapons.animation.Moci_RifleFireRing;
import xi.arsenal.*;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import org.lwjgl.util.vector.Vector2f;

/** 夜莺米加粒子步枪弹丸（Moci_fw_night_rifle_shot）的开火 / 命中特效入口：通用开火环 + {@link Moci_NightingaleOptics}。 */
public final class Moci_NightRifleShotFx implements OnFireEffectPlugin, OnHitEffectPlugin {
    private static final String HIT_KEY = "xi.arsenal.nightRifle.hitFx";

    @Override public void onFire(DamagingProjectileAPI projectile, WeaponAPI weapon, CombatEngineAPI engine) {
        Moci_RifleFireRing.projectileFired(projectile, weapon, engine);
        Moci_NightingaleOptics.rifleFired(projectile, weapon, engine);
    }

    @Override public void onHit(DamagingProjectileAPI projectile, CombatEntityAPI target, Vector2f point, boolean shieldHit,
            ApplyDamageResultAPI result, CombatEngineAPI engine) {
        // 穿透战机/导弹时同一发可能命中多次，命中特效每发只放一次。
        if (Boolean.TRUE.equals(projectile.getCustomData().get(HIT_KEY))) return;
        projectile.setCustomData(HIT_KEY, Boolean.TRUE);
        Moci_NightingaleOptics.rifleHit(point, target, shieldHit, engine);
    }
}
