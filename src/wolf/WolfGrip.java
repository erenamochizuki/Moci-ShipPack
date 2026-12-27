package wolf;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamageType;
import java.awt.Color;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

final class WolfGrip implements DamageDealtModifier {
    private final CombatEngineAPI engine;
    private final ShipAPI pilot;
    private final int contact, release;
    final boolean forwardThrow;
    private float acquireAge;
    private float extendedAge,heldSeconds;
    private final int firstShot;
    private final int[] padParts;
    private final Vector2f[] padOffsets, previousPads;
    private final Vector2f firstTouchOffset=new Vector2f();
    private final Vector2f shieldGripNormal=new Vector2f();
    private boolean havePreviousPads;
    private float latchHeading;
    float latchHeading(){return latchHeading;}
    WolfHammerDrive approachDrive;
    private final float[][] points;
    private final float[][] windows;
    private final float[][][] tips;
    private final boolean steadyGrip;
    private final float frameSeconds;
    private float targetShare;
    private final int doubleGripFrame, tearFrame;
    private final float[] rakeDamage;
    private final DamageType damageType;
    private final float throwSpeed, tearDamage;
    private final Vector2f secondaryGrip;
    private final Vector2f tearAxis;
    final WolfPursuit pursuit;
    final WolfPartGrip partGrip;
    private boolean checkedBoth, heldBoth, torn;
    private int lastStroke;
    private final Vector2f offset = new Vector2f();
    private ShipAPI target;
    private ShipAPI contactHull;
    private boolean attached, attempted, madeContact, shieldGrip;
    private final boolean quickGrip, cannonThrow, sideThrow;
    private final int throwSign;
    boolean connected() { return madeContact; }
    private boolean threwForward;
    boolean completedForwardThrow() { return threwForward; }
    boolean pastThrowFollowThrough(float tick){return threwForward && tick>=release+8;}
    ShipAPI heldTarget() { return attached && !targetLost() ? target : null; }
    float contactTime() { return contact * frameSeconds; }
    float finishStart() { return doubleGripFrame * frameSeconds; }
    void holdAt(float tick, float facing) {
        if (heldTarget() != null) pin(hand(tick, facing), facing);
    }

    WolfGrip(CombatEngineAPI engine, ShipAPI pilot, JSONObject clip) throws JSONException {
        this.engine = engine;
        this.pilot = pilot;
        String role=clip.optString("role");
        quickGrip="quickGrip".equals(role);
        forwardThrow="forwardCannonThrow".equals(role);
        cannonThrow=forwardThrow || "gripCannonThrow".equals(role);
        sideThrow=cannonThrow || "gripSideThrow".equals(role);
        throwSign=clip.optInt("frontArm",1)==0?-1:1;
        contact = clip.getInt("gripFrame");
        JSONArray pads=clip.optJSONArray("leftContactPads");
        java.util.List<Integer> legacy=new java.util.ArrayList<>();
        if(forwardThrow && pads==null){
            JSONArray parts=clip.getJSONArray("parts");
            for(int i=0;i<parts.length();i++){
                String name=parts.getJSONObject(i).getString("file");
                if(name.startsWith("rig/left_"))legacy.add(i);
            }
        }
        int count=pads==null?legacy.size():pads.length();
        padParts=new int[count];padOffsets=new Vector2f[count];previousPads=new Vector2f[count];
        for(int i=0;i<count;i++){
            JSONArray row=pads==null?null:pads.getJSONArray(i);
            padParts[i]=row==null?legacy.get(i):row.getInt(0);
            padOffsets[i]=row==null?new Vector2f():new Vector2f((float)row.getDouble(1),(float)row.getDouble(2));
            previousPads[i]=new Vector2f();
        }
        firstShot=forwardThrow?clip.getJSONArray("shots").getJSONArray(0).getInt(0):0;
        release = clip.getInt("releaseFrame");
        steadyGrip = clip.optBoolean("steadyGrip",false);
        frameSeconds = clip.getInt("frameMs") / 1000f;
        doubleGripFrame = clip.getInt("doubleGripFrame");
        tearFrame = clip.getInt("finisherFrame");
        damageType = DamageType.valueOf(clip.optString("damageType","ENERGY"));
        throwSpeed = (float)clip.getDouble("throwSpeed");
        tearDamage = (float)clip.getDouble("tearDamage");
        JSONArray socket = clip.getJSONArray(clip.has("secondaryGrip") ? "secondaryGrip" : "rightGrip");
        secondaryGrip = new Vector2f((float)socket.getDouble(0), (float)socket.getDouble(1));
        JSONArray direction = clip.optJSONArray("tearAxis");
        tearAxis = direction==null ? null : new Vector2f((float)direction.getDouble(0),(float)direction.getDouble(1));
        partGrip = clip.has("partGrip") ? new WolfPartGrip(clip.getJSONObject("partGrip"),frameSeconds) : null;
        pursuit = clip.has("shots") ? new WolfPursuit(engine, pilot, clip) : null;
        if(forwardThrow && pursuit!=null)pursuit.braced=true;
        JSONArray anchors = clip.getJSONArray("gripPoints");
        points = new float[anchors.length()][2];
        JSONArray rakes = clip.getJSONArray("rakes");
        JSONArray damageSteps = clip.optJSONArray("rakeDamage");
        rakeDamage = new float[rakes.length()];
        windows = new float[rakes.length()][3];
        for (int index = 0; index < windows.length; index++) {
            rakeDamage[index]=(float)(damageSteps==null ? clip.getDouble("rakeDamage") : damageSteps.getDouble(index));
            for (int axis = 0; axis < 3; axis++) windows[index][axis] = (float)rakes.getJSONArray(index).getDouble(axis);
        }
        JSONArray traces = clip.getJSONArray("rakeTips");
        tips = new float[anchors.length()][traces.getJSONArray(0).length()][2];
        for (int index = 0; index < points.length; index++) {
            JSONArray point = anchors.getJSONArray(index);
            points[index][0] = (float)point.getDouble(0);
            points[index][1] = (float)point.getDouble(1);
            JSONArray digits = traces.getJSONArray(index);
            for (int digit = 0; digit < tips[index].length; digit++) {
                for (int axis = 0; axis < 2; axis++) tips[index][digit][axis] = (float)digits.getJSONArray(digit).getDouble(axis);
            }
        }
    }

    void begin(ShipAPI candidate) {
        endContactEffects();
        shieldGrip=false;target = candidate; madeContact=false; attached = false; attempted = false;
        threwForward=false;
        acquireAge=extendedAge=heldSeconds=0f;havePreviousPads=false;firstTouchOffset.set(0,0);
        lastStroke = -1;
        if (pursuit != null) pursuit.reset();
        if(partGrip!=null) {partGrip.reset();partGrip.aim(candidate,pilot.getMouseTarget());}
        checkedBoth = false; heldBoth = false; torn = false;
    }
    // Fly the near face of the selected target. Its first solid surface can be shield or hull.
    float forwardClock(float clock,float animation,float dt){
        if(madeContact){
            heldSeconds+=dt;
            float untilShot=Math.max(0f,firstShot*frameSeconds-clock);
            return clock+animation+Math.min(1.6f*animation,untilShot*(1f-1f/2.6f));
        }
        if(target==null || targetLost())return -1f;
        acquireAge+=dt;
        if(acquireAge>3.2f || extendedAge>.30f)return -1f;
        Vector2f origin=pilot.getLocation(),center=target.getLocation();
        Vector2f edge=WolfClawSurface.hullOrShield(target,origin,center);
        if(edge==null)edge=center;
        float bearing=WolfAim.bearingTo(pilot,target);
        float angle=Math.abs((float)Math.IEEEremainder(bearing-pilot.getFacing(),360f));
        Vector2f arm=rotate(points[contact][0],points[contact][1],bearing-90f);
        Vector2f error=Vector2f.sub(edge,origin,null);
        Vector2f.sub(error,arm,error);
        Vector2f inward=rotate(1,0,bearing);
        error.translate(inward.x*9f,inward.y*9f);
        if(angle>45f)error.scale(.18f);
        else if(approachDrive!=null && angle<20f && Vector2f.dot(error,inward)>80f)
            approachDrive.assist(target,error,.32f,angle);
        WolfRushDrive.flyToContact(pilot,target,error,650f);
        float distance=Vector2f.sub(edge,origin,null).length();
        float reach=(float)Math.hypot(points[contact][0],points[contact][1]);
        float ready=Math.max(0f,Math.min(1f,(reach+39f-distance)/28f));
        ready*=Math.max(0f,Math.min(1f,(55f-angle)/28f));
        float end=contact*frameSeconds,requested=end*ready;
        float next=clock+Math.max(-animation,Math.min(1.5f*animation,requested-clock));
        extendedAge=next>=end-.018f?extendedAge+dt:0f;
        return next;
    }

    private boolean shieldSurface(Vector2f p,float tolerance){
        var s=target.getShield();
        return s!=null && s.isOn() && s.getActiveArc()>.1f && s.isWithinArc(p)
                && Math.abs(Vector2f.sub(p,s.getLocation(),null).length()-s.getRadius())<=tolerance;
    }

    // Test the same palm and finger pixels the renderer just placed, including their swept path.
    private void touchForward(float[] world,Vector2f palm,float facing){
        Vector2f center=target.getLocation();
        float best=Float.POSITIVE_INFINITY;
        Vector2f point=null,tipOffset=null;
        for(int i=0;i<padParts.length;i++){
            int p=3*padParts[i];
            Vector2f tip=rotate(padOffsets[i].x,padOffsets[i].y,world[p+2]);
            tip.translate(world[p],world[p+1]);
            Vector2f local=Vector2f.sub(tip,center,null);
            Vector2f start=rotate(previousPads[i].x,previousPads[i].y,target.getFacing());
            Vector2f.add(start,center,start);
            Vector2f hit=havePreviousPads?WolfClawSurface.hullOrShield(target,start,tip):null;
            // The engine also returns the segment endpoint when it lies inside the shield disk.
            if(hit!=null && !shieldSurface(hit,2.5f) &&
                    WolfAim.hullGapSquared(target,hit,Vector2f.sub(hit,center,null).lengthSquared(),target.getCollisionRadius())>4f)
                hit=null;
            float fraction=1f;
            if(hit!=null){
                fraction=Vector2f.sub(hit,start,null).length()/Math.max(.001f,Vector2f.sub(tip,start,null).length());
            }else if(shieldSurface(tip,2f) || WolfAim.hullGapSquared(target,tip,local.lengthSquared(),target.getCollisionRadius())<=4f
                    || WolfClawSurface.componentAt(target,tip)!=null)hit=tip;
            previousPads[i].set(rotate(local.x,local.y,-target.getFacing()));
            if(hit==null || fraction>=best)continue;
            best=fraction;point=hit;tipOffset=rotate(tip.x-palm.x,tip.y-palm.y,90f-facing);
        }
        havePreviousPads=true;
        if(point==null)return;
        firstTouchOffset.set(tipOffset);
        shieldGrip=shieldSurface(point,2.5f);
        if(shieldGrip){
            Vector2f normal=Vector2f.sub(point,target.getShield().getLocation(),null);
            if(normal.lengthSquared()>.0001f)normal.normalise();
            shieldGripNormal.set(rotate(normal.x,normal.y,-facing));
        }
        Vector2f d=Vector2f.sub(point,center,null);
        offset.set(rotate(d.x,d.y,-target.getFacing()));
        latchHeading=facing;heldSeconds=0;
        madeContact=attached=attempted=true;
        WolfSound.CLAMP.play(pilot);
        WolfMeleeContact.hit(engine,target,point,65f,shieldGrip,WolfMeleeContact.Kind.CLAW);
    }

    void advanceForward(float tick,float facing,float[] world,int palmPart,Vector2f gaze){
        if(target==null || targetLost())return;
        Vector2f palm=new Vector2f(world[palmPart*3],world[palmPart*3+1]);
        if(!madeContact && tick<release)touchForward(world,palm,facing);
        if(!madeContact)return;
        if(attached && shieldGrip){
            // A circular shield face stays under the braced hand as the hull rotates inside it.
            var shield=target.getShield();
            if(shield!=null && shield.isOn()){
                Vector2f surface=rotate(shieldGripNormal.x,shieldGripNormal.y,facing);
                surface.scale(shield.getRadius());
                Vector2f.add(surface,shield.getLocation(),surface);
                if(shield.isWithinArc(surface)){
                    Vector2f d=Vector2f.sub(surface,target.getLocation(),null);
                    offset.set(rotate(d.x,d.y,-target.getFacing()));
                }else attached=false;
            }else attached=false;
            if(!attached){shieldGrip=false;havePreviousPads=false;}
        }
        if(!attached){clear();return;}
        float close=Math.max(0f,1f-heldSeconds/.10f);
        Vector2f delta=rotate(firstTouchOffset.x,firstTouchOffset.y,facing-90f);
        delta.scale(close*close*(3f-2f*close));
        palm.translate(delta.x,delta.y);
        pin(palm,facing);
        gaze.set(palm);
        pursuit.advance(tick,facing,target);
        if(tick>=release){
            // Release along the braced forward axis during the inward stroke.
            // Measure the hand's forward speed across authored samples, independent of render FPS.
            int before=Math.max(0,release-2);
            float forwardSpeed=(points[release][1]-points[before][1])/((release-before)*frameSeconds);
            float ratio=Math.max(1f,pilot.getMass())/Math.max(1f,target.getMass());
            float massScale=.80f+.20f*Math.min(1f,(float)Math.sqrt(ratio));
            float speed=Math.min(throwSpeed,Math.max(0f,forwardSpeed)*1.75f)*massScale;
            Vector2f impulse=rotate(speed,0f,latchHeading);
            target.getVelocity().translate(impulse.x,impulse.y);
            threwForward=speed>0f;
            clear();
        }
    }
    float authoredTime(float elapsed){
        if(partGrip==null)return elapsed;
        float lock=doubleGripFrame*frameSeconds, end=tearFrame*frameSeconds;
        if(elapsed<=lock)return elapsed;
        float charge=partGrip.chargeSeconds();
        if(elapsed<lock+charge)return lock+(elapsed-lock)*(end-lock)/charge;
        return end+elapsed-lock-charge;
    }
    float chargeAllowance(){return partGrip==null?0:WolfPartGrip.WHOLE_ARM_SECONDS-(tearFrame-doubleGripFrame)*frameSeconds;}
    float remainingCharge(float elapsed) {
        if (partGrip == null) return 0f;
        float lock = doubleGripFrame * frameSeconds;
        float charge = partGrip.chargeSeconds();
        float extra = charge - (tearFrame - doubleGripFrame) * frameSeconds;
        return extra * Math.max(0f, Math.min(1f, (lock + charge - elapsed) / charge));
    }
    void clear() { shieldGrip=false;endContactEffects(); target = null; attached = false; if (pursuit != null) pursuit.reset(); if(partGrip!=null) partGrip.reset(); }

    Vector2f shieldDestination(ShipAPI candidate,float facing){
        if(candidate==null || quickGrip || sideThrow)return null;
        Vector2f socket=rotate(points[contact][0],points[contact][1],facing-90f);
        Vector2f at=WolfShieldRip.firstShield(candidate,pilot.getLocation());
        if(at==null)return null;
        return Vector2f.sub(at,socket,at);
    }

    Vector2f attackDestination(ShipAPI candidate,float facing){
        Vector2f shield=shieldDestination(candidate,facing);
        if(shield!=null)return shield;
        if(partGrip==null || candidate==null)return null;
        Vector2f destination=partGrip.destination(candidate,doubleGripFrame,facing,pilot);
        if(destination!=null)beginContactEffects(candidate);
        return destination;
    }

    boolean latch(ShipAPI candidate, float facing) {
        target = candidate;
        if (target == null || targetLost()) return false;
        Vector2f anchor = hand(contact, facing);
        Vector2f displacement = Vector2f.sub(anchor, target.getLocation(), null);
        shieldGrip=!quickGrip && !sideThrow && WolfShieldRip.near(target,anchor,5f);
        if(shieldGrip){
            WolfShieldRip.gripLight(engine,target,anchor);
        }else if(partGrip!=null){
            Vector2f destination=attackDestination(candidate,facing);
            if(destination==null || Vector2f.sub(destination,pilot.getLocation(),null).lengthSquared()>1f)return false;
        }else if(WolfAim.hullGapSquared(target,anchor,displacement.lengthSquared(),target.getCollisionRadius())>16f)return false;
        offset.set(rotate(displacement.x, displacement.y, -target.getFacing()));
        float pilotMass=Math.max(1f,pilot.getMass()), targetMass=Math.max(1f,target.getMass());
        targetShare=target.isStation() || target.isStationModule() ? 0f : pilotMass/(pilotMass+targetMass);
        if(cannonThrow || shieldGrip)targetShare=0f;
        WolfSound.CLAMP.play(pilot);
        madeContact=attached=attempted=true;
        if(!shieldGrip)WolfMeleeContact.hit(engine,target,anchor,65f,false,WolfMeleeContact.Kind.CLAW);
        if(!shieldGrip)beginContactEffects(candidate);
        return true;
    }

    private void beginContactEffects(ShipAPI candidate) {
        if (partGrip!=null && candidate!=null && contactHull==null) {
            contactHull=candidate;
            pilot.addListener(this);
        }
    }

    @Override public String modifyDamageDealt(Object source,CombatEntityAPI victim,DamageAPI damage,Vector2f point,boolean shieldHit) {
        // Only suppress collision hits generated by the two hulls being pinned together.
        if (victim==contactHull && source==null && !shieldHit && damage.getType()==DamageType.KINETIC) {
            damage.getModifier().modifyMult("moci.wolf.bracedContact",0f);
            return "moci.wolf.bracedContact";
        }
        return null;
    }

    private void endContactEffects() {
        if(contactHull==null) return;
        pilot.removeListener(this);
        contactHull=null;
    }

    private Vector2f hand(float tick, float facing) {
        int index = (int)tick;
        int next = Math.min(index + 1, points.length - 1);
        float blend = tick - index;
        float localX = points[index][0] + blend * (points[next][0] - points[index][0]);
        float localY = points[index][1] + blend * (points[next][1] - points[index][1]);
        Vector2f result = rotate(localX, localY, facing - 90f);
        return result.translate(pilot.getLocation().x, pilot.getLocation().y);
    }

    static Vector2f rotate(float localX, float localY, float angle) {
        double radians = Math.toRadians(angle);
        return new Vector2f((float)(localX*Math.cos(radians) - localY*Math.sin(radians)),
            (float)(localX*Math.sin(radians) + localY*Math.cos(radians)));
    }

    private Vector2f clawContact(float tick, float facing, Vector2f path) {
        int frame = (int)tick, next = Math.min(frame+1, tips.length-1);
        float fraction = tick-frame;
        for (int digit = 0; digit < tips[frame].length; digit++) {
            float[] from = tips[frame][digit], to = tips[next][digit];
            Vector2f tip = rotate(from[0] + fraction*(to[0]-from[0]), from[1] + fraction*(to[1]-from[1]), facing-90f);
            tip.translate(pilot.getLocation().x, pilot.getLocation().y);
            float distance = Vector2f.sub(tip, target.getLocation(), null).lengthSquared();
            if (WolfAim.hullGapSquared(target, tip, distance, target.getCollisionRadius()) <= 1f ||
                    WolfClawSurface.componentAt(target,tip)!=null) {
                path.set(rotate(to[0]-from[0],to[1]-from[1],facing-90f));
                if(path.lengthSquared()<.0001f)path.set(rotate(1f,0f,facing));
                return tip;
            }
        }
        return null;
    }

    private Vector2f atAnchor(float x, float y, int frame, float facing, Vector2f anchor) {
        return rotate(x-points[frame][0], y-points[frame][1], facing-90f).translate(anchor.x, anchor.y);
    }

    private void throwTarget(float facing) {
        Vector2f direction = Vector2f.sub(target.getLocation(), pilot.getLocation(), null);
        if (direction.lengthSquared() < 1f) direction = rotate(1f, 0f, facing);
        direction.normalise();
        float ratio=Math.max(1f,pilot.getMass())/Math.max(1f,target.getMass());
        float speed=throwSpeed*Math.min(1.15f,ratio);
        Vector2f relative = Vector2f.sub(target.getVelocity(), pilot.getVelocity(), null);
        float impulse = Math.min(speed, Math.max(0f, speed - Vector2f.dot(relative, direction)));
        if (targetShare>0f) target.getVelocity().translate(direction.x*impulse,direction.y*impulse);
        // The pilot releases its brace and pushes away to make room for the follow-up shots.
        float pushOff=Math.min(80f,impulse/ratio);
        pilot.getVelocity().translate(-direction.x*pushOff,-direction.y*pushOff);
    }

    private void tearFlash(Vector2f anchor, float facing) {
        engine.addHitParticle(anchor, target.getVelocity(), 7f, .67f, .065f, new Color(237, 206, 156));
        if (tearAxis == null) return;
        Vector2f axis = rotate(tearAxis.x, tearAxis.y, facing-90f);
        Color warm = new Color(246, 159, 77);
        for (int side : new int[]{-1,1}) {
            for (int i=0;i<2;i++) {
                float speed = side*(49+22*i);
                float spread = (i-1)*24;
                Vector2f drift = new Vector2f(target.getVelocity());
                drift.translate(speed*axis.x-spread*axis.y, speed*axis.y+spread*axis.x);
                engine.addHitParticle(anchor, drift, 2.4f-i*.4f, .72f, .075f+i*.015f, warm);
            }
        }
    }

    private void rakeFlash(Vector2f point, Vector2f path, int stroke, float removed) {
        if (partGrip != null) {
            float heading = (float)Math.toDegrees(Math.atan2(path.y, path.x));
            WolfGripEffects.metalBurst(engine, point, target.getVelocity(), heading, 2);
            return;
        }
        WolfGripEffects.clawHit(engine,target,point,path,removed);
        if (tearAxis==null) return;
        path.normalise();
        for(int i=0;i<2+stroke/2;i++) {
            float along=42+15*i, cross=(i%2==0?1:-1)*(10+2*i);
            Vector2f drift=new Vector2f(target.getVelocity());
            drift.translate(along*path.x-cross*path.y,along*path.y+cross*path.x);
            engine.addHitParticle(point,drift,2f+.2f*stroke,.72f,.065f+.009f*i,new Color(247,202,140));
        }
    }

    private boolean targetLost() {
        return !WolfAim.solidEnemy(pilot,target) || !engine.isEntityInPlay(target);
    }

    private void pin(Vector2f anchor,float facing) {
        Vector2f correction;
        if (partGrip!=null && !shieldGrip) {
            Vector2f destination=attackDestination(target,facing);
            if (destination==null) return;
            correction=Vector2f.sub(pilot.getLocation(),destination,null);
        } else {
            Vector2f socket=rotate(offset.x,offset.y,target.getFacing());
            Vector2f.add(socket,target.getLocation(),socket);
            correction=Vector2f.sub(anchor,socket,null);
        }
        if(forwardThrow){
            target.getLocation().translate(correction.x,correction.y);
            target.getVelocity().set(pilot.getVelocity());
            return;
        }
        float pilotX=-(1f-targetShare)*correction.x, pilotY=-(1f-targetShare)*correction.y;
        pilot.getLocation().translate(pilotX,pilotY);
        anchor.translate(pilotX,pilotY);
        target.getLocation().translate(targetShare*correction.x,targetShare*correction.y);
    }

    void advance(float tick, float facing, Vector2f gaze) {
        if (target == null) return;
        if (torn && !attached && partGrip != null) {
            partGrip.sweepSmoke(tick,engine,pilot,facing);
            partGrip.advance(tick,engine,pilot,facing);
            return;
        }
        if (targetLost()) { clear(); return; }
        if (!attempted && tick >= contact) {
            attempted = true;
            if (tick >= release) { clear(); return; }
            if (!latch(target, facing)) { clear(); return; }
        }
        if (attached) {
            // Keep both hulls moving with their incoming momentum through the hold.
            // Native hull separation would otherwise push the pilot away every tick.
            if (steadyGrip) {
                Vector2f p=pilot.getVelocity(), t=target.getVelocity();
                float vx=t.x+targetShare*(p.x-t.x), vy=t.y+targetShare*(p.y-t.y);
                p.set(vx,vy);
                t.set(vx,vy);
            }
            Vector2f anchor = hand(Math.min(tick, release), facing);
            pin(anchor,facing);
            if (partGrip != null && !shieldGrip) partGrip.sweepSmoke(tick,engine,pilot,facing);
            if(shieldGrip && !torn && !WolfShieldRip.near(target,anchor,12f)){clear();return;}
            for (int stroke = lastStroke + 1; !shieldGrip && stroke < windows.length; stroke++) {
                if (tick >= windows[stroke][0] && tick < windows[stroke][1]) {
                    Vector2f path=new Vector2f();
                    Vector2f contactPoint = clawContact(tick, facing, path);
                    if (contactPoint == null) continue;
                    lastStroke = stroke;
                    if (partGrip != null) WolfGripEffects.contactGlow(engine,target,contactPoint);
                    float removed=WolfArmorWear.hit(engine,pilot,target,contactPoint,path,rakeDamage[stroke],damageType);
                    rakeFlash(contactPoint,path,stroke,removed);
                    if (targetLost()) { clear(); return; }
                    break;
                }
            }
            gaze.set(anchor);
            if(quickGrip || sideThrow){
                if(cannonThrow)pursuit.advance(tick,facing,target);
                if(tick>=release){
                    if(sideThrow){
                        Vector2f side=rotate(throwSign,0,facing-90f);
                        if(!cannonThrow)target.getVelocity().translate(side.x*140f,side.y*140f);
                        float kick=cannonThrow?76f:28f;
                        pilot.getVelocity().translate(-side.x*kick,-side.y*kick);
                    }
                    clear();
                }
                return;
            }
            if (!checkedBoth && tick >= doubleGripFrame) {
                checkedBoth = true;
                Vector2f other = atAnchor(secondaryGrip.x, secondaryGrip.y, doubleGripFrame, facing, anchor);
                float distance = Vector2f.sub(other, target.getLocation(), null).lengthSquared();
                if(shieldGrip) {
                    heldBoth=WolfShieldRip.near(target,other,26f);
                    if(heldBoth)WolfShieldRip.gripLight(engine,target,other);
                } else {
                    heldBoth=partGrip!=null ? partGrip.selected() : WolfAim.hullGapSquared(target,other,distance,target.getCollisionRadius())<=16f;
                    if(heldBoth)WolfMeleeContact.flash(engine,other,target.getVelocity(),.48f,1f);
                }
            }
            if(heldBoth && shieldGrip && tick<tearFrame){
                Vector2f other=atAnchor(secondaryGrip.x,secondaryGrip.y,(int)tick,facing,anchor);
                WolfShieldContest.previewEasy(engine,pilot,target,anchor,anchor,other,
                        (tick-doubleGripFrame)/Math.max(1f,tearFrame-doubleGripFrame),this);
            }
            if (heldBoth && !shieldGrip && partGrip!=null && tick<tearFrame)
                partGrip.charge(engine,pilot,(tick-doubleGripFrame)/(tearFrame-doubleGripFrame));
            if (heldBoth && !torn && tick >= tearFrame) {
                if(shieldGrip){
                    torn=WolfShieldContest.grasp(engine,pilot,target,anchor,WolfShieldRip.OVERLOAD_SECONDS,this);
                    clear();
                    return;
                }
                if (partGrip != null) {
                    torn = partGrip.detach(engine,tick,facing,pilot);
                    if(torn){
                        WolfMeleeContact.hit(engine,target,partGrip.breakPoint(),tearDamage,false,WolfMeleeContact.Kind.CLAW);
                        tearFlash(partGrip.breakPoint(),facing);
                    }
                } else {
                    torn = true;
                    tearFlash(anchor, facing);
                    Vector2f pull=Vector2f.sub(pilot.getLocation(),anchor,null);
                    WolfArmorWear.hit(engine,pilot,target,anchor,pull,tearDamage,damageType,true);
                }
            }
            if (tick >= release) {
                attached = false;
                if(partGrip==null)endContactEffects();
                if (!torn || targetLost()) { clear(); return; }
                if (partGrip != null) { partGrip.advance(tick,engine,pilot,facing); return; }
                throwTarget(facing);
            }
        }
        if (torn && !attached) {
            gaze.set(target.getLocation());
            pursuit.advance(tick, facing, target);
        }
    }
}
