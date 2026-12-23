package wolf;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.ProjectileSpawnType;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.util.vector.Vector2f;
import java.awt.Color;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

/** Forearm contact during the S-W guard. The original round stays in flight. */
final class WolfParry {
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    WolfClawStrike pose;
    int side;
    private enum Phase { RECEIVE, OUTWARD, CROSS }
    private Phase phase;
    private int firstSide;
    private boolean firstGuard;
    private float age, elapsed, poseTick, atContact, tempo, driveWeight;
    private float fromTwist, twist;
    private static final float CROSS_TIME=.29f, SIDE_TWIST=60f;
    private record Brush(DamagingProjectileAPI shot,float start,float bearing,float turn,float speed){}
    private final ArrayList<Brush> brushes=new ArrayList<>();
    private ShipAPI opponent;
    private static final float BODY_LEAD=.04f, OPEN=.39f, SWEEP=.22f;
    private float appliedLean, guardBearing, lineCorrection;

    // Indices into the two published takes, at 10 ms per source frame.
    static final int GUARD=60, OPEN_HAND=70, END=130;
    private static final int CROSS_START=END+1, CROSS_FRAMES=32, BLOCK=CROSS_START+CROSS_FRAMES+1;
    static JSONObject armTracks(JSONObject cast,JSONObject pounce,JSONObject inward,int firstHand)throws JSONException{
        JSONArray parts=cast.getJSONArray("parts");
        JSONArray pounceParts=pounce.getJSONArray("parts");
        String[] names=new String[parts.length()];
        for(int i=0;i<parts.length();i++){
            String path=parts.getJSONObject(i).getString("file");
            names[i]=path.substring(path.lastIndexOf('/')+1);
            if(!path.equals(pounceParts.getJSONObject(i).getString("file")) ||
                    !path.equals(inward.getJSONArray("parts").getJSONObject(i).getString("file")))
                throw new JSONException("Mismatched parry part "+path);
        }
        JSONObject clip=new JSONObject();
        for(String key:new String[]{"parts","blur","blurSeam","frameMs"})clip.put(key,cast.get(key));
        if(cast.has("spriteOrder"))clip.put("spriteOrder",cast.get("spriteOrder"));
        clip.put("entryFrames",0).put("secondStrikeFrame",2*BLOCK).put("recoveryFrame",2*BLOCK).put("motionBlur",true);
        JSONArray frames=new JSONArray(),uppers=new JSONArray(),necks=new JSONArray(),front=new JSONArray(),blur=new JSONArray();
        for(int bank=0;bank<2;bank++){
            int guardHand=firstHand^bank;
            String flank=guardHand==0?"right":"left";
            for(int t=0;t<=END;t++){
                float entry=Math.min(t<=OPEN_HAND?t:END-t,GUARD)/(float)GUARD;
                float inner=t<=GUARD ? entry*(8f+13f*entry)
                        : t<=OPEN_HAND ? 21+t-GUARD : 31+(t-OPEN_HAND)*15f/(END-OPEN_HAND);
                // The pounce take raises the outside elbow, holds, then opens it. Compress the
                // original hold so the two arms settle together without cutting any joint poses.
                float outer=entry<.25f ? 72f*entry : entry<.45f ? 18f+140f*(entry-.25f)
                        : 46f+14f*(entry-.45f)/.55f;
                outer=Math.min(60f,outer);
                JSONArray row=new JSONArray(),upper=new JSONArray();
                for(int i=0;i<parts.length();i++){
                    boolean inside=!names[i].startsWith(flank);
                    row.put(sample(inside?cast:pounce,"frames",inside?inner:outer,i));
                }
                for(int hand=0;hand<2;hand++){
                    boolean inside=hand==guardHand;
                    upper.put(sample(inside?cast:pounce,"upperArmFrames",inside?inner:outer,hand));
                }
                frames.put(row);uppers.put(upper);
                int ref=Math.round(inner);
                necks.put(cast.getJSONArray("necks").get(ref));
                front.put(cast.getJSONArray("frontSides").getInt(ref)>=0?guardHand:-1);
                blur.put(new JSONArray());
            }
            // Start at the exact outgoing pose and finish at the opposite receiving pose.
            // Only the short seams between the two published takes need blending.
            for(int j=0;j<=CROSS_FRAMES;j++){
                float u=j/(float)CROSS_FRAMES;
                JSONArray row=new JSONArray(),upper=new JSONArray();
                for(int i=0;i<parts.length();i++){
                    boolean striking=names[i].startsWith(flank);
                    row.put(crossPart(cast,pounce,inward,"frames",i,striking,u));
                }
                for(int hand=0;hand<2;hand++)
                    upper.put(crossPart(cast,pounce,inward,"upperArmFrames",hand,hand!=guardHand,u));
                frames.put(row);uppers.put(upper);necks.put(cast.getJSONArray("necks").get(21));
                front.put(u>.35f ? 1-guardHand : -1);blur.put(new JSONArray());
            }
        }
        return clip.put("frames",frames).put("upperArmFrames",uppers).put("necks",necks)
                .put("frontSides",front).put("blurFrames",blur);
    }

    private static JSONArray crossPart(JSONObject cast,JSONObject pounce,JSONObject inward,String track,
                                       int part,boolean striking,float u)throws JSONException{
        if(!striking)return blend(sample(cast,track,31,part),sample(pounce,track,60,part),ease(u/.54f));
        float source=29+13*u;
        JSONObject cross=inward.optJSONObject("parryCrossPose");
        JSONArray swing=cross==null ? sample(inward,track,source,part)
                : sample(cross,track,source-cross.getInt("start"),part);
        if(u<.22f)return blend(sample(pounce,track,60,part),swing,ease(u/.22f));
        if(u>.78f)return blend(swing,sample(cast,track,21,part),ease((u-.78f)/.22f));
        return swing;
    }

    private static JSONArray sample(JSONObject take,String track,float time,int part)throws JSONException{
        JSONArray frames=take.getJSONArray(track);
        int base=(int)time;
        JSONArray a=frames.getJSONArray(base).getJSONArray(part);
        float blend=time-base;
        if(blend==0f)return a;
        JSONArray b=frames.getJSONArray(base+1).getJSONArray(part);
        return blend(a,b,blend);
    }
    private static JSONArray blend(JSONArray a,JSONArray b,float blend)throws JSONException{
        if(blend<=0)return a;
        if(blend>=1)return b;
        JSONArray value=new JSONArray();
        for(int i=0;i<a.length();i++){
            double start=a.getDouble(i),delta=b.getDouble(i)-start;
            if(i==2)delta=(delta+540)%360-180;
            value.put(start+blend*delta);
        }
        return value;
    }

    WolfParry(CombatEngineAPI engine,ShipAPI ship){this.engine=engine;this.ship=ship;}
    boolean active(){return pose!=null;}
    private WolfMaceGuard mace;
    boolean maceActive(){return mace!=null;}
    boolean settling(){return mace!=null && mace.releasing();}
    void beginMace(WolfClawStrike guard){
        WolfSound.CLAMP.play(ship);
        pose=guard;brushes.clear();age=appliedLean=0;
        pose.equippedPose();
        mace=new WolfMaceGuard(engine,ship,pose);
    }
    void release(){
        if(mace!=null)mace.release();
        else cancel();
    }
    int chooseSide(){
        ShipAPI enemy=WolfAim.nativeEnemyLock(engine,ship);
        var threat=nearestIncoming();
        Vector2f source=threat!=null?threat.getLocation():enemy!=null?enemy.getLocation():ship.getMouseTarget();
        if(source==null)return 0;
        var local=WolfGrip.rotate(source.x-ship.getLocation().x,source.y-ship.getLocation().y,-ship.getFacing());
        return local.y>=0?0:1;
    }
    void begin(int side,WolfClawStrike pose){
        WolfSound.CLAW.play(ship);
        this.side=side;this.pose=pose;brushes.clear();
        age=elapsed=poseTick=atContact=twist=fromTwist=0;
        phase=Phase.RECEIVE;firstSide=side;firstGuard=true;tempo=1;driveWeight=propulsionWeight();
        opponent=WolfAim.nativeEnemyLock(engine,ship);
        appliedLean=0;
        guardBearing=ship.getFacing();
        lineCorrection=0;
        pose.begin();
        pose.guardPose(0,side,0,ship.getFacing());
    }
    private static float angleDelta(float from,float to){
        return (to-from)-360f*(float)Math.floor((to-from+180f)/360f);
    }

    private void applyLean(float angle){
        ship.setFacing((ship.getFacing()+angle-appliedLean+360f)%360f);
        appliedLean=angle;
    }

    void cancel(){
        if(pose!=null){
            if(appliedLean!=0)applyLean(0);
            pose.cancel();
        }
        mace=null;pose=null;brushes.clear();
    }

    boolean eligible(DamagingProjectileAPI p){
        if(p.getOwner()==ship.getOwner() || p.getSource()==ship || p.didDamage() ||
                p.isFading() || p.isExpired() || p.getCollisionClass()==CollisionClass.NONE ||
                p.getExplosionSpecIfExplosion()!=null)return false;
        if(p instanceof MissileAPI m)return !m.isMine() && !m.isFlare() && !m.isFizzling();
        if(p.getSpawnType()!=ProjectileSpawnType.BALLISTIC)return false;
        if(p.getWeapon()!=null)return p.getWeapon().getType()==WeaponAPI.WeaponType.BALLISTIC;
        return p.getDamageType()==DamageType.KINETIC || p.getDamageType()==DamageType.HIGH_EXPLOSIVE ||
                p.getDamageType()==DamageType.FRAGMENTATION;
    }

    private DamagingProjectileAPI nearestIncoming(){
        DamagingProjectileAPI best=null;
        float soonest=.65f;
        var nearby=engine.getAllObjectGrid().getCheckIterator(ship.getLocation(),1800,1800);
        while(nearby.hasNext()){
            if(!(nearby.next() instanceof DamagingProjectileAPI p) || !eligible(p))continue;
            var v=Vector2f.sub(p.getVelocity(),ship.getVelocity(),null);
            var gap=Vector2f.sub(ship.getLocation(),p.getLocation(),null);
            float t=Vector2f.dot(gap,v)/Math.max(1f,v.lengthSquared());
            if(t<0 || t>=soonest || gap.translate(-v.x*t,-v.y*t).lengthSquared()>78f*78f)continue;
            best=p;soonest=t;
        }
        return best;
    }

    private static float ease(float v){
        float u=Math.min(1,Math.max(0,v));
        return u*u*(3-2*u);
    }
    void advance(float dt){advance(dt,false);}
    void advance(float dt,boolean counterQueued){
        if(!active() || dt<=0)return;
        age+=dt;
        for(int i=brushes.size()-1;i>=0;i--){
            Brush brush=brushes.get(i);
            float progress=(age-brush.start)/.075f;
            if(!engine.isEntityInPlay(brush.shot) || brush.shot.didDamage()){
                brushes.remove(i);
                continue;
            }
            redirect(brush.shot,brush.bearing+brush.turn*ease(progress),brush.speed);
            if(progress>=1)brushes.remove(i);
        }
        if(mace!=null){
            if(!mace.advance(dt,this,counterQueued))cancel();
            return;
        }
        ShipAPI locked=WolfAim.nativeEnemyLock(engine,ship);
        if(locked!=null)opponent=locked;
        DamagingProjectileAPI incoming=nearestIncoming();
        boolean moving=phase==Phase.OUTWARD || phase==Phase.CROSS;
        if(moving){
            float beat=.90f;
            if(incoming!=null){
                Vector2f gap=Vector2f.sub(ship.getLocation(),incoming.getLocation(),null);
                Vector2f v=Vector2f.sub(incoming.getVelocity(),ship.getVelocity(),null);
                float eta=Vector2f.dot(gap,v)/Math.max(1f,v.lengthSquared());
                float untilPalm=(phase==Phase.OUTWARD?SWEEP:0)+CROSS_TIME*.50f-elapsed;
                beat=untilPalm<=0 ? 1f : Math.max(.84f,Math.min(1.22f,untilPalm/Math.max(.04f,eta)));
            }
            tempo+=(beat-tempo)*(1f-(float)Math.exp(-dt/.095f));
        }else tempo=1f;
        elapsed+=dt*tempo*(moving ? .78f+.22f*driveWeight : 1f);
        driveWeight+=(propulsionWeight()-driveWeight)*(1f-(float)Math.exp(-dt/.13f));
        if(opponent==null && incoming!=null)opponent=incoming.getSource();
        Vector2f enemy=opponent!=null && opponent.isAlive()?opponent.getLocation():ship.getMouseTarget();
        float fireBearing=guardBearing;
        if(enemy!=null && Vector2f.sub(enemy,ship.getLocation(),null).lengthSquared()>1f)
            fireBearing=(float)Math.toDegrees(Math.atan2(enemy.y-ship.getLocation().y,enemy.x-ship.getLocation().x));
        Vector2f approach=null;
        if(incoming!=null){
            approach=Vector2f.sub(incoming.getVelocity(),ship.getVelocity(),null);
            if(approach.lengthSquared()>1f){
                approach.normalise();
                fireBearing=(float)Math.toDegrees(Math.atan2(-approach.y,-approach.x));
            }else approach=null;
        }
        float correction=angleDelta(guardBearing,fireBearing)*(1f-(float)Math.exp(-dt/.075f));
        guardBearing+=Math.max(-340f*dt,Math.min(340f*dt,correction));

        if(phase==Phase.OUTWARD && elapsed>=SWEEP){
            elapsed-=SWEEP;side=1-side;phase=Phase.CROSS;
        }
        if(phase==Phase.CROSS && elapsed>=CROSS_TIME){
            elapsed-=CROSS_TIME;phase=Phase.RECEIVE;firstGuard=false;
        }
        int sign=side==0?1:-1;
        int bank=(side==firstSide?0:BLOCK);
        float tick;
        boolean canContact=false;
        switch(phase){
            case RECEIVE -> {
                // Rotate the receiving shoulder into the line of fire; carry the open claw aft.
                twist=-sign*SIDE_TWIST*(firstGuard ? ease(age/.34f) : 1f);
                tick=firstGuard?GUARD*ease((age-BODY_LEAD)/(OPEN-BODY_LEAD)):GUARD;
                if(incoming!=null && tick==GUARD){
                    float speed=Math.max(1f,Vector2f.sub(incoming.getVelocity(),ship.getVelocity(),null).length());
                    float eta=Vector2f.sub(incoming.getLocation(),pose.guardCenter(),null).length()/speed;
                    tick+=2.5f*ease(1f-eta/.23f);
                }
                canContact=!firstGuard || age>=OPEN*.45f;
            }
            case OUTWARD -> {
                tick=atContact+(OPEN_HAND-atContact)*ease(elapsed/SWEEP);
                twist=swingTwist(sign,elapsed-SWEEP);
                canContact=true;
            }
            case CROSS -> {
                float u=Math.min(1f,elapsed/CROSS_TIME);
                tick=CROSS_START+CROSS_FRAMES*u;
                bank=BLOCK-bank; // the transfer is appended to the outgoing hand's take
                twist=swingTwist(-sign,elapsed);
                canContact=true;
            }
            default -> throw new IllegalStateException("Unexpected Wolf parry phase: "+phase);
        }
        // A flameout slows the change of shoulders. It does not unwind a seated guard.
        float flankScale=.86f+.14f*driveWeight;
        float shoulder=twist*flankScale;
        float wantedCorrection=0;
        if(approach!=null && phase==Phase.RECEIVE && age>OPEN*.55f){
            Vector2f palm=pose.receivingArm(bank+tick,side);
            float reach=palm.length();
            if(reach>2f){
                float palmOffset=(float)Math.toDegrees(Math.atan2(palm.y,palm.x))-90f;
                Vector2f fromHull=Vector2f.sub(incoming.getLocation(),ship.getLocation(),null);
                float lateral=approach.y*fromHull.x-approach.x*fromHull.y;
                float interceptAngle=(float)Math.toDegrees(Math.asin(Math.max(-.82f,Math.min(.82f,lateral/reach))));
                wantedCorrection=Math.max(-115f,Math.min(115f,angleDelta(shoulder+palmOffset,interceptAngle)));
            }
        }
        lineCorrection+=Math.max(-235f*dt,Math.min(235f*dt,(wantedCorrection-lineCorrection)*(1f-(float)Math.exp(-dt/.055f))));
        float poseFacing=guardBearing+shoulder+lineCorrection;
        ShipAPI facingTarget=WolfAim.facingTarget(ship);
        if(facingTarget==null)applyLean(angleDelta(ship.getFacing()-appliedLean,poseFacing));
        else appliedLean=0;
        poseTick=tick;
        pose.guardPose(bank+tick,side,dt,poseFacing);
        if(canContact)intercept(dt,phase==Phase.CROSS?-sign:sign);
    }

    private float propulsionWeight(){
        var engines=ship.getEngineController();
        return engines.isDisabled() || engines.isFlamedOut()?.32f:1f;
    }

    private float swingTwist(int outgoingSign,float timeFromCrossover){
        float weight=ease((timeFromCrossover+.075f)/.32f);
        return fromTwist+(outgoingSign*SIDE_TWIST-fromTwist)*weight;
    }

    private boolean intercept(float dt,int sign){
        Vector2f center=pose.guardCenter();
        Vector2f travel=pose.guardTravel(),startCenter=Vector2f.sub(center,travel,null);
        var nearby=engine.getAllObjectGrid().getCheckIterator(center,620,620);
        boolean touched=false;
        boolean receiving=phase==Phase.RECEIVE;
        float handSpeed=travel.length()/dt;
        for(;nearby.hasNext();){
            if(!(nearby.next() instanceof DamagingProjectileAPI p) || !eligible(p))continue;
            Vector2f start=p.getLocation(),offset=Vector2f.sub(startCenter,start,null);
            Vector2f relative=new Vector2f(p.getVelocity()).translate(-travel.x/dt,-travel.y/dt);
            float speed=Math.max(1f,relative.length());

            float radius=p instanceof MissileAPI?Math.max(1,p.getCollisionRadius()):Math.min(6,Math.max(1,p.getCollisionRadius()));
            float reach=55f+radius;
            float closest=Math.max(0,Math.min(dt,Vector2f.dot(offset,relative)/(speed*speed)));
            if(offset.translate(-relative.x*closest,-relative.y*closest).lengthSquared()>reach*reach)continue;
            float from=Math.max(0,closest-reach/speed),to=Math.min(dt,closest+reach/speed);
            int steps=Math.max(1,(int)Math.ceil((to-from)*speed/1.25f));
            Vector2f point=new Vector2f();
            for(int i=0;i<=steps;i++){
                float t=from+(to-from)*i/steps;
                point.set(start.x+p.getVelocity().x*t,start.y+p.getVelocity().y*t);
                if(pose.guardContains(point,radius,t/dt)){
                    Vector2f hull=WolfClawSurface.hullOrShield(ship,start,point);
                    if(hull!=null && !pose.guardContains(hull,radius+2f,t/dt) &&
                            Vector2f.sub(hull,point,null).lengthSquared()>16f)break;
                    deflect(p,point,t/dt,center,sign,handSpeed);
                    touched=true;
                    break;
                }
            }
        }
        if(touched && receiving){
            atContact=poseTick;fromTwist=twist;elapsed=0;phase=Phase.OUTWARD;
        }
        return touched;
    }

    private void deflect(DamagingProjectileAPI first,Vector2f touch,float fraction,Vector2f center,int sign,float handSpeed){
        if(opponent==null)opponent=first.getSource();
        Vector2f incoming=Vector2f.sub(first.getVelocity(),ship.getVelocity(),null);
        // Tangent of the outward wrist sweep, corrected outwards to clear the shoulder.
        float bearing=pose.guardSweepBearing(sign);
        float flank=sign*angleDelta(pose.guardFacing(),bearing);
        float outgoing=pose.guardFacing()+sign*Math.max(48f,Math.min(104f,flank));
        float incomingAngle=(float)Math.toDegrees(Math.atan2(incoming.y,incoming.x));
        float sweep=(outgoing-incomingAngle+540f)%360f-180f;
        float across=Math.abs((float)Math.sin(Math.toRadians(incomingAngle-pose.guardSweepBearing(0))));
        float leverage=Math.min(1f,handSpeed/220f);
        // A glancing shot skims the alpha silhouette. A solid hit crosses painted armor.
        float coverage=0;
        Vector2f probeStep=WolfGrip.rotate(3f,0,incomingAngle),probe=new Vector2f(touch);
        for(int i=0;i<4;i++){
            Vector2f.add(probe,probeStep,probe);
            if(pose.guardContains(probe,0,fraction))coverage+=.25f;
        }
        float strength=.22f+.22f*across+.32f*coverage+.24f*leverage;
        float bend=sweep*strength;
        // A grazing round can keep its shallow exit only if it clears the hull.
        Vector2f path=WolfGrip.rotate(150f,0,incomingAngle+bend);
        if(WolfClawSurface.hullOrShield(ship,touch,Vector2f.add(touch,path,null))!=null)bend=sweep;
        float exit=incomingAngle+bend,follow=sign*(4f+11f*leverage);
        float speed=incoming.length();
        brush(first,touch,exit,follow,speed);
        // The physics sweep tests the round's footprint; place sparks on the painted armor.
        Vector2f toward=Vector2f.sub(center,touch,null);
        if(toward.lengthSquared()>1){
            float distance=toward.length();toward.normalise();
            for(float step=0;step<distance && !pose.guardContains(touch,0,fraction);step++){
                touch.translate(toward.x,toward.y);
            }
        }
        contactSparks(touch,exit);
    }
    void brush(DamagingProjectileAPI first,Vector2f touch,float exit,float follow,float speed){
        brushes.add(new Brush(first,age,exit-follow,follow,speed));
        first.getLocation().set(touch);
        // Native ballistic rounds do not implement addDamagedAlready. Giving the
        // deflector source ownership uses the game's normal muzzle/self exclusion.
        first.setSource(ship);
        first.setOwner(ship.getOwner());
        if(first instanceof MissileAPI missile){
            missile.interruptContrail();
            if(missile.getMissileAI() instanceof GuidedMissileAI guided)guided.setTarget(null);
        }
        redirect(first,exit-follow,speed);
    }
    void contactSparks(Vector2f touch,float exit){
        WolfSound.DEFLECT.at(ship,touch);
        engine.spawnDebrisSmall(touch,ship.getVelocity(),17,exit,80f,25f,95f,360f);
        for(int i=0;i<24;i++){
            Vector2f spark=WolfGrip.rotate(35+Misc.random.nextFloat()*185,0,exit+(Misc.random.nextFloat()-.5f)*100);
            Vector2f.add(spark,ship.getVelocity(),spark);
            engine.addHitParticle(touch,spark,2+Misc.random.nextFloat()*3,1,.12f+Misc.random.nextFloat()*.24f,
                    i%3==0?Color.WHITE:new Color(255,183,79));
        }
    }

    private void redirect(DamagingProjectileAPI shot,float bearing,float speed){
        Vector2f path=WolfGrip.rotate(speed,0,bearing);
        shot.getVelocity().set(Vector2f.add(ship.getVelocity(),path,null));
        shot.setFacing((float)Math.toDegrees(Math.atan2(shot.getVelocity().y,shot.getVelocity().x)));
    }
}
