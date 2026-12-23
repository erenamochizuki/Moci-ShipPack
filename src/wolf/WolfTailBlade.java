package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;
import java.io.IOException;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** The wire follows two live endpoints, as on the NZ-333. Artwork stays at native scale. */
public final class WolfTailBlade extends BaseCombatLayeredRenderingPlugin {
    public enum AfterAttack { RETRACT, HOVER }

    enum Flight { AUTO, DIRECT, LEFT, RIGHT, COMBO, GAP, TETHER }
    private float liftFrame = -1f;
    private boolean liftedCast;
    private static final float UNFOLD=.46f;
    private boolean deploying, autoAiming;
    private float hoverTime;
    private final java.util.function.BooleanSupplier manualCastPending;
    private static final float FLIGHT_RATE=1.25f;
    private Flight pendingShot;
    private ShipAPI pendingTarget;
    private final Vector2f pendingAim=new Vector2f();
    private float readyBearing=Float.NaN,aimTime;

    private static final String DEPLOYED="moci.wolf.tailDeployed";
    static final String ROOT=WolfClawStrike.ROOT+"tailblade/";
    static final float DURATION=6f;
    private static final float HOLD=.080f;
    private static final float WINCH_TRAVEL=.12f, WINCH_BLEND=.18f;
    private static final float TAKEUP=WINCH_TRAVEL+WINCH_BLEND;
    private static final float PIERCE=.032f, SEATED=.10f, EXTRACT=.10f;
    private static final float TERMINAL_SPEED=3900f;
    private static final float ATTACK_RANGE=1600f;
    private static final float PUNCTURE_DAMAGE=1200f*WolfImpactResponse.ATTACK_DAMAGE_SCALE;
    private static final float LONG_TIP=64f;
    // Top attachment row and tip span, measured on the source drawings including padding.
    private static final int[] PIN_ROW={2,11,8,7,5,4,3,2,1};
    private static final int[] SHORT_SPAN={23,21,22,23,24,23,22,20,18};
    private final ShipAPI ship;
    private final CombatEngineAPI engine;
    private final SpriteAPI[] shortTail=new SpriteAPI[9];
    final SpriteAPI body;
    private final SpriteAPI blade,wire;
    private final WolfArmExposure exposure=new WolfArmExposure();
    private final float[] shutter=new float[WolfArmExposure.SAMPLES*4];
    private final CastPath path=new CastPath();
    private final Vector2f root=new Vector2f(), previous=new Vector2f(), tip=new Vector2f();
    private final Vector2f ahead=new Vector2f();
    private float age=-1, angle,lastAngle,step, travel,previousTravel, stopTime,stopTravel;
    private float reelDuration, artworkRun, flightSpeed;
    private int haulRetries;
    private float retryReel,reelProgress,winchTime;
    private boolean haulReady;
    private static final int HAUL_SAMPLES=112;
    private final float[] haulX=new float[HAUL_SAMPLES+1],haulY=new float[HAUL_SAMPLES+1],haulS=new float[HAUL_SAMPLES+1];
    private final Vector2f railAnchor=new Vector2f(),railEnd=new Vector2f();
    private float hoverLength,hoverBlend,hoverBearing,bank;
    private static final float SWING_TIME=.19f, DOCK_TIME=.32f;
    private float dockTime=-1,dockRadius,dockBearing,dockTurn,dockPaid,dockStartProgress;
    private boolean clearedCarrier;
    private ShipAPI intendedTarget;
    private boolean reeling,stayOut,hovering,launchedFromHover;
    private final Vector2f hoverOffset=new Vector2f();
    private final Vector2f hoverVelocity=new Vector2f();
    private float stationHeading,stationRate,bladeYawRate;

    private void startStation() {
        stationHeading=ship.getFacing();
        stationRate=bladeYawRate=0;
        hoverVelocity.set(ship.getVelocity());
    }

    // The side the pilot wants to occupy can change faster than the free blade can orbit.
    private static float steerRate(float error,float speed,float response,float limit,float acceleration,float dt){
        float wanted=Math.max(-limit,Math.min(limit,error*response));
        return speed+Math.max(-acceleration*dt,Math.min(acceleration*dt,wanted-speed));
    }

    private void driftToStation(float dt){
        Vector2f goal=hoverPort(),carrierVelocity=ship.getVelocity();
        float ax=16f*(goal.x-root.x)+8f*(carrierVelocity.x-hoverVelocity.x);
        float ay=16f*(goal.y-root.y)+8f*(carrierVelocity.y-hoverVelocity.y);
        float scale=Math.min(1f,2300f/Math.max(1f,(float)Math.hypot(ax,ay)));
        hoverVelocity.translate(ax*scale*dt,ay*scale*dt);
        root.translate(hoverVelocity.x*dt,hoverVelocity.y*dt);
    }

    private enum Fetch { UNSEAT, OUT, PULL, OFFER, EXTRACT, DOCK }
    private Fetch fetch;
    private boolean rapidFetch, reversingFromHull;
    private float unseatAngle;
    private WolfHammerThrow cargo;
    private float fetchTime,fetchDuration,entryAngle,launchAngle,loadAngle;
    private final Vector2f fetchStart=new Vector2f(), fetchControl=new Vector2f();

    private final WolfHammerSeat bite;
    private boolean committedBite;

    boolean fetchHammer(WolfHammerThrow hammer,boolean urgent){
        if(!hammer.loose() || hammer.retrieving || fetch!=null || (!urgent && !readyForCast()))return false;
        beginFetch(hammer,urgent,false);
        return true;
    }
    Vector2f tetherEntryLocal(){return new Vector2f(embedded.localEntry);}
    boolean fetchFromTether(WolfHammerThrow hammer){
        if(!tetherSeated() || !hammer.loose() || hammer.retrieving || fetch!=null)return false;
        unseatAngle=angle-embedded.victim.getFacing();
        handOnCable=false;tetherTarget=null;
        cargo=hammer;cargo.retrieving=true;
        fetch=Fetch.UNSEAT;fetchTime=0;fetchDuration=.065f;
        return true;
    }
    private void beginFetch(WolfHammerThrow hammer,boolean urgent,boolean fromHull){
        boolean out=active();
        Vector2f start=out?new Vector2f(tip):point(socket(),ship.getFacing()+180f,SHORT_SPAN[0]);
        float heading=out?angle:ship.getFacing()+180f;
        // Preserve the live tip and blade span when redirecting an already deployed tail.
        float extension=out?(fullLength()?1f:unit(travel/Math.max(1f,artworkRun))):0f;
        cancel();
        rapidFetch=urgent;reversingFromHull=fromHull;
        cargo=hammer;cargo.retrieving=true;
        WolfSound.CABLE_OUT.play(ship);
        fetch=Fetch.OUT;fetchTime=age=0;travel=previousTravel=extension*110f;
        artworkRun=110f;flightSpeed=1400f;stopTime=dockTime=-1;hit=hullHit=false;
        launchedFromHover=false;wireCount=0;step=0;entryAngle=launchAngle=angle=lastAngle=heading;
        fetchStart.set(start);tip.set(start);root.set(point(start,angle,-bladeSpan(travel)));previous.set(root);
        bite.reset();committedBite=false;
        float gap=Misc.getDistance(start,cargo.center);
        fetchDuration=urgent?.048f+gap/7000f:.10f+gap/2050f;
        fetchControl.set(point(start,fromHull?heading+180f:heading,Math.min(135f,.12f*gap)));
        ship.setCustomData(DEPLOYED,true);aimAtVisibleHead();
    }
    private static void curve(Vector2f a,Vector2f b,Vector2f c,Vector2f d,float u,Vector2f out){
        float v=1-u;
        out.set(v*v*v*a.x+3*v*v*u*b.x+3*v*u*u*c.x+u*u*u*d.x,
                v*v*v*a.y+3*v*v*u*b.y+3*v*u*u*c.y+u*u*u*d.y);
    }
    private void aimAtVisibleHead(){
        Vector2f origin=cargo.localPoint(fetchControl);
        if(!bite.select(origin.x,origin.y)){
            // If the shaft blocks the direct line, clear only its nearest shoulder.
            float side=origin.x<0?-1f:1f;
            bite.select(side*40f,Math.min(origin.y,38f));
        }
        committedBite=fetchDuration-fetchTime<.022f;
    }
    private void fetchStep(float dt){
        age+=dt;fetchTime+=dt;
        float u=unit(fetchTime/fetchDuration);
        switch(fetch){
            case UNSEAT -> {
                if(!cargo.loose()){cancel();return;}
                ShipAPI hull=embedded.victim;
                Vector2f entry=WolfGrip.rotate(embedded.localEntry.x,embedded.localEntry.y,hull.getFacing());
                entry.translate(hull.getLocation().x,hull.getLocation().y);
                angle=hull.getFacing()+unseatAngle;
                tip.set(point(entry,angle,seatedDepth-(seatedDepth+36f)*smooth(u)));
                if(u>=1f){beginFetch(cargo,false,true);return;}
            }
            case OUT -> {
                if(!cargo.loose()){cancel();return;}
                Vector2f dest=cargo.worldPoint(bite.seat);
                float face=cargo.angle+(float)Math.toDegrees(Math.atan2(bite.direction.y,bite.direction.x));
                // The last tangent enters the first visible face along the arriving cable.
                float lead=Math.min(240f,Misc.getDistance(fetchControl,dest)/3f);
                Vector2f approach=point(dest,face,-lead);
                float v=1-u;
                float dx=v*v*(fetchControl.x-fetchStart.x)+2*v*u*(approach.x-fetchControl.x)+u*u*(dest.x-approach.x);
                float dy=v*v*(fetchControl.y-fetchStart.y)+2*v*u*(approach.y-fetchControl.y)+u*u*(dest.y-approach.y);
                float tangent=(float)Math.toDegrees(Math.atan2(dy,dx));
                angle=reversingFromHull?launchAngle+turn(launchAngle,tangent)*smooth(fetchTime/.10f):tangent;
                travel=Math.min(artworkRun,travel+1500f*dt);
                curve(fetchStart,fetchControl,approach,dest,u,tip);
                if(u>=1f){
                    cargo.hooked=true;cargo.velocity.set(0,0);entryAngle=face-cargo.angle;angle=face;
                    loadAngle=cargo.angle;fetchStart.set(tip);fetchTime=0;
                    float gap=Misc.getDistance(cargo.center,ship.getLocation());
                    fetchDuration=rapidFetch?.07f+gap/6000f:.11f+gap/2150f;
                    WolfSound.REEL.at(ship,tip);
                    fetch=Fetch.PULL;
                }
            }
            case PULL, OFFER -> {
                if(cargo.loose()){
                    Vector2f hand=WolfGrip.rotate(53,15,ship.getFacing()-90f).translate(ship.getLocation().x,ship.getLocation().y);
                    float gripYaw=ship.getFacing()-90f-54f;
                    float t=fetch==Fetch.OFFER?1f:smooth(u);
                    // Reel the puncture itself to the receiving hand. The body hangs from that point.
                    Vector2f finalOffset=WolfGrip.rotate(bite.seat.x,bite.seat.y,gripYaw);
                    float ax=fetchStart.x+(hand.x+finalOffset.x-fetchStart.x)*t;
                    float ay=fetchStart.y+(hand.y+finalOffset.y-fetchStart.y)*t;
                    cargo.angle=loadAngle+turn(loadAngle,gripYaw)*t;
                    Vector2f offset=WolfGrip.rotate(bite.seat.x,bite.seat.y,cargo.angle);
                    cargo.center.set(ax-offset.x,ay-offset.y);
                    cargo.hauledPose(dt);
                    if(u>=1 && fetch==Fetch.PULL){cargo.delivered=true;fetch=Fetch.OFFER;}
                }
                angle=cargo.angle+entryAngle;tip.set(cargo.worldPoint(bite.seat));
                // The installed arm rig signals grip; the thumb closes before we withdraw.
                if(!cargo.loose() && (cargo.phase==WolfHammerThrow.Phase.HELD || cargo.age>=WolfHammerThrow.FINGERS_CLOSED)){
                    fetch=Fetch.EXTRACT;fetchTime=0;fetchDuration=.073f;
                }
            }
            case EXTRACT -> {
                angle=cargo.angle+entryAngle;
                tip.set(point(cargo.worldPoint(bite.seat),angle,-28f*smooth(u)));
                if(u>=1){
                    cargo.releaseCable();fetchStart.set(tip);launchAngle=angle;
                    fetchControl.set(point(tip,angle+180f,85f));
                    WolfSound.CLAMP.play(ship);
                    fetch=Fetch.DOCK;fetchTime=0;fetchDuration=.22f;
                }
            }
            case DOCK -> {
                float aft=ship.getFacing()+180f;
                Vector2f end=point(socket(),aft,SHORT_SPAN[0]);
                Vector2f bend=point(end,aft,65);
                curve(fetchStart,fetchControl,bend,end,smooth(u),tip);
                angle=launchAngle+turn(launchAngle,aft)*smooth(u);
                travel=artworkRun*(1-smooth(u));
                if(u>=1){cancel();return;}
            }
        }
        root.set(point(tip,angle,-bladeSpan(travel)));
    }

    private boolean hit,removed;
    private ShipAPI aimedShip;
    private SocketHit embedded;
    private ShieldSlide shieldSlide;
    private boolean hullHit;
    private float releaseTime,seatedDepth;
    private int blurDraws;

    public WolfTailBlade(CombatEngineAPI engine,ShipAPI ship) {
        this(engine,ship,() -> false);
    }
    WolfTailBlade(CombatEngineAPI engine,ShipAPI ship,java.util.function.BooleanSupplier manualCastPending) {
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.manualCastPending=manualCastPending;
        bite=new WolfHammerSeat(WolfArmaments.giant(ship));
        this.engine=engine;
        this.ship=ship;
        shortTail[0]=load(WolfClawStrike.ROOT+"strike/tail.png");
        for(int i=1;i<shortTail.length;i++)shortTail[i]=load(ROOT+"lift"+i+".png");
        blade=load(ROOT+"blade.png");
        body=load(ROOT+"body.png");
        wire=load("graphics/fx/Moci_linebeamcore.png");
    }
    private static SpriteAPI load(String path){
        try {Global.getSettings().loadTexture(path);}
        catch(IOException ex){throw new IllegalStateException("Missing tail art "+path,ex);}
        return Global.getSettings().getSprite(path);
    }
    // Arrow tip maps to (91.25,151) on the 184 x 256 hull, pivot (92,128).
    Vector2f socket(){
        Vector2f offset=WolfGrip.rotate(1f,-21f,ship.getFacing()-90);
        return Vector2f.add(ship.getLocation(),offset,offset);
    }
    public void launchAt(Vector2f aim){launchAt(aim,null);}

    void launchAt(Vector2f aim,ShipAPI target){
        startCast(aim,target,Flight.AUTO);
    }
    public boolean launchDirectAt(Vector2f aim,ShipAPI target){
        return startCast(aim,target,Flight.DIRECT);
    }
    boolean readyForCast() {
        return !active() || (hovering && (pendingShot == null || autoAiming));
    }
    void liftForCast(float progress) {
        if (autoAiming && hovering) {
            pendingShot=null;
            autoAiming=false;
        }
        if (active()) return;
        liftFrame = 8f * smooth(progress);
        ship.setCustomData(DEPLOYED, true);
    }
    void clearLift() {
        if (liftFrame < 0) return;
        liftFrame = -1f;
        if (!active()) ship.removeCustomData(DEPLOYED);
    }
    boolean fireCombo(WolfAim aim) {
        return fireCombo(aim,Flight.COMBO);
    }
    boolean fireCombo(WolfAim aim,Flight flight) {
        boolean wasHovering = hovering;
        boolean fired = startCast(new Vector2f(aim.pointX, aim.pointY), aim.target, flight);
        if (fired) stayOut = wasHovering;
        else if(readyForCast()){
            commandShot(flight,aim);
            fired=pendingShot!=null || (active() && !hovering && !deploying);
        }
        clearLift();
        return fired;
    }
    boolean fireThroughGap(WolfShieldContest hold){
        Vector2f opening=hold.gapAim();
        return hold.progress>=.075f && opening!=null && hold.skin.leadsToHull() && startCast(opening,hold.target,Flight.GAP);
    }
    void deploy(){
        if(active())return;
        path.openGrip=null;
        startStation();
        age=travel=previousTravel=0;
        artworkRun=110f;angle=lastAngle=ship.getFacing()+180f;
        root.set(socket());previous.set(root);tip.set(point(root,angle,bladeSpan(0)));
        deploying=true;launchedFromHover=false;hullHit=false;hit=false;step=0;
        hovering=false;reeling=false;haulReady=false;dockTime=stopTime=-1;
        wireCount=0;recordWire(root.x,root.y,0);
        ship.setCustomData(DEPLOYED,true);
    }
    void commandShot(Flight flight,WolfAim aim){
        if(active() && !deploying && !hovering)return;
        Vector2f at=new Vector2f(aim.pointX,aim.pointY);
        if((!active() || hovering) && startCast(at,aim.target,flight)){
            stayOut=true;return;
        }
        if(!active())deploy();
        pendingShot=flight;pendingTarget=aim.target;pendingAim.set(at);aimTime=0;readyBearing=Float.NaN;
    }
    private void unfold(){
        float u=smooth(age/UNFOLD),v=1-u;
        Vector2f port=socket(),goal=hoverPort();
        Vector2f one=point(port,ship.getFacing()+180f,90f),two=point(goal,hoverAngle()+180f,90f);
        root.set(v*v*v*port.x+3*v*v*u*one.x+3*v*u*u*two.x+u*u*u*goal.x,
                 v*v*v*port.y+3*v*v*u*one.y+3*v*u*u*two.y+u*u*u*goal.y);
        float dx=v*v*(one.x-port.x)+2*v*u*(two.x-one.x)+u*u*(goal.x-two.x);
        float dy=v*v*(one.y-port.y)+2*v*u*(two.y-one.y)+u*u*(goal.y-two.y);
        angle+=(float)turn(angle,(float)Math.toDegrees(Math.atan2(dy,dx)));
        travel=artworkRun*u;tip.set(point(root,angle,bladeSpan(travel)));
        recordWire(root.x,root.y,age);
        if(age>=UNFOLD){deploying=false;enterHover();}
    }
    private void enterHover() {
        hovering=true;
        hoverTime=0f;
        autoAiming=false;
    }

    private boolean canAutoAttack(ShipAPI target) {
        if(!WolfAim.attackable(engine,ship,target))
            return false;
        FogOfWarAPI fog=engine.getFogOfWar(ship.getOwner());
        return (fog==null || fog.isVisible(target)) && Misc.getDistance(ship.getLocation(),target.getLocation())-target.getCollisionRadius()<=ATTACK_RANGE;
    }

    private ShipAPI attackTarget(ShipAPI requested,Vector2f aim){
        if(canAutoAttack(requested))return requested;
        if(canAutoAttack(ship.getShipTarget()))return ship.getShipTarget();
        ShipAPI nearest=null;
        float best=Float.POSITIVE_INFINITY;
        for(ShipAPI enemy:engine.getShips()){
            if(!canAutoAttack(enemy))continue;
            float distance=Misc.getDistance(aim,enemy.getLocation())-enemy.getCollisionRadius();
            if(distance<best){best=distance;nearest=enemy;}
        }
        return nearest;
    }

    private ShipAPI hoverTarget() {
        if(canAutoAttack(ship.getShipTarget())) return ship.getShipTarget();
        if(canAutoAttack(intendedTarget)) return intendedTarget;
        ShipAPI nearest=null;
        float best=Float.POSITIVE_INFINITY;
        for(ShipAPI other:engine.getShips()) {
            if(!other.isTargetable() || !canAutoAttack(other)) continue;
            float gap=Misc.getDistance(root,other.getLocation());
            if(gap<best){nearest=other;best=gap;}
        }
        return nearest;
    }

    private void withdrawFromHover() {
        Vector2f port=socket(), knot=new Vector2f();
        wireCount=0;
        for(int i=0;i<=HAUL_SAMPLES;i++){
            idleWire(port,root,i/(float)HAUL_SAMPLES,knot,angle);
            recordWire(knot.x,knot.y,age);
        }
        hovering=autoAiming=stayOut=haulReady=false;
        pendingTarget=null;pendingShot=null;
        stopTravel=travel;stopTime=age;releaseTime=age+HOLD+TAKEUP;retryReel=age;
        winchTime=Float.POSITIVE_INFINITY;
    }

    private void attackFromHover() {
        ShipAPI target=hoverTarget();
        if(target==null){withdrawFromHover();return;}
        if(startCast(target.getLocation(),target,Flight.COMBO))return;
        autoAiming=true;pendingShot=Flight.COMBO;pendingTarget=target;
        pendingAim.set(target.getLocation());aimTime=0f;readyBearing=Float.NaN;
    }

    private void aimFromHover(float dt){
        aimTime+=dt;
        if(aimTime>1.6f){pendingShot=null;pendingTarget=null;return;}
        if(pendingTarget!=null){
            if(!pendingTarget.isAlive() || !engine.isEntityInPlay(pendingTarget)){pendingShot=null;return;}
            pendingAim.set(pendingTarget.getLocation());
        }
        float desired=(float)Math.toDegrees(Math.atan2(pendingAim.y-root.y,pendingAim.x-root.x));
        if(pendingShot!=Flight.DIRECT){
            if(Float.isNaN(readyBearing)){
                int side=pendingShot==Flight.RIGHT?-1:pendingShot==Flight.LEFT?1:0;
                for(int i=0;i<24;i++){
                    float offset=(i+1)/2*15f*(i%2==0?-1:1);
                    float test=angle+offset;
                    if(path.plan(root,test,pendingAim,pendingTarget,ship,engine,true,side,pendingShot==Flight.COMBO)){
                        readyBearing=test;break;
                    }
                }
                if(Float.isNaN(readyBearing))readyBearing=desired;
            }
            desired=readyBearing;
        }
        float change=turn(angle,desired);
        if(Math.abs(change)>150f && Math.abs(turn(hoverAngle(),angle))<30f)
            change=Math.abs(change);
        bladeYawRate=steerRate(change,bladeYawRate,12f,400f,1800f,dt);
        angle+=Math.copySign(Math.min(Math.abs(change),Math.abs(bladeYawRate*dt)),bladeYawRate);
        keepBladeClear(root,angle);tip.set(point(root,angle,LONG_TIP));
        if(Math.abs(turn(angle,desired))<1f){
            boolean keepHovering=!autoAiming;
            if(startCast(pendingAim,pendingTarget,pendingShot)){
                stayOut=keepHovering;pendingShot=null;
            }else if(aimTime>.75f){
                pendingShot=null;
            }else{
                readyBearing=Float.NaN;
            }
        }
    }

    private ShipAPI tetherTarget;
    private boolean clawTether;
    private final Vector2f tetherHand=new Vector2f();
    private boolean handOnCable;
    boolean castTether(ShipAPI target){
        if(!readyForCast())return false;
        if(!startCast(target.getLocation(),target,Flight.TETHER))return false;
        clawTether=false;tetherTarget=target;handOnCable=false;return true;
    }
    boolean castClawTether(ShipAPI target){
        if(!castTether(target))return false;
        clawTether=true;return true;
    }
    boolean tetherSeated(){
        if(tetherTarget==null || embedded==null || reeling)return false;
        if(embedded.victim==tetherTarget)return true;
        return clawTether && embedded.victim.isAlive() && engine.isEntityInPlay(embedded.victim)
                && CastPath.sameShip(embedded.victim,tetherTarget);
    }
    boolean tetherFlying(){return active() && stopTime<0 && shieldSlide==null;}
    Vector2f cableEnd(){return new Vector2f(root);}
    void gripCable(Vector2f hand){tetherHand.set(hand);handOnCable=true;}
    void releaseCableHand(Vector2f port,float blend){
        if(blend>=1f)handOnCable=false;
        else tetherHand.translate((port.x-tetherHand.x)*blend,(port.y-tetherHand.y)*blend);
    }
    void letGoCable(){
        if(tetherSeated()){
            wireCount=0;
            Vector2f port=socket();recordWire(port.x,port.y,age);recordWire(root.x,root.y,age);
            retryReel=0;haulReady=false;
        }
        handOnCable=false;tetherTarget=null;
    }
    private boolean startCast(Vector2f aim,ShipAPI target,Flight flight){
        if(active() && !hovering)return false;
        if(flight!=Flight.GAP && flight!=Flight.TETHER){
            ShipAPI acquired=attackTarget(target,aim);
            if(acquired!=null && acquired!=target)aim=acquired.getLocation();
            target=acquired;
        }
        path.reachLimit=flight==Flight.TETHER?Math.max(ATTACK_RANGE,Misc.getDistance(ship.getLocation(),aim)+950f):ATTACK_RANGE;
        launchedFromHover=hovering;
        if(!hovering)startStation();
        Vector2f start=hovering?new Vector2f(root):socket();
        float heading=hovering?angle:ship.getFacing()+180f;
        float aimHeading=(float)Math.toDegrees(Math.atan2(aim.y-start.y,aim.x-start.x));
        boolean aligned=Math.abs(turn(heading,aimHeading))<=55f;
        path.openGrip=null;
        if(flight==Flight.GAP){
            WolfShieldContest hold=WolfShieldContest.of(ship);
            if(hold==null || !path.planGap(start,heading,hold,engine,hovering))return false;
        }else{
            boolean direct=(flight==Flight.TETHER || flight==Flight.DIRECT || (flight==Flight.AUTO && aligned)) && path.planDirect(start,heading,aim,target,ship,engine,hovering);
            // An aligned launch can still cross a live shield before it reaches the hull.
            if (direct && flight==Flight.AUTO && path.crossesShield(path.partialShield(target))) direct=false;
            if(!direct && !path.plan(start,heading,aim,target,ship,engine,hovering,
                    flight==Flight.RIGHT?-1:flight==Flight.LEFT?1:0, flight==Flight.COMBO)){
                if(target==null)return false;
                if(!path.planDirect(start,heading,aim,target,ship,engine,hovering)
                        && !path.planCloseCast(start,heading,aim,target,ship,hovering,
                            path.obstacles(engine,ship,target),1,flight==Flight.RIGHT?-1f:1f))return false;
            }
        }
        path.trackEntry(target);
        liftedCast = liftFrame >= 0;
        aimedShip=intendedTarget=target;
        clearedCarrier=hovering;
        ship.setCustomData(DEPLOYED,true);
        Vector2f[] paidPrefix=null;
        if(hovering){
            Vector2f feed=socket();
            paidPrefix=new Vector2f[24];
            for(int i=0;i<paidPrefix.length;i++){
                paidPrefix[i]=new Vector2f();
                idleWire(feed,root,i/(float)(paidPrefix.length-1),paidPrefix[i],angle);
            }
        }
        hovering=autoAiming=false;pendingShot=null;pendingTarget=null;stayOut=false;bank=0;dockTime=-1;
        artworkRun=Math.min(142f,path.rootLimit);
        flightSpeed=(flight==Flight.TETHER ? 1f : FLIGHT_RATE)*(launchedFromHover?470f:320f);

        hoverBlend=0;hoverOffset.set(0,0);
        reeling=false;haulReady=false;retryReel=0;reelProgress=0;winchTime=Float.POSITIVE_INFINITY;

        WolfSound.CABLE_OUT.play(ship);
        age=0;haulRetries=0;travel=previousTravel=0;stopTime=-1;hit=false;blurDraws=0;
        embedded=null;hullHit=false;seatedDepth=0;
        angle=heading;
        root.set(start);
        tip.set(point(root,angle,bladeSpan(0)));
        previous.set(root);lastAngle=angle;step=0;
        wireCount=0;paidAtGap=Float.POSITIVE_INFINITY;enteredGap=false;
        Vector2f feed=socket();
        recordWire(feed.x,feed.y,0);
        if(paidPrefix!=null)for(Vector2f knot:paidPrefix)recordWire(knot.x,knot.y,0);
        recordWire(root.x,root.y,0);
        return true;
    }
    public boolean active(){return age>=0 && !removed;}
    static boolean deployedOn(ShipAPI ship){return Boolean.TRUE.equals(ship.getCustomData().get(DEPLOYED));}
    public boolean hovering(){return hovering;}

    /** Select the end of the current cast before extraction begins. */
    public void setAfterAttack(AfterAttack state){
        if(active() && !reeling && !hovering && !(hit && !hullHit))stayOut=state==AfterAttack.HOVER;
    }
    void cancel(){
        if(cargo!=null)cargo.releaseCable();
        handOnCable=false;tetherTarget=null;cargo=null;fetch=null;
        path.openGrip=null;
        liftedCast=false;liftFrame=-1f;
        deploying=autoAiming=false;pendingShot=null;pendingTarget=null;reeling=false;
        releaseTarget();shieldSlide=null;
        age=-1;hovering=false;stayOut=false;
        ship.removeCustomData(DEPLOYED);
    }
    private void releaseTarget(){
        embedded=null;
    }
    void detach(){cancel(); removed=true;}
    @Override public boolean isExpired(){return removed || !ship.isAlive() || !engine.isEntityInPlay(ship);}
    @Override public float getRenderRadius(){return active()?Math.max(ATTACK_RANGE+500f,Misc.getDistance(ship.getLocation(),root)+LONG_TIP):100f;}
    private static float unit(float x){return Math.max(0,Math.min(1,x));}
    private static float smooth(float x){x=unit(x);return x*x*(3-2*x);}
    private static float turn(float a,float b){return ((b-a)%360f+540f)%360f-180f;}
    private static Vector2f point(Vector2f p,float angle,float length){
        double a=Math.toRadians(angle);return new Vector2f(p.x+(float)Math.cos(a)*length,p.y+(float)Math.sin(a)*length);
    }
    private static float bodyRadius(ShipAPI carrier){
        return Math.max(70f,Math.min(85f,carrier.getCollisionRadius()+10f));
    }
    private static float segmentGap(Vector2f p,float ax,float ay,float bx,float by){
        float dx=bx-ax,dy=by-ay;
        float u=unit(((p.x-ax)*dx+(p.y-ay)*dy)/Math.max(.0001f,dx*dx+dy*dy));
        return (float)Math.hypot(p.x-ax-u*dx,p.y-ay-u*dy);
    }
    private static boolean crossesCarrier(ShipAPI carrier,float ax,float ay,float bx,float by) {
        BoundsAPI bounds=carrier.getExactBounds();
        if(bounds==null)return true;
        bounds.update(carrier.getLocation(),carrier.getFacing());
        for(BoundsAPI.SegmentAPI edge:bounds.getSegments()){
            Vector2f a=edge.getP1(), b=edge.getP2();
            if(java.awt.geom.Line2D.linesIntersect(ax,ay,bx,by,a.x,a.y,b.x,b.y))return true;
        }
        return false;
    }
    /** Smoothed combat-space guides. Distances, including the collision sweep, use arc length. */
    private static final class CastPath {
        private static final int MAX_SAMPLES=2400;
        final Vector2f origin=new Vector2f(), aimPoint=new Vector2f(), drift=new Vector2f();
        final float[] x=new float[MAX_SAMPLES],y=new float[MAX_SAMPLES],distance=new float[MAX_SAMPLES];
        final float[] speedLimit=new float[MAX_SAMPLES];
        private final java.util.Random random=new java.util.Random();
        private final int[] deck={0,1,2};
        private int used=3,pattern=-1,count;
        private boolean closeCast;
        private final Vector2f hullOffset=new Vector2f();
        private float flightLimit,reachLimit=ATTACK_RANGE;
        private final Vector2f liveGoal=new Vector2f();

        void trackEntry(ShipAPI target) {
            flightLimit=rootLimit;
            liveGoal.set(x[count-1],y[count-1]);
            hullOffset.set(0,0);
            if(target==null || openGrip!=null)return;
            // Close casts end just inside the selected armour plate.
            float dx=x[count-1]-target.getLocation().x,dy=y[count-1]-target.getLocation().y;
            if(Math.hypot(dx,dy)<=target.getCollisionRadius()+10f)
                hullOffset.set(WolfGrip.rotate(dx,dy,-target.getFacing()));
        }

        private ShieldAPI partialShield(ShipAPI target) {
            ShieldAPI shield=target==null?null:target.getShield();
            return shield!=null && shield.isOn() && shield.getActiveArc()>.01f && shield.getActiveArc()<359.99f ? shield : null;
        }

        // Inspect the sampled flight all the way to contact. An exposed aim point can
        // still have a shield between the blade and the hull on an earlier bend.
        private boolean crossesShield(ShieldAPI shield) {
            if(shield==null)return false;
            Vector2f center=shield.getLocation();
            float radius=shield.getRadius(),r2=radius*radius;
            for(int i=1;i<count;i++){
                float ax=x[i-1]-center.x,ay=y[i-1]-center.y;
                float dx=x[i]-x[i-1],dy=y[i]-y[i-1],len2=dx*dx+dy*dy;
                if(len2<.0001f)continue;
                float dot=ax*dx+ay*dy, near=ax*ax+ay*ay-r2, end=near+2f*dot+len2;
                if((near<0f && end<0f) || (near>0f && end>0f && (dot>=0f || -dot>=len2))) continue;
                float det=dot*dot-len2*near;
                if(det<0f)continue;
                float root=(float)Math.sqrt(det);
                float t0=(-dot-root)/len2,t1=(-dot+root)/len2;
                if(t0>=0f && t0<=1f && shield.isWithinArc(new Vector2f(x[i-1]+dx*t0,y[i-1]+dy*t0)))return true;
                if(t1>=0f && t1<=1f && shield.isWithinArc(new Vector2f(x[i-1]+dx*t1,y[i-1]+dy*t1)))return true;
            }
            return false;
        }

        private static Vector2f exposedHullPoint(ShipAPI target,float bearing) {
            Vector2f center=target.getLocation();
            Vector2f outer=point(center,bearing,target.getCollisionRadius()*2f+50f);
            BoundsAPI bounds=target.getExactBounds();
            if(bounds==null)return point(center,bearing,.88f*target.getCollisionRadius());
            bounds.update(center,target.getFacing());Vector2f closest=null;float best=Float.POSITIVE_INFINITY;
            for(BoundsAPI.SegmentAPI edge:bounds.getSegments()){
                Vector2f p=Misc.intersectSegments(outer,center,edge.getP1(),edge.getP2());
                if(p==null)continue;
                float d=Misc.getDistance(outer,p);
                if(d<best){best=d;closest=p;}
            }
            return closest==null?center:closest.translate((center.x-closest.x)*.08f,(center.y-closest.y)*.08f);
        }
        float rootLimit, commit, chaseStart;

        private static final float SHIELDED_ROUTE_COST=1_000_000f;

        private int drawPattern(){
            if(used==deck.length){
                for(int i=deck.length-1;i>0;i--){
                    int j=random.nextInt(i+1),tmp=deck[i];deck[i]=deck[j];deck[j]=tmp;
                }
                if(deck[0]==pattern){int tmp=deck[0];deck[0]=deck[1];deck[1]=tmp;}
                used=0;
            }
            return deck[used++];
        }

        private float vary(float low,float high){
            return low+(high-low)*random.nextFloat();
        }

        private boolean plan(Vector2f port,float launchHeading,Vector2f aim,ShipAPI target,ShipAPI carrier,CombatEngineAPI engine,boolean fromHover){
            return plan(port,launchHeading,aim,target,carrier,engine,fromHover,0);
        }
        private boolean plan(Vector2f port,float launchHeading,Vector2f aim,ShipAPI target,ShipAPI carrier,
                             CombatEngineAPI engine,boolean fromHover,int fixedSide){
            return plan(port,launchHeading,aim,target,carrier,engine,fromHover,fixedSide,false);
        }
        private boolean plan(Vector2f port,float launchHeading,Vector2f aim,ShipAPI target,ShipAPI carrier,
                             CombatEngineAPI engine,boolean fromHover,int fixedSide,boolean preferDrawnPattern){
            closeCast=false;
            origin.set(port);
            drift.set(0,0);
            pattern=drawPattern();
            float dx=aim.x-port.x,dy=aim.y-port.y;
            float range=(float)Math.hypot(dx,dy);
            float bearing=range<1?launchHeading:(float)Math.toDegrees(Math.atan2(dy,dx));
            float reach=Math.max(85,Math.min(reachLimit,range));
            aimPoint.set(point(port,bearing,reach));
            float radius=target==null?35:Math.min(210,target.getCollisionRadius());
            float initialSide=random.nextBoolean()?1:-1;
            float launchRadius=vary(93,111);
            java.util.List<CombatEntityAPI> obstacles=obstacles(engine,carrier,target);
            ShieldAPI shield=partialShield(target);
            int preferred=fixedSide==0?pattern:1;
            boolean closeTarget=target!=null && range<radius+130f;
            if (preferDrawnPattern && closeTarget &&
                    drawCloseCast(port,launchHeading,aim,target,carrier,fromHover,obstacles,preferred,initialSide,shield))
                return true;
            float best=Float.POSITIVE_INFINITY;
            float chosenSide=0,chosenRadius=0,chosenEntry=0;
            int chosenPattern=preferred;
            for(int pass=0;pass<(fixedSide==0?3:1);pass++){
                if (preferDrawnPattern && chosenSide != 0 && best<SHIELDED_ROUTE_COST) break;
                int style=(preferred+pass)%3;
                for(int attempt=0;attempt<(shield==null?6:12);attempt++){
                    float side=fixedSide!=0?fixedSide:attempt%2==0?initialSide:-initialSide;
                    float first=fixedSide!=0?92f+18f*attempt:launchRadius+25f*(attempt/2);
                    float offset=switch(style){case 0 -> 46f;case 1 -> 73f;default -> 100f;};
                    float entry=bearing-side*offset;
                    if(attempt>=6)entry=shield.getFacing()+(attempt/2-4)*(360f-shield.getActiveArc())*.30f;
                    if(!drawFeint(port,launchHeading,entry,side,first,radius,fromHover))continue;
                    if(!clearDrawing(carrier,fromHover,obstacles) || clipsFeint(target))continue;
                    float armor=armorAtEntry(target,entry);
                    float rank=distance[count-1]*.12f+armor*500f+(pass==0?0:58f);
                    if(crossesShield(shield))rank+=SHIELDED_ROUTE_COST;
                    if(rank>=best)continue;
                    best=rank;chosenSide=side;chosenRadius=first;chosenEntry=entry;chosenPattern=style;
                }
            }
            if (chosenSide == 0) {
                if(!preferDrawnPattern)return false;
                if(closeTarget)return shield!=null &&
                        drawCloseCast(port,launchHeading,aim,target,carrier,fromHover,obstacles,preferred,initialSide,null);
                if(range>320)return false;
                return planCloseCast(port, launchHeading, aim, target, carrier, fromHover, obstacles, preferred, initialSide);
            }
            pattern=chosenPattern;
            drawFeint(port,launchHeading,chosenEntry,chosenSide,chosenRadius,radius,fromHover);
            prepareSpeeds(reach);
            return true;
        }

        // From a grapple there may be no crossing lane between the two hulls.
        // Pay the wire out behind the backpack and sweep around the outside.
        private boolean planCloseCast(Vector2f port, float heading, Vector2f aim, ShipAPI target,
                                      ShipAPI carrier, boolean fromHover, java.util.List<CombatEntityAPI> obstacles,
                                      int preferred, float firstSide) {
            ShieldAPI shield=partialShield(target);
            return (shield!=null && drawCloseCast(port,heading,aim,target,carrier,fromHover,obstacles,preferred,firstSide,shield))
                    || drawCloseCast(port,heading,aim,target,carrier,fromHover,obstacles,preferred,firstSide,null);
        }

        private boolean drawCloseCast(Vector2f port,float heading,Vector2f aim,ShipAPI target,
                                      ShipAPI carrier,boolean fromHover,java.util.List<CombatEntityAPI> obstacles,
                                      int preferred,float firstSide,ShieldAPI shield) {
            float reach = Vector2f.sub(aim,port,null).length();
            float clearance = bodyRadius(carrier);
            float forward=(float)Math.toDegrees(Math.atan2(aim.y-carrier.getLocation().y,aim.x-carrier.getLocation().x));
            float hull=target==null?30f:target.getCollisionRadius();
            float approach=shield==null?forward:shield.getFacing()+180f;
            for (int pass=0; pass<3; pass++) {
                int style=(preferred+pass)%3;
                float width=Math.max(clearance*1.65f,hull*.85f+55f)*(1+.15f*style);
                for (float side : new float[]{firstSide,-firstSide}) {
                    float sideBearing=forward+side*90f;
                    Vector2f apex=point(carrier.getLocation(),sideBearing,width);
                    Vector2f high=point(aim,approach,hull+width*1.5f);
                    Vector2f bend=point(point(aim,forward,hull+width*.69f),sideBearing+180,width);
                    Vector2f contact=new Vector2f(aim);
                    if (target!=null && target.getExactBounds()!=null) {
                        // Aim just inside the armor on the incoming side. The
                        // center of a grappled ship can be inside our clearance.
                        BoundsAPI bounds=target.getExactBounds();
                        bounds.update(target.getLocation(),target.getFacing());
                        float best=Float.POSITIVE_INFINITY;
                        for (BoundsAPI.SegmentAPI edge : bounds.getSegments()) {
                            Vector2f at=Misc.intersectSegments(high,aim,edge.getP1(),edge.getP2());
                            if (at==null) continue;
                            float d=Vector2f.sub(at,high,null).lengthSquared();
                            if (d<best) { best=d; contact.set(at); }
                        }
                        contact.translate((aim.x-contact.x)*.12f,(aim.y-contact.y)*.12f);
                    }
                    count=0; add(port.x,port.y);
                    cubic(port,point(port,heading,width*1.03f),point(apex,forward+180,width*.84f),apex);
                    feintStart=distance[count-1];
                    // Pass the target on the outside before crossing its bearing.
                    Vector2f shoulder=point(point(aim,forward,hull+width*.47f),sideBearing,width*.42f);
                    float crossing=forward-side*59f;
                    cubic(apex,point(apex,forward,width*.62f),point(shoulder,crossing+180,width*.60f),shoulder);
                    cubic(shoulder,point(shoulder,crossing,width*.58f),point(bend,forward+180,width*.41f),bend);
                    cubic(bend,point(bend,forward,width*.53f),point(high,sideBearing+180,width*.53f),high);
                    strikeStart=distance[count-1];
                    cubic(high,point(high,sideBearing,width*.42f),point(contact,approach,width*.85f),contact);
                    if (!clearDrawing(carrier,fromHover,obstacles,true) || clipsFeint(target) || crossesShield(shield)) continue;
                    aimPoint.set(aim); pattern=style;
                    prepareSpeeds(reach);
                    closeCast=true;
                    return true;
                }
            }
            return false;
        }

        private void cubic(Vector2f a,Vector2f b,Vector2f c,Vector2f d) {
            for(int i=1;i<=90;i++){
                float u=i/90f,v=1-u;
                add(v*v*v*a.x+3*v*v*u*b.x+3*v*u*u*c.x+u*u*u*d.x,
                    v*v*v*a.y+3*v*v*u*b.y+3*v*u*u*c.y+u*u*u*d.y);
            }
        }

        private java.util.List<CombatEntityAPI> obstacles(CombatEngineAPI engine,ShipAPI carrier,ShipAPI target){
            java.util.List<CombatEntityAPI> obstacles=new java.util.ArrayList<>();
            for(ShipAPI other:engine.getShips()){
                if(other!=carrier && !sameShip(other,target) && engine.isEntityInPlay(other) && !other.isPhased() && other.getCollisionClass()!=CollisionClass.NONE)
                    obstacles.add(other);
            }
            obstacles.addAll(engine.getAsteroids());
            return obstacles;
        }
        private WolfShieldContest openGrip;
        private float gapStation,gapHeading;
        private final Vector2f gapCenter=new Vector2f();
        // The ordinary collision outline still includes the arms in their neutral pose.
        // At an open grip the blade may pass between the spread hands, outside the torso.
        private boolean betweenHands(float clearance,float px,float py){
            if(openGrip==null || openGrip.done || clearance<12f)return false;
            Vector2f seam=openGrip.contact();
            return Math.hypot(px-seam.x,py-seam.y)<112f;
        }
        private boolean planGap(Vector2f port,float heading,WolfShieldContest hold,CombatEngineAPI engine,boolean fromHover){
            openGrip=hold;ShipAPI target=hold.target;
            Vector2f at=hold.gapAim(), center=target.getShield().getLocation();
            if(at==null)return false;
            float outward=(float)Math.toDegrees(Math.atan2(at.y-center.y,at.x-center.x));
            float span=fromHover?LONG_TIP:23f;
            Vector2f nose=point(port,heading,span);
            var nearby=obstacles(engine,hold.wolf,target);
            origin.set(port);drift.set(0,0);closeCast=true;
            gapCenter.set(center);gapHeading=target.getFacing();
            float r=target.getShield().getRadius();
            for(int attempt=0;attempt<14;attempt++){
                int side=(attempt%2==0?1:-1);
                float offset=Math.min(hold.skin.openingWidth()*.42f,17f)*(1f-.145f*(attempt/2));
                Vector2f back=point(point(at,outward,181f),outward+90f,-side*42f);
                Vector2f coast=point(point(at,outward,205f),outward+90f,side*(112f+9f*(attempt/2)));
                float departing=outward-side*20f;
                float comingIn=outward+180f+side*17f;
                Vector2f gate=hold.skin.thrustGuide(-58f,side,offset,new Vector2f());
                Vector2f next=hold.skin.thrustGuide(-52f,side,offset,new Vector2f());
                float entry=(float)Math.toDegrees(Math.atan2(next.y-gate.y,next.x-gate.x));
                count=0;add(port.x,port.y);lineTo(nose.x,nose.y);
                cubic(nose,point(nose,heading,37f),point(back,departing+180f,43f),back);
                feintStart=distance[count-1];
                cubic(back,point(back,departing,155f),point(coast,comingIn+180f,155f),coast);
                strikeStart=distance[count-1];
                cubic(coast,point(coast,comingIn,66f),point(gate,entry+180f,57f),gate);
                Vector2f sample=new Vector2f();
                for(int depth=-56;depth<=r+2;depth+=2){
                    hold.skin.thrustGuide(depth,side,offset,sample);
                    add(sample.x,sample.y);
                    if(depth==0)gapStation=distance[count-1];
                }
                if(!clearDrawing(hold.wolf,fromHover,nearby,true) || !fitsThrust(hold))continue;
                aimPoint.set(target.getLocation());pattern=4;prepareSpeeds(distance[count-1]);return true;
            }
            return false;
        }
        // Reserve a passage to the first reachable piece of armour before
        // release. The live sweep still checks the opening if either hand moves.
        private boolean fitsThrust(WolfShieldContest hold){
            ShieldAPI shield=hold.target.getShield();
            BoundsAPI hull=hold.target.getExactBounds();
            if(hull!=null)hull.update(hold.target.getLocation(),hold.target.getFacing());
            Vector2f a=new Vector2f(),b=new Vector2f(),back=new Vector2f(),point=new Vector2f();
            at(gapStation-16f,a);
            for(float s=gapStation-13f;s<distance[count-1];s+=3f){
                at(s,b);at(s-LONG_TIP,back);
                float dx=back.x-b.x,dy=back.y-b.y,scale=LONG_TIP/Math.max(.01f,(float)Math.hypot(dx,dy));
                for(int k=0;k<=20;k++){
                    float u=k/20f;
                    point.set(b.x+dx*scale*u,b.y+dy*scale*u);
                    if(hold.skin.clearance(shield,point)<halfBladeWidth(u)+.12f)return false;
                }
                if(hull!=null){
                    for(BoundsAPI.SegmentAPI edge:hull.getSegments())
                        if(Misc.intersectSegments(a,b,edge.getP1(),edge.getP2())!=null)return true;
                }else if(Misc.getDistance(b,hold.target.getLocation())<=hold.target.getCollisionRadius())return true;
                if(WolfClawSurface.componentAt(hold.target,b)!=null)return true;
                a.set(b);
            }
            return false;
        }
        private boolean planDirect(Vector2f port,float heading,Vector2f aim,ShipAPI target,
                                   ShipAPI carrier,CombatEngineAPI engine,boolean fromHover){
            boolean initial=drawDirect(port,heading,aim,target,carrier,engine,fromHover);
            ShieldAPI shield=partialShield(target);
            if(shield==null || (initial && !crossesShield(shield)))return initial;
            float opening=360f-shield.getActiveArc();
            for(int i=0;i<7;i++){
                float side=(i%2==0?-1:1)*((i+1)/2)*.145f;
                Vector2f at=exposedHullPoint(target,shield.getFacing()+180f+side*opening);
                if(drawDirect(port,heading,at,target,carrier,engine,fromHover) && !crossesShield(shield))return true;
            }
            // Move the launch turn to the open side, then keep a straight final thrust.
            // Only consider this when every shorter direct approach crosses the live shield.
            for(int i=0;i<6;i++){
                float side=i%2==0?1f:-1f;
                float outward=shield.getFacing()+180f+side*opening*(.41f-.12f*(i/2));
                Vector2f contact=exposedHullPoint(target,outward);
                if(Misc.getDistance(port,contact)>reachLimit)continue;
                float radius=shield.getRadius();
                Vector2f entry=point(contact,outward,Math.max(80f,.45f*radius));
                Vector2f gate=point(point(shield.getLocation(),outward,radius+115f),
                        outward+side*90f,radius*.80f+65f);
                if(!drawDirect(port,heading,gate,target,carrier,engine,fromHover) ||
                        Misc.getDistance(aimPoint,gate)>1f) continue;
                float incoming=(float)Math.toDegrees(Math.atan2(y[count-1]-y[count-2],x[count-1]-x[count-2]));
                float bend=Misc.getDistance(entry,gate)*.62f;
                cubic(gate,point(gate,incoming,bend),point(entry,outward,bend),entry);
                strikeStart=distance[count-1];lineTo(contact.x,contact.y);
                if(crossesShield(shield) || clipsFeint(target) || !clearDrawing(carrier,fromHover,obstacles(engine,carrier,target)))continue;
                aimPoint.set(contact);prepareSpeeds(Misc.getDistance(port,contact));
                return true;
            }
            return initial && drawDirect(port,heading,aim,target,carrier,engine,fromHover);
        }
        private boolean drawDirect(Vector2f port,float heading,Vector2f aim,ShipAPI target,
                                   ShipAPI carrier,CombatEngineAPI engine,boolean fromHover){
            closeCast=false;
            origin.set(port);drift.set(0,0);
            float dx=aim.x-port.x,dy=aim.y-port.y,range=(float)Math.hypot(dx,dy);
            if(range<LONG_TIP+8f)return false;
            float bearing=(float)Math.toDegrees(Math.atan2(dy,dx));
            float reach=Math.min(reachLimit,range);
            aimPoint.set(point(port,bearing,reach));
            float span=fromHover?LONG_TIP:23f;
            Vector2f nose=point(port,heading,span);
            float aimBearing=(float)Math.toDegrees(Math.atan2(aimPoint.y-nose.y,aimPoint.x-nose.x));
            float error=turn(heading,aimBearing);
            float side=Math.copySign(1f,error),radius=92f;
            Vector2f center=point(nose,heading+side*90f,radius);
            float ox=aimPoint.x-center.x,oy=aimPoint.y-center.y,dist=(float)Math.hypot(ox,oy);
            if(dist<=radius+5f)return false;
            float exit=(float)Math.toDegrees(Math.atan2(oy,ox)+side*Math.asin(radius/dist));
            float sweep=turn(heading,exit);
            if(sweep*side<0f)sweep+=side*360f;
            if(Math.abs(sweep)>245f)return false;
            count=0;add(port.x,port.y);lineTo(nose.x,nose.y);
            if(Math.abs(sweep)>.02f)arc(center,radius,heading-side*90f,sweep);
            strikeStart=distance[count-1];feintStart=0;
            lineTo(aimPoint.x,aimPoint.y);
            if(!clearDrawing(carrier,fromHover,obstacles(engine,carrier,target)))return false;
            pattern=3;prepareSpeeds(reach);
            return true;
        }
        // Each sprite animation has a release turn, a crossing stroke and one
        // opposite bend into the strike. Adjacent strokes share the same tangent.
        float feintStart,strikeStart;
        private boolean drawFeint(Vector2f port,float launch,float entry,float side,float first,float hull,boolean fromHover){
            float second=82f+.14f*hull;
            Vector2f release=point(port,launch,fromHover?155f:51f);
            Vector2f finish=point(aimPoint,entry,-(hull+78f));
            Vector2f c1=point(release,launch+side*90,first),c2=point(finish,entry-side*90,second);
            float dx=c2.x-c1.x,dy=c2.y-c1.y;
            float span=(float)Math.hypot(dx,dy);
            if(span<first+second+12f)return false;
            float crossing=(float)Math.toDegrees(Math.atan2(dy,dx)+Math.asin(side*(first+second)/span));
            float open=(side*(crossing-launch)+720f)%360f;
            float close=(-side*(entry-crossing)+720f)%360f;
            if(open>279 || close>203 || close<13)return false;
            count=0;add(port.x,port.y);lineTo(release.x,release.y);
            arc(c1,first,launch-side*90,side*open);
            // The feint begins when the sprite first presents the point at the
            // target during its opening bank, before it sweeps across the hull.
            feintStart=distance[count-1];
            for(int i=1;i<count;i++){
                if(distance[i]<Math.max(90f,fromHover?175f:0f))continue;
                double direction=Math.atan2(y[i]-y[i-1],x[i]-x[i-1]);
                double toHull=Math.atan2(aimPoint.y-y[i],aimPoint.x-x[i]);
                if(Math.cos(direction-toHull)>.96){feintStart=distance[i];break;}
            }
            float crossStart=distance[count-1];
            Vector2f secondStart=point(c2,crossing+side*90,second);
            lineTo(secondStart.x,secondStart.y);
            strikeStart=distance[count-1];
            arc(c2,second,crossing+side*90,-side*close);
            lineTo(aimPoint.x,aimPoint.y);
            softenSweep(crossStart,crossing);

            return true;
        }
        private final float[] softX=new float[MAX_SAMPLES],softY=new float[MAX_SAMPLES];
        private void softenSweep(float crossStart,float bearing){
            // Carry the changing heading through the cross pass. Keep the launch
            // tangent and the final entry point pinned to their sprite anchors.
            float corridor=strikeStart-crossStart;
            double angle=Math.toRadians(bearing);
            float nx=-(float)Math.sin(angle),ny=(float)Math.cos(angle);
            float midX=x[segment((crossStart+strikeStart)*.5f)]-origin.x;
            float midY=y[segment((crossStart+strikeStart)*.5f)]-origin.y;
            float away=nx*midX+ny*midY;
            float breadth=Math.copySign(Math.min(47f,corridor*.12f),away);
            int feintIndex=segment(feintStart),strikeIndex=segment(strikeStart);
            for(int i=1;i<count-1;i++){
                float u=unit((distance[i]-crossStart)/Math.max(1f,corridor));
                float bow=(float)Math.sin(Math.PI*u);
                x[i]+=breadth*bow*bow*nx;
                y[i]+=breadth*bow*bow*ny;
            }
            // Blend neighboring poses over equal distances. This eases the
            // curvature on either side of each bank, independently of frame rate.
            float total=distance[count-1];
            for(int i=0;i<count;i++){
                float s=distance[i],support=Math.min(124f,Math.min(s,total-s)*.8f);
                float sx=0,sy=0,weight=0;
                for(int k=-10;k<=10;k++){
                    float t=k*.10f,at=s+t*support;
                    int j=segment(at);
                    float f=unit((at-distance[j])/Math.max(.0001f,distance[j+1]-distance[j]));
                    float w=(1-t*t)*(1-t*t);
                    sx+=w*(x[j]+f*(x[j+1]-x[j]));
                    sy+=w*(y[j]+f*(y[j+1]-y[j]));
                    weight+=w;
                }
                softX[i]=sx/weight;softY[i]=sy/weight;
            }
            System.arraycopy(softX,1,x,1,count-2);
            System.arraycopy(softY,1,y,1,count-2);
            for(int i=1;i<count;i++)distance[i]=distance[i-1]+(float)Math.hypot(x[i]-x[i-1],y[i]-y[i-1]);
            feintStart=distance[feintIndex];strikeStart=distance[strikeIndex];
        }
        private void arc(Vector2f center,float radius,float start,float sweep){
            int n=(int)Math.ceil(Math.abs(sweep)/1.7);
            for(int i=1;i<=n;i++){
                Vector2f v=point(center,start+sweep*i/n,radius);
                add(v.x,v.y);
            }
        }
        private boolean clipsFeint(ShipAPI target){
            if(target==null)return false;
            BoundsAPI bounds=target.getExactBounds();
            if(bounds!=null)bounds.update(target.getLocation(),target.getFacing());
            for(int i=0;i<count-1 && distance[i]<strikeStart;i+=4){
                int j=Math.min(i+4,count-1);
                if(segmentGap(target.getLocation(),x[i],y[i],x[j],y[j])>target.getCollisionRadius()+8)continue;
                if(bounds==null)return true;
                Vector2f a=new Vector2f(x[i],y[i]),b=new Vector2f(x[j],y[j]);
                for(BoundsAPI.SegmentAPI edge:bounds.getSegments())
                    if(Misc.intersectSegments(a,b,edge.getP1(),edge.getP2())!=null)return true;
            }
            return false;
        }
        private float armorAtEntry(ShipAPI target,float entry){
            if(target==null || target.getArmorGrid()==null || target.getExactBounds()==null)return 1;
            Vector2f middle=target.getLocation();
            Vector2f from=point(middle,entry+180f,target.getCollisionRadius()*2+120);
            BoundsAPI hull=target.getExactBounds();hull.update(middle,target.getFacing());
            float best=Float.POSITIVE_INFINITY;Vector2f first=null;
            for(BoundsAPI.SegmentAPI edge:hull.getSegments()){
                Vector2f p=Misc.intersectSegments(from,middle,edge.getP1(),edge.getP2());
                if(p==null)continue;
                float d=Vector2f.sub(p,from,null).lengthSquared();
                if(d<best){best=d;first=p;}
            }
            if(first==null)return 1;
            ArmorGridAPI grid=target.getArmorGrid();
            int[] cell=grid.getCellAtLocation(point(first,entry,2));
            return cell==null?1:grid.getArmorValue(cell[0],cell[1])/Math.max(.001f,grid.getMaxArmorInCell());
        }
        private static boolean sameShip(ShipAPI other,ShipAPI target){
            if(target==null)return false;
            ShipAPI a=other,b=target;
            while(a.getParentStation()!=null && a.getParentStation()!=a)a=a.getParentStation();
            while(b.getParentStation()!=null && b.getParentStation()!=b)b=b.getParentStation();
            return a==b;
        }
        private void lineTo(float endX,float endY){
            float sx=x[count-1],sy=y[count-1];
            int n=Math.min(450,(int)Math.ceil(Math.hypot(endX-sx,endY-sy)/6));
            for(int i=1;i<=n;i++)add(sx+(endX-sx)*i/n,sy+(endY-sy)*i/n);
        }
        private boolean clearDrawing(ShipAPI carrier,boolean fromHover,java.util.List<CombatEntityAPI> obstacles){
            return clearDrawing(carrier,fromHover,obstacles,false);
        }
        private boolean clearDrawing(ShipAPI carrier,boolean fromHover,java.util.List<CombatEntityAPI> obstacles,
                                     boolean allowCrossingOnStrike){
            boolean leftHull=fromHover;
            // Reserve room for the moving target offset and the bank lag on the crossing pass.
            float ownRadius=bodyRadius(carrier);
            for(int i=0;i<count-1;i++){
                float dx=x[i+1]-x[i],dy=y[i+1]-y[i],ds=distance[i+1]-distance[i];
                if(ds<.001f)continue;
                if(distance[i]<(fromHover?LONG_TIP:23f))continue;
                float span=fromHover?LONG_TIP:23f+41f*smooth((distance[i]-77f)/80f);
                float backX=x[i]-span*dx/ds,backY=y[i]-span*dy/ds;
                if(openGrip!=null){
                    int j=segment(Math.max(0f,distance[i]-span));
                    float vx=x[i]-x[j],vy=y[i]-y[j],len=Math.max(.01f,(float)Math.hypot(vx,vy));
                    backX=x[i]-span*vx/len;backY=y[i]-span*vy/len;
                }
                float clearance=segmentGap(carrier.getLocation(),backX,backY,x[i],y[i]);
                if(clearance>ownRadius+2)leftHull=true;
                if(leftHull && !betweenHands(clearance,x[i],y[i]) && clearance<ownRadius+14f*smooth((distance[i]-185f)/60f)
                        && (!allowCrossingOnStrike || distance[i]<strikeStart ||
                            crossesCarrier(carrier,backX,backY,x[i],y[i])))return false;
                if(!leftHull && distance[i]>ownRadius*2)return false;
                for(CombatEntityAPI obj:obstacles)
                    if(segmentGap(obj.getLocation(),backX,backY,x[i],y[i])<obj.getCollisionRadius()+12)return false;
            }
            // A nonlocal crossing or an overlapping return stroke would reuse the trail.
            for(int i=0;i<count-1;i+=3){
                int a=Math.min(i+3,count-1);
                for(int j=a+1;j<count-1;j+=3){
                    if(distance[j]-distance[a]<145)continue;
                    int b=Math.min(j+3,count-1);
                    if(!java.awt.geom.Line2D.linesIntersect(x[i],y[i],x[a],y[a],x[j],y[j],x[b],y[b]))continue;
                    if (allowCrossingOnStrike && distance[j]>=strikeStart) {
                        float ax=x[a]-x[i],ay=y[a]-y[i],bx=x[b]-x[j],by=y[b]-y[j];
                        if (Math.abs(ax*by-ay*bx)>.40f*Math.hypot(ax,ay)*Math.hypot(bx,by)) continue;
                    }
                    return false;
                }
            }
            return leftHull;
        }
        private void prepareSpeeds(float reach){
            rootLimit=distance[count-1]-LONG_TIP;
            commit=distance[count-1]-Math.min(185f,reach*.61f);
            chaseStart=Math.min(commit*.8f,feintStart);
            // Lateral acceleration sets the speed in each bend; brake before tight turns.
            speedLimit[0]=speedLimit[count-1]=TERMINAL_SPEED;
            for(int i=1;i<count-1;i++){
                float ax=x[i]-x[i-1],ay=y[i]-y[i-1],bx=x[i+1]-x[i],by=y[i+1]-y[i];
                float cross=Math.abs(ax*by-ay*bx);
                float chord=(float)Math.hypot(ax+bx,ay+by);
                float curvature=2*cross/Math.max(.001f,(distance[i]-distance[i-1])*(distance[i+1]-distance[i])*chord);
                float sweep=smooth((distance[i]-feintStart+70f)/115f);
                float cut=smooth((distance[i]-strikeStart+55f)/85f);
                float max=1230f+1750f*sweep+(TERMINAL_SPEED-2980f)*cut;
                float lateral=19000f+66000f*sweep+13000f*cut;
                speedLimit[i]=Math.min(max,(float)Math.sqrt(lateral/Math.max(.0001f,curvature)));
            }
            for(int i=count-2;i>=0;i--){
                float next=speedLimit[i+1];
                speedLimit[i]=Math.min(speedLimit[i],(float)Math.sqrt(next*next+32000f*(distance[i+1]-distance[i])));
            }
        }

        private void add(float xx,float yy){
            x[count]=xx;y[count]=yy;
            distance[count]=count==0?0:distance[count-1]+(float)Math.hypot(xx-x[count-1],yy-y[count-1]);
            count++;
        }
        private int segment(float s){
            int lo=0,hi=count-1;
            while(hi-lo>1){int mid=(hi+lo)>>>1;if(distance[mid]<=s)lo=mid;else hi=mid;}
            return lo;
        }
        float speedAt(float s){
            int i=segment(s);float u=unit((s-distance[i])/Math.max(.001f,distance[i+1]-distance[i]));
            return speedLimit[i]+u*(speedLimit[i+1]-speedLimit[i]);
        }
        void follow(ShipAPI target,Vector2f tip,float speed,float dt){
            Vector2f offset=WolfGrip.rotate(hullOffset.x,hullOffset.y,target.getFacing());
            float px=target.getLocation().x+offset.x,py=target.getLocation().y+offset.y;
            // Short interception lead shrinks to zero at the actual contact point.
            float lead=Math.min(.19f,(float)Math.hypot(px-tip.x,py-tip.y)/Math.max(850f,speed));
            float omega=(float)Math.toRadians(target.getAngularVelocity());
            float dx=px+(target.getVelocity().x-omega*offset.y)*lead-origin.x;
            float dy=py+(target.getVelocity().y+omega*offset.x)*lead-origin.y;
            float scale=Math.min(1f,reachLimit/Math.max(1f,(float)Math.hypot(dx,dy)));
            liveGoal.set(origin.x+dx*scale,origin.y+dy*scale);
            float ex=liveGoal.x-x[count-1]-drift.x;
            float ey=origin.y+dy*scale-y[count-1]-drift.y;
            float gain=Math.min(1f-(float)Math.exp(-dt/.020f),
                    Math.max(1850f,speed)*dt/Math.max(.001f,(float)Math.hypot(ex,ey)));
            drift.translate(ex*gain,ey*gain);
        }
        void allowRunout(Vector2f tip,float travel){
            if(travel+1f<flightLimit)return;
            float gap=Misc.getDistance(tip,liveGoal);
            if(gap>1f)flightLimit=Math.min(rootLimit+reachLimit,
                    travel+Math.max(60f,Math.min(420f,gap*1.5f)));
        }
        void at(float s,Vector2f p){
            int i=segment(s);
            float u=unit((s-distance[i])/Math.max(.001f,distance[i+1]-distance[i]));
            if(openGrip!=null && !openGrip.done){
                float px=x[i]+u*(x[i+1]-x[i]),py=y[i]+u*(y[i+1]-y[i]);
                Vector2f center=openGrip.target.getShield().getLocation();
                double yaw=Math.toRadians(turn(gapHeading,openGrip.target.getFacing()));
                float dx=px-gapCenter.x,dy=py-gapCenter.y;
                float weight=smooth(s/Math.max(1f,strikeStart));
                p.set(px+weight*(center.x+(float)(dx*Math.cos(yaw)-dy*Math.sin(yaw))-px),
                      py+weight*(center.y+(float)(dx*Math.sin(yaw)+dy*Math.cos(yaw))-py));
                return;
            }
            float lead=smooth((s-chaseStart)/Math.max(1,rootLimit-chaseStart));
            p.set(x[i]+u*(x[i+1]-x[i])+lead*drift.x,y[i]+u*(y[i+1]-y[i])+lead*drift.y);
        }
    }

    // Let the original short blade clear the hull. Only swap art after the eight poses;
    // the replacement first occupies the same projected length as the last drawing.
    private float drawing(float distance){
        if (liftedCast && !reeling) return 8f;
        return 8f*unit((distance/artworkRun-.07f)/.56f);
    }
    private boolean fullLength(){return hovering || (reeling?stayOut:launchedFromHover);}
    private float mixArt(float distance){if(fullLength())return 1f;return smooth((distance/artworkRun-.65f)/.11f);}
    private float extension(float distance){if(fullLength())return 1f;return smooth((distance/artworkRun-.69f)/.31f);}
    private float bladeSpan(float distance){
        float frame=drawing(distance);
        int lo=(int)frame,hi=Math.min(8,lo+1);
        float shortLength=SHORT_SPAN[lo]+(SHORT_SPAN[hi]-SHORT_SPAN[lo])*(frame-lo);
        float longLength=SHORT_SPAN[8]+(LONG_TIP-SHORT_SPAN[8])*extension(distance);
        return shortLength+(longLength-shortLength)*mixArt(distance);
    }

    private void advanceBlade(float previousDistance){
        float span=bladeSpan(travel),nose=travel+span;
        if (path.closeCast && (path.openGrip!=null || travel<path.rootLimit-1f)) {
            // The close pass changes curvature twice. Place the tip by arc length
            // and align the art to its traveled tangent, including target drift.
            path.at(nose,tip);
            path.at(Math.max(0f,nose-3f),ahead);
            float tangent=(float)Math.toDegrees(Math.atan2(tip.y-ahead.y,tip.x-ahead.x));
            if(path.openGrip!=null){
                path.at(Math.max(0f,nose-span),ahead);
                tangent=(float)Math.toDegrees(Math.atan2(tip.y-ahead.y,tip.x-ahead.x));
            }
            angle+=turn(angle,tangent);
            root.set(point(tip,angle,-span));
            return;
        }
        float stepDistance=Math.max(0,nose-previousDistance-bladeSpan(previousDistance));
        // Rear propulsion moves the sprite along its longitudinal axis. A stopped
        // blade has zero steering authority, including during a slow release.
        float lead=Math.min(path.rootLimit+LONG_TIP,nose+30f);
        path.at(lead,ahead);
        float terminal=aimedShip!=null && path.openGrip==null ?
                smooth((nose-Math.max(path.strikeStart,path.rootLimit-175f))/95f):0f;
        if(terminal>0f){
            ahead.x+=(path.liveGoal.x-ahead.x)*terminal;
            ahead.y+=(path.liveGoal.y-ahead.y)*terminal;
        }
        float dx=ahead.x-tip.x,dy=ahead.y-tip.y;
        double radians=Math.toRadians(angle);
        float lateral=dy*(float)Math.cos(radians)-dx*(float)Math.sin(radians);
        float desired=2*lateral/Math.max(16f,dx*dx+dy*dy);
        float radius=82f-56f*terminal;
        if(terminal>0f && dx*Math.cos(radians)+dy*Math.sin(radians)<0f)
            desired=Math.copySign(1f/radius,turn(angle,(float)Math.toDegrees(Math.atan2(dy,dx))));
        desired=Math.max(-1f/radius,Math.min(1f/radius,desired));
        float previousBank=bank;
        bank+=(desired-bank)*(1-(float)Math.exp(-stepDistance/12f));
        float delta=(float)Math.toDegrees((bank+previousBank)*.5f*stepDistance);
        tip.set(point(tip,angle+.5f*delta,stepDistance));
        angle+=delta;
        root.set(point(tip,angle,-span));
    }
    @Override public void advance(float dt){
        if(entity!=null)entity.getLocation().set(ship.getLocation());
        if(!active() || dt<=0 || engine.isPaused())return;
        if(ship.isPhased() || !ship.isAlive()){cancel();return;}
        previous.set(root);previousTravel=travel;lastAngle=angle;step=dt;
        // Resolve the visible bend with short steps even at the maximum burst speed.
        if(fetch==Fetch.OUT && !committedBite)aimAtVisibleHead();
        float frequency=stopTime<0?Math.max(120f,flightSpeed/7f):120f;
        int steps=Math.max(1,(int)Math.ceil(dt*frequency));
        for(int i=0;i<steps && active();i++){
            float h=dt/steps;
            boolean casting=!deploying && !hovering && stopTime<0;
            advanceStep(h);
            if(casting && active() && fetch==null)recordWire(root.x,root.y,age);
        }
    }
    private void advanceStep(float dt){
        if(fetch!=null){fetchStep(dt);return;}
        age+=dt;
        stationRate=steerRate(turn(stationHeading,ship.getFacing()),stationRate,3.6f,100f,320f,dt);
        stationHeading+=stationRate*dt;
        if(deploying){unfold();return;}
        if(hovering){
            driftToStation(dt);
            hoverTime+=dt;
            if(pendingShot!=null) {
                if(!autoAiming || !manualCastPending.getAsBoolean()) aimFromHover(dt);
                if(hovering && autoAiming && pendingShot==null) withdrawFromHover();
            } else if(hoverTime>=1f && !manualCastPending.getAsBoolean()){
                attackFromHover();
            }
            else {
                bladeYawRate=steerRate(turn(angle,hoverAngle()),bladeYawRate,3.2f,115f,360f,dt);
                angle+=bladeYawRate*dt;
            }
            if(!hovering)return;
            keepBladeClear(root,angle);
            tip.set(point(root,angle,LONG_TIP));
            return;
        }
        if(shieldSlide!=null){advanceShieldSlide(dt);return;}
        if(dockTime>=0){advanceDock(dt);return;}
        if(stopTime>=0){
            if(tetherSeated() && tetherTarget.isAlive() && !tetherTarget.isPhased() && engine.isEntityInPlay(tetherTarget)){
                seatInHull(age-stopTime);
                return;
            }
            if(!haulReady && age>=stopTime+(hullHit?PIERCE+SEATED:HOLD) && age>=retryReel){
                if(prepareHaul()){
                    winchTime=age;
                    releaseTime=winchTime+TAKEUP+(embedded!=null?EXTRACT:0f);
                }else retryReel=age+.08f;
            }
            if(embedded!=null){
                if(engine.isEntityInPlay(embedded.victim) && !embedded.victim.isPhased()){
                    seatInHull(age-stopTime);
                    if(!haulReady || age<releaseTime)return;
                }else if(haulReady)releaseTime=winchTime+TAKEUP;
                releaseTarget();
            }
            if(age<releaseTime)return;
            if(!haulReady || age<retryReel)return;
            if(!reeling){
                railEnd.set(root);
                WolfSound.REEL.play(ship);
                reeling=true;reelProgress=0;
                reelDuration=Math.max(.16f,Math.min(.66f,.10f+(haulS[HAUL_SAMPLES]-hoverLength)/1800f));
            }
            float progress=unit(reelProgress+dt/reelDuration),u=smooth(progress);
            float length=remainingWire(u);
            if(!stayOut && remainingWire(smooth(reelProgress))<=107f){
                beginDock();advanceDock(dt);return;
            }
            Vector2f next=new Vector2f(),near=new Vector2f();
            haulAt(length,next);haulAt(Math.max(0,length-6),near);
            float tangent=(float)Math.toDegrees(Math.atan2(next.y-near.y,next.x-near.x));
            float nextAngle=angle+turn(angle,tangent)*smooth(unit(dt*13f)*4f);
            Vector2f railPoint=new Vector2f(next);
            float blend=0;
            if(stayOut){
                blend=smooth(u)*smooth(1-(length-hoverLength)/220f);
                if(blend>0)approachHover(next,blend);
                nextAngle+=turn(nextAngle,hoverAngle())*blend;
                keepBladeClear(next,nextAngle);
            }
            float previousDistance=travel;
            travel=stayOut?stopTravel*(1-u):Math.max(artworkRun,stopTravel*(1-u));
            Vector2f nextTip=point(next,nextAngle,bladeSpan(travel));
            if(progress>=1f){
                if(!stayOut)next.set(socket());
                nextTip.set(point(next,nextAngle,bladeSpan(travel)));
            }
            // Once an intervening ship overlaps the paid cable, keep hauling
            // along it after bounded retries. Extraction cannot hit another hull.
            if(blockedByScenery(next,nextTip) && haulRetries<3){
                haulRetries++;
                travel=previousDistance;
                // The carrier or an intervening ship moved into the line. Keep
                // the paid-out prefix as the starting curve for a fresh take-up.
                Vector2f knot=new Vector2f();
                Vector2f port=socket();
                wireCount=0;
                for(int i=0;i<=HAUL_SAMPLES;i++){
                    wirePoint(port,root,0,i/(float)HAUL_SAMPLES,knot);
                    recordWire(knot.x,knot.y,age);
                }
                hoverBlend=0;hoverOffset.set(0,0);
                reeling=false;haulReady=false;reelProgress=0;stopTravel=travel;winchTime=Float.POSITIVE_INFINITY;
                hullHit=false;stopTime=age;releaseTime=age+HOLD+TAKEUP;retryReel=age+.06f;
                return;
            }
            hoverBlend=blend;Vector2f.sub(next,railPoint,hoverOffset);
            reelProgress=progress;
            angle=nextAngle;root.set(next);tip.set(nextTip);
            if(u>=1){
                if(stayOut){
                    reeling=false;enterHover();
                    hoverVelocity.set(ship.getVelocity());
                    bladeYawRate=stationRate;
                }
                else cancel();
            }
            return;
        }
        if(aimedShip!=null){
            if(!aimedShip.isAlive() || aimedShip.isPhased() || aimedShip.isHulk() || aimedShip.isPiece() || aimedShip.getOwner()==ship.getOwner() || !engine.isEntityInPlay(aimedShip)){
                aimedShip=null;
            }else if(path.openGrip==null){
                path.follow(aimedShip,tip,flightSpeed,dt);
            }
        }
        if(path.openGrip!=null && path.openGrip.done){
            stayOut=false;stopTime=age;stopTravel=travel;releaseTime=age+HOLD+TAKEUP;
            return;
        }
        // Give the original eight deployment poses screen time before full motor thrust.
        float launchSpeed=330f+140f*smooth(travel/85f)+TERMINAL_SPEED*smooth((travel-85f)/62f);
        float command=Math.min(launchedFromHover?TERMINAL_SPEED:launchSpeed,path.speedAt(travel+bladeSpan(travel)));
        float acceleration=travel<65f?3800f:27500f+38500f*smooth((travel-path.commit+170f)/90f);
        // This cable shot follows the thrown hammer. Its arrival starts the player pull.
        float tempo=tetherTarget==null?FLIGHT_RATE:1.30f;
        flightSpeed+=Math.max(-16000f*tempo*tempo*dt,
                Math.min(acceleration*tempo*tempo*dt,command*tempo-flightSpeed));
        Vector2f from=new Vector2f(tip);
        float oldX=root.x,oldY=root.y,oldAngle=angle,oldTravel=travel;
        travel=Math.min(path.flightLimit,travel+dt*flightSpeed);
        advanceBlade(oldTravel);
        WolfShieldContest hold=path.openGrip;
        if(blockedInFlight()){
            root.set(oldX,oldY);tip.set(from);angle=oldAngle;travel=oldTravel;
            stopTime=age;releaseTime=age+HOLD+TAKEUP;stopTravel=travel;reelDuration=.55f;
            return;
        }
        if(hold!=null && !fitsOpening(hold,from)){
            root.set(oldX,oldY);tip.set(from);angle=oldAngle;travel=oldTravel;
            if(hold.idle>.44f){
                stopTime=age;stopTravel=travel;releaseTime=age+HOLD+TAKEUP;stayOut=false;
            }
            return;
        }
        Contact contact=damageFirst(from,tip);
        float carry=0;
        if(contact!=null){
            float swept=(float)Math.hypot(tip.x-from.x,tip.y-from.y);
            Vector2f stopOffset=Vector2f.sub(contact.point,tip,null);
            carry=dt*Math.min(1,stopOffset.length()/Math.max(.001f,swept));
            root.translate(stopOffset.x,stopOffset.y);tip.set(contact.point);hit=true;
            if(contact.shield){
                stayOut=false;
                aimedShip=null;
                WolfSound.DEFLECT.at(ship,contact.point);
                shieldSlide=new ShieldSlide(contact,angle,flightSpeed,bladeSpan(travel));
                if(carry>0)advanceShieldSlide(carry);
                return;
            }
            WolfSound.PIERCE.at(ship,contact.point);
            embedded=new SocketHit(contact,angle,bladeSpan(travel));
            WolfImpactResponse.cable(ship,contact.victim,contact.point,point(new Vector2f(),angle,1f),
                    350f,PIERCE+SEATED,embedded.pushDistance,false);
            hullHit=true;
            embedded.emit(engine,contact.point,angle+180f,false);
        }
        if(!hit && aimedShip!=null && path.openGrip==null)
            path.allowRunout(tip,travel);
        boolean outsideReach=travel>=path.rootLimit && Misc.getDistance(path.origin,tip)>=path.reachLimit;
        if(hit || travel>=path.flightLimit || (travel>=path.rootLimit && aimedShip==null) || outsideReach){
            stopTravel=travel;stopTime=age-carry;
            releaseTime=stopTime+TAKEUP+(embedded==null?HOLD:PIERCE+SEATED+EXTRACT);
            reelDuration=.28f+Math.min(.53f,stopTravel/1050f);
            if(embedded!=null)seatInHull(carry);
        }
    }
    private static final class ShieldSlide {
        final Vector2f center, drift;
        final float radius, normal, side, heading, span, length, duration;
        float elapsed;
        ShieldSlide(Contact contact,float heading,float speed,float span) {
            ShieldAPI shield=contact.victim.getShield();
            center=new Vector2f(shield.getLocation());
            drift=new Vector2f(contact.victim.getVelocity());
            radius=Math.max(1f,Misc.getDistance(center,contact.point));
            normal=(float)Math.toDegrees(Math.atan2(contact.point.y-center.y,contact.point.x-center.x));
            float across=(float)Math.sin(Math.toRadians(turn(normal,heading)));
            side=Math.copySign(1f,Math.abs(across)>.08f?across:turn(shield.getFacing(),normal));
            this.heading=heading;
            this.span=span;
            length=Math.min(.78f*radius,Math.min(104f,Math.max(40f,.066f*speed)));
            duration=.14f+.08f*unit(length/100f);
        }
    }

    private void advanceShieldSlide(float dt) {
        ShieldSlide slide=shieldSlide;
        slide.elapsed=Math.min(slide.duration,slide.elapsed+dt);
        float u=slide.elapsed/slide.duration;
        float normal=slide.normal+slide.side*(float)Math.toDegrees(slide.length*u*(2f-u)/slide.radius);
        Vector2f center=new Vector2f(slide.center).translate(slide.drift.x*slide.elapsed,slide.drift.y*slide.elapsed);
        Vector2f nose=point(center,normal,slide.radius+11f*u*u);
        float tangent=normal+slide.side*90f;
        float yaw=slide.heading+turn(slide.heading,tangent)*smooth(u);
        Vector2f back=point(nose,yaw,-slide.span);
        boolean blocked=crossesCarrier(ship,back.x,back.y,nose.x,nose.y) || blockedByScenery(back,nose);
        if(!blocked){tip.set(nose);root.set(back);angle=yaw;}
        if(blocked || u>=1f){
            shieldSlide=null;
            stopTime=age;stopTravel=travel;releaseTime=age+TAKEUP;
            retryReel=age;haulReady=false;
        }
    }

    private void beginDock(){
        Vector2f port=socket();
        float aft=ship.getFacing()+180f;
        float dx=root.x-port.x,dy=root.y-port.y;
        dockRadius=(float)Math.hypot(dx,dy);
        dockBearing=turn(aft,(float)Math.toDegrees(Math.atan2(dy,dx)));
        dockTurn=turn(angle,aft);
        // When the blade points nearly forward, swing the tip around the
        // outside of the hull on the same side as the returning root.
        if(Math.abs(dockTurn)>125 && dockBearing*dockTurn>0) dockTurn-=Math.copySign(360f,dockTurn);
        dockPaid=remainingWire(smooth(reelProgress));
        dockStartProgress=reelProgress;
        dockTime=0;
    }

    private void advanceDock(float dt){
        float t=Math.min(DOCK_TIME,dockTime+dt);
        float aft=ship.getFacing()+180f;
        float bank=smooth(t/(SWING_TIME-.018f));
        float align=smooth(t/SWING_TIME);
        float insert=smooth((t-SWING_TIME)/(DOCK_TIME-SWING_TIME));
        float standOff=Math.min(30f,dockRadius);
        float radius=(dockRadius-standOff)*(1-bank)+standOff*(1-smooth((t-.15f)/(DOCK_TIME-.15f)));
        Vector2f next=point(socket(),aft+dockBearing*(1-bank),radius);
        float nextAngle=aft-dockTurn*(1-align);
        float drawingDistance=artworkRun*(1-insert);
        Vector2f nose=point(next,nextAngle,bladeSpan(drawingDistance));
        // At the socket a neighbouring hull may overlap the backpack itself.
        // A docked, unarmed blade must still be able to seat in its own carrier.
        if(blockedByScenery(next,nose) && age-stopTime<2f)return;
        dockTime=t;root.set(next);tip.set(nose);angle=nextAngle;travel=drawingDistance;
        reelProgress=dockStartProgress+(1-dockStartProgress)*t/DOCK_TIME;
        if(t>=DOCK_TIME)cancel();
    }

    private boolean prepareHaul(){
        if(wireCount<2){
            recordWire(root.x,root.y,age);
            if(wireCount<2){
                if(stayOut) { deploying=true;age=0;stopTime=-1; }
                else cancel();
                return false;
            }
        }
        Vector2f port=socket();
        railAnchor.set(port);railEnd.set(root);
        Vector2f at=new Vector2f();
        // Tension can shorten only the cable already paid out. Starting with
        // those samples also preserves which side of intervening hulls it wraps.
        for(int i=0;i<=HAUL_SAMPLES;i++){
            float u=i/(float)HAUL_SAMPLES;
            flightWire(port,root,u,at);
            if(i>0 && i<HAUL_SAMPLES)constrainPaidWire(u,at);
            haulX[i]=at.x;haulY[i]=at.y;
        }
        haulX[0]=port.x;haulY[0]=port.y;
        haulX[HAUL_SAMPLES]=root.x;haulY[HAUL_SAMPLES]=root.y;
        java.util.List<CombatEntityAPI> stops=path.obstacles(engine,ship,intendedTarget);
        Vector2f center=ship.getLocation();
        Vector2f aft=point(new Vector2f(),ship.getFacing()+180f,1f);
        float reach=0;
        for(int i=1;i<=HAUL_SAMPLES;i++)
            reach+=(float)Math.hypot(haulX[i]-haulX[i-1],haulY[i]-haulY[i-1]);
        float[] obstacleX=new float[stops.size()],obstacleY=new float[obstacleX.length];
        float[] radii=new float[obstacleX.length];
        int stopCount=0;
        for(CombatEntityAPI obstacle:stops){
            Vector2f mid=obstacle.getLocation();
            float radius=obstacle.getCollisionRadius()+14f;
            if(Math.hypot(mid.x-port.x,mid.y-port.y)>reach+radius)continue;
            obstacleX[stopCount]=mid.x;obstacleY[stopCount]=mid.y;radii[stopCount++]=radius;
        }
        // Use the actual rear port as the aft boundary of the backpack. A
        // collision-radius disk puts the spool deep inside an imaginary hull.
        float along=(port.x-center.x)*aft.x+(port.y-center.y)*aft.y;
        float foreAft=along+12f,across=bodyRadius(ship)*.76f;
        float bodyX=center.x-12f*aft.x,bodyY=center.y-12f*aft.y;
        for(int pass=0;pass<1200;pass++){
            for(int n=1;n<HAUL_SAMPLES;n++){
                int i=(pass%2==0)?n:HAUL_SAMPLES-n;
                float x=(haulX[i-1]+haulX[i+1])*.5f,y=(haulY[i-1]+haulY[i+1])*.5f;
                float ex=x-bodyX,ey=y-bodyY;
                float forward=ex*aft.x+ey*aft.y,lateral=ex*aft.y-ey*aft.x;
                float level=forward*forward/(foreAft*foreAft)+lateral*lateral/(across*across);
                if(level<1f){
                    float inv=1f/(float)Math.sqrt(Math.max(.00001f,level));
                    x=bodyX+ex*inv;y=bodyY+ey*inv;
                }
                for(int k=0;k<stopCount;k++){
                    float dx=x-obstacleX[k],dy=y-obstacleY[k],radius=radii[k];
                    if(dx*dx+dy*dy>=radius*radius)continue;
                    float d=Math.max(.001f,(float)Math.hypot(dx,dy));
                    x=obstacleX[k]+dx*radius/d;y=obstacleY[k]+dy*radius/d;
                }
                if(path.openGrip!=null && !path.openGrip.done && (pass%12==0 || pass==1199)){
                    at.set(x,y);constrainPaidWire(i/(float)HAUL_SAMPLES,at);x=at.x;y=at.y;
                }
                haulX[i]=x;haulY[i]=y;
            }
        }
        haulS[0]=0;
        for(int i=1;i<=HAUL_SAMPLES;i++)
            haulS[i]=haulS[i-1]+(float)Math.hypot(haulX[i]-haulX[i-1],haulY[i]-haulY[i-1]);
        hoverLength=stayOut?Math.min(143f,haulS[HAUL_SAMPLES]*.52f):0f;
        haulReady=true;
        return true;
    }
    private float remainingWire(float progress){
        return hoverLength+(haulS[HAUL_SAMPLES]-hoverLength)*(1-progress);
    }
    private void haulAt(float distance,Vector2f out){
        int lo=0,hi=HAUL_SAMPLES;
        while(hi-lo>1){int mid=(lo+hi)>>>1;if(haulS[mid]<=distance)lo=mid;else hi=mid;}
        float f=unit((distance-haulS[lo])/Math.max(.001f,haulS[hi]-haulS[lo]));
        float u=distance/Math.max(1,haulS[HAUL_SAMPLES]);
        Vector2f port=socket(),end=reeling?railEnd:root;
        float ox=(port.x-railAnchor.x)*(1-u)+(end.x-haulX[HAUL_SAMPLES])*u;
        float oy=(port.y-railAnchor.y)*(1-u)+(end.y-haulY[HAUL_SAMPLES])*u;
        out.set(haulX[lo]+f*(haulX[hi]-haulX[lo])+ox,haulY[lo]+f*(haulY[hi]-haulY[lo])+oy);

    }
    private boolean blockedInFlight(){
        float gap=segmentGap(ship.getLocation(),root.x,root.y,tip.x,tip.y);
        float radius=bodyRadius(ship);
        if(gap>radius+2f)clearedCarrier=true;
        if(clearedCarrier && gap<radius && !path.betweenHands(gap,tip.x,tip.y) && (crossesCarrier(ship,root.x,root.y,tip.x,tip.y)
                || ship.isPointInBounds(root) || ship.isPointInBounds(tip)))return true;
        return blockedByScenery(root,tip);
    }
    private boolean blockedByScenery(Vector2f tail,Vector2f nose){
        for(ShipAPI other:engine.getShips()){
            if(other==ship || other.isPhased() || other.getCollisionClass()==CollisionClass.NONE
                || CastPath.sameShip(other,intendedTarget) || !engine.isEntityInPlay(other))continue;
            if(WolfAim.solidEnemy(ship,other) && (intendedTarget==null ||
                    (stopTime<0f && !reeling && fetch==null && path.openGrip==null)))continue;
            if(segmentGap(other.getLocation(),tail.x,tail.y,nose.x,nose.y)<other.getCollisionRadius()+8f)return true;
        }
        for(CombatEntityAPI rock:engine.getAsteroids())
            if(segmentGap(rock.getLocation(),tail.x,tail.y,nose.x,nose.y)<rock.getCollisionRadius()+8f)return true;
        return false;
    }
    private Vector2f hoverPort(){
        float side=-110f+3f*(float)Math.sin(age*2.6f), forward=-32f+3.2f*(float)Math.sin(age*3.4f);
        Vector2f offset=WolfGrip.rotate(side,forward,stationHeading-90f);
        return Vector2f.add(ship.getLocation(),offset,offset);
    }
    private float hoverAngle(){
        return stationHeading+16f+3f*(float)Math.sin(3f*age);
    }
    // During take-up, approach the side station around the hull in polar
    // coordinates. Keep the same direction across the +/-180 degree boundary.
    private void approachHover(Vector2f at,float blend){
        Vector2f center=ship.getLocation(),goal=hoverPort();
        float gx=goal.x-center.x,gy=goal.y-center.y,dx=at.x-center.x,dy=at.y-center.y;
        float bearing=(float)Math.toDegrees(Math.atan2(dy,dx));
        float goalBearing=(float)Math.toDegrees(Math.atan2(gy,gx));
        float diff=turn(goalBearing,bearing);
        hoverBearing=hoverBlend==0?diff:hoverBearing+turn(hoverBearing,diff);
        float distance=(1-blend)*(float)Math.hypot(dx,dy)+blend*(float)Math.hypot(gx,gy);
        at.set(point(center,goalBearing+hoverBearing*(1-blend),distance));
    }
    private void keepBladeClear(Vector2f at,float heading){
        Vector2f center=ship.getLocation();
        double rad=Math.toRadians(heading);
        float dx=(float)Math.cos(rad),dy=(float)Math.sin(rad);
        float rx=at.x-center.x,ry=at.y-center.y;
        float along=Math.min(LONG_TIP,Math.max(0,-rx*dx-ry*dy));
        float nx=rx+along*dx,ny=ry+along*dy,d=(float)Math.hypot(nx,ny);
        float clearance=bodyRadius(ship)+15f;
        if(d>=clearance)return;
        if(d<.01f){nx=rx;ny=ry;d=Math.max(.01f,(float)Math.hypot(rx,ry));at.translate(nx*clearance/d,ny*clearance/d);return;}
        at.translate(nx*(clearance/d-1f),ny*(clearance/d-1f));
    }
    // Test the swept nose and the rigid blade before allowing armour damage.
    // Width increases back from the yellow tip to the wider socket on the sprite.
    private static float halfBladeWidth(float fromTip){
        return .45f+4.5f*smooth((fromTip-.35f)/.48f);
    }
    private boolean fitsOpening(WolfShieldContest hold,Vector2f from){
        ShieldAPI sh=hold.target.getShield();
        if(sh==null || !sh.isOn())return false;
        Vector2f probe=new Vector2f();
        int steps=Math.max(1,(int)Math.ceil(Misc.getDistance(from,tip)/2f));
        for(int i=1;i<=steps;i++){
            float u=i/(float)steps;
            probe.set(from.x+(tip.x-from.x)*u,from.y+(tip.y-from.y)*u);
            if(hold.skin.clearance(sh,probe)<.40f)return false;
        }
        return shaftClearance(hold,root)>=0f;
    }
    private float shaftClearance(WolfShieldContest hold,Vector2f back){
        ShieldAPI sh=hold.target.getShield();
        float min=Float.POSITIVE_INFINITY;
        Vector2f probe=new Vector2f();
        for(int i=1;i<=20;i++){
            float u=i/20f;
            probe.set(tip.x+(back.x-tip.x)*u,tip.y+(back.y-tip.y)*u);
            float width=halfBladeWidth(u);
            min=Math.min(min,hold.skin.clearance(sh,probe)-width);
        }
        return min;
    }
    private record Contact(ShipAPI victim,Vector2f point,boolean shield) {}

    private static final class SocketHit {
        final ShipAPI victim;
        final Vector2f localEntry;
        final float localAngle,depth,span,exitDistance,pushDistance;
        final int entryChips,pullChips;
        boolean withdrew,perforated;

        SocketHit(Contact hit,float angle,float span){
            victim=hit.victim;
            this.span=span;
            Vector2f center=victim.getLocation();
            localEntry=WolfGrip.rotate(hit.point.x-center.x,hit.point.y-center.y,-victim.getFacing());
            localAngle=angle-victim.getFacing();
            boolean mobileSuit=victim.getHullSpec().getBuiltInMods().contains("Moci_MobileSuits")
                || (victim.getVariant()!=null && victim.getVariant().hasHullMod("Moci_MobileSuits"))
                || victim.getHullSpec().getSpriteName().replace('\\','/').contains("/Mobile_Suit/");
            boolean fixed=victim.isStation() || victim.isStationModule();
            pushDistance=fixed?0:mobileSuit?12f:switch(victim.getHullSize()){
                case FIGHTER -> 12f;
                case FRIGATE -> 9f;
                case DESTROYER -> 5f;
                default -> 0f;
            };
            entryChips=pushDistance>0?3:7;
            pullChips=pushDistance>0?11:28;
            float through=Float.POSITIVE_INFINITY;
            BoundsAPI bounds=victim.getExactBounds();
            if(bounds!=null){
                bounds.update(center,victim.getFacing());
                Vector2f far=point(hit.point,angle,span);
                for(BoundsAPI.SegmentAPI edge:bounds.getSegments()){
                    Vector2f out=Misc.intersectSegments(hit.point,far,edge.getP1(),edge.getP2());
                    if(out==null)continue;
                    float d=(float)Math.hypot(out.x-hit.point.x,out.y-hit.point.y);
                    if(d>.15f)through=Math.min(through,d);
                }
            }
            exitDistance=through;
            if(mobileSuit && through<=span*.76f)depth=Math.min(through+8f,span*.90f);
            else depth=Math.min(Math.min(.58f*span,through*.7f),victim.getCollisionRadius()*.65f);
        }

        void emit(CombatEngineAPI engine,Vector2f position,float direction,boolean pulling){
            engine.spawnDebrisSmall(position,victim.getVelocity(),pulling?pullChips:entryChips,
                direction,pulling?64f:102f,pulling?90f:38f,pulling?144f:80f,460f);
        }

    }
    private void seatInHull(float elapsed){
        float enter=1-unit(elapsed/PIERCE);
        float pullAge=age-winchTime-TAKEUP;
        float retract=smooth(pullAge/EXTRACT);
        seatedDepth=embedded.depth*(1-enter*enter)*(1-retract);
        angle=embedded.victim.getFacing()+embedded.localAngle;
        Vector2f rotated=WolfGrip.rotate(embedded.localEntry.x,embedded.localEntry.y,embedded.victim.getFacing());
        Vector2f entry=Vector2f.add(embedded.victim.getLocation(),rotated,null);
        if(!embedded.perforated && seatedDepth>=embedded.exitDistance){
            embedded.perforated=true;
            engine.spawnDebrisSmall(point(entry,angle,embedded.exitDistance),embedded.victim.getVelocity(),
                3,angle,42f,60f,120f,480f);
        }
        Vector2f load=point(new Vector2f(),angle+180f,1f);
        if(haulReady){
            Vector2f near=new Vector2f();
            haulAt(Math.max(0,haulS[HAUL_SAMPLES]-20f),near);
            Vector2f.sub(near,root,near);
            if(near.lengthSquared()>1)load.set(near.normalise(null));
        }
        if(!embedded.withdrew && pullAge>=0){
            embedded.withdrew=true;
            WolfImpactResponse.cable(ship,embedded.victim,entry,load,350f,.38f,embedded.pushDistance*1.15f,true);
            engine.addLayeredRenderingPlugin(new WolfGripEffects.Withdrawal(engine,ship,embedded.victim,embedded.localEntry,embedded.localAngle));
            embedded.emit(engine,entry,(float)Math.toDegrees(Math.atan2(load.y,load.x)),true);
        }
        if(tetherSeated()){
            Vector2f from=handOnCable?tetherHand:socket();
            float facing=(float)Math.toDegrees(Math.atan2(entry.y-from.y,entry.x-from.x));
            angle+=turn(angle,facing)*smooth((age-stopTime)/.13f);
        }
        tip.set(point(entry,angle,seatedDepth));
        root.set(point(tip,angle,-embedded.span));
    }
    // The stock disk-overlap helper may return an interior point. A slit belongs
    // to the circumference, so test the swept tip against the actual surface.
    private static Vector2f shieldCrossing(Vector2f from,Vector2f to,ShieldAPI shield){
        Vector2f center=shield.getLocation();
        double ax=from.x-center.x,ay=from.y-center.y,dx=to.x-from.x,dy=to.y-from.y;
        double a=dx*dx+dy*dy,b=ax*dx+ay*dy,r=shield.getRadius();
        double discriminant=b*b-a*(ax*ax+ay*ay-r*r);
        if(a<1e-8 || discriminant<0)return null;
        double root=Math.sqrt(discriminant);
        for(int side=-1;side<=1;side+=2){
            double u=(-b+side*root)/a;
            if(u<0 || u>1)continue;
            Vector2f contact=new Vector2f((float)(from.x+dx*u),(float)(from.y+dy*u));
            if(shield.isWithinArc(contact))return contact;
        }
        return null;
    }
    private Contact damageFirst(Vector2f from,Vector2f to){
        ShipAPI victim=null;Vector2f nearest=null;float best=Float.POSITIVE_INFINITY;boolean shieldFirst=false;
        for(ShipAPI other:engine.getShips()){
            if(!WolfAim.solidEnemy(ship,other))continue;
            ShieldAPI shield=other.getShield();Vector2f at=null;
            if(shield!=null && shield.isOn()){
                at=shieldCrossing(from,to,shield);
                WolfShieldContest hold=path.openGrip;
                if(at!=null && hold!=null && hold.admits(other,at)){
                    enteredGap=true;at=null;
                }
            }
            Vector2f shieldPoint=at;
            // Protruding weapon modules may lie outside the stock circle.
            // A cast ordered through the slit can strike its target only after entering.
            if(path.openGrip!=null && path.openGrip.target==other && !enteredGap && at==null)continue;
            BoundsAPI bounds=other.getExactBounds();
            if(bounds!=null){
                bounds.update(other.getLocation(),other.getFacing());
                for(BoundsAPI.SegmentAPI edge:bounds.getSegments()){
                    Vector2f p=Misc.intersectSegments(from,to,edge.getP1(),edge.getP2());
                    if(p!=null && (at==null || Vector2f.sub(p,from,null).lengthSquared()<Vector2f.sub(at,from,null).lengthSquared()))at=p;
                }
            }else if(at==null)at=Misc.intersectSegmentAndCircle(from,to,other.getLocation(),other.getCollisionRadius());
            var piece=WolfClawSurface.first(other,from,at==null?to:at);
            if(piece!=null && (at==null || Misc.getDistance(from,piece.point())<Misc.getDistance(from,at)))at=piece.point();
            if(path.openGrip!=null && path.openGrip.target==other && !enteredGap)at=shieldPoint;
            if(at!=null){
                float dist=Vector2f.sub(at,from,null).lengthSquared();
                if(dist<best){best=dist;nearest=at;victim=other;shieldFirst=at==shieldPoint;}
            }
        }
        if(victim!=null){
            if(shieldFirst){
                Vector2f center=victim.getShield().getLocation();
                float inset=.5f/Math.max(1f,victim.getShield().getRadius());
                Vector2f impact=new Vector2f(nearest).translate((center.x-nearest.x)*inset,(center.y-nearest.y)*inset);
                WolfLimitRelease.contactDamage(engine,ship,victim,impact,PUNCTURE_DAMAGE,DamageType.KINETIC,false);
            }else{
                // Resolve damage just inside the plate; keep the socket and debris at the entry.
                Vector2f axis=Vector2f.sub(to,from,null);
                if(axis.lengthSquared()>0)axis.normalise();
                Vector2f inside=new Vector2f(nearest).translate(axis.x*3f,axis.y*3f);
                WolfLimitRelease.contactDamage(engine,ship,victim,inside,PUNCTURE_DAMAGE,DamageType.HIGH_EXPLOSIVE,true);
                WolfClawSurface.hurt(victim,WolfClawSurface.componentAt(victim,nearest),nearest,PUNCTURE_DAMAGE);
            }
        }
        return victim==null?null:new Contact(victim,nearest,shieldFirst);
    }
    @Override public java.util.EnumSet<CombatEngineLayers> getActiveLayers(){
        return java.util.EnumSet.of(CombatEngineLayers.UNDER_SHIPS_LAYER,CombatEngineLayers.ABOVE_SHIPS_LAYER);
    }
    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        if(!ship.isAlive() || ship.isPhased() || ship.isDoNotRender())return;
        float alpha=ship.getCombinedAlphaMult();
        boolean above=layer==CombatEngineLayers.ABOVE_SHIPS_LAYER;
        if(!active()){
            if (liftFrame >= 0 && above) {
                root.set(socket()); previous.set(root);
                angle=lastAngle=ship.getFacing()+180f; step=0;
                int frame=(int)liftFrame;
                float fraction=smooth(liftFrame-frame);
                drawShort(frame,(1f-fraction)*alpha);
                if (fraction>0) drawShort(frame+1,fraction*alpha);
            }
            return;
        }
        if(!above){
            Vector2f port=socket();
            if(handOnCable){
                drawWire(port,tetherHand,alpha);
                drawWire(tetherHand,root,alpha);
            }else drawWire(port,root,alpha);
        }
        // Native hull alpha occludes the inserted portion and preserves gaps between parts.
        boolean under=hullHit && !reeling && !hovering && (embedded!=null || stopTravel-travel<20f);
        if(fetch==Fetch.PULL || fetch==Fetch.OFFER || fetch==Fetch.EXTRACT)under=true;
        if(above==under)return;
        float blend=mixArt(travel);
        if(blend<1){
            float frame=drawing(travel);
            int lo=(int)frame,hi=Math.min(8,lo+1);
            float portion=smooth(frame-lo);
            drawShort(lo,(1-blend)*(1-portion)*alpha);
            if(portion>0)drawShort(hi,(1-blend)*portion*alpha);
        }
        if(blend>0){
            float extend=extension(travel);
            float height=(SHORT_SPAN[8]+(LONG_TIP-SHORT_SPAN[8])*extend)*66f/LONG_TIP;
            float priorHeight=(SHORT_SPAN[8]+(LONG_TIP-SHORT_SPAN[8])*extension(previousTravel))*66f/LONG_TIP;
            float width=10f+4f*extend;
            blade.setSize(width,height);
            drawMoving(blade,width/14f,-32f*height/66f,-32f*priorHeight/66f,alpha*blend);
        }
    }
    private void drawShort(int frame,float alpha){
        SpriteAPI sprite=shortTail[frame];
        float y=PIN_ROW[frame]-sprite.getHeight()/2f;
        drawMoving(sprite,frame==0?0f:.25f,y,y,alpha);
    }
    private void drawMoving(SpriteAPI art,float offsetX,float offsetY,float priorY,float weight){
        if(weight<=.001f)return;
        float rotation=angle+90;
        Vector2f offset=WolfGrip.rotate(offsetX,offsetY,rotation);
        Vector2f center=Vector2f.add(root,offset,offset);
        Vector2f prevOffset=WolfGrip.rotate(offsetX,priorY,lastAngle+90);
        Vector2f prior=Vector2f.add(previous,prevOffset,prevOffset);
        if(step>0 && (Math.hypot(center.x-prior.x,center.y-prior.y)>.3 || Math.abs(turn(lastAngle,angle))>1)){
            for(int i=0;i<WolfArmExposure.SAMPLES;i++){
                float f=(i+.5f)/WolfArmExposure.SAMPLES*Math.min(1,.013f/step);
                double a=Math.toRadians(rotation-turn(lastAngle,angle)*f);
                shutter[4*i]=center.x+(prior.x-center.x)*f;shutter[4*i+1]=center.y+(prior.y-center.y)*f;
                shutter[4*i+2]=(float)Math.cos(a);shutter[4*i+3]=(float)Math.sin(a);
            }
            if(exposure.draw(art,shutter,0,1,Color.WHITE,weight)){blurDraws++;return;}
        }
        art.setAngle(rotation);art.setAlphaMult(weight);art.renderAtCenter(center.x,center.y);
    }
    private final float[] wireX=new float[1024],wireY=new float[1024],wireAge=new float[1024],wireDistance=new float[1024];
    private int wireCount;
    private boolean enteredGap;
    private float paidAtGap=Float.POSITIVE_INFINITY;
    private void constrainPaidWire(float u,Vector2f knot){
        WolfShieldContest grip=path.openGrip;
        if(grip==null || grip.done || !grip.target.isAlive() || grip.target.getShield()==null)return;
        float paid=wireCount>0?u*wireDistance[wireCount-1]:0f;
        if(reeling && haulReady)paid*=1f-smooth(reelProgress);
        grip.skin.constrainWire(grip.target.getShield(),knot,paid+2f>=paidAtGap);
    }
    private void recordWire(float x,float y,float time){
        if(wireCount>=wireX.length)return;
        float d=wireCount==0?0:(float)Math.hypot(x-wireX[wireCount-1],y-wireY[wireCount-1]);
        if(wireCount!=0 && d<.02f)return;
        wireDistance[wireCount]=wireCount==0?0:wireDistance[wireCount-1]+d;
        wireX[wireCount]=x;wireY[wireCount]=y;wireAge[wireCount]=time;
        if(path.openGrip!=null && !path.openGrip.done && !Float.isFinite(paidAtGap)){
            ShieldAPI shield=path.openGrip.target.getShield();
            if(shield!=null && Math.hypot(x-shield.getLocation().x,y-shield.getLocation().y)<=shield.getRadius())
                paidAtGap=wireDistance[wireCount];
        }
        wireCount++;
    }

    private void flightWire(Vector2f a,Vector2f b,float u,Vector2f out){
        float total=wireDistance[wireCount-1],s=u*total,back=total-s;
        int lo=0,hi=wireCount-1;
        while(hi-lo>1){int mid=(lo+hi)>>>1;if(wireDistance[mid]<=s)lo=mid;else hi=mid;}
        float f=unit((s-wireDistance[lo])/Math.max(.001f,wireDistance[hi]-wireDistance[lo]));
        float x=wireX[lo]+f*(wireX[hi]-wireX[lo]),y=wireY[lo]+f*(wireY[hi]-wireY[lo]);
        float old=(stopTime<0?age:stopTime)-(wireAge[lo]+f*(wireAge[hi]-wireAge[lo]));
        float relax=smooth((old-.060f)/.17f);
        x+=(a.x-wireX[0])*(1-smooth(s/72f))+(b.x-wireX[wireCount-1])*(1-smooth(back/72f));
        y+=(a.y-wireY[0])*(1-smooth(s/72f))+(b.y-wireY[wireCount-1])*(1-smooth(back/72f));

        float dx=wireX[hi]-wireX[lo],dy=wireY[hi]-wireY[lo];
        float d=Math.max(.001f,(float)Math.hypot(dx,dy));
        float envelope=relax*smooth(s/58f)*smooth((back-46f)/92f);
        double phase=.037*s-age*9.5;
        float wave=envelope*(float)(11.5*Math.sin(phase)+3.6*Math.sin(.058*s-age*13.0+.65));
        x-=dy/d*wave;y+=dx/d*wave;
        // Keep the newly paid-out length against the back of the sprite. Only
        // older samples develop a traveling wave.
        float straight=(1-smooth((back-55f)/85f))*smooth(s/28f);
        double theta=Math.toRadians(angle);
        x+=(b.x-back*(float)Math.cos(theta)-x)*straight;
        y+=(b.y-back*(float)Math.sin(theta)-y)*straight;
        if(!haulReady){out.set(x,y);return;}
        haulAt(u*haulS[HAUL_SAMPLES],out);
        float tautX=out.x,tautY=out.y;
        float taut=smooth((age-winchTime-WINCH_TRAVEL*u)/WINCH_BLEND);
        out.set(x+(tautX-x)*taut,y+(tautY-y)*taut);
    }

    private void idleWire(Vector2f a,Vector2f b,float u,Vector2f out,float bladeAngle){
        float dx=b.x-a.x,dy=b.y-a.y,v=1-u;
        double rear=Math.toRadians(ship.getFacing()+180),aftBlade=Math.toRadians(bladeAngle+180);
        float cx=(float)Math.cos(rear)*56,cy=(float)Math.sin(rear)*56;
        float ex=(float)Math.cos(aftBlade)*38,ey=(float)Math.sin(aftBlade)*38;
        float wave=4*u*v*3.4f*(float)Math.sin(age*4.8f-u*5.5f)/Math.max(1,(float)Math.hypot(dx,dy));
        out.set(a.x+smooth(u)*dx+3*v*v*u*cx+3*v*u*u*ex-wave*dy,
                a.y+smooth(u)*dy+3*v*v*u*cy+3*v*u*u*ey+wave*dx);
    }
    private void wirePoint(Vector2f a,Vector2f b,float span,float u,Vector2f out){
        sampleWire(a,b,span,u,out);
        if(u>0f && u<1f)constrainPaidWire(u,out);
    }
    private void sampleWire(Vector2f a,Vector2f b,float span,float u,Vector2f out){
        if(u<=0){out.set(a);return;}
        if(u>=1){out.set(b);return;}
        if(tetherSeated()){
            float f=handOnCable?1f:smooth((age-stopTime)/.13f);
            float x=a.x+(b.x-a.x)*u,y=a.y+(b.y-a.y)*u;
            if(f>=1 || wireCount<2){out.set(x,y);return;}
            flightWire(a,b,u,out);out.translate((x-out.x)*f,(y-out.y)*f);return;
        }
        if(fetch!=null){idleWire(a,b,u,out,angle);return;}
        if(reeling && dockTime>=0){
            // Rotate and shorten the last visible piece of paid cable with the
            // root. Once aligned, the small remaining span enters the socket.
            Vector2f end=new Vector2f();
            haulAt(dockPaid,end);haulAt(dockPaid*u,out);
            float ex=end.x-a.x,ey=end.y-a.y,dx=b.x-a.x,dy=b.y-a.y;
            float scale=Math.max(.001f,ex*ex+ey*ey);
            float c=(ex*dx+ey*dy)/scale,s=(ex*dy-ey*dx)/scale;
            float px=out.x-a.x,py=out.y-a.y,align=smooth(dockTime/SWING_TIME);
            out.set(a.x+(px*c-py*s)*(1-align)+dx*u*align,
                    a.y+(px*s+py*c)*(1-align)+dy*u*align);
            return;
        }
        if(reeling && haulReady){
            haulAt(u*remainingWire(smooth(reelProgress)),out);
            if(stayOut){
                float weight=smooth(u);
                float x=out.x+hoverOffset.x*weight,y=out.y+hoverOffset.y*weight;
                idleWire(a,b,u,out,angle);
                out.set(x+(out.x-x)*hoverBlend,y+(out.y-y)*hoverBlend);
            }
            return;
        }
        if(deploying && wireCount>=2){
            flightWire(a,b,u,out);
            float x=out.x,y=out.y,blend=smooth((age/UNFOLD-.52f)/.48f);
            idleWire(a,b,u,out,angle);
            out.set(x+(out.x-x)*blend,y+(out.y-y)*blend);return;
        }
        if(!hovering && wireCount>=2){
            flightWire(a,b,u,out);
            return;
        }
        float x=a.x+(b.x-a.x)*u,y=a.y+(b.y-a.y)*u;
        if(hovering)idleWire(a,b,u,out,angle);
        else out.set(x,y);
    }
    private void drawWire(Vector2f a,Vector2f b,float alpha){
        float span=(float)Math.hypot(b.x-a.x,b.y-a.y);if(span<1)return;
        Vector2f last=new Vector2f(a),at=new Vector2f(),next=new Vector2f();
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT);
        try{
            glEnable(GL_TEXTURE_2D);glEnable(GL_BLEND);glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);
            glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);wire.bindTexture();glColor4f(.82f,.86f,.90f,alpha);
            glBegin(GL_QUAD_STRIP);
            final int segments=wireCount>1 && !reeling && !hovering?Math.min(360,Math.max(64,(int)(wireDistance[wireCount-1]/5))):64;
            wirePoint(a,b,span,0,at);
            for(int i=0;i<=segments;i++){
                float u=(float)i/segments;
                wirePoint(a,b,span,Math.min(1,(i+1f)/segments),next);
                float x=at.x,y=at.y,dx=next.x-last.x,dy=next.y-last.y;
                last.set(at);at.set(next);
                float width=5f/Math.max(.01f,(float)Math.hypot(dx,dy)),nx=-dy*width,ny=dx*width;
                glTexCoord2f(u*wire.getTexWidth(),0);glVertex2f(x-nx,y-ny);
                glTexCoord2f(u*wire.getTexWidth(),wire.getTexHeight());glVertex2f(x+nx,y+ny);
            }
            glEnd();
        }finally{glPopAttrib();}
    }
}
