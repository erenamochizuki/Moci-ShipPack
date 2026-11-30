package wolf;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;

/** Direct hits and nearby contacts share the engine's normal HE damage pipeline. */
public final class WolfCannonImpact implements OnHitEffectPlugin {
    private static final Color SPARK = new Color(255, 193, 118);
    private static final Color BLAST = new Color(255, 153, 82);

    @Override public void onHit(DamagingProjectileAPI shot,CombatEntityAPI target,Vector2f point,
                                boolean shieldHit,ApplyDamageResultAPI result,CombatEngineAPI engine){
        float damage = shot.getDamageAmount();
        float impact=damage/WolfImpactResponse.ATTACK_DAMAGE_SCALE;
        var spec = new DamagingExplosionSpec(.16f, 28f, 9f, damage*.35f, damage*.08f,
                CollisionClass.PROJECTILE_FF, CollisionClass.PROJECTILE_FIGHTER,
                2.5f, 5f, .74f, 28, SPARK, BLAST);
        spec.setDamageType(DamageType.HIGH_EXPLOSIVE);
        spec.setUseDetailedExplosion(true);
        spec.setDetailedExplosionRadius(49f);
        spec.setDetailedExplosionFlashRadius(55f);
        spec.setDetailedExplosionFlashDuration(.29f);
        spec.setSoundSetId("explosion_flak");
        spec.setSoundVolume(.55f);
        spec.setEffect((explosion, other, at, shield, applied, combat) -> {
            if (other instanceof ShipAPI nearby && applied != null) {
                float power = applied.getTotalDamageToArmor()+applied.getDamageToHull()+applied.getDamageToShields();
                WolfImpactResponse.shellHit(shot.getSource(),nearby,at,Vector2f.sub(at,explosion.getLocation(),null),power);
            }
        });
        var blast = engine.spawnDamagingExplosion(spec, shot.getSource(), new Vector2f(point));
        blast.addDamagedAlready(target);
        if (!(target instanceof ShipAPI ship)) return;
        WolfImpactResponse.shellHit(shot.getSource(),ship,point,WolfGrip.rotate(1f,0f,shot.getFacing()),impact);
        if(shieldHit)return;
        Vector2f axis=WolfGrip.rotate(1f,0f,shot.getFacing());
        Vector2f surface=new Vector2f(point);
        // Native hull polygons can project past the painted armor. Follow the incoming
        // ray only to the first visible surface, so the same plate takes damage and heat.
        WeaponAPI part=null;
        for(int depth=0;depth<=Math.min(24f,ship.getCollisionRadius());depth+=2){
            Vector2f candidate=new Vector2f(point).translate(axis.x*depth,axis.y*depth);
            WeaponAPI top=WolfClawSurface.at(ship,candidate);
            if(top==null && !WolfClawSurface.supportsPalm(ship,candidate,axis,0f))continue;
            surface=candidate;
            part=top;
            break;
        }
        WeaponAPI component=part==null?null:WolfClawSurface.componentAt(ship,surface);
        float applied=result==null?0f:result.getTotalDamageToArmor()+result.getDamageToHull();
        if(component!=null){
            float before=component.getCurrHealth();
            WolfClawSurface.damagePart(component,damage);
            applied=Math.max(applied,before-component.getCurrHealth());
        }
        Vector2f inside=new Vector2f(surface).translate(axis.x*3f,axis.y*3f);
        if(part!=null && WolfClawSurface.covers(part,inside) ||
                part==null && WolfClawSurface.supportsPalm(ship,inside,axis,0f))surface=inside;
        WolfArmorWear.scorch(engine,ship,part,surface,impact,applied);
    }
}
