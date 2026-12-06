package xi.arsenal;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import com.fs.starfarer.combat.ai.BasicShipAI;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/** Brief ship-focus deception plus reversible installed-AI gates. No phasing,
 * invulnerability, foreign AI replay, or changes to the shared target pool. */
public final class ArmamentDecoy implements AutoCloseable {
    public static final String KEY="xi.arsenal.armament.decoy", SOURCE=KEY+".source";
    public static final float SECONDS=1.6f;
    private final CombatEngineAPI engine;private final ShipAPI source,decoy;
    private final Map<ShipAPI,Focus> focuses=new IdentityHashMap<>();
    private final Map<MissileAPI,MissileLease> missiles=new IdentityHashMap<>();
    private final String token=KEY+"."+UUID.randomUUID();
    private final Map<String,Object> sourceMarker=new LinkedHashMap<>();
    private final Set<ShipAPI> protectedTargets=Collections.newSetFromMap(new IdentityHashMap<>());
    private float remaining=SECONDS;private boolean closed;private long redirects,blockedShots,missileRedirects,unknownShipAIs,unsupportedWeaponLists;
    public ArmamentDecoy(CombatEngineAPI engine,ShipAPI source,ShipAPI decoy){
        this.engine=engine;this.source=source;this.decoy=decoy;protectedTargets.add(source);
        for(ShipAPI m:source.getChildModulesCopy())if(m.getParentStation()==source)protectedTargets.add(m);
        sourceMarker.put("issuer",token);sourceMarker.put("expiresAt",engine.getTotalElapsedTime(false)+SECONDS);
        if(source.getCustomData().get(UnicornNtdInterference.SOURCE_KEY)==null)source.setCustomData(UnicornNtdInterference.SOURCE_KEY,sourceMarker);
        source.setCustomData(SOURCE,this);scan();
    }
    private boolean protectedTarget(CombatEntityAPI target){return target instanceof ShipAPI ship&&(protectedTargets.contains(ship)||ship.getParentStation()==source);}
    private static boolean protectedSelection(CombatEntityAPI target){if(!(target instanceof ShipAPI ship))return false;ShipAPI root=ship.getParentStation()==null?ship:ship.getParentStation();Object owner=root.getCustomData().get(SOURCE);return owner instanceof ArmamentDecoy d&&d.active();}
    private boolean live(ShipAPI s){return s!=null&&s.isAlive()&&!s.isHulk()&&!s.wasRemoved()&&LiveBattle.inPlay(engine,s);}
    private boolean active(){return !closed&&remaining>0&&live(source)&&live(decoy);}
    private boolean hostile(ShipAPI enemy){return enemy!=source&&enemy!=decoy&&enemy.getOwner()!=source.getOwner()&&(enemy.getOwner()==0||enemy.getOwner()==1)&&live(enemy);}
    public void advance(float dt){if(closed||engine.isPaused())return;remaining=Math.max(0,remaining-dt);if(!active()){close();return;}sourceMarker.put("expiresAt",engine.getTotalElapsedTime(false)+remaining);scan();}
    private void scan(){
        for(ShipAPI enemy:engine.getShips())if(hostile(enemy)){
            Focus focus=focuses.get(enemy);boolean interest=protectedTarget(enemy.getShipTarget());
            if(!interest)for(WeaponGroupAPI g:enemy.getWeaponGroupsCopy()){for(AutofireAIPlugin ai:g.getAIPlugins())if(ai!=null&&protectedTarget(ai.getTargetShip())){interest=true;break;}if(interest)break;}
            if(focus==null&&interest){focus=new Focus(enemy);focuses.put(enemy,focus);}if(focus!=null)focus.advance(0);
        }
        int budget=2048;
        for(MissileAPI missile:engine.getMissiles()){
            if(--budget<0)break;if(missile.getOwner()==source.getOwner()||!(missile.getMissileAI() instanceof GuidedMissileAI ai))continue;
            MissileLease lease=missiles.get(missile);
            if(protectedTarget(ai.getTarget())){
                if(lease==null){lease=new MissileLease(missile,ai,ai.getTarget());missiles.put(missile,lease);}
                ai.setTarget(decoy);missileRedirects++;
            }
            if(lease!=null)lease.marker.put("expiresAt",engine.getTotalElapsedTime(false)+remaining);
        }
    }
    private final class MissileLease {
        final MissileAPI missile;final GuidedMissileAI ai;final CombatEntityAPI original;final Map<String,Object> marker=new LinkedHashMap<>();
        MissileLease(MissileAPI m,GuidedMissileAI a,CombatEntityAPI old){missile=m;ai=a;original=old;marker.put("issuer",token);marker.put("protectedRoot",source);marker.put("protectedTargets",protectedTargets);marker.put("expiresAt",engine.getTotalElapsedTime(false)+remaining);
            // Reuse the existing generic targeted-denial contract consumed by owned psychic missiles.
            if(source.getCustomData().get(UnicornNtdInterference.SOURCE_KEY)==sourceMarker&&m.getCustomData().get(UnicornNtdInterference.JAM_KEY)==null)m.setCustomData(UnicornNtdInterference.JAM_KEY,marker);
        }
        void close(){if(missile.getMissileAI()==ai&&ai.getTarget()==decoy)ai.setTarget(original instanceof ShipAPI s&&!live(s)?null:original);if(missile.getCustomData().get(UnicornNtdInterference.JAM_KEY)==marker)missile.getCustomData().remove(UnicornNtdInterference.JAM_KEY);}
    }
    private final class Focus implements AdvanceableListener {
        final ShipAPI enemy,oldFocus;final ShipAIPlugin shipAI;final BasicShipAI nativeAI;final ShipAPI oldOverride;
        final List<Gate> gates=new ArrayList<>();boolean released,maneuverRedirected;
        Focus(ShipAPI enemy){this.enemy=enemy;oldFocus=enemy.getShipTarget();shipAI=enemy.getShipAI();nativeAI=shipAI instanceof BasicShipAI b?b:null;oldOverride=nativeAI==null?null:nativeAI.getTargetOverride();
            if(nativeAI!=null){nativeAI.setTargetOverride(decoy);nativeAI.forceCircumstanceEvaluation();}else if(shipAI!=null)unknownShipAIs++;
            enemy.addListener(this);enemy.setCustomData(KEY,this);install();enemy.setShipTarget(decoy);redirects++;
        }
        void install(){for(WeaponGroupAPI group:enemy.getWeaponGroupsCopy()){
            List<AutofireAIPlugin> list=group.getAIPlugins();for(int i=0;i<list.size();i++){
                AutofireAIPlugin ai=list.get(i);if(ai==null||ai.getWeapon()==null||ai.getWeapon().isDecorative())continue;
                if(ai instanceof Gate existing){if(!gates.contains(existing)){existing.references++;gates.add(existing);}continue;}
                Gate gate=new Gate(group,ai);try{list.set(i,gate);gates.add(gate);}catch(UnsupportedOperationException unsupported){CaughtLog.once("ArmamentDecoy.install",unsupported);unsupportedWeaponLists++;if(protectedTarget(ai.getTargetShip()))ai.forceOff();}
            }
        }}
        public void advance(float dt){if(released||engine.isPaused()||!active()||!live(enemy))return;install();if(nativeAI!=null&&enemy.getShipAI()==shipAI){if(nativeAI.getTargetOverride()==null)nativeAI.setTargetOverride(decoy);if(!maneuverRedirected){nativeAI.setTargetOverride(decoy);nativeAI.cancelCurrentManeuver();maneuverRedirected=true;}}if(protectedTarget(enemy.getShipTarget())){enemy.setShipTarget(decoy);redirects++;}}
        void close(){if(released)return;released=true;enemy.removeListener(this);if(enemy.getCustomData().get(KEY)==this)enemy.removeCustomData(KEY);
            if(enemy.getShipTarget()==decoy)enemy.setShipTarget(live(oldFocus)?oldFocus:null);
            // BasicShipAI consumes this public override after target evaluation. A null
            // value is the normal consumed state; a different non-null override is foreign.
            if(nativeAI!=null&&enemy.getShipAI()==shipAI&&(nativeAI.getTargetOverride()==decoy||nativeAI.getTargetOverride()==null)){nativeAI.setTargetOverride(live(oldOverride)?oldOverride:null);nativeAI.forceCircumstanceEvaluation();if(maneuverRedirected)nativeAI.cancelCurrentManeuver();}
            for(Gate gate:gates){if(--gate.references>0)continue;List<AutofireAIPlugin> list=gate.group.getAIPlugins();for(int i=0;i<list.size();i++)if(list.get(i)==gate){list.set(i,gate.original);break;}}
        }
    }
    private final class Gate implements AutofireAIPlugin {
        final WeaponGroupAPI group;final AutofireAIPlugin original;int references=1;
        Gate(WeaponGroupAPI group,AutofireAIPlugin original){this.group=group;this.original=original;}
        public void advance(float amount){original.advance(amount);if(protectedSelection(original.getTargetShip())){original.forceOff();blockedShots++;}}
        private boolean blocked(){return protectedSelection(original.getTargetShip());}
        public boolean shouldFire(){return !blocked()&&original.shouldFire();}
        public Vector2f getTarget(){return blocked()?null:original.getTarget();}
        public ShipAPI getTargetShip(){return blocked()?null:original.getTargetShip();}
        public MissileAPI getTargetMissile(){return original.getTargetMissile();}
        public WeaponAPI getWeapon(){return original.getWeapon();}
        public void forceOff(){original.forceOff();}
    }
    public Map<String,Object> status(){return Map.of("active",active(),"remaining",remaining,"affectedShips",focuses.size(),"focusRedirects",redirects,"blockedPlayerSelections",blockedShots,"missileRedirects",missileRedirects,"unknownShipAIs",unknownShipAIs,"unsupportedWeaponLists",unsupportedWeaponLists,"closed",closed);}
    @Override public void close(){if(closed)return;closed=true;remaining=0;for(Focus f:focuses.values())f.close();for(MissileLease m:missiles.values())m.close();if(source.getCustomData().get(SOURCE)==this)source.removeCustomData(SOURCE);if(source.getCustomData().get(UnicornNtdInterference.SOURCE_KEY)==sourceMarker)source.removeCustomData(UnicornNtdInterference.SOURCE_KEY);}
}
