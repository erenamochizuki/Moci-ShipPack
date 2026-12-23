package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicRender;

final class WolfClawBlur {
    // Sample the original moving layers over a short shutter interval.
    private final WolfArmExposure exposure = new WolfArmExposure();
    private final float[] path = new float[WolfArmExposure.SAMPLES * 4];
    private static final int CAPACITY=24;
    private final float[][] history;
    private final float[] times=new float[CAPACITY];
    private final float[][] speeds=new float[CAPACITY][2];
    private final int[] palms={-1,-1};
    private final int[] sides;
    private final boolean wholeBody,weaponOnly;
    private final int hammerShaft;
    private final float freeSwingSmear;
    private final float shutterTime, maxSmear;
    private Vector2f liveOrigin;
    private int latest,count;
    private float rootX,rootY,rootDx,rootDy,invDt;
    private boolean chargedSwing;
    private float exposureAge=Float.POSITIVE_INFINITY,hammerLoad;

    private final float[][][] frames;
    private final float[][] seam;
    private final float width;
    private final Color tint;
    private final SpriteAPI[] brushes;

    WolfClawBlur(JSONObject clip, int[] sides) throws JSONException {
        this.sides=sides;
        weaponOnly=clip.optBoolean("weaponBlurOnly",false);
        wholeBody=clip.optBoolean("wholeBodyMotionBlur", false);
        // A fast hammer head covers much more ground than a fingertip in one exposure.
        JSONObject swing=clip.optJSONObject("hammerSwing");
        boolean hammer=swing!=null;
        boolean throwing=clip.optBoolean("throwExposure",false);
        JSONObject style = clip.getJSONObject("blur");
        freeSwingSmear=weaponOnly?(float)style.optDouble("weaponSmear",13):throwing?52f:hammer?(float)swing.optDouble("freeSwingSmear",14f):14f;
        JSONObject grip=clip.optJSONObject("shaftGrip");
        hammerShaft=(hammer || throwing) && grip!=null ? grip.optInt("shaft",-1) : -1;
        shutterTime=weaponOnly ? (float)style.optDouble("weaponShutterSeconds",.010) : throwing ? .033f : hammer ? .023f : wholeBody ? .016f : .019f;
        maxSmear=throwing ? 28f : hammer ? 34f : 18f;
        history=new float[CAPACITY][sides.length*3];
        JSONArray parts=clip.getJSONArray("parts");
        for(int i=0;i<parts.length();i++){
            if(sides[i]>=0 && parts.getJSONObject(i).getString("file").endsWith("_palm.png"))palms[sides[i]]=i;
        }

        JSONArray grips=clip.optJSONArray("maceHands");
        if(grips!=null)for(int side=0;side<2;side++)palms[side]=grips.getJSONObject(side).getInt("palm");

        width = (float)style.getDouble("width");
        JSONArray color = style.getJSONArray("color");
        tint = new Color(color.getInt(0), color.getInt(1), color.getInt(2), color.getInt(3));
        JSONArray poses = clip.getJSONArray("blurFrames");
        frames = new float[poses.length()][][];
        for (int index = 0; index < frames.length; index++) frames[index] = readFrame(poses.getJSONArray(index));
        seam = readFrame(clip.getJSONArray("blurSeam"));
        brushes = new SpriteAPI[seam.length];
        for (int digit = 0; digit < brushes.length; digit++) brushes[digit] = Global.getSettings().getSprite(WolfClawStrike.ROOT + "strike/blur.png");
    }

    // Greatsword frames already include both arms, the blade and the travelling tail.
    WolfClawBlur(int parts) {
        history = new float[CAPACITY][parts * 3];
        sides = null;
        wholeBody = true;
        weaponOnly = false;
        hammerShaft = -1;
        shutterTime = .011f;
        maxSmear = 12f;
        width = freeSwingSmear = 0f;
        tint = Color.WHITE;
        frames = null;
        seam = null;
        brushes = null;
    }

    void clear(){count=0;}

    // The paired rake clips use the same ordered sprite rig. Keep only the
    // outgoing shutter samples, with their actual render times and positions.
    void copyRecent(WolfClawBlur previous){
        count=Math.min(previous.count,4);
        latest=count==0?0:count-1;
        for(int i=0;i<count;i++){
            int j=(previous.latest-count+1+i+CAPACITY)%CAPACITY;
            System.arraycopy(previous.history[j],0,history[i],0,history[i].length);
            System.arraycopy(previous.speeds[j],0,speeds[i],0,2);
            times[i]=previous.times[j];
        }
        liveOrigin=previous.liveOrigin;
        rootX=previous.rootX;rootY=previous.rootY;
        rootDx=previous.rootDx;rootDy=previous.rootDy;invDt=previous.invDt;
    }

    void capture(float dt, ShipAPI ship, float[] world,float exposureAge,float hammerLoad,boolean chargedSwing){
        this.chargedSwing=chargedSwing;
        this.hammerLoad=hammerLoad;
        this.exposureAge=exposureAge;
        if(count>0 && dt<=0f)return;
        float dx=ship.getLocation().x-rootX, dy=ship.getLocation().y-rootY;
        if(dt>.10f || dx*dx+dy*dy>80f*80f)clear();
        int old=latest;
        latest=(old+1)%CAPACITY;
        times[latest]=count==0?0f:times[old]+dt;
        invDt = dt > 0f ? 1f / dt : 0f;
        for(int side=0;side<2;side++){
            int p=palms[side]*3;
            float speed=0f;
            if(count>0 && p>=0){
                speed=(float)Math.hypot(world[p]-history[old][p]-dx,world[p+1]-history[old][p+1]-dy) * invDt;
            }
            speeds[latest][side]=speed;
        }
        System.arraycopy(world,0,history[latest],0,world.length);
        count=Math.min(CAPACITY,count+1);
        rootDx=dx;rootDy=dy;
        liveOrigin=ship.getLocation();
        rootX=liveOrigin.x;
        rootY=liveOrigin.y;
    }

    // A clip captures the rig before the shared neck advances for the frame.
    void finishHeadSample(int offset, float[] world) {
        if (count > 0) System.arraycopy(world, offset, history[latest], offset, 3);
    }

    // Borrowed until the next part is drawn. Lens emission uses the head's exact shutter.

    boolean drawMovingPart(SpriteAPI sprite, int part, float lowRow, float highRow, Color color, float alpha) {
        return drawOffset(sprite,part,0,0,lowRow,highRow,color,alpha);
    }

    boolean drawOffset(SpriteAPI sprite,int part,float dx,float dy,float lowRow,float highRow,Color color,float alpha){
        return drawOffset(sprite,sprite.getTextureId(),part,dx,dy,0f,lowRow,highRow,color,alpha,Float.POSITIVE_INFINITY);
    }

    boolean drawCarried(SpriteAPI sprite,int texture,int hand,float x,float y,float angle,float alpha,float heldTime){
        int palm=palms[hand];
        if(count<2 || palm<0 || heldTime<=0f)return false;
        int p=palm*3;
        float[] now=history[latest];
        double basis=Math.toRadians(now[p+2]);
        float c=(float)Math.cos(basis),s=(float)Math.sin(basis);
        float dx=x-now[p],dy=y-now[p+1];
        return drawOffset(sprite,texture,palm,dx*c+dy*s,-dx*s+dy*c,angle-now[p+2],
            0f,1f,sprite.getColor(),alpha,heldTime);
    }

    boolean drawBlade(SpriteAPI sprite, int part, float low, float high, Color color, float alpha,
                      float release, boolean airborne) {
        float seconds = airborne ? .028f : .036f;
        float length = airborne ? 70f : 86f;
        return drawOffset(sprite, sprite.getTextureId(), part, 0, 0, 0, low, high, color, alpha,
                Float.POSITIVE_INFINITY, .002f + release * seconds, 3f + release * length);
    }

    private boolean drawOffset(SpriteAPI sprite,int texture,int part,float dx,float dy,float yaw,
                               float lowRow,float highRow,Color color,float alpha,float maxShutter){
        return drawOffset(sprite,texture,part,dx,dy,yaw,lowRow,highRow,color,alpha,maxShutter,shutterTime,maxSmear);
    }

    private boolean drawOffset(SpriteAPI sprite,int texture,int part,float dx,float dy,float yaw,
                               float lowRow,float highRow,Color color,float alpha,float maxShutter,
                               float seconds, float maxLength){
        if (count < 2 || invDt <= 0f || (weaponOnly && part!=hammerShaft) || (!wholeBody && sides[part]<0)) return false;
        int prior=(latest+CAPACITY-1)%CAPACITY,p=part*3;
        float[] a0=history[prior],b0=history[latest];
        float linear=(float)Math.hypot(b0[p]-a0[p]-(wholeBody?0f:rootDx),b0[p+1]-a0[p+1]-(wholeBody?0f:rootDy));
        float rotation=(float)Math.abs(Math.toRadians((b0[p+2]-a0[p+2]+540f)%360f-180f));
        float radius=Math.max(sprite.getWidth(),sprite.getHeight())*.5f+(float)Math.hypot(dx,dy);
        float speed=(linear+radius*rotation) * invDt;
        if (!wholeBody) speed=Math.max(speeds[latest][sides[part]],speed);
        if (speed < 55f) return false;
        float ramp = Math.min(1f,(speed-55f) * (1f / 230f));
        // On steel contact keep the head's current silhouette inside the blur footprint.
        float smear=maxLength;
        if(part==hammerShaft){
            float lift=Math.max(0f,Math.min(1f,(exposureAge-.035f) * (1f / .09f)));
            smear=2f+(freeSwingSmear-2f)*lift*lift*(3f-2f*lift);
            smear+=(.65f-smear)*hammerLoad;
            if(chargedSwing)smear=Math.max(smear,42f-21f*hammerLoad);
        }
        // Expose the rotating shaft for slightly longer than the hands on a fast free swing.
        float exposureTime=part==hammerShaft ? seconds+.008f*(1f-hammerLoad) : seconds;
        if(chargedSwing && part==hammerShaft)exposureTime*=1.45f;
        float shutter = Math.min(exposureTime,smear/speed) * ramp*ramp*(3f-2f*ramp);
        int oldest = (latest + CAPACITY - count + 1) % CAPACITY;
        shutter = Math.min(chargedSwing && part==hammerShaft?Float.POSITIVE_INFINITY:exposureAge,Math.min(maxShutter,Math.min(shutter,times[latest]-times[oldest])));
        if (shutter*speed < .4f) return false;
        int newer = latest, offset = part*3;
        float renderDx = wholeBody ? liveOrigin.x-rootX : 0f;
        float renderDy = wholeBody ? liveOrigin.y-rootY : 0f;
        float sampleInterval = shutter * (1f / WolfArmExposure.SAMPLES);
        for (int i = 0; i < WolfArmExposure.SAMPLES; i++) {
            float stamp = times[latest] - sampleInterval * (i + .5f);
            int older = (newer+CAPACITY-1)%CAPACITY;
            while (older != oldest && times[older] > stamp) {
                newer = older;
                older = (newer+CAPACITY-1)%CAPACITY;
            }
            float u = (stamp-times[older])/(times[newer]-times[older]);
            float[] a = history[older], b = history[newer];
            double angle = Math.toRadians(a[offset+2]+((b[offset+2]-a[offset+2]+540f)%360f-180f)*u);
            int tap = 4*i;
            path[tap] = mix(a[offset],b[offset],u)+renderDx;
            path[tap+1] = mix(a[offset+1],b[offset+1],u)+renderDy;
            float c=(float)Math.cos(angle),s=(float)Math.sin(angle);
            path[tap]+=dx*c-dy*s;
            path[tap+1]+=dx*s+dy*c;
            path[tap+2]=yaw==0f?c:(float)Math.cos(angle+Math.toRadians(yaw));
            path[tap+3]=yaw==0f?s:(float)Math.sin(angle+Math.toRadians(yaw));
        }
        return exposure.draw(sprite,texture,path,lowRow,highRow,color,alpha);
    }

    private static float[][] readFrame(JSONArray rows) throws JSONException {
        float[][] strokes = new float[rows.length()][5];
        for (int digit = 0; digit < strokes.length; digit++) {
            JSONArray values = rows.getJSONArray(digit);
            for (int column = 0; column < strokes[digit].length; column++) strokes[digit][column] = (float)values.getDouble(column);
        }
        return strokes;
    }

    private static float mix(float first, float second, float fraction) { return first + (second - first) * fraction; }

    void submit(ShipAPI ship, float facing, int frame, int following, float fraction, boolean atSeam) {
        if (ship.isDoNotRender() || ship.isDoNotRenderSprite()) return;
        double angle = Math.toRadians(facing - 90f);
        float cosine = (float)Math.cos(angle), sine = (float)Math.sin(angle);
        Vector2f origin = ship.getLocation();
        float alpha = Math.min(1f, ship.getCombinedAlphaMult()) * tint.getAlpha();
        float[][] current = atSeam ? seam : frames[frame];
        for (int digit = 0; digit < brushes.length; digit++) {
            float[] from = current[digit], to = frames[following][digit];
            float dx = mix(from[2], to[2], fraction), dy = mix(from[3], to[3], fraction);
            float length = (float)Math.hypot(dx, dy);
            int opacity = Math.round(alpha * mix(from[4], to[4], fraction));
            if (length < 1f || opacity <= 0) continue;
            float centerX = mix(from[0], to[0], fraction) - dx * .5f;
            float centerY = mix(from[1], to[1], fraction) - dy * .5f;
            Vector2f position = new Vector2f(origin.x + centerX*cosine - centerY*sine, origin.y + centerX*sine + centerY*cosine);
            float direction = facing - 90f + (float)Math.toDegrees(Math.atan2(dy, dx));
            Color color = new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), opacity);
            SpriteAPI brush = brushes[digit];
            MagicRender.singleframe(brush, position, new Vector2f(length, width), direction, color, false, CombatEngineLayers.BELOW_SHIPS_LAYER);
            brush.setCenter(length * .5f, width * .5f);
        }
    }
}
