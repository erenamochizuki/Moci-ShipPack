package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;

/** One physical mace per wolf. Flight continues when the player transfers to a different ship. */
final class WolfHammerThrow extends BaseCombatLayeredRenderingPlugin {
    private static final String KEY="moci.wolf.looseHammer";
    static final float SPEED=1850f;
    private static final float THROW_END=1.27f, LAST_CAST=.94f;
    private final boolean giant;
    private final float headBalance,handleMin,handleMax,tipOffset;
    // Pose time runs faster than combat time. Intercept, collision and shutter samples use combat seconds.
    private static final float WINDUP_RATE=1.08f, CAST_RATE=1.79f, COAST_RATE=.78f;
    private static final float DRIVE_START=.16f, DRIVE_END=.52f, REGRIP_TIME=.15f;
    static final float FINGERS_CLOSED=.047f;
    enum Phase { HELD, WINDUP, FOLLOW, LOOSE, REACH, DRAW, RETURN }
    Phase phase=Phase.HELD;
    private final CombatEngineAPI engine;
    private final ShipAPI owner;
    private final SpriteAPI sprite;
    final Vector2f center=new Vector2f(), velocity=new Vector2f();
    float angle, age, flightAge, gripAlong, caughtAngle;
    boolean retrieving, hooked, delivered;
    private ShipAPI intended, hitVictim;
    private static final float THIN_ARMOR=450f, BROKEN_FRACTION=.30f;
    private ShipAPI plate;
    private final Vector2f plateEntry=new Vector2f();
    private float plateAngle, seatDepth, penetration;
    private static final float DRAW_STROKE=.23f, CARRY_TIME=.15f, CATCH_START=.105f, CATCH_END=.26f;
    private float drawDepth, drawStartAngle, releaseYawLocal;
    private final Vector2f drawEntry=new Vector2f(), drawTip=new Vector2f(), headTravel=new Vector2f();
    private final Vector2f pivotToTip=new Vector2f(), releaseGripSpeed=new Vector2f();
    private static final float ARM_SHARE=.47f;
    private static final float BACK_GRIP=-65f;
    private float clearProgress,clearU,freeFrame,frameSpin;
    boolean carryingDraw;
    boolean aimForHandleStation;
    boolean seatedIn(ShipAPI victim){return plate!=null && plate==victim;}
    Vector2f handleStation(){return along(-22f);}
    ShipAPI followTarget(){
        return loose() && !retrieving && hitVictim!=null && hitVictim.isAlive() && !hitVictim.isPhased()
                && engine.isEntityInPlay(hitVictim)?hitVictim:null;
    }
    // Compare both complete segments. A turned handle can cross the route even with
    // the sprite centre and both ends well outside the receiving arm's corridor.
    Vector2f gripOnRoute(Vector2f from,Vector2f to){
        Vector2f butt=along(handleMin),neck=along(handleMax);
        Vector2f crossing=Misc.intersectSegments(from,to,butt,neck);
        if(crossing!=null)return crossing;
        Vector2f best=nearestGrip(from);
        float gap=Misc.getDistance(from,best);
        Vector2f far=nearestGrip(to);
        float dist=Misc.getDistance(to,far);
        if(dist<gap){best=far;gap=dist;}
        float dx=to.x-from.x,dy=to.y-from.y,length=Math.max(.0001f,dx*dx+dy*dy);
        for(Vector2f end:new Vector2f[]{butt,neck}){
            float u=Math.max(0f,Math.min(1f,((end.x-from.x)*dx+(end.y-from.y)*dy)/length));
            dist=(float)Math.hypot(end.x-from.x-u*dx,end.y-from.y-u*dy);
            if(dist<gap){best=end;gap=dist;}
        }
        return best;
    }
    Vector2f nearestGrip(Vector2f hand){return along(nearest(hand));}
    private final Vector2f cursorAtRelease=new Vector2f(),flightAxis=new Vector2f();
    private boolean missed;
    boolean needsRecovery(){return missed && !hit && !retrieving && (phase==Phase.LOOSE || phase==Phase.FOLLOW);}

    private boolean pastContact(){
        if(flightAge<.09f)return false;
        if(intended!=null && (!intended.isAlive() || !engine.isEntityInPlay(intended) || intended.isPhased()))return true;
        Vector2f target=intended==null?cursorAtRelease:intended.getLocation();
        float dx=target.x-center.x,dy=target.y-center.y;
        float ahead=dx*flightAxis.x+dy*flightAxis.y;
        float width=intended==null?0f:intended.getCollisionRadius();
        if(intended!=null && intended.getShield()!=null && intended.getShield().isOn()){
            ShieldAPI shield=intended.getShield();
            width=Math.max(width,shield.getRadius()+Misc.getDistance(target,shield.getLocation()));
        }
        float across=Math.abs(dx*flightAxis.y-dy*flightAxis.x);
        // Outside the silhouette the head has missed once it passes abeam. Otherwise let the cheeks clear it.
        return (ahead<65f && across>width+16f) || ahead+width<52f || flightAge>fullSpeedTime;
    }

    private final WolfThrowLead lead=new WolfThrowLead();
    private final Vector2f releaseVelocity=new Vector2f(), aimOrigin=new Vector2f();
    float wristTurn, counterUpper, counterFore, shoulderAdvance;
    private float angularSpeed, strikeSpin, impactAge, fullSpeedTime;
    // Simulated pose history gives the loose sprite the same shutter treatment as the arm rig.
    private final WolfArmExposure exposure=new WolfArmExposure();
    private final float[] shutter=new float[WolfArmExposure.SAMPLES*4];
    private static final int HISTORY=16;
    private final float[] sampleX=new float[HISTORY],sampleY=new float[HISTORY],
            sampleYaw=new float[HISTORY],sampleAt=new float[HISTORY];
    private int latest,samples;
    private boolean hit;
    Vector2f worldPoint(Vector2f local){
        return WolfGrip.rotate(local.x,local.y,angle).translate(center.x,center.y);
    }
    Vector2f localPoint(Vector2f world){
        return WolfGrip.rotate(world.x-center.x,world.y-center.y,-angle);
    }
    void releaseCable(){retrieving=hooked=delivered=false;}
    float upperTurn, foreTurn, open, reach, returnBlend, torsoTurn, hipLag;
    Vector2f goal;
    private final Vector2f oldPalm=new Vector2f(), oldGrip=new Vector2f();
    private boolean havePrevious;

    static WolfHammerThrow of(ShipAPI owner,CombatEngineAPI engine){
        var existing=(WolfHammerThrow)owner.getCustomData().get(KEY);
        if(existing!=null)return existing;
        var result=new WolfHammerThrow(owner,engine);
        owner.setCustomData(KEY,result);
        engine.addLayeredRenderingPlugin(result);
        return result;
    }
    private WolfHammerThrow(ShipAPI owner,CombatEngineAPI engine){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.owner=owner;this.engine=engine;
        giant=WolfArmaments.giant(owner);
        headBalance=giant?83f:60f;handleMin=giant?-115f:-98f;
        handleMax=giant?15f:33f;tipOffset=giant?145f:98f;
        String path=giant?WolfArmaments.GIANT_SPRITE:WolfClawStrike.ROOT+"mace-equip/hammer.png";
        try {Global.getSettings().loadTexture(path);}
        catch(java.io.IOException error){throw new IllegalStateException("Missing wolf mace sprite",error);}
        sprite=Global.getSettings().getSprite(path);
    }
    static boolean outside(ShipAPI ship){
        var hammer=(WolfHammerThrow)ship.getCustomData().get(KEY);
        return hammer!=null && hammer.loose();
    }
    boolean loose(){return phase==Phase.FOLLOW || phase==Phase.LOOSE || phase==Phase.REACH || phase==Phase.DRAW;}
    boolean posing(){return phase!=Phase.HELD && phase!=Phase.LOOSE;}
    private static float smooth(float t){t=Math.max(0f,Math.min(t,1f));return t*t*(3f-2f*t);}
    private void phase(Phase p){phase=p;age=0;havePrevious=false;carryingDraw=false;}
    void begin(){
        if(phase!=Phase.HELD)return;
        haveSwingSample=false;previousError=Float.NaN;releaseAt=0;shoulderAdvance=0;torsoTurn=hipLag=upperTurn=foreTurn=wristTurn=counterUpper=counterFore=0f;hitVictim=null;lead.reset();strikeSpin=0;samples=0;missed=false;phase(Phase.WINDUP);
    }
    void interrupt(){torsoTurn=hipLag=wristTurn=counterUpper=counterFore=0f;phase(loose()?Phase.LOOSE:Phase.HELD);}
    private Vector2f along(float offset){
        return WolfGrip.rotate(0f,offset,angle).translate(center.x,center.y);
    }
    private float nearest(Vector2f p){
        Vector2f axis=WolfGrip.rotate(0,1,angle);
        float station=(p.x-center.x)*axis.x+(p.y-center.y)*axis.y;
        return Math.max(WolfMaceRig.minGrip(giant),Math.min(WolfMaceRig.maxGrip(giant),station));
    }
    Vector2f shoulder(){
        return WolfGrip.rotate(24.5f,-2.5f,owner.getFacing()-90).translate(owner.getLocation().x,owner.getLocation().y);
    }
    private static float bearing(Vector2f v){return (float)Math.toDegrees(Math.atan2(v.y,v.x));}
    private static float turn(float from,float to){return (float)Math.IEEEremainder(to-from,360);}
    private void launch(WolfClawStrike rig,WolfAim aim,Vector2f tangent){
        center.set(rig.throwPoint(false));
        angle=rig.throwAngle();
        // Release at the predicted bearing, then carry the measured motion of the head into flight.
        float speed=Vector2f.sub(releaseVelocity,owner.getVelocity(),null).length();
        velocity.set(tangent);
        if(velocity.lengthSquared()>.000001f)velocity.normalise().scale(speed);
        Vector2f.add(velocity,owner.getVelocity(),velocity);
        float range=aim.target==null?(float)Math.hypot(aim.pointX-center.x,aim.pointY-center.y):
                Misc.getDistance(center,aim.target.getLocation());
        fullSpeedTime=Math.max(2.2f,.55f+1.4f*range/Math.max(1f,velocity.length()));
        flightAge=impactAge=0;angularSpeed=strikeSpin;hit=false;
        intended=aim.target;cursorAtRelease.set(aim.pointX,aim.pointY);
        flightAxis.set(velocity);
        if(flightAxis.lengthSquared()>0f)flightAxis.normalise();
        for(int i=0;i<samples;i++)sampleAt[(latest+HISTORY-i)%HISTORY]-=releaseAt;
        recordPose(center,angle,0f);
        WolfSound.SWING.play(owner);
        phase(Phase.FOLLOW);
        entity.getLocation().set(center);
    }

    private static float ramp(float t,float start,float end){
        return smooth((t-start)/(end-start));
    }
    private static float rotation(float t){
        return 7f*ramp(t,0f,.15f)*(1f-ramp(t,.20f,.39f))-360f*ramp(t,.18f,1.19f);
    }
    private float releaseAt,previousError;
    private final Vector2f lastHeadOffset=new Vector2f();
    private boolean haveSwingSample;

    // Integrate a smooth change of speed so the same joint path survives the change of tempo.
    private static float speedBlend(float u){
        u=Math.max(0f,Math.min(1f,u));
        return u*u*u*(10f+u*(-15f+6f*u));
    }
    private static float speedArea(float u){
        if(u<=0f)return 0f;
        if(u>=1f)return u-.5f;
        return u*u*u*u*(2.5f+u*(-3f+u));
    }
    private static float castPoseTime(float t){
        float span=DRIVE_END-DRIVE_START;
        return WINDUP_RATE*t+(CAST_RATE-WINDUP_RATE)*span*speedArea((t-DRIVE_START)/span);
    }
    private static float castPoseRate(float t){
        return WINDUP_RATE+(CAST_RATE-WINDUP_RATE)*speedBlend((t-DRIVE_START)/(DRIVE_END-DRIVE_START));
    }
    private void swingArm(float t){
        torsoTurn=rotation(t);
        upperTurn=55f*ramp(t,.045f,.24f)-60f*ramp(t,.32f,.82f)+5f*ramp(t,.90f,THROW_END);
        foreTurn=32f*ramp(t,.095f,.263f)-44f*ramp(t,.52f,.86f)+12f*ramp(t,.92f,THROW_END);
        wristTurn=-12f*ramp(t,.53f,.85f)+12f*ramp(t,.92f,THROW_END);
        hipLag=-13f*ramp(t,.16f,.46f)+19f*ramp(t,.54f,.90f)-6f*ramp(t,.96f,1.22f);
        counterUpper=21f*ramp(t,.08f,.27f)-43f*ramp(t,.40f,.77f)+22f*ramp(t,.90f,THROW_END);
        counterFore=-15f*ramp(t,.12f,.31f)+37f*ramp(t,.54f,.87f)-22f*ramp(t,.96f,THROW_END);
        shoulderAdvance=-2.5f*ramp(t,.28f,.45f)+7f*ramp(t,.49f,.79f)-4.5f*ramp(t,.88f,1.21f);
        open=phase==Phase.FOLLOW?ramp(age,0f,.037f):0f;
    }
    private void followThrough(WolfClawStrike rig,float dt){
        float released=castPoseTime(releaseAt),speed=castPoseRate(releaseAt);
        float duration=2f*(THROW_END-released)/(speed+COAST_RATE);
        float t=Math.min(age,duration);
        // Start at the actual release velocity, carry the shoulder past the hand, then brake.
        swingArm(released+speed*t-(speed-COAST_RATE)*duration*speedArea(t/duration));
        rig.throwPose(this,dt);
        if(age>=duration){
            torsoTurn=hipLag=wristTurn=counterUpper=counterFore=0f;
            phase(Phase.LOOSE);
        }
    }

    private void cast(WolfClawStrike rig,float dt){
        if(dt<=0f)return;
        WolfAim aim=WolfAim.resolve(engine,owner,0f);
        lead.observe(aim.target,dt);
        float end=age,t=age-dt;
        // Sample the curved hammer path even when a rendered frame spans the release.
        while(t<end){
            float next=Math.min(end,t+1f/(300f*CAST_RATE)),step=next-t;
            aimOrigin.set(rig.throwPoint(false));
            Vector2f.add(aimOrigin,WolfGrip.rotate(0,headBalance,rig.throwAngle()),aimOrigin);
            lead.solve(owner,aim,aimOrigin,releaseVelocity);
            Vector2f relative=Vector2f.sub(releaseVelocity,owner.getVelocity(),null);
            float poseTime=castPoseTime(next);
            if(poseTime<.49f){
                float pivot=turn(owner.getFacing(),bearing(relative));
                float limit=510f*castPoseRate(next)*step*(1f-ramp(poseTime,.30f,.49f));
                owner.setFacing(owner.getFacing()+Math.max(-limit,Math.min(limit,pivot)));
            }
            float oldYaw=rig.throwAngle();
            swingArm(poseTime);
            rig.throwPose(this,step);
            Vector2f head=WolfGrip.rotate(0,headBalance,rig.throwAngle());
            Vector2f.add(head,rig.throwPoint(false),head);
            Vector2f.sub(head,owner.getLocation(),head);
            if(haveSwingSample && poseTime>=.49f){
                Vector2f tangent=Vector2f.sub(head,lastHeadOffset,null);
                float speed=tangent.length()/step;
                float error=turn(bearing(relative),bearing(tangent));
                boolean crossing=previousError>0f && error<0f && previousError-error<45f;
                boolean onLine=speed>300f && (Math.abs(error)<.65f || crossing);
                if(onLine || poseTime>=LAST_CAST){
                    releaseAt=next;strikeSpin=turn(oldYaw,rig.throwAngle())/step;
                    launch(rig,aim,tangent);
                    age=end-next;
                    followThrough(rig,age);
                    return;
                }
                previousError=error;
            }
            recordPose(rig.throwPoint(false),rig.throwAngle(),next);
            lastHeadOffset.set(head);haveSwingSample=true;t=next;
        }
    }

    void animate(float dt,WolfClawStrike rig,boolean free){
        animate(dt,rig,free,false);
    }
    void animate(float dt,WolfClawStrike rig,boolean free,boolean followStrike){
        if(phase==Phase.HELD)return;
        if(phase==Phase.LOOSE){
            if(!free || flightAge<.30f || (retrieving && !delivered))return;
            Vector2f shoulder=shoulder();
            Vector2f relative=Vector2f.sub(owner.getVelocity(),velocity,null);
            Vector2f anticipated=new Vector2f(shoulder).translate(relative.x*.055f,relative.y*.055f);
            if(Misc.getDistance(shoulder,along(nearest(shoulder)))>51f &&
               Misc.getDistance(anticipated,along(nearest(anticipated)))>40f)return;
            phase(Phase.REACH);
        }
        if (phase==Phase.WINDUP || phase==Phase.FOLLOW || phase==Phase.DRAW)
            dt*=1f+WolfLimitRelease.CADENCE*WolfLimitRelease.level(owner);
        float poseDt=dt;
        if(phase==Phase.RETURN && followStrike){
            // Close the fingers and carry the extraction inertia before blending to the next swing.
            float ready=carryingDraw?remainingStroke()+CATCH_START:FINGERS_CLOSED;
            float recovery=Math.max(0f,dt-Math.max(0f,ready-age));
            poseDt+=recovery*(WolfLimitRelease.linkRate(owner)-1f);
        }
        age+=poseDt;
        upperTurn=foreTurn=open=reach=returnBlend=0;goal=null;
        switch(phase){
            case WINDUP -> cast(rig,dt);
            case FOLLOW -> followThrough(rig,dt);
            case REACH -> {
                Vector2f socket=shoulder();
                if(plate==null || !havePrevious)gripAlong=aimForHandleStation?-22f:delivered?0f:nearest(socket);
                goal=along(gripAlong);reach=smooth(age/.061f);open=1f;
                rig.throwPose(this,dt);
                Vector2f palm=rig.throwPoint(true);
                float distance=Misc.getDistance(palm,goal);
                if(havePrevious){
                    Vector2f before=Vector2f.sub(oldPalm,oldGrip,null),after=Vector2f.sub(palm,goal,null);
                    Vector2f delta=Vector2f.sub(after,before,null);
                    float u=Math.max(0,Math.min(1,-Vector2f.dot(before,delta)/Math.max(.0001f,delta.lengthSquared())));
                    distance=Math.min(distance,before.translate(u*delta.x,u*delta.y).length());
                }
                if(reach>.40f && distance<=6f){
                    caughtAngle=angle;
                    if(plate!=null)braceForDraw();
                    WolfSound.CLAMP.play(owner);
                    phase(plate!=null?Phase.DRAW:Phase.RETURN);
                }else if(Misc.getDistance(socket,goal)>92f || age>.36f){
                    phase(Phase.LOOSE);
                }else{oldPalm.set(palm);oldGrip.set(goal);havePrevious=true;}
            }
            case DRAW -> {
                if(plate==null){phase(Phase.LOOSE);return;}
                float u=Math.min(1f,Math.max(0f,(age-FINGERS_CLOSED)/DRAW_STROKE));
                poseDraw(Math.min(u,clearU));
                trackPlate();
                goal=along(gripAlong);reach=1f;open=1f-smooth(age/FINGERS_CLOSED);
                float carryDt=Math.max(0f,age-FINGERS_CLOSED-DRAW_STROKE*clearU);
                rig.throwPose(this,Math.max(0f,dt-carryDt));
                if(Misc.getDistance(rig.throwPoint(true),goal)>10f){phase(Phase.LOOSE);return;}
                if(u>=clearU){
                    releaseYawLocal=angle-owner.getFacing()+90f;
                    captureFrameMotion();
                    Vector2f local=Vector2f.sub(goal,owner.getLocation(),null);
                    catchLocal.set(WolfGrip.rotate(local.x,local.y,90f-owner.getFacing()));
                    plate=null;
                    WolfSound.PIERCE.play(owner);
                    phase(Phase.RETURN);carryingDraw=true;age=carryDt;
                    carryDraw(rig,carryDt);
                    return;
                }
            }
            case RETURN -> {
                if(carryingDraw){carryDraw(rig,dt);return;}
                float u=smooth(age/REGRIP_TIME);
                // Keep the pickup position relative to the moving shoulder during the regrip.
                reach=1-u;goal=WolfGrip.rotate(catchLocal.x,catchLocal.y,owner.getFacing()-90f)
                        .translate(owner.getLocation().x,owner.getLocation().y);
                open=1-smooth(age/FINGERS_CLOSED);returnBlend=u;
                rig.throwPose(this,dt);
                if(hooked){center.set(rig.throwPoint(false));angle=rig.throwAngle();}
                if(age>=REGRIP_TIME)phase(Phase.HELD);
            }
        }
        if(phase==Phase.RETURN && age==0 && goal!=null){
            Vector2f local=Vector2f.sub(goal,owner.getLocation(),null);
            catchLocal.set(WolfGrip.rotate(local.x,local.y,90-owner.getFacing()));
            reach=1f;returnBlend=0f;rig.throwPose(this,0f);
            if(hooked){center.set(rig.throwPoint(false));angle=rig.throwAngle();}
        }
    }
    // Distance to the first plate crossed from inside the hull. Ignore shields around the seated weapon.
    private float skinDistance(Vector2f from,Vector2f direction,float limit){
        var bounds=plate.getExactBounds();
        if(bounds==null){
            float x=from.x-plate.getLocation().x,y=from.y-plate.getLocation().y;
            float b=x*direction.x+y*direction.y,r=plate.getCollisionRadius();
            float disc=b*b+r*r-x*x-y*y;
            if(disc<0f)return Float.POSITIVE_INFINITY;
            float exit=-b+(float)Math.sqrt(disc);
            return exit>=0f && exit<=limit?exit:Float.POSITIVE_INFINITY;
        }
        bounds.update(plate.getLocation(),plate.getFacing());
        Vector2f to=new Vector2f(from).translate(direction.x*limit,direction.y*limit);
        float nearest=Float.POSITIVE_INFINITY;
        for(var edge:bounds.getSegments()){
            Vector2f point=Misc.intersectSegments(from,to,edge.getP1(),edge.getP2());
            if(point!=null)nearest=Math.min(nearest,Misc.getDistance(from,point));
        }
        return nearest;
    }
    private void braceForDraw(){
        drawDepth=penetration;
        drawStartAngle=plateAngle;
        drawEntry.set(plateEntry);
        Vector2f buried=WolfGrip.rotate(0f,drawDepth,drawStartAngle);
        drawTip.set(drawEntry.x+buried.x,drawEntry.y+buried.y);
        // Sight the shaft from the lower hand. The grip advances a little while the cheeks peel across the plate.
        pivotToTip.set(WolfGrip.rotate(0f,tipOffset-Math.min(gripAlong,BACK_GRIP),drawStartAngle));
        headTravel.set(-buried.x,-buried.y);
        Vector2f from=WolfGrip.rotate(drawTip.x,drawTip.y,plate.getFacing()).translate(plate.getLocation().x,plate.getLocation().y);
        float startYaw=plate.getFacing()+drawStartAngle;
        Vector2f right=WolfGrip.rotate(1f,0f,owner.getFacing()-90f);
        Vector2f shaftRight=WolfGrip.rotate(1f,0f,startYaw);
        float side=Vector2f.dot(right,shaftRight)>=0f?1f:-1f;
        float desiredSide=2.35f*drawDepth;
        float best=desiredSide,limit=3.3f*drawDepth;
        // Choose a reachable exit on the near armor, including around short edges on small hulls.
        for(int back=10;back<=85;back+=5){
            double tilt=Math.toRadians(back);
            float across=side*(float)Math.cos(tilt),aft=-(float)Math.sin(tilt);
            Vector2f ray=WolfGrip.rotate(across,aft,startYaw);
            float exit=skinDistance(from,ray,limit);
            float error=Math.abs(desiredSide-Math.abs(across)*exit);
            if(error<best){
                best=error;
                headTravel.set(WolfGrip.rotate(ray.x*exit,ray.y*exit,-plate.getFacing()));
            }
        }
        // A narrow lip can release the tip on the first few units of a full pull.
        // Locate that instant on the stroke, then finish the SAME path in the closed hand.
        float exitDistance=headTravel.length();
        clearProgress=1f;
        clearU=1f;
        if(exitDistance>.001f && exitDistance<desiredSide){
            clearProgress=exitDistance/desiredSide;
            headTravel.scale(1f/clearProgress);
            float lo=0f,hi=1f;
            for(int i=0;i<16;i++){
                float mid=(lo+hi)*.5f;
                if(drawProgress(mid)<clearProgress)lo=mid;else hi=mid;
            }
            clearU=hi;
        }
    }
    private static float drawProgress(float u){return u*u*(.7f+.3f*u);}
    private void poseDraw(float u){
        float progress=drawProgress(u);
        float tipX=drawTip.x+headTravel.x*progress,tipY=drawTip.y+headTravel.y*progress;
        Vector2f axis=new Vector2f(pivotToTip).translate(headTravel.x*progress,headTravel.y*progress);
        axis.normalise();
        plateAngle=(float)Math.toDegrees(Math.atan2(axis.y,axis.x))-90f;
        Vector2f tip=WolfGrip.rotate(tipX,tipY,plate.getFacing()).translate(plate.getLocation().x,plate.getLocation().y);
        Vector2f back=WolfGrip.rotate(-axis.x,-axis.y,plate.getFacing());
        penetration=u>=clearU?0f:skinDistance(tip,back,tipOffset-gripAlong);
        if(!Float.isFinite(penetration))penetration=drawDepth*(1f-progress);
        plateEntry.set(tipX-axis.x*penetration,tipY-axis.y*penetration);
    }
    private float angularRate(float u){
        float progress=drawProgress(u);
        float x=pivotToTip.x+headTravel.x*progress,y=pivotToTip.y+headTravel.y*progress;
        float rate=u*(1.4f+.9f*u)/DRAW_STROKE;
        return (x*headTravel.y-y*headTravel.x)*rate/Math.max(1f,x*x+y*y);
    }
    private Vector2f gripRate(float u){
        float rate=u*(1.4f+.9f*u)/DRAW_STROKE;
        Vector2f tipSpeed=WolfGrip.rotate(headTravel.x*rate,headTravel.y*rate,plate.getFacing());
        Vector2f lever=WolfGrip.rotate((tipOffset-gripAlong)*angularRate(u),0f,angle);
        return Vector2f.add(tipSpeed,lever,null);
    }
    Vector2f braceStation(){
        Vector2f station=handleStation();
        if(phase!=Phase.DRAW || plate==null)return station;
        // The thrusters follow only their share of the moving handle. The rest is shoulder and elbow travel.
        Vector2f start=WolfGrip.rotate(0f,drawDepth-tipOffset+gripAlong,drawStartAngle).translate(drawEntry.x,drawEntry.y);
        Vector2f current=WolfGrip.rotate(0f,penetration-tipOffset+gripAlong,plateAngle).translate(plateEntry.x,plateEntry.y);
        Vector2f stroke=WolfGrip.rotate(current.x-start.x,current.y-start.y,plate.getFacing());
        return station.translate(-ARM_SHARE*stroke.x,-ARM_SHARE*stroke.y);
    }
    Vector2f drawBraceVelocity(){
        if(phase!=Phase.DRAW || plate==null)return velocity;
        float u=Math.max(0f,Math.min(1f,(age-FINGERS_CLOSED)/DRAW_STROKE));
        Vector2f rate=gripRate(u);
        // Share the side load with the legs and thrusters before the elbow reaches its limit.
        return new Vector2f(velocity).translate((1f-ARM_SHARE)*rate.x,(1f-ARM_SHARE)*rate.y);
    }
    private float remainingStroke(){return (1f-clearU)*DRAW_STROKE;}
    float carryWeight(){
        if(!carryingDraw)return 0f;
        float left=1f-Math.max(0f,Math.min(1f,(age-remainingStroke())/CARRY_TIME));
        return left*left;
    }
    private void captureFrameMotion(){
        freeFrame=plate.getFacing()-owner.getFacing()+90f;
        float pt=plate.getMutableStats().getTimeMult().getModifiedValue();
        float st=owner.getMutableStats().getTimeMult().getModifiedValue();
        float pw=(float)Math.toRadians(plate.getAngularVelocity())*pt;
        float sw=(float)Math.toRadians(owner.getAngularVelocity())*st;
        frameSpin=(float)Math.toDegrees(pw-sw);
        float vx=pt*plate.getVelocity().x-st*owner.getVelocity().x-pw*(goal.y-plate.getLocation().y)+sw*(goal.y-owner.getLocation().y);
        float vy=pt*plate.getVelocity().y-st*owner.getVelocity().y+pw*(goal.x-plate.getLocation().x)-sw*(goal.x-owner.getLocation().x);
        releaseGripSpeed.set(WolfGrip.rotate(vx,vy,90f-owner.getFacing()));
    }
    private static float coast(float time){
        float u=Math.min(1f,Math.max(0f,time/CARRY_TIME)),left=1f-u;
        return CARRY_TIME*u*(1f+left+left*left)/3f;
    }
    private void carryDraw(WolfClawStrike rig,float dt){
        float afterStroke=age-remainingStroke();
        float u=Math.min(1f,clearU+age/DRAW_STROKE);
        float progress=drawProgress(u)+2.3f*coast(afterStroke)/DRAW_STROKE;
        Vector2f axis=new Vector2f(pivotToTip).translate(headTravel.x*progress,headTravel.y*progress);
        axis.normalise();
        Vector2f atClear=WolfGrip.rotate(0f,1f,plateAngle);
        float lever=gripAlong-tipOffset;
        float dx=headTravel.x*(progress-clearProgress)+(axis.x-atClear.x)*lever;
        float dy=headTravel.y*(progress-clearProgress)+(axis.y-atClear.y)*lever;
        Vector2f local=WolfGrip.rotate(dx,dy,freeFrame);
        float drift=coast(age);
        local.translate(catchLocal.x+releaseGripSpeed.x*drift,catchLocal.y+releaseGripSpeed.y*drift);
        goal=WolfGrip.rotate(local.x,local.y,owner.getFacing()-90f).translate(owner.getLocation().x,owner.getLocation().y);
        float swing=turn(plateAngle,(float)Math.toDegrees(Math.atan2(axis.y,axis.x))-90f);
        caughtAngle=owner.getFacing()-90f+releaseYawLocal+swing+frameSpin*drift;
        returnBlend=smooth((afterStroke-CATCH_START)/(CATCH_END-CATCH_START));
        reach=1f-returnBlend;open=0f;
        rig.throwPose(this,dt);
        if(afterStroke>=CATCH_END)phase(Phase.HELD);
    }

    private final Vector2f catchLocal=new Vector2f();

    @Override public void advance(float dt){
        if(!loose() || hooked || engine.isPaused() || dt<=0)return;
        if(plate!=null && (!plate.isAlive() || plate.isHulk() || plate.isPhased() || !engine.isEntityInPlay(plate))){
            plate=null;
            if(phase==Phase.DRAW)phase(Phase.LOOSE);
        }
        while(dt>.00001f){
            float step=Math.min(.016f,dt);dt-=step;flightAge+=step;
            if(plate!=null){
                if(phase!=Phase.DRAW)penetration=Math.min(seatDepth,penetration+step*440f);
                trackPlate();recordPose(center,angle,flightAge);
                continue;
            }
            Vector2f old=new Vector2f(center);
            center.translate(velocity.x*step,velocity.y*step);
            float oldAngle=angle;
            if(!hit){
                Vector2f before=WolfGrip.rotate(0,headBalance,angle);
                float decay=(float)Math.exp(-2.8f*step);
                angle+=angularSpeed*(1f-decay)/2.8f;
                angularSpeed*=decay;
                Vector2f after=WolfGrip.rotate(0,headBalance,angle);
                center.translate(before.x-after.x,before.y-after.y);
            }
            if(hit){
                impactAge+=step;
                // Rotate around the weighted head, not the midpoint of the sprite.
                Vector2f before=WolfGrip.rotate(0,33,angle);
                angle+=angularSpeed*step;
                Vector2f after=WolfGrip.rotate(0,33,angle);
                center.translate(before.x-after.x,before.y-after.y);
                angularSpeed*=(float)Math.exp(-.96f*step);
            }
            if(!hit && velocity.lengthSquared()>100f)collide(old,oldAngle);
            if(hit){
                // The fast recoil settles into persistent inertial drift.
                velocity.scale((float)Math.exp(-step*2.4f*Math.exp(-2.6f*impactAge)));
            }else if(flightAge>fullSpeedTime){
                float speed=velocity.length();
                if(speed>18f)velocity.scale((18f+(speed-18f)*(float)Math.exp(-3.8f*step))/speed);
            }
            float x=engine.getMapWidth()*.5f-105f,y=engine.getMapHeight()*.5f-105f;
            if(x>0 && Math.abs(center.x)>x){center.x=Math.copySign(x,center.x);velocity.x=0;}
            if(y>0 && Math.abs(center.y)>y){center.y=Math.copySign(y,center.y);velocity.y=0;}
            if(!missed && !hit && pastContact())missed=true;
            recordPose(center,angle,flightAge);
        }
        entity.getLocation().set(center);
    }
    private void collide(Vector2f old,float oldAngle){
        float best=Float.POSITIVE_INFINITY;
        ShipAPI victim=null;Vector2f impact=null;boolean tipFirst=false;
        // Sweep the hammer tip and both cheeks. The initial sweep includes the head at release.
        for(ShipAPI ship:engine.getShips()){
            if(!WolfAim.solidEnemy(owner,ship))continue;
            float radius=ship.getCollisionRadius();
            if(ship.getShield()!=null && ship.getShield().isOn())radius=Math.max(radius,ship.getShield().getRadius()+Misc.getDistance(ship.getLocation(),ship.getShield().getLocation()));
            if(Misc.getDistance(ship.getLocation(),center)>radius+tipOffset+27f+Misc.getDistance(old,center))continue;
            for(int probe=-1;probe<=1;probe++){
                Vector2f offset=WolfGrip.rotate(probe*(giant?19f:9f),probe==0?tipOffset:headBalance+(giant?0f:4f),angle);
                Vector2f from=Vector2f.add(old,WolfGrip.rotate(probe*(giant?19f:9f),probe==0?tipOffset:headBalance+(giant?0f:4f),oldAngle),null);
                Vector2f to=Vector2f.add(center,offset,null);
                Vector2f touch=WolfClawSurface.hullOrShield(ship,from,to);
                if(touch==null)continue;
                float u=Misc.getDistance(from,touch)/Math.max(.001f,Misc.getDistance(from,to));
                if(u<best){best=u;victim=ship;impact=touch;tipFirst=probe==0;}
            }
        }
        if(victim==null)return;
        center.set(old.x+(center.x-old.x)*best,old.y+(center.y-old.y)*best);
        float depth=tipFirst?armorSeat(victim,impact):0f;
        WolfImpactResponse.hammerHit(engine,owner,victim,impact,velocity,260f,false,true);
        WolfImpactResponse.transferHammerMomentum(owner,victim,impact,velocity,105000f,false);
        hitVictim=victim;hit=true;
        if(depth>0 && victim.isAlive() && !victim.isHulk()){
            plate=victim;seatDepth=depth;penetration=0f;angularSpeed=0f;
            plateAngle=angle-victim.getFacing();
            plateEntry.set(WolfGrip.rotate(impact.x-victim.getLocation().x,impact.y-victim.getLocation().y,-victim.getFacing()));
            trackPlate();
            return;
        }
        Vector2f normal=surfaceNormal(victim,impact,velocity);
        Vector2f relative=Vector2f.sub(velocity,victim.getVelocity(),null);
        float inward=Math.max(0,-Vector2f.dot(relative,normal));
        float tangent=-relative.x*normal.y+relative.y*normal.x;
        Vector2f pivot=along(33f);
        float lever=(impact.x-pivot.x)*normal.y-(impact.y-pivot.y)*normal.x;
        // A glancing blow unloads one cheek first. A square hit retains a little arm follow-through.
        float torque=lever*inward*.0055f;
        angularSpeed=95f*(float)Math.tanh(torque/95f)+Math.max(-14f,Math.min(14f,strikeSpin*.045f));
        float bounce=12f+Math.min(72f,.085f*inward);
        velocity.set(victim.getVelocity().x*.28f+normal.x*bounce-normal.y*tangent*.14f,
                     victim.getVelocity().y*.28f+normal.y*bounce+normal.x*tangent*.14f);
    }

    private float armorSeat(ShipAPI victim,Vector2f impact){
        if(WolfMeleeContact.visibleShieldContact(victim,false))return 0f;
        ShieldAPI shield=victim.getShield();
        if(shield!=null && shield.isOn() && shield.isWithinArc(impact)
                && Math.abs(Misc.getDistance(impact,shield.getLocation())-shield.getRadius())<1f)return 0f;
        ArmorGridAPI grid=victim.getArmorGrid();
        if(grid==null)return 0f;
        Vector2f axis=WolfGrip.rotate(0,1,angle);
        Vector2f normal=surfaceNormal(victim,impact,velocity);
        if(Vector2f.dot(axis,normal)>-.12f)return 0f;
        Vector2f inside=new Vector2f(impact).translate(-normal.x*2f,-normal.y*2f);
        int[] cell=grid.getCellAtLocation(inside);
        if(cell==null)return 0f;
        float fraction=grid.getArmorFraction(cell[0],cell[1]);
        if(fraction>BROKEN_FRACTION && grid.getArmorRating()*fraction>THIN_ARMOR)return 0f;
        float depth=Math.min(26f,Math.max(6f,.55f*victim.getCollisionRadius()));
        // Even on a narrow fin, stop short of the far face.
        Vector2f end=new Vector2f(impact).translate(axis.x*depth,axis.y*depth);
        Vector2f exit=WolfClawSurface.hullOrShield(victim,new Vector2f(impact).translate(axis.x*.4f,axis.y*.4f),end);
        return exit==null?depth:Math.min(depth,.75f*Misc.getDistance(impact,exit));
    }
    private void trackPlate(){
        angle=plate.getFacing()+plateAngle;
        Vector2f offset=WolfGrip.rotate(plateEntry.x,plateEntry.y,plate.getFacing());
        Vector2f shaft=WolfGrip.rotate(0,penetration-tipOffset,angle);
        offset.translate(shaft.x,shaft.y);
        center.set(plate.getLocation().x+offset.x,plate.getLocation().y+offset.y);
        float omega=(float)Math.toRadians(plate.getAngularVelocity());
        velocity.set(plate.getVelocity().x-omega*offset.y,plate.getVelocity().y+omega*offset.x);
        entity.getLocation().set(center);
    }

    private static Vector2f surfaceNormal(ShipAPI ship,Vector2f point,Vector2f incoming){
        ShieldAPI shield=ship.getShield();
        boolean rim=shield!=null && shield.isOn() && shield.isWithinArc(point) &&
                Math.abs(Misc.getDistance(point,shield.getLocation())-shield.getRadius())<1f;
        Vector2f result=Vector2f.sub(point,rim?shield.getLocation():ship.getLocation(),null);
        var bounds=ship.getExactBounds();
        if(!rim && bounds!=null){
            bounds.update(ship.getLocation(),ship.getFacing());
            float nearest=Float.POSITIVE_INFINITY;
            for(var edge:bounds.getSegments()){
                Vector2f a=edge.getP1(),b=edge.getP2();
                float x=b.x-a.x,y=b.y-a.y,length=x*x+y*y;
                if(length<.0001f)continue;
                float t=Math.max(0,Math.min(1,((point.x-a.x)*x+(point.y-a.y)*y)/length));
                float dx=point.x-a.x-t*x,dy=point.y-a.y-t*y,d=dx*dx+dy*dy;
                if(d<nearest){nearest=d;result.set(-y,x);}
            }
        }
        if(result.lengthSquared()<.0001f)result.set(-incoming.x,-incoming.y);
        result.normalise();
        if(Vector2f.dot(result,incoming)>0)result.negate();
        return result;
    }

    void hauledPose(float dt){
        plate=null; // A manual tail recall now carries the load.
        flightAge+=dt;
        entity.getLocation().set(center);
        recordPose(center,angle,flightAge);
    }
    private void recordPose(Vector2f position,float yaw,float time){
        latest=(latest+1)%HISTORY;samples=Math.min(HISTORY,samples+1);
        sampleX[latest]=position.x;sampleY[latest]=position.y;sampleYaw[latest]=yaw;sampleAt[latest]=time;
    }
    private boolean blurred(){
        if(samples<2 || delivered)return false;
        int current=latest,used=1;
        // While the blade carries the mace, expose both sprites over the same interval.
        float span=hooked?.013f:.038f;
        for(int i=0;i<WolfArmExposure.SAMPLES;i++){
            float t=flightAge-span*i/(WolfArmExposure.SAMPLES-1);
            int prev=(current+HISTORY-1)%HISTORY;
            while(used<samples-1 && sampleAt[prev]>t){
                current=prev;prev=(current+HISTORY-1)%HISTORY;used++;
            }
            float f=Math.max(0,Math.min(1,(t-sampleAt[prev])/Math.max(.000001f,sampleAt[current]-sampleAt[prev])));
            int k=i*4;
            shutter[k]=sampleX[prev]+(sampleX[current]-sampleX[prev])*f;
            shutter[k+1]=sampleY[prev]+(sampleY[current]-sampleY[prev])*f;
            double a=Math.toRadians(sampleYaw[prev]+turn(sampleYaw[prev],sampleYaw[current])*f);
            shutter[k+2]=(float)Math.cos(a);shutter[k+3]=(float)Math.sin(a);
        }
        int end=shutter.length-4;
        float travel=(float)Math.hypot(shutter[0]-shutter[end],shutter[1]-shutter[end+1]);
        float twist=(float)Math.hypot(shutter[2]-shutter[end+2],shutter[3]-shutter[end+3])*99;
        if(travel+twist<1.4f)return false;
        if(exposure.draw(sprite,shutter,0,1,Color.WHITE,1))return true;
        for(int i=24;i>=0;i-=8){
            int k=i*4;sprite.setAngle((float)Math.toDegrees(Math.atan2(shutter[k+3],shutter[k+2])));
            sprite.setAlphaMult(i==0?.78f:.11f);sprite.renderAtCenter(shutter[k],shutter[k+1]);
        }
        sprite.setAlphaMult(1);
        return true;
    }
    private static final java.util.EnumSet<CombatEngineLayers> HAMMER_LAYERS=java.util.EnumSet.of(
            CombatEngineLayers.UNDER_SHIPS_LAYER,CombatEngineLayers.ABOVE_SHIPS_LAYER);
    @Override public java.util.EnumSet<CombatEngineLayers> getActiveLayers(){return HAMMER_LAYERS;}
    @Override public boolean isExpired(){return !owner.isAlive() || !engine.isEntityInPlay(owner);}
    @Override public float getRenderRadius(){return hooked?410f:205f;}
    @Override public void render(CombatEngineLayers layer,ViewportAPI viewport){
        if(layer!=(plate==null?CombatEngineLayers.ABOVE_SHIPS_LAYER:CombatEngineLayers.UNDER_SHIPS_LAYER))return;
        if(!loose() || owner.isPhased() || owner.isDoNotRender())return;
        float width=giant?WolfArmaments.GIANT_WIDTH:36f,height=giant?WolfArmaments.GIANT_HEIGHT:199f;
        sprite.setSize(width,height);sprite.setCenter(width/2,height/2);sprite.setColor(Color.WHITE);
        boolean smeared=blurred();
        if(smeared && !hooked)return;
        // Preserve solid coverage at the live puncture even on a fast, taut return.
        sprite.setAlphaMult(smeared?.68f:1f);sprite.setAngle(angle);sprite.renderAtCenter(center.x,center.y);
        sprite.setAlphaMult(1f);
    }
}
