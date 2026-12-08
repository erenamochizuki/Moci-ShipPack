package data.scripts.weapons.onhit;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ProximityExplosionEffect;
import org.lazywizard.lazylib.MathUtils;
import data.scripts.weapons.render.Moci_YamatoType3Visuals;

/** Visuals for the Yamato Type 3 shell's proximity burst. */
public class Moci_YamatoHEExplosionEffect implements ProximityExplosionEffect {
    @Override
    public void onExplosion(DamagingProjectileAPI explosion, DamagingProjectileAPI originalProjectile) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) return;

        Moci_YamatoType3Visuals.burst(engine, explosion.getLocation(), MathUtils.getRandomNumberInRange(0f, 360f));
    }
}
