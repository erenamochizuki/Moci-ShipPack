package xi.arsenal;

import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.combat.entities.MovingRay;
import java.util.concurrent.ThreadLocalRandom;
import org.lwjgl.util.vector.Vector2f;

/** Spread changes the already paid native ray, including its actual collision direction. */
final class XiPulseExecutionSpread {
    static final String KEY="xi.arsenal.execution.spreadDegrees";
    static float apply(DamagingProjectileAPI projectile,int round){
        float half=6f+4f*Math.max(0,Math.min(1,(round-1)/13f));
        float offset=(float)ThreadLocalRandom.current().nextDouble(-half,half);
        float originalFacing=projectile.getFacing();
        double a=Math.toRadians(offset);float c=(float)Math.cos(a),s=(float)Math.sin(a);
        if(projectile instanceof MovingRay ray){
            // The native extender follows from->to; facing/velocity alone do not steer a MovingRay.
            Vector2f from=ray.getFrom(),to=ray.getTo();float x=to.x-from.x,y=to.y-from.y;
            to.set(from.x+x*c-y*s,from.y+x*s+y*c);
            // MovingRay.getFacing derives from these endpoints. setFacing would rotate a second time
            // and move the ray's origin around its tip, so leave the native muzzle origin intact.
        }else{
            Vector2f velocity=projectile.getVelocity(),inherited=projectile.getSource().getVelocity();
            float x=velocity.x-inherited.x,y=velocity.y-inherited.y;
            velocity.set(inherited.x+x*c-y*s,inherited.y+x*s+y*c);
            projectile.setFacing(originalFacing+offset);
        }
        projectile.setCustomData(KEY,offset);
        return offset;
    }
    /** Shot impulses excite a damped angular spring; only the owner's local clock advances it. */
    static final class Recoil {
        float angle,velocity,peak;int impulses;
        void impulse(float scatter){velocity=Math.max(-260,Math.min(260,velocity+scatter*35));impulses++;}
        void advance(float dt){
            // The damped response has fully settled after two seconds. Bound the native substeps.
            if (!Float.isFinite(dt) || dt >= 2f) { angle = velocity = 0; return; }
            for(float left=dt;left>0;){float h=Math.min(left,1f/240);left-=h;velocity+=(-1024*angle-44.8f*velocity)*h;angle+=velocity*h;
                if(Math.abs(angle)>6){angle=Math.copySign(6,angle);if(angle*velocity>0)velocity=0;}peak=Math.max(peak,Math.abs(angle));}
        }
        void reset(){angle=velocity=peak=0;impulses=0;}
        java.util.Map<String,Object> status(){return java.util.Map.of("angle",angle,"angularVelocity",velocity,"peakDegrees",peak,"impulses",impulses,"limitDegrees",6);}
    }
}
