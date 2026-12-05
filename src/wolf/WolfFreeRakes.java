package wolf;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.Misc;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import org.json.*;
import org.lwjgl.util.vector.Vector2f;

/** Fingertip paths sampled from the same articulated poses that are displayed. */
final class WolfFreeRakes {
    private final CombatEngineAPI engine;
    private final ShipAPI pilot;
    private final float damage;
    private final int[] starts;
    private final float[][][][] paths;
    private final float[][] distances;
    // Each blade pass spends its damage across distinct surface contacts, in target-local space.
    private static final int BANDS=14;
    private static final float SPACING=7f;
    private static final class Sweep {
        int lastBand=-1;
        final ArrayList<Vector2f> marks=new ArrayList<>();
    }
    private final IdentityHashMap<ShipAPI,Sweep> struck=new IdentityHashMap<>();
    private int window=-1;
    private final boolean pushOnCut;
    private final boolean plantedSweep;
    private final boolean drift;
    private ShipAPI marked;
    private final Vector2f push=new Vector2f();
    private float pushAge;
    private boolean pushed;
    void mark(ShipAPI target){marked=target;}
    boolean hitTarget(ShipAPI target){return struck.containsKey(target);}
    void advancePush(float dt){
        if(!pushed || marked==null || pushAge>=1 || !engine.isEntityInPlay(marked))return;
        float next=Math.min(1,pushAge+dt/.22f);
        float weight=(1-pushAge)*(1-pushAge)-(1-next)*(1-next);
        if (plantedSweep) weight = impactTravel(next) - impactTravel(pushAge);
        marked.getLocation().translate(push.x*weight,push.y*weight);
        pushAge=next;
    }
    // Integrated impact pulse: speed rises sharply, peaks at one quarter, then coasts out.
    private static float impactTravel(float u) {
        float rest = 1f-u;
        return 1f-rest*rest*rest*rest*(1f+4f*u);
    }
    private void beginPush(ShipAPI target,Vector2f path){
        if(!pushOnCut || marked!=target || pushed || target.isStation() || target.isStationModule())return;
        if(drift){
            Vector2f direction=Vector2f.sub(target.getLocation(),pilot.getLocation(),null);
            if(direction.lengthSquared()>0f){direction.normalise();direction.scale(plantedSweep?255f:155f);Vector2f.add(target.getVelocity(),direction,target.getVelocity());}
            pushed=true;pushAge=1;return;
        }
        float distance=switch(target.getHullSize()){
            case CAPITAL_SHIP -> 0f;
            case CRUISER -> 7f;
            case DESTROYER -> 22f;
            default -> 38f;
        };
        if(target.getHullSpec().getBuiltInMods().contains("Moci_MobileSuits"))distance=38f;
        if (plantedSweep) distance = new WolfMounts(target).mobileSuit ? 65f : distance*1.5f;
        Vector2f.sub(target.getLocation(),pilot.getLocation(),push);
        if(push.lengthSquared()<.01f)return;
        push.normalise();
        float sign=Math.signum(push.x*path.y-push.y*path.x);
        push.set(WolfGrip.rotate(push.x,push.y,sign*17f));
        push.scale(distance*WolfArmaments.pushGain(pilot,0f));pushed=true;pushAge=0;
    }

    WolfFreeRakes(CombatEngineAPI engine,ShipAPI pilot,JSONObject clip) throws JSONException {
        drift=clip.optBoolean("forwardDrift");
        plantedSweep="plantedSweep".equals(clip.optString("role"));
        pushOnCut=plantedSweep || "quickGrip".equals(clip.optString("role"));
        this.engine=engine;
        this.pilot=pilot;
        damage=(float)clip.getDouble(clip.has("sweepDamage")?"sweepDamage":"rakeDamage");
        JSONArray strokes=clip.getJSONArray("freeRakes");
        starts=new int[strokes.length()];
        paths=new float[starts.length][][][];
        distances=new float[starts.length][];
        for(int i=0;i<starts.length;i++){
            var stroke=strokes.getJSONObject(i);
            starts[i]=stroke.getInt("start");
            var frames=stroke.getJSONArray("tips");
            paths[i]=new float[frames.length()][][];
            distances[i]=new float[frames.length()];
            for(int j=0;j<frames.length();j++){
                var digits=frames.getJSONArray(j);
                paths[i][j]=new float[digits.length()][2];
                for(int d=0;d<digits.length();d++){
                    var p=digits.getJSONArray(d);
                    paths[i][j][d]=new float[]{(float)p.getDouble(0),(float)p.getDouble(1)};
                }
                if(j>0){
                    float length=0;
                    for(int d=0;d<digits.length();d++){
                        float[] p=paths[i][j-1][d],q=paths[i][j][d];
                        length+=(float)Math.hypot(q[0]-p[0],q[1]-p[1]);
                    }
                    distances[i][j]=distances[i][j-1]+length/digits.length();
                }
            }
        }
    }

    void reset(){window=-1;struck.clear();pushed=false;pushAge=0;}

    private Vector2f worldTip(float[] p,float[] q,float u,float progress,float yaw,float turn,Vector2f origin){
        Vector2f tip=WolfGrip.rotate(p[0]+u*(q[0]-p[0]),p[1]+u*(q[1]-p[1]),yaw+progress*turn-90);
        Vector2f now=pilot.getLocation();
        return tip.translate(origin.x+(now.x-origin.x)*progress,origin.y+(now.y-origin.y)*progress);
    }

    void advance(float before,float after,float previousFacing,float facing,Vector2f origin){
        if(after<=before)return;
        float turn=(facing-previousFacing+540f)%360f-180f;
        for(int i=0;i<starts.length;i++){
            float a=Math.max(0,before-starts[i]), b=Math.min(paths[i].length-1,after-starts[i]);
            if(b<=a) continue;
            if(window!=i){struck.clear();window=i;}
            for(float t=a;t<b;){
                float next=Math.min(b,(float)Math.floor(t)+1f);
                int frame=(int)t;
                float[][] from=paths[i][frame],to=paths[i][frame+1];
                int slices=1;
                Vector2f[] origins=new Vector2f[from.length],travel=new Vector2f[from.length];
                for(int d=0;d<from.length;d++){
                    origins[d]=worldTip(from[d],to[d],t-frame,(starts[i]+t-before)/(after-before),previousFacing,turn,origin);
                    Vector2f end=worldTip(from[d],to[d],next-frame,(starts[i]+next-before)/(after-before),previousFacing,turn,origin);
                    travel[d]=Vector2f.sub(end,origins[d],end);
                    slices=Math.max(slices,(int)Math.ceil(travel[d].length()/2f));
                }
                for(int n=0;n<=slices;n++){
                    float u=t-frame+(next-t)*n/slices;
                    float[] arc=distances[i];
                    float traveled=arc[frame]+u*(arc[frame+1]-arc[frame]);
                    int band=Math.min(BANDS-1,(int)(BANDS*traveled/Math.max(1,arc[arc.length-1])));
                    for(int d=0;d<from.length;d++){
                        var p=origins[d];var delta=travel[d];
                        float frac=n/(float)slices;
                        hitAt(new Vector2f(p.x+frac*delta.x,p.y+frac*delta.y),delta,band,origins,travel,frac);
                    }
                }
                t=next;
            }
        }
    }

    private void hitAt(Vector2f point,Vector2f path,int band,Vector2f[] origins,Vector2f[] travel,float frac){
        var nearby=engine.getShipGrid().getCheckIterator(point,6,6);
        while(nearby.hasNext()){
            if(!(nearby.next() instanceof ShipAPI target) || !WolfAim.solidEnemy(pilot,target))continue;
            float ds=Vector2f.sub(point,target.getLocation(),null).lengthSquared();
            ShieldAPI shield=target.getShield();
            boolean shieldHit=shield!=null && shield.isOn() && shield.isWithinArc(point)
                && Vector2f.sub(point,shield.getLocation(),null).lengthSquared()<=shield.getRadius()*shield.getRadius();
            if(!shieldHit && WolfAim.hullGapSquared(target,point,ds,target.getCollisionRadius())>1f
                    && WolfClawSurface.at(target,point)==null)continue;
            var sweep=struck.computeIfAbsent(target,k->new Sweep());
            if(sweep.lastBand==band)continue;
            Vector2f local=WolfGrip.rotate(point.x-target.getLocation().x,point.y-target.getLocation().y,-target.getFacing());
            boolean fresh=true;
            for(var old:sweep.marks){
                float x=local.x-old.x,y=local.y-old.y;
                if(x*x+y*y<SPACING*SPACING){fresh=false;break;}
            }
            if(!fresh)continue;
            beginPush(target,path);
            sweep.lastBand=band;
            sweep.marks.add(local);
            // Concentrate the leading edge on the first real contact of each stroke.
            // The remaining energy is distributed across the surface traced by the claws.
            float share=.38f/BANDS;
            if(sweep.marks.size()==1)share+=.62f;
            float removed=WolfArmorWear.hit(engine,pilot,target,point,path,damage*share,DamageType.OTHER);
            // Pick a second fingertip at this same instant to get the width of the grazing contact.
            int finger = Misc.random.nextInt(origins.length);
            Vector2f otherTip = new Vector2f(origins[finger]);
            otherTip.translate(frac * travel[finger].x, frac * travel[finger].y);
            WolfGripEffects.sweepFlash(engine,target,point,otherTip,path,shieldHit,removed);
        }
    }

    static void cut(CombatEngineAPI engine,ShipAPI pilot,ShipAPI target,Vector2f point,Vector2f path,float damage){
        float removed=WolfArmorWear.hit(engine,pilot,target,point,path,damage,DamageType.OTHER);
        WolfGripEffects.clawHit(engine,target,point,path,removed);
    }
}
