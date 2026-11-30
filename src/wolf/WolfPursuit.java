package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

final class WolfPursuit {
    private final ShipAPI pilot;
    private final CombatEngineAPI engine;
    private final String weaponId;
    private final float damage;
    private final float[][][] sockets;
    private final int[] timing = new int[4];
    private final int[][] shots;
    private final float[][] aimWeights;
    private final float[][] aimRecoil;
    // Signed muzzle drift is sampled once per round and blended while the arm resets.
    private final float[] spread;
    private WeaponAPI gun;
    private int nextShot;
    boolean trackCenter, braced;
    final float[] correction = new float[2];
    final Vector2f[] pivots = {new Vector2f(), new Vector2f()};

    WolfPursuit(CombatEngineAPI engine, ShipAPI pilot, JSONObject clip) throws JSONException {
        this.engine = engine;
        this.pilot = pilot;
        weaponId = clip.getString("weaponId");
        damage = (float)clip.getDouble("shotDamage");
        for (int index = 0; index < timing.length; index++) timing[index] = clip.getJSONArray("trackFrames").getInt(index);
        JSONArray rig = clip.getJSONArray("gunRig");
        JSONArray weights = clip.optJSONArray("aimWeights");
        aimWeights = weights == null ? null : new float[rig.length()][2];
        JSONArray recoil = clip.optJSONArray("aimRecoil");
        aimRecoil = recoil == null ? null : new float[rig.length()][2];
        sockets = new float[rig.length()][2][5];
        for (int frame = 0; frame < rig.length(); frame++) {
            for (int side = 0; side < 2; side++) {
                if (weights != null) aimWeights[frame][side]=(float)weights.getJSONArray(frame).getDouble(side);
                if (recoil != null) aimRecoil[frame][side]=(float)recoil.getJSONArray(frame).getDouble(side);
                JSONArray data = rig.getJSONArray(frame).getJSONArray(side);
                for (int field = 0; field < 5; field++) sockets[frame][side][field] = (float)data.getDouble(field);
            }
        }
        JSONArray schedule = clip.getJSONArray("shots");
        shots = new int[schedule.length()][2];
        spread = new float[shots.length];
        for (int index = 0; index < shots.length; index++) {
            shots[index][0] = schedule.getJSONArray(index).getInt(0);
            shots[index][1] = schedule.getJSONArray(index).getInt(1);
        }
    }

    void reset() {
        nextShot=0;
        correction[0]=correction[1]=0f;
        if(aimRecoil==null)return;
        var random=java.util.concurrent.ThreadLocalRandom.current();
        for(int side=0;side<2;side++){
            int count=0;
            for(int i=0;i<shots.length;i++){
                if(shots[i][1]!=side)continue;
                float bias=switch(count++%3){case 0 -> 1.8f;case 1 -> 4.8f;default -> 7.1f;};
                spread[i]=(side==0?1:-1)*(bias+random.nextFloat()*1.6f-.8f);
            }
        }
    }

    private float drift(float tick,int side){
        int previous=-1;
        for(int i=0;i<shots.length;i++){
            if(shots[i][1]!=side)continue;
            if(tick<=shots[i][0]){
                float from=previous<0?0:spread[previous];
                float start=previous<0?timing[0]:shots[previous][0];
                float u=smooth((tick-start)/Math.max(1,shots[i][0]-start));
                return from+(spread[i]-from)*u;
            }
            previous=i;
        }
        return previous<0?0:spread[previous];
    }

    private static float smooth(float value) {
        float clamped = Math.min(1f, Math.max(0f, value));
        return clamped * clamped * (3f - 2f * clamped);
    }

    private Vector2f localToWorld(float localX, float localY, float facing) {
        return Vector2f.add(WolfGrip.rotate(localX, localY, facing - 90f), pilot.getLocation(), null);
    }

    private static float bearing(Vector2f direction) {
        return (float)Math.toDegrees(Math.atan2(direction.y, direction.x));
    }

    private Vector2f cannonAim(ShipAPI target,Vector2f cursor){
        if(cursor!=null){
            for(var engine:target.getEngineController().getShipEngines()){
                Vector2f p=engine.getLocation();
                float r=Math.max(4f,engine.getEngineSlot().getWidth()*.5f);
                if(Math.hypot(cursor.x-p.x,cursor.y-p.y)<=r)return cursor;
            }
        }
        return WolfClawSurface.aim(target,cursor);
    }

    private float align(float tick, int side, ShipAPI target, float facing, Vector2f muzzle) {
        float index = Math.min(sockets.length-1, Math.max(0f, tick-timing[0]));
        float[] first = sockets[(int)index][side], second = sockets[Math.min((int)index+1, sockets.length-1)][side];
        float[] pose = new float[5];
        for (int field = 0; field < pose.length; field++) pose[field] = first[field] + (second[field]-first[field])*(index-(int)index);
        pivots[side].set(pose[0], pose[1]);
        Vector2f pivot = localToWorld(pose[0], pose[1], facing);
        Vector2f rest = WolfGrip.rotate(pose[2]-pose[0], pose[3]-pose[1], facing-90f);
        Vector2f aimPoint = target == null ? pilot.getMouseTarget()
                : trackCenter || braced ? target.getLocation() : cannonAim(target,pilot.getMouseTarget());
        boolean aimingPart=target!=null && aimPoint!=null && Vector2f.sub(aimPoint,target.getLocation(),null).lengthSquared()>36f;
        if (aimPoint == null) aimPoint = Vector2f.add(pilot.getLocation(),WolfGrip.rotate(500f,0f,facing),null);
        Vector2f relative = target == null ? new Vector2f() : Vector2f.sub(target.getVelocity(), pilot.getVelocity(), null);
        float barrel = facing + pose[4], turn = 0f;
        float weight = smooth((tick-timing[0])/(timing[1]-timing[0])) * smooth((timing[3]-tick)/(timing[3]-timing[2]));
        if (aimWeights != null) {
            int i=(int)index;
            weight=aimWeights[i][side]+(index-i)*(aimWeights[Math.min(i+1,aimWeights.length-1)][side]-aimWeights[i][side]);
        }
        if(braced && side==0 && target!=null)
            weight=smooth((tick-timing[0])/Math.max(1,timing[1]-timing[0]));
        float speed = Math.max(1f, gun.getProjectileSpeed());
        for (int iteration = 0; iteration < 5; iteration++) {
            Vector2f.add(pivot, WolfGrip.rotate(rest.x, rest.y, turn), muzzle);
            Vector2f gap = Vector2f.sub(aimPoint, muzzle, null);
            double closing = Vector2f.dot(gap, relative);
            double discriminant = closing*closing + (speed*speed-relative.lengthSquared())*gap.lengthSquared();
            double divisor = Math.sqrt(Math.max(0, discriminant)) - closing;
            float lead = divisor > .001 ? (float)Math.min(gun.getRange()/speed, gap.lengthSquared()/divisor) : 0f;
            float desired = bearing(gap.translate(relative.x*lead, relative.y*lead));
            turn = weight * ((desired-barrel+900f)%360f-180f);
            if(braced)turn=Math.max(-28f,Math.min(28f,turn));
        }
        // Recoil is relative to the tracked firing line; the next round starts on aim again.
        if (aimRecoil != null) {
            int i = (int)index;
            float from = aimRecoil[i][side];
            float to = aimRecoil[Math.min(i+1, aimRecoil.length-1)][side];
            float scatter=drift(tick,side)*(aimingPart?.36f:1f);
            if(trackCenter && target!=null){
                float distance=Vector2f.sub(target.getLocation(),muzzle,null).length();
                float margin=(float)Math.toDegrees(Math.atan2(target.getCollisionRadius()*.18f,Math.max(1f,distance)));
                scatter=Math.max(-margin,Math.min(margin,scatter));
            }
            turn += weight * (from + (to-from)*(index-i) + scatter);
        }
        correction[side] = turn;
        Vector2f.add(pivot, WolfGrip.rotate(rest.x, rest.y, turn), muzzle);
        return barrel+turn;
    }

    int nextShotFrame(){
        return nextShot<shots.length?shots[nextShot][0]:Integer.MAX_VALUE;
    }

    void advance(float tick, float facing, ShipAPI target) {
        if (tick < timing[0]) return;
        if (gun == null) {
            gun = engine.createFakeWeapon(pilot, weaponId);
        }
        Vector2f muzzle = new Vector2f();
        while (nextShot < shots.length && tick >= shots[nextShot][0]) {
            int[] shot = shots[nextShot++];
            float angle = align(shot[0], shot[1], target, facing, muzzle);
            CombatEntityAPI shell = engine.spawnProjectile(pilot, gun, weaponId, new Vector2f(muzzle), angle, pilot.getVelocity());
            if (shell instanceof DamagingProjectileAPI projectile) {
                projectile.setDamageAmount(damage*WolfImpactResponse.CANNON_DAMAGE_MULT);
                WolfShellContact.track(engine,projectile);
            }
            WolfMountedCannons.flash(engine, pilot, gun, muzzle, angle);
            if (Global.getSoundPlayer() != null) Global.getSoundPlayer().playSound("light_mortar_fire", 1f, 1f, muzzle, pilot.getVelocity());
        }
        for (int side = 0; side < 2; side++) align(tick, side, target, facing, muzzle);
    }
}
