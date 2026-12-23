package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import org.json.*;
import org.lwjgl.util.vector.Vector2f;

/** Moves the same FK rig that supplies the muzzle and claw sockets. */
final class WolfRushDrive {
    private final ShipAPI ship;
    private final CombatEngineAPI engine;
    private final float step, reach, retreatDistance, overload, shotDamage, tearDamage;
    private final int dash, touch, grab, tear, retreat, retreatEnd;
    private final int[] shots;
    private final boolean pounce;
    private final float[][][] sockets;
    private final Vector2f tearPoint;
    private static final float PIN_TOLERANCE = .05f;
    private static final float RIM_TOLERANCE = .6f;
    private final String weaponId;
    private final Vector2f goal = new Vector2f(), axis = new Vector2f();
    private final Vector2f contactOffset = new Vector2f();
    final float[] elbowAim = new float[2];
    private ShipAPI target;
    private WeaponAPI gun;
    private int nextShot;
    private boolean docked, latched, shieldGrip, released, missedDock;
    private float steeringHeading;
    private float previous, distance,relativeFacing;

    ShipAPI contactTarget(){return target;}
    boolean toreShield;
    float shieldHoldTime(){return grab*.001f;}
    void finishShield(boolean success){toreShield=released=success;docked=latched=false;}
    boolean connected() { return released; }
    boolean missedDock() { return missedDock; }
    boolean holdsTearPoint() { return pounce && docked && !released; }

    float facing(float ms,float fallback) {
        if (docked && !released && valid(target)) return target.getFacing()+relativeFacing;
        if (!pounce || previous>=touch) return fallback;
        if (previous<dash) {
            Vector2f aim=valid(target)?target.getLocation():goal;
            float dx=aim.x-ship.getLocation().x, dy=aim.y-ship.getLocation().y;
            float desired=dx*dx+dy*dy>.01f?(float)Math.toDegrees(Math.atan2(dy,dx)):steeringHeading;
            float now=Math.min(ms,dash);
            float error=(desired-steeringHeading+900f)%360f-180f;
            float before=progress(previous,0,dash-180), after=progress(now,0,dash-180);
            float fraction=before<1?(after-before)/(1-before):1;
            float maxStep=.50f*(now-previous);
            steeringHeading=(steeringHeading+Math.max(-maxStep,Math.min(maxStep,error*fraction))+360f)%360f;
            axis.set(WolfGrip.rotate(1,0,steeringHeading));
        }
        ship.setFacing(steeringHeading);
        ship.setAngularVelocity(0f);
        return steeringHeading;
    }
    private boolean hullGripAt(ShipAPI other,Vector2f left,Vector2f right){
        float inset=Math.min(9f,other.getCollisionRadius()*.17f);
        if(gap(other,left,false)>.05f || gap(other,right,false)>.05f)return false;
        return WolfClawSurface.supportsPalm(other,left,axis,inset) && WolfClawSurface.supportsPalm(other,right,axis,inset);
    }

    WolfRushDrive(CombatEngineAPI engine, ShipAPI ship, JSONObject clip) throws JSONException {
        this.engine = engine;
        this.ship = ship;
        JSONObject config = clip.getJSONObject("rush");
        step = clip.getInt("frameMs");
        pounce=config.optBoolean("pounce",false);
        dash = config.getInt("dashMs");
        grab = config.getInt("grabMs");
        touch = config.optInt("touchMs",grab);
        tear = config.getInt("tearMs");
        retreat = config.getInt("retreatMs");
        retreatEnd = config.getInt("retreatEndMs");
        reach = config.getInt("reach");
        retreatDistance = config.getInt("retreatDistance");
        overload = (float)config.getDouble("overloadSeconds");
        weaponId = config.getString("weapon");
        shotDamage = config.getInt("shotDamage");
        tearDamage = config.getInt("tearDamage");
        JSONArray rounds = config.getJSONArray("shotsMs"), rows = clip.getJSONArray("rushSockets");
        JSONObject grip=clip.optJSONObject("tearGrip");
        tearPoint=grip==null?null:pair(grip.getJSONArray("point"));
        shots = new int[rounds.length()];
        for (int i=0;i<shots.length;i++) shots[i]=rounds.getInt(i);
        sockets = new float[rows.length()][2][tearPoint==null?7:9];
        for (int i=0;i<rows.length();i++) for (int side=0;side<2;side++) {
            JSONArray values=rows.getJSONArray(i).getJSONArray(side);
            for (int k=0;k<7;k++) sockets[i][side][k]=(float)values.getDouble(k);
        }
        if(grip!=null){
            JSONArray frames=clip.getJSONArray("frames");
            for(int side=0;side<2;side++){
                JSONObject pin=grip.getJSONArray("tips").getJSONObject(side);
                int part=pin.getInt("part");
                Vector2f offset=pair(pin.getJSONArray("offset"));
                for(int i=0;i<sockets.length;i++){
                    JSONArray pose=frames.getJSONArray(i).getJSONArray(part);
                    Vector2f tip=WolfGrip.rotate(offset.x,offset.y,(float)pose.getDouble(2));
                    sockets[i][side][7]=(float)pose.getDouble(0)+tip.x;
                    sockets[i][side][8]=(float)pose.getDouble(1)+tip.y;
                }
            }
        }
    }

    private static Vector2f pair(JSONArray xy) throws JSONException {
        return new Vector2f((float)xy.getDouble(0),(float)xy.getDouble(1));
    }

    private boolean pinsAtPoint(float ms) {
        if(tearPoint==null)return false;
        for(int side=0;side<2;side++){
            float[] pin=socket(ms,side);
            if(Math.hypot(pin[7]-tearPoint.x,pin[8]-tearPoint.y)>PIN_TOLERANCE)return false;
        }
        return true;
    }

    private boolean heldThrough(float ms) {
        float start=Math.max(grab,previous),end=Math.min(tear,ms);
        if(!pinsAtPoint(start) || !pinsAtPoint(end))return false;
        for(int i=(int)(start/step)+1;i*step<end;i++)
            if(!pinsAtPoint(i*step))return false;
        return true;
    }

    private boolean supportedPoint(ShipAPI other,Vector2f at) {
        return gap(other,at,false)<=.05f &&
            WolfClawSurface.supportsPalm(other,at,axis,Math.min(9f,other.getCollisionRadius()*.17f));
    }

    private static boolean shieldCovers(ShipAPI other,Vector2f at) {
        ShieldAPI shield=WolfShieldRip.field(other);
        return shield!=null && shield.isOn() && shield.isWithinArc(at) &&
            Vector2f.sub(at,shield.getLocation(),null).length()<=shield.getRadius()+RIM_TOLERANCE;
    }

    private boolean valid(ShipAPI other) {
        return WolfAim.solidEnemy(ship,other) && engine.isEntityInPlay(other);
    }

    void begin(ShipAPI other, float x, float y, float heading,float startFacing) {
        target=other;
        goal.set(x,y);
        axis.set(WolfGrip.rotate(1,0,heading));
        nextShot=0;
        previous=distance=0;
        elbowAim[0]=elbowAim[1]=0;
        toreShield=docked=latched=shieldGrip=released=missedDock=false;
        steeringHeading=startFacing;
        if (pounce) ship.setFacing(startFacing);
    }

    float[] socket(float ms,int side) {
        float f=Math.max(0,Math.min(sockets.length-1,ms/step));
        int i=(int)f;
        float[] a=sockets[i][side],b=sockets[Math.min(sockets.length-1,i+1)][side];
        float[] result=new float[a.length];
        for(int k=0;k<result.length;k++){
            float delta=b[k]-a[k];
            if(k==4)delta=(delta+540f)%360f-180f;
            result[k]=a[k]+delta*(f-i);
        }
        return result;
    }

    private Vector2f world(float x,float y,float facing) {
        return Vector2f.add(ship.getLocation(),WolfGrip.rotate(x,y,facing-90),null);
    }

    private Vector2f palm(float ms,int side,float facing) {
        float[] at=socket(ms,side);
        return world(at[5],at[6],facing);
    }

    private static float gap(ShipAPI other,Vector2f point,boolean shield) {
        if (shield) {
            ShieldAPI field=WolfShieldRip.field(other);
            if (field==null || !field.isOn() || !field.isWithinArc(point)) return Float.POSITIVE_INFINITY;
            return (float)Math.abs(Vector2f.sub(point,field.getLocation(),null).length()-field.getRadius());
        }
        return (float)Math.sqrt(WolfAim.hullGapSquared(other,point,
            Vector2f.sub(point,other.getLocation(),null).lengthSquared(),other.getCollisionRadius()));
    }

    // Pounces seat the common claw point. Armed rushes use their two palm sockets.
    private float findDock(ShipAPI other,float facing,float maxTravel) {
        if(pounce && !pinsAtPoint(grab))return Float.POSITIVE_INFINITY;
        Vector2f left=pounce?world(tearPoint.x,tearPoint.y,facing):palm(grab,0,facing);
        Vector2f right=pounce?new Vector2f(left):palm(grab,1,facing);
        int firstHullStep=-1;
        ShieldAPI field=WolfShieldRip.field(other);
        float radius=Math.max(other.getCollisionRadius(),field!=null && field.isOn()?field.getRadius():0);
        // Sample the same lattice along the lunge each tick. Include the two-unit seating
        // reserve behind the palms so the final braking samples keep the same contact point.
        float start=pounce ? Math.max(0f,(float)Math.floor(distance)-3f)-distance : 0f;
        left.translate(axis.x*start,axis.y*start);
        right.translate(axis.x*start,axis.y*start);
        if (Vector2f.sub(left,other.getLocation(),null).length()>maxTravel-start+radius+12)
            return Float.POSITIVE_INFINITY;
        for (int i=0;i<=Math.ceil(maxTravel-start);i++) {
            float d=start+i;
            boolean shield=field!=null && field.isOn() && field.isWithinArc(left) && field.isWithinArc(right);
            if(shield && Math.max(gap(other,left,true),gap(other,right,true))<=(pounce?RIM_TOLERANCE:5f)){
                if(!pounce)return Math.max(0f,d);
                Vector2f delta=Vector2f.sub(left,field.getLocation(),null);
                double along=Vector2f.dot(delta,axis);
                double disc=along*along+field.getRadius()*field.getRadius()-delta.lengthSquared();
                if(disc>=0){
                    float offset=(float)(-along+Math.copySign(Math.sqrt(disc),along));
                    float rim=d+offset;
                    if(rim<=maxTravel && field.isWithinArc(new Vector2f(left.x+offset*axis.x,left.y+offset*axis.y)))
                        return Math.max(0f,rim);
                }
            }
            if(pounce ? !shieldCovers(other,left) && supportedPoint(other,left) :
                        !shield && hullGripAt(other,left,right)){
                // Keep a small reserve for substep motion of the target during the final approach.
                if(firstHullStep<0)firstHullStep=i;
                if(i-firstHullStep==2)return Math.max(0f,d);
            }else if(firstHullStep>=0)break;
            left.translate(axis.x,axis.y);
            right.translate(axis.x,axis.y);
        }
        return firstHullStep<0 ? Float.POSITIVE_INFINITY : Math.max(0f,start+firstHullStep);
    }

    float aimCorrection(float ms,int side,float facing) {
        if(shots.length==0)return 0;
        float weight=progress(ms,dash,shots[0])*(1-progress(ms,shots[shots.length-1],grab));
        if (weight<=0) return 0;
        float[] at=socket(ms,side);
        Vector2f aim=goal;
        if (valid(target)) {
            if (gun==null) gun=engine.createFakeWeapon(ship,weaponId);
            aim=engine.getAimPointWithLeadForAutofire(ship,1f,target,gun.getProjectileSpeed());
            if (aim==null) aim=target.getLocation();
            Vector2f component=WolfClawSurface.aim(target,ship.getMouseTarget());
            aim=Vector2f.add(aim,Vector2f.sub(component,target.getLocation(),null),null);
        }
        Vector2f elbow=world(at[0],at[1],facing);
        float turn=0;
        for (int i=0;i<3;i++) {
            Vector2f offset=WolfGrip.rotate(at[2]-at[0],at[3]-at[1],facing-90+turn);
            float desired=(float)Math.toDegrees(Math.atan2(aim.y-elbow.y-offset.y,aim.x-elbow.x-offset.x));
            turn=Math.max(-20,Math.min(20,(desired-facing-at[4]+900)%360-180));
        }
        return weight*turn;
    }

    private void fire(float ms,int side,float facing) {
        if (gun==null) gun=engine.createFakeWeapon(ship,weaponId);
        float[] at=socket(ms,side);
        float turn=aimCorrection(ms,side,facing);
        Vector2f muzzle=world(at[0],at[1],facing);
        Vector2f.add(muzzle,WolfGrip.rotate(at[2]-at[0],at[3]-at[1],facing-90+turn),muzzle);
        float angle=facing+at[4]+turn;
        CombatEntityAPI shell=engine.spawnProjectile(ship,gun,weaponId,muzzle,angle,ship.getVelocity());
        if (shell instanceof DamagingProjectileAPI projectile) {
            projectile.setDamageAmount(shotDamage*WolfImpactResponse.CANNON_DAMAGE_MULT);
            WolfShellContact.track(engine,projectile);
        }
        WolfMountedCannons.flash(engine, ship, gun, muzzle, angle);
        if (Global.getSoundPlayer()!=null) Global.getSoundPlayer().playSound("light_mortar_fire",1,1,muzzle,ship.getVelocity());
    }

    private static float progress(float ms,int from,int to) {
        float x=Math.max(0,Math.min(1,(ms-from)/(to-from)));
        return x*x*(3-2*x);
    }

    // Integral of a velocity curve with raised-cosine ignition and braking ramps.
    private static float travel(float ms,int from,int to,float ignition,float brake) {
        double u=Math.min(1,Math.max(0,(ms-from)/(to-from)));
        if (u==1) return 1;
        double area=1-(ignition+brake)/2;
        if (u<ignition) return (float)((u-ignition/Math.PI*Math.sin(Math.PI*u/ignition))/(2*area));
        if (u<=1-brake) return (float)((u-ignition/2)/area);
        double tail=1-u;
        return (float)(1-(tail-brake/Math.PI*Math.sin(Math.PI*tail/brake))/(2*area));
    }

    private float approach(float ms) {
        if(!pounce)return travel(ms,dash,grab,.23f,.16f);
        // Gather speed under the reaching arms, then seat the palms at zero approach speed.
        return travel(ms,dash,touch,.48f,.36f);
    }

    private void tearHull(Vector2f point) {
        Vector2f shear=new Vector2f(-axis.y,axis.x);
        float removed=WolfArmorWear.hit(engine,ship,target,point,shear,tearDamage,DamageType.OTHER,true);
        WolfGripEffects.clawHit(engine,target,point,shear,removed);
        if (target.isAlive() || target.isPiece() || target.isExpired() || target.isFighter()
                || target.isStation() || target.isStationModule() || target.getExactBounds()==null
                || !engine.isEntityInPlay(target)) return;
        // The vanilla tessellator may choose a cut that misses a narrow hull.
        ShipAPI piece=null;
        for (int attempt=0; attempt<5 && piece==null; attempt++) piece=target.splitShip();
        if (piece==null) return;
        for (ShipAPI wreck:new ShipAPI[]{target,piece}) {
            wreck.setHulk(true);
        }
        Vector2f pull=new Vector2f(-axis.y,axis.x);
        if (Vector2f.dot(Vector2f.sub(piece.getLocation(),target.getLocation(),null),pull)<0) pull.negate();
        float total=Math.max(1,target.getMass()+piece.getMass());
        float left=85*piece.getMass()/total, right=85*target.getMass()/total;
        target.getVelocity().translate(-left*pull.x,-left*pull.y);
        piece.getVelocity().translate(right*pull.x,right*pull.y);
    }

    static void turnToward(ShipAPI pilot,float bearing){
        turnToward(pilot,bearing,0f);
    }

    static void faceTarget(ShipAPI pilot,ShipAPI target){
        Vector2f d=Vector2f.sub(target.getLocation(),pilot.getLocation(),null);
        Vector2f v=Vector2f.sub(target.getVelocity(),pilot.getVelocity(),null);
        float rate=(float)Math.toDegrees((d.x*v.y-d.y*v.x)/Math.max(1f,d.lengthSquared()));
        turnToward(pilot,WolfAim.bearingTo(pilot,target),rate);
    }

    private static void turnToward(ShipAPI pilot,float bearing,float trackingRate){
        float error=(float)Math.IEEEremainder(bearing-pilot.getFacing(),360);
        float brake=Math.max(1f,pilot.getEngineController().getTurnDeceleration());
        float rate=Math.min(6f*Math.abs(error),(float)Math.sqrt(1.5f*brake*Math.abs(error)));
        rate=Math.max(-pilot.getMaxTurnRate(),Math.min(pilot.getMaxTurnRate(),trackingRate+Math.copySign(rate,error)));
        WolfHammerSwing.flightAxis(pilot,rate-pilot.getAngularVelocity(),2f,ShipCommand.TURN_LEFT,ShipCommand.TURN_RIGHT);
    }

    static void flyToContact(ShipAPI pilot,ShipAPI target,Vector2f error,float speedLimit){
        float gap=error.length();
        float gain=Math.min(7f,Math.min(speedLimit,(float)Math.sqrt(2f*Math.max(1f,pilot.getDeceleration())*gap))/Math.max(.01f,gap));
        Vector2f velocity=Vector2f.sub(target.getVelocity(),pilot.getVelocity(),null);
        velocity.translate(error.x*gain,error.y*gain);
        Vector2f local=WolfGrip.rotate(velocity.x,velocity.y,-pilot.getFacing());
        WolfHammerSwing.flightAxis(pilot,local.x,4f,ShipCommand.ACCELERATE,ShipCommand.ACCELERATE_BACKWARDS);
        WolfHammerSwing.flightAxis(pilot,local.y,4f,ShipCommand.STRAFE_LEFT,ShipCommand.STRAFE_RIGHT);
    }

    float advance(float ms,float facing) {
        float forward = 0f;
        if (target!=null && !valid(target)) {
            if (docked && (!latched || (pounce && !released))) missedDock=true;
            target=null; docked=latched=false;
        }
        if (target==null && previous<dash && ms>=dash) {
            float closest=reach+1;
            for (ShipAPI other:engine.getShips()) {
                if (!valid(other)) continue;
                float d=findDock(other,facing,reach);
                if (d<closest) { closest=d; target=other; }
            }
        }
        if (ms>=dash && previous<touch) {
            float remaining=Math.max(0,reach-distance);
            float dock=valid(target) ? findDock(target,facing,remaining) : Float.POSITIVE_INFINITY;
            float before=approach(previous);
            float fraction=(approach(ms)-before)/Math.max(.000001f,1-before);
            float move=Math.min(remaining,Float.isFinite(dock)?dock:remaining)*fraction;
            ship.getLocation().translate(axis.x*move,axis.y*move);
            forward = move;
            distance+=move;
        }
        while (nextShot<shots.length && ms>=shots[nextShot]) {
            fire(shots[nextShot],nextShot%2,facing);
            nextShot++;
        }
        for (int side=0;side<2;side++) elbowAim[side]=aimCorrection(ms,side,facing);
        if (previous<touch && ms>=touch && valid(target) && (!pounce || pinsAtPoint(grab))) {
            Vector2f left=pounce?world(tearPoint.x,tearPoint.y,facing):palm(grab,0,facing);
            Vector2f right=pounce?left:palm(grab,1,facing);
            shieldGrip=Math.max(gap(target,left,true),gap(target,right,true))<=(pounce?RIM_TOLERANCE:6f);
            boolean covered=pounce && shieldCovers(target,left);
            docked=shieldGrip || (!covered && (pounce?supportedPoint(target,left):hullGripAt(target,left,right)));
            if (docked) {
                relativeFacing=facing-target.getFacing();
                Vector2f contact=left;
                if(!pounce){
                    contact=Vector2f.add(left,right,null);
                    contact.scale(.5f);
                }
                Vector2f origin=shieldGrip?target.getShield().getLocation():target.getLocation();
                Vector2f relative=Vector2f.sub(contact,origin,null);
                if (shieldGrip && relative.lengthSquared()>0) relative.scale(target.getShield().getRadius()/relative.length());
                contactOffset.set(WolfGrip.rotate(relative.x,relative.y,-target.getFacing()));
                ship.getVelocity().set(target.getVelocity());
            }
        }
        if (previous<touch && ms>=touch) missedDock=!docked;
        if (!pounce && docked && !latched && ms>=grab) {
            latched=true;
            if(shieldGrip){
                WolfShieldRip.gripLight(engine,target,palm(grab,0,facing));
                WolfShieldRip.gripLight(engine,target,palm(grab,1,facing));
            }else{
                for(int side=0;side<2;side++)
                    WolfMeleeContact.hit(engine,target,palm(grab,side,facing),70f,false,WolfMeleeContact.Kind.CLAW);
            }
        }
        if (docked && !released && valid(target)) {
            // The pilot braces against the contacted ship until the tear releases it.
            Vector2f hand=WolfGrip.rotate(contactOffset.x,contactOffset.y,target.getFacing());
            Vector2f origin=shieldGrip && target.getShield()!=null?target.getShield().getLocation():target.getLocation();
            Vector2f.add(hand,origin,hand);
            Vector2f localGrip=tearPoint;
            if(!pounce){
                float[] left=socket(grab,0),right=socket(grab,1);
                localGrip=new Vector2f((left[5]+right[5])*.5f,(left[6]+right[6])*.5f);
            }
            Vector2f gripCenter=WolfGrip.rotate(localGrip.x,localGrip.y,facing-90);
            Vector2f.sub(hand,gripCenter,ship.getLocation());
            ship.setFacing(facing);
            ship.setAngularVelocity(target.getAngularVelocity());
            ship.getVelocity().set(target.getVelocity());
            if(pounce && ms>=grab){
                boolean surface=shieldGrip ? gap(target,hand,true)<=RIM_TOLERANCE :
                    !shieldCovers(target,hand) && supportedPoint(target,hand);
                if(!surface || !heldThrough(ms)){
                    docked=latched=false;
                    missedDock=true;
                }else if(!latched){
                    latched=true;
                    if(shieldGrip)WolfShieldRip.gripLight(engine,target,hand);
                    else WolfMeleeContact.hit(engine,target,hand,70f,false,WolfMeleeContact.Kind.CLAW);
                }
            }
            if(shieldGrip && latched && ms<tear)
                WolfShieldContest.previewEasy(engine,ship,target,hand,palm(ms,0,facing),palm(ms,1,facing),
                        (ms-grab)/(float)Math.max(1,tear-grab),this);
            if (latched && ms>=tear) {
                if(shieldGrip){
                    toreShield=WolfShieldContest.grasp(engine,ship,target,hand,overload,this);
                }else{
                    tearHull(hand);
                }
                released=true;
            }
        }
        float back=retreatDistance*(travel(ms,retreat,retreatEnd,.22f,.55f)-travel(previous,retreat,retreatEnd,.22f,.55f));
        if (back>0) {
            Vector2f velocity=ship.getVelocity();
            float alongAxis=Vector2f.dot(velocity,axis);
            velocity.translate(-axis.x*alongAxis,-axis.y*alongAxis);
        }
        ship.getLocation().translate(-axis.x*back,-axis.y*back);
        previous=ms;
        return forward - back;
    }
}
