package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.BeamWeaponSpecAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.loading.MissileSpecAPI;
import org.json.JSONException;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

final class KshatriyaChestFlak {
    private static final Color MINT_PARTICLES = new Color(158,250,212); // Far end of the scatter ribbon.
    private static final float CHARGED_DAMAGE = 500f;
    private static final float SCATTER_DAMAGE = CHARGED_DAMAGE * KshatriyaChestCannon.SCATTER_TOTAL_MULT
            * KshatriyaChestCannon.CHARGED_COUNT / KshatriyaChestCannon.SCATTER_COUNT;
    private KshatriyaChestFlak() {}

    static void detonate(CombatEngineAPI engine, WeaponAPI gun, Vector2f point, boolean scatter) {
        MissileSpecAPI canister = (MissileSpecAPI) Global.getSettings().getWeaponSpec("canister_flak").getProjectileSpec();
        DamagingExplosionSpec blast;
        try {
            // The native canister burst is stored on the proximity fuse.
            blast = DamagingExplosionSpec.loadFromJSON(canister.getBehaviorJSON().getJSONObject("explosionSpec"));
        } catch (JSONException e) {
            throw new IllegalStateException("Invalid canister_flak proximity fuse explosionSpec", e);
        }
        // Xi shares the muzzle, flight and impact effects without gaining a new damage source.
        float damage = scatter ? SCATTER_DAMAGE : CHARGED_DAMAGE;
        if (!"Moci_NZ_666_chest_mega".equals(gun.getId())) {
            damage = 0f;
            blast.setCollisionClass(CollisionClass.NONE);
            blast.setCollisionClassByFighter(CollisionClass.NONE);
        }
        blast.setDamageType(DamageType.FRAGMENTATION);
        blast.setMaxDamage(damage);
        blast.setMinDamage(damage * 0.25f);
        blast.setRadius(100f);
        blast.setCoreRadius(50f);
        blast.setDetailedExplosionRadius(120f);
        blast.setDetailedExplosionFlashRadius(270f);
        BeamWeaponSpecAPI beam = (BeamWeaponSpecAPI) gun.getOriginalSpec();
        // The native beam sprites are transparent because the ribbons are drawn by the chest renderer.
        // Keep the palette and give the explosion its own fully visible colors.
        Color green = new Color(beam.getFringeColor().getRGB());
        blast.setExplosionColor(green);
        blast.setDetailedExplosionFlashColorFringe(green);
        blast.setDetailedExplosionFlashColorCore(new Color(beam.getCoreColor().getRGB()));
        blast.setParticleColor(MINT_PARTICLES);
        engine.spawnDamagingExplosion(blast, gun.getShip(), point);
    }
}
