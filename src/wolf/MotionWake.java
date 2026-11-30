package wolf;

/** Exponential wake in world coordinates, evaluated in the current emitter frame. */
final class MotionWake {
    private final float response;
    private float lastTime=-1, trailX, trailY, trailAngle;
    float x,y,turn,load,heading;
    private float prevX,prevY;
    MotionWake(float seconds){response=seconds;}
    void sample(float px,float py,float angle,float time){
        float dt=time-lastTime;
        if(lastTime<0 || dt>.5f || Math.hypot(px-prevX,py-prevY)>240){
            trailX=px;trailY=py;trailAngle=angle;
        }
        float keep=(float)Math.exp(-Math.max(0,dt)/response);
        trailX=px+(trailX-px)*keep;trailY=py+(trailY-py)*keep;
        trailAngle=angle+(float)Math.IEEEremainder(trailAngle-angle,360)*keep;
        double a=Math.toRadians(angle);
        float dx=trailX-px,dy=trailY-py;
        float limit=(float)Math.min(1,108/Math.max(.01,Math.hypot(dx,dy)));
        x=(float)(dx*Math.cos(a)+dy*Math.sin(a))*limit;
        y=(float)(dy*Math.cos(a)-dx*Math.sin(a))*limit;
        turn=(float)Math.toRadians(Math.max(-65,Math.min(65,trailAngle-angle)));
        float magnitude=(float)Math.hypot(dx,dy);
        load=(float)Math.tanh(magnitude/(response*260f));
        if(magnitude>1f){
            float target=(float)Math.atan2(-x,y);
            float delta=(float)Math.IEEEremainder(target-heading,2*Math.PI);
            heading+=(float)(-Math.expm1(-Math.max(0,dt)/.09))*delta;
            heading=(float)Math.IEEEremainder(heading,2*Math.PI);
        }
        prevX=px;prevY=py;lastTime=time;
    }
}
