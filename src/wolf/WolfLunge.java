package wolf;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

final class WolfLunge {
    private static final String SPEED_MOD = "moci.wolf.grab.lunge";
    private final CombatEngineAPI engine;
    private final ShipAPI pilot;
    private final float windup, travel, distance, reachTime;
    private final Vector2f reach;
    private final boolean sweptGrip, sideChase;
    private final Vector2f hullContact=new Vector2f();
    private float latchFacing;
    private Vector2f axis;
    private ShipAPI selected;
    private float age, boost, baseSpeed;
    private float swingTime;
    boolean seeking, recovering;

    WolfLunge(CombatEngineAPI engine, ShipAPI pilot, JSONObject clip) throws JSONException {
        this.engine = engine;
        this.pilot = pilot;
        JSONObject config = clip.getJSONObject("lunge");
        windup = (float)config.getDouble("windupMs") / 1000f;
        travel = (float)config.getDouble("travelMs") / 1000f;
        distance = (float)config.getDouble("distance");
        sideChase="quickGrip".equals(clip.optString("role"));
        sweptGrip = config.optBoolean("sweptGrip", false);
        int frame = clip.getInt("gripFrame");
        reachTime = frame * clip.getInt("frameMs") / 1000f;
        JSONArray point = clip.getJSONArray("gripPoints").getJSONArray(frame);
        reach = new Vector2f((float)point.getDouble(0), (float)point.getDouble(1));
    }

    void begin(WolfAim aim,float contactFacing) {
        stop();
        seeking = true;
        selected = aim.target;
        axis = WolfGrip.rotate(1f, 0f, aim.heading);
        latchFacing=contactFacing;
        if(sideChase && selected!=null){
            // Pick the first surface on the approach ray and carry it in hull space.
            float hi=Vector2f.sub(selected.getLocation(),pilot.getLocation(),null).length();
            Vector2f ray=hi>.001f?Vector2f.sub(pilot.getLocation(),selected.getLocation(),null):new Vector2f(-axis.x,-axis.y);
            ray.normalise();
            float radius=Math.max(selected.getCollisionRadius()*1.5f,1);
            var bounds=selected.getExactBounds();
            float along=Float.NEGATIVE_INFINITY;
            if(bounds!=null){
                bounds.update(selected.getLocation(),selected.getFacing());
                for(var edge:bounds.getSegments()){
                    Vector2f a=Vector2f.sub(edge.getP1(),selected.getLocation(),null);
                    Vector2f b=Vector2f.sub(edge.getP2(),selected.getLocation(),null);
                    float ca=a.x*ray.y-a.y*ray.x, cb=b.x*ray.y-b.y*ray.x;
                    if(ca*cb>0 || Math.abs(ca-cb)<.0001f)continue;
                    float u=ca/(ca-cb);
                    float dist=(a.x+(b.x-a.x)*u)*ray.x+(a.y+(b.y-a.y)*u)*ray.y;
                    along=Math.max(along,dist);
                }
            }
            if(!Float.isFinite(along))along=radius/1.5f;
            ray.scale(Math.max(0,along-2f));
            hullContact.set(WolfGrip.rotate(ray.x,ray.y,-selected.getFacing()));
        }
        age = swingTime = 0f;
    }

    void coast() {
        if (boost <= 0f) return;
        Vector2f velocity = pilot.getVelocity();
        float excess = Math.max(0f, Vector2f.dot(velocity, axis) - baseSpeed);
        float remove = Math.min(boost, excess);
        velocity.translate(-axis.x*remove, -axis.y*remove);
        pilot.getMutableStats().getMaxSpeed().unmodify(SPEED_MOD);
        boost = 0f;
    }

    void stop() { coast(); seeking = recovering = false; selected = null; }
    float contactTick(float step){return reachTime/step;}
    float maximumDelay() { return windup+travel; }

    private float traveled(float elapsed) {
        float phase = Math.min(1f, Math.max(0f, (elapsed-windup)/travel));
        return distance * phase * phase * (3f-2f*phase);
    }

    private float swingTimeAtHull(float amount, Vector2f palm) {
        if (selected == null || !selected.isAlive()) return Math.min(age, reachTime);
        float center = Vector2f.sub(selected.getLocation(), palm, null).lengthSquared();
        float gap = (float)Math.sqrt(WolfAim.hullGapSquared(selected, palm, center, selected.getCollisionRadius()));
        return swingTimeAtDistance(amount, Math.max(0f, gap - 4f));
    }

    private float swingTimeAtDistance(float amount, float gap) {
        // Invert the same dash curve used for movement. Spread the whole arm swing
        // over the approach, including its windup while the hull is still distant.
        float contactDistance = traveled(age) + gap;
        float lo = windup, hi = windup + travel;
        for (int i = 0; i < 10; i++) {
            float mid = (lo + hi) * .5f;
            if (traveled(mid) < contactDistance) lo = mid;
            else hi = mid;
        }
        float desired = reachTime * Math.min(1f, age / Math.max(hi, reachTime));
        swingTime = Math.max(swingTime, Math.min(desired, swingTime + amount * 1.25f));
        return swingTime;
    }

    private float approachMount(float amount, float facing, WolfGrip grip, float planned) {
        if (selected.isAlive() && !selected.isPhased() && engine.isEntityInPlay(selected)) {
            Vector2f destination = grip.attackDestination(selected, facing);
            if (destination != null) {
                Vector2f remaining = Vector2f.sub(destination, pilot.getLocation(), null);
                float gap = remaining.length();
                float stride = Math.min(gap, planned);
                swingTimeAtDistance(amount, gap);
                if (gap > 0f) pilot.getLocation().translate(remaining.x * stride / gap, remaining.y * stride / gap);
                if (gap - stride <= .01f && age >= reachTime && grip.latch(selected, facing)) {
                    seeking = false;
                    return reachTime;
                }
                if (age < windup + travel) return swingTime;
            }
        }
        seeking = false;
        recovering = true;
        age = swingTime;
        grip.clear();
        return age;
    }

    private float chaseContact(float amount,WolfGrip grip,float planned){
        if(selected!=null && selected.isAlive() && !selected.isPhased() && engine.isEntityInPlay(selected)){
            Vector2f hand=WolfGrip.rotate(reach.x,reach.y,latchFacing-90f);
            Vector2f spot=WolfGrip.rotate(hullContact.x,hullContact.y,selected.getFacing());
            Vector2f remaining=Vector2f.sub(selected.getLocation(),pilot.getLocation(),null);
            remaining.translate(spot.x-hand.x,spot.y-hand.y);
            float gap=remaining.length();
            swingTimeAtDistance(amount,gap);
            float stride=Math.min(gap,planned);
            if(gap>.001f)pilot.getLocation().translate(remaining.x*stride/gap,remaining.y*stride/gap);
            if(gap-stride<=.5f && age>=reachTime && grip.latch(selected,latchFacing)){
                seeking=false;
                return reachTime;
            }
            if(age<windup+travel)return swingTime;
        }
        seeking=false;recovering=true;age=swingTime;grip.clear();
        return age;
    }

    float forwardStep;

    float advance(float amount, float facing, WolfGrip grip) {
        Vector2f origin = pilot.getLocation();
        float x = origin.x, y = origin.y;
        float playhead = advanceMotion(amount, facing, grip);
        // Boost is consumed by the engine after this update; other lunges move the root directly.
        forwardStep = (origin.x - x) * axis.x + (origin.y - y) * axis.y + boost * amount;
        return playhead;
    }

    private float advanceMotion(float amount, float facing, WolfGrip grip) {
        coast();
        if (recovering) {
            age -= amount;
            return age;
        }
        age += amount;
        float poseTime = Math.min(age, reachTime);
        Vector2f palm = Vector2f.add(pilot.getLocation(), WolfGrip.rotate(reach.x, reach.y, facing-90f), null);
        float planned = traveled(age + amount) - traveled(age);
        if(sideChase)return chaseContact(amount,grip,planned);
        if (grip.partGrip != null || grip.shieldDestination(selected,facing)!=null) {
            if (selected == null) selected = WolfAim.pick(engine, pilot, palm, planned + 4f);
            if (selected != null) return approachMount(amount, facing, grip, planned);
        }
        if (sweptGrip) poseTime = swingTimeAtHull(amount, palm);
        boolean ready = age >= reachTime && reachTime - poseTime <= amount;
        if (sweptGrip && ready && selected!=null && selected.isAlive()) {
            Vector2f probe=new Vector2f(palm);
            float radius=selected.getCollisionRadius();
            for (float d=0;d<=planned;d+=1f) {
                probe.set(palm.x+axis.x*d,palm.y+axis.y*d);
                float center=Vector2f.sub(probe,selected.getLocation(),null).lengthSquared();
                if (center>(radius+4)*(radius+4) || WolfAim.hullGapSquared(selected,probe,center,radius)>16f) continue;
                pilot.getLocation().translate(axis.x*d,axis.y*d);
                if (grip.latch(selected,facing)) {seeking=false;return reachTime;}
                pilot.getLocation().translate(-axis.x*d,-axis.y*d);
            }
        }
        for (ShipAPI ship : engine.getShips()) {
            if (selected != null && ship != selected || ship.getOwner() != 1-pilot.getOwner() || !ship.isAlive() || ship.isHulk() || ship.isPhased() || ship.isPiece() || ship.isExpired() || !engine.isEntityInPlay(ship)) continue;
            Vector2f delta = Vector2f.sub(ship.getLocation(), palm, null);
            float radius = ship.getCollisionRadius();
            if (delta.lengthSquared() > (radius+planned+5f)*(radius+planned+5f)) continue;
            float gap = (float)Math.sqrt(WolfAim.hullGapSquared(ship, palm, delta.lengthSquared(), radius));
            if (grip.partGrip == null && gap <= 4f && ready && grip.latch(ship, facing)) {
                seeking = false;
                return reachTime;
            }
            if (Vector2f.dot(delta, axis) >= 0f) planned = Math.min(planned, gap);
        }
        if (age >= windup+travel) {
            seeking = false;
            recovering = true;
            age = poseTime;
            grip.clear();
        } else if (sweptGrip) {
            pilot.getLocation().translate(axis.x*planned,axis.y*planned);
        } else if (amount > 0f && planned > 0f) {
            boost = planned/amount;
            Vector2f velocity = pilot.getVelocity();
            baseSpeed = Vector2f.dot(velocity, axis);
            pilot.getMutableStats().getMaxSpeed().modifyFlat(SPEED_MOD, boost);
            velocity.translate(axis.x*boost, axis.y*boost);
        }
        return poseTime;
    }
}
