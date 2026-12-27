package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.util.vector.Vector2f;
import wolf.WolfCombat.Button;
import wolf.WolfCombat.Direction;
import wolf.WolfCombat.Style;
import wolf.WolfComboGuide.Key;
import wolf.WolfComboGuide.Page;

public final class WolfControls extends BaseEveryFrameCombatPlugin {
    public static final String CONTROLLER = "moci.wolf.combat";
    private static final String ART = "mociWolfPoses";
    private CombatEngineAPI engine;
    private ShipAPI pilot;
    private final WolfComboGuide guide = new WolfComboGuide();
    private WolfComboHud hud;
    private ShipAPI guideLock, cursorTarget, inspected;
    private float cursorRefresh;
    private boolean smallTarget;
    private WolfStyleGroups styleGroups;
    private WolfCombat combat;
    private WolfPose pose;
    private WolfClawStrike maceReady, maceAttack, maceSprint;
    private float maceSprintWeight;
    private WolfHammerDrive hammerDrive;
    private WolfHammerThrow thrown;
    private WolfClawStrike throwRig;
    private WolfCableRush cableRush;
    private void releaseRush(){
        if(cableRush==null)return;
        boolean interrupted=cableRush.armed() && !cableRush.finished;
        cableRush.release();cableRush=null;
        if(interrupted){stopMaceAttack();combat.interrupt();}
    }
    private boolean startCableRush(){
        ShipAPI victim=thrown.followTarget();
        if(victim==null || cableQueued || bodyDisabled || evading || parry.active() || playingCannon()
                || casting() || castQueued || strike.active() || combat.hasBodyMove() || !tail.castTether(victim))return false;
        if(throwRig==null)throwRig=clip("mace-throw.json");
        setSprint(false);stopBurst();hammerDrive.stop();combat.clearInput();
        nextTailCommand=null;
        keepThrowHeading=false;
        cableRush=new WolfCableRush(engine,pilot,victim,tail,thrown,throwRig,WolfCableRush.Tow.RECOVER);
        lastInput="尾刃追锤  穿刺";return true;
    }
    private void startTetherStrike(WolfAim aim){
        combat.clearInput();
        ShipAPI target=aim.target;
        if(!WolfAim.attackable(engine,pilot,target) || !tail.castTether(target)){
            combat.finishSegmentedMove();return;
        }
        boolean light=!target.isStation() && !target.isStationModule()
                && (target.isFighter() || target.isFrigate() || new WolfMounts(target).mobileSuit);
        setSprint(false);stopBurst();hammerDrive.stop();
        nextTailCommand=null;nextMaceButton=null;
        maceAttack=clip("mace-right-spin.json");
        maceAttack.takeHammerFrom(heldMacePose(),target);
        maceAttack.lightPhase(WolfHammerSwing.TETHER_FINISH);
        maceAttack.armCableStrike(light);
        maceStage=14;
        cableRush=new WolfCableRush(engine,pilot,target,tail,thrown,maceAttack,
                light?WolfCableRush.Tow.WINCH:WolfCableRush.Tow.CHARGE);
        lastInput=light?"尾刃牵引  拖回击飞":"尾刃突进  蓄力旋身锤";
    }
    private boolean cableQueued, keepThrowHeading;
    private static final float THROW_HOLD_SECONDS=.50f;
    private float throwHold=-1f;
    private boolean watchPhysicalOne;

    private void advanceThrowHold(float dt){
        if(throwHold<0f)return;
        if(!held.contains(Keyboard.KEY_1) || bodyDisabled || combat.style()!=Style.MACE ||
                (watchPhysicalOne && (!org.lwjgl.opengl.Display.isActive() || !Keyboard.isKeyDown(Keyboard.KEY_1)))){
            throwHold=-1f;
            return;
        }
        throwHold+=dt;
        if(throwHold>=THROW_HOLD_SECONDS && !evading && !parry.active() && !casting() && !castQueued &&
                !playingCannon() && !combat.hasBodyMove() && maceAttack==null && maceReady!=null && maceReady.atLastPose()){
            throwHold=-1f;
            combat.press(Button.SPECIAL,Direction.BACK);
        }
    }
    private int throwMouseX,throwMouseY;
    private void beginThrowHeading(){
        keepThrowHeading=true;
        throwMouseX=Mouse.getX();throwMouseY=Mouse.getY();
        pilot.setAngularVelocity(0f);
    }
    private void throwSteering(){
        if(!keepThrowHeading)return;
        // Compare physical mouse coordinates: the camera pans while the projectile flies.
        boolean steering=mouseTurning() && Math.abs(Mouse.getX()-throwMouseX)+Math.abs(Mouse.getY()-throwMouseY)>2;
        if(steering || (!mouseTurning() && inputAxis(Keyboard.KEY_A,Keyboard.KEY_D)!=0)
                || thrown.phase==WolfHammerThrow.Phase.HELD || WolfAim.facingTarget(pilot)!=null){
            keepThrowHeading=false;return;
        }
        pilot.blockCommandForOneFrame(ShipCommand.TURN_LEFT);
        pilot.blockCommandForOneFrame(ShipCommand.TURN_RIGHT);
    }
    private static final int FRONT_TRIPLE_FINISH=6;
    private int maceStage;
    private Button nextMaceButton;
    private WolfTravelLegs travelLegs;
    private WolfHands hands;
    private WolfLimitApproach approach;
    private ShipAPI arrivedTarget;
    private WolfTailBlade tail;
    private WolfCannonSequence cannon;
    private boolean cannonInput, cannonNext, rightDown;
    private void pressCannon(){
        if(bodyDisabled || evading || parry.active() || casting() || castQueued || stage!=null || strike.active())return;
        if(playingCannon()){
            if(cannonInput)cannonNext=true;
            return;
        }
        if(combat.hasBodyMove())return;
        if(cannon.begin(WolfCannonSequence.Section.BURSTS)){
            cannonInput=true;cannonNext=false;updateBody();
        }
    }
    /** Start one authored cannon section from a combat sequence or mission. */
    public boolean beginCannonSection(WolfCannonSequence.Section section) {
        if (!syncPilot() || bodyDisabled || evading || stage!=null || casting() || castQueued ||
                parry.active() || strike.active() || combat.hasBodyMove()) return false;
        if (!cannon.begin(section)) return false;
        cannonInput=cannonNext=false;
        updateBody();
        return true;
    }
    public boolean playingCannon(){return cannon!=null && cannon.active();}
    private WolfClawStrike strike;
    private WolfClawStrike evadePose, travel;
    private float travelForward,travelLeft,breathPhase,travelWeight;
    private WolfParry parry;
    private boolean leftRakes;
    private final java.util.Map<String,WolfClawStrike> clips=new java.util.HashMap<>();
    private enum Stage {
        OPEN(1), LEFT_GRIP(2), RIGHT_GRIP(2), FRENZY(3), FINISH(4),
        POUNCE(1), SWEEP(2), BEAT(1), DISMANTLE(2);
        final int segment;
        Stage(int segment) { this.segment = segment; }
    }
    private enum CannonClaw { OPEN, LEFT_BURST, RIGHT_BURST, CHASE, CUT, VOLLEY, CAST, FINISH }
    private CannonClaw cannonClaw;
    private float pursuitAge;
    private boolean clawTailFired;
    private Stage stage;

    private void enterCannonClaw(CannonClaw phase, String file){
        WolfClawStrike previous=strike;
        cannonClaw=phase;
        pursuitAge=0f;
        int hand=phase==CannonClaw.LEFT_BURST?0:phase==CannonClaw.RIGHT_BURST?1:-1;
        strike=clips.computeIfAbsent("clawCombo/"+file+"/"+hand,k->WolfClawStrike.clawCombo(pilot,file,engine,hand));
        strike.beginAimed(WolfAim.follow(pilot,chainTarget),pilot.getFacing());
        strike.trackClawTarget(chainTarget);
        if(phase!=CannonClaw.OPEN || previous!=null && previous.active())strike.enterClawFrom(previous);
    }

    private Vector2f toClawSurface(){
        Vector2f origin=pilot.getLocation(),center=chainTarget.getLocation();
        Vector2f at=WolfClawSurface.hullOrShield(chainTarget,origin,center);
        return Vector2f.sub(at==null?center:at,origin,null);
    }

    private float holdCannonRange(float desiredGap){
        Vector2f line=toClawSurface();
        float gap=line.length();
        if(gap>1f)line.scale((gap-desiredGap)/gap);
        WolfRushDrive.faceTarget(pilot,chainTarget);
        WolfRushDrive.flyToContact(pilot,chainTarget,line,540f);
        return gap;
    }

    private void advanceCannonClaw(float dt,float animationTime){
        if(!hasTarget(chainTarget)){finishChain();return;}
        pursuitAge+=dt;
        if(cannonClaw==CannonClaw.OPEN || cannonClaw==CannonClaw.LEFT_BURST || cannonClaw==CannonClaw.RIGHT_BURST){
            float gap=holdCannonRange(190f);
            if(cannonClaw==CannonClaw.OPEN && gap>440f){
                if(pursuitAge>5f){finishChain();return;}
                strike.advanceClawHold(animationTime,()->{});
                return;
            }
            if(cannonClaw!=CannonClaw.OPEN){
                if(pursuitAge>5f){finishChain();return;}
                int hand=cannonClaw==CannonClaw.LEFT_BURST?0:1;
                animationTime=strike.leadShotStep(hand,chainTarget,animationTime);
            }
        }
        if(cannonClaw==CannonClaw.CHASE){
            Vector2f line=toClawSurface();
            float gap=line.length();
            float bearing=WolfAim.bearingTo(pilot,chainTarget);
            WolfRushDrive.faceTarget(pilot,chainTarget);
            float angle=Math.abs((float)Math.IEEEremainder(bearing-pilot.getFacing(),360));
            if(line.lengthSquared()>1f)line.normalise();
            float separating=Vector2f.dot(line,Vector2f.sub(chainTarget.getVelocity(),pilot.getVelocity(),null));
            if(pursuitAge>=.12f && gap<=66f && gap+.15f*Math.max(0f,separating)<=83f && angle<45f){
                enterCannonClaw(CannonClaw.CUT,"forward-swipe-left.json");
                return;
            }
            if(pursuitAge>4.5f){finishChain();return;}
            line.scale(Math.max(0f,gap-17f));
            if(gap>95f && angle<18f)hammerDrive.assist(chainTarget,line,.35f,angle);
            float ramp=Math.min(1f,pursuitAge * (1f / .18f));
            WolfRushDrive.flyToContact(pilot,chainTarget,line,170f+590f*ramp*ramp*(3f-2f*ramp));
            strike.advanceClawHold(animationTime,()->{});
            return;
        }
        if(cannonClaw==CannonClaw.CAST){
            strike.advanceClawHold(animationTime,()->{});
            if(!clawTailFired && strike.atCastFrame() && tail.readyForCast())
                clawTailFired=tail.fireCombo(WolfAim.follow(pilot,chainTarget),WolfTailBlade.Flight.AUTO);
            float gap=holdCannonRange(clawTailFired?30f:112f);
            if(clawTailFired && !tail.tetherFlying() && gap<=61f && pursuitAge>=strike.duration()){
                enterCannonClaw(CannonClaw.FINISH,"planted-sweep.json");
            }else if(pursuitAge>4.5f)finishChain();
            return;
        }
        if(cannonClaw==CannonClaw.VOLLEY)holdCannonRange(112f);
        if(cannonClaw==CannonClaw.CUT || cannonClaw==CannonClaw.FINISH){
            Vector2f line=toClawSurface();
            float gap=line.length();
            if(line.lengthSquared()>1f)line.normalise();
            float angle=Math.abs((float)Math.IEEEremainder(WolfAim.bearingTo(pilot,chainTarget)-pilot.getFacing(),360));
            float away=Vector2f.dot(line,Vector2f.sub(chainTarget.getVelocity(),pilot.getVelocity(),null));
            // Close through the wind-up. An evasive target can cross the claw's entire reach in one beat.
            float standOff=strike.preparingClawCut()?-12f:18f;
            line.scale(gap-standOff);
            if(gap>68f && angle<22f)hammerDrive.assist(chainTarget,line,.30f,angle);
            // The forward pass of the fingertips reaches about 50 units (57 on the finisher).
            float reach=cannonClaw==CannonClaw.FINISH?49f:39f;
            float miss=gap+.12f*away-reach;
            if(strike.preparingClawCut() && pursuitAge<1.25f && (miss>0f || angle>22f)){
                float load=Math.max(miss * (1f / 34f),(angle-22f) * .03125f);
                animationTime*=1f-.86f*Math.min(1f,load);
            }
            WolfRushDrive.flyToContact(pilot,chainTarget,line,480f);
        }
        strike.advance(dt,animationTime,()->{},()->false);
        if(strike.active())return;
        switch(cannonClaw){
            case OPEN -> enterCannonClaw(CannonClaw.LEFT_BURST,"cannon-side-bursts.json");
            case LEFT_BURST -> enterCannonClaw(CannonClaw.RIGHT_BURST,"cannon-side-bursts.json");
            case RIGHT_BURST -> enterCannonClaw(CannonClaw.CHASE,"claw-cannon-dash.json");
            case CUT -> enterCannonClaw(CannonClaw.VOLLEY,"cannon-alternating.json");
            case VOLLEY -> {
                float distance=Vector2f.sub(chainTarget.getLocation(),pilot.getLocation(),null).lengthSquared();
                boolean near=WolfAim.hullGapSquared(chainTarget,pilot.getLocation(),distance,chainTarget.getCollisionRadius())<=95f*95f;
                enterCannonClaw(CannonClaw.CAST,near?"tail-cast-out.json":"tail-cast-in.json");}
            case FINISH -> finishChain();
            default -> throw new IllegalStateException();
        }
    }
    private WolfClawStrike tailGesture;
    private boolean continueAfterCast;
    private static final Stage[] FORWARD_CHAIN={Stage.OPEN,Stage.LEFT_GRIP,Stage.FRENZY,Stage.FINISH};
    private static final Stage[] BACK_CHAIN={Stage.POUNCE,Stage.SWEEP};
    private static final Stage[] SIDE_CHAIN={Stage.BEAT,Stage.DISMANTLE};
    private boolean castQueued, castInward;
    private float castTime;
    private WolfTailBlade.Flight castFlight = WolfTailBlade.Flight.COMBO;
    private WolfTailBlade.Flight spaceDirection;
    private boolean castReleased;
    private WolfTailBlade.Flight nextTailCommand;
    private Direction castFollowup, counterDirection;
    private float counterTime;
    private static final float COUNTER_WINDOW = .48f;
    private boolean leftDown, nextSegmentQueued;
    private boolean travelMouseTurn;
    private float chaseTime;
    private final Vector2f frenzyAxis = new Vector2f();
    private ShipAPI chainTarget;
    private Button lastChainButton;
    private int extraCycles,cyclesPlayed;
    private boolean mouseTurning(){
        CombatUIAPI ui = engine.getCombatUI();
        return Global.getSettings().isStrafeKeyAToggle() && ui != null
                ? ui.isStrafeToggledOn() : Global.getSettings().isAutoTurnMode();
    }
    private WolfClawStrike clip(String name){
        return clips.computeIfAbsent(name,k->new WolfClawStrike(pilot,k,engine));
    }
    private void holdHammer(){
        // The idle and throw controllers need independent pose buffers.
        maceReady=clips.computeIfAbsent("held-mace",k->WolfClawStrike.heldMaceRig(pilot,engine));
        maceReady.equippedPose();
        pilot.setCustomData("moci.wolf.armed",true);
    }
    private boolean shieldFrenzy;
    /** Queue the two-part assault on a live pounce; its second part needs a confirmed shield tear. */
    public void followShieldTearWithFrenzy(){
        if(stage==Stage.OPEN)shieldFrenzy=true;
    }
    private void endChain(){
        clawTailFired=false;
        cannonClaw=null;
        shieldFrenzy=false;
        stage=null;chainTarget=null;nextSegmentQueued=false;lastChainButton=null;extraCycles=cyclesPlayed=0;
    }
    private void acceptSegmentInput() {
        nextSegmentQueued=combat.bufferedAttack()!=null;
        combat.clearInput();
    }
    private void finishChain() {
        if (strike.active()) strike.cancel();
        endChain();
        combat.finishSegmentedMove();
    }
    private boolean casting() {
        return tailGesture != null && tailGesture.active();
    }
    private boolean hasTarget(ShipAPI target) {
        return WolfAim.attackable(engine,pilot,target);
    }
    private WolfAim castAim() {
        return hasTarget(chainTarget) ? WolfAim.follow(pilot, chainTarget) : WolfAim.resolve(engine, pilot, 0f);
    }
    private void requestCast(WolfTailBlade.Flight flight) {
        castFlight = flight;
        castQueued = true;
        castFollowup = combat.bufferedAttack();
        boolean inCombo = stage != null || strike.active() || combat.hasBodyMove() || castFollowup != null;
        ShipAPI target = castAim().target;
        boolean inReach = target != null && WolfAim.hullGapSquared(target, pilot.getLocation(),
                Vector2f.sub(target.getLocation(),pilot.getLocation(),null).lengthSquared(),target.getCollisionRadius()) <= 95f*95f;
        castInward = !inCombo && !inReach;
        if (!inCombo) beginCast(false);
    }
    private void beginCast(boolean following) {
        castQueued = false;
        continueAfterCast = following;
        castTime = 0f;
        castReleased=false;
        WolfClawStrike previous = visiblePose();
        tailGesture = movementClip(castInward ? "tail-cast-in.json" : "tail-cast-out.json");
        tailGesture.beginAimed(castAim(), pilot.getFacing());
        tailGesture.enterCarryFrom(previous);
        tail.liftForCast(0f);
        if (stage == null) combat.interrupt();
    }
    private void cancelCast() {
        nextTailCommand=null;
        if (casting()) tailGesture.cancel();
        if (tail != null) tail.clearLift();
        tailGesture = null;
        continueAfterCast = false;
        castQueued = false;
        castFollowup = null;
    }
    private void advanceCast(float amount) {
        if (stage == Stage.BEAT && strike.active()) strike.holdGrip();
        castTime += amount;
        float fireAt = tailGesture.secondStrikeTime();
        if (castTime < fireAt) tail.liftForCast((castTime-.04f)/(fireAt-.065f));
        tailGesture.advance(amount,tailGesture.linkedStep(amount,castLinked()), () -> {
            castReleased=true;
            if (!tail.fireCombo(castAim(),castFlight)) lastInput = "尾刃出路受阻";
        }, () -> false);
        if (casting()) return;
        tailGesture = null;
        if (stage != null) {
            if (continueAfterCast) continueSegment();
            else finishChain();
        } else if (castFollowup != null || leftDown) {
            if (combat.style() == Style.IDLE || combat.style() == Style.CANNON) combat.select(Style.CLAW);
            combat.press(Button.ATTACK, castFollowup == null ? attackDirection() : castFollowup);
        }
        continueAfterCast = false;
        castFollowup = null;
    }
    private boolean castLinked() {
        return stage != null ? continueAfterCast && (nextSegmentQueued || leftDown) : castFollowup != null || leftDown;
    }
    private void beginStage(Stage next,WolfAim aim){
        stage=next;chaseTime=0;
        String file=switch(next){
            case OPEN -> "claw-pounce.json";
            case POUNCE -> "planted-pounce.json";
            case SWEEP -> "planted-sweep.json";
            case LEFT_GRIP -> "forward-swipe.json";
            case RIGHT_GRIP -> "forward-swipe-left.json";
            case FRENZY -> "clip.json";
            case FINISH -> "forward-pounce-finish.json";
            default -> throw new IllegalStateException(next.toString());
        };
        strike=clip(file);
        float facing=next == Stage.POUNCE ? attackStartFacing : pilot.getFacing();
        if (next == Stage.FRENZY) {
            frenzyAxis.set(WolfGrip.rotate(1f, 0f, aim.heading));
            lastChainButton = Button.ATTACK;
        }
        strike.beginAimed(aim,facing);
    }
    private Direction stageDirection(){
        return switch(stage){
            case BEAT, DISMANTLE -> leftRakes ? Direction.LEFT : Direction.RIGHT;
            case POUNCE, SWEEP -> Direction.BACK;
            default -> Direction.FRONT;
        };
    }

    private void continueSegment(){
        Direction direction=clickedAttack();
        if(!hasTarget(chainTarget) || direction==Direction.NEUTRAL || (!leftDown && !nextSegmentQueued)){
            finishChain();
            return;
        }
        Stage[] route=switch(direction){
            case LEFT, RIGHT -> SIDE_CHAIN;
            case BACK -> BACK_CHAIN;
            case FRONT -> FORWARD_CHAIN;
            default -> throw new IllegalStateException(direction.toString());
        };
        boolean same=direction==stageDirection();
        int index=stage.segment;
        if(index>=route.length){
            // Holding the last segment cannot start another copy of the same combo.
            if(same && !nextSegmentQueued){finishChain();return;}
            index=0;
        }
        nextSegmentQueued=false;
        Stage next=route[index];
        WolfAim aim=WolfAim.follow(pilot,chainTarget);
        if(same && stage==Stage.BEAT && next==Stage.DISMANTLE){
            stage=next;
            return;
        }
        if(strike.active())strike.cancel();
        extraCycles=cyclesPlayed=0;
        if(next==Stage.BEAT || next==Stage.DISMANTLE){
            beginGrapple(direction,next,aim,pilot.getFacing());
        } else {
            if(next==Stage.POUNCE)attackStartFacing=pilot.getFacing();
            beginStage(next,aim);
        }
    }

    private void nextStage(){
        boolean connected=true;
        switch(stage){
            case OPEN, POUNCE -> {
                chainTarget=strike.rushTarget();
                connected=strike.connectedRush() && !shieldFrenzy;
            }
            case LEFT_GRIP -> {
                if(strike.connectedGrip() && hasTarget(chainTarget)){
                    beginStage(Stage.RIGHT_GRIP,WolfAim.follow(pilot,chainTarget));
                    return;
                }
                connected=false;
            }
            case RIGHT_GRIP -> connected=strike.connectedGrip();
            case BEAT -> chainTarget=strike.heldTarget();
            case FRENZY -> connected=!shieldFrenzy;
            case DISMANTLE -> connected=strike.connectedGrip();
            default -> {}
        }
        connected=connected && hasTarget(chainTarget);
        if(castQueued){beginCast(connected);return;}
        if(connected)continueSegment();
        else finishChain();
    }
    private float attackStartFacing;
    private SpriteAPI originalSprite;
    private String spriteKey, lastInput;
    private String lastAim;
    private float aimFeedbackTime;
    private final Set<Integer> held = new LinkedHashSet<>();
    private final Set<Integer> movementPresses = new LinkedHashSet<>();
    private int lastTap = -1;
    private float tapWindow, cooldown, burstRemaining, burstSpeed;
    private static final float SHIFT_SPEED = 440f;
    static final float EMERGENCY_COOLDOWN=.38f;
    static final float EVADE_DURATION = .28f;
    private static final float EVADE_RISE = .055f;
    private static final float EVADE_BRAKE = .16f;
    static final float EVADE_PEAK_SPEED = 655f;
    private static final float EVADE_BRAKE_SPEED = 555f;
    private boolean sprinting, manualTravel, manualTurn;
    private static final float GUARD_RELEASE_GRACE = .8f;
    private static final float GUARD_FORWARD_FRACTION = .30f;
    private float guardGrace;
    private boolean guardBackTapped;
    private float opposingEvadeVelocity;
    private boolean bodyDisabled, guardDisabled, evading;
    private final Vector2f applied = new Vector2f();
    private int evadeForward, legCommand;
    private WolfHead head;
    private final Vector2f burstAxis = new Vector2f();

    @Override public void init(CombatEngineAPI engine) {
        this.engine = engine;
        guide.reset();
    }

    static boolean supports(ShipAPI ship) {
        return ship != null && ship.isAlive() && ship.getHullSpec() != null &&
            "Moci_ASW_G_08".equals(ship.getHullSpec().getHullId());
    }

    private boolean syncPilot() {
        // The title screen can dispatch input before combat initialization.
        if (engine == null) return false;
        ShipAPI next = engine.getPlayerShip();
        if (pilot == null && !supports(next)) return false;
        CombatUIAPI ui = engine.getCombatUI();
        if (!supports(next) || next.isHulk() || !engine.isEntityInPlay(next) || engine.isCombatOver()
                || (ui != null && ui.isAutopilotOn())) next = null;
        if (next != pilot) {
            guide.reset();
            guideLock = cursorTarget = inspected = null;
            cursorRefresh = 0f;
            if (pilot != null) {
                counterDirection = null;
                stopParry();
                cancelCast();
                stopBurst();
                cannon.cancel();
                releaseRush();
                if(thrown!=null)thrown.interrupt();
                stopMaceAttack();
                if (maceReady != null) maceReady.cancel();
                if (evadePose != null) evadePose.cancel();
                strike.cancel();
                if (styleGroups != null) { styleGroups.detach(); styleGroups = null; }
                approach.stop();arrivedTarget=null;
                hands.detach();
                tail.detach();
                if (spriteKey != null) {
                    if(WolfArmaments.giant(pilot) && (thrown.loose() || WolfMaceGuard.broken(pilot)))
                        pilot.setSprite(Global.getSettings().getSprite(WolfClawStrike.ROOT+"claw_open/00.png"));
                    else pilot.setSprite(originalSprite);
                }
                pilot.removeCustomData(WolfHammerDrive.KEY);
                hammerDrive=null;
                pilot.removeCustomData(CONTROLLER);
                pilot.removeCustomData("moci.wolf.armed");
            }
            nextTailCommand=null;
            nextMaceButton=null;
            maceStage=0;
            maceReady=maceAttack=maceSprint=null;maceSprintWeight=0f;travelLegs=null;travel=null;travelForward=travelLeft=breathPhase=travelWeight=0;
            manualTravel = manualTurn = false;
            throwHold=-1f;throwRig=null;thrown=null;cableQueued=keepThrowHeading=false;
            pilot = next;clips.clear();evadePose=null;endChain();leftDown=false;bodyDisabled=false;
            held.clear(); movementPresses.clear(); lastTap = -1; cooldown = 0f; spriteKey = null; lastInput = ""; aimFeedbackTime = 0f;
            if (pilot != null) {
                travelMouseTurn = Global.getSettings().isStrafeKeyAToggle()
                        ? ui != null && ui.isStrafeToggledOn() : Global.getSettings().isAutoTurnMode();
                rightDown=cannonNext=cannonInput=false;
                hammerDrive=new WolfHammerDrive(pilot);
                pilot.setCustomData(WolfHammerDrive.KEY,hammerDrive);
                approach=new WolfLimitApproach(engine,pilot);
                travelLegs = WolfTravelLegs.of(pilot);
                head=WolfHead.of(pilot);
                parry=new WolfParry(engine,pilot);
                originalSprite = pilot.getSpriteAPI();
                combat = new WolfCombat(this::showTrainingStep, this::aimAttack);
                combat.select(Style.CLAW);
                styleGroups = WolfStyleGroups.attach(pilot);
                thrown=WolfHammerThrow.of(pilot,engine);
                if(styleGroups!=null)styleGroups.available(!thrown.loose() && !WolfMaceGuard.broken(pilot));
                int count = 0;
                for (String key : Global.getSettings().getSpriteKeys(ART)) if (key.startsWith("mace")) count++;
                pose = new WolfPose(count);
                WolfClawStrike sweep = clip("clip.json");
                strike = sweep;
                WolfCombat.Move frenzy = new WolfCombat.Move("clawSweep", 0f, sweep.duration(), .45f, 0f, aim -> {
                        strike = sweep;
                        strike.beginNeutralSweep(aim, attackStartFacing);
                        lastInput = "疯狂爪击";
                    });
                combat.bind("",Style.CLAW,Button.ATTACK,Direction.NEUTRAL,frenzy);
                bindClaw(Direction.FRONT,new WolfCombat.Move("clawForwardChain",0f,Float.POSITIVE_INFINITY,.35f,0f,aim->{
                    stopBurst();endChain();acceptSegmentInput();chainTarget=aim.target;
                    beginStage(Stage.OPEN,aim);
                    lastInput="前冲爪击连段";
                }));
                combat.bind("",Style.CLAW,Button.SPECIAL,Direction.FRONT,
                    new WolfCombat.Move("clawCannonRush",0f,Float.POSITIVE_INFINITY,0f,0f,aim->{
                        ShipAPI t=aim.target;
                        if(!hasTarget(t) || t.isStation() || t.isStationModule() ||
                            !(t.isFighter() || t.isFrigate() || new WolfMounts(t).mobileSuit)){
                            combat.finishSegmentedMove();return;
                        }
                        endChain();combat.clearInput();chainTarget=t;stage=Stage.OPEN;
                        enterCannonClaw(CannonClaw.OPEN,"claw-cannon-deploy.json");
                        lastInput="手炮展开";
                    }));
                combat.bind("",Style.MACE,Button.ATTACK,Direction.FRONT,
                    new WolfCombat.Move("maceFirstSwing",0f,Float.POSITIVE_INFINITY,0f,0f,aim->{
                        nextMaceButton=combat.takeMaceFollowup();
                        maceStage=1;
                        maceAttack=clip("mace-first-swing.json");
                        maceAttack.beginFrontSwing(heldMacePose(),aim.target,false);
                        lastInput="单手 1/4  左挥与返挥";
                    }));
                combat.bind("",Style.MACE,Button.SPECIAL,Direction.FRONT,
                    new WolfCombat.Move("maceTwoHand",0f,Float.POSITIVE_INFINITY,0f,0f,aim->{
                        combat.clearInput();
                        beginTwoHandMace(aim.target);
                    }));
                combat.bind("",Style.MACE,Button.SPECIAL,Direction.BACK,
                    new WolfCombat.Move("maceThrow",0f,Float.POSITIVE_INFINITY,0f,WolfHammerThrow.SPEED,aim->{
                        combat.clearInput();thrown.begin();beginThrowHeading();
                        throwRig=clip("mace-throw.json");
                        throwRig.throwPose(thrown,0f);
                        lastInput="投锤蓄势";
                    }));
                combat.bind("",Style.MACE,Button.ATTACK,Direction.BACK,
                    new WolfCombat.Move("maceTetherStrike",0f,Float.POSITIVE_INFINITY,0f,0f,this::startTetherStrike));
                WolfCombat.Move pursuit=new WolfCombat.Move("lightSidePursuit",0f,Float.POSITIVE_INFINITY,0f,0f,aim->{
                    combat.clearInput();
                    ShipAPI target=aim.target;
                    if(!WolfAim.attackable(engine,pilot,target)){
                        combat.finishSegmentedMove();
                        return;
                    }
                    maceStage=7;
                    maceAttack=clip("mace-first-swing.json");
                    maceAttack.takeHammerFrom(heldMacePose(),target);
                    maceAttack.lightPhase(1);
                    lastInput=target.isCapital()?"追击型锤法  起锤":"追击型锤法  击飞";
                });
                combat.bind("",Style.MACE,Button.ATTACK,Direction.LEFT,pursuit);
                combat.bind("",Style.MACE,Button.ATTACK,Direction.RIGHT,pursuit);
                bindGrapple(Direction.RIGHT, "clawDismemberRight");
                bindGrapple(Direction.LEFT, "clawDismemberLeft");
                bindClaw(Direction.BACK, new WolfCombat.Move("clawPounce", 0f, Float.POSITIVE_INFINITY, .45f, 0f, aim -> {
                    stopBurst(); endChain(); acceptSegmentInput();
                    chainTarget = aim.target;
                    beginStage(Stage.POUNCE, aim);
                }));
                tail=new WolfTailBlade(engine,pilot,
                        () -> nextTailCommand!=null || castQueued || (casting() && !castReleased));
                cannon=new WolfCannonSequence(engine,pilot,tail);
                engine.addLayeredRenderingPlugin(tail).getLocation().set(pilot.getLocation());
                hands = new WolfHands(pilot, pose, this::visiblePose);
                engine.addLayeredRenderingPlugin(hands).getLocation().set(pilot.getLocation());
                boolean armed=WolfArmaments.giant(pilot) || pilot.getVariant()!=null
                        && pilot.getVariant().hasHullMod(WolfArmaments.VARIABLE);
                if(armed && !thrown.loose() && !WolfMaceGuard.broken(pilot)){
                    combat.select(Style.MACE);
                    holdHammer();
                    pose.advance(0f,Style.MACE);
                    if(styleGroups!=null)styleGroups.select(true);
                }
                pilot.setCustomData(CONTROLLER, combat);
            }
        }
        if (pilot == null) return false;
        ShipSystemAPI system = pilot.getSystem();
        boolean released = system != null && WolfLimitRelease.ID.equals(system.getId()) && system.isStateActive();
        combat.setReleased(released);
        if (engine.isPaused() || engine.isUIShowingDialog() ||
            (ui != null && (ui.isShowingCommandUI() || ui.isShowingDeploymentDialog()))) {
            approach.stop();arrivedTarget=null;
            stopParry();
            manualTravel = manualTurn = false;
            counterDirection = null;
            nextMaceButton=null;
            throwHold=-1f;held.clear(); movementPresses.clear(); rightDown=cannonNext=false; leftDown = nextSegmentQueued = false; nextTailCommand=null; lastTap = -1; combat.clearInput(); stopBurst();
            strike.coast();
            return false;
        }
        guideLock = WolfAim.nativeEnemyLock(engine, pilot);
        guardDisabled = pilot.controlsLocked() || pilot.getFluxTracker().isOverloadedOrVenting();
        boolean disabled = guardDisabled ||
                pilot.getEngineController().isDisabled() || pilot.getEngineController().isFlamedOut();
        if (disabled) { counterDirection = null; manualTravel = manualTurn = false; }
        if (guardDisabled && parry.active())stopParry();
        if (disabled && !bodyDisabled) {
            if (hands.swordMode()) hands.sword.cancel();
            releaseRush();
            if(thrown.posing())thrown.interrupt();
            if(!parry.active())cancelBodyAttack();
            if (!evading) stopBurst();
            lastInput = "";
        }
        bodyDisabled = disabled;
        return true;
    }

    // Recover a release that did not reach the combat event queue, e.g. on loss of focus.
    private void reconcileMovementKeys() {
        if (!Keyboard.isCreated() || movementPresses.isEmpty()) return;
        movementPresses.removeIf(key -> {
            if (Keyboard.isKeyDown(key)) return false;
            held.remove(key);
            guardKeyReleased(key);
            return true;
        });
    }

    private void guardKeyReleased(int key) {
        if (!parry.active() || (key != Keyboard.KEY_S && key != Keyboard.KEY_W)) return;
        if (parry.maceActive()) {
            if (key == Keyboard.KEY_S && guardGrace <= 0f && !parry.settling()) {
                guardGrace = GUARD_RELEASE_GRACE;
                guardBackTapped = false;
            }
        } else if (!held.contains(Keyboard.KEY_S) && !held.contains(Keyboard.KEY_W)) {
            parry.release();
        }
    }

    private int axis(int positive, int negative) {
        return (held.contains(positive) ? 1 : 0) - (held.contains(negative) ? 1 : 0);
    }

    private void bindClaw(Direction direction,WolfCombat.Move move){
        combat.bind("",Style.CLAW,Button.ATTACK,direction,move);
        combat.bindReleased(Style.CLAW,direction,move);
    }

    private void bindGrapple(Direction side, String id) {
        bindClaw(side,new WolfCombat.Move(id,0f,Float.POSITIVE_INFINITY,.45f,0f,aim->{
            stopBurst();
            endChain();
            acceptSegmentInput();
            chainTarget=aim.target;
            beginGrapple(side,Stage.BEAT,aim,attackStartFacing);
        }));
    }

    private void beginGrapple(Direction side,Stage entry,WolfAim aim,float facing){
        stage=entry;
        strike=clip(side==Direction.LEFT?"dismember-left.json":"dismember.json");
        if(aim.target!=null){
            WolfMounts mounts=new WolfMounts(aim.target);
            boolean available=mounts.mobileSuit?mounts.randomSuitPart()!=null:
                mounts.underCursor(pilot.getMouseTarget())!=null || mounts.nearest(aim.target,pilot.getLocation())!=null;
            if(!available && WolfShieldRip.firstShield(aim.target,pilot.getLocation())==null){
                boolean light=mounts.mobileSuit || aim.target.isFighter() || aim.target.isFrigate();
                String suffix=side==Direction.LEFT?"-left.json":".json";
                strike=clip((light?"grip-side-throw":"grip-cannon-throw")+suffix);
            }
        }
        leftRakes = side == Direction.LEFT;
        strike.beginAimed(aim,facing);
        if(entry==Stage.DISMANTLE)strike.startAtGripFinish();
        lastInput = leftRakes ? "右手固定·左爪拆件" : "左手固定·右爪拆件";
    }

    private boolean inputHeld(int key) {
        return held.contains(key) || (Keyboard.isCreated() && Keyboard.isKeyDown(key));
    }
    private int inputAxis(int positive, int negative) {
        return (inputHeld(positive) ? 1 : 0) - (inputHeld(negative) ? 1 : 0);
    }
    // Thrust is continuous. A down event can belong to an overlay or a preceding move.
    // Leave Alt/Ctrl shortcuts with the game unless the direction was already held.
    private int travelAxis(int positive, int negative) {
        if (Keyboard.isCreated() && (Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)
                || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_LMENU)
                || Keyboard.isKeyDown(Keyboard.KEY_RMENU))) {
            return axis(positive, negative);
        }
        return inputAxis(positive, negative);
    }
    private WolfTailBlade.Flight tailKey(int key) {
        return switch (key) {
            case Keyboard.KEY_W -> WolfTailBlade.Flight.DIRECT;
            case Keyboard.KEY_A -> WolfTailBlade.Flight.LEFT;
            case Keyboard.KEY_D -> WolfTailBlade.Flight.RIGHT;
            default -> null;
        };
    }
    private WolfTailBlade.Flight tailDirection() {
        int side=inputAxis(Keyboard.KEY_D,Keyboard.KEY_A);
        if(side!=0)return side>0 ? WolfTailBlade.Flight.RIGHT : WolfTailBlade.Flight.LEFT;
        return inputHeld(Keyboard.KEY_W) ? WolfTailBlade.Flight.DIRECT : WolfTailBlade.Flight.COMBO;
    }
    private Direction clickedAttack() {
        int forward=inputAxis(Keyboard.KEY_W,Keyboard.KEY_S);
        int left=inputAxis(Keyboard.KEY_A,Keyboard.KEY_D);
        boolean mace=combat.style()==Style.MACE;
        if(mace)left+=inputAxis(Keyboard.KEY_Q,Keyboard.KEY_E);
        if(forward!=0 && left!=0){
            // Keep moving diagonally while choosing the last pressed, still-held attack direction.
            int forwardKey=forward>0?Keyboard.KEY_W:Keyboard.KEY_S;
            Direction lateral=left>0?Direction.LEFT:Direction.RIGHT;
            int last=forwardKey;
            for(int key:held){
                boolean lateralHeld=keyDirection(key)==lateral && (mace || key==Keyboard.KEY_A || key==Keyboard.KEY_D);
                if(key==forwardKey || lateralHeld)last=key;
            }
            return keyDirection(last);
        }
        return Direction.of(forward,left);
    }
    private Direction attackDirection() {
        return combat.style()==Style.CLAW || combat.style()==Style.MACE ? clickedAttack() : direction();
    }

    private Direction direction() {
        return Direction.of(axis(Keyboard.KEY_W, Keyboard.KEY_S),
            axis(Keyboard.KEY_A, Keyboard.KEY_D) + axis(Keyboard.KEY_Q, Keyboard.KEY_E));
    }

    private static Direction keyDirection(int key) {
        switch (key) {
            case Keyboard.KEY_W: return Direction.FRONT;
            case Keyboard.KEY_S: return Direction.BACK;
            case Keyboard.KEY_A: case Keyboard.KEY_Q: return Direction.LEFT;
            case Keyboard.KEY_D: case Keyboard.KEY_E: return Direction.RIGHT;
            default: return Direction.NEUTRAL;
        }
    }

    private void equipSword() {
        if (hands.swordMode() || bodyDisabled || thrown.loose() || thrown.posing() || tail.active()
                || cableRush != null || evading || stage != null || casting() || parry.active()
                || playingCannon() || strike.active() || maceAttack != null) return;
        if (hands.sword == null) hands.sword = new WolfGreatsword(engine, pilot);
        cancelBodyAttack();
        stopBurst();
        setSprint(false);
        if (travel != null) travel.restTravel();
        if (maceReady != null) maceReady.cancel();
        maceReady = null;
        pilot.removeCustomData("moci.wolf.armed");
        throwHold = -1f;
        nextTailCommand = null;
        lastTap = -1;
        combat.select(Style.CLAW);
        hands.sword.selected = true;
        WolfSound.CLAMP.play(pilot);
    }

    @Override public void processInputPreCoreControls(float amount, List<InputEventAPI> events) {
        if (!syncPilot()) return;
        guardWeapons();
        if (events == null) return;
        for (InputEventAPI event : events) {
            if (event.isLMBEvent() && event.isMouseUpEvent()) leftDown = false;
            if (event.isRMBEvent() && event.isMouseUpEvent()) rightDown=false;
            if (event.isKeyboardEvent() && event.isKeyUpEvent() && held.remove(event.getEventValue())) {
                int released = event.getEventValue();
                movementPresses.remove(released);
                if (released==Keyboard.KEY_SPACE || (spaceDirection!=null && tailKey(released)==spaceDirection)) spaceDirection=null;
                if(released==Keyboard.KEY_1)throwHold=-1f;
                guardKeyReleased(released);
                event.consume();
                continue;
            }
            if (event.isConsumed()) continue;
            if(parry.settling() && (event.isKeyDownEvent() || event.isMouseDownEvent()))stopParry();
            if (event.isCtrlDown() || event.isAltDown()) continue;
            if (hands.swordMode() && (event.isLMBEvent() || event.isRMBEvent())) {
                if (event.isMouseDownEvent() && !bodyDisabled) {
                    boolean right = event.isRMBEvent();
                    if (!(right ? rightDown : leftDown)) {
                        if (right) rightDown = true;
                        else leftDown = true;
                        setSprint(false);
                        hands.sword.attack(clickedAttack(), right);
                    }
                }
                event.consume();
                continue;
            }
            if(cableRush!=null && (event.isLMBEvent() || event.isRMBEvent() || (event.isKeyboardEvent()
                    && (keyDirection(event.getEventValue())!=Direction.NEUTRAL || event.getEventValue()==Keyboard.KEY_SPACE
                    || (event.getEventValue()>=Keyboard.KEY_1 && event.getEventValue()<=Keyboard.KEY_3))))){
                if(event.isRMBEvent() && event.isMouseDownEvent())rightDown=true;
                event.consume();continue;
            }
            if(event.isRMBEvent() && event.isMouseDownEvent() && !rightDown && WolfArmaments.giant(pilot)
                    && thrown.loose() && !inputHeld(Keyboard.KEY_S) && !guardDisabled){
                rightDown=true;
                if(!thrown.retrieving)cableQueued=true;
                event.consume();continue;
            }
            if(event.isRMBEvent() && event.isMouseDownEvent() && !rightDown && startCableRush()){
                rightDown=true;event.consume();continue;
            }
            if (event.isKeyboardEvent() && (event.isKeyDownEvent() || event.isKeyUpEvent())) {
                int key = event.getEventValue();
                Direction pressed = keyDirection(key);
                boolean shift = key == Keyboard.KEY_LSHIFT || key == Keyboard.KEY_RSHIFT;
                boolean mode = key >= Keyboard.KEY_1 && key <= Keyboard.KEY_3;
                if (hands.swordMode() && key == Keyboard.KEY_SPACE) {
                    event.consume();
                    continue;
                }
                if(thrown.loose() && event.isKeyDownEvent() && !event.isRepeat() && !guardDisabled &&
                    ((key==Keyboard.KEY_SPACE && inputHeld(Keyboard.KEY_S)) ||
                     (key==Keyboard.KEY_S && inputHeld(Keyboard.KEY_SPACE)))){
                    held.add(key);
                    if(key==Keyboard.KEY_S)movementPresses.add(key);
                    if(!thrown.retrieving){
                        cableQueued=true;nextTailCommand=null;
                        if(castQueued || (casting() && !castReleased))cancelCast();
                    }
                    event.consume();continue;
                }
                if(thrown.posing() && (key==Keyboard.KEY_SPACE || mode)){event.consume();continue;}
                if(key==Keyboard.KEY_SPACE){
                    if(event.isKeyDownEvent() && !event.isRepeat()){
                        held.add(key);
                        WolfShieldContest hold=WolfShieldContest.of(pilot);
                        if(hold!=null && !hold.done){hold.wantsBlade=true;event.consume();continue;}
                        spaceDirection=tailDirection();
                        nextTailCommand=spaceDirection;
                    }
                    event.consume();continue;
                }
                if (bodyDisabled && pressed == Direction.NEUTRAL) continue;
                if (!mode && !shift && pressed == Direction.NEUTRAL) continue;
                if (event.isKeyDownEvent() && !event.isRepeat() && held.add(key)) {
                    if (pressed != Direction.NEUTRAL || shift) movementPresses.add(key);
                    if (hands.swordMode() && !mode) { event.consume(); continue; }
                    if (pressed != Direction.NEUTRAL) {
                        WolfTailBlade.Flight chord=tailKey(key);
                        if (held.contains(Keyboard.KEY_SPACE) && chord!=null && chord!=spaceDirection) {
                            // A direction added to this press before release steers its existing wind-up.
                            if(spaceDirection==WolfTailBlade.Flight.COMBO && nextTailCommand==null
                                    && (castQueued || (casting() && !castReleased))) castFlight=chord;
                            else nextTailCommand=chord;
                            spaceDirection=chord;
                        }
                        if (parry.maceActive()) {
                            if (key == Keyboard.KEY_S && guardGrace > 0f) {
                                if (guardBackTapped) {
                                    guardGrace = 0f;
                                    guardBackTapped = false;
                                    if (!bodyDisabled && !evading && cooldown <= 0f) {
                                        stopBurst();
                                        beginEmergencyBurst(Direction.BACK);
                                        lastInput = "架防急退";
                                    }
                                } else guardBackTapped = true;
                            }
                            event.consume();
                            continue;
                        }
                        if(thrown.posing()){lastTap=-1;event.consume();continue;}
                        if(key==Keyboard.KEY_W && lastTap==Keyboard.KEY_S && tapWindow>0 &&
                                !guardDisabled && !parry.active() && !evading && (combat.style()==Style.IDLE || combat.style()==Style.CLAW ||
                                (combat.style()==Style.MACE && !thrown.loose() && !WolfMaceGuard.broken(pilot) && maceReady!=null && maceReady.atLastPose()))){
                            if(combat.style()==Style.IDLE)combat.select(Style.CLAW);
                            interruptForManeuver();
                            stopBurst();
                            if(evadePose!=null){evadePose.cancel();evadePose=null;}
                            if(combat.style()==Style.MACE){
                                WolfClawStrike guard=clips.computeIfAbsent("parry:mace",k->
                                        new WolfClawStrike(pilot,"mace-guard.json",engine));
                                parry.beginMace(guard);
                                guardGrace = held.contains(Keyboard.KEY_S) ? 0f : GUARD_RELEASE_GRACE;
                                guardBackTapped = false;
                                lastInput="横锤架防";
                            }else{
                                int side=parry.chooseSide();
                                WolfClawStrike guard=clips.computeIfAbsent("parry:"+side,k->
                                        new WolfClawStrike(pilot,"tail-cast-out.json",engine,"moci_shippack",side));
                                parry.begin(side,guard);
                                lastInput="偏折炮弹";
                            }
                            lastTap=-1;
                            updateBody();
                        } else if (lastTap == key && tapWindow > 0f) {
                            if(maceAttack!=null && !maceAttack.recallingSwing()){
                                if(!bodyDisabled)hammerDrive.manual(pressed);
                            }else emergencyEvade(pressed);
                            lastTap = -1;
                        } else {
                            lastTap = key;
                            tapWindow = .24f;
                            if (!bodyDisabled && !evading) combat.chord(attackDirection(), combat.style()==Style.MACE ? clickedAttack() : direction());
                        }
                    }
                    if (mode) {
                        if (key == Keyboard.KEY_3) {
                            equipSword();
                            event.consume();
                            continue;
                        }
                        if (hands.swordMode()) {
                            if (hands.sword.playing() || (key == Keyboard.KEY_2 && WolfMaceGuard.broken(pilot))) {
                                event.consume();
                                continue;
                            }
                            hands.sword.cancel();
                            hands.sword.selected = false;
                            lastTap = -1;
                        }
                        if(key==Keyboard.KEY_1 && WolfArmaments.giant(pilot) && combat.style()==Style.MACE){
                            if(!bodyDisabled && !thrown.loose()){
                                throwHold=0f;
                                watchPhysicalOne=Keyboard.isCreated() && Keyboard.isKeyDown(key);
                            }
                            event.consume();continue;
                        }
                        Style selected = key==Keyboard.KEY_2 ? Style.MACE : Style.CLAW;
                        if(thrown.posing() || (selected==Style.MACE && (thrown.loose() || WolfMaceGuard.broken(pilot)))){event.consume();continue;}
                        if ((playingCannon() || strike.active() || casting() || castQueued || parry.active()) && selected != combat.style()) {
                            stopStrike();
                            combat.interrupt();
                        }

                        if (combat.style() != selected) {
                            (selected==Style.MACE ? WolfSound.CLAMP : WolfSound.RELEASE).play(pilot);
                            approach.stop();arrivedTarget=null;
                            counterDirection = null;
                            combat.interrupt();
                            if (selected == Style.MACE && maceReady == null) {
                                holdHammer();
                            } else if (selected == Style.CLAW && maceAttack != null) {
                                hammerDrive.stop();
                                maceAttack.recallSwing();
                            }
                        }
                        combat.select(selected);
                        lastInput = "";
                    }
                }
                event.consume();
            } else if ((event.isLMBEvent() || event.isRMBEvent()) && (event.isMouseDownEvent() || event.isMouseUpEvent())) {
                if (event.isMouseDownEvent()) {
                    if(thrown.posing()){event.consume();continue;}
                    Button button = event.isLMBEvent() ? Button.ATTACK : Button.SPECIAL;
                    if(button==Button.SPECIAL){
                        if(rightDown){event.consume();continue;}
                        rightDown=true;
                        if(combat.style()==Style.CLAW && ((playingCannon() && cannonInput) || clickedAttack()==Direction.BACK)){
                            pressCannon();event.consume();continue;
                        }
                    }
                    if (button == Button.ATTACK) {
                        if (leftDown) { event.consume(); continue; }
                        leftDown = true;
                        WolfShieldContest hold=WolfShieldContest.of(pilot);
                        if(hold!=null && !hold.done){hold.click();event.consume();continue;}
                    }
                    if (bodyDisabled || evading || parry.active()) {
                        if(!bodyDisabled && !evading && parry.maceActive() && button==Button.ATTACK){
                            Direction counter=clickedAttack();
                            if(combat.hasRootMove(button,counter)){
                                counterDirection=counter;
                                counterTime=COUNTER_WINDOW;
                                parry.release();
                            }
                        }else if (!bodyDisabled && button == Button.ATTACK &&
                                (combat.style() == Style.CLAW || combat.style() == Style.IDLE)) {
                            if (combat.style() == Style.IDLE) combat.select(Style.CLAW);
                            counterDirection = clickedAttack();
                            counterTime = COUNTER_WINDOW;
                        }
                        event.consume();
                        continue;
                    }
                    counterDirection = null;
                    if (playingCannon()) {
                        if(button==Button.ATTACK){counterDirection=clickedAttack();counterTime=COUNTER_WINDOW;}
                        event.consume(); continue;
                    }
                    if (casting() || (castQueued && stage == null)) {
                        if (button == Button.ATTACK) {
                            if (stage == null) castFollowup = clickedAttack();
                            else nextSegmentQueued = true;
                        }
                        event.consume(); continue;
                    }
                    if(combat.style()==Style.MACE && maceAttack!=null){
                        if(maceStage<=3 && !maceAttack.recallingSwing() && nextMaceButton!=Button.SPECIAL)
                            nextMaceButton=button;
                        event.consume();
                        continue;
                    }
                    if(stage!=null){
                        if(button==Button.ATTACK)nextSegmentQueued=true;
                        if(stage==Stage.FRENZY && button!=lastChainButton && extraCycles<3){
                            lastChainButton=button;extraCycles++;
                        }
                        event.consume();continue;
                    }
                    if (combat.style() == Style.IDLE) combat.select(Style.CLAW);
                    if (button == Button.ATTACK && combat.style() == Style.CANNON) combat.select(Style.CLAW);
                    Direction route = button == Button.ATTACK || combat.style()==Style.MACE ? clickedAttack() : direction();
                    boolean tether = combat.style()==Style.MACE && route==Direction.BACK;
                    if (!combat.hasBodyMove() && !strike.active() && !tether && !thrown.posing()
                            && (button==Button.ATTACK || combat.style()==Style.MACE && route==Direction.FRONT)
                            && combat.hasRootMove(button,route)) approach.begin(combat.style()==Style.MACE);
                    combat.press(button,route);
                }
                event.consume();
            }
        }
    }

    private void setSprint(boolean active) {
        if (!active && !sprinting) return;
        if(active && !sprinting)WolfSound.BOOST.play(pilot);
        sprinting = active;
        if (active) {
            var speed = pilot.getMutableStats().getMaxSpeed();
            float normalBoost = Math.max(0f, SHIFT_SPEED-WolfLimitRelease.cruisingBase(pilot.getMutableStats()));
            float releasedBoost = WolfLimitRelease.SPRINT-WolfLimitRelease.CRUISE;
            speed.modifyFlat(CONTROLLER, normalBoost+(releasedBoost-normalBoost)*WolfLimitRelease.level(pilot));
            pilot.setCustomData(WolfBackpack.BOOST, Boolean.TRUE);
        } else {
            pilot.getMutableStats().getMaxSpeed().unmodify(CONTROLLER);
            pilot.removeCustomData(WolfBackpack.BOOST);
        }
    }

    private void stopParry(){if(parry!=null)parry.cancel();}

    private void pursuitThrust(boolean active){
        if(pilot==null)return;
        var stats=pilot.getMutableStats();
        String key="moci.wolf.lightPursuit";
        if(active){
            stats.getAcceleration().modifyMult(key,4f);
            stats.getDeceleration().modifyMult(key,3f);
            stats.getMaxSpeed().modifyMult(key,2.4f);
            stats.getTurnAcceleration().modifyMult(key,2f);
        }else{
            stats.getAcceleration().unmodify(key);
            stats.getDeceleration().unmodify(key);
            stats.getMaxSpeed().unmodify(key);
            stats.getTurnAcceleration().unmodify(key);
        }
    }
    private void stopMaceAttack() {
        pursuitThrust(false);
        if(hammerDrive!=null)hammerDrive.stop();
        if(maceAttack!=null){
            maceAttack.cancel();
            maceAttack=null;
            nextMaceButton=null;
            maceStage=0;
        }
    }

    private void finishMaceCombo(){
        maceReady.returnToHeldPose(maceAttack);
        stopMaceAttack();
        combat.finishSegmentedMove();
        lastInput="";
    }

    private void beginTwoHandMace(ShipAPI target) {
        WolfClawStrike previous=maceAttack;
        maceAttack=clip("mace-double-follow.json");
        if(previous==null){
            maceAttack.takeHammerFrom(heldMacePose(),target);
            maceStage=RIGHT_OPEN;
            lastInput="双手重锤 1/3  往返挥锤";
        }else{
            maceAttack.joinReversedRecovery(previous.recoveryRemaining(),target);
            previous.cancel();
            maceStage=4;
            lastInput="双手派生 1/2  往返挥锤";
        }
        nextMaceButton=null;
    }

    private void beginRightHandLift(ShipAPI target,int stroke,boolean releaseLeft){
        WolfClawStrike previous=maceAttack;
        maceAttack=clip("mace-light-lift-"+stroke+".json");
        maceAttack.takeHammerFrom(previous,target);
        maceAttack.lightPhase(3+stroke);
        if(maceStage==FRONT_TRIPLE_FINISH)maceAttack.frontFinisherStroke(releaseLeft);
        previous.cancel();
    }

    private static final int RIGHT_OPEN=15, RIGHT_CHARGE=16, RIGHT_SPIN=17;

    private void advanceMaceCombo(float amount) {
        boolean queued=maceStage<=3 && (leftDown || nextMaceButton!=null || maceAttack.rakingHaft());
        boolean automatic=(maceStage==4 || maceStage==5) && !maceAttack.lastSwingComplete() || maceStage>=7 && maceStage<14 ||
                maceStage==FRONT_TRIPLE_FINISH && maceAttack.rightHandStroke()<3;
        maceAttack.advanceMaceLink(amount,queued || automatic);
        if(maceStage>=RIGHT_OPEN && maceStage<=RIGHT_SPIN){
            if(!maceAttack.lastSwingComplete())return;
            WolfClawStrike previous=maceAttack;
            ShipAPI target=previous.hammerTarget();
            if(maceStage==RIGHT_OPEN){
                maceAttack=clips.computeIfAbsent("charged-mirror",k->new WolfClawStrike(pilot,"mace-double-follow.json",engine));
                maceAttack.beginChargedMirror(previous,target);
                maceStage=RIGHT_CHARGE;
                lastInput="双手重锤 2/3  蓄力镜像锤";
            }else if(maceStage==RIGHT_CHARGE){
                // Complete the authored grip change into the normal equipped pose.
                if(!previous.atLastPose())return;
                maceAttack=clip("mace-right-spin.json");
                maceAttack.beginFrontSwing(previous,target,true);
                maceStage=RIGHT_SPIN;
                lastInput="双手重锤 3/3  旋身收尾";
            }else{
                if(!previous.atLastPose())return;
                finishMaceCombo();
                return;
            }
            previous.cancel();
            return;
        }
        if(maceStage>=7 && maceStage<14 && maceAttack.lightConnected()){
            ShipAPI target=maceAttack.hammerTarget();
            if(target!=null && target.isAlive()){
                WolfClawStrike previous=maceAttack;
                maceStage++;
                pursuitThrust(maceStage==8 || maceStage==9 || maceStage==13);
                if(maceStage>=10 && maceStage<=12){
                    beginRightHandLift(target,maceStage-9,false);
                    lastInput=maceStage==10?"追击型锤法  右侧二砸":maceStage==11?"追击型锤法  右侧三砸":"追击型锤法  右侧四砸";
                    return;
                }
                maceAttack=clip(maceStage==9?"mace-light-inward.json":maceStage==8?"mace-first-swing.json":maceStage==13?"mace-double-follow.json":"mace-right-spin.json");
                if(maceStage==13)maceAttack.takeDoubleGripFrom(previous,target);
                else maceAttack.takeHammerFrom(previous,target,maceStage==8);
                if(previous!=maceAttack)previous.cancel();
                maceAttack.lightPhase(maceStage-6);
                lastInput=switch(maceStage){case 8 -> "追击型锤法  返挥";case 9 -> target.isCapital()?"追击型锤法  右侧起砸":"追击型锤法  再击飞";case 13 -> "追击型锤法  双手追击";default -> "追击型锤法  旋身截停";};
                return;
            }
        }
        if(maceStage==4 && maceAttack.atMirrorHandoff()){
            maceStage=5;
            lastInput="双手派生 2/2  右势镜像锤";
        }
        // All three right-hand blows belong to one W-left finisher. A miss ends
        // the live damage window and still lets the next physical swing play.
        if(maceStage==FRONT_TRIPLE_FINISH){
            int stroke=maceAttack.rightHandStroke();
            if(stroke<3 && (maceAttack.lightConnected() || maceAttack.firstSwingComplete())){
                beginRightHandLift(maceAttack.hammerTarget(),stroke+1,false);
                lastInput=stroke==1?"单手 4/4  右手再砸":"单手 4/4  外展蓄力重砸";
            }else if(stroke==3 && maceAttack.atLastPose()){
                maceAttack.recallSwing();
            }
            return;
        }
        if(maceStage==3 && !maceAttack.rakingHaft() && maceAttack.firstSwingComplete()
                && nextMaceButton!=Button.SPECIAL && (nextMaceButton==Button.ATTACK || leftDown)){
            nextMaceButton=null;
            maceStage=FRONT_TRIPLE_FINISH;
            beginRightHandLift(maceAttack.hammerTarget(),1,true);
            lastInput="单手 4/4  右手连砸";
            return;
        }
        if(!maceAttack.readyToChain())return;
        boolean finisherQueued=nextMaceButton==Button.SPECIAL;
        if (maceStage==3 && maceAttack.rakingHaft()) {
            ShipAPI target=maceAttack.hammerTarget();
            WolfClawStrike cut=maceAttack;
            cut.cancel();
            maceAttack=clip("mace-rake-follow.json");
            maceAttack.continueRake(cut,target);
            lastInput="单手 3/4  转身挥锤";
        } else if(maceStage==3 && finisherQueued){
            beginTwoHandMace(maceAttack.hammerTarget());
        }else if(maceStage<=2 && (finisherQueued || nextMaceButton==Button.ATTACK || leftDown)){
            // A left click advances one stage. A right click reserves the finisher through the thrust.
            if(!finisherQueued) nextMaceButton=null;
            ShipAPI target=maceAttack.hammerTarget();
            maceAttack.cancel();
            maceStage++;
            maceAttack=clip(maceStage==2 ? "mace-right-spin.json" : "mace-haft-rake.json");
            maceAttack.beginFrontSwing(null,target,maceStage==2);
            lastInput=maceStage==2 ? "单手 2/4  回旋重锤" : "单手 3/4  锤柄穿刺侧划";
        }else if(maceAttack.atLastPose()){
            finishMaceCombo();
        }
    }

    private void cancelBodyAttack() {
        if(approach!=null)approach.stop();
        arrivedTarget=null;
        stopMaceAttack();
        if(playingCannon())cannon.cancel();
        counterDirection = null;
        stopParry();
        cancelCast();
        endChain();
        combat.interrupt();
        if (strike.active()) {
            strike.cancel();
            updateBody();
        }
    }

    private void interruptForManeuver() {
        WolfTailBlade.Flight pending=nextTailCommand;
        if (pending==null && (castQueued || (casting() && !castReleased))) pending=castFlight;
        cancelBodyAttack();
        nextTailCommand=pending;
    }

    private void emergencyEvade(Direction direction) {
        stopBurst();
        interruptForManeuver();
        String file = switch(direction) {
            case FRONT -> "evade-front.json";
            case BACK -> "evade-back.json";
            case LEFT -> "evade-left.json";
            case RIGHT -> "evade-right.json";
            default -> throw new IllegalArgumentException(direction.toString());
        };
        if (evadePose != null) evadePose.cancel();
        WolfClawStrike previous = visiblePose();
        evadePose = movementClip(file);
        Vector2f forward = WolfGrip.rotate(100f,0f,pilot.getFacing());
        evadePose.lookAt(pilot.getLocation().x+forward.x,pilot.getLocation().y+forward.y);
        evadePose.begin();
        evadePose.enterCarryFrom(previous);
        beginEmergencyBurst(direction);
        lastInput = "紧急闪避";
        updateBody();
    }

    private void beginEmergencyBurst(Direction direction) {
        WolfSound.BOOST.play(pilot);
        evadeForward = direction.forward;
        burstAxis.set(WolfGrip.rotate(direction.forward, direction.left, pilot.getFacing()));
        opposingEvadeVelocity = Math.min(0f, Vector2f.dot(pilot.getVelocity(), burstAxis));
        evading = true;
        burstRemaining = EVADE_DURATION;
        burstSpeed = EVADE_PEAK_SPEED;
        cooldown = EMERGENCY_COOLDOWN;
        applyBurst(0f);
    }

    private void stopBurst() {
        if(hammerDrive!=null)hammerDrive.stop();
        setSprint(false);
        if (evading || burstRemaining > 0f || applied.lengthSquared() > 0f) {
            removeAppliedBurst(pilot.getVelocity());
            applied.set(0f, 0f);
        }
        if (pilot != null) {
            pilot.removeCustomData(WolfBackpack.BOOST);
            pilot.getMutableStats().getMaxSpeed().unmodify(CONTROLLER);
        }
        burstRemaining = 0f;
        evading = false;
    }

    // Cancel only momentum that conflicts with the player's travel direction.
    // Positive speed along the requested axis still comes from the ship's own thrusters.
    private void brakeManualMotion(float dt, int forward, int strafe, int turn, boolean mouseAim) {
        if (evading || strike.active() || (parry.active() && !parry.maceActive()) || playingCannon() || casting() || combat.hasBodyMove()) {
            manualTravel = manualTurn = false;
            return;
        }
        if (dt <= 0f) return;
        float omega = pilot.getAngularVelocity();
        if (!mouseAim && (turn * omega < 0f || (turn == 0 && manualTurn))) {
            float counter = Math.min(Math.abs(omega), 2.4f * pilot.getTurnAcceleration() * dt);
            pilot.setAngularVelocity(omega - Math.copySign(counter, omega));
        }
        manualTurn = !mouseAim && (turn != 0 || (manualTurn && Math.abs(pilot.getAngularVelocity()) > .1f));

        boolean thrust = forward != 0 || strafe != 0;
        if (!thrust && !manualTravel) return;
        Vector2f velocity = pilot.getVelocity();
        float unwantedX = velocity.x, unwantedY = velocity.y;
        if (thrust) {
            double heading = Math.toRadians(pilot.getFacing());
            float cos = (float)Math.cos(heading), sin = (float)Math.sin(heading);
            if (parry.maceActive()) {
                // Keep the brace's lateral momentum independent of its slow forward throttle.
                float ahead = cos*velocity.x + sin*velocity.y;
                float sideways = -sin*velocity.x + cos*velocity.y;
                float keepAhead = forward > 0 ? Math.max(0f, Math.min(ahead, GUARD_FORWARD_FRACTION*pilot.getMaxSpeed())) : 0f;
                float keepSide = strafe * Math.max(0f, strafe*sideways);
                unwantedX -= cos*keepAhead - sin*keepSide;
                unwantedY -= sin*keepAhead + cos*keepSide;
            } else {
                float invLength = 1f / (float)Math.hypot(forward, strafe);
                float x = (forward*cos - strafe*sin) * invLength;
                float y = (forward*sin + strafe*cos) * invLength;
                float along = Math.max(0f, x*velocity.x + y*velocity.y);
                unwantedX -= along*x;
                unwantedY -= along*y;
            }
        }
        float speed = (float)Math.hypot(unwantedX, unwantedY);
        if (speed > 0f) {
            float damping = (float)-Math.expm1(-dt * (1f / .085f));
            float fraction = Math.min(damping, 3f * pilot.getDeceleration() * dt / speed);
            if (speed < .5f) fraction = 1f;
            velocity.translate(-unwantedX * fraction, -unwantedY * fraction);
        }
        manualTravel = thrust || velocity.lengthSquared() > 0f;
    }

    // The stock hold-to-strafe binding polls Shift even after the sprint event is consumed.
    // If it disabled native mouse steering, issue the turn and suppress conflicting A/D yaw.
    private int sprintMouseTurnCommand() {
        Vector2f cursor = pilot.getMouseTarget();
        Vector2f origin = pilot.getLocation();
        if (cursor == null) return 0;
        float dx = cursor.x - origin.x, dy = cursor.y - origin.y;
        if (dx * dx + dy * dy <= 1f) return 0;
        double desired = Math.toDegrees(Math.atan2(dy, dx));
        double error = Math.IEEEremainder(desired - pilot.getFacing(), 360.0);
        float omega = pilot.getAngularVelocity();
        float decel = pilot.getEngineController().getTurnDeceleration();
        if (decel <= 0f) return 0;
        double stoppingAngle = omega * Math.abs(omega) / (2.0 * decel);
        double stopError = Math.IEEEremainder(error - stoppingAngle, 360.0);
        if (Math.abs(stopError) <= 1.0) return 0;
        // Brake before overshooting, including on a change of mouse direction.
        int toward = error >= 0.0 ? 1 : -1;
        return toward * stoppingAngle > Math.abs(error) ? -toward : toward;
    }

    private void movement(float amount) {
        if ((maceAttack!=null && !maceAttack.recallingSwing())) {
            // The active hammer clip submits the three native flight axes once this frame.
            manualTravel=manualTurn=false;
            setSprint(false);
            return;
        }
        if (stage!=null || strike.drivingRush()) {
            manualTravel = manualTurn = false;
            setSprint(false);
            axisCommand(0, ShipCommand.ACCELERATE, ShipCommand.ACCELERATE_BACKWARDS);
            axisCommand(0, ShipCommand.STRAFE_LEFT, ShipCommand.STRAFE_RIGHT);
            axisCommand(0, ShipCommand.TURN_LEFT, ShipCommand.TURN_RIGHT);
            return;
        }
        boolean shiftDown=inputHeld(Keyboard.KEY_LSHIFT) || inputHeld(Keyboard.KEY_RSHIFT);
        boolean maceGuard = parry.maceActive();
        boolean creep = maceGuard && shiftDown && !evading && !parry.settling();
        int forward = parry.active() ? (creep ? 1 : 0) : travelAxis(Keyboard.KEY_W, Keyboard.KEY_S);
        int turn = travelAxis(Keyboard.KEY_A, Keyboard.KEY_D);
        int strafe = travelAxis(Keyboard.KEY_Q, Keyboard.KEY_E);
        if (strike.approaching() && turn == (leftRakes ? 1 : -1)) {
            turn = 0;
        }
        boolean nativeMouse = mouseTurning();
        boolean trackTarget = !maceGuard && WolfAim.facingTarget(pilot)!=null;
        if (!shiftDown || Global.getSettings().isStrafeKeyAToggle()) travelMouseTurn = nativeMouse;
        boolean mouseAim=travelMouseTurn || trackTarget;
        if (mouseAim) strafe = Integer.signum(strafe + turn);
        setSprint(shiftDown && !evading && !parry.active() && stage==null && !strike.active()
                && !casting() && !playingCannon() && !combat.hasBodyMove());
        if (sprinting && forward==0 && strafe==0) forward=1;
        brakeManualMotion(amount, forward, strafe, turn, mouseAim);
        // Limit only forward thrust. The side thrusters retain full authority even with Shift held.
        if (creep) {
            double heading = Math.toRadians(pilot.getFacing());
            Vector2f velocity = pilot.getVelocity();
            double ahead = velocity.x * Math.cos(heading) + velocity.y * Math.sin(heading);
            if (ahead >= GUARD_FORWARD_FRACTION * pilot.getMaxSpeed()) forward = 0;
        }
        legCommand = forward;
        axisCommand(forward, ShipCommand.ACCELERATE, ShipCommand.ACCELERATE_BACKWARDS);
        if(!mouseAim)axisCommand(turn, ShipCommand.TURN_LEFT, ShipCommand.TURN_RIGHT);
        else if (maceGuard || (sprinting && !trackTarget && !nativeMouse))
            axisCommand(sprintMouseTurnCommand(), ShipCommand.TURN_LEFT, ShipCommand.TURN_RIGHT);
        axisCommand(strafe, ShipCommand.STRAFE_LEFT, ShipCommand.STRAFE_RIGHT);
        advanceBurst(amount);
    }

    private void advanceBurst(float amount) {
        if (evading) {
            if (burstRemaining <= 0f) { stopBurst(); return; }
            if (amount <= 0f) return;
            float from = EVADE_DURATION - burstRemaining;
            burstRemaining = Math.max(0f, burstRemaining - amount);
            float to = EVADE_DURATION - burstRemaining;
            float turn = evadeRise(to) - evadeRise(from);
            pilot.getVelocity().translate(-opposingEvadeVelocity*turn*burstAxis.x, -opposingEvadeVelocity*turn*burstAxis.y);
            float distance = evadeTravel(to) - evadeTravel(from);
            applyBurst(distance / amount);
            return;
        }

    }

    private static float evadeRise(float time) {
        float u = Math.min(1f, time * (1f / EVADE_RISE));
        return u*u*(3f - 2f*u);
    }

    // Integral of smoothstep velocity. Use distance between timestamps so the
    // same thrust and braking curve is applied at different simulation steps.
    static float evadeTravel(float time) {
        float rise = speedRampDistance(time, EVADE_RISE, 0f, EVADE_PEAK_SPEED);
        float coast = speedRampDistance(time - EVADE_RISE, EVADE_BRAKE - EVADE_RISE, EVADE_PEAK_SPEED, EVADE_BRAKE_SPEED);
        float braking = speedRampDistance(time - EVADE_BRAKE, EVADE_DURATION - EVADE_BRAKE, EVADE_BRAKE_SPEED, 0f);
        return rise + coast + braking;
    }

    private static float speedRampDistance(float time, float duration, float from, float to) {
        float u = Math.max(0f, Math.min(1f, time / duration));
        return duration * (from*u + (to-from)*u*u*u*(1f - .5f*u));
    }

    private void applyBurst(float speed) {
        pilot.getMutableStats().getMaxSpeed().modifyFlat(CONTROLLER, burstSpeed);
        Vector2f velocity = pilot.getVelocity();
        removeAppliedBurst(velocity);
        applied.set(burstAxis.x*speed, burstAxis.y*speed);
        Vector2f.add(velocity, applied, velocity);
    }

    private void removeAppliedBurst(Vector2f velocity) {
        if (!evading) {
            Vector2f.sub(velocity, applied, velocity);
            return;
        }
        // Engine drag and contact can consume thrust before the next tick.
        float remaining = Math.min(Vector2f.dot(applied, burstAxis), Math.max(0f, Vector2f.dot(velocity, burstAxis)));
        velocity.translate(-remaining*burstAxis.x, -remaining*burstAxis.y);
    }

    private void axisCommand(int value, ShipCommand positive, ShipCommand negative) {
        if (value > 0) pilot.giveCommand(positive, null, 0); else pilot.blockCommandForOneFrame(positive);
        if (value < 0) pilot.giveCommand(negative, null, 0); else pilot.blockCommandForOneFrame(negative);
    }

    private void guardWeapons() {
        if (styleGroups != null) styleGroups.select(combat.style() == Style.MACE);
        else pilot.blockCommandForOneFrame(ShipCommand.SELECT_GROUP);
        pilot.blockCommandForOneFrame(ShipCommand.TOGGLE_AUTOFIRE);
        pilot.blockCommandForOneFrame(ShipCommand.FIRE);
        pilot.blockCommandForOneFrame(ShipCommand.USE_SELECTED_GROUP);
        pilot.blockCommandForOneFrame(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK);
        pilot.setHoldFireOneFrame(true);
        for (WeaponAPI weapon : pilot.getAllWeapons()) weapon.setForceNoFireOneFrame(true);
    }

    private static final String[] STYLE_NAMES = {"待机", "近身格斗", "远程炮击", "持械打击"};
    private void stopStrike() {
        stopMaceAttack();
        if(playingCannon())cannon.cancel();
        counterDirection = null;
        stopParry();
        cancelCast();
        endChain();
        if (!strike.active()) return;
        strike.cancel();
        updateBody();
    }

    private boolean carryingMace() {
        return combat.style()==Style.MACE && maceReady!=null && maceReady.atLastPose() && !thrown.loose();
    }

    private WolfClawStrike movementClip(String file) {
        return clip(carryingMace() ? "mace-" + file : file);
    }

    private WolfClawStrike heldMacePose(){
        return maceSprintWeight>0f && carryingMace() ? maceSprint : maceReady;
    }

    private void advanceMaceSprint(float dt, boolean boosting, boolean advancing) {
        if (!carryingMace() || maceAttack!=null || maceReady.returningToGrip() || casting() || evading || parry.active()
                || playingCannon() || bodyDisabled || thrown.posing() || cableRush!=null) {
            maceSprintWeight=0f;
            return;
        }
        // Forward travel samples the early part of the same gesture as boost.
        float target=boosting ? 1f : advancing ? .36f : 0f;
        maceSprintWeight = target>maceSprintWeight ? Math.min(target,maceSprintWeight+dt * (1f / .19f))
                                                    : Math.max(target,maceSprintWeight-dt * 6.25f);
        if (maceSprintWeight > 0f) {
            if (maceSprint==null) maceSprint=WolfClawStrike.maceSprintRig(pilot,engine);
            maceSprint.sampleSprint(maceSprintWeight,dt);
        }
    }

    // Sample the whole action across clip changes. Travel and sustained guard are independent.
    boolean cameraAttackActive() {
        return maceAttack!=null || stage!=null || strike.active() || cableRush!=null ||
                playingCannon() || casting() || (thrown!=null &&
                (thrown.phase==WolfHammerThrow.Phase.WINDUP || thrown.phase==WolfHammerThrow.Phase.FOLLOW));
    }

    private WolfClawStrike visiblePose() {
        if(cableRush!=null && (cableRush.armed() || cableRush.posesArms()))return cableRush.rig;
        if(thrown!=null && thrown.posing() && throwRig!=null)return throwRig;
        if(parry!=null && parry.active())return parry.pose;
        if (playingCannon()) return cannon.currentPose();
        if (casting()) return tailGesture;
        if(evadePose!=null && evadePose.active())return evadePose;
        if(maceReady!=null && !strike.active())
            return maceAttack!=null ? maceAttack : heldMacePose();
        if(strike.active() || travel==null || !travel.active())return strike;
        return travel;
    }

    private void advanceTravel(float dt){
        boolean allowed=maceReady==null && !bodyDisabled && !evading && !strike.active() && stage==null
                && !casting() && !playingCannon() && !parry.active()
                && (combat.style()==Style.IDLE || combat.style()==Style.CLAW)
                && (pose.bodyKey().equals("wrist"));
        float forward=travelAxis(Keyboard.KEY_W,Keyboard.KEY_S);
        float left=travelAxis(Keyboard.KEY_Q,Keyboard.KEY_E);
        if(travelMouseTurn || WolfAim.facingTarget(pilot)!=null)left=Math.max(-1,Math.min(1,left+travelAxis(Keyboard.KEY_A,Keyboard.KEY_D)));
        float invLength = 1f / Math.max(1f, (float)Math.hypot(forward, left));
        float k=1f-(float)Math.exp(-dt * 6.25f);
        travelForward+=(forward * invLength-travelForward)*k;
        travelLeft+=(left * invLength-travelLeft)*k;
        float moving=Math.min(1f,(float)Math.hypot(travelForward,travelLeft));
        breathPhase=(breathPhase+dt*(2.35f+.50f*moving))%6.2831855f;
        if(!allowed){
            if(travel!=null && travel.active())travel.restTravel();
            travelWeight=0;
            return;
        }
        if(travel==null)travel=WolfClawStrike.travelRig(pilot,engine);
        travelWeight+=(1f-travelWeight)*(1f-(float)Math.exp(-dt * (1f / .12f)));
        travel.travelPose(travelForward,travelLeft,breathPhase,travelWeight,hands,pose,dt);
    }

    private void updateBody(){updateBody(0f);}

    private void updateBody(float dt) {
        if (!hands.swordMode() && !visiblePose().active() && pose.bodyKey().equals("wrist")) {
            if (travel == null) travel = WolfClawStrike.travelRig(pilot, engine);
            travel.travelPose(0f, 0f, breathPhase, 0f, hands, pose,dt);
        }
        WolfClawStrike visible=visiblePose();
        boolean articulated=hands.swordMode() || visible.active();
        if (!hands.swordMode()) {
            if (articulated) visible.advanceHead(dt);
            else head.advance(dt,pilot.getFacing(),false,0f);
        }
        boolean deployingTail=tail.active() && !articulated;
        String key = deployingTail ? "wireTailBody" : articulated ? "base" : pose.bodyKey();
        String category = articulated ? WolfClawStrike.ART : (pose.usesHandRig() ? WolfHands.ART : ART);
        if(!key.equals(spriteKey)){
            if(articulated)pilot.setSprite(category,key);else pilot.setSprite(head.flatSprite(key));
            pilot.getSpriteAPI().setCenter(92f,128f);
            spriteKey=key;
        }
        var outline=WolfArmorOutline.of(pilot);
        outline.base(articulated ? Global.getSettings().getSpriteName(category,key) : WolfHead.flatPath(key));
        hands.layout(outline);
        outline.commit();
    }
    private static final String[] DIR_NAMES = {"", "·前", "·后", "·左", "·右", "·左前", "·右前", "·左后", "·右后", "·左", "·右"};

    private WolfAim aimAttack(Style style, float projectileSpeed) {
        return aimAttack(style,projectileSpeed,Button.ATTACK);
    }
    private WolfAim aimAttack(Style style, float projectileSpeed, Button button) {
        if (projectileSpeed < 0f) {
            for (WeaponAPI weapon : pilot.getAllWeapons()) {
                if ("Moci_ASW_G_08_arm_left_gun".equals(weapon.getId()) || "Moci_ASW_G_08_arm_right_gun".equals(weapon.getId())) {
                    projectileSpeed = weapon.getProjectileSpeed();
                    break;
                }
            }
        }
        WolfAim aim = hasTarget(arrivedTarget) ? WolfAim.follow(pilot,arrivedTarget) : WolfAim.resolve(engine,pilot,projectileSpeed);
        arrivedTarget=null;
        attackStartFacing = pilot.getFacing();
        if(button==Button.ATTACK && style!=Style.MACE){
            if(style==Style.CLAW)strike.lookAt(aim.pointX,aim.pointY);
            pilot.setFacing(aim.heading);
            pilot.setAngularVelocity(0f);
        }
        lastAim = aim.target == null ? "自由瞄准" :
            (aim.source == WolfAim.Source.NATIVE_LOCK ? "原版锁定  " : "鼠标索敌  ") + aim.target.getHullSpec().getHullName();
        aimFeedbackTime = .8f;
        return aim;
    }

    private void showTrainingStep(int step, Style style, Button button, Direction direction) {
        String action = "近战";
        if (button == Button.SPECIAL) {
            action = direction == Direction.NEUTRAL ? "射击" : "远程派生待编排";
            if (direction == Direction.NEUTRAL) {
                pose.cannonGesture();
                for (WeaponAPI weapon : pilot.getAllWeapons()) {
                    if (!"Moci_ASW_G_08_arm_left_gun".equals(weapon.getId()) && !"Moci_ASW_G_08_arm_right_gun".equals(weapon.getId())) continue;
                    if (weapon.isDisabled() || weapon.getCooldownRemaining() > 0f) continue;
                    pilot.setHoldFireOneFrame(false);
                    weapon.setForceNoFireOneFrame(false);
                    weapon.setForceFireOneFrame(true);
                    break;
                }
            }
        } else if (combat.released()) {
            switch (direction) {
                case FRONT: action = "特殊派生·前冲"; break;
                case BACK: action = "特殊派生·闪电爪击重锤"; break;
                case LEFT: case RIGHT: action = "特殊派生·侧冲"; break;
                default: break;
            }
        }
        lastInput = "第" + step + "段  " + action + DIR_NAMES[direction.ordinal()];
    }

    private void advanceFrenzyFooting(float dt) {
        if (dt <= 0 || chainTarget == null || !chainTarget.isAlive() || chainTarget.isPhased()
                || !engine.isEntityInPlay(chainTarget)) return;
        Vector2f gap = Vector2f.sub(chainTarget.getLocation(), pilot.getLocation(), null);
        float clearance = (float)Math.sqrt(WolfAim.hullGapSquared(chainTarget, pilot.getLocation(),
                gap.lengthSquared(), chainTarget.getCollisionRadius()));

        float before = chaseTime * 4f;
        chaseTime = Math.min(.25f, chaseTime + dt);
        float after = chaseTime * 4f;
        float burst = 135f * (after*after*(3-2*after) - before*before*(3-2*before));
        float palmReach = 26f;
        float stride = Math.min(Math.max(0f, clearance - palmReach), Math.max(burst, 100f * dt));
        stride = Math.min(stride, Math.max(0f, Vector2f.dot(gap, frenzyAxis) - palmReach));
        // Chase on the entry bearing. Following the changing center bearing turns sideways slip into an orbit.
        pilot.getLocation().translate(frenzyAxis.x * stride, frenzyAxis.y * stride);
        float across = frenzyAxis.x * gap.y - frenzyAxis.y * gap.x;
        float correction = Math.max(-85f, Math.min(85f, across * 9f));
        Vector2f targetVelocity = chainTarget.getVelocity(), velocity = pilot.getVelocity();
        float brake = -(float)Math.expm1(-dt * (1f / .055f));
        float sidewaysSpeed = frenzyAxis.x * (velocity.y - targetVelocity.y)
                            - frenzyAxis.y * (velocity.x - targetVelocity.x);
        float adjustment = brake * (correction - sidewaysSpeed);
        velocity.translate(-frenzyAxis.y * adjustment, frenzyAxis.x * adjustment);

        float bearing = (float)Math.toDegrees(Math.atan2(gap.y, gap.x));
        float turn = (bearing - pilot.getFacing() + 540f) % 360f - 180f;
        float limit = 560f * dt;
        pilot.setFacing(pilot.getFacing() + Math.max(-limit, Math.min(limit, turn)));
    }

    @Override public void advance(float amount, List<InputEventAPI> events) {
        if (!syncPilot()) return;
        reconcileMovementKeys();
        if (hands.swordMode()) {
            if (hud == null || !hud.available())
                engine.maintainStatusForPlayerShip(CONTROLLER, null, "巨剑  3",
                        hands.sword.playing() ? hands.sword.guidePage().title : "W S A/D | 左键 右键", false);
            guardWeapons();
            if (!bodyDisabled && !hands.sword.playing()) movement(amount);
            hands.sword.advance(amount);
        } else {
            legCommand = bodyDisabled ? 0 : axis(Keyboard.KEY_W, Keyboard.KEY_S);
            Vector2f location = pilot.getLocation();
            float x = location.x, y = location.y;
            double bearing = Math.toRadians(pilot.getFacing());
            advancePilot(amount);
            travelLegs.moved((float)((location.x-x)*Math.cos(bearing) + (location.y-y)*Math.sin(bearing)));
            travelLegs.advance(amount, legCommand);
        }
        updateBody(engine.isPaused() ? 0f : amount);
        updateGuide(amount);
    }

    private boolean showGuide() {
        if (pilot == null || engine.getPlayerShip() != pilot || !pilot.isAlive() || pilot.isHulk()
                || engine.isCombatOver() || !engine.isEntityInPlay(pilot)
                || !engine.isUIShowingHUD() || engine.isUIShowingDialog()) return false;
        CombatUIAPI ui = engine.getCombatUI();
        return ui != null && !ui.isAutopilotOn() && !ui.isShowingCommandUI() && !ui.isShowingDeploymentDialog();
    }

    @Override public void renderInUICoords(ViewportAPI viewport) {
        if (guide.current.page == null || !showGuide()) return;
        if (hud == null) hud = new WolfComboHud();
        if (hud.available()) hud.draw(guide);
    }

    private Page macePage() {
        boolean booked = nextMaceButton == Button.SPECIAL;
        return switch (maceStage) {
            case 1 -> booked ? Page.BOOK_ONE : Page.ONE;
            case 2 -> booked ? Page.BOOK_TWO : Page.TWO;
            case 3 -> maceAttack.rakingHaft() ? (booked ? Page.BOOK_THREE : Page.THREE)
                    : (booked ? Page.BOOK_RAKE : Page.RAKE);
            case 4 -> Page.FINISH_ONE;
            case 5 -> Page.FINISH_TWO;
            case FRONT_TRIPLE_FINISH -> switch (maceAttack.rightHandStroke()) {
                case 1 -> Page.FOUR;
                case 2 -> Page.LIFT;
                default -> Page.SLAM;
            };
            case 7 -> Page.CHASE_1;
            case 8 -> Page.CHASE_2;
            case 9 -> Page.CHASE_3;
            case 10 -> Page.CHASE_4;
            case 11 -> Page.CHASE_5;
            case 12 -> Page.CHASE_6;
            case 13 -> Page.CHASE_7;
            case 14 -> Page.CHASE_8;
            case RIGHT_OPEN -> Page.HEAVY_ONE;
            case RIGHT_CHARGE -> Page.HEAVY_TWO;
            case RIGHT_SPIN -> Page.HEAVY_THREE;
            default -> Page.RECOVERY;
        };
    }

    private Page clawPage() {
        return switch (stage) {
            case OPEN -> Page.RUSH;
            case LEFT_GRIP, RIGHT_GRIP -> Page.CROSS;
            case FRENZY -> switch (extraCycles) {
                case 0 -> Page.FRENZY;
                case 1 -> Page.EXTRA_ONE;
                case 2 -> Page.EXTRA_TWO;
                default -> Page.EXTRA_THREE;
            };
            case FINISH -> Page.RIP;
            case POUNCE -> Page.POUNCE;
            case SWEEP -> Page.SWEEP;
            case BEAT -> Page.GRIP;
            case DISMANTLE -> Page.TEAR;
        };
    }

    private Page guidePage() {
        if (bodyDisabled) return Page.DISABLED;
        if (hands.swordMode()) return hands.sword.guidePage();
        if (approach.target != null) return Page.APPROACH;
        if (cableRush != null) return cableRush.armed() ? Page.TETHER : Page.HOOK;
        if (evading) return Page.EVADE;
        if (parry.active()) return parry.maceActive() ? Page.GUARD : Page.PARRY;
        if (playingCannon()) return cannon.guidePage();
        if (casting()) return Page.CAST;
        if (thrown.posing()) return switch (thrown.phase) {
            case WINDUP, FOLLOW -> Page.THROW;
            case REACH, DRAW -> Page.CATCH;
            default -> Page.FETCH;
        };
        if (maceAttack != null) return maceAttack.recallingSwing() ? Page.RECOVERY : macePage();
        if (cannonClaw != null) return switch (cannonClaw) {
            case OPEN -> Page.BURST;
            case LEFT_BURST, RIGHT_BURST, CHASE -> Page.CHARGING;
            case CUT, VOLLEY -> Page.CLOSE;
            case CAST, FINISH -> Page.CUT;
        };
        if (strike.missed() || strike.missedRush()) return Page.MISSED;
        if (stage != null) return clawPage();
        if (strike.active()) return Page.CLAW_LOOP;
        if (thrown.loose()) return thrown.retrieving || cableQueued ? Page.FETCH : Page.LOOSE;
        if (!pose.ready(combat.style())) return Page.CHANGE;
        return combat.style() == Style.MACE ? Page.MACE : Page.CLAW;
    }

    // 原版锁定已在 syncPilot 校验。仅需要展示带条件的起手时检查鼠标吸附，
    // 不调用会改变锁定、触发瞄准反馈或随机挑选拆件的动作入口。
    private int guideTarget(float amount) {
        ShipAPI target = guideLock;
        if (target == null) {
            cursorRefresh -= amount;
            if (cursorRefresh <= 0f) {
                Vector2f cursor = pilot.getMouseTarget();
                cursorTarget = cursor == null ? null : WolfAim.pick(engine, pilot, cursor,
                        engine.getViewport().convertScreenWidthToWorldWidth(WolfAim.SNAP_PIXELS));
                cursorRefresh = .065f;
            }
            target = cursorTarget;
        } else cursorRefresh = 0f;
        if (!hasTarget(target)) return 0;
        if (inspected != target) {
            inspected = target;
            smallTarget = !target.isStation() && !target.isStationModule() &&
                    (target.isFighter() || target.isFrigate() || new WolfMounts(target).mobileSuit);
        }
        return WolfComboGuide.TARGET | (smallTarget ? WolfComboGuide.LIGHT : 0);
    }

    private Key directionKey() {
        return switch (clickedAttack()) {
            case FRONT -> Key.W_LEFT;
            case BACK -> Key.S_LEFT;
            case LEFT, RIGHT -> Key.SIDE_LEFT;
            default -> null;
        };
    }

    private void updateGuide(float dt) {
        if (!showGuide()) { guide.reset(); return; }
        int flags = hands.swordMode() ? WolfComboGuide.SWORD_MODE
                : combat.style() == Style.MACE ? WolfComboGuide.MACE_MODE : 0;
        if (combat.released()) flags |= WolfComboGuide.RELEASED;
        if (WolfArmaments.giant(pilot)) flags |= WolfComboGuide.GIANT;
        if (tail.readyForCast()) flags |= WolfComboGuide.TAIL;
        WolfShieldContest hold = WolfShieldContest.of(pilot);
        Page page = hold != null && !hold.done ? Page.CONTEST : guidePage();
        if (page == Page.MACE || page == Page.CLAW || page == Page.GUARD || page == Page.CAST)
            flags |= guideTarget(dt);
        if (page == Page.TETHER && cableRush.tow == WolfCableRush.Tow.WINCH) flags |= WolfComboGuide.LIGHT;
        if (page == Page.LOOSE && thrown.followTarget() != null) flags |= WolfComboGuide.CHASE;

        float rate = 1f + WolfLimitRelease.CADENCE * WolfLimitRelease.level(pilot);
        float seconds = 0f;
        Key queued = null;
        if (page == Page.CONTEST) {
            seconds = hold.clickRemaining();
            if (leftDown) queued = Key.LEFT;
        } else if (page == Page.MACE && throwHold >= 0f) {
            flags |= WolfComboGuide.HOLDING;
            queued = Key.ONE_HELD;
            seconds = THROW_HOLD_SECONDS - throwHold;
        } else if (page == Page.GUARD) {
            seconds = guardGrace;
            if (parry.settling()) flags |= WolfComboGuide.NO_LINK;
        } else if (page == Page.EVADE && combat.style() != Style.MACE) {
            seconds = burstRemaining;
        } else if (page == Page.ONE || page == Page.TWO || page == Page.THREE || page == Page.RAKE) {
            boolean linked = leftDown || nextMaceButton == Button.ATTACK;
            if (nextMaceButton == Button.ATTACK) queued = Key.LEFT;
            seconds = maceAttack.maceInputSeconds(linked, maceStage == 3) / rate;
        } else if (page == Page.GUNS || page == Page.GUN_TAIL) {
            if (cannonInput) {
                boolean link = clickedAttack() == Direction.BACK && (cannonNext || rightDown);
                if (link) queued = Key.S_RIGHT;
                seconds = cannon.currentPose().inputSeconds(link || counterDirection != null, false, false) / rate;
            } else flags |= WolfComboGuide.NO_LINK;
        } else if (page == Page.CAST) {
            if (castFollowup != null || nextSegmentQueued) queued = directionKey();
            if (stage != null && (!continueAfterCast || !hasTarget(chainTarget))) flags |= WolfComboGuide.NO_LINK;
            else {
                if (stage != null) flags |= switch (stage.segment) {
                    case 1 -> WolfComboGuide.CAST_FIRST;
                    case 2 -> WolfComboGuide.CAST_SECOND;
                    case 3 -> WolfComboGuide.CAST_THIRD;
                    default -> 0;
                };
                seconds = tailGesture.inputSeconds(castLinked(), false, false) / rate;
            }
        } else if (page == Page.CLAW_LOOP) {
            boolean repeat = combat.bufferedAttack() == Direction.NEUTRAL;
            if (repeat) queued = Key.LEFT;
            seconds = strike.inputSeconds(true, false, true) / rate;
            if (castQueued || seconds <= WolfCombat.CHORD_SECONDS) {
                flags |= WolfComboGuide.NO_LINK;
                seconds = 0f;
            } else if (seconds > WolfCombat.BUFFER_SECONDS) {
                flags |= WolfComboGuide.TOO_EARLY;
                seconds = 0f;
                queued = null;
            } else seconds -= WolfCombat.CHORD_SECONDS;
        } else if (stage != null && cannonClaw == null && page != Page.MISSED) {
            boolean frenzy = stage == Stage.FRENZY;
            boolean linked = castQueued || stage == Stage.LEFT_GRIP || nextSegmentQueued || leftDown
                    || frenzy && cyclesPlayed < 1 + extraCycles;
            if (nextSegmentQueued) queued = directionKey();
            if (stage == Stage.RIGHT_GRIP) flags |= WolfComboGuide.SECOND_HAND;
            if (!hasTarget(chainTarget) && !hasTarget(strike.rushTarget()) && !hasTarget(strike.heldTarget())) {
                flags |= WolfComboGuide.NO_LINK;
            } else {
                seconds = strike.inputSeconds(linked, stage == Stage.BEAT, false) / rate;
                if (frenzy) seconds = (seconds + Math.max(0, 1 + extraCycles - cyclesPlayed)
                        * strike.cycleDuration() / rate) * (1f / 1.30f);
            }
        }
        guide.show(page, flags, queued, seconds, dt);
    }

    private void advanceThrown(float dt){
        if(thrown.phase==WolfHammerThrow.Phase.HELD)return;
        boolean free=!evading && !parry.active() && !playingCannon() && !casting() && !castQueued
                && stage==null && !strike.active() && !combat.hasBodyMove();
        if(throwRig==null)throwRig=clip("mace-throw.json");
        boolean wasLoose=thrown.loose();
        thrown.animate(dt,throwRig,free && (cableRush==null || cableRush.canCatch()),cableRush!=null);
        if(wasLoose!=thrown.loose()){
            boolean armed=!thrown.loose();
            combat.interrupt();
            combat.select(armed?Style.MACE:Style.CLAW);
            if(armed){
                holdHammer();
                lastInput="已握住锤柄";
            }else{
                if(maceReady!=null)maceReady.cancel();
                maceReady=null;
                pilot.removeCustomData("moci.wolf.armed");
                lastInput="战锤已投出";
            }
            if(styleGroups!=null){styleGroups.available(armed);styleGroups.select(armed);}
        }
    }

    private void advancePilot(float amount) {
        float rate = 1f + WolfLimitRelease.CADENCE*WolfLimitRelease.level(pilot);
        float attackTime = amount*rate;
        if(combat.style()==Style.MACE && WolfMaceGuard.broken(pilot)){
            stopParry();
            counterDirection=null;
            nextMaceButton=null;
            combat.interrupt();
            combat.select(Style.CLAW);
            if(maceReady!=null)maceReady.cancel();
            maceReady=null;
            pilot.removeCustomData("moci.wolf.armed");
            if(styleGroups!=null)styleGroups.available(false);
            lastInput="战锤损毁";
        }
        if(approach.target!=null){
            if(!approach.canContinue()){
                approach.stop();combat.clearInput();
            }else if(approach.advance(amount)){
                setSprint(false);
                if(maceReady!=null && maceAttack==null)maceReady.advanceMaceEquip(amount);
                else advanceTravel(amount);
                advanceMaceSprint(amount, Boolean.TRUE.equals(pilot.getCustomData().get(WolfLimitApproach.BURN)), false);
                return;
            }else{
                arrivedTarget=approach.target;approach.stop();
            }
        }
        advanceThrowHold(amount);
        hammerDrive.advance(amount);
        guardWeapons();
        if(cableRush!=null){
            pilot.blockCommandForOneFrame(ShipCommand.TURN_LEFT);
            pilot.blockCommandForOneFrame(ShipCommand.TURN_RIGHT);
            var rush=cableRush;
            advanceThrown(amount);
            if(!rush.advance(amount)){
                releaseRush();
                if(rush.finished && rush.armed()){
                    rush.rig.releaseCableWindup();
                    lastInput="牵引旋身锤  主击";
                }else if(rush.finished && maceReady!=null){
                    maceAttack=clip("mace-right-spin.json");
                    maceAttack.takeHammerFrom(throwRig,rush.target);
                    maceAttack.lightPhase(WolfHammerSwing.TETHER_FINISH);maceStage=14;
                    lastInput="尾刃追锤  旋身截击";
                }
            }
            return;
        }
        throwSteering();
        ShipAPI facingTarget=WolfAim.facingTarget(pilot);
        if(cannonClaw==null && facingTarget!=null && !bodyDisabled && maceAttack==null && !parry.maceActive()) {
            pilot.setFacing(WolfAim.bearingTo(pilot,facingTarget));
            pilot.setAngularVelocity(0f);
        }
        if (parry.maceActive() && !parry.settling() && guardGrace > 0f) {
            guardGrace = Math.max(0f, guardGrace - amount);
            if (guardGrace == 0f) {
                parry.release();
                lastInput = "";
            }
        }
        tapWindow -= amount; cooldown = Math.max(0f, cooldown-amount);
        if (evadePose != null) {
            if (strike.active()) evadePose.cancel();
            else evadePose.advance(amount, () -> {}, () -> false);
            if (!evadePose.active()) evadePose = null;
        }
        boolean urgent=thrown.needsRecovery();
        if(urgent || (cableQueued && !bodyDisabled)){
            if(!thrown.loose())cableQueued=false;
            else if(tail.fetchHammer(thrown,urgent)){
                cableQueued=false;nextTailCommand=null;
                if(castQueued || (casting() && !castReleased))cancelCast();
                lastInput=urgent?"投锤落空  尾刃急收":"尾刃回收战锤";
            }
        }
        if (bodyDisabled) {
            advanceBurst(amount);
            if(parry.active())parry.advance(amount);
            return;
        }
        WolfShieldContest hold=WolfShieldContest.of(pilot);
        if(hold!=null && !hold.done){
            setSprint(false);manualTravel=manualTurn=false;
            if(hold.wantsBlade && hold.bladeRetry<=0 && tail.readyForCast()){
                hold.wantsBlade=!tail.fireThroughGap(hold);hold.bladeRetry=.10f;
            }
        }else movement(amount);
        if (counterDirection != null) {
            if (counterTime <= 0f) counterDirection = null;
            else if (!evading && !parry.active() && stage==null && !playingCannon() && !casting()) {
                if(combat.style()==Style.CANNON || combat.style()==Style.IDLE)combat.select(Style.CLAW);
                combat.press(Button.ATTACK, counterDirection);
                counterDirection = null;
            } else counterTime -= amount;
        }
        Style style = combat.style();
        if (strike.active() && style != Style.CLAW) {
            stopStrike();
            combat.interrupt();
        }
        advanceThrown(amount);
        style=combat.style();
        pose.advance(amount, style);
        if (maceAttack != null && maceAttack.recallingSwing()) {
            if (maceAttack.advanceSwingRecall(attackTime)) {
                if(style==Style.MACE)finishMaceCombo();
                else {
                    stopMaceAttack();
                    lastInput="";
                }
            }
        } else if (style != Style.MACE && maceReady != null) {
            maceReady.cancel();
            maceReady = null;
            pilot.removeCustomData("moci.wolf.armed");
        } else if (style==Style.MACE && maceReady!=null) {
            if(maceAttack==null)maceReady.advanceMaceEquip(amount);
            else advanceMaceCombo(attackTime);
        }
        advanceMaceSprint(amount, sprinting, travelAxis(Keyboard.KEY_W,Keyboard.KEY_S)>0);
        advanceTravel(amount);
        if(cannonClaw==null && nextTailCommand!=null && tail.readyForCast() && !casting() && !castQueued &&
                !parry.active() && !evading && !playingCannon()){
            requestCast(nextTailCommand);
            nextTailCommand=null;
        }
        aimFeedbackTime -= amount;
        if(parry.active()){
            parry.advance(amount,counterDirection!=null);
            if(parry.active() && !parry.maceActive())
                engine.maintainStatusForPlayerShip(CONTROLLER+".parry",null,"偏折炮弹",parry.side==0?"左臂架防":"右臂架防",false);
            return;
        }
        if (playingCannon()) {
            boolean chain=cannonInput && cannon.canContinue() && clickedAttack()==Direction.BACK && (cannonNext || rightDown);
            cannon.advance(attackTime,chain || counterDirection!=null);
            if(cannonInput && !cannon.active()){
                if(clickedAttack()==Direction.BACK && (cannonNext || rightDown) && cannon.continueInput())cannonNext=false;
                else cannonInput=cannonNext=false;
            }
            return;
        }
        if (casting()) {
            advanceCast(attackTime);
            return;
        }
        if (strike.active()) {
            WolfAim gaze = WolfAim.resolve(engine, pilot, 0f);
            strike.lookAt(gaze.pointX, gaze.pointY);
        }
        if(cannonClaw!=null){advanceCannonClaw(amount,attackTime);return;}
        if (stage == Stage.FRENZY) advanceFrenzyFooting(amount);
        boolean hadStrike = strike.active();
        float playback = stage == Stage.FRENZY ? attackTime * 1.30f : attackTime;
        if (stage == Stage.BEAT && strike.grappling()) strike.advanceGripBeat(attackTime,castQueued || nextSegmentQueued || leftDown);
        else {
            boolean link=castQueued || (stage==null ? combat.bufferedAttack()!=null :
                    stage==Stage.LEFT_GRIP || nextSegmentQueued || leftDown || stage==Stage.FRENZY && cyclesPlayed<1+extraCycles);
            float linked=strike.linkedStep(playback,link);
            if(stage==null)combat.advanceSweepRecovery(linked-playback);
            strike.advance(playback,linked, () -> {
                if(stage==null && !strike.assistingSweep())aimAttack(Style.CLAW, 0f);
                lastInput = "第一段连击  左爪";
            }, () -> {
                if(stage==Stage.FRENZY){
                    if(cyclesPlayed>=1+extraCycles)return false;
                    cyclesPlayed++;
                    return true;
                }
                if (castQueued || !combat.consumeClawRepeat(strike.cycleDuration())) return false;
                if(!strike.assistingSweep())aimAttack(Style.CLAW, 0f);
                lastInput = "第一段连击  右爪";
                return true;
            });
        }
        if(shieldFrenzy && stage==Stage.OPEN && strike.toreShield() && hasTarget(chainTarget)){
            strike.cancel();
            beginStage(Stage.FRENZY,WolfAim.follow(pilot,chainTarget));
        } else if (stage == Stage.BEAT && strike.grappling() && strike.timeToGripFinish() <= .000001f) {
            nextStage();
        } else if(hadStrike && !strike.active()){
            if(stage!=null)nextStage();
            else if (castQueued) beginCast(false);
            else combat.finishGrapple();
        }
        if (!casting()) {
            boolean waitBoundary = castQueued && (combat.hasBodyMove() || strike.active());
            boolean ready=style==Style.MACE ? maceReady!=null && maceReady.atLastPose()
                    && (maceAttack==null || !maceAttack.recallingSwing()) : maceReady==null && pose.ready(style);
            combat.advance(amount, ready && !waitBoundary && !thrown.posing(),rate);
            if (castQueued && !strike.active() && !combat.hasBodyMove()) beginCast(false);
        }
        if (strike.missed()) lastInput = "抓空收势";
        if (strike.grappling()) lastInput = leftRakes ? "右手抓握·左爪追击" : "左手抓握·右爪追击";
        if (strike.firing()) lastInput = "双炮回正·交替追射";
        if (strike.finishing()) lastInput = strike.finisherLabel();
        if (aimFeedbackTime > 0f) engine.maintainStatusForPlayerShip(CONTROLLER + ".aim", null, "上一击瞄准", lastAim, false);
        // 右上角出招表已接管按键说明；保留原有瞄准反馈和无法载入字库时的文字提示。
        if (hud != null && hud.available()) {
            if ((tail.hovering() && !strike.active()) || "尾刃出路受阻".equals(lastInput) || "战锤损毁".equals(lastInput)) {
                engine.maintainStatusForPlayerShip(CONTROLLER, null, STYLE_NAMES[style.ordinal()],
                        tail.hovering() ? "尾刃左侧待命" : lastInput, false);
            }
            return;
        }
        String detail = !pose.ready(style) ? "换装中" : lastInput;
        if(style==Style.MACE && maceAttack!=null && maceStage>=1 && maceStage<=3 && !maceAttack.recallingSwing()){
            if(nextMaceButton==Button.SPECIAL)detail+="  已预约双手收尾";
            else detail+=leftDown || nextMaceButton==Button.ATTACK ? "  已续段" : "  左键续段/右键双手收尾";
        }
        if(stage!=null)detail=stage.segment + (switch(stage){
            case POUNCE, SWEEP, BEAT, DISMANTLE -> "/2  ";
            default -> "/4  ";
        }) + switch(stage){
            case OPEN -> "冲刺抓握 · 撕裂";
            case LEFT_GRIP -> "左手抓放 · 右爪横扫";
            case RIGHT_GRIP -> "右手抓放 · 左爪横扫";
            case FRENZY -> "疯狂爪击 · 左右键交替追加";
            case FINISH -> "纯爪飞扑 · 蓄力撕裂";
            case POUNCE -> "纯爪飞扑 · 抓稳撕裂";
            case SWEEP -> "全力挥爪 · 击退";
            case BEAT -> "擒拿殴打 · 三连爪击";
            case DISMANTLE -> "擒拿收尾 · " + strike.finisherLabel();
        };
        if(thrown.phase==WolfHammerThrow.Phase.LOOSE && !thrown.retrieving && !combat.hasBodyMove())detail=(thrown.followTarget()!=null?"右键 尾刃追锤  ":"")+"靠近锤柄拾取  S+空格 尾刃回收";
        if(tail.hovering() && !strike.active())detail="尾刃左侧待命";
        if(style==Style.MACE && maceAttack==null && !thrown.posing() && !parry.active() && !casting()){
            engine.maintainStatusForPlayerShip(CONTROLLER+".mace",null,"锤型派生",
                    "单手中右键 双手收尾  S+左键 牵引  S+右键 投锤",false);
        }
        engine.maintainStatusForPlayerShip(CONTROLLER, null, pilot.getHullSpec().getHullName() + (combat.released() ? "  限制解除  " : "  ") + STYLE_NAMES[style.ordinal()],
            detail.isEmpty() ? (style==Style.MACE ? "W+左键 四段  W+右键 重锤三段  A/D+左键 追击 | 3 巨剑" : "S+右键 手炮 | 3 巨剑") : detail, false);
    }
}
