package wolf;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Authored hand-cannon sections share the deployed tail and the normal combat pose renderer. */
public final class WolfCannonSequence {
    /** Cut a single leading-hand burst from the full two-sided take, including its recoil. */
    static JSONObject leadBurst(JSONObject take,int hand) throws JSONException {
        JSONArray shots=take.getJSONArray("shots"), schedule=new JSONArray();
        int first=-1,last=-1;
        for(int i=0;i<shots.length();i++){
            JSONArray shot=shots.getJSONArray(i);
            if(shot.getInt(1)!=hand)continue;
            int frame=shot.getInt(0);
            if(first<0)first=frame-16;
            last=frame+8;
            schedule.put(new JSONArray().put(frame-first).put(hand));
        }
        if(schedule.length()!=3 || first<0 || last>=take.getJSONArray("frames").length())
            throw new JSONException("Incomplete leading-hand cannon take, hand "+hand);
        JSONObject clip=new JSONObject();
        for(String key:new String[]{"parts","frameMs","blur","blurSeam","motionBlur","cannonMounts","weaponId","shotDamage"})
            clip.put(key,take.get(key));
        int rigStart=take.getJSONArray("trackFrames").getInt(0);
        for(String key:new String[]{"frames","upperArmFrames","necks","blurFrames","cannonStages","hullYaw","gunRig","aimWeights","aimRecoil"}){
            JSONArray source=take.getJSONArray(key), cut=new JSONArray();
            int offset=key.equals("gunRig") || key.equals("aimWeights") || key.equals("aimRecoil")?rigStart:0;
            for(int i=first;i<=last;i++)cut.put(source.get(i-offset));
            clip.put(key,cut);
        }
        int end=last-first;
        return clip.put("shots",schedule).put("trackFrames",new JSONArray().put(0).put(1).put(end-1).put(end))
                .put("entryFrames",0).put("secondStrikeFrame",end+1).put("recoveryFrame",end+1);
    }
    public enum Section {
        BURSTS("cannon-side-bursts"), TAIL("cannon-tail-cast"), ALTERNATING("cannon-alternating");
        final String file;
        Section(String file){this.file=file+".json";}
    }
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final WolfTailBlade tail;
    private final WolfClawStrike[] poses=new WolfClawStrike[Section.values().length];
    private WolfClawStrike pose;
    private Section section;
    private float clock;

    public WolfCannonSequence(CombatEngineAPI engine, ShipAPI ship, WolfTailBlade tail){
        this.engine=engine; this.ship=ship; this.tail=tail;
    }
    public boolean begin(Section next){
        if(active() || next==Section.TAIL && !tail.readyForCast())return false;
        section=next;
        if(poses[next.ordinal()]==null)poses[next.ordinal()]=new WolfClawStrike(ship,next.file,engine);
        pose=poses[next.ordinal()];
        pose.beginAimed(WolfAim.resolve(engine,ship,0),ship.getFacing());
        clock=0;
        return true;
    }
    boolean canContinue(){return section!=Section.ALTERNATING;}
    boolean continueInput(){
        if(section==Section.BURSTS && tail.readyForCast())return begin(Section.TAIL);
        if(section==Section.BURSTS || section==Section.TAIL)return begin(Section.ALTERNATING);
        return false;
    }
    WolfClawStrike currentPose(){return pose;}
    public boolean active(){return pose!=null && pose.active();}
    public void advance(float dt){advance(dt,false);}
    void advance(float dt,boolean queued){
        if(!active() || dt<=0 || engine.isPaused())return;
        WolfAim aim=WolfAim.resolve(engine,ship,0);
        pose.lookAt(aim.pointX,aim.pointY);
        clock+=dt;
        float shot=pose.secondStrikeTime();
        if(section==Section.TAIL && clock<shot)tail.liftForCast((clock-.04f)/(shot-.065f));
        pose.advance(dt,pose.linkedStep(dt,queued),()->{if(section==Section.TAIL)tail.fireCombo(aim);},()->false);
    }
    public void render(){if(active())pose.render();}
    public void cancel(){
        if(active())pose.cancel();
        if(section==Section.TAIL)tail.clearLift();
    }
}
