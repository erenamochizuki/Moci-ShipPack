package wolf;

import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;

/** Records only motion observable before release. A solution is expressed in combat world coordinates. */
final class WolfThrowLead {
    private ShipAPI target;
    private final Vector2f sample=new Vector2f();
    private float sampleTime, turnRate, acceleration;
    private boolean measured;

    void reset(){
        target=null;sampleTime=turnRate=acceleration=0f;measured=false;
    }
    void observe(ShipAPI next,float dt){
        if(next!=target){
            reset();target=next;
            if(next!=null)sample.set(next.getVelocity());
            return;
        }
        if(target==null)return;
        sampleTime+=dt;
        if(sampleTime<.045f)return;
        Vector2f v=target.getVelocity();
        float a=sample.length(), b=v.length();
        float rate=a>18f && b>18f ? (float)Math.atan2(sample.x*v.y-sample.y*v.x,Vector2f.dot(sample,v))/sampleTime : 0f;
        float weight=measured?(float)-Math.expm1(-sampleTime/.075f):1f;
        turnRate+=weight*(clamp(rate,-2.3f,2.3f)-turnRate);
        acceleration+=weight*(clamp((b-a)/sampleTime,-target.getDeceleration(),target.getAcceleration())-acceleration);
        sample.set(v);sampleTime=0f;measured=true;
    }

    private static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    private void forecast(float seconds,WolfAim aim,Vector2f p){
        if(target==null){p.set(aim.pointX,aim.pointY);return;}
        Vector2f v=target.getVelocity();
        p.set(target.getLocation());
        float speed=v.length();
        if(speed<1f)return;
        float heading=(float)Math.atan2(v.y,v.x);
        float cap=Math.max(speed,target.getMaxSpeed());
        float step=seconds/12f;
        for(int i=0;i<12;i++){
            float t=(i+.5f)*step;
            float s=clamp(speed+acceleration*t,0f,cap);
            float h=heading+turnRate*t;
            p.translate((float)Math.cos(h)*s*step,(float)Math.sin(h)*s*step);
        }
    }
    private final Vector2f predicted=new Vector2f();
    void solve(ShipAPI owner,WolfAim aim,Vector2f origin,Vector2f result){
        Vector2f inherited=owner.getVelocity();
        Vector2f now=target==null?new Vector2f(aim.pointX,aim.pointY):target.getLocation();
        float range=(float)Math.hypot(now.x-origin.x,now.y-origin.y);
        float blend=clamp((range-400f)/1600f,0,1);
        float speed=WolfHammerThrow.SPEED+1450f*blend*blend*(3-2*blend);
        float t=Math.max(0,range-90f)/speed;
        for(int i=0;i<7;i++){
            forecast(t,aim,predicted);
            float dx=predicted.x-origin.x,dy=predicted.y-origin.y;
            float distance=(float)Math.hypot(dx,dy);
            if(distance<.001f){result.set(WolfGrip.rotate(speed,0,owner.getFacing()));return;}
            dx/=distance;dy/=distance;
            float along=inherited.x*dx+inherited.y*dy,across=inherited.y*dx-inherited.x*dy;
            float worldSpeed=along+(float)Math.sqrt(Math.max(0,speed*speed-across*across));
            if(worldSpeed<1 || Math.abs(across)>speed){
                result.set(dx*speed+inherited.x,dy*speed+inherited.y);
                return;
            }
            result.set(dx*worldSpeed,dy*worldSpeed);
            // The head reaches the predicted hull before the sprite's midpoint does.
            float next=clamp((distance-90f)/worldSpeed,0,4.5f);
            if(Math.abs(t-next)<.001f)return;
            t=next;
        }
    }
}
