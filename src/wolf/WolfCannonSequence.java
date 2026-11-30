package wolf;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;

/** Authored hand-cannon sections share the deployed tail and the normal combat pose renderer. */
public final class WolfCannonSequence {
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
