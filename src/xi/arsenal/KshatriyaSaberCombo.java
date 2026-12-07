package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.util.Misc;
import java.util.List;
import java.util.ArrayList;
import data.scripts.combat.Moci_DrivingView;
import wolf.KshatriyaMeleeAssist;
import org.lwjgl.util.vector.Vector2f;
import org.lazywizard.lazylib.CollisionUtils;

/** Both hands sample one ship-local timeline, including blade ignition and recovery. */
public final class KshatriyaSaberCombo extends BaseEveryFrameCombatPlugin {
    private static final String KEY = "moci.nz666.saberCombo";
    private static final float TUCK = .37f, IGNITION = .095f, SWING_START = .49f;
    private static final float RECOVERY = .36f, ALIGN_WINGS = .12f;
    private static final float COUNTERTURN = 20f, FOLLOW_THROUGH = 24f;
    private static final float BODY_RELEASE = SWING_START - .072f;
    private static final int SPIN = 2, AIM = 3, CROSS = 4, RETREAT = 5, RELEASE = 6;
    // Seconds the ready pose waits for the next press, and the unpowered return from that pose.
    private static final float CHAIN_WINDOW = .7f, RELEASE_TIME = .36f;
    // The first twin cut hands over this long after its swing. The other arm tucks during that swing.
    private static final float TWIN_HANDOFF = .10f;

    /**
     * One entry per attack. Each press plays the next entry and the chain loops after the last one.
     * To add an attack, add an entry with its first phase and handle that phase below.
     */
    private enum Move {
        CROSS_CUT(AIM), TWIN_CUT(0), SPIN_CUT(SPIN);
        final int entry;
        Move(int entry) { this.entry = entry; }
        Move next() { return values()[(ordinal() + 1) % values().length]; }
    }
    private Move move = Move.CROSS_CUT;
    private boolean queued, awaiting, wingsRetracting;
    private float aimDelay, cutEntry;
    private static final float SPIN_SPEED = 650f, SPIN_ANGLE = 360f;
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final WeaponAPI leftArm, rightArm, leftSaber, rightSaber;
    private WeaponGroupAPI firingGroup;
    private int cut;
    private float time, leftStart, rightStart;
    private float plannedAngle, requestedRate, startAngle, startRate, returnTime = -1f;
    private int wingDirection;
    private final KshatriyaMeleeAssist assist;
    private float aimRate;
    private float spinTravel, spinFacing, attackBearing;
    private ShipAPI target;
    private static final float SPIN_STANDOFF = 188f;

    private static float hullReachToward(ShipAPI hull, Vector2f from) {
        Vector2f center = hull.getLocation();
        BoundsAPI bounds = hull.getExactBounds();
        if (bounds == null) return hull.getCollisionRadius();
        bounds.update(center, hull.getFacing());
        Vector2f edge = CollisionUtils.getCollisionPoint(from, center, hull);
        return edge == null ? hull.getCollisionRadius() : Misc.getDistance(center, edge);
    }

    public boolean assistedVelocity(Vector2f velocity) {
        if (!active()) return false;
        if ((cut == 1 && queued && time >= recoverAt() || cut == SPIN) && validTarget(target)) {
            Vector2f origin = ship.getLocation(), enemy = target.getLocation();
            float distance = Misc.getDistance(origin, enemy);
            Vector2f surface = KshatriyaSaberSweep.surface(target, origin, enemy);
            float gap = surface == null ? distance - target.getCollisionRadius() : Misc.getDistance(origin, surface);
            if (distance > 1f && gap < SPIN_STANDOFF + 36f) {
                float speed = Math.max(-75f, Math.min(265f, (SPIN_STANDOFF - gap) * 8f));
                velocity.set((origin.x-enemy.x)*speed/distance, (origin.y-enemy.y)*speed/distance);
                Vector2f.add(velocity,target.getVelocity(),velocity);
                return true;
            }
        }
        if (cut < SPIN) return assist.velocity(velocity);
        float speed = 0f;
        if (cut == CROSS) {
            speed = 335f * profile(time/.12f,1f) * (1f-profile((time-.58f)/.25f,1f));
            if (validTarget(target)) {
                Vector2f origin = ship.getLocation(), enemy = target.getLocation();
                float gap = Misc.getDistance(origin, enemy)
                        - hullReachToward(target, origin) - hullReachToward(ship, enemy) - 22f;
                speed = Math.min(speed, Math.max(0f,gap)*6f);
            }
        } else if (cut == RETREAT) {
            speed = -285f * profile(time/.10f,1f) * (1f-profile((time-.46f)/.23f,1f));
        }
        double angle = Math.toRadians(attackBearing);
        velocity.set(speed*(float)Math.cos(angle),speed*(float)Math.sin(angle));
        return true;
    }
    private final KshatriyaSaberSweep leftStroke, rightStroke;
    private final List<KshatriyaWingSaber> wings = new ArrayList<>(4);
    void attachWing(KshatriyaWingSaber wing) { wings.add(wing); }
    private void resetHits() {
        leftStroke.reset();
        rightStroke.reset();
        for (KshatriyaWingSaber wing : wings) wing.reset();
    }
    private final Vector2f previousPosition = new Vector2f();
    private float previousFacing;

    KshatriyaSaberSweep stroke(boolean left) { return left ? leftStroke : rightStroke; }
    public float poseTime() { return time; }
    public int cutIndex() { return cut; }
    boolean sweeping(boolean left, float at) {
        return active() && takesCut(left) && at >= swingStart() && at <= recoverAt();
    }

    static KshatriyaSaberCombo attach(CombatEngineAPI engine, ShipAPI ship) {
        KshatriyaSaberCombo combo = current(ship);
        if (combo == null) {
            combo = new KshatriyaSaberCombo(engine, ship);
            ship.setCustomData(KEY, combo);
            engine.addPlugin(combo);
        }
        return combo;
    }

    public static KshatriyaSaberCombo current(ShipAPI ship) {
        return (KshatriyaSaberCombo) ship.getCustomData().get(KEY);
    }

    private KshatriyaSaberCombo(CombatEngineAPI engine, ShipAPI ship) {
        this.engine = engine;
        this.ship = ship;
        assist = new KshatriyaMeleeAssist(engine,ship);
        leftArm = ZetaRifleMount.slot(ship, "ARM_L");
        rightArm = ZetaRifleMount.slot(ship, "ARM_R");
        leftSaber = ZetaRifleMount.slot(ship, "SABER_L");
        rightSaber = ZetaRifleMount.slot(ship, "SABER_R");
        leftStroke = new KshatriyaSaberSweep(leftSaber, ship.getHullSpec().getWeaponSlotAPI("ARM_L_SOURCE"), true);
        rightStroke = new KshatriyaSaberSweep(rightSaber, ship.getHullSpec().getWeaponSlotAPI("ARM_R_SOURCE"), false);
    }

    public boolean active() { return firingGroup != null; }
    private boolean takesCut(boolean left) { return cut == CROSS || cut == (left ? 0 : 1); }
    public boolean spinning() { return active() && cut == SPIN; }
    public int spinWingBank() {
        // Sweep the binders back under rotational load; the gimballed jets can brake earlier.
        float rate = .75f * ship.getAngularVelocity() + .25f * requestedRate;
        int bank = Math.round(2f * Math.max(-1f, Math.min(1f, rate / SPIN_SPEED)));
        // Carry the cocked pose through the hand-off until the hull has actually started turning.
        return -(spinTravel < 25f ? Math.max(1, bank) : bank);
    }
    float strokeProgress(float t) {
        float progress = spinning() ? spinTravel/SPIN_ANGLE : (t-swingStart())/sweep();
        return Math.max(0f, Math.min(1f, progress));
    }
    static float spinExtensionAt(float t) { return profile(t/.085f,1f); }
    float wingExtension() {
        if (spinning()) return spinExtensionAt(time);
        if (active() && cut == AIM && wingsRetracting) return 1f-profile(time/.10f,1f);
        return 0f;
    }
    private float sweep() { return cut == CROSS ? .31f : .26f; }
    private float swingStart() { return cut == CROSS ? .22f : SWING_START; }
    private float recoverAt() { return swingStart() + sweep(); }

    // A minimum-jerk position profile. Time warping moves the speed peak while preserving
    // zero velocity and acceleration at either end of each movement.
    private static float profile(float progress, float timing) {
        float t = Math.max(0f, Math.min(1f, progress));
        t /= t + timing * (1f - t);
        return t*t*t * (10f + t * (-15f + 6f*t));
    }

    private static float blend(float from, float to, float progress, float timing) {
        return from + (to - from) * profile(progress, timing);
    }

    public int wingTurnDirection() { return wingDirection; }
    public boolean steeringFinisher() { return active() && cut >= SPIN; }
    public float requestedAimRate() { return aimRate; }
    public float requestedWingRate() { return requestedRate; }

    // Each pulse ramps angular velocity with smoothstep. Its integral is the displacement.
    // The constant-speed interval gives both banks time to reverse before braking.
    private void turnSegment(float from, float to, float elapsed, float duration, float pulse) {
        float t = Math.max(0f, Math.min(duration, elapsed));
        float cruise = (to - from) / (duration - pulse);
        boolean accelerating = t < pulse;
        float u = Math.min(1f, (accelerating ? t : duration-t) / pulse);
        requestedRate = cruise * u*u*(3f - 2f*u);
        // Allow the flight tick to deliver the end of the pulse before moving the nozzles.
        wingDirection = (int)Math.signum(t < pulse + .008f ? cruise : -cruise);
        float rampAngle = cruise * pulse * u*u*u*(1f - .5f*u);
        if (accelerating) plannedAngle = from + rampAngle;
        else if (t <= duration-pulse) plannedAngle = from + cruise*(t - .5f*pulse);
        else plannedAngle = to - rampAngle;
    }

    private void cueWings() {
        if (cut >= SPIN) {
            plannedAngle = requestedRate = 0f;
            wingDirection = 0;
            return;
        }
        // The first follow-through is already the wind-up for the mirrored cut.
        // Keep the banks parked through that hand-off instead of playing a second pivot.
        float peakAt = recoverAt() + .020f;
        if (cut == 0 && time < BODY_RELEASE) {
            turnSegment(startAngle,-COUNTERTURN,time-ALIGN_WINGS,BODY_RELEASE-ALIGN_WINGS,.074f);
        } else if (cut == 1 && time < BODY_RELEASE || cut == 0 && time >= peakAt) {
            plannedAngle = FOLLOW_THROUGH;
            requestedRate = 0f;
            wingDirection = -1;
        } else if (time < peakAt) {
            float from = cut == 0 ? -COUNTERTURN : FOLLOW_THROUGH;
            float to = cut == 0 ? FOLLOW_THROUGH : -FOLLOW_THROUGH;
            turnSegment(from,to,time-BODY_RELEASE,peakAt-BODY_RELEASE,.085f);
        } else {
            turnSegment(-FOLLOW_THROUGH,0f,time-peakAt,recoverAt()+RECOVERY-peakAt,.085f);
        }
    }

    private void interruptWings(float dt) {
        final float brake = .18f, settle = .66f;
        returnTime += dt;
        float stopAngle = startAngle + startRate * (ALIGN_WINGS + brake*.5f);
        if (returnTime < ALIGN_WINGS+brake) {
            float u = Math.max(0f, (returnTime - ALIGN_WINGS)/brake);
            wingDirection = (int)-Math.signum(startRate);
            requestedRate = startRate * (1f-u*u*(3f-2f*u));
            plannedAngle = startAngle + startRate*(returnTime - brake*u*u*u*(1f-.5f*u));
        } else {
            float elapsed = returnTime - (2f*ALIGN_WINGS + brake);
            turnSegment(stopAngle, 0f, elapsed, settle, .17f);
            if (elapsed >= settle) { returnTime = -1f; wingDirection = 0; }
        }
    }

    public boolean drivingWrist() { return active() && (cut>=1 || time>=SWING_START); }

    public float wristProgress(boolean left) {
        return wristProgress(left, time);
    }
    float wristProgress(boolean left, float time) {
        // The first twin cut's wrist keeps relaxing through the hand-off into the second cut.
        if (!takesCut(left))
            return cut == 1 ? blend(1f, 0f, (time - cutEntry + TWIN_HANDOFF - .016f) / (RECOVERY - .016f), .85f) : 0f;
        float start = swingStart() + .024f, end = recoverAt() + .016f;
        if (time < end) return profile((time - start) / (end - start), 1.08f);
        return blend(1f, 0f, (time - end) / (recoverAt() + RECOVERY - end), .85f);
    }

    public float armYaw(boolean left, WeaponAPI source) {
        return armYaw(left, source.getSlot(), time);
    }
    public float armYaw(boolean left, WeaponSlotAPI joint) {
        return armYaw(left, joint, time);
    }
    float armYaw(boolean left, WeaponSlotAPI joint, float time) {
        float start = left ? leftStart : rightStart;
        float center = joint.getAngle(), half = joint.getArc() * .5f;
        float inward = center + (left ? -half : half);
        float outward = center + (left ? half : -half);
        if (cut == SPIN) return blend(0f, inward, time / TUCK, 1.3f);
        if (cut == AIM) return blend(start, inward, time / TUCK, 1.3f);
        if (cut == RELEASE) return blend(inward, 0f, time / RELEASE_TIME, .78f);
        if (cut == CROSS && time < swingStart()) return inward;
        if (!takesCut(left)) {
            // During the first twin cut the other arm tucks in, so the second cut can follow at once.
            if (cut == 0 && time >= swingStart()) return blend(0f, inward, (time - swingStart()) / TUCK, 1.3f);
            if (cut == 1) return blend(start, 0f, (time - cutEntry) / RECOVERY, .78f);
            return blend(start, 0f, time / TUCK, 1f);
        }
        if (time < swingStart()) return blend(start, inward, (time - cutEntry) / TUCK, 1.3f);
        if (time < recoverAt()) return blend(inward, outward, (time - swingStart()) / sweep(), 1.48f);
        return blend(outward, 0f, (time - recoverAt()) / RECOVERY, .78f);
    }

    float extension(boolean left, boolean inspection) {
        // The blades stay dark outside an attack. KshatriyaSaber draws the hilt glow of a selected group.
        float ready = 0f;
        if (!active()) return ready;
        if (cut == SPIN) return 0f;
        // The ready pose after a spin stays dark until the next press arrives.
        if (cut == AIM) return awaiting || time < aimDelay ? 0f : profile((time - aimDelay) / IGNITION, 1f);
        if (cut == RELEASE) return 0f;
        if (cut == RETREAT) return blend(0f,ready,(time-.58f)/.27f,1f);
        // Fold the inspection blades as the first wind-up begins. Ignite only at the inward stop.
        if (cut == 0 && time < .12f) return blend(ready, 0f, time / .12f, 1f);
        // The blade of the first twin cut keeps fading through the hand-off.
        if (!takesCut(left))
            return cut == 1 ? blend(1f, 0f, (time - cutEntry + TWIN_HANDOFF) / (.65f * RECOVERY), 1f) : 0f;
        if (time < recoverAt()) return cut == CROSS ? 1f : blend(0f, 1f, (time - TUCK) / IGNITION, 1f);
        return blend(1f, 0f, (time - recoverAt()) / (.65f * RECOVERY), 1f);
    }

    private boolean piloting() {
        CombatUIAPI ui = engine.getCombatUI();
        return ship == engine.getPlayerShip() && ship.isAlive() && !ship.controlsLocked()
                && !ship.isPhased() && !ship.getFluxTracker().isOverloadedOrVenting()
                && ui != null && !ui.isAutopilotOn();
    }

    @Override public void processInputPreCoreControls(float dt, List<InputEventAPI> events) {
        if (events == null || engine.isPaused() || !piloting() || engine.isUIShowingDialog()
                || engine.getCombatUI().isShowingCommandUI() || engine.getCombatUI().isShowingDeploymentDialog()) return;
        WeaponGroupAPI group = ship.getSelectedGroupAPI();
        if (group == null || leftSaber == null || rightSaber == null || leftArm == null || rightArm == null
                || (group != ship.getWeaponGroupFor(leftSaber) && group != ship.getWeaponGroupFor(rightSaber))) return;
        for (InputEventAPI event : events) {
            if (event.isConsumed() || event.isRepeat() || !event.isControlDownEvent("SHIP_FIRE")) continue;
            KshatriyaChestCannon cannon = KshatriyaChestCannon.current(ship);
            if (active()) {
                // Buffer one press. The running attack hands over to the next entry when it finishes.
                queued = true;
            } else if ((cannon==null || !cannon.posesArms()) && !leftSaber.isDisabled() && !rightSaber.isDisabled()) {
                firingGroup = group;
                updateCamera();
                target = null;
                aimRate = 0f;
                previousPosition.set(ship.getLocation());
                previousFacing = ship.getFacing();
                returnTime = -1f;
                begin(Move.CROSS_CUT, true);
            }
            // Mixed groups still get their native fire input.
            if (group.getWeaponsCopy().stream().allMatch(w -> w == leftSaber || w == rightSaber)) event.consume();
            break;
        }
    }

    // Enter the first phase of an attack, either from rest or straight out of the previous attack.
    private void begin(Move next, boolean fromRest) {
        move = next;
        cut = next.entry;
        time = 0f;
        queued = awaiting = wingsRetracting = false;
        aimDelay = cutEntry = 0f;
        resetHits();
        leftStart = (float) Math.IEEEremainder(leftArm.getCurrAngle() - ship.getFacing(), 360);
        rightStart = (float) Math.IEEEremainder(rightArm.getCurrAngle() - ship.getFacing(), 360);
        switch (next) {
            case CROSS_CUT -> {
                // From rest the arms fold inward first and the blades ignite at the inward stop.
                aimDelay = fromRest ? TUCK - IGNITION : 0f;
                plannedAngle = requestedRate = aimRate = 0f;
                wingDirection = 0;
                acquireTarget();
            }
            case TWIN_CUT -> {
                assist.begin(leftSaber.getSpec().getMaxRange());
                startAngle = plannedAngle;
                cueWings();
            }
            case SPIN_CUT -> {
                plannedAngle = requestedRate = aimRate = 0f;
                wingDirection = 0;
                spinTravel = 0f;
                spinFacing = attackBearing = ship.getFacing();
            }
        }
    }

    private void updateCamera() {
        boolean holdHeading = active() || returnTime >= 0f;
        Moci_DrivingView.updatePose(ship, holdHeading, false, holdHeading);
    }

    private boolean validTarget(ShipAPI candidate) {
        return candidate!=null && candidate.getOwner()==1-ship.getOwner() && candidate.isAlive()
                && !candidate.isPiece() && !candidate.isPhased() && engine.isEntityInPlay(candidate)
                && engine.isAwareOf(ship.getOwner(),candidate);
    }

    private void acquireTarget() {
        target=ship.getShipTarget();
        if (validTarget(target)) return;
        target=null;
        float best=950f;
        for (ShipAPI other : engine.getShips()) {
            if (!validTarget(other) || other.isStationModule()) continue;
            float gap=com.fs.starfarer.api.util.Misc.getDistance(ship.getLocation(),other.getLocation())-other.getCollisionRadius();
            if (gap<best) { best=gap; target=other; }
        }
    }

    private void stopCombo() {
        firingGroup=null;
        queued=awaiting=wingsRetracting=false;
        requestedRate=plannedAngle=aimRate=0f;
        wingDirection=0;
        returnTime=-1f;
    }

    private void spinContacts(float first,float last,float dt) {
        if (last <= first) return;
        for (KshatriyaWingSaber wing : wings) if (wing.powered())
            wing.contact(this,engine,first,last,-time,dt,previousPosition,previousFacing);
    }

    private void advanceSpin(float dt) {
        float delta=(float)Math.IEEEremainder(ship.getFacing()-spinFacing,360f);
        spinFacing=ship.getFacing();
        spinTravel+=delta;
        spinContacts(time,time+dt,dt);
        time+=dt;
        float remaining=SPIN_ANGLE-spinTravel, omega=ship.getAngularVelocity();
        // Allow time for the binders to reverse their nozzles before the final braking impulse.
        requestedRate=Math.max(-110f,Math.min(SPIN_SPEED,remaining*5.2f));
        float correction=requestedRate-omega;
        if (Math.abs(correction)>4f) wingDirection=(int)Math.signum(correction);
        if (Math.abs(remaining)<.75f && Math.abs(omega)<7f) {
            // The spin lands in the ready pose of the cross cut. A buffered or timely press starts the next loop.
            boolean chained=queued;
            begin(move.next(),false);
            awaiting=!chained;
            wingsRetracting=true;
        } else if (time>5f) stopCombo();
    }

    private void advanceAim(float dt) {
        time+=dt;
        if (!validTarget(target)) acquireTarget();
        Vector2f point=target==null ? ship.getMouseTarget() : target.getLocation();
        if (point!=null && com.fs.starfarer.api.util.Misc.getDistance(ship.getLocation(),point)>2f)
            attackBearing=(float)Math.toDegrees(Math.atan2(point.y-ship.getLocation().y,point.x-ship.getLocation().x));
        float error=(float)Math.IEEEremainder(attackBearing-ship.getFacing(),360f);
        aimRate=Math.max(-215f,Math.min(215f,error*6.5f));
        if (awaiting) {
            if (queued) { awaiting=queued=false; aimDelay=time; }
            else if (time>=CHAIN_WINDOW) { cut=RELEASE;time=0f;aimRate=0f; }
            return;
        }
        if (time>=aimDelay+IGNITION && Math.abs(error)<4f && Math.abs(ship.getAngularVelocity())<21f) {
            cut=CROSS;time=0;aimRate=0;attackBearing=ship.getFacing();
        } else if (time>aimDelay+3.2f) stopCombo();
    }

    @Override public void advance(float amount, List<InputEventAPI> events) {
        advanceCombo(amount);
        if (active() && amount > 0f && !engine.isPaused() && !engine.isInFastTimeAdvance()) {
            playBladeLoop(leftSaber, extension(true, false));
            playBladeLoop(rightSaber, extension(false, false));
            float level = wingExtension();
            if (level > 0f) {
                for (KshatriyaWingSaber wing : wings) if (wing.powered()) playBladeLoop(wing.cover, level);
            }
        }
        updateCamera();
    }

    private void playBladeLoop(WeaponAPI mount, float level) {
        if (level > 0f) {
            Global.getSoundPlayer().playLoop("moci_wpn_beam_sabre", mount, 1f, level, mount.getLocation(), ship.getVelocity());
        }
    }

    private void advanceCombo(float amount) {
        if (!ship.isAlive() || !engine.isEntityInPlay(ship)) {
            firingGroup = null;
            returnTime = -1f;
            ship.removeCustomData(KEY);
            engine.removePlugin(this);
            return;
        }
        if (engine.isPaused()) return;
        float dt = amount * ship.getMutableStats().getTimeMult().getModifiedValue();
        if (dt <= 0f) return;
        for (KshatriyaWingSaber wing : wings) wing.track(dt);
        if (!active() && returnTime < 0f) return;
        if (active() && (!piloting() || firingGroup != ship.getSelectedGroupAPI() || leftSaber.isDisabled() || rightSaber.isDisabled())) {
            if (cut>=SPIN) { stopCombo(); return; }
            firingGroup = null;
            startAngle = plannedAngle;
            startRate = requestedRate;
            aimRate = 0f;
            returnTime = wingDirection == 0 ? -1f : 0f;
        }
        if (!active()) {
            if (returnTime >= 0f) interruptWings(dt);
            return;
        }
        if (cut==SPIN || cut==AIM || cut==RETREAT || cut==RELEASE) {
            if (cut==SPIN) advanceSpin(dt);
            else if (cut==AIM) advanceAim(dt);
            else { time+=dt; if (time>=(cut==RELEASE?RELEASE_TIME:.92f)) stopCombo(); }
            previousPosition.set(ship.getLocation());previousFacing=ship.getFacing();
            return;
        }
        float remaining = dt;
        while (remaining > 0f) {
            float end = recoverAt() + (cut == 0 ? TWIN_HANDOFF : RECOVERY);
            float step = Math.min(remaining, end - time);
            float first = Math.max(time, swingStart());
            float last = Math.min(time + step, recoverAt());
            if (last > first) {
                float tickStart = dt - remaining - time;
                if (takesCut(true)) leftStroke.contact(this, engine, first,last,tickStart,dt,previousPosition,previousFacing);
                if (takesCut(false)) rightStroke.contact(this, engine, first,last,tickStart,dt,previousPosition,previousFacing);
            }
            if (cut == 1 && time < recoverAt() && time + step >= recoverAt()) acquireTarget();
            time += step;
            remaining -= step;
            if (time >= end) {
                if (cut == 0) {
                    // Second half of the twin cut. Its arm is already tucked, so the wind-up is skipped.
                    resetHits();
                    leftStart = (float) Math.IEEEremainder(leftArm.getCurrAngle() - ship.getFacing(), 360);
                    rightStart = (float) Math.IEEEremainder(rightArm.getCurrAngle() - ship.getFacing(), 360);
                    cut = 1;
                    time = cutEntry = TUCK;
                    continue;
                }
                if (queued) {
                    begin(move.next(), false);
                    break;
                }
                if (cut == CROSS) {
                    resetHits();
                    cut = RETREAT;
                    time = 0f;
                    leftStart = rightStart = 0f;
                    plannedAngle=requestedRate=aimRate=0f;
                    wingDirection=0;
                    break;
                }
                stopCombo();
                return;
            }
        }
        previousPosition.set(ship.getLocation());
        previousFacing = ship.getFacing();
        cueWings();
        float goal = 0f;
        if (assist.update(dt) && cut < 2) {
            float error = (float)Math.IEEEremainder(assist.bearing()+plannedAngle-ship.getFacing(),360f);
            goal = Math.max(-170f,Math.min(170f,error*8f));
            // Finish braking before the symmetric cross cut starts.
            if (cut==1 && time>recoverAt()) goal *= 1f-profile((time-recoverAt())/RECOVERY,.85f);
        }
        aimRate += (goal-aimRate)*(float)-Math.expm1(-dt/.075f);
        if (cut>=SPIN) aimRate=0f;
    }
}
