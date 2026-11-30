package wolf;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.util.vector.Vector2f;

/** A live grip on one shield. Only the controlling wolf can feed this opening. */
final class WolfShieldContest extends BaseCombatLayeredRenderingPlugin {
    private static final String KEY="moci.wolf.shieldContest";
    private static final String PREVIEW=KEY+".preload";
    private float previewIdle;
    private boolean preview;
    private static final float EASY=3000f;
    // Paragon Elite at low flux: 25,000 base + 40 capacitors, 0.6 flux/damage,
    // hardened shields x0.8, fully active Fortress Shield x0.1.
    private static final float FORTRESS_STRENGTH=33000f/(.60f*.80f*.10f);
    private static final float CLICK_WINDOW=.44f;
    private final float availableFlux;
    private float work,elapsed;
    private boolean underPull;
    final CombatEngineAPI engine;
    final ShipAPI wolf,target;
    final Object owner;
    final float overload;
    final Vector2f contactLocal,brace;
    final float relativeFacing;
    final WolfShieldRip skin;
    final boolean hidden;
    private boolean ownsRendering;
    float progress=.025f,idle,resume=-1f;
    boolean done,won,wantsBlade;
    float bladeRetry;
    final Vector2f[] palms={new Vector2f(),new Vector2f()};
    private final boolean[] hasPalm=new boolean[2];
    private final WolfShieldLightning lightning;
    void palm(int side,float x,float y){
        palms[side].set(x,y);hasPalm[side]=true;
    }
    Vector2f palmOr(int side,Vector2f fallback){return hasPalm[side]?palms[side]:fallback;}
    private static float efficiency(ShipAPI victim) {
        return Math.max(.01f,victim.getShield().getFluxPerPointOfDamage()
                *victim.getMutableStats().getShieldDamageTakenMult().getModifiedValue());
    }
    private static float resistance(ShipAPI victim) {
        float efficiency=efficiency(victim),flux=victim.getCurrFlux();
        return Math.max(0f,(victim.getMaxFlux()-flux)/efficiency);
    }
    static WolfShieldContest of(ShipAPI actor) {
        return actor==null?null:(WolfShieldContest)actor.getCustomData().get(KEY);
    }
    // Easy shields use the motion's existing two-handed windup for the same optical effect.
    // This path never takes input ownership or moves either ship.
    static void previewEasy(CombatEngineAPI engine,ShipAPI wolf,ShipAPI target,Vector2f at,
                            Vector2f left,Vector2f right,float phase,Object owner){
        if(!WolfShieldRip.near(target,at,15f) || resistance(target)>EASY || of(wolf)!=null)return;
        WolfShieldContest fx=(WolfShieldContest)wolf.getCustomData().get(PREVIEW);
        if(fx==null){
            if(target.getShield().isSkipRendering())return;
            fx=new WolfShieldContest(engine,wolf,target,at,WolfShieldRip.OVERLOAD_SECONDS,owner);
            fx.preview=true;
            wolf.setCustomData(PREVIEW,fx);
            engine.addLayeredRenderingPlugin(fx).getLocation().set(target.getLocation());
        }
        if(fx.owner!=owner || fx.target!=target)return;
        fx.previewIdle=0f;
        float t=Math.max(0f,Math.min(1f,phase));
        fx.progress=.12f+.85f*t*t*(3f-2f*t);
        fx.palm(0,left.x,left.y);fx.palm(1,right.x,right.y);
    }
    static boolean grasp(CombatEngineAPI engine,ShipAPI wolf,ShipAPI target,Vector2f at,float overload,Object owner){
        WolfShieldContest fx=(WolfShieldContest)wolf.getCustomData().get(PREVIEW);
        if(fx!=null && fx.owner==owner)fx.cancel();
        if(!WolfShieldRip.near(target,at,15f))return false;
        if(resistance(target)<=EASY){
            WolfShieldRip opened=fx!=null && fx.target==target && fx.owner==owner && !fx.hidden?fx.skin:null;
            WolfSound.TEAR.at(wolf,at);
            return WolfShieldRip.tear(engine,target,at,overload,opened);
        }
        if(of(wolf)==null){
            WolfShieldContest hold=new WolfShieldContest(engine,wolf,target,at,overload,owner);
            WolfSound.CLAMP.at(wolf,at);
            wolf.setCustomData(KEY,hold);
            engine.addLayeredRenderingPlugin(hold).getLocation().set(target.getLocation());
        }
        return false;
    }
    private WolfShieldContest(CombatEngineAPI engine,ShipAPI wolf,ShipAPI target,Vector2f at,float overload,Object owner){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.engine=engine;this.wolf=wolf;this.target=target;this.overload=overload;this.owner=owner;
        availableFlux=Math.max(0f,Math.min(target.getMaxFlux(),(target.getMaxFlux()-target.getCurrFlux())/.90f));
        ShieldAPI sh=target.getShield();Vector2f d=Vector2f.sub(at,sh.getLocation(),null);
        contactLocal=WolfGrip.rotate(d.x,d.y,-target.getFacing());
        d=Vector2f.sub(wolf.getLocation(),at,null);brace=WolfGrip.rotate(d.x,d.y,-target.getFacing());
        relativeFacing=wolf.getFacing()-target.getFacing();hidden=sh.isSkipRendering() || !(sh instanceof com.fs.starfarer.combat.systems.G);
        skin=new WolfShieldRip(this);
        lightning=new WolfShieldLightning(this);
        if(!hidden){sh.setSkipRendering(true);ownsRendering=true;}
    }
    Vector2f contact(){
        Vector2f offset=WolfGrip.rotate(contactLocal.x,contactLocal.y,target.getFacing());
        return Vector2f.add(target.getShield().getLocation(),offset,offset);
    }
    Vector2f gapAim(){
        return skin.gapAim(target.getShield(),contact());
    }
    boolean admits(ShipAPI victim,Vector2f p){
        return !done && target==victim && progress>=.075f && WolfShieldRip.near(target,p,3f)
                && skin.clearance(target.getShield(),p)>=.40f;
    }
    static WolfShieldContest visibleGrip(ShipAPI wolf){
        WolfShieldContest hold=of(wolf);
        return hold!=null && !hold.done?hold:(WolfShieldContest)wolf.getCustomData().get(PREVIEW);
    }
    void click(){
        if(done)return;
        WolfSound.STRAIN.play(wolf);
        underPull=true;
        idle=0f;
    }
    float pullSeconds(){
        return Math.max(.38f,10f*(float)Math.sqrt(availableFlux/(efficiency(target)*FORTRESS_STRENGTH)));
    }
    float armSpread(boolean crossed){
        // The pounce starts with crossed hands. Uncross them while the grip settles.
        float settle=Math.min(1f,elapsed/.13f);
        return (crossed?.32f:.12f)*settle+(crossed?.68f:.88f)*progress;
    }
    private void restoreShield(){
        if(ownsRendering && target.getShield()!=null)target.getShield().setSkipRendering(false);
        ownsRendering=false;skin.close();lightning.close();
    }
    @Override public void cleanup(){restoreShield();}
    void cancel(){
        restoreShield();
        if(of(wolf)==this)wolf.removeCustomData(KEY);
        if(wolf.getCustomData().get(PREVIEW)==this)wolf.removeCustomData(PREVIEW);
        done=true;
    }
    public void advance(float dt){
        if(done || engine.isPaused())return;
        if(!wolf.isAlive() || !target.isAlive() || target.isPhased() || wolf.isPhased() ||
                !engine.isEntityInPlay(wolf) || !engine.isEntityInPlay(target) || target.getShield()==null){cancel();return;}
        ShieldAPI sh=target.getShield();Vector2f at=contact();
        if(!sh.isOn() || !sh.isWithinArc(at) || WolfShieldRip.film(target)){cancel();return;}
        entity.getLocation().set(target.getLocation());
        if(preview){
            previewIdle+=dt;
            if(previewIdle>.08f){cancel();return;}
            if(!hidden){skin.advance(dt,sh,at,progress);lightning.advance(dt,sh,at,progress);}
            return;
        }
        Vector2f offset=WolfGrip.rotate(brace.x,brace.y,target.getFacing());
        wolf.getLocation().set(at.x+offset.x,at.y+offset.y);
        wolf.setFacing(relativeFacing+target.getFacing());wolf.setAngularVelocity(target.getAngularVelocity());
        wolf.getVelocity().set(target.getVelocity());
        elapsed+=dt;idle+=dt;bladeRetry-=dt;
        if(resistance(target)<=EASY)work=1f;
        else if(underPull && idle<=CLICK_WINDOW)work=Math.min(1f,work+dt/pullSeconds());
        else if(idle>CLICK_WINDOW){
            // Releasing a tough shield unwinds the held gain before the pilot is repelled.
            work=Math.max(0f,work-dt*.78f);
        }
        // Preserve motion through the middle of a long pull, with softer shoulders.
        progress=.025f*(1f-work)+work*(.46f+.54f*work*(3f-2f*work));
        if(!hidden){skin.advance(dt,sh,at,progress);lightning.advance(dt,sh,at,progress);}
        if(wolf==engine.getPlayerShip())
            engine.maintainStatusForPlayerShip(KEY,null,"撕裂护盾","连点左键拉开 · 空格放尾刃  "+Math.round(progress*100)+"%",false);
        if(work>=1f){
            restoreShield();
            won=WolfShieldRip.tear(engine,target,at,overload,skin);
            if(won)WolfSound.TEAR.at(wolf,at);
            done=true;
        }else if(idle>CLICK_WINDOW && work<=0f){
            Vector2f out=Vector2f.sub(wolf.getLocation(),sh.getLocation(),null);
            if(out.lengthSquared()<.01f)out.set(WolfGrip.rotate(-1,0,wolf.getFacing()));else out.normalise();
            WolfSound.DEFLECT.at(wolf,at);
            wolf.getVelocity().translate(out.x*310f,out.y*310f);
            done=true;
        }
        if(done)restoreShield();
    }
    public boolean isExpired(){return done;}
    public float getRenderRadius(){return skin.getRenderRadius();}
    public void render(CombatEngineLayers layer,ViewportAPI view){
        if(done || hidden || target.getShield()==null)return;
        ShieldAPI shield=target.getShield();
        Vector2f at=contact();
        skin.openShield(shield,at,progress,view);
    }
}
