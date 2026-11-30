package wolf;

import com.fs.starfarer.api.combat.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

/** Sweeps the opaque head and handle of the animated hammer through world space. */
public final class WolfHammerSwing {
    WolfHammerRig rig;
    private final float[] attachmentPose=new float[3];
    private record Impact(boolean head, Vector2f point, Vector2f velocity, float fraction,
                          float distance, float speed, float power, int probe) {}
    private final Map<ShipAPI,Impact> struck = new IdentityHashMap<>();
    private final java.util.Set<ShipAPI> stillTouching=java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private final int[][] windows;
    private final boolean reboundOnContact;
    private final boolean definedFace;
    private record Stance(float tick,float lateral,float reach,float standoff,float maxReach,float rollIn,float normalRight,float normalForward) {}
    private Stance[] stances;
    private int preparingStroke=-1;
    private ShipAPI stanceTarget;
    ShipAPI stanceTarget(){return stanceTarget;}
    private float stanceLane;
    private final Vector2f stanceAxis=new Vector2f();
    private boolean usedEmergencyThrust;
    private float approachRate=1f;
    private int forearmColumn, palmColumn=-1;
    private float elbowYield,elbowSpeed;
    // Offsets of two damped stages relative to the authored shaft angle.
    // Integrate in real seconds so a glancing hit, a deep hit and a miss can settle differently.
    private record SwingInertia(float drive, float head, float bend) {
        private static final SwingInertia REST = new SwingInertia(0f, 0f, 0f);
    }
    private SwingInertia inertia=SwingInertia.REST;

    private final boolean haftStrike, twoHanded;
    private final boolean sideRush;
    private final Vector2f dashAxis=new Vector2f();
    private float dashHeading,dragTime,damageTime;
    private float dashFaceX,dashFaceY;
    private float[][] dashFrames;
    private int dashShaft,innerFace,outerFace;
    private boolean launchClear,distantSetup,hadDashTarget;
    private float setupTime,bestApproach,returnWait;
    private boolean returnClear;

    private boolean returnSwingHits(ShipAPI pilot,ShipAPI target,float facing){
        Vector2f drift=Vector2f.sub(pilot.getVelocity(),target.getVelocity(),null);
        Vector2f pos=pilot.getLocation(),center=target.getLocation();
        for(int rail=0;rail<3;rail++){
            int probe=rail==0?-1:rail==1?innerFace:outerFace;
            Vector2f previous=null,point=new Vector2f();
            float dt=0f;
            for(int i=windows[1][0];i<=windows[1][1];i++){
                projectFace(i,probe,facing,point);
                point.translate(pos.x-center.x+dt*drift.x,pos.y-center.y+dt*drift.y);
                Vector2f local=WolfGrip.rotate(point.x,point.y,-dt*target.getAngularVelocity());
                local.translate(center.x,center.y);
                if(previous!=null && WolfClawSurface.hullOrShield(target,previous,local)!=null)return true;
                previous=local;
                dt+=.02f/driveRate(i+.5f,1);
            }
        }
        return false;
    }

    private boolean carried;
    private float gripAngle;
    private boolean launchCommitted;
    private float outsideLane;
    private WolfHammerScrape.Lane armorLane;
    private WolfHammerScrape scrape;
    private float lastDashTick;

    private static boolean canCarry(ShipAPI target){
        if(target.isStation() || target.isStationModule() || target.isHulk() || target.isPiece())return false;
        return target.isFighter() || target.getHullSize()==ShipAPI.HullSize.FRIGATE ||
                (target.getCollisionRadius()<=90f && new WolfMounts(target).mobileSuit);
    }

    private void projectFace(float tick,int probe,float yaw,Vector2f out){
        int frame=(int)tick;
        float[] pose=dashFrames[frame];
        float ox=pose[dashShaft],oy=pose[dashShaft+1],angle=pose[dashShaft+2];
        if(rig!=null && rig.sample(tick)){
            rig.attachment(dashShaft/3,attachmentPose,0);
            ox=attachmentPose[0];oy=attachmentPose[1];angle=attachmentPose[2];
        }
        double a=Math.toRadians(angle);
        float px=probe<0?dashFaceX:x[probe],py=probe<0?dashFaceY:y[probe];
        float right=ox+(float)(Math.cos(a)*px-Math.sin(a)*py);
        float forward=oy+(float)(Math.sin(a)*px+Math.cos(a)*py);
        out.set(WolfGrip.rotate(forward,-right,yaw));
    }

    // Sweep real points on the hammer belly along the authored short stroke,
    // advancing the hull only along its forward axis. Work in the target's frame.
    private boolean forwardPassHits(ShipAPI pilot,ShipAPI target,float facing){
        return forwardRailHits(pilot,target,facing,-1)
                && (forwardRailHits(pilot,target,facing,innerFace) || forwardRailHits(pilot,target,facing,outerFace));
    }

    private boolean forwardRailHits(ShipAPI pilot,ShipAPI target,float facing,int probe){
        Vector2f axis=WolfGrip.rotate(1,0,facing);
        Vector2f a=new Vector2f(),b=new Vector2f(),start=pilot.getLocation();
        // The centre of the striking face must cross the plate. A marginal tooth
        // grazing a corner of the shield or hull is insufficient for committing.
        projectFace(24,probe,facing,a);
        a.translate(start.x,start.y);
        float along=Vector2f.dot(pilot.getVelocity(),axis);
        float sideX=pilot.getVelocity().x-along*axis.x,sideY=pilot.getVelocity().y-along*axis.y;
        for(int frame=27;frame<=54;frame+=3){
            float t=(frame-24)*.02f;
            float coast=.09f*(1f-(float)Math.exp(-t/.09f));
            float d=(t<.30f?1000f*t*t:90f+630f*(t-.3f))+coast*along;
            projectFace(frame,probe,facing,b);
            b.translate(start.x+axis.x*d+sideX*coast-target.getVelocity().x*t,
                        start.y+axis.y*d+sideY*coast-target.getVelocity().y*t);
            if(WolfClawSurface.hullOrShield(target,a,b)!=null)return true;
            a.set(b);
        }
        return false;
    }

    private float dashApproach(ShipAPI pilot,ShipAPI target,float tick,float facing,float dt,WolfHammerDrive drive){
        float start=windows[0][0];
        if(dashAxis.lengthSquared()<.5f){
            dashHeading=target==null?facing:WolfAim.bearingTo(pilot,target);
            dashAxis.set(WolfGrip.rotate(1,0,dashHeading));
            hadDashTarget=target!=null;
            if(target!=null && !canCarry(target))armorLane=WolfHammerScrape.plan(target,pilot);
        }
        if(tick<start && armorLane!=null && target!=null && !launchCommitted){
            dashHeading=target.getFacing()+armorLane.heading();
            dashAxis.set(WolfGrip.rotate(1,0,dashHeading));
        }
        if(tick>=start){
            drive.sidePower(ease((tick-start+1.8f)/4f),.8f);
            if(scrape!=null){
                if(!scrape.released)return scrape.steer(pilot,desiredStanceVelocity);
                desiredStanceVelocity.set(pilot.getVelocity());
                return facing+.15f*pilot.getAngularVelocity();
            }
            float unloading=carried?ease((dragTime-.29f)/.14f):0f;
            float speed=pilot.getMaxSpeed()*(1f-.55f*unloading);
            desiredStanceVelocity.set(WolfGrip.rotate(speed,0,facing));
            if(target!=null && outsideLane>0f){
                Vector2f left=new Vector2f(-dashAxis.y,dashAxis.x);
                float feet=Vector2f.dot(Vector2f.sub(pilot.getLocation(),target.getLocation(),null),left);
                float lateral=Math.max(-80f,Math.min(170f,Vector2f.dot(target.getVelocity(),left)+6f*(outsideLane-feet)));
                desiredStanceVelocity.translate(lateral*left.x,lateral*left.y);
            }else if(!carried && target!=null && canCarry(target)){
                // Match the moving hull to the path of the starboard striking face.
                // Bank with lateral thrust while maintaining forward thrust and yaw.
                Vector2f faceOffset=new Vector2f();
                projectFace(tick,-1,facing,faceOffset);
                Vector2f gap=Vector2f.sub(target.getLocation(),pilot.getLocation(),null);
                gap.translate(-faceOffset.x,-faceOffset.y);
                Vector2f left=new Vector2f(-dashAxis.y,dashAxis.x);
                Vector2f relative=Vector2f.sub(pilot.getVelocity(),target.getVelocity(),null);
                float ahead=Vector2f.dot(gap,dashAxis);
                if(ahead>=-target.getCollisionRadius()*.35f){
                    float lead=Math.min(.35f,Math.max(0f,ahead)/Math.max(180f,Vector2f.dot(relative,dashAxis)));
                    float cross=Vector2f.dot(gap,left)+lead*Vector2f.dot(target.getVelocity(),left);
                    float lateral=Math.max(-155f,Math.min(155f,Vector2f.dot(target.getVelocity(),left)+5f*cross));
                    desiredStanceVelocity.translate(lateral*left.x,lateral*left.y);
                }
            }
            return dashHeading;
        }
        drive.sidePower(0f,.9f);
        desiredStanceVelocity.set(0f,0f);
        float forwardSpeed=Vector2f.dot(pilot.getVelocity(),dashAxis);
        if(launchCommitted && (target!=null || !hadDashTarget)){
            drive.sidePower(.38f,.9f);
            desiredStanceVelocity.set(110f*dashAxis.x,110f*dashAxis.y);
            launchClear=true;
            return dashHeading;
        }
        if(target==null){
            float lateral=Math.abs(pilot.getVelocity().x*dashAxis.y-pilot.getVelocity().y*dashAxis.x);
            launchClear=!hadDashTarget && forwardSpeed>=18f && lateral<Math.max(18f,.5f*forwardSpeed);
            if(!hadDashTarget){
                drive.sidePower(.35f,.9f);
                desiredStanceVelocity.set(95f*dashAxis.x,95f*dashAxis.y);
                launchCommitted=launchClear && tick>=start-2f;
            }
            return dashHeading;
        }
        Vector2f center=target.getLocation();
        float radius=target.getCollisionRadius();
        if(target.getShield()!=null && target.getShield().isOn())radius=Math.max(radius,target.getShield().getRadius());
        float lane=Math.max(0f,Math.min(radius*(radius<100f?.12f:.48f),radius-15f));
        Vector2f left=new Vector2f(-dashAxis.y,dashAxis.x);
        Vector2f faceOffset=new Vector2f();
        projectFace(37,-1,dashHeading,faceOffset);
        Vector2f entry;
        if(armorLane!=null){
            entry=armorLane.entry(target);
            outsideLane=(entry.x-center.x-faceOffset.x)*left.x+(entry.y-center.y-faceOffset.y)*left.y;
        }else{
            Vector2f startRay=new Vector2f(center).translate(left.x*lane,left.y*lane);
            Vector2f endRay=new Vector2f(startRay).translate(dashAxis.x*(radius+12f),dashAxis.y*(radius+12f));
            startRay.translate(-dashAxis.x*(radius+12f),-dashAxis.y*(radius+12f));
            entry=WolfClawSurface.hullOrShield(target,startRay,endRay);
            if(entry==null)entry=new Vector2f(center);
        }
        // Reserve a run-up with the head centred on the near plate at the intercept.
        Vector2f error=Vector2f.sub(entry,pilot.getLocation(),null);
        error.translate(-faceOffset.x-110f*dashAxis.x+.33f*target.getVelocity().x,
                        -faceOffset.y-110f*dashAxis.y+.33f*target.getVelocity().y);
        float distance=error.length();
        if(distance<bestApproach-24f){bestApproach=distance;setupTime=0f;}
        if(distance>50f){
            Vector2f radial=Vector2f.sub(pilot.getLocation(),center,null);
            float length2=Math.max(1f,error.lengthSquared());
            float near=Math.max(0f,Math.min(1f,-Vector2f.dot(radial,error)/length2));
            float clearance=radius+38f;
            if(near>.06f && near<.94f && Math.hypot(radial.x+near*error.x,radial.y+near*error.y)<clearance){
                float len=Math.max(1f,radial.length());
                float cross=radial.x*error.y-radial.y*error.x;
                float sign=cross<0f?-1f:1f;
                float outward=Math.max(0f,clearance+32f-len);
                error.set((outward*radial.x-sign*125f*radial.y)/len,(outward*radial.y+sign*125f*radial.x)/len);
            }
        }
        if(distance>190f)drive.assist(target,error,.22f,turn(facing,dashHeading));
        float gain=Math.min(4.8f,(float)Math.sqrt(1.4f*drive.brakingAcceleration()/Math.max(1f,distance)));
        desiredStanceVelocity.set(target.getVelocity().x+gain*error.x,target.getVelocity().y+gain*error.y);
        float speed=desiredStanceVelocity.length();
        if(speed>pilot.getMaxSpeed() && speed>0f)desiredStanceVelocity.scale(pilot.getMaxSpeed()/speed);
        float crossSpeed=Math.abs(Vector2f.dot(pilot.getVelocity(),left));
        distantSetup=distance>290f;
        launchClear=distance<230f && Math.abs(turn(facing,dashHeading))<6f && crossSpeed<55f
                && forwardPassHits(pilot,target,facing);
        if(launchClear && outsideLane>0f){
            float feet=Vector2f.dot(Vector2f.sub(pilot.getLocation(),center,null),left);
            float drift=Vector2f.dot(Vector2f.sub(pilot.getVelocity(),target.getVelocity(),null),left);
            // Both rails have to fit: the hammer intersects the plate while the
            // chassis clears it. A hit prediction alone admits a head-on body collision.
            launchClear=feet+Math.min(0f,.17f*drift)>=outsideLane-9f;
        }
        if(launchClear && (forwardSpeed<3f || crossSpeed>Math.max(25f,.9f*forwardSpeed))){
            // Let the flight axes brake a reverse approach before firing the forward thrusters.
            drive.sidePower(.45f,.9f);
            desiredStanceVelocity.set(110f*dashAxis.x,110f*dashAxis.y);
            launchClear=false;
        }
        launchCommitted=launchClear && tick>=start-2f;
        return dashHeading;
    }







    float forearmDeflection(){return twoHanded ? 0f : elbowYield + inertia.bend;}

    private static float shaftAngle(float[][] frames,int column,float tick){
        int frame=(int)tick;
        float angle=frames[frame][column];
        return angle+turn(angle,frames[Math.min(frame+1,frames.length-1)][column])*(tick-frame);
    }

    private SwingInertia advanceInertia(SwingInertia prior,float[][] frames,int shaft,float tick,float next,float dt){
        if(reboundOnContact || stances==null || windows.length==0 || next<=windows[0][0]-14 || next>=frames.length-1)
            return SwingInertia.REST;
        if(dt<=0f)return prior;
        int angle=shaft*3+2;
        float travel=turn(shaftAngle(frames,angle,tick),shaftAngle(frames,angle,next));
        // Exact response of two cascaded dampers to this interval of angular travel.
        double z=dt/.029, decay=Math.exp(-z), mean=-Math.expm1(-z)/z;
        float drive=(float)(decay*prior.drive-travel*mean);
        float head=(float)(decay*(prior.head+z*prior.drive)-travel*(2d*mean-decay));
        float weight=ease((frames.length-1-next)/5f);
        float bend=(float)(19d*Math.tanh(head*.62d/19d))*weight;
        return new SwingInertia(drive,head,bend);
    }
    private final Vector2f desiredStanceVelocity=new Vector2f();
    private float reboundAge=Float.POSITIVE_INFINITY, holdTime, pullTime, releaseTime;
    private float contactTick, pullTicks;
    private final float[] x, y, distance;
    private final boolean[] head,face;
    private final Vector2f[] previousPoints, nextPoints;
    private final float[] lengths;
    private final Vector2f lastOrigin = new Vector2f();
    private float lastFacing;
    // Displacement of the braced rig during this engine frame, integrated in world coordinates.
    private final Vector2f braceTravel=new Vector2f();
    private float shoulderRoll,shoulderSpeed,shoulderLoad;
    private ShipAPI wielder;

    float shoulderRoll(){return twoHanded ? 0f : shoulderRoll;}

    private void settleShoulder(float dt){
        if(shoulderRoll==0f && shoulderSpeed==0f && shoulderLoad==0f)return;
        // Critically damped shoulder under load: carry the chest forward, then recover without a bounce.
        float stiffness=shoulderLoad==0f?12f:17f;
        float displacement=shoulderRoll-shoulderLoad;
        float carry=shoulderSpeed+stiffness*displacement;
        float decay=(float)Math.exp(-stiffness*dt);
        shoulderRoll=shoulderLoad+(displacement+carry*dt)*decay;
        shoulderLoad=0f;
        shoulderSpeed=(shoulderSpeed-stiffness*carry*dt)*decay;
        if(Math.abs(shoulderRoll)<.003f && Math.abs(shoulderSpeed)<.05f)shoulderRoll=shoulderSpeed=0f;
    }
    private static final float SUBSTEP = 1f / 240f;
    private int activeStroke;
    private float impactAge, pressTime, driveTime;
    private float entryScale, minimumScale, rate;
    private ShipAPI contactTarget;
    private Bite bite;
    /** One moving patch of armor. Its entry point and normal rotate with the struck ship. */
    private static final class Bite {
        final ShipAPI target;
        final int probe;
        final Vector2f anchor,axis,inward;
        final float width,limit,normalX,normalY,leading,power;
        float depth,grit,gritAge,loadedTime,plateContactStart,transferred,winding;
        float impactMomentum,incomingSpeed,seat,brokenAge,brokenClearance;
        final Vector2f fracture=new Vector2f();
        WolfArmorPlate plate;
        ArmorProfile profile;
        float entryOverlap,blockedTravel,maxExcess,rejectedSpeed,contactBeat;
        int touchingProbes,materialPulses;
        WolfImpactResponse.HammerPressure pressure,reaction;
        final Vector2f lastMark=new Vector2f();
        float buried,peak,slipped,exitFraction,angularImpulse,rotationSlip,unloaded,contactScale,compression;
        boolean bottomed,spalled;
        Bite(ShipAPI target,int probe,Vector2f anchor,Vector2f axis,Vector2f inward,float width,
             float depth,float limit,float nx,float ny,float leading,float power){
            this.target=target; this.probe=probe; this.anchor=anchor; this.axis=axis; this.inward=inward;
            this.width=width; this.depth=depth; this.limit=limit; normalX=nx;normalY=ny;this.leading=leading;this.power=power;
        }
        float depthOf(Vector2f point) {
            Vector2f local=WolfGrip.rotate(point.x-target.getLocation().x,point.y-target.getLocation().y,-target.getFacing());
            return (local.x-anchor.x)*axis.x+(local.y-anchor.y)*axis.y;
        }
    }
    /** Near armor contour in the target's own axes. Each column uses the first solid
     * hull or articulated mount and admits only part of its actual material thickness. */
    private static final class ArmorProfile {
        final ShipAPI target;
        final Vector2f inward;
        final float radius,headDepth,coreX,coreY,coreHalf;
        final int half;
        final float[] stop;
        ArmorProfile(ShipAPI ship,Vector2f direction,float headDepth,float[] x,float[] y,boolean[] head){
            target=ship;inward=WolfGrip.rotate(direction.x,direction.y,-ship.getFacing());
            radius=Math.max(ship.getCollisionRadius(),WolfClawSurface.reach(ship))+5f;
            this.headDepth=headDepth;
            float lo=Float.POSITIVE_INFINITY,hi=Float.NEGATIVE_INFINITY,sum=0f;
            int count=0;
            for(int i=0;i<x.length;i++)if(head[i]){
                lo=Math.min(lo,y[i]);hi=Math.max(hi,y[i]);sum+=x[i];count++;
            }
            coreX=sum/count;coreY=(lo+hi)*.5f;coreHalf=(hi-lo)*.30f;
            half=(int)Math.ceil(radius/2f)+2;
            stop=new float[2*half+1];Arrays.fill(stop,Float.NaN);
        }
        float column(int index,Vector2f n){
            if(Math.abs(index)>half)return Float.POSITIVE_INFINITY;
            int slot=half+index;
            if(!Float.isNaN(stop[slot]))return stop[slot];
            float across=2f*index;
            Vector2f line=new Vector2f(target.getLocation()).translate(-n.y*across,n.x*across);
            Vector2f start=new Vector2f(line).translate(-n.x*radius,-n.y*radius);
            Vector2f end=new Vector2f(line).translate(n.x*radius,n.y*radius);
            Vector2f entry=surface(target,start,end);
            float depth=Float.POSITIVE_INFINITY;
            if(entry!=null){
                float near=(entry.x-line.x)*n.x+(entry.y-line.y)*n.y;
                float thickness=0f;
                Vector2f sample=new Vector2f();
                for(float t=.5f;t<=2f*headDepth+1f;t+=1f){
                    sample.set(entry.x+n.x*t,entry.y+n.y*t);
                    if(!solid(target,sample))break;
                    thickness=t;
                }
                depth=near+Math.min(headDepth,.48f*thickness);
            }
            return stop[slot]=depth;
        }
        float excess(Pose pose,Vector2f n){
            float excess=0f;
            // Keep the central steel behind the struck face; allow the outer teeth
            // to bite. Clamping every decorative tooth makes the head hover in air.
            for(int i=-1;i<=1;i++){
                float y=coreY+i*coreHalf;
                float dx=pose.x+pose.cos*coreX-pose.sin*y-target.getLocation().x;
                float dy=pose.y+pose.sin*coreX+pose.cos*y-target.getLocation().y;
                float lateral=-dx*n.y+dy*n.x;
                int bin=Math.round(lateral*.5f);
                // Anticipate an outward step in the silhouette by a few pixels: the
                // lip rolls around a corner instead of popping out on the next column.
                float depth=Float.POSITIVE_INFINITY;
                for(int j=bin-2;j<=bin+2;j++)
                    depth=Math.min(depth,column(j,n)+1.6f*Math.abs(2f*j-lateral));
                excess=Math.max(excess,dx*n.x+dy*n.y-depth);
            }
            return excess;
        }
    }

    private record Elbow(float angle,float speed){
        static Elbow bounded(float angle,float speed){
            if(angle>=24f)return new Elbow(24f,Math.min(0f,speed));
            if(angle<=-24f)return new Elbow(-24f,Math.max(0f,speed));
            return new Elbow(angle,speed);
        }
    }

    private Elbow releasedElbow(float dt){
        // Critical return to neutral starts with the angular velocity at separation.
        float rate=25f, carry=elbowSpeed+rate*elbowYield;
        float decay=(float)Math.exp(-rate*dt);
        return Elbow.bounded((elbowYield+carry*dt)*decay,(elbowSpeed-rate*carry*dt)*decay);
    }

    private record BraceStep(Pose pose,Elbow elbow,float pushX,float pushY,float blocked) {}

    private BraceStep braceAgainstArmor(Pose pose,float dt){
        Bite b=bite;
        Elbow elbow=releasedElbow(dt);
        Pose free=pose.bend(elbow.angle-elbowYield);
        if((sideRush && activeStroke==0 && (carried || scrape!=null)) || b==null || b.profile==null || !b.target.isAlive() || b.target.isPhased() || b.target.isExpired())
            return new BraceStep(free,elbow,0f,0f,0f);
        Vector2f n=WolfGrip.rotate(b.profile.inward.x,b.profile.inward.y,b.target.getFacing());
        float excess=b.profile.excess(free,n)-b.entryOverlap;
        if(excess<=0f || dt<=0f)return new BraceStep(free,elbow,0f,0f,0f);

        // Estimate how much a degree of elbow travel actually relieves the contact.
        // A poor lever sends more of the reaction back into the stance.
        float bestRelief=0f,desiredSpeed=0f;
        for(int sign=-1;!twoHanded && sign<=1;sign+=2){
            float test=Elbow.bounded(elbow.angle+sign*1.5f,0f).angle-elbow.angle;
            if(Math.abs(test)<.001f)continue;
            float relief=excess-(b.profile.excess(free.bend(test),n)-b.entryOverlap);
            if(relief<=bestRelief)continue;
            bestRelief=relief;
            desiredSpeed=Math.copySign(Math.min(460f,Math.abs(test)*excess/(relief*dt)),test);
        }
        if(bestRelief>0f){
            float response=.025f,weight=-(float)Math.expm1(-dt/response);
            float advance=desiredSpeed*dt+(elbowSpeed-desiredSpeed)*response*weight;
            elbow=Elbow.bounded(elbowYield+advance,elbowSpeed+(desiredSpeed-elbowSpeed)*weight);
            free=pose.bend(elbow.angle-elbowYield);
            excess=b.profile.excess(free,n)-b.entryOverlap;
        }
        float blocked=Math.max(0f,excess),dx=-n.x*blocked,dy=-n.y*blocked;
        Pose supported=new Pose(free.x+dx,free.y+dy,free.cos,free.sin,free.elbowX+dx,free.elbowY+dy);
        return new BraceStep(supported,elbow,dx,dy,blocked);
    }

    private void acceptBrace(BraceStep step,float dt){
        elbowYield=step.elbow.angle;
        elbowSpeed=step.elbow.speed;
        braceTravel.translate(step.pushX,step.pushY);
        if(bite!=null){
            bite.rejectedSpeed=step.blocked/Math.max(dt,.00001f);
            bite.blockedTravel+=step.blocked;
            bite.maxExcess=Math.max(bite.maxExcess,step.blocked);
        }
    }

    boolean headUnderArmor() {
        return bite!=null && bite.buried>.01f && bite.target.isAlive() && !bite.target.isPhased() && !bite.target.isExpired();
    }

    // Legacy callers provide a single head segment and an explicit damage value.
    public WolfHammerSwing() {
        sideRush=false;reboundOnContact=false;definedFace=false;haftStrike=false;twoHanded=false;
        windows=new int[0][2];
        x=y=distance=new float[0];
        face=head=new boolean[0];
        previousPoints=nextPoints=new Vector2f[0];lengths=new float[0];
    }

    public boolean contact(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f previousHead,
                           Vector2f nextHead,float power,DamageType type) {
        if(target==attacker || target.getOwner()==attacker.getOwner() || !target.isAlive() ||
                target.isPhased() || struck.containsKey(target))return false;
        Vector2f swing=Vector2f.sub(nextHead,previousHead,null);
        if(swing.lengthSquared()<.0001f)return false;
        Vector2f point=surface(target,previousHead,nextHead);
        if(point==null)return false;
        struck.put(target,new Impact(true,point,swing,1f,swing.length(),0f,power,-1));
        WolfImpactResponse.meleeHit(engine,attacker,target,point,swing,power,type,false,WolfMeleeContact.Kind.HEAD);
        return true;
    }

    WolfHammerSwing(JSONObject spec) throws JSONException {
        sideRush=spec.optBoolean("sideRush",false);
        haftStrike=spec.optBoolean("haftStrike",false);
        twoHanded=spec.optBoolean("twoHanded",haftStrike);
        reboundOnContact=spec.optBoolean("reboundOnContact",false);
        JSONArray ranges=spec.getJSONArray("windows"), points=spec.getJSONArray("probes");
        windows=new int[ranges.length()][2];
        for(int i=0;i<windows.length;i++) {
            windows[i][0]=ranges.getJSONArray(i).getInt(0);
            windows[i][1]=ranges.getJSONArray(i).getInt(1);
        }
        definedFace=points.length()>0 && points.getJSONArray(0).length()>3;
        x=new float[points.length()]; y=new float[x.length];
        distance=new float[x.length]; head=new boolean[x.length]; face=new boolean[x.length];
        previousPoints=new Vector2f[x.length]; nextPoints=new Vector2f[x.length]; lengths=new float[x.length];
        for(int i=0;i<x.length;i++) {
            previousPoints[i]=new Vector2f(); nextPoints[i]=new Vector2f();
            JSONArray p=points.getJSONArray(i);
            x[i]=(float)p.getDouble(0); y[i]=(float)p.getDouble(1); head[i]=p.getBoolean(2);
            face[i]=(head[i] || haftStrike) && p.optBoolean(3,true);
        }
    }

    void reset(ShipAPI ship) { reset(ship,null); }

    void reset(ShipAPI ship, ShipAPI target) {
        armorLane=null;outsideLane=0f;launchCommitted=false;scrape=null;gripAngle=0f;dashAxis.set(0f,0f);setupTime=returnWait=0;returnClear=false;bestApproach=Float.POSITIVE_INFINITY;launchClear=distantSetup=hadDashTarget=carried=false;dragTime=damageTime=0f;
        preparingStroke=-1; stanceTarget=target; wielder=ship; inertia=SwingInertia.REST; elbowYield=elbowSpeed=0f; shoulderLoad=shoulderRoll=shoulderSpeed=0f;
        struck.clear(); stillTouching.clear(); Arrays.fill(distance,0f);
        reboundAge=Float.POSITIVE_INFINITY; contactTick=-1f;
        activeStroke=-1; rate=1f; entryScale=minimumScale=1f; bite=null;
        impactAge=Float.POSITIVE_INFINITY; contactTarget=null;
        approachRate=1f;
        stanceAxis.set(0f,0f);
        lastOrigin.set(ship.getLocation()); lastFacing=ship.getFacing();
    }

    // Measure where the thick face of the head can drive into the near plate.
    // Measure each stroke independently: sliding the hand changes the return swing's reach.
    void measureStances(float[][] frames,int shaft,int forearm) {
        measureStances(frames,shaft,forearm,-1);
    }
    void measureStances(float[][] frames,int shaft,int forearm,int palm) {
        palmColumn=palm*3;
        forearmColumn=forearm*3;
        if(reboundOnContact || shaft<0)return;
        float hx=0f,hy=0f;
        int count=0;
        for(int i=0;i<head.length;i++)if(face[i]){hx+=x[i];hy+=y[i];count++;}
        if(count==0)return;
        hx/=count;hy/=count;
        if(sideRush){
            dashFaceX=hx;dashFaceY=hy;dashFrames=frames;dashShaft=shaft*3;
            float lo=Float.POSITIVE_INFINITY,hi=Float.NEGATIVE_INFINITY;
            double yaw=Math.toRadians(frames[37][dashShaft+2]);
            for(int i=0;i<face.length;i++)if(face[i]){
                float across=(float)(x[i]*Math.cos(yaw)-y[i]*Math.sin(yaw));
                if(across<lo){lo=across;innerFace=i;}
                if(across>hi){hi=across;outerFace=i;}
            }
        }
        stances=new Stance[windows.length];
        int col=shaft*3;
        for(int stroke=0;stroke<windows.length;stroke++){
            float reach=0f, lateral=0f;
            int beat=windows[stroke][0];
            for(int i=beat;i<windows[stroke][1];i++){
                float[] frame=frames[i];
                double yaw=Math.toRadians(frame[col+2]);
                float forward=frame[col+1]+(float)(hx*Math.sin(yaw)+hy*Math.cos(yaw));
                if(forward>reach){
                    reach=forward;beat=i;
                    lateral=frame[col]+(float)(hx*Math.cos(yaw)-hy*Math.sin(yaw));
                }
            }
            // At maximum reach the head is already travelling sideways. Choose the
            // incoming branch, where the belly still has substantial closing speed.
            float maxReach=reach,contactReach=(twoHanded && !haftStrike ? .93f : .79f)*maxReach,contactTick=beat;
            double angle=Math.toRadians(frames[beat][col+2]);
            for(int i=windows[stroke][0]+1;i<=beat;i++){
                float[] sample=frames[i];
                double yaw=Math.toRadians(sample[col+2]);
                float forward=sample[col+1]+(float)(hx*Math.sin(yaw)+hy*Math.cos(yaw));
                if(forward<contactReach)continue;
                float[] prior=frames[i-1];
                double oldYaw=Math.toRadians(prior[col+2]);
                float oldReach=prior[col+1]+(float)(hx*Math.sin(oldYaw)+hy*Math.cos(oldYaw));
                float w=Math.max(0f,Math.min(1f,(contactReach-oldReach)/Math.max(.001f,forward-oldReach)));
                angle=Math.toRadians(prior[col+2]+turn(prior[col+2],sample[col+2])*w);
                lateral=prior[col]+(sample[col]-prior[col])*w+(float)(hx*Math.cos(angle)-hy*Math.sin(angle));
                reach=prior[col+1]+(sample[col+1]-prior[col+1])*w+(float)(hx*Math.sin(angle)+hy*Math.cos(angle));
                contactTick=i-1+w;
                break;
            }
            // Bring the broad flank around, using the body and feet. The weapon
            // remains at the authored grip angle relative to the forearm.
            float side=Math.signum(lateral);
            float flat=-side*90f;
            float rollIn=twoHanded ? 0f : Math.max(-30f,Math.min(30f,turn((float)Math.toDegrees(angle),flat)));
            double yaw=Math.toRadians(rollIn);
            float across=(float)(lateral*Math.cos(yaw)-reach*Math.sin(yaw));
            float forward=(float)(lateral*Math.sin(yaw)+reach*Math.cos(yaw));
            float edge=forward;
            for(int i=0;i<head.length;i++)if(face[i]){
                float extent=forward+(float)((x[i]-hx)*Math.sin(angle+yaw)+(y[i]-hy)*Math.cos(angle+yaw));
                edge=Math.max(edge,extent);
            }
            stances[stroke]=new Stance(contactTick,across,forward,forward-.12f*(edge-forward),maxReach,rollIn,
                    -side*(float)Math.cos(angle+yaw),-side*(float)Math.sin(angle+yaw));
        }
    }

    private static boolean canTrack(CombatEngineAPI engine,ShipAPI pilot,ShipAPI target) {
        return target!=null && target.getOwner()==1-pilot.getOwner() && target.isAlive() &&
                !target.isHulk() && !target.isPiece() && !target.isExpired() && !target.isPhased() &&
                target.isTargetable() && engine.isEntityInPlay(target);
    }

    private static void flightAxis(ShipAPI pilot,float error,float deadband,ShipCommand plus,ShipCommand minus){
        if(error>deadband)pilot.giveCommand(plus,null,0);else pilot.blockCommandForOneFrame(plus);
        if(error< -deadband)pilot.giveCommand(minus,null,0);else pilot.blockCommandForOneFrame(minus);
    }

    float approach(CombatEngineAPI engine,ShipAPI pilot,float facing,float tick,float dt,float step,WolfTravelLegs legs){
        if(stances==null || dt<=0f)return facing;
        float previousRate=approachRate;
        approachRate=1f;
        desiredStanceVelocity.set(pilot.getVelocity());
        WolfHammerDrive drive=(WolfHammerDrive)pilot.getCustomData().get(WolfHammerDrive.KEY);
        if(drive!=null)drive.freeFlight(desiredStanceVelocity);
        float heading;
        if(sideRush && drive!=null && tick<windows[0][1]){
            if(!canTrack(engine,pilot,stanceTarget))stanceTarget=null;
            heading=dashApproach(pilot,stanceTarget,tick,facing,dt,drive);
        }else{
            if(sideRush && drive!=null)drive.sidePower(0f,ease((windows[2][1]-tick)/8f));
            if(sideRush && scrape!=null && scrape.released && tick<windows[0][1]+5f){
                desiredStanceVelocity.set(pilot.getVelocity());
                heading=facing+pilot.getAngularVelocity()*.12f;
            }else heading=aimStance(engine,pilot,facing,tick,dt,step,drive);
            if(sideRush && tick>=windows[0][1]+(scrape!=null?5f:0f) && tick<stances[1].tick+2f && stanceTarget!=null &&
                    !(activeStroke==1 && struck.containsKey(stanceTarget))){
                // Give the feet and waist time to reverse after towing. Keep the
                // striking face on the live near plate even as the target coasts.
                float toTarget=WolfAim.bearingTo(pilot,stanceTarget);
                Vector2f axis=WolfGrip.rotate(1,0,toTarget),center=stanceTarget.getLocation();
                float radius=Math.max(stanceTarget.getCollisionRadius(),WolfClawSurface.reach(stanceTarget));
                Vector2f outside=new Vector2f(center).translate(-axis.x*(radius+80f),-axis.y*(radius+80f));
                Vector2f entry=WolfClawSurface.hullOrShield(stanceTarget,outside,center);
                if(entry==null)entry=center;
                Vector2f facePoint=new Vector2f();
                projectFace(Math.round(stances[1].tick),-1,0,facePoint);
                heading=toTarget-(float)Math.toDegrees(Math.atan2(facePoint.y,facePoint.x));
                float reach=facePoint.length()-Math.min(22f,.4f*radius);
                float dx=entry.x-axis.x*reach-pilot.getLocation().x;
                float dy=entry.y-axis.y*reach-pilot.getLocation().y;
                float gain=Math.min(6f,(float)Math.sqrt(1.6f*pilot.getDeceleration()/Math.max(1f,Math.hypot(dx,dy))));
                Vector2f v=stanceTarget.getVelocity();
                float ahead=.13f;
                dx+=ahead*(v.x-pilot.getVelocity().x);
                dy+=ahead*(v.y-pilot.getVelocity().y);
                desiredStanceVelocity.set(v.x+gain*dx,v.y+gain*dy);
                float speed=desiredStanceVelocity.length();
                if(speed>pilot.getMaxSpeed() && speed>0f)desiredStanceVelocity.scale(pilot.getMaxSpeed()/speed);
                if(tick<windows[1][0])returnClear=Math.abs(turn(facing,heading))<15f && returnSwingHits(pilot,stanceTarget,facing);
            }
        }
        float settle=approachRate<previousRate?.06f:.045f;
        approachRate=previousRate+(approachRate-previousRate)*-(float)Math.expm1(-dt/settle);
        // Resolve a world-space request through the ship's engines. Physics owns the hull transform.
        double yaw=Math.toRadians(facing);
        float c=(float)Math.cos(yaw),s=(float)Math.sin(yaw);
        float dx=desiredStanceVelocity.x-pilot.getVelocity().x,dy=desiredStanceVelocity.y-pilot.getVelocity().y;
        float deadband=Math.max(2f,.65f*dt*pilot.getAcceleration());
        flightAxis(pilot,c*dx+s*dy,deadband,ShipCommand.ACCELERATE,ShipCommand.ACCELERATE_BACKWARDS);
        flightAxis(pilot,-s*dx+c*dy,deadband,ShipCommand.STRAFE_LEFT,ShipCommand.STRAFE_RIGHT);
        float turnError=turn(facing,heading);
        float rate=Math.min(pilot.getMaxTurnRate(),Math.min(5f*Math.abs(turnError),
                (float)Math.sqrt(1.4f*pilot.getTurnAcceleration()*Math.abs(turnError))));
        flightAxis(pilot,Math.copySign(rate,turnError)-pilot.getAngularVelocity(),
                Math.max(1.5f,dt*pilot.getTurnAcceleration()*.6f),ShipCommand.TURN_LEFT,ShipCommand.TURN_RIGHT);
        legs.moved((c*pilot.getVelocity().x+s*pilot.getVelocity().y)*dt);
        return facing;
    }

    private float aimStance(CombatEngineAPI engine,ShipAPI pilot,float facing,float tick,float dt,float step,WolfHammerDrive drive){
        if(stanceTarget!=null && !canTrack(engine,pilot,stanceTarget))stanceTarget=null;
        for(int stroke=0;stroke<stances.length;stroke++){
            Stance stance=stances[stroke];
            float start=stroke==0 ? 0f : stances[stroke-1].tick+3f;
            float end=Math.min(windows[stroke][1],stance.tick+.12f/step);
            if((sideRush && stroke==0) || tick<start || tick>=end || stance.reach<=0f)continue;
            if(activeStroke==stroke && struck.containsKey(stanceTarget))continue;
            if(bite!=null && bite.exitFraction<1f)break;
            if(preparingStroke!=stroke){
                ShipAPI previousTarget=stanceTarget;
                preparingStroke=stroke;
                usedEmergencyThrust=false;
                ShipAPI lock=WolfAim.nativeEnemyLock(engine,pilot);
                if(canTrack(engine,pilot,lock))stanceTarget=lock;
                else if(stanceTarget==null){
                    ShipAPI aim=WolfAim.resolve(engine,pilot,0f).target;
                    if(canTrack(engine,pilot,aim))stanceTarget=aim;
                }
                stanceLane=Float.NaN;
                if(previousTarget!=stanceTarget)stanceAxis.set(0f,0f);
            }
            ShipAPI target=stanceTarget;
            if(target==null)return facing;
            Vector2f origin=pilot.getLocation(),center=target.getLocation();
            float radius=Math.max(target.getCollisionRadius(),WolfClawSurface.reach(target));
            if(target.getShield()!=null && target.getShield().isOn())
                radius=Math.max(radius,target.getShield().getRadius()+Vector2f.sub(target.getShield().getLocation(),center,null).length());
            Vector2f gap=Vector2f.sub(center,origin,null);
            float range=gap.length();
            if(range<1f || range>radius+stance.maxReach+225f)return facing;
            // Reacquire the near flank if the target crosses past our attack axis.
            // A normal left/right stance change stays on the original approach.
            if(Vector2f.dot(gap,stanceAxis)<.12f*range && stanceAxis.lengthSquared()>.5f){
                stanceAxis.set(gap.x/range,gap.y/range);
                stanceLane=Float.NaN;
            }
            if(Float.isNaN(stanceLane)){
                // Choose the near surface once per stroke. Rebuilding the radial axis from
                // our own side thrust would continually move the intended striking position.
                if(stanceAxis.lengthSquared()<.5f)stanceAxis.set(gap.x/range,gap.y/range);
                Vector2f outside=new Vector2f(center).translate(-stanceAxis.x*(radius+8f),-stanceAxis.y*(radius+8f));
                float lane=Math.copySign(Math.min(.32f*Math.abs(stance.lateral),.3f*radius),stance.lateral);
                stanceLane=bearingLane(target,outside,center,stanceAxis,lane);
            }
            Vector2f outside=new Vector2f(center).translate(-stanceAxis.x*(radius+8f),-stanceAxis.y*(radius+8f));
            Vector2f surface=laneSurface(target,outside,center,stanceAxis,stanceLane);
            if(surface==null)surface=surface(target,outside,center);
            if(surface==null)return facing;
            // Put the actual striking face just inside the silhouette at its authored beat.
            float inset=sideRush && stroke==1?Math.min(34f,.38f*radius):Math.min(14f,.27f*radius);
            surface=new Vector2f(surface).translate(stanceAxis.x*inset,stanceAxis.y*inset);
            float reach=stance.standoff;
            // Leave part of the signed hammer offset for the feet to cover on each swing.
            // Cancelling the entire offset with yaw puts both feet on the same radial line.
            float sideStep=Math.copySign(Math.min(65f,Math.abs(stance.lateral)*(haftStrike?.35f:.68f)),stance.lateral);
            float offset=(float)(Math.atan2(stance.lateral,reach)-Math.asin(sideStep/Math.hypot(stance.lateral,reach)));
            float cos=(float)Math.cos(offset),sin=(float)Math.sin(offset);
            float ax=stanceAxis.x*cos-stanceAxis.y*sin,ay=stanceAxis.y*cos+stanceAxis.x*sin;
            Vector2f error=Vector2f.sub(surface,origin,null);
            error.translate(-ax*reach-ay*stance.lateral,-ay*reach+ax*stance.lateral);
            float distance=error.length();
            float goal=(float)Math.toDegrees(Math.atan2(ay,ax))+stance.rollIn;
            float remaining=(windows[stroke][0]-tick)*step;
            float toBeat=Math.max(0f,remaining)+.62f*(stance.tick-Math.max(tick,windows[stroke][0]))*step;
            if(drive!=null && !usedEmergencyThrust)
                usedEmergencyThrust=drive.assist(target,error,toBeat,turn(facing,goal));
            float gain=Math.min(4.5f,(float)Math.sqrt(1.4f*(drive==null?pilot.getDeceleration():drive.brakingAcceleration())/Math.max(1f,distance)));
            desiredStanceVelocity.set(target.getVelocity().x+gain*error.x,target.getVelocity().y+gain*error.y);
            float speed=desiredStanceVelocity.length(),max=pilot.getMaxSpeed();
            if(speed>max && speed>0f)desiredStanceVelocity.scale(max/speed);
            // Share the approach over the anticipation, then release into the authored drive.
            // The mirrored handoff already carries the weapon over the torso at full speed.
            if(remaining>0f && (!(twoHanded && !haftStrike && stroke>0) || (sideRush && stroke==1))){
                Vector2f relative=Vector2f.sub(pilot.getVelocity(),target.getVelocity(),null);
                float along=distance>1f?Vector2f.dot(relative,error)/distance:0f;
                float accel=Math.max(1f,.8f*pilot.getAcceleration());
                float path=Math.max(0f,distance-14f);
                float arrival=((float)Math.sqrt(along*along+2f*accel*path)-along)/accel;
                float turning=Math.abs(turn(facing,goal))/Math.max(1f,pilot.getMaxTurnRate());
                float driveAllowance=(stance.tick-windows[stroke][0])*step*.48f;
                float need=Math.max(arrival,turning)-driveAllowance;
                float pace=Math.max(.21f,Math.min(1f,remaining/Math.max(.01f,need)));
                approachRate=1f-(1f-pace)*ease(remaining/.14f);
            }
            return goal;
        }
        // Retain the target's drift during contact and recovery, using the normal flight axes.
        if(stanceTarget!=null && preparingStroke>=0 &&
                Vector2f.sub(stanceTarget.getLocation(),pilot.getLocation(),null).length()
                    <stanceTarget.getCollisionRadius()+stances[preparingStroke].maxReach+200f)
            desiredStanceVelocity.set(stanceTarget.getVelocity());
        return facing;
    }

    private static Vector2f laneSurface(ShipAPI target,Vector2f from,Vector2f to,Vector2f axis,float lane){
        float dx=axis.y*lane,dy=-axis.x*lane;
        return surface(target,new Vector2f(from).translate(dx,dy),new Vector2f(to).translate(dx,dy));
    }

    private static float bearingLane(ShipAPI target,Vector2f outside,Vector2f center,Vector2f axis,float lane){
        // Prefer a continuous patch under the face over catching the tip of an
        // antenna or the edge of a mount. Pick a lane once, before the downswing.
        float best=Float.NEGATIVE_INFINITY,selected=lane;
        for(float offset:new float[]{lane,lane*.5f,0f,lane*1.35f,lane*1.8f,-.65f*lane}){
            Vector2f plate=laneSurface(target,outside,center,axis,offset);
            if(plate==null)continue;
            int support=0;
            for(int depth=3;depth<=9;depth+=6){
                for(int side=-8;side<=8;side+=8){
                    Vector2f p=new Vector2f(plate).translate(depth*axis.x+side*axis.y,depth*axis.y-side*axis.x);
                    if(solid(target,p))support++;
                }
            }
            // A broad patch in a deep recess may look reachable along a single
            // ray while the bow beside it would catch the haft. Prefer the near lip.
            float near=(center.x-plate.x)*axis.x+(center.y-plate.y)*axis.y;
            float score=near+4f*support-.16f*Math.abs(offset-lane);
            if(support<3)score-=65f;
            if(score>best){best=score;selected=offset;}
        }
        return selected;
    }

    static float power(float distance,float speed,boolean head) {
        float full=800f*(distance/(115f+distance))*(speed/(620f+speed));
        return head ? full : full/3f;
    }

    private record Pose(float x,float y,float cos,float sin,float elbowX,float elbowY) {
        Pose bend(float degrees){
            if(degrees==0f)return this;
            double a=Math.toRadians(degrees);
            float c=(float)Math.cos(a),s=(float)Math.sin(a),dx=x-elbowX,dy=y-elbowY;
            return new Pose(elbowX+c*dx-s*dy,elbowY+s*dx+c*dy,c*cos-s*sin,s*cos+c*sin,elbowX,elbowY);
        }
        void point(float px,float py,Vector2f p) { p.set(x+cos*px-sin*py,y+sin*px+cos*py); }
    }

    private Pose pose(ShipAPI pilot,float facing,float[][] frames,int col,float tick,float progress) {
        int i=Math.min((int)tick,frames.length-1);
        float blend=tick-i;
        float[] a=frames[i], b=frames[Math.min(i+1,frames.length-1)];
        float root=lastFacing+turn(lastFacing,facing)*progress-90f;
        double angle=Math.toRadians(root);
        float dx=a[col]+(b[col]-a[col])*blend,dy=a[col+1]+(b[col+1]-a[col+1])*blend;
        float yaw=a[col+2]+turn(a[col+2],b[col+2])*blend;
        if(rig!=null && rig.sample(tick)){
            rig.attachment(col/3,attachmentPose,0);
            dx=attachmentPose[0]; dy=attachmentPose[1]; yaw=attachmentPose[2];
        }
        float ox=lastOrigin.x+(pilot.getLocation().x-lastOrigin.x)*progress;
        float oy=lastOrigin.y+(pilot.getLocation().y-lastOrigin.y)*progress;
        float wx=ox+braceTravel.x+(float)(Math.cos(angle)*dx-Math.sin(angle)*dy);
        float wy=oy+braceTravel.y+(float)(Math.sin(angle)*dx+Math.cos(angle)*dy);
        angle=Math.toRadians(root+yaw);
        int f=forearmColumn;
        double elbowAngle=Math.toRadians(a[f+2]+turn(a[f+2],b[f+2])*blend);
        float ex=a[f]+(b[f]-a[f])*blend+(float)(-6f*Math.cos(elbowAngle)+10.5f*Math.sin(elbowAngle));
        float ey=a[f+1]+(b[f+1]-a[f+1])*blend+(float)(-6f*Math.sin(elbowAngle)-10.5f*Math.cos(elbowAngle));
        double basis=Math.toRadians(root);
        return new Pose(wx,wy,(float)Math.cos(angle),(float)Math.sin(angle),
                ox+braceTravel.x+(float)(Math.cos(basis)*ex-Math.sin(basis)*ey),
                oy+braceTravel.y+(float)(Math.sin(basis)*ex+Math.cos(basis)*ey)).bend(forearmDeflection());
    }
    private static float turn(float a,float b) {return (b-a+540f)%360f-180f;}

    private static float ease(float x) {
        x=Math.max(0f,Math.min(1f,x));
        return x*x*(3f-2f*x);
    }

    private float driveRate(float tick,int stroke) {
        if(sideRush && scrape!=null && scrape.released && tick>=windows[0][1] && tick<windows[1][0])
            return 1f+.85f*ease((tick-windows[0][1])/4f)*ease((windows[1][0]-tick)/7f);
        if(sideRush && stroke==0)return 1f;
        if(stroke<0){
            if(reboundOnContact || windows.length==0 || tick>=windows[0][0])return 1f;
            // Settle into the authored outward windup before driving out of it.
            return 1f-.26f*ease((tick-windows[0][0]+9f)/9f);
        }
        float into=tick-windows[stroke][0], left=windows[stroke][1]-tick;
        if(reboundOnContact || stances==null)
            return 1f+.65f*ease(into/6f)*ease(left/5f);

        float start=stroke==0?.63f:.78f;
        float peak=stroke==0?2.85f:2.32f;
        float finish=stroke+1<windows.length?.78f:1f;
        float beat=stances[stroke].tick;
        float release=Math.max(4f,.91f*(beat-windows[stroke][0]));
        float recovery=Math.max(4f,windows[stroke][1]-beat-2f);
        float driven=start+(peak-start)*ease(into/release);
        return finish+(driven-finish)*ease(left/recovery);
    }

    private float playbackRate() { return rate; }

    private float resistance(float age) {
        if(sideRush && activeStroke==0 && scrape!=null){
            if(scrape.released)return 2.6f;
            float remaining=WolfHammerScrape.DURATION-scrape.age;
            return Math.min(.9f,(windows[0][1]-lastDashTick)*.02f/Math.max(.018f,remaining+.018f));
        }
        if(sideRush && activeStroke==0 && carried && bite!=null){
            // A late catch can finish seating and towing before the release pose.
            float remaining=.43f-dragTime;
            return remaining>.001f?Math.min(.85f,(windows[0][1]-lastDashTick)*.02f/(remaining+.025f)):.85f;
        }
        if(bite!=null){
            float u=ease(age/pressTime);
            float loaded=minimumScale;
            if(!reboundOnContact)
                loaded=bite.contactScale+(minimumScale-bite.contactScale)*ease((age-.048f)/.056f);
            // The moving armor has to give before the head can regain its free swing.
            // Keep some shear speed even under full compression so the blow rolls through the plate.
            if(!reboundOnContact){
                loaded*=1f-.54f*bite.compression;
                // The wielder keeps driving while the armor yields, even on a broad hull.
                loaded+=.095f*ease((age-.075f)/.13f);
                // The head keeps rolling through the deepest part of the dent while the
                // shoulder passes the hand. A shallow graze carries straight through.
                float seated=ease((bite.transferred-.30f)/.50f)*bite.compression;
                loaded*=1f-.50f*seated*(1f-.65f*ease((bite.loadedTime-.082f)/.09f));
            }
            float compressed=entryScale+(loaded-entryScale)*u;
            float freed=reboundOnContact?bite.exitFraction:bite.unloaded;
            float release=ease(freed);
            // Even a glancing exit takes a few frames to transfer the load back into the arm.
            if(!reboundOnContact){
                release*=ease((age-.048f)/.070f);
                release*=1f-.72f*bite.compression*(1f-freed);
            }
            float freeRate=compressed+(1f-compressed)*release;
            if(!reboundOnContact && bite.contactBeat>0f){
                // Once the steel seats, leave time for the chest to overrun the arm.
                // Keep moving under load; resume the swing as the shoulder drives through.
                float seated=ease(bite.peak/Math.max(1f,.50f*bite.depth));
                float hold=1f-ease((age-bite.contactBeat)/.075f);
                freeRate*=1f-.82f*seated*hold;
            }
            // When the specific crushed lip breaks, the stored drive carries the
            // head off it. Intact armor a head-width away still resists normally.
            return freeRate+(1f-freeRate)*bite.brokenClearance;
        }
        if(age>=pressTime+driveTime)return 1f;
        if(age<pressTime){
            float u=age/pressTime;
            float compression=.82f*ease(u/.58f)+.18f*ease(u);
            return entryScale+(minimumScale-entryScale)*compression;
        }
        return minimumScale+(1f-minimumScale)*ease((age-pressTime)/driveTime);
    }

    private void loadContact(Impact hit,Pose entry,float currentScale) {
        bite=armorBite(hit,entry);
        if(sideRush && activeStroke==0 && !carried && bite!=null && canCarry(bite.target)){
            carried=true;
            gripAngle=bite.target.getFacing();
            dragTime=damageTime=0f;
            stanceTarget=bite.target;
        }
        if(sideRush && activeStroke==0 && !carried && bite!=null && scrape==null){
            scrape=new WolfHammerScrape(bite.target,hit.point,dashAxis);
            stanceTarget=bite.target;
        }
        float force=hit.power/(hit.power+110f);
        entryScale=currentScale;
        minimumScale=Math.min(currentScale,hit.head ? .14f+.78f*(1f-force)*(1f-force) : 1f-.61f*force);
        pressTime=bite==null ? .028f+.015f*force :
                Math.max(.015f,Math.min(.050f,bite.depth/(.54f*hit.speed)));
        if(bite!=null && !reboundOnContact && activeStroke==0){
            // Carry the opening stroke into the armor before it loads up. Slip still controls release.
            minimumScale=Math.min(currentScale,.14f+.22f*(1f-force)*(1f-force));
            pressTime=Math.max(.019f,Math.min(.034f,1.1f*bite.depth/hit.speed));
            driveTime=.075f+.025f*force;
        }else if(bite!=null && !reboundOnContact){
            minimumScale=Math.min(currentScale,.095f+.24f*(1f-force)*(1f-force));
            pressTime=Math.max(.009f,Math.min(.024f,.58f*bite.depth/hit.speed));
            driveTime=.085f+.040f*force;
        }else driveTime=pressTime+.034f*force;
        if(bite!=null && !reboundOnContact){
            // Brake within the plate. A fixed time here lets the faster backswing cross a whole limb.
            float crossingTime=bite.depth/hit.speed;
            pressTime=Math.max(.0012f,Math.min(pressTime,.9f*crossingTime));
            Vector2f normal=WolfGrip.rotate(bite.inward.x,bite.inward.y,bite.target.getFacing());
            float incidence=Math.max(0f,Vector2f.dot(normal,hit.velocity)/hit.speed);
            bite.incomingSpeed=hit.speed;
            bite.impactMomentum=hit.power*(185f+235f*ease(hit.speed/4800f))*(.32f+.68f*incidence);
            bite.contactScale=Math.min(minimumScale,Math.max(.012f,currentScale*.75f*crossingTime/.048f));
        }
        impactAge=0f;
    }

    private Bite armorBite(Impact hit, Pose entry) {
        if(!hit.head)return null;
        ShipAPI target=contactTarget;
        var shield=target.getShield();
        if(shield!=null && shield.isOn() && shield.isWithinArc(hit.point) &&
                Vector2f.sub(hit.point,shield.getLocation(),null).length()<=shield.getRadius()+.05f)return null;
        Vector2f axis=new Vector2f(hit.velocity).normalise(null);
        if(sideRush && activeStroke==0 && canCarry(target)){
            Vector2f inward=Vector2f.sub(target.getLocation(),hit.point,null);
            if(inward.lengthSquared()>1f){
                inward.normalise();
                axis.set(.16f*axis.x+.84f*inward.x,.16f*axis.y+.84f*inward.y);
                axis.normalise();
            }
        }
        float localX=entry.cos*axis.x+entry.sin*axis.y, localY=-entry.sin*axis.x+entry.cos*axis.y;
        float lo=Float.POSITIVE_INFINITY,hi=Float.NEGATIVE_INFINITY;
        for(int i=0;i<head.length;i++)if(head[i]){
            float d=x[i]*localX+y[i]*localY;
            lo=Math.min(lo,d);hi=Math.max(hi,d);
        }
        float width=hi-lo+1f;
        float load=(.32f+.68f*ease(hit.distance/180f))*(.48f+.52f*ease(hit.speed/3600f));
        float limit=.75f*width*(sideRush && activeStroke==0 && canCarry(target)?1f:load);
        // A thin rim or exposed fitting can only admit the blade up to its far surface.
        Vector2f p=new Vector2f();
        float available=0f;
        for(int i=1;i<=Math.ceil(limit);i++){
            float d=Math.min(i,limit);
            p.set(hit.point.x+axis.x*d,hit.point.y+axis.y*d);
            float dx=p.x-target.getLocation().x,dy=p.y-target.getLocation().y;
            if(WolfAim.hullGapSquared(target,p,dx*dx+dy*dy,target.getCollisionRadius())>.01f &&
                    WolfClawSurface.at(target,p)==null)break;
            available=d;
        }
        if(available<1f && reboundOnContact)return null;
        entry.point(x[hit.probe],y[hit.probe],p);
        if(sideRush && activeStroke==0)p.set(hit.point);
        Vector2f anchor=WolfGrip.rotate(p.x-target.getLocation().x,p.y-target.getLocation().y,-target.getFacing());
        Vector2f normal=armorNormal(target,hit.point,axis);
        return new Bite(target,hit.probe,anchor,WolfGrip.rotate(axis.x,axis.y,-target.getFacing()),
                WolfGrip.rotate(normal.x,normal.y,-target.getFacing()),width,Math.max(1f,available),limit,localX,localY,hi+.5f,hit.power);
    }

    private static boolean solid(ShipAPI ship,Vector2f p) {
        float dx=p.x-ship.getLocation().x,dy=p.y-ship.getLocation().y;
        return WolfAim.hullGapSquared(ship,p,dx*dx+dy*dy,ship.getCollisionRadius())<=.01f ||
                WolfClawSurface.componentAt(ship,p)!=null;
    }

    private static Vector2f armorNormal(ShipAPI target,Vector2f point,Vector2f incoming) {
        Vector2f sum=new Vector2f(), sample=new Vector2f();
        for(int i=0;i<16;i++){
            double a=i*Math.PI/8.;
            float nx=(float)Math.cos(a),ny=(float)Math.sin(a);
            sample.set(point.x+3f*nx,point.y+3f*ny);
            if(solid(target,sample))sum.translate(nx,ny);
        }
        if(sum.lengthSquared()<.01f || Vector2f.dot(sum,incoming)<=0f)return new Vector2f(incoming);
        return sum.normalise(null);
    }

    private void advanceDrag(CombatEngineAPI engine,Bite b,Pose from,Pose to,float dt){
        ShipAPI target=b.target;
        if(!canTrack(engine,wielder,target) || dragTime>=.43f){
            bite=null;
            return;
        }
        Vector2f head=nextPoints[b.probe],previous=previousPoints[b.probe];
        from.point(x[b.probe],y[b.probe],previous);
        to.point(x[b.probe],y[b.probe],head);
        ShieldAPI shield=target.getShield();
        if(shield!=null && shield.isOn() && shield.isWithinArc(head) &&
                Vector2f.sub(head,shield.getLocation(),null).lengthSquared()<shield.getRadius()*shield.getRadius()){
            bite=null;
            return;
        }
        Vector2f axis=WolfGrip.rotate(b.axis.x,b.axis.y,target.getFacing());
        Vector2f socket=WolfGrip.rotate(b.anchor.x,b.anchor.y,target.getFacing());
        float rx=head.x-target.getLocation().x-socket.x,ry=head.y-target.getLocation().y-socket.y;
        if(Math.hypot(rx,ry)>Math.max(68f,b.width*1.5f)){bite=null;return;}
        dragTime+=dt;
        float depth=b.depth*ease(dragTime/.080f);
        // A damped socket holds the struck plate on the face while the engines tow.
        // Limit the wrist's contribution so a closing rotation cannot sling the target sideways.
        float yawError=turn(target.getFacing(),gripAngle);
        float desiredSpin=Math.max(-65f,Math.min(65f,8f*yawError));
        target.setAngularVelocity(target.getAngularVelocity()+(desiredSpin-target.getAngularVelocity())*-(float)Math.expm1(-dt/.044f));
        float omega=(float)Math.toRadians(target.getAngularVelocity());
        Vector2f tow=wielder.getVelocity();
        float wx=(head.x-previous.x)/dt-tow.x,wy=(head.y-previous.y)/dt-tow.y;
        float wristGain=Math.min(1f,310f/Math.max(1f,(float)Math.hypot(wx,wy)));
        float cx=rx-axis.x*depth,cy=ry-axis.y*depth;
        float spring=Math.min(39f,610f/Math.max(1f,(float)Math.hypot(cx,cy)));
        float vx=tow.x+wristGain*wx+omega*socket.y+spring*cx;
        float vy=tow.y+wristGain*wy-omega*socket.x+spring*cy;
        Vector2f velocity=target.getVelocity();
        float ax=vx-velocity.x,ay=vy-velocity.y;
        float gain=Math.min(-(float)Math.expm1(-dt/.019f),10500f*dt/Math.max(1f,(float)Math.hypot(ax,ay)));
        velocity.translate(ax*gain,ay*gain);
        b.buried=Math.min(b.depth,Math.max(0f,rx*axis.x+ry*axis.y));
        b.peak=Math.max(b.peak,b.buried);
        if(b.buried>1f && solid(target,head)){
            damageTime+=dt;
            if(damageTime>=.08f){
                damageTime-=.08f;
                engine.applyDamage(target,head,Math.max(20f,Math.min(58f,.18f*b.power)),DamageType.KINETIC,0f,true,false,wielder);
            }
        }
    }

    private void grind(CombatEngineAPI engine,Pose from,Pose to,float dt) {
        Bite b=bite;
        if(b==null || dt<=0f)return;
        if(sideRush && activeStroke==0 && carried){
            advanceDrag(engine,b,from,to,dt);
            return;
        }
        if(sideRush && activeStroke==0 && scrape!=null){
            Vector2f p=nextPoints[b.probe];
            boolean movedProbe=false;
            if(scrape.probe<0)scrape.probe=b.probe;
            to.point(x[scrape.probe],y[scrape.probe],p);
            boolean onPlate=scrape.inside(p);
            if(!onPlate){
                // Keep the strike alive as the load rolls from the leading tooth
                // onto the belly. A change of tooth contributes zero travel.
                float near=Float.POSITIVE_INFINITY;
                int nextProbe=scrape.probe;
                Vector2f candidate=new Vector2f();
                for(int i=0;i<face.length;i++)if(face[i]){
                    float dx=x[i]-x[scrape.probe],dy=y[i]-y[scrape.probe];
                    float d=dx*dx+dy*dy;
                    if(d>=near)continue;
                    to.point(x[i],y[i],candidate);
                    if(scrape.inside(candidate)){
                        near=d;p.set(candidate);onPlate=true;nextProbe=i;
                    }
                }
                if(onPlate){
                    scrape.probe=nextProbe;
                    movedProbe=true;
                }
            }
            scrape.advance(engine,wielder,p,onPlate,movedProbe,dt);
            b.buried=Math.min(b.depth,Math.max(0f,scrape.gap));
            if(scrape.released)bite=null;
            return;
        }
        // Only restore swing speed when the contact actually unloads. Keep accelerating
        // over several frames even if a thin section of armor suddenly gives way.
        if(!reboundOnContact){
            float recovery=driveTime+.052f*b.transferred;
            b.unloaded=Math.min(b.exitFraction,b.unloaded+dt/recovery);
        }
        if(reboundOnContact && b.exitFraction>=1f)return;
        ShipAPI target=b.target;
        Vector2f p=nextPoints[b.probe], prev=previousPoints[b.probe];
        to.point(x[b.probe],y[b.probe],p);
        from.point(x[b.probe],y[b.probe],prev);
        float entered=b.depthOf(p);
        b.compression=ease((entered/b.depth-.48f)/.64f);
        // The face of a mace loads a patch of armor. Resolve the reaction at the moving
        // center of that patch, including when the first tooth is already outside the hull.
        float cx=0f,cy=0f,previousX=0f,previousY=0f;
        float minFace=Float.POSITIVE_INFINITY,maxFace=Float.NEGATIVE_INFINITY;
        int count=0;
        boolean toothInside=false;
        if(target.isAlive() && !target.isExpired() && !target.isPhased()){
            if(solid(target,p)){
                toothInside=true;minFace=maxFace=x[b.probe]*b.normalX+y[b.probe]*b.normalY;
                cx=p.x;cy=p.y;previousX=prev.x;previousY=prev.y;count++;
            }
            for(int i=0;i<head.length && (!reboundOnContact || (count==0 && b.peak>0f));i+=4){
                if(!head[i] || i==b.probe)continue;
                Vector2f point=nextPoints[i];
                to.point(x[i],y[i],point);
                if(!solid(target,point))continue;
                float along=x[i]*b.normalX+y[i]*b.normalY;
                minFace=Math.min(minFace,along);maxFace=Math.max(maxFace,along);
                Vector2f prior=previousPoints[i];
                from.point(x[i],y[i],prior);
                cx+=point.x;cy+=point.y;previousX+=prior.x;previousY+=prior.y;count++;
            }
        }
        b.touchingProbes=count;
        boolean touching=count>0;
        if(touching){
            p.set(cx/count,cy/count);
            prev.set(previousX/count,previousY/count);
        }
        if(!touching){
            b.brokenClearance*=Math.exp(-dt/.022f);
            // Exact hull/alpha intersections can lie between probes on the first substep.
            if(b.peak==0f && impactAge<.025f)return;
            b.exitFraction=Math.min(1f,b.exitFraction+dt/.033f);
            if(reboundOnContact)b.buried=b.peak*(1f-ease(b.exitFraction));
            else b.buried=Math.max(0f,b.buried-dt*b.depth/.033f);
            return;
        }
        Vector2f normal=WolfGrip.rotate(b.inward.x,b.inward.y,target.getFacing());
        float rx=p.x-target.getLocation().x,ry=p.y-target.getLocation().y;
        float omega=(float)Math.toRadians(target.getAngularVelocity());
        float vx=(p.x-prev.x)/dt-target.getVelocity().x+omega*ry;
        float vy=(p.y-prev.y)/dt-target.getVelocity().y-omega*rx;
        float normalSpeed=vx*normal.x+vy*normal.y, tangent=-vx*normal.y+vy*normal.x;
        if(!reboundOnContact){
            float span=maxFace-minFace+1f;
            float depth=Math.min(b.limit,Math.max(span,toothInside?entered:0f));
            b.depth=Math.max(b.depth,Math.min(b.limit,span));
            b.buried+=(Math.min(b.depth,depth)-b.buried)*(1f-(float)Math.exp(-dt/.019f));
            b.peak=Math.max(b.peak,b.buried);
            b.compression=ease(b.buried/Math.max(1f,b.depth));
            float exposed=Math.max(0f,1f-b.buried/Math.max(1f,b.peak));
            b.exitFraction=exposed*(1f-.72f*ease((count-1f)/4f));
            bearOnArmor(engine,b,p,normal,normalSpeed,tangent,dt);
            return;
        }
        if(!b.bottomed){
            float press=ease(impactAge/Math.max(.032f,pressTime));
            b.peak=Math.max(b.peak,Math.min(b.depth*press,entered));
            b.bottomed=b.peak>=.98f*b.depth || (normalSpeed<=0f && b.peak>0f);
        }
        if(b.bottomed){
            // Rotation carries the armor away from the leading tooth; tangential slip abrades the remaining lip.
            float speed=(float)Math.hypot(vx,vy);
            float opening=speed>1f?Math.max(0f,omega*(rx*vy-ry*vx)/speed):0f;
            b.rotationSlip+=opening*dt;
            b.slipped+=dt*(opening+.45f*Math.abs(tangent)+Math.max(0f,-normalSpeed));
            b.exitFraction=Math.max(b.exitFraction,Math.min(1f,b.slipped/(.65f*b.width+.8f*b.peak)));
        }
        b.buried=b.peak*(1f-ease(b.exitFraction));
        float load=b.buried/b.depth;
        if(load<=0f || target.isStation() || target.isStationModule())return;
        float pressure=Math.max(0f,normalSpeed);
        float fx=pressure*normal.x-.62f*tangent*normal.y, fy=pressure*normal.y+.62f*tangent*normal.x;
        float magnitude=(float)Math.hypot(fx,fy);
        if(magnitude<1f)return;
        float accel=load*5400f*b.power/Math.max(1f,target.getMass())*magnitude/(250f+magnitude);
        float ax=accel*fx/magnitude,ay=accel*fy/magnitude;
        float radius=Math.max(10f,target.getCollisionRadius());
        float torque=(float)Math.toDegrees(2f*(rx*ay-ry*ax)/(radius*radius));
        float delta=(float)(2300f*Math.tanh(torque/2300f))*dt;
        b.angularImpulse+=delta;
        target.setAngularVelocity(target.getAngularVelocity()+delta);
        target.getVelocity().translate(ax*dt,ay*dt);
    }

    private static float deliveredMomentum(float seat){
        // First compression takes up the strike, then the material gives under
        // the loaded face. Both impulses draw from the same stored momentum.
        return .49f*ease(seat/.40f)+.18f*ease(seat)+.33f*ease((seat-.52f)/.48f);
    }

    private void bearOnArmor(CombatEngineAPI engine,Bite b,Vector2f point,Vector2f normal,float closing,float tangent,float dt){
        if(sideRush && activeStroke==1)return;
        if(b.buried<.4f)return;
        ShipAPI ship=b.target;
        float load=ease(b.buried/Math.max(2f,b.depth));
        // A blocked head still transmits force. Use the rejected part of its travel
        // as well as its measured motion, even at the slowest part of the blow.
        float effort=load*(75f+170f*ease(b.loadedTime/.085f));
        float pressure=Math.max(0f,closing)+Math.min(900f,b.rejectedSpeed)+effort;
        // A broadside blow releases stored swing momentum as the face sinks into the plate.
        // Only newly crushed material gets that impulse. Sliding still transfers a smaller load.
        float depthFraction=ease(b.buried/Math.max(1f,b.limit));
        float crush=Math.max(0f,depthFraction-b.transferred);
        b.transferred+=crush;
        float fx=pressure*normal.x-.32f*tangent*normal.y,fy=pressure*normal.y+.32f*tangent*normal.x;
        float force=(float)Math.hypot(fx,fy);
        float coverage=.40f+.60f*ease((b.touchingProbes-1f)/5f);
        float drag=dt*1050f*b.power*load*coverage/(105f+force);
        float ix=drag*fx,iy=drag*fy;
        // Resolve the momentum lost while the hammer's face seats, including shallow
        // plates that give sideways before the teeth reach their design penetration.
        float contactArea=.20f+.80f*ease(b.touchingProbes/4f);
        float seatedDepth=ease(b.buried/Math.max(2f,.23f*b.width));
        float along=Vector2f.dot(b.axis,b.inward)*closing+
                (b.inward.x*b.axis.y-b.inward.y*b.axis.x)*tangent;
        float stopped=Math.max(0f,1f-Math.max(0f,along)/b.incomingSpeed);
        float before=b.seat;
        b.seat=Math.min(1f,b.seat+dt/.050f*contactArea*(.34f+.66f*seatedDepth)*stopped);
        float transfer=ease(b.seat)-ease(before);
        if(transfer>0f || crush>0f){
            Vector2f entry=WolfGrip.rotate(b.axis.x,b.axis.y,ship.getFacing());
            float delivered=deliveredMomentum(b.seat)-deliveredMomentum(before);
            float closingImpulse=b.impactMomentum*(1.10f+.23f*contactArea)*delivered+38f*b.power*crush;
            // The plate takes the first impulse into its face. As the hand drives
            // through, momentum follows the entry direction and the off-center hit turns the hull.
            float normalShare=.40f*(1f-ease(b.seat));
            ix+=(entry.x+(normal.x-entry.x)*normalShare)*closingImpulse;
            iy+=(entry.y+(normal.y-entry.y)*normalShare)*closingImpulse;
            shoulderSpeed+=b.winding*(transfer*215f+crush*55f);
        }
        float impulse=(float)Math.hypot(ix,iy);
        if(impulse>.0001f){
            float nx=ix/impulse,ny=iy/impulse;
            float targetMass=Math.max(1f,ship.getMass());
            float pilotMass=Math.max(1f,wielder.getMass());
            if(!ship.isStation() && !ship.isStationModule()){
                if(b.pressure==null)b.pressure=new WolfImpactResponse.HammerPressure(ship);
                float rx=point.x-ship.getLocation().x,ry=point.y-ship.getLocation().y;
                // An arm outside the central hull adds both lever arm and rotational inertia.
                float radius=Math.max(Math.max(10f,ship.getCollisionRadius()),.85f*(float)Math.hypot(rx,ry));
                // Light sections give first. Spread the reaction over the same compression
                // interval even on very small targets, without a frame-rate-dependent cap.
                float dv=impulse/Math.max(350f,targetMass);
                float angular=(float)Math.toDegrees(2.35f*dv*(rx*ny-ry*nx)/(radius*radius));
                float maxSpin=dt*2400f+transfer*180f+crush*65f;
                b.pressure.impulse(nx*dv,ny*dv,Math.max(-maxSpin,Math.min(maxSpin,angular)));
            }
            if(b.reaction==null)b.reaction=new WolfImpactResponse.HammerPressure(wielder);
            float maxRecoil=dt*135f+transfer*24f+crush*9f;
            float recoil=maxRecoil*(float)Math.tanh(.24f*impulse/(pilotMass*maxRecoil));
            b.reaction.impulse(-nx*recoil,-ny*recoil,0f);
            shoulderLoad=b.winding*load*coverage*(10f+9f*targetMass/(pilotMass+targetMass));
        }
        b.loadedTime+=dt;
        if(!b.spalled && b.plate==null && b.power>110f && b.seat>=.08f && b.buried>=1f){
            b.plate=WolfArmorWear.seat(engine,ship,point,normal,b.width,Math.max(b.buried,.42f*b.depth));
            if(b.plate!=null)b.plateContactStart=b.loadedTime;
        }
        if(b.plate!=null)b.plate.bear(point,Math.max(depthFraction,ease(b.seat)),b.seat-before);
        // The far edge of a broad plate folds a little later than the struck
        // edge. Momentum already transfers while the crease crosses the patch.
        float foldTime=.052f+.033f*Math.min(1f,b.width/35f);
        float timeOnPlate=b.loadedTime-b.plateContactStart;
        if(!b.spalled && b.power>110f && b.seat>=.65f && timeOnPlate>=foldTime && b.buried>=1.5f){
            Vector2f crease=b.plate==null?point:b.plate.crack();
            if(crease==null)b.plate=null;
            else{
                b.spalled=true;
                b.fracture.set(WolfGrip.rotate(crease.x-ship.getLocation().x,crease.y-ship.getLocation().y,-ship.getFacing()));
                WolfImpactResponse.crushArmor(engine,ship,crease,normal,b.power,b.plate!=null);
                b.lastMark.set(b.fracture);
            }
        }
        if(b.spalled){
            b.brokenAge+=dt;
            Vector2f local=WolfGrip.rotate(point.x-ship.getLocation().x,point.y-ship.getLocation().y,-ship.getFacing());
            float travel=(float)Math.hypot(local.x-b.fracture.x,local.y-b.fracture.y)/b.width;
            float open=.73f*ease((b.brokenAge-.034f)/.090f)*(1f-ease((travel-.28f)/.63f));
            b.brokenClearance+=(open-b.brokenClearance)*(1f-(float)Math.exp(-dt/.022f));
        }
        b.gritAge+=dt;
        b.grit+=load*(35f+Math.min(550f,force))*dt;
        if(b.grit>=4f && b.gritAge>=.025f){
            b.grit=0f;b.gritAge=0f;b.materialPulses++;
            WolfImpactResponse.scrapeArmor(engine,ship,point,normal,tangent,load);
            if(b.spalled){
                Vector2f local=WolfGrip.rotate(point.x-ship.getLocation().x,point.y-ship.getLocation().y,-ship.getFacing());
                if(Vector2f.sub(local,b.lastMark,null).lengthSquared()>.13f*b.width*b.width){
                    WolfArmorWear.rub(engine,ship,point,normal,load);
                    b.lastMark.set(local);
                }
            }
        }
    }

    boolean layerHeadBehindHull(){return !reboundOnContact && headUnderArmor();}
    float contactLoad(){
        return bite!=null && !reboundOnContact?ease(bite.buried/Math.max(1f,bite.depth)):0f;
    }
    float exposureAge(){return bite!=null && !reboundOnContact?impactAge:Float.POSITIVE_INFINITY;}

    float embeddedDepth(){return headUnderArmor()?bite.buried:0f;}

    void headPlane(float[] world,int col,boolean buried,java.nio.DoubleBuffer plane) {
        double yaw=Math.toRadians(world[col+2]),c=Math.cos(yaw),s=Math.sin(yaw);
        double nx=c*bite.normalX-s*bite.normalY, ny=s*bite.normalX+c*bite.normalY;
        double offset=world[col]*nx+world[col+1]*ny+bite.leading-embeddedDepth();
        int sign=buried?1:-1;
        plane.clear();
        plane.put(sign*nx).put(sign*ny).put(0.).put(-sign*offset).flip();
    }

    private void beginRebound(Impact hit,float tick,ShipAPI pilot,float facing,float[][] frames,int col,float progress) {
        float impulse=hit.power/(hit.power+110f);
        holdTime=(hit.head?.042f:.023f)*impulse;
        pullTime=(hit.head?.135f:.078f)*impulse;
        releaseTime=(hit.head?.32f:.19f)*impulse;
        float remaining=(hit.head?48f:18f)*impulse;
        // Measure the struck point back along this rig's arc at the current ship transform.
        // Near a reversal the contact velocity is a poor estimate of the preceding travel.
        Vector2f point=new Vector2f(), prior=new Vector2f();
        pose(pilot,facing,frames,col,tick,progress).point(x[hit.probe],y[hit.probe],point);
        float start=windows[activeStroke][0], cursor=tick;
        while(cursor>start && remaining>0f){
            float earlier=Math.max(start,cursor-.25f);
            pose(pilot,facing,frames,col,earlier,progress).point(x[hit.probe],y[hit.probe],prior);
            float length=(float)Math.hypot(point.x-prior.x,point.y-prior.y);
            if(length>remaining){
                cursor-=(cursor-earlier)*remaining/length;
                break;
            }
            remaining-=length;
            cursor=earlier;
            point.set(prior);
        }
        pullTicks=tick-cursor;
        contactTick=tick;
        reboundAge=0f;
        rate=0f;
    }

    private float recoilTick(float step) {
        if(reboundAge<=holdTime){rate=0f;return contactTick;}
        float u=Math.min(1f,(reboundAge-holdTime)/pullTime);
        // Quintic interpolation turns the whole loaded arm around along its incoming arc.
        rate=-pullTicks*step*30f*u*u*(1f-u)*(1f-u)/pullTime;
        return contactTick-pullTicks*u*u*u*(10f+u*(-15f+6f*u));
    }

    // The mirrored finisher changes grip when the preceding return stroke is complete.
    boolean atMirrorHandoff(int frame) { return frame >= windows[windows.length-2][1]; }

    float advanceClock(CombatEngineAPI engine,ShipAPI pilot,float facing,float[][] frames,int shaft,
                       float time,float elapsed,float step) {
        if(elapsed<=0f)return time;
        int last=frames.length-1;
        if(sideRush && stanceTarget!=null && time>=windows[0][1]*step && time<windows[1][0]*step
                && !returnClear && returnWait<1.45f){
            if(time>=(windows[1][0]-2)*step)returnWait+=elapsed;
            last=Math.min(last,windows[1][0]-1);
        }
        if(sideRush && time<windows[0][0]*step && !launchClear){
            setupTime+=elapsed;
            if(setupTime>4f || (hadDashTarget && stanceTarget==null)){
                WolfHammerDrive drive=(WolfHammerDrive)pilot.getCustomData().get(WolfHammerDrive.KEY);
                if(drive!=null)drive.abortSide=true;
                return time;
            }
            last=Math.min(last,distantSetup && time<step?0:windows[0][0]-1);
        }
        braceTravel.set(0f,0f);
        float tick=Math.min(last,time/step);
        for(float spent=0f;spent<elapsed && tick<last;) {
            float pullEnd=holdTime+pullTime;
            if(reboundAge<pullEnd){
                float end=reboundAge<holdTime?holdTime:pullEnd;
                float dt=Math.min(elapsed-spent,end-reboundAge);
                reboundAge=Math.min(end,reboundAge+dt);
                tick=recoilTick(step);
                spent+=dt;
                continue;
            }
            int stroke=-1;
            float boundary=last;
            for(int w=0;w<windows.length;w++){
                if(tick<windows[w][0]){boundary=windows[w][0];break;}
                if(tick<windows[w][1]){stroke=w;boundary=windows[w][1];break;}
            }
            if(sideRush && stroke<0 && !stillTouching.isEmpty()){
                Pose free=pose(pilot,facing,frames,shaft*3,tick,spent/elapsed);
                stillTouching.removeIf(target->{
                    for(int i=0;i<x.length;i++)if(face[i]){
                        Vector2f p=nextPoints[i];free.point(x[i],y[i],p);
                        if(solid(target,p))return false;
                        ShieldAPI sh=target.getShield();
                        if(sh!=null && sh.isOn() && sh.isWithinArc(p) &&
                                Vector2f.sub(sh.getLocation(),p,null).lengthSquared()<sh.getRadius()*sh.getRadius())return false;
                    }
                    return true;
                });
            }
            if(stroke!=activeStroke){
                stillTouching.addAll(struck.keySet());
                struck.clear(); Arrays.fill(distance,0f);
                activeStroke=stroke; bite=null; contactTick=-1f;
            }
            float dt=elapsed-spent;
            if(stroke>=0){
                dt=Math.min(dt,SUBSTEP);
                if(bite!=null && !reboundOnContact && impactAge<pressTime)
                    dt=Math.min(dt,.5f*pressTime);
                boundary=Math.min(boundary,(float)Math.floor(tick)+1f);
            }else if(stances!=null && windows.length>0){
                // The drive angle is piecewise linear, including anticipation and recovery.
                float windup=windows[0][0]-14f;
                boundary=Math.min(boundary,tick<windup?windup:(float)Math.floor(tick)+1f);
            }
            boolean retracing=tick<contactTick;
            if(retracing)boundary=Math.min(boundary,contactTick);
            lastDashTick=tick;
            float scale=resistance(impactAge+.5f*dt);
            if(reboundAge<pullEnd+releaseTime)
                scale*=ease((reboundAge-pullEnd+.5f*dt)/releaseTime);
            rate=driveRate(tick,stroke)*scale;
            if(((sideRush && tick<windows[0][0]) || (preparingStroke>=0 && tick<windows[preparingStroke][0])) && bite==null)
                rate*=approachRate;
            float span=(boundary-tick)*step;
            float next;
            if(rate>0f && dt*rate>=span){dt=span/rate;next=boundary;}
            else next=tick+dt*rate/step;
            Impact hit=null;
            if(stroke>=0 && next>tick && !retracing){
                Pose from=pose(pilot,facing,frames,shaft*3,tick,spent/elapsed);
                SwingInertia priorInertia=inertia;
                inertia=advanceInertia(priorInertia,frames,shaft,tick,next,dt);
                Pose to=pose(pilot,facing,frames,shaft*3,next,(spent+dt)/elapsed);
                BraceStep brace=braceAgainstArmor(to,dt);
                to=brace.pose;
                hit=sweep(engine,pilot,from,to,dt,Math.max(0f,elapsed-spent-dt));
                float fraction=hit==null ? 1f : hit.fraction;
                for(int i=0;i<x.length;i++)distance[i]+=lengths[i]*fraction;
                if(hit!=null){
                    next=tick+(next-tick)*fraction;
                    dt*=fraction;
                    inertia=advanceInertia(priorInertia,frames,shaft,tick,next,dt);
                    Pose entry=pose(pilot,facing,frames,shaft*3,next,(spent+dt)/elapsed);
                    brace=braceAgainstArmor(entry,dt);
                    acceptBrace(brace,dt);
                    entry=brace.pose;
                    grind(engine,from,entry,dt);
                    loadContact(hit,entry,scale);
                    settleShoulder(dt);
                    if(!reboundOnContact && bite!=null){
                        float winding=from.cos*to.sin-from.sin*to.cos;
                        float load=hit.power/(hit.power+160f);
                        float weight=contactTarget.getMass()/Math.max(1f,contactTarget.getMass()+pilot.getMass());
                        // Keep the head on the near side of the hull. The local
                        // face normal drives the material response, not the feet.
                        Vector2f toward=Vector2f.sub(contactTarget.getLocation(),pilot.getLocation(),null);
                        if(toward.lengthSquared()<1f)toward.set(hit.velocity);
                        toward.normalise();
                        bite.profile=new ArmorProfile(contactTarget,toward,.35f*bite.width,x,y,face);
                        bite.entryOverlap=bite.profile.excess(entry,toward);
                        float mass=contactTarget.getMass();
                        bite.contactBeat=.055f+.100f*mass/(mass+1300f);
                        bite.winding=Math.signum(winding);
                        shoulderSpeed+=bite.winding*(145f+130f*weight)*load;
                    }
                    if(reboundOnContact){
                        // The stop delivers the impulse; once the head retraces its arc it drives through.
                        minimumScale=Math.max(.72f,minimumScale);
                        beginRebound(hit,next,pilot,facing,frames,shaft*3,(spent+dt)/elapsed);
                    }
                    // A glancing haft can arrive first. The same swing still carries
                    // a head strike, with only the remaining damage budget payable.
                    Impact prior=struck.put(contactTarget,hit);
                    if(stanceTarget==null && canTrack(engine,pilot,contactTarget))stanceTarget=contactTarget;
                    float damage=hit.power-(prior==null?0f:prior.power);
                    boolean stoppingHit=sideRush && stroke==1 && hit.head && bite!=null;
                    if(stoppingHit)damage=1.85f*Math.max(damage,95f);
                    if(damage>0f){
                        WolfImpactResponse.hammerHit(engine,pilot,contactTarget,hit.point,hit.velocity,damage,bite!=null,bite!=null && !reboundOnContact,hit.head,haftStrike);
                        if(stoppingHit){
                            // The plate arrests the target's translational momentum on this blow.
                            if(!contactTarget.isStation() && !contactTarget.isStationModule()){
                                contactTarget.getVelocity().scale(.19f);
                                contactTarget.setAngularVelocity(.45f*contactTarget.getAngularVelocity());
                            }
                            float eject=(float)Math.toDegrees(Math.atan2(-hit.velocity.y,-hit.velocity.x));
                            for(int fan=-1;fan<=1;fan++){
                                float direction=eject+fan*44f;
                                WolfGripEffects.metalBurst(engine,hit.point,contactTarget.getVelocity(),direction,7);
                                Vector2f jet=WolfGrip.rotate(92f-18f*Math.abs(fan),0f,direction);
                                engine.addNebulaSmokeParticle(hit.point,Vector2f.add(jet,contactTarget.getVelocity(),jet),
                                        18f,1.7f,.13f,.40f,.46f,new java.awt.Color(131,120,111,116));
                            }
                        }
                        if(palmColumn>=0){
                            Pose hand=pose(pilot,facing,frames,palmColumn,next,(spent+dt)/elapsed);
                            WolfMeleeContact.flash(engine,new Vector2f(hand.x,hand.y),pilot.getVelocity(),damage/(damage+90f),.72f);
                        }
                    }
                }else{
                    acceptBrace(brace,dt);
                    grind(engine,from,to,dt);
                }
            }else inertia=advanceInertia(inertia,frames,shaft,tick,next,dt);
            if(stroke<0 && (elbowYield!=0f || elbowSpeed!=0f)){
                Elbow elbow=releasedElbow(dt);
                elbowYield=elbow.angle;elbowSpeed=elbow.speed;
                if(next>=last || (Math.abs(elbowYield)<.002f && Math.abs(elbowSpeed)<.04f))
                    elbowYield=elbowSpeed=0f;
            }
            tick=next; spent+=dt;
            if(hit==null){
                settleShoulder(dt);
                if(!retracing)impactAge+=dt;
                reboundAge+=dt;
            }
        }
        // braceTravel limits the weapon sweep against armor within this physics frame.
        lastOrigin.set(pilot.getLocation()); lastFacing=facing;
        return tick*step;
    }

    private Impact sweep(CombatEngineAPI engine,ShipAPI pilot,Pose from,Pose to,float dt,float remaining) {
        Vector2f[] a=previousPoints, b=nextPoints;
        for(int i=0;i<x.length;i++){
            from.point(x[i],y[i],a[i]); to.point(x[i],y[i],b[i]);
            lengths[i]=(float)Math.hypot(b[i].x-a[i].x,b[i].y-a[i].y);
        }
        Impact first=null;
        for(ShipAPI target:engine.getShips()) {
            if(target==pilot || target.getOwner()==pilot.getOwner() || !target.isAlive() ||
                    target.isPhased() || target.isExpired())continue;
            Impact prior=struck.get(target);
            if(prior!=null && (reboundOnContact || prior.head))continue;
            Vector2f v=target.getVelocity(), origin=target.getLocation();
            float radius=Math.max(target.getCollisionRadius(),WolfClawSurface.reach(target));
            if(target.getShield()!=null && target.getShield().isOn())
                radius=Math.max(radius,target.getShield().getRadius()+Vector2f.sub(target.getShield().getLocation(),origin,null).length());
            float reach=radius+102f+(float)Math.hypot(to.x-from.x,to.y-from.y)+v.length()*(remaining+dt);
            if(Math.hypot(to.x-origin.x,to.y-origin.y)>reach){stillTouching.remove(target);continue;}
            boolean needsSeparation=stillTouching.contains(target), touching=false;
            Impact best=null;
            for(int i=0;i<x.length;i++){
                if(sideRush && activeStroke==0 && (carried || scrape!=null || !face[i]))continue;
                if(sideRush && activeStroke==1 && !face[i])continue;
                if(head[i] ? !face[i] : prior!=null)continue;
                Vector2f p=new Vector2f(a[i]).translate(v.x*(remaining+dt),v.y*(remaining+dt));
                Vector2f q=new Vector2f(b[i]).translate(v.x*remaining,v.y*remaining);
                float dx=q.x-p.x,dy=q.y-p.y, len2=dx*dx+dy*dy;
                if(len2<.000001f || Math.hypot(q.x-origin.x,q.y-origin.y)>radius+Math.sqrt(len2)+1f)continue;
                Vector2f hit;
                if(sideRush && activeStroke==0 && target.getExactBounds()!=null){
                    // The tow socket and the groove both need a plate, not a projecting gun barrel.
                    hit=WolfAim.hullGapSquared(target,p,Vector2f.sub(p,origin,null).lengthSquared(),radius)<.000001f
                            ?p:WolfClawSurface.hullOrShield(target,p,q);
                }else hit=surface(target,p,q);
                if(hit==null)continue;
                touching=true;
                if(needsSeparation)break;
                float fraction=Math.max(0f,Math.min(1f,((hit.x-p.x)*dx+(hit.y-p.y)*dy)/len2));
                if(best!=null && (fraction>best.fraction+.0001f ||
                        fraction>=best.fraction-.0001f && (best.head || !head[i])))continue;
                float angular=(float)Math.toRadians(target.getAngularVelocity());
                Vector2f relative=new Vector2f(dx/dt+angular*(hit.y-origin.y),dy/dt-angular*(hit.x-origin.x));
                float speed=relative.length(), arc=distance[i]+lengths[i]*fraction;
                // A large target may already brush the handle as the hands finish
                // setting it. Reserve the strike for the driven portion of the swing.
                if(haftStrike && (arc<4f || relative.x*to.sin-relative.y*to.cos < .7f*speed))continue;
                float strength=power(arc,speed,head[i]);
                if(strength>.01f)best=new Impact(head[i],hit,relative,fraction,arc,speed,strength,i);
            }
            if(needsSeparation && !touching)stillTouching.remove(target);
            if(best!=null && (first==null || best.fraction<first.fraction)){
                first=best; contactTarget=target;
            }
        }
        return first;
    }

    private static Vector2f surface(ShipAPI target,Vector2f start,Vector2f end) {
        Vector2f center=target.getLocation();
        float dx=start.x-center.x,dy=start.y-center.y;
        if(WolfAim.hullGapSquared(target,start,dx*dx+dy*dy,target.getCollisionRadius())<=.000001f)return start;
        Vector2f hull=WolfClawSurface.hullOrShield(target,start,end);
        var part=WolfClawSurface.first(target,start,hull==null?end:hull);
        return part==null?hull:part.point();
    }
}

