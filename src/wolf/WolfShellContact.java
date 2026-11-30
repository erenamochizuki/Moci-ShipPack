package wolf;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.util.Misc;
import java.util.List;
import org.lwjgl.util.vector.Vector2f;

/** Sweeps the additional component silhouettes for a live Wolf hand-cannon round. */
public final class WolfShellContact extends BaseEveryFrameCombatPlugin implements OnFireEffectPlugin {
    private CombatEngineAPI engine;
    private DamagingProjectileAPI shot;
    private final Vector2f previous=new Vector2f();
    private static final String TRACKED="moci.wolf.componentShot";

    @Override public void onFire(DamagingProjectileAPI shell,WeaponAPI gun,CombatEngineAPI combat){
        track(combat,shell);
    }
    static void track(CombatEngineAPI combat,DamagingProjectileAPI shell){
        if(shell.getCustomData().containsKey(TRACKED))return;
        shell.setCustomData(TRACKED,true);
        var tracker=new WolfShellContact();
        tracker.engine=combat;
        tracker.shot=shell;
        tracker.previous.set(shell.getSpawnLocation());
        combat.addPlugin(tracker);
    }
    @Override public void advance(float dt,List<InputEventAPI> events){
        if(engine.isPaused() || dt<=0)return;
        if(!engine.isEntityInPlay(shot) || shot.isExpired() || shot.didDamage() || shot.isFading()){
            engine.removePlugin(this);
            return;
        }
        Vector2f now=shot.getLocation(), v=shot.getVelocity();
        Vector2f end=new Vector2f(now).translate(v.x*dt,v.y*dt);
        float length=Misc.getDistance(previous,end), nativeDistance=Float.POSITIVE_INFINITY, best=Float.POSITIVE_INFINITY;
        ShipAPI victim=null;
        WolfClawSurface.Hit first=null;
        for(ShipAPI ship:engine.getShips()){
            if(ship==shot.getSource() || ship.isPhased() || ship.getCollisionClass()==CollisionClass.NONE)continue;
            boolean enemy=shot.getSource()!=null && WolfAim.solidEnemy(shot.getSource(),ship);
            float reach=Math.max(ship.getCollisionRadius(),enemy?WolfClawSurface.reach(ship):0);
            if(ship.getShield()!=null && ship.getShield().isOn())
                reach=Math.max(reach,Misc.getDistance(ship.getLocation(),ship.getShield().getLocation())+ship.getShield().getRadius());
            if(Misc.getDistance(ship.getLocation(),previous)>length+reach)continue;
            Vector2f hull=WolfClawSurface.hullOrShield(ship,previous,end);
            if(hull!=null)nativeDistance=Math.min(nativeDistance,Misc.getDistance(previous,hull));
            if(!enemy)continue;
            var hit=WolfClawSurface.first(ship,previous,hull==null?end:hull);
            if(hit!=null){
                float d=Misc.getDistance(previous,hit.point());
                if(d<best){best=d;victim=ship;first=hit;}
            }
        }
        if(first!=null && best+.05f<nativeDistance){
            for(var rock:engine.getAsteroids()){
                if(Misc.intersectSegmentAndCircle(previous,first.point(),rock.getLocation(),rock.getCollisionRadius())!=null){
                    previous.set(now);return;
                }
            }
            Vector2f point=first.point();
            engine.removePlugin(this);
            shot.setCollisionClass(CollisionClass.NONE);
            engine.applyDamage(shot,victim,point,shot.getDamageAmount(),shot.getDamageType(),shot.getEmpAmount(),false,false,shot.getSource(),true);
            new WolfCannonImpact().onHit(shot,victim,point,false,null,engine);
            engine.removeEntity(shot);
        }else previous.set(now);
    }
}
