package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import java.util.IdentityHashMap;
import java.util.Map;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;

/** A ship-local transit; vanilla system timing owns the charging and recovery phases. */
public final class Moci_PlatinumJump extends BaseShipSystemScript {
    static final String KEY="moci.platinum.transit";
    private static final String FOLD_TAG="moci_platinum_singularity";
    private static final String DEPLOYMENT_SPEED="moci_yamato_arrival";
    private static final float BURST_SPEED=600f;
    private static final float CONTACT=.40f;
    static final float COMET_SPEED=1800f, COMET_DURATION=1.00f, EXIT_PRELUDE=.98f;
    static final float COMET_FADE_END=.71f, CLOSURE_DURATION=.80f;
    static final class Transit {
        final float dissolveSeed=java.util.concurrent.ThreadLocalRandom.current().nextFloat()*190f;
        float bearing,x,y,wipe,frost=-1;
        float phaseRear=-145,phaseNose=186;
        boolean singularity,rigidHull;
        float nose=90,stern=-85;
        float lengthScale=1,widthScale=1,offset,collapse,pressure,foldAge;
        float gateX,gateY,gatePlane,targetX,targetY,exitX,exitY,swallowedAt,swallowedAge;
        float sectionLow,sectionHigh;
        float entryPlane(ShipAPI ship){
            return (gateX-ship.getLocation().x)*x+(gateY-ship.getLocation().y)*y;
        }
        float flightAge(){return swallowedAge;}
        float tailCrossingTime(){
            return Math.min(.34f,440f*(nose-stern)/(175f*COMET_SPEED));
        }
        // Hold the empty slit for a beat after even the last visible tail has faded.
        float closingAge(){return flightAge()-COMET_FADE_END-.32f;}
        float closure(){return ease(closingAge(),.07f,CLOSURE_DURATION);}
        float mouthHeight(){
            float hit=ease(foldAge-CONTACT,0,.19f);
            return (5+50*hit)*(1-.991f*closure())*Math.min(1.45f,(nose-stern)/175);
        }
        float mouthWidth(){
            return mouthHeight()*(.075f+.065f*ease(foldAge-CONTACT,0,.19f))*
                    (1-.71f*ease(closingAge(),0,.44f));
        }
        float lipDepth(float side){
            float span=sectionHigh-sectionLow;
            if(span<3)return 0;
            float y=(2*side-sectionHigh-sectionLow)/span;
            return mouthWidth()*(.76f-1.12f*Math.min(1,y*y));
        }
        float exitPlane(ShipAPI ship){
            return (exitX-ship.getLocation().x)*x+(exitY-ship.getLocation().y)*y;
        }
        float widthAt(float forward){
            float throat=ease(forward,gatePlane-45,gatePlane);
            return widthScale*(1-.92f*pressure*throat);
        }
        boolean jumped,emerged,driving,deployment;
        final Map<ShipAPI,float[]> hidden=new IdentityHashMap<>();
    }
    static float ease(float value,float from,float to){
        float u=Math.max(0,Math.min(1,(value-from)/(to-from)));
        return u*u*(3-2*u);
    }
    static boolean yamato(ShipAPI ship){
        return ship!=null && ("Moci_Yamato".equals(ship.getHullSpec().getHullId())
                || "Moci_Yamato".equals(ship.getHullSpec().getBaseHullId()));
    }
    static boolean singularityVariant(ShipAPI ship){
        return ship!=null && (yamato(ship) || ship.getVariant()!=null && ship.getVariant().hasTag(FOLD_TAG));
    }
    private static float foldDuration(ShipAPI ship){
        return yamato(ship)?5.25f:3.45f;
    }
    @Override public float getInOverride(ShipAPI ship){
        return singularityVariant(ship)?foldDuration(ship):super.getInOverride(ship);
    }
    @Override public float getActiveOverride(ShipAPI ship){
        return singularityVariant(ship)?COMET_DURATION+EXIT_PRELUDE:super.getActiveOverride(ship);
    }
    @Override public float getOutOverride(ShipAPI ship){
        return singularityVariant(ship)?(yamato(ship)?1.85f:1.12f):super.getOutOverride(ship);
    }
    @Override public boolean isUsable(ShipSystemAPI system,ShipAPI ship){
        Transit t=ship==null?null:state(ship);
        return (t==null || !t.deployment || !t.driving) && super.isUsable(system,ship);
    }
    private static float foldIn(ShipAPI ship,Transit t,float level){
        float duration=foldDuration(ship),age=level*duration;
        t.foldAge=age;
        t.gatePlane=t.entryPlane(ship);
        float stretch=ease(age,.23f,.40f),snap=ease(age,.40f,.57f),settle=ease(age,.57f,.80f);
        float span=duration-CONTACT,elapsed=Math.max(0,age-CONTACT);
        float distance=t.nose-t.stern+8,brake=t.rigidHull?.48f:.20f,finish=.26f;
        // Integrate the two smooth changes of velocity. The central section
        // sustains back-pressure at a low, positive speed throughout.
        float crawl=(distance-BURST_SPEED*brake*.5f)/(span-(brake+finish)*.5f);
        float travel,speed;
        if(elapsed<brake){
            float u=elapsed/brake;
            travel=brake*(BURST_SPEED*u+(crawl-BURST_SPEED)*u*u*u*(1-.5f*u));
            speed=BURST_SPEED+(crawl-BURST_SPEED)*ease(u,0,1);
        }else if(elapsed>span-finish){
            float u=(span-elapsed)/finish;
            travel=distance-crawl*finish*u*u*u*(1-.5f*u);
            speed=crawl*ease(u,0,1);
        }else{
            travel=(BURST_SPEED+crawl)*brake*.5f+crawl*(elapsed-brake);
            speed=crawl;
        }
        t.collapse=travel/distance;
        t.pressure=ease(elapsed,0,brake*.70f)*(1-ease(elapsed,span-.33f,span));
        if(age>=CONTACT)
            speed=Math.min(BURST_SPEED,Math.max(0,speed+3*(travel+t.gatePlane-t.nose)));
        if(t.rigidHull)return speed;
        t.lengthScale=1+1.25f*stretch-1.53f*snap+.28f*settle-.50f*t.collapse;
        t.widthScale=1-.30f*stretch+.43f*snap-.13f*settle-.58f*t.collapse;
        t.offset=(1-t.lengthScale)*(t.nose*(1-t.collapse)+t.stern*t.collapse)-29*(snap-settle);
        return speed;
    }
    public static boolean isFolding(ShipAPI ship){
        Transit t=state(ship);
        return t!=null && t.singularity && t.driving && !t.emerged;
    }
    static Transit state(ShipAPI s){return (Transit)s.getCustomData().get(KEY);}
    static boolean drivesForward(ShipAPI ship) {
        Transit transit = state(ship);
        return transit != null && transit.driving;
    }
    private static void hide(Transit t,ShipAPI part){
        if(!t.hidden.containsKey(part))t.hidden.put(part,new float[]{part.getExtraAlphaMult2(),part.isPhased()?1:0});
        part.setPhased(true);part.setExtraAlphaMult2(0);
    }
    private static void reveal(Transit t){
        for(Map.Entry<ShipAPI,float[]> e:t.hidden.entrySet()){
            e.getKey().setExtraAlphaMult2(e.getValue()[0]);e.getKey().setPhased(e.getValue()[1]!=0);
        }
        t.hidden.clear();t.wipe=0;
    }
    private static boolean overlaps(CombatEntityAPI e,ShipAPI ship,float x,float y){
        if(e==ship || e.getCollisionClass()==CollisionClass.NONE)return false;
        if(e instanceof ShipAPI && ((ShipAPI)e).getParentStation()==ship)return false;
        return Math.hypot(x-e.getLocation().x,y-e.getLocation().y)<e.getCollisionRadius()+ship.getCollisionRadius()+50;
    }
    private static boolean clearExit(ShipAPI ship,float x,float y){
        CombatEngineAPI engine=Global.getCombatEngine();
        if(Math.abs(x)>engine.getMapWidth()/2-180 || Math.abs(y)>engine.getMapHeight()/2-180)return false;
        for(ShipAPI other:engine.getShips())if(overlaps(other,ship,x,y))return false;
        for(CombatEntityAPI rock:engine.getAsteroids())if(overlaps(rock,ship,x,y))return false;
        return true;
    }
    private static void place(ShipAPI ship,float x,float y){
        float dx=x-ship.getLocation().x,dy=y-ship.getLocation().y;
        for(ShipAPI child:ship.getChildModulesCopy())child.getLocation().translate(dx,dy);
        ship.getLocation().set(x,y);
    }
    private static void destination(ShipAPI ship,Transit t,float fromX,float fromY,float distance,float minimum){
        t.targetX=ship.getLocation().x;t.targetY=ship.getLocation().y;
        for(float d=distance;d>=minimum;d-=45){
            float x=fromX+t.x*d,y=fromY+t.y*d;
            if(clearExit(ship,x,y)){t.targetX=x;t.targetY=y;break;}
        }
        t.exitX=t.targetX+t.nose*t.x;t.exitY=t.targetY+t.nose*t.y;
    }
    private static Transit start(ShipAPI ship){
        Transit t=new Transit();ship.setCustomData(KEY,t);t.driving=true;t.bearing=ship.getFacing();
        t.singularity=singularityVariant(ship);
        double a=Math.toRadians(t.bearing);t.x=(float)Math.cos(a);t.y=(float)Math.sin(a);
        if(yamato(ship)){
            t.nose=361;t.stern=-285;t.rigidHull=true;
            if(!ship.getCustomData().containsKey("moci.yamato.fold.renderer")){
                Moci_PlatinumThrusters renderer=new Moci_PlatinumThrusters();
                renderer.attach(ship,Global.getCombatEngine());
                ship.setCustomData("moci.yamato.fold.renderer",renderer);
            }
        }
        return t;
    }
    public static void beginDeployment(ShipAPI ship){
        Transit current=state(ship);
        if(!yamato(ship) || current!=null && current.driving)return;
        Transit t=start(ship);t.deployment=true;t.jumped=true;
        CombatEngineAPI engine=Global.getCombatEngine();
        float distance=0;
        if(!engine.isSimulation() && engine.getContext()!=null){
            float burn=engine.getContext().getInitialDeploymentBurnDuration();
            float fraction=engine.getTotalElapsedTime(false)<.1f?.25f:.5f;
            distance=Math.min(engine.getMapHeight()*fraction,Math.min(600,ship.getMaxSpeedWithoutBoost()+400)*burn);
        }
        destination(ship,t,ship.getLocation().x,ship.getLocation().y,distance,0);
        place(ship,t.targetX,t.targetY);
        hide(t,ship);for(ShipAPI child:ship.getChildModulesCopy())hide(t,child);
        ship.getVelocity().set(0,0);
        t.swallowedAt=engine.getTotalElapsedTime(false);
    }
    public static void endDeployment(ShipAPI ship){
        Transit t=state(ship);
        if(t==null || !t.deployment || !t.driving)return;
        reveal(t);t.driving=false;
        ship.getMutableStats().getMaxSpeed().unmodify(DEPLOYMENT_SPEED);
    }
    static void advanceDeployment(ShipAPI ship,Transit t){
        CombatEngineAPI engine=Global.getCombatEngine();
        float age=engine.getTotalElapsedTime(false)-t.swallowedAt;
        float exitAge=age-EXIT_PRELUDE;
        if(!ship.isAlive() || ship.isRetreating() || exitAge>=1.85f){
            endDeployment(ship);
            if(ship.isAlive() && !ship.isRetreating() && ship.getTravelDrive()!=null && ship.getTravelDrive().isActive()){
                ship.turnOffTravelDrive();ship.getTravelDrive().deactivate();
            }
            return;
        }
        t.swallowedAge=age;
        ship.setFacing(t.bearing);ship.setAngularVelocity(0);
        ship.blockCommandForOneFrame(ShipCommand.USE_SYSTEM);
        ship.setHoldFireOneFrame(true);
        float speed=0;
        if(exitAge>=0){
            if(!t.emerged){reveal(t);t.emerged=true;t.frost=0;}
            float cruise=ship.getMutableStats().getMaxSpeed().getBaseValue();
            speed=cruise+(BURST_SPEED-cruise)*(1-ease(exitAge,1.26f,1.85f));
            ship.getMutableStats().getMaxSpeed().modifyFlat(DEPLOYMENT_SPEED,Math.max(0,speed-cruise));
        }
        ship.getVelocity().set(t.x*speed,t.y*speed);
        dimEngines(ship,t,DEPLOYMENT_SPEED);
    }
    @Override public void apply(MutableShipStatsAPI stats,String id,State phase,float level){
        if(!(stats.getEntity() instanceof ShipAPI))return;
        ShipAPI ship=(ShipAPI)stats.getEntity();
        if(phase!=State.IN && phase!=State.ACTIVE && phase!=State.OUT){unapply(stats,id);return;}
        if(!ship.isAlive()){unapply(stats,id);return;}
        Transit t=state(ship);
        if(t!=null && t.deployment && t.driving)return;
        if(t==null || !t.driving){
            t=start(ship);
            t.gateX=ship.getLocation().x+t.x*(240+t.nose);t.gateY=ship.getLocation().y+t.y*(240+t.nose);
        }
        float cruise=stats.getMaxSpeed().getBaseValue(),speed;
        if(phase==State.IN){
            if(t.singularity){
                speed=foldIn(ship,t,level);
            }else{
                speed=cruise+1520*level*(2-level);
                t.wipe=Math.max(0,Math.min(1,(level-.40f)/.60f));
            }
        }else{
            if(!t.jumped){
                hide(t,ship);for(ShipAPI child:ship.getChildModulesCopy())hide(t,child);
                if(t.singularity){
                    t.swallowedAt=Global.getCombatEngine().getTotalElapsedTime(false);
                    destination(ship,t,t.gateX,t.gateY,COMET_SPEED*COMET_DURATION,0);
                    place(ship,t.gateX,t.gateY);
                }else{
                    destination(ship,t,ship.getLocation().x,ship.getLocation().y,1050,100);
                    place(ship,t.targetX,t.targetY);
                }
                t.jumped=true;
            }
            if(t.singularity)
                t.swallowedAge=Global.getCombatEngine().getTotalElapsedTime(false)-t.swallowedAt;
            if(phase==State.ACTIVE){
                float remaining=(t.targetX-ship.getLocation().x)*t.x+(t.targetY-ship.getLocation().y)*t.y;
                float dt=Math.max(.001f,Global.getCombatEngine().getElapsedInLastFrame());
                speed=t.singularity?Math.min(COMET_SPEED,Math.max(0,remaining/dt)):0;t.wipe=1;
            }
            else{
                if(!t.emerged){
                    if(t.singularity){
                        if(!clearExit(ship,t.targetX,t.targetY))
                            destination(ship,t,t.gateX,t.gateY,COMET_SPEED*COMET_DURATION,0);
                        place(ship,t.targetX,t.targetY);
                    }
                    reveal(t);t.emerged=true;t.frost=0;
                    if(!t.singularity)Global.getCombatEngine().addSmoothParticle(ship.getLocation(),ship.getVelocity(),
                            185,1,.22f,new Color(176,220,255));
                }
                speed=t.singularity?cruise+(BURST_SPEED-cruise)*ease(level,0,.32f):cruise+1740*level*level;
            }
        }
        stats.getMaxSpeed().modifyFlat(id,Math.max(0,speed-cruise));
        dimEngines(ship,t,id);
        ship.setFacing(t.bearing);ship.setAngularVelocity(0);ship.getVelocity().set(t.x*speed,t.y*speed);
    }
    private static void dimEngines(ShipAPI ship,Transit t,String id){
        if(t.rigidHull){
            // Keep the real five low-tech plumes through ignition. The bow crosses
            // the exit first, so the ship engines can relight only after the stern.
            float blend=t.emerged ? 1-ease(t.stern-t.exitPlane(ship),0,80) :
                        (t.jumped?1:ease(t.foldAge,.055f,.34f));
            if(!t.jumped && t.foldAge<.26f)ship.getEngineController().forceShowAccelerating();
            if(blend>0){
                ShipEngineControllerAPI engines=ship.getEngineController();
                int brightness=Math.round(255*(1-blend));
                Color flame=new Color((brightness*3)/4,(brightness*9)/10,brightness,brightness);
                engines.fadeToOtherColor(id,flame,flame,ease(blend,0,.72f),ease(blend,0,.72f));
                for(var engine:engines.getShipEngines())if(!engine.isDisabled())
                    engines.setFlameLevel(engine.getEngineSlot(),1-blend);
            }
        }
    }
    @Override public void unapply(MutableShipStatsAPI stats,String id){
        stats.getMaxSpeed().unmodify(id);
        if(!(stats.getEntity() instanceof ShipAPI))return;
        Transit t=state((ShipAPI)stats.getEntity());if(t!=null && t.driving && !t.deployment){reveal(t);t.driving=false;}
    }
}
