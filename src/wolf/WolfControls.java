package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.lwjgl.input.Keyboard;
import org.lwjgl.util.vector.Vector2f;
import wolf.WolfCombat.Button;
import wolf.WolfCombat.Direction;
import wolf.WolfCombat.Style;

public final class WolfControls extends BaseEveryFrameCombatPlugin {
    public static final String CONTROLLER = "moci.wolf.combat";
    private static final String ART = "mociWolfPoses";
    private CombatEngineAPI engine;
    private ShipAPI pilot;
    private WolfStyleGroups styleGroups;
    private WolfCombat combat;
    private WolfPose pose;
    private WolfClawStrike maceReady, maceAttack;
    private WolfHammerDrive hammerDrive;
    private int maceStage;
    private Button nextMaceButton;
    private WolfTravelLegs travelLegs;
    private WolfHands hands;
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
    private Stage stage;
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
    private boolean shieldFrenzy;
    /** Queue the two-part assault on a live pounce; its second part needs a confirmed shield tear. */
    public void followShieldTearWithFrenzy(){
        if(stage==Stage.OPEN)shieldFrenzy=true;
    }
    private void endChain(){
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
        return target != null && target.isAlive() && !target.isPhased() && engine.isEntityInPlay(target);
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
        tailGesture = clip(castInward ? "tail-cast-in.json" : "tail-cast-out.json");
        tailGesture.beginAimed(castAim(), pilot.getFacing());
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
        tailGesture.advance(amount, () -> {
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
    private float opposingEvadeVelocity;
    private boolean bodyDisabled, guardDisabled, evading;
    private final Vector2f applied = new Vector2f();
    private int evadeForward, legCommand;
    private final Vector2f burstAxis = new Vector2f();

    @Override public void init(CombatEngineAPI engine) { this.engine = engine; }

    static boolean supports(ShipAPI ship) {
        return ship != null && ship.isAlive() && ship.getHullSpec() != null &&
            "Moci_ASW_G_08".equals(ship.getHullSpec().getHullId());
    }

    private boolean syncPilot() {
        ShipAPI next = engine.getPlayerShip();
        if (pilot == null && !supports(next)) return false;
        CombatUIAPI ui = engine.getCombatUI();
        if (!supports(next) || next.isHulk() || !engine.isEntityInPlay(next) || engine.isCombatOver()
                || (ui != null && ui.isAutopilotOn())) next = null;
        if (next != pilot) {
            if (pilot != null) {
                counterDirection = null;
                stopParry();
                cancelCast();
                stopBurst();
                cannon.cancel();
                stopMaceAttack();
                if (maceReady != null) maceReady.cancel();
                if (evadePose != null) evadePose.cancel();
                strike.cancel();
                if (styleGroups != null) { styleGroups.detach(); styleGroups = null; }
                hands.detach();
                tail.detach();
                if (spriteKey != null) pilot.setSprite(originalSprite);
                pilot.removeCustomData(WolfHammerDrive.KEY);
                hammerDrive=null;
                pilot.removeCustomData(CONTROLLER);
                pilot.removeCustomData("moci.wolf.armed");
            }
            spaceDirection=null;
            nextMaceButton=null;
            maceStage=0;
            maceReady=maceAttack=null;travelLegs=null;travel=null;travelForward=travelLeft=breathPhase=travelWeight=0;
            manualTravel = manualTurn = false;
            pilot = next;clips.clear();evadePose=null;endChain();leftDown=false;bodyDisabled=false;
            held.clear(); movementPresses.clear(); lastTap = -1; cooldown = 0f; spriteKey = null; lastInput = ""; aimFeedbackTime = 0f;
            if (pilot != null) {
                travelMouseTurn = Global.getSettings().isStrafeKeyAToggle()
                        ? ui != null && ui.isStrafeToggledOn() : Global.getSettings().isAutoTurnMode();
                rightDown=cannonNext=cannonInput=false;
                hammerDrive=new WolfHammerDrive(pilot);
                pilot.setCustomData(WolfHammerDrive.KEY,hammerDrive);
                travelLegs = WolfTravelLegs.of(pilot);
                parry=new WolfParry(engine,pilot);
                originalSprite = pilot.getSpriteAPI();
                combat = new WolfCombat(this::showTrainingStep, this::aimAttack);
                combat.select(Style.CLAW);
                styleGroups = WolfStyleGroups.attach(pilot);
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
                combat.bind("",Style.MACE,Button.ATTACK,Direction.FRONT,
                    new WolfCombat.Move("maceFirstSwing",0f,Float.POSITIVE_INFINITY,0f,0f,aim->{
                        nextMaceButton=combat.takeMaceFollowup();
                        maceStage=1;
                        maceAttack=clip("mace-first-swing.json");
                        maceAttack.beginHeldSwing(aim.target);
                        lastInput="锤型 1/3  左挥与返挥";
                    }));
                combat.bind("",Style.MACE,Button.SPECIAL,Direction.FRONT,
                    new WolfCombat.Move("maceTwoHand",0f,Float.POSITIVE_INFINITY,0f,0f,aim->{
                        combat.clearInput();
                        beginTwoHandMace(aim.target);
                    }));
                combat.bind("",Style.MACE,Button.ATTACK,Direction.RIGHT,
                        new WolfCombat.Move("maceSideRight",0f,Float.POSITIVE_INFINITY,0f,0f,aim->{
                            combat.clearInput();
                            nextMaceButton=null;
                            maceStage=6;
                            hammerDrive.sideAttack=true;
                            maceAttack=clip("mace-side-rush.json");
                            maceAttack.takeHammerFrom(maceReady,aim.target);
                            lastInput="右侧格  旋锤突进";
                        }));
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
                pilot.setCustomData(CONTROLLER, combat);
            }
        }
        if (pilot == null) return false;
        ShipSystemAPI system = pilot.getSystem();
        boolean released = system != null && WolfLimitRelease.ID.equals(system.getId()) && system.isStateActive();
        if (combat.released() != released) {
            stopStrike();
            combat.setReleased(released);
            lastInput = "";
        }
        if (engine.isPaused() || engine.isUIShowingDialog() ||
            (ui != null && (ui.isShowingCommandUI() || ui.isShowingDeploymentDialog()))) {
            stopParry();
            manualTravel = manualTurn = false;
            counterDirection = null;
            nextMaceButton=null;
            held.clear(); movementPresses.clear(); rightDown=cannonNext=false; leftDown = nextSegmentQueued = false; nextTailCommand=null; lastTap = -1; combat.clearInput(); stopBurst();
            strike.coast();
            return false;
        }
        WolfAim.nativeEnemyLock(engine, pilot);
        guardDisabled = pilot.controlsLocked() || pilot.getFluxTracker().isOverloadedOrVenting();
        boolean disabled = guardDisabled ||
                pilot.getEngineController().isDisabled() || pilot.getEngineController().isFlamedOut();
        if (disabled) { counterDirection = null; manualTravel = manualTurn = false; }
        if (guardDisabled && parry.active())stopParry();
        if (disabled && !bodyDisabled) {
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
        boolean released = movementPresses.removeIf(key -> {
            if (Keyboard.isKeyDown(key)) return false;
            held.remove(key);
            return true;
        });
        if (released && parry.active() && !held.contains(Keyboard.KEY_W) && !held.contains(Keyboard.KEY_S))
            stopParry();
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
    // Modified key presses can be consumed before the combat plugin sees their down event.
    private int travelAxis(int positive, int negative, boolean shiftDown) {
        return shiftDown ? inputAxis(positive, negative) : axis(positive, negative);
    }
    private Direction clickedAttack() {
        int forward=inputAxis(Keyboard.KEY_W,Keyboard.KEY_S);
        int left=inputAxis(Keyboard.KEY_A,Keyboard.KEY_D);
        if(combat.style()==Style.MACE){
            int strafe=inputAxis(Keyboard.KEY_Q,Keyboard.KEY_E);
            if(forward==0 && left==0 && strafe!=0)return strafe>0?Direction.STRAFE_LEFT:Direction.STRAFE_RIGHT;
            return Direction.of(forward,left+strafe);
        }
        if(forward!=0 && left!=0){
            // Keep moving diagonally while choosing the last pressed, still-held attack direction.
            int forwardKey=forward>0?Keyboard.KEY_W:Keyboard.KEY_S;
            int lateralKey=left>0?Keyboard.KEY_A:Keyboard.KEY_D;
            int last=forwardKey;
            for(int key:held)if(key==forwardKey || key==lateralKey)last=key;
            return keyDirection(last);
        }
        return Direction.of(forward,left);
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
                if ((released == Keyboard.KEY_W || released == Keyboard.KEY_S) && parry.active()
                        && !held.contains(Keyboard.KEY_W) && !held.contains(Keyboard.KEY_S)) {
                    stopParry();
                    lastInput = "";
                    updateBody();
                }
                event.consume();
                continue;
            }
            if (event.isConsumed()) continue;
            if (event.isCtrlDown() || event.isAltDown()) continue;
            if (event.isKeyboardEvent() && (event.isKeyDownEvent() || event.isKeyUpEvent())) {
                int key = event.getEventValue();
                Direction pressed = keyDirection(key);
                boolean shift = key == Keyboard.KEY_LSHIFT || key == Keyboard.KEY_RSHIFT;
                boolean mode = key >= Keyboard.KEY_1 && key <= Keyboard.KEY_3;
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
                    if (pressed != Direction.NEUTRAL) {
                        WolfTailBlade.Flight chord=tailKey(key);
                        if (held.contains(Keyboard.KEY_SPACE) && chord!=null && chord!=spaceDirection) {
                            // A direction added to this press before release steers its existing wind-up.
                            if(spaceDirection==WolfTailBlade.Flight.COMBO && nextTailCommand==null
                                    && (castQueued || (casting() && !castReleased))) castFlight=chord;
                            else nextTailCommand=chord;
                            spaceDirection=chord;
                        }
                        if(key==Keyboard.KEY_W && lastTap==Keyboard.KEY_S && tapWindow>0 &&
                                !guardDisabled && !parry.active() && !evading && (combat.style()==Style.IDLE || combat.style()==Style.CLAW || combat.style()==Style.MACE)){
                            if(combat.style()==Style.IDLE)combat.select(Style.CLAW);
                            interruptForManeuver();
                            stopBurst();
                            if(evadePose!=null){evadePose.cancel();evadePose=null;}
                            int side=parry.chooseSide();
                            WolfClawStrike guard=clips.computeIfAbsent("parry:"+side,k->
                                    new WolfClawStrike(pilot,"tail-cast-out.json",engine,"moci_shippack",side));
                            parry.begin(side,guard);
                            lastInput="偏折炮弹";lastTap=-1;
                            updateBody();
                        } else if (lastTap == key && tapWindow > 0f) {
                            if(maceAttack!=null && !maceAttack.recallingSwing()){
                                if(!bodyDisabled)hammerDrive.manual(pressed);
                            }else emergencyEvade(pressed);
                            lastTap = -1;
                        } else {
                            lastTap = key;
                            tapWindow = .24f;
                            if (!bodyDisabled && !evading) combat.chord(attackDirection(), direction());
                        }
                    }
                    if (mode) {
                        if(key==Keyboard.KEY_3){event.consume();continue;}
                        Style selected = key==Keyboard.KEY_2 ? Style.MACE : Style.CLAW;
                        if ((playingCannon() || strike.active() || casting() || castQueued || parry.active()) && selected != combat.style()) {
                            stopStrike();
                            combat.interrupt();
                        }
                        if (combat.style() != selected) {
                            counterDirection = null;
                            combat.interrupt();
                            if (selected == Style.MACE && maceReady == null) {
                                maceReady = clip("mace-deploy-right-forward.json");
                                maceReady.beginMaceEquip();
                                pilot.setCustomData("moci.wolf.armed",true);
                            } else if (selected == Style.CLAW && maceAttack != null) {
                                hammerDrive.stop();
                                hammerDrive.endSide();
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
                        if (!bodyDisabled && button == Button.ATTACK &&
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
                    combat.press(button, button == Button.ATTACK || combat.style()==Style.MACE ? clickedAttack() : direction());
                }
                event.consume();
            }
        }
    }

    private void setSprint(boolean active) {
        if (sprinting == active) return;
        sprinting = active;
        if (active) {
            pilot.getMutableStats().getMaxSpeed().modifyFlat(CONTROLLER, Math.max(0f, SHIFT_SPEED-pilot.getMaxSpeed()));
            pilot.setCustomData(WolfBackpack.BOOST, Boolean.TRUE);
        } else {
            pilot.getMutableStats().getMaxSpeed().unmodify(CONTROLLER);
            pilot.removeCustomData(WolfBackpack.BOOST);
        }
    }

    private void stopParry(){if(parry!=null)parry.cancel();}

    private void stopMaceAttack() {
        if(hammerDrive!=null)hammerDrive.endSide();
        if(hammerDrive!=null)hammerDrive.stop();
        if(maceAttack!=null){
            maceAttack.cancel();
            maceAttack=null;
            nextMaceButton=null;
            maceStage=0;
        }
    }

    private void beginTwoHandMace(ShipAPI target) {
        WolfClawStrike previous=maceAttack;
        maceAttack=clip("mace-double-follow.json");
        if(previous==null){
            maceAttack.takeHammerFrom(maceReady,target);
        }else{
            maceAttack.joinReversedRecovery(previous.recoveryRemaining(),target);
            previous.cancel();
        }
        maceStage=4;
        nextMaceButton=null;
        lastInput="双手 1/2  往返挥锤";
    }

    private void advanceMaceCombo(float amount) {
        maceAttack.advanceMaceEquip(amount);
        if(maceStage==6 && hammerDrive.abortSide){
            hammerDrive.endSide();
            hammerDrive.stop();
            maceAttack.recallSwing();
            return;
        }
        if(maceStage==4 && maceAttack.atMirrorHandoff()){
            maceStage=5;
            lastInput="双手 2/2  右势镜像锤";
        }
        if(!maceAttack.readyToChain())return;
        boolean finisherQueued=nextMaceButton==Button.SPECIAL;
        if(maceStage==3 && finisherQueued){
            beginTwoHandMace(maceAttack.hammerTarget());
        }else if(maceStage<=2 && (finisherQueued || nextMaceButton==Button.ATTACK || leftDown)){
            // A left click advances one stage. A right click reserves the finisher through the thrust.
            if(!finisherQueued) nextMaceButton=null;
            ShipAPI target=maceAttack.hammerTarget();
            maceAttack.cancel();
            maceStage++;
            maceAttack=clip(maceStage==2 ? "mace-right-spin.json" : "mace-left-haft-strike.json");
            maceAttack.beginHeldSwing(target);
            lastInput=maceStage==2 ? "锤型 2/3  回旋重锤" : "锤型 3/3  锤柄突刺";
        }else if(maceAttack.atLastPose()){
            stopMaceAttack();
            combat.finishSegmentedMove();
            lastInput="";
        }
    }

    private void cancelBodyAttack() {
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
        evadeForward = direction.forward;
        burstAxis.set(WolfGrip.rotate(direction.forward, direction.left, pilot.getFacing()));
        String file = switch(direction) {
            case FRONT -> "evade-front.json";
            case BACK -> "evade-back.json";
            case LEFT -> "evade-left.json";
            case RIGHT -> "evade-right.json";
            default -> throw new IllegalArgumentException(direction.toString());
        };
        if (evadePose != null) evadePose.cancel();
        evadePose = clip(file);
        Vector2f forward = WolfGrip.rotate(100f,0f,pilot.getFacing());
        evadePose.lookAt(pilot.getLocation().x+forward.x,pilot.getLocation().y+forward.y);
        evadePose.begin();
        opposingEvadeVelocity = Math.min(0f, Vector2f.dot(pilot.getVelocity(), burstAxis));
        evading = true;
        burstRemaining = EVADE_DURATION;
        burstSpeed = EVADE_PEAK_SPEED;
        cooldown = EMERGENCY_COOLDOWN;
        lastInput = "紧急闪避";
        applyBurst(0f);
        updateBody();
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
        if (evading || strike.active() || parry.active() || playingCannon() || casting() || combat.hasBodyMove()) {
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
            float invLength = 1f / (float)Math.hypot(forward, strafe);
            float x = (forward*cos - strafe*sin) * invLength;
            float y = (forward*sin + strafe*cos) * invLength;
            float along = Math.max(0f, x*velocity.x + y*velocity.y);
            unwantedX -= along*x;
            unwantedY -= along*y;
        }
        float speed = (float)Math.hypot(unwantedX, unwantedY);
        if (speed > 0f) {
            float damping = (float)-Math.expm1(-dt / .085f);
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
        if (maceAttack!=null && !maceAttack.recallingSwing()) {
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
        int forward = parry.active() ? 0 : travelAxis(Keyboard.KEY_W, Keyboard.KEY_S, shiftDown);
        int turn = travelAxis(Keyboard.KEY_A, Keyboard.KEY_D, shiftDown);
        int strafe = travelAxis(Keyboard.KEY_Q, Keyboard.KEY_E, shiftDown);
        if (strike.approaching() && turn == (leftRakes ? 1 : -1)) {
            turn = 0;
        }
        boolean nativeMouse = mouseTurning();
        boolean trackTarget = WolfAim.facingTarget(pilot)!=null;
        if (!shiftDown || Global.getSettings().isStrafeKeyAToggle()) travelMouseTurn = nativeMouse;
        boolean mouseAim=travelMouseTurn || trackTarget;
        if (mouseAim) strafe = Integer.signum(strafe + turn);
        setSprint(shiftDown && !evading && !parry.active() && stage==null && !strike.active()
                && !casting() && !playingCannon() && !combat.hasBodyMove());
        if (sprinting && forward==0 && strafe==0) forward=1;
        brakeManualMotion(amount, forward, strafe, turn, mouseAim);
        legCommand = forward;
        axisCommand(forward, ShipCommand.ACCELERATE, ShipCommand.ACCELERATE_BACKWARDS);
        if(!mouseAim)axisCommand(turn, ShipCommand.TURN_LEFT, ShipCommand.TURN_RIGHT);
        else if (sprinting && !trackTarget && !nativeMouse)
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
            travelLegs.moved(evadeForward * distance);
            applyBurst(distance / amount);
            return;
        }

    }

    private static float evadeRise(float time) {
        float u = Math.min(1f, time / EVADE_RISE);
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

    private WolfClawStrike visiblePose() {
        if(parry!=null && parry.active())return parry.pose;
        if (playingCannon()) return cannon.currentPose();
        if (casting()) return tailGesture;
        if(evadePose!=null && evadePose.active())return evadePose;
        if(maceReady!=null && !strike.active())
            return maceAttack!=null ? maceAttack : maceReady;
        if(strike.active() || travel==null || !travel.active())return strike;
        return travel;
    }

    private void advanceTravel(float dt){
        boolean allowed=maceReady==null && !bodyDisabled && !evading && !strike.active() && stage==null
                && !casting() && !playingCannon() && !parry.active()
                && (combat.style()==Style.IDLE || combat.style()==Style.CLAW)
                && (pose.bodyKey().equals("wrist"));
        boolean shiftDown=inputHeld(Keyboard.KEY_LSHIFT) || inputHeld(Keyboard.KEY_RSHIFT);
        float forward=travelAxis(Keyboard.KEY_W,Keyboard.KEY_S,shiftDown);
        float left=travelAxis(Keyboard.KEY_Q,Keyboard.KEY_E,shiftDown);
        if(travelMouseTurn || WolfAim.facingTarget(pilot)!=null)left=Math.max(-1,Math.min(1,left+travelAxis(Keyboard.KEY_A,Keyboard.KEY_D,shiftDown)));
        float length=Math.max(1f,(float)Math.hypot(forward,left));
        float k=1f-(float)Math.exp(-dt/.16f);
        travelForward+=(forward/length-travelForward)*k;
        travelLeft+=(left/length-travelLeft)*k;
        float moving=Math.min(1f,(float)Math.hypot(travelForward,travelLeft));
        breathPhase=(breathPhase+dt*(2.35f+.50f*moving))%6.2831855f;
        if(!allowed){
            if(travel!=null && travel.active())travel.restTravel();
            travelWeight=0;
            return;
        }
        if(travel==null)travel=WolfClawStrike.travelRig(pilot,engine);
        travelWeight+=(1f-travelWeight)*(1f-(float)Math.exp(-dt/.12f));
        travel.travelPose(travelForward,travelLeft,breathPhase,travelWeight,hands,pose);
    }

    private void updateBody() {
        if (!visiblePose().active() && pose.bodyKey().equals("wrist")) {
            if (travel == null) travel = WolfClawStrike.travelRig(pilot, engine);
            travel.travelPose(0f, 0f, breathPhase, 0f, hands, pose);
        }
        boolean articulated = visiblePose().active();
        boolean deployingTail=tail.active() && !articulated;
        String key = deployingTail ? "wireTailBody" : articulated ? "base" : pose.bodyKey();
        String category = articulated ? WolfClawStrike.ART : (pose.usesHandRig() ? WolfHands.ART : ART);
        if(!key.equals(spriteKey)){
            if(deployingTail)pilot.setSprite(tail.body);else pilot.setSprite(category,key);
            pilot.getSpriteAPI().setCenter(92f,128f);
            spriteKey=key;
        }
        var outline=WolfArmorOutline.of(pilot);
        outline.base(deployingTail?WolfTailBlade.ROOT+"body.png":Global.getSettings().getSpriteName(category,key));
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
                if ("ASW_G_08_arm_left_gun".equals(weapon.getId()) || "ASW_G_08_arm_right_gun".equals(weapon.getId())) {
                    projectileSpeed = weapon.getProjectileSpeed();
                    break;
                }
            }
        }
        WolfAim aim = WolfAim.resolve(engine, pilot, projectileSpeed);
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
                    if (!"ASW_G_08_arm_left_gun".equals(weapon.getId()) && !"ASW_G_08_arm_right_gun".equals(weapon.getId())) continue;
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

        float before = chaseTime / .25f;
        chaseTime = Math.min(.25f, chaseTime + dt);
        float after = chaseTime / .25f;
        float burst = 135f * (after*after*(3-2*after) - before*before*(3-2*before));
        float palmReach = 26f;
        float stride = Math.min(Math.max(0f, clearance - palmReach), Math.max(burst, 100f * dt));
        stride = Math.min(stride, Math.max(0f, Vector2f.dot(gap, frenzyAxis) - palmReach));
        // Chase on the entry bearing. Following the changing center bearing turns sideways slip into an orbit.
        pilot.getLocation().translate(frenzyAxis.x * stride, frenzyAxis.y * stride);
        travelLegs.moved(stride);
        float across = frenzyAxis.x * gap.y - frenzyAxis.y * gap.x;
        float correction = Math.max(-85f, Math.min(85f, across * 9f));
        Vector2f targetVelocity = chainTarget.getVelocity(), velocity = pilot.getVelocity();
        float brake = -(float)Math.expm1(-dt / .055f);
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
        legCommand = 0;
        advancePilot(amount);
        travelLegs.advance(amount, legCommand);
        updateBody();
    }

    private void advancePilot(float amount) {
        hammerDrive.advance(amount);
        guardWeapons();
        ShipAPI facingTarget=WolfAim.facingTarget(pilot);
        if(facingTarget!=null && !bodyDisabled && maceAttack==null) {
            pilot.setFacing(WolfAim.bearingTo(pilot,facingTarget));
            pilot.setAngularVelocity(0f);
        }
        tapWindow -= amount; cooldown = Math.max(0f, cooldown-amount);
        if (evadePose != null) {
            if (strike.active()) evadePose.cancel();
            else evadePose.advance(amount, () -> {}, () -> false);
            if (!evadePose.active()) evadePose = null;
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
        pose.advance(amount, style);
        if (maceAttack != null && maceAttack.recallingSwing()) {
            if (maceAttack.advanceSwingRecall(amount)) {
                stopMaceAttack();
                if(style==Style.MACE) combat.finishSegmentedMove();
                lastInput="";
            }
        } else if (style != Style.MACE && maceReady != null) {
            if (maceReady.stowMace(amount)) {
                maceReady.cancel();
                maceReady = null;
                pilot.removeCustomData("moci.wolf.armed");
            }
        } else if (style==Style.MACE && maceReady!=null) {
            if(maceAttack==null)maceReady.advanceMaceEquip(amount);
            else advanceMaceCombo(amount);
        }
        advanceTravel(amount);
        if(nextTailCommand!=null && tail.readyForCast() && !casting() && !castQueued &&
                !parry.active() && !evading && !playingCannon()){
            requestCast(nextTailCommand);
            nextTailCommand=null;
        }
        aimFeedbackTime -= amount;
        if(parry.active()){
            parry.advance(amount);
            engine.maintainStatusForPlayerShip(CONTROLLER+".parry",null,"偏折炮弹",
                    parry.side==0?"左臂架防":"右臂架防",false);
            return;
        }
        if (playingCannon()) {
            cannon.advance(amount);
            if(cannonInput && !cannon.active()){
                if(clickedAttack()==Direction.BACK && (cannonNext || rightDown) && cannon.continueInput())cannonNext=false;
                else cannonInput=cannonNext=false;
            }
            return;
        }
        if (casting()) {
            advanceCast(amount);
            return;
        }
        if (strike.active()) {
            WolfAim gaze = WolfAim.resolve(engine, pilot, 0f);
            strike.lookAt(gaze.pointX, gaze.pointY);
        }
        if (stage == Stage.FRENZY) advanceFrenzyFooting(amount);
        boolean hadStrike = strike.active();
        float playback = stage == Stage.FRENZY ? amount * 1.30f : amount;
        if (stage == Stage.BEAT && strike.grappling()) strike.advanceGripBeat(amount);
        else strike.advance(playback, () -> {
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
            combat.advance(amount, ready && !waitBoundary);
            if (castQueued && !strike.active() && !combat.hasBodyMove()) beginCast(false);
        }
        if (strike.missed()) lastInput = "抓空收势";
        if (strike.grappling()) lastInput = leftRakes ? "右手抓握·左爪追击" : "左手抓握·右爪追击";
        if (strike.firing()) lastInput = "双炮回正·交替追射";
        if (strike.finishing()) lastInput = strike.finisherLabel();
        if (aimFeedbackTime > 0f) engine.maintainStatusForPlayerShip(CONTROLLER + ".aim", null, "上一击瞄准", lastAim, false);
        String detail = style==Style.CLAW && maceReady!=null ? "收锤中" : !pose.ready(style) ? "换装中" : lastInput;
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
        if(tail.hovering() && !strike.active())detail="尾刃左侧待命";
        engine.maintainStatusForPlayerShip(CONTROLLER, null, pilot.getHullSpec().getHullName() + (combat.released() ? "  限制全解  " : "  ") + STYLE_NAMES[style.ordinal()],
            detail.isEmpty() ? (style==Style.MACE ? "W+左键 单手三段  W+右键 双手二段" : "近身格斗  S+右键 手炮") : detail, false);
    }
}
