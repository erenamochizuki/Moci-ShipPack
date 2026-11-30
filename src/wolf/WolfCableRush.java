package wolf;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.util.vector.Vector2f;

/** A second press after impact pins the tail to the actual victim and reels in the carrier. */
final class WolfCableRush {
    static final String BOOST="moci.wolf.tetherThrust";
    enum Stage { CAST, GRIP, PULL, DRAW, CATCH, CLAMP, HAUL, CLOSE }
    enum Tow { RECOVER, WINCH, CHARGE }
    final Tow tow;
    final ShipAPI ship,target;
    final WolfTailBlade tail;
    final WolfHammerThrow hammer;
    final WolfClawStrike rig;
    Stage stage=Stage.CAST;
    int side=-1;
    float age,deadline;
    boolean finished;
    private final CombatEngineAPI engine;
    private float handStation;
    private final Vector2f clampLocal=new Vector2f();
    private float berthFacing;
    private static final float PALM_LEFT=-28f,PALM_FORWARD=31f;
    private boolean triedCatch;
    private float driveTime=1f;
    private final String winchKey;
    private float winchTime=1f;
    private static final float WINCH_SPEED=1440f;

    WolfCableRush(CombatEngineAPI engine,ShipAPI ship,ShipAPI target,WolfTailBlade tail,WolfHammerThrow hammer,WolfClawStrike rig,Tow tow){
        this.tow=tow;
        winchKey=BOOST+".winch."+ship.getId();
        this.engine=engine;this.ship=ship;this.target=target;this.tail=tail;this.hammer=hammer;this.rig=rig;
        deadline=3f+distance(ship.getLocation(),target.getLocation())/1800f;
    }
    private static float distance(Vector2f a,Vector2f b){return (float)Math.hypot(a.x-b.x,a.y-b.y);}
    private static float smooth(float t){t=Math.max(0,Math.min(1,t));return t*t*(3-2*t);}
    private void change(Stage to,float timeout){
        stage=to;age=reachAge=0;deadline=timeout;
        if(to==Stage.GRIP || to==Stage.CLAMP)WolfSound.CLAMP.play(ship);
        if(to==Stage.PULL)(tow==Tow.WINCH ? WolfSound.REEL : WolfSound.BOOST).play(ship);
        if(to==Stage.HAUL)WolfSound.REEL.play(ship);
    }
    void release(){
        if(winchTime>1f){
            target.getVelocity().scale(winchTime);
            target.getMutableStats().getTimeMult().unmodify(winchKey);
            winchTime=1f;
        }
        hammer.aimForHandleStation=false;
        tail.letGoCable();ship.removeCustomData(BOOST);
        ship.getMutableStats().getMaxSpeed().unmodify(BOOST);
        ship.getMutableStats().getTimeMult().unmodify(BOOST);driveTime=1f;
    }
    boolean armed(){return tow!=Tow.RECOVER;}
    boolean showingHand(){return stage==Stage.GRIP || stage==Stage.PULL;}

    boolean posesArms(){return showingHand() || stage==Stage.DRAW || stage==Stage.CLAMP || stage==Stage.HAUL || (stage==Stage.CATCH && side==0);}
    private Vector2f receivingPalm(){
        return WolfGrip.rotate(24f,19f,ship.getFacing()-90f).translate(ship.getLocation().x,ship.getLocation().y);
    }
    private boolean hullBlocks(Vector2f from,Vector2f to){
        var bounds=target.getExactBounds();
        if(bounds==null)return Misc.intersectSegmentAndCircle(from,to,target.getLocation(),target.getCollisionRadius())!=null;
        bounds.update(target.getLocation(),target.getFacing());
        for(var edge:bounds.getSegments()){
            if(Misc.intersectSegments(from,to,edge.getP1(),edge.getP2())!=null)return true;
        }
        return false;
    }
    private final Vector2f drawDrift=new Vector2f();
    private int around;
    private Vector2f handleApproach(Vector2f berth){
        Vector2f hull=ship.getLocation(),center=target.getLocation();
        Vector2f radial=Vector2f.sub(hull,center,null),goal=Vector2f.sub(berth,center,null);
        float length=radial.length();
        if(length<1f || Vector2f.dot(radial,goal)>0f && !hullBlocks(hull,berth)){
            around=0;return berth;
        }
        // The struck plate may rotate out of view during the dash. Follow the near side to the handle.
        if(around==0)around=radial.x*goal.y-radial.y*goal.x>=0f?1:-1;
        Vector2f arc=WolfGrip.rotate(radial.x/length,radial.y/length,around*32f);
        float radius=target.getCollisionRadius()+ship.getCollisionRadius()+30f;
        return new Vector2f(center.x+arc.x*radius,center.y+arc.y*radius);
    }
    boolean canCatch(){return (stage==Stage.DRAW && distance(receivingPalm(),hammer.handleStation())<13f)
                || stage==Stage.CATCH || (stage==Stage.HAUL && hammer.delivered);}
    private static Vector2f closest(Vector2f a,Vector2f b,Vector2f p){
        float x=b.x-a.x,y=b.y-a.y;
        float t=Math.max(0,Math.min(1,((p.x-a.x)*x+(p.y-a.y)*y)/Math.max(1f,x*x+y*y)));
        return new Vector2f(a.x+t*x,a.y+t*y);
    }
    private void face(Vector2f p,float dt){
        float yaw=(float)Math.toDegrees(Math.atan2(p.y-ship.getLocation().y,p.x-ship.getLocation().x));
        faceYaw(yaw,dt);
    }
    private void faceYaw(float yaw,float dt){
        float turn=(float)Math.IEEEremainder(yaw-ship.getFacing(),360);
        ship.setFacing(ship.getFacing()+Math.max(-400*dt,Math.min(400*dt,turn)));
        ship.setAngularVelocity(0);
    }
    // Apply thrust and cable tension to velocity. The engine integrates translation and collisions.
    private void drive(float x,float y,Vector2f frame,float maxSpeed,float dt){
        ship.getMutableStats().getMaxSpeed().modifyFlat(BOOST,maxSpeed);
        float gap=(float)Math.hypot(x,y);
        float speed=Math.min(maxSpeed,Math.min(10.7f*gap,(float)Math.sqrt(2f*8400f*gap)));
        float f=speed/Math.max(.001f,gap);
        Vector2f v=ship.getVelocity();
        float vx=v.x*driveTime,vy=v.y*driveTime;
        float dx=x*f+frame.x-vx,dy=y*f+frame.y-vy;
        float gain=Math.min(1f,13100f*dt/Math.max(.001f,(float)Math.hypot(dx,dy)));
        vx+=dx*gain;vy+=dy*gain;
        // The engine caps local hull speed. Integrate the accelerated carrier on its own
        // clock while keeping world-space speed, braking distance and the enemy clock intact.
        driveTime=Math.max(1f,Math.min(6f,(float)Math.hypot(vx,vy)/510f));
        ship.getMutableStats().getTimeMult().modifyMult(BOOST,driveTime);
        v.set(vx/driveTime,vy/driveTime);
        if(speed>200){
            ship.setCustomData(BOOST,true);
            ship.giveCommand(ShipCommand.ACCELERATE,null,0);
        }else ship.removeCustomData(BOOST);
    }
    // Compute rope tension in combat space, then convert to the target's local velocity.
    // Below the engine's hull-speed cap the target runs on its normal clock.
    private boolean reelTarget(Vector2f line,float gap,float dt){return reelTarget(line,gap,dt,139f,155f);}
    boolean reelTarget(Vector2f line,float gap,float dt,float stop,float reach){
        float accel=Math.min(8100f,6000000f/Math.max(1f,target.getMass()));
        float travel=Math.max(0f,gap-stop);
        float speed=Math.min(WINCH_SPEED,Math.min(travel*8.5f,(float)Math.sqrt(2f*accel*travel)));
        Vector2f v=target.getVelocity(),owner=ship.getVelocity();
        float ownerClock=ship.getMutableStats().getTimeMult().getModifiedValue();
        float targetClock=target.getMutableStats().getTimeMult().getModifiedValue();
        if(targetClock<=0f)return false;
        float baseClock=targetClock/winchTime;
        float vx=v.x*targetClock,vy=v.y*targetClock;
        float dx=owner.x*ownerClock-line.x*speed-vx,dy=owner.y*ownerClock-line.y*speed-vy;
        float gain=Math.min(1f,accel*dt/Math.max(.01f,(float)Math.hypot(dx,dy)));
        vx+=dx*gain;
        vy+=dy*gain;
        float nextTime=Math.max(1f,Math.min(3f,(float)Math.hypot(vx,vy)/(510f*baseClock)));
        if(nextTime!=winchTime){
            if(nextTime>1f)target.getMutableStats().getTimeMult().modifyMult(winchKey,nextTime);
            else target.getMutableStats().getTimeMult().unmodify(winchKey);
            winchTime=nextTime;
        }
        float clock=baseClock*winchTime;
        v.set(vx/clock,vy/clock);
        return gap<=reach && Math.hypot(vx-owner.x*ownerClock,vy-owner.y*ownerClock)<155f;
    }
    private float charge, reachAge;
    private boolean advanceArmed(float dt){
        Vector2f hull=ship.getLocation(),victim=target.getLocation();
        if(stage==Stage.CAST){
            face(victim,dt);
            rig.cableWindup(0f,null,0f,0f,dt);
            if(!tail.tetherSeated())return tail.tetherFlying();
            side=0;
            change(Stage.GRIP,.9f);
        }
        if(!tail.tetherSeated())return false;
        Vector2f port=tail.socket(),end=tail.cableEnd();
        Vector2f line=Vector2f.sub(end,port,null);
        float length=line.length();
        if(length>.01f)line.scale(1f/length);
        if(stage==Stage.GRIP)handStation=rig.cableStation(0,port,end);
        float grip=stage==Stage.GRIP?smooth(reachAge/.115f):1f;
        Vector2f goal=new Vector2f(port).translate(line.x*handStation,line.y*handStation);
        if(stage==Stage.PULL && tow==Tow.CHARGE)charge=Math.min(1f,charge+dt/.40f);
        rig.cableWindup(smooth(charge),goal,grip,(float)Math.sin(Math.PI*grip),dt);
        Vector2f hand=rig.ropePalm(0);
        if(stage==Stage.GRIP){
            if(grip<1f || distance(hand,goal)>8f)return true;
            change(Stage.PULL,3f+length/(tow==Tow.WINCH?400f:950f));
        }
        tail.gripCable(hand);
        Vector2f surface=WolfClawSurface.hullOrShield(target,hull,victim);
        if(surface==null)surface=end;
        Vector2f radial=Vector2f.sub(surface,hull,null);
        float gap=radial.length();
        if(gap>1f)radial.scale(1f/gap);
        face(victim,dt);
        float error=gap-139f;
        if(tow==Tow.WINCH){
            finished=reelTarget(line,gap,dt);
        }else{
            // Thrust down the taut line. Gauge braking distance from the near plate of the hull.
            float travel=Math.max(0f,error);
            drive(line.x*travel,line.y*travel,target.getVelocity(),2950f,dt);
            float closing=(ship.getVelocity().x*driveTime-target.getVelocity().x)*radial.x
                    +(ship.getVelocity().y*driveTime-target.getVelocity().y)*radial.y;
            finished=gap<=170f && closing<465f;
        }
        return !finished;
    }
    boolean advance(float dt){
        age+=dt;
        if(stage==Stage.GRIP || stage==Stage.CLAMP)reachAge+=dt*WolfLimitRelease.linkRate(ship);
        if(!target.isAlive() || target.isPhased() || target.isHulk() || !engine.isEntityInPlay(target) || age>deadline)return false;
        if(armed())return advanceArmed(dt);
        Vector2f hull=ship.getLocation(),victim=target.getLocation();
        if(stage==Stage.CAST){
            if(!tail.tetherSeated()){
                float heading=(float)Math.toDegrees(Math.atan2(victim.y-hull.y,victim.x-hull.x));
                if(Math.abs(Math.IEEEremainder(heading-ship.getFacing(),360))>27)face(victim,dt);
                return tail.tetherFlying();
            }
            rig.ropePose(hammer,1,null,0,0,0);
            Vector2f port=tail.socket(),end=tail.cableEnd(),left=rig.ropePalm(0),right=rig.ropePalm(1);
            side=distance(left,closest(port,end,left))<=distance(right,closest(port,end,right))?0:1;
            handStation=rig.cableStation(side,port,end);
            change(Stage.GRIP,.85f);
        }
        if(showingHand()){
            if(!tail.tetherSeated())return false;
            Vector2f end=tail.cableEnd(),port=tail.socket();
            float dx=end.x-port.x,dy=end.y-port.y,gap=Math.max(1f,(float)Math.hypot(dx,dy));
            Vector2f goal=new Vector2f(port.x+dx*handStation/gap,port.y+dy*handStation/gap);
            float reach=stage==Stage.GRIP?smooth(reachAge/.112f):1f;
            float fingers=stage==Stage.GRIP?(float)Math.sin(Math.PI*reach):0;
            rig.ropePose(hammer,side,goal,reach,fingers,dt);
            Vector2f wrist=rig.ropePalm(side);
            if(stage==Stage.GRIP && reach>=1){
                if(distance(wrist,goal)>8f)return true;
                change(Stage.PULL,2f+gap/1250f);
            }
            if(stage==Stage.PULL){
                tail.gripCable(wrist);
                float x=end.x-wrist.x,y=end.y-wrist.y,len=Math.max(1f,(float)Math.hypot(x,y));
                float stop=Math.max(0,len-57f);
                Vector2f receiving=hammer.shoulder();
                // Sweep the receiving hand down the remaining straight run, against the actual handle.
                Vector2f railEnd=new Vector2f(receiving).translate(x,y);
                Vector2f handle=hammer.gripOnRoute(receiving,railEnd);
                Vector2f check=closest(receiving,railEnd,handle);
                float until=distance(receiving,check);
                if(hammer.seatedIn(target)){
                    float approach=distance(receiving,hammer.handleStation());
                    if(approach<370f || len<235f){
                        hammer.aimForHandleStation=true;
                        change(Stage.DRAW,3.5f+approach/1000f);
                    }else{
                        float run=Math.min(Math.max(0f,approach-170f),stop);
                        drive(x/len*run,y/len*run,target.getVelocity(),3000f,dt);
                    }
                }else if(!triedCatch && until<Math.min(len,450f) && distance(check,handle)<49f
                        && distance(handle,receiving)<460f){
                    triedCatch=true;change(Stage.CATCH,1.35f);
                }else if(len<Math.max(150f,Math.min(490f,ship.getVelocity().length()*driveTime*.25f))
                        && (triedCatch || distance(check,handle)>=49f || until>=len)){
                    clampLocal.set(tail.tetherEntryLocal());
                    Vector2f plate=WolfGrip.rotate(clampLocal.x,clampLocal.y,target.getFacing()).translate(victim.x,victim.y);
                    float approach=(float)Math.toDegrees(Math.atan2(plate.y-hull.y,plate.x-hull.x));
                    berthFacing=approach+(float)Math.toDegrees(Math.atan2(PALM_LEFT,PALM_FORWARD))-target.getFacing();
                    if(!tail.fetchFromTether(hammer))return false;
                    change(Stage.CLAMP,3.2f);
                }else{
                    float omega=(float)Math.toRadians(target.getAngularVelocity());
                    Vector2f frame=new Vector2f(target.getVelocity()).translate(-omega*(end.y-victim.y),omega*(end.x-victim.x));
                    face(end,dt);
                    drive(x/len*stop,y/len*stop,frame,3000f,dt);
                }
            }
        }
        if(stage==Stage.DRAW){
            if(hammer.phase==WolfHammerThrow.Phase.RETURN || hammer.phase==WolfHammerThrow.Phase.HELD){
                drawDrift.set(ship.getVelocity().x*driveTime-target.getVelocity().x,
                        ship.getVelocity().y*driveTime-target.getVelocity().y);
                tail.letGoCable();hammer.aimForHandleStation=false;
                change(Stage.CLOSE,3f+distance(hull,victim)/1000f);
            }else{
                if(!hammer.seatedIn(target) || !tail.tetherSeated())return false;
                face(victim,dt);
                Vector2f handle=hammer.braceStation(),palm=receivingPalm();
                Vector2f berth=new Vector2f(hull).translate(handle.x-palm.x,handle.y-palm.y);
                Vector2f waypoint=handleApproach(berth);
                drive(waypoint.x-hull.x,waypoint.y-hull.y,hammer.drawBraceVelocity(),1500f,dt);
                if(side==1){
                    Vector2f port=tail.socket();
                    float letGo=smooth(age/.09f);
                    if(hammer.phase==WolfHammerThrow.Phase.LOOSE){
                        Vector2f end=tail.cableEnd();
                        float f=handStation/Math.max(1f,distance(port,end));
                        Vector2f grip=new Vector2f(port.x+(end.x-port.x)*f,port.y+(end.y-port.y)*f);
                        rig.ropePose(hammer,side,grip,1f-letGo,(float)Math.sin(Math.PI*letGo),dt);
                    }
                    tail.releaseCableHand(port,letGo);
                }else if(side==0){
                    Vector2f port=tail.socket(),end=tail.cableEnd();
                    float f=handStation/Math.max(1f,distance(port,end));
                    Vector2f grasp=new Vector2f(port.x+(end.x-port.x)*f,port.y+(end.y-port.y)*f);
                    rig.pinPose(hammer,grasp,1f,dt);
                    tail.gripCable(rig.ropePalm(0));
                }
            }
        }
        if(stage==Stage.CATCH){
            if(hammer.phase==WolfHammerThrow.Phase.HELD || hammer.phase==WolfHammerThrow.Phase.RETURN){
                tail.letGoCable();ship.removeCustomData(BOOST);
                change(Stage.CLOSE,3f+distance(hull,victim)/1000f);
            }else if(age>1f && hammer.phase!=WolfHammerThrow.Phase.REACH){
                if(!tail.tetherSeated())return false;
                change(Stage.PULL,2f+distance(hull,victim)/1100f);
            }else{
                face(victim,dt);
                Vector2f palm=WolfGrip.rotate(33,17,ship.getFacing()-90).translate(hull.x,hull.y);
                Vector2f handle=hammer.nearestGrip(palm);
                drive(handle.x-palm.x,handle.y-palm.y,hammer.velocity,1700f,dt);
                Vector2f port=tail.socket();
                if(side==0){
                    Vector2f end=tail.cableEnd();
                    float f=handStation/Math.max(1f,distance(port,end));
                    Vector2f goal=new Vector2f(port.x+(end.x-port.x)*f,port.y+(end.y-port.y)*f);
                    rig.pinPose(hammer,goal,1,dt);
                    tail.gripCable(rig.ropePalm(0));
                }else{
                    tail.releaseCableHand(port,smooth(age/.10f));
                }
            }
        }
        if(stage==Stage.CLAMP || stage==Stage.HAUL){
            boolean holding=stage==Stage.HAUL;
            // Store one socket in the struck plate's frame. Approach and hold the same berth.
            float yaw=target.getFacing()+berthFacing;
            faceYaw(yaw,dt);
            Vector2f surface=WolfGrip.rotate(clampLocal.x,clampLocal.y,target.getFacing()).translate(victim.x,victim.y);
            Vector2f reach=WolfGrip.rotate(PALM_LEFT,PALM_FORWARD,yaw-90f);
            Vector2f berth=Vector2f.sub(surface,reach,null);
            float omega=(float)Math.toRadians(target.getAngularVelocity());
            Vector2f carrier=new Vector2f(target.getVelocity()).translate(-omega*(berth.y-victim.y),omega*(berth.x-victim.x));
            drive(berth.x-hull.x,berth.y-hull.y,carrier,holding?450f:2150f,dt);
            float blend=holding?1f:smooth(reachAge/.093f);
            rig.pinPose(hammer,surface,blend,holding?1f-smooth(age/.045f):1f,dt);
            Vector2f palm=rig.ropePalm(0);
            if(!holding){
                if(blend>=.95f && distance(palm,surface)<=2.5f){
                    // Capture the contact velocity once so lateral momentum cannot skid the palm.
                    Vector2f sv=ship.getVelocity(),tv=target.getVelocity();
                    float share=target.isStation() || target.isStationModule()?0f:
                            ship.getMass()/Math.max(1f,ship.getMass()+target.getMass());
                    float dx=(sv.x*driveTime-carrier.x)*share,dy=(sv.y*driveTime-carrier.y)*share;
                    tv.translate(dx,dy);sv.set((carrier.x+dx)/driveTime,(carrier.y+dy)/driveTime);
                    WolfMeleeContact.hit(engine,target,surface,45f,false,WolfMeleeContact.Kind.CLAW);
                    change(Stage.HAUL,4f+distance(hull,hammer.center)/500f);
                }
            }else{
                if(hammer.phase==WolfHammerThrow.Phase.HELD){finished=true;return false;}
                if(!hammer.retrieving && hammer.loose() && tail.readyForCast())tail.fetchHammer(hammer,false);
            }
        }
        if(stage==Stage.CLOSE){
            Vector2f reach=WolfClawSurface.hullOrShield(target,hull,victim);
            if(reach==null)reach=victim;
            face(reach,dt);
            float x=reach.x-hull.x,y=reach.y-hull.y,len=Math.max(1f,(float)Math.hypot(x,y));
            float f=Math.max(0,len-120f)/len;
            float carry=hammer.carryWeight();
            Vector2f frame=target.getVelocity();
            if(carry>0f){
                frame=new Vector2f(frame).translate(drawDrift.x*carry,drawDrift.y*carry);
                f*=1f-carry;
            }
            drive(x*f,y*f,frame,1950f,dt);
            if(len<=165f && hammer.phase==WolfHammerThrow.Phase.HELD){finished=true;return false;}
        }
        return true;
    }
}
