package xi.arsenal;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.util.Misc;
import java.util.List;
import java.util.ArrayList;
import data.scripts.weapons.units.Moci_NZ666FullBodyAnimationController;
import wolf.KshatriyaMeleeAssist;
import org.lwjgl.util.vector.Vector2f;
import org.lazywizard.lazylib.CollisionUtils;
import org.moci.mechlib.api.MechActionAPI;

/** Both hands sample one ship-local timeline, including blade ignition, single-saber and wingless chains, and AI hooks. */
public final class KshatriyaSaberCombo extends BaseEveryFrameCombatPlugin {
    private static final String KEY = "moci.nz666.saberCombo";
    private static final float TUCK = .37f, IGNITION = .095f, SWING_START = .49f;
    private static final float RECOVERY = .36f, ALIGN_WINGS = .12f;
    private static final float COUNTERTURN = 20f, FOLLOW_THROUGH = 24f;
    private static final float BODY_RELEASE = SWING_START - .072f;
    private static final int SPIN = 2, AIM = 3, CROSS = 4, RETREAT = 5, RELEASE = 6;
    private static final int SINGLE_SLASH_1 = 7, SINGLE_SLASH_2 = 8, SINGLE_THRUST = 9;
    // Seconds the ready pose waits for the next press, and the unpowered return from that pose.
    private static final float CHAIN_WINDOW = .7f, RELEASE_TIME = .36f;
    // The second move backs off for .69s and lets the binders brake for .23s before the cuts.
    private static final float RETREAT_TIME = .92f;
    // The first twin cut hands over this long after its swing. The other arm tucks during that swing.
    private static final float TWIN_HANDOFF = .10f;
    private static final float SINGLE_SWING_START = .42f, SINGLE_SWEEP = .28f, SINGLE_RECOVERY = .38f;
    private static final float SINGLE_THRUST_START = .38f, SINGLE_THRUST_SWEEP = .32f, SINGLE_THRUST_RECOVERY = .40f;

    /**
     * Dual-saber chain: CROSS_CUT -> TWIN_CUT -> SPIN_CUT (skipped when wingless).
     * Single-saber chain (right hand: left slash -> right slash -> thrust; left hand mirrors).
     */
    private enum Move {
        CROSS_CUT(AIM), TWIN_CUT(RETREAT), SPIN_CUT(SPIN),
        SINGLE_1(SINGLE_SLASH_1), SINGLE_2(SINGLE_SLASH_2), SINGLE_3(SINGLE_THRUST);
        final int entry;
        Move(int entry) { this.entry = entry; }
    }
    private Move move = Move.CROSS_CUT;
    private boolean wingsRetracting;
    private boolean singleHand, singleLeft, aiControlled, background;
    private float aimDelay, cutEntry;
    private static final float SPIN_SPEED = 650f, SPIN_ANGLE = 360f;
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final WeaponAPI leftArm, rightArm, leftSaber, rightSaber;
    final KshatriyaSaberAutofireAI.Aim aim = new KshatriyaSaberAutofireAI.Aim();
    // The trigger, requested hands and granted move have distinct lifetimes. Changing group
    // withdraws a buffered command without changing the hands already driving a stroke.
    private WeaponGroupAPI pressed, requestedGroup;
    private boolean held, retry, approach;
    private ShipAPI requestedTarget;
    private SaberHands requestedHands = SaberHands.NONE, readyHands = SaberHands.NONE;
    private WeaponGroupAPI firingGroup;
    private WeaponGroupAPI followupGroup;
    private Move followupMove;
    private SaberHands followupHands;
    private boolean followupAuto;
    private float followupRemaining;
    private int cut;
    private float time, leftStart, rightStart;
    private float plannedAngle, requestedRate, startAngle;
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
        if (!active() || isBackgroundAutofire()) return false;
        if (cut == SINGLE_THRUST) {
            float speed = 355f * profile((time - .18f) * (1f / .18f), 1f) * (1f - profile((time - .64f) * (1f / .26f), 1f));
            if (validTarget(target)) {
                Vector2f origin = ship.getLocation(), enemy = target.getLocation();
                float gap = Misc.getDistance(origin, enemy)
                        - hullReachToward(target, origin) - hullReachToward(ship, enemy) - 18f;
                speed = Math.min(speed, Math.max(0f, gap) * 6.5f);
            }
            double angle = Math.toRadians(attackBearing);
            velocity.set(speed * (float) Math.cos(angle), speed * (float) Math.sin(angle));
            return true;
        }
        if (cut == SINGLE_SLASH_1 || cut == SINGLE_SLASH_2) {
            return assist.velocity(velocity);
        }
        if ((cut == 1 && (pressed != null || aiControlled) && time >= recoverAt() && hasPoweredWing() || cut == SPIN) && validTarget(target)) {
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
            speed = -285f * profile(time * 10f, 1f) * (1f - profile((time - .46f) * (1f / .23f), 1f));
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
        return ship == null ? null : (KshatriyaSaberCombo) ship.getCustomData().get(KEY);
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
    public boolean isAiAttacking() { return active() && aiControlled; }
    public boolean isBackgroundAutofire() { return aiControlled && (background || piloting()); }
    public boolean usesHand(boolean left) { return active() && (!singleHand || singleLeft == left); }
    public boolean inspecting(boolean left) { return left ? readyHands.left : readyHands.right; }

    private static boolean saberUsable(WeaponAPI saber) {
        return saber != null && !saber.isDisabled() && !saber.isPermanentlyDisabled() && !saber.isForceDisabled();
    }

    private boolean isSingleCut() {
        return cut == SINGLE_SLASH_1 || cut == SINGLE_SLASH_2 || cut == SINGLE_THRUST;
    }

    private boolean hasPoweredWing() {
        if (Moci_NZ666FullBodyAnimationController.isWingless(ship.getMutableStats())) {
            return false;
        }
        for (KshatriyaWingSaber wing : wings) {
            if (wing.powered()) return true;
        }
        return false;
    }

    private Move nextMove(Move current) {
        // Background fire moves the arms only. A spin or an aimed lunge needs control of the hull.
        if (isBackgroundAutofire()) {
            if (!singleHand) return Move.TWIN_CUT;
            return current == Move.SINGLE_1 ? Move.SINGLE_2 : Move.SINGLE_1;
        }
        if (singleHand) {
            return switch (current) {
                case SINGLE_1 -> Move.SINGLE_2;
                case SINGLE_2 -> Move.SINGLE_3;
                default -> Move.SINGLE_1;
            };
        }
        return switch (current) {
            case CROSS_CUT -> Move.TWIN_CUT;
            case TWIN_CUT -> hasPoweredWing() ? Move.SPIN_CUT : Move.CROSS_CUT;
            default -> Move.CROSS_CUT;
        };
    }

    private boolean takesCut(boolean left) {
        if (isSingleCut()) return left == singleLeft;
        return cut == CROSS || cut == (left ? 0 : 1);
    }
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
        if (active() && wingsRetracting) return 1f-profile(time/.10f,1f);
        return 0f;
    }
    private float sweep() {
        if (cut == CROSS) return .31f;
        if (cut == SINGLE_SLASH_1 || cut == SINGLE_SLASH_2) return SINGLE_SWEEP;
        if (cut == SINGLE_THRUST) return SINGLE_THRUST_SWEEP;
        return .26f;
    }
    private float swingStart() {
        if (cut == CROSS) return .22f;
        if (cut == SINGLE_SLASH_1 || cut == SINGLE_SLASH_2) return SINGLE_SWING_START;
        if (cut == SINGLE_THRUST) return SINGLE_THRUST_START;
        return SWING_START;
    }
    private float recoverAt() { return swingStart() + sweep(); }
    private float recoveryDuration() {
        if (cut == SINGLE_SLASH_1 || cut == SINGLE_SLASH_2) return SINGLE_RECOVERY;
        if (cut == SINGLE_THRUST) return SINGLE_THRUST_RECOVERY;
        return RECOVERY;
    }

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
    public boolean steeringFinisher() { return active() && !isBackgroundAutofire() && (cut >= SPIN && cut <= RELEASE || cut == SINGLE_THRUST); }
    public float requestedAimRate() { return isBackgroundAutofire() ? 0f : aimRate; }
    public float requestedWingRate() { return requestedRate; }

    // Each pulse ramps angular velocity with smoothstep. Its integral is the displacement.
    // The constant-speed interval gives both banks time to reverse before braking.
    private void turnSegment(float from, float to, float elapsed, float duration, float pulse) {
        float t = Math.max(0f, Math.min(duration, elapsed));
        float cruise = (to - from) / Math.max(.001f, duration - pulse);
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
        if (cut >= SPIN && !isSingleCut() || cut == SINGLE_THRUST) {
            plannedAngle = requestedRate = 0f;
            wingDirection = 0;
            return;
        }
        if (cut == SINGLE_SLASH_1 || cut == SINGLE_SLASH_2) {
            float sign = singleLeft ? 1f : -1f;
            float from = cut == SINGLE_SLASH_1 ? -14f * sign : 16f * sign;
            float to = cut == SINGLE_SLASH_1 ? 18f * sign : -18f * sign;
            float peakAt = recoverAt() + .020f;
            if (time < SINGLE_SWING_START) {
                turnSegment(startAngle, from, time, SINGLE_SWING_START, .07f);
            } else if (time < peakAt) {
                turnSegment(from, to, time - SINGLE_SWING_START, peakAt - SINGLE_SWING_START, .08f);
            } else {
                turnSegment(to, 0f, time - peakAt, recoverAt() + SINGLE_RECOVERY - peakAt, .08f);
            }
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

    public boolean drivingWrist() { return active() && (isSingleCut() || cut>=1 || time>=SWING_START); }

    public float armStraight(boolean left) {
        return armStraight(left, time);
    }
    public float armStraight(boolean left, float t) {
        if (!active() || cut != SINGLE_THRUST || !takesCut(left)) return 0f;
        if (t < SINGLE_THRUST_START) {
            return blend(0f, .15f, t * (1f / SINGLE_THRUST_START), 1.1f);
        }
        if (t < recoverAt()) {
            return blend(.15f, 1f, (t - SINGLE_THRUST_START) * (1f / .16f), 1.45f);
        }
        return blend(1f, 0f, (t - recoverAt()) * (1f / SINGLE_THRUST_RECOVERY), .85f);
    }

    public float wristProgress(boolean left) {
        return wristProgress(left, time);
    }
    float wristProgress(boolean left, float time) {
        if (isSingleCut()) {
            if (!takesCut(left)) return 0f;
            if (cut == SINGLE_THRUST) {
                // 蓄势阶段先将手腕外旋到位（±30°），使光剑朝正前方（0°）对准后再伸直手臂突刺
                if (time < SINGLE_THRUST_START) return profile(time * (1f / SINGLE_THRUST_START), 1.1f);
                if (time < recoverAt()) return 1f;
                return blend(1f, 0f, (time - recoverAt()) * (1f / SINGLE_THRUST_RECOVERY), .85f);
            }
            float start = swingStart() + .02f, end = recoverAt() + .016f;
            float base = time < end
                    ? profile((time - start) / (end - start), 1.08f)
                    : blend(1f, 0f, (time - end) / (recoverAt() + SINGLE_RECOVERY - end), .85f);
            return cut == SINGLE_SLASH_2 ? 1f - base * .65f : base;
        }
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
        if (isSingleCut()) {
            if (!takesCut(left)) return blend(start, 0f, time / .24f, 1f);
            if (cut == SINGLE_SLASH_1) {
                // 右手：左起内侧 -> 向右外侧横斩；左手镜像：右起内侧 -> 向左外侧横斩
                if (time < SINGLE_SWING_START) return blend(start, inward, time / SINGLE_SWING_START, 1.25f);
                if (time < recoverAt()) return blend(inward, outward, (time - SINGLE_SWING_START) / SINGLE_SWEEP, 1.45f);
                return blend(outward, 0f, (time - recoverAt()) / SINGLE_RECOVERY, .80f);
            }
            if (cut == SINGLE_SLASH_2) {
                // 右手：右起外侧 -> 向左内侧反手回斩；左手镜像：左起外侧 -> 向右内侧反手回斩
                if (time < SINGLE_SWING_START) return blend(start, outward, time / SINGLE_SWING_START, 1.25f);
                if (time < recoverAt()) return blend(outward, inward, (time - SINGLE_SWING_START) / SINGLE_SWEEP, 1.45f);
                return blend(inward, 0f, (time - recoverAt()) / SINGLE_RECOVERY, .80f);
            }
            // SINGLE_THRUST：蓄势转剑朝正前方 -> 上下臂伸直前刺（±23.5° + 手腕±30° - 剑柄偏移±53.5° = 正前 0°）
            float thrustAim = left ? 23.5f : -23.5f;
            float thrustWind = left ? 10f : -10f;
            if (time < SINGLE_THRUST_START) return blend(start, thrustWind, time * (1f / SINGLE_THRUST_START), 1.15f);
            if (time < recoverAt()) return blend(thrustWind, thrustAim, (time - SINGLE_THRUST_START) * (1f / .15f), 1.45f);
            return blend(thrustAim, 0f, (time - recoverAt()) * (1f / SINGLE_THRUST_RECOVERY), .82f);
        }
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
        if (isSingleCut()) {
            if (!takesCut(left)) return 0f;
            return SaberAudio.singleLevel(time, swingStart(), recoverAt(), recoverAt() + recoveryDuration());
        }
        if (cut == SPIN) return 0f;
        if (cut == AIM) return time < aimDelay ? 0f : profile((time - aimDelay) / IGNITION, 1f);
        if (cut == RELEASE || cut == RETREAT) return ready;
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
        return ship == engine.getPlayerShip() && ship.getShipAI() == null && ui != null && !ui.isAutopilotOn();
    }

    private boolean canShipSwing() {
        return ship.isAlive() && !ship.isHulk() && !ship.controlsLocked()
                && !ship.isPhased() && !ship.getFluxTracker().isOverloadedOrVenting()
                && !ship.isHoldFire() && !ship.isHoldFireOneFrame();
    }

    private static final String[] READY_L = {"ARM_L"}, READY_R = {"ARM_R"}, READY_BOTH = {"ARM_L", "ARM_R"};
    private static final String[] CUT_L = {"ARM_L", "BODY"}, CUT_R = {"ARM_R", "BODY"},
            CUT_BOTH = {"ARM_L", "ARM_R", "BODY"};
    private MechActionAPI.Action action;

    private WeaponGroupAPI groupOf(WeaponAPI saber) {
        return saberUsable(saber) ? ship.getWeaponGroupFor(saber) : null;
    }

    private SaberHands handsFor(WeaponGroupAPI group, boolean ready) {
        if (group == null) return SaberHands.NONE;
        boolean left = groupOf(leftSaber) == group, right = groupOf(rightSaber) == group;
        if (!left && !right) return SaberHands.NONE;
        // A separate auto group joins a real cut. Merely selecting a saber reserves only its own hand.
        if (!ready) {
            boolean pilot = piloting();
            left = left || saberUsable(leftSaber) && SaberHands.participates(ship, leftSaber, group, pilot);
            right = right || saberUsable(rightSaber) && SaberHands.participates(ship, rightSaber, group, pilot);
        }
        return left ? (right ? SaberHands.DUAL : SaberHands.LEFT) : SaberHands.RIGHT;
    }

    private SaberHands currentHands() {
        return !singleHand ? SaberHands.DUAL : singleLeft ? SaberHands.LEFT : SaberHands.RIGHT;
    }

    private boolean enabled(SaberHands hands) {
        return (!hands.left || saberUsable(leftSaber)) && (!hands.right || saberUsable(rightSaber));
    }

    private WeaponGroupAPI automaticGroup(boolean pilot) {
        WeaponGroupAPI l = groupOf(leftSaber), r = groupOf(rightSaber);
        WeaponGroupAPI selected = ship.getSelectedGroupAPI();
        if (!pilot && selected != null && (selected == l || selected == r)) return selected;
        if (l != null && l != selected && l.isAutofiring()) return l;
        if (r != null && r != selected && r.isAutofiring()) return r;
        return null;
    }

    private boolean acceptsManual() {
        return piloting() && !engine.isUIShowingDialog() && !engine.getCombatUI().isShowingCommandUI()
                && !engine.getCombatUI().isShowingDeploymentDialog();
    }

    @Override public void processInputPreCoreControls(float dt, List<InputEventAPI> events) {
        if (events == null) return;
        for (InputEventAPI event : events) {
            if (event.isConsumed()) continue;
            if (event.isControlUpEvent("SHIP_FIRE")) {
                held = false;
                if (retry) pressed = null;
            }
            if (event.isRepeat() || !event.isControlDownEvent("SHIP_FIRE")
                    || engine.isPaused() || !canShipSwing() || !acceptsManual()) continue;
            WeaponGroupAPI group = ship.getSelectedGroupAPI();
            if (handsFor(group, true) == SaberHands.NONE) continue;
            pressed = group;
            held = true;
            retry = false;
            // Mixed groups must still deliver their native trigger to the free hand.
            if (group.getWeaponsCopy().stream().allMatch(w -> w == leftSaber || w == rightSaber)) event.consume();
        }
    }

    void cancelAutomaticRequest(WeaponAPI weapon) {
        // forceOff is sent to individual mounts when groups change. Never tear down a started move.
        WeaponGroupAPI group = ship.getWeaponGroupFor(weapon);
        if (group != null && (group == requestedGroup || group == firingGroup)) {
            aim.clear();
            if (followupAuto) followupGroup = null;
        }
    }

    static void collect(ShipAPI ship, MechActionAPI.Action action, float dt) {
        KshatriyaSaberCombo combo = current(ship);
        if (combo != null) combo.collect(action, dt);
    }

    private void include(SaberHands hands) {
        for (int i = 0; i < action.memberCount(); i++) {
            WeaponAPI blade = action.member(i);
            if (hands.left && blade == leftSaber || hands.right && blade == rightSaber) action.include(blade);
        }
    }

    private void collect(MechActionAPI.Action action, float dt) {
        this.action = action;
        requestedGroup = null;
        requestedHands = SaberHands.NONE;
        requestedTarget = null;
        readyHands = SaberHands.NONE;
        approach = false;
        if (leftArm == null || rightArm == null || !canShipSwing() || active() && !enabled(currentHands())) {
            stopCombo();
            return;
        }
        boolean pilot = piloting();
        WeaponGroupAPI selected = ship.getSelectedGroupAPI();
        if (pressed != null && (pressed != selected || !acceptsManual() || handsFor(pressed, true) == SaberHands.NONE)) {
            pressed = null;
            held = retry = false;
        }
        if (active()) {
            if (aiControlled) aim.track(engine, ship);
            include(currentHands());
            action.commit();
            return;
        }
        boolean manual = pilot && handsFor(selected, true) != SaberHands.NONE;
        boolean ready = manual && pressed == null;
        if (manual) {
            aim.clear();
            requestedGroup = selected;
        } else {
            requestedGroup = automaticGroup(pilot);
            if (requestedGroup == null || !pilot && ship.getShipAI() == null) {
                aim.clear();
                return;
            }
            requestedTarget = aim.update(engine, ship, pilot, dt);
            if (requestedTarget == null) return;
            if (!KshatriyaSaberAutofireAI.inSwingArc(ship, requestedTarget)) {
                approach = !pilot;
                return;
            }
        }
        requestedHands = handsFor(requestedGroup, ready);
        if (requestedHands == SaberHands.NONE) return;
        include(requestedHands);
        String[] groups = switch (requestedHands) {
            case LEFT -> ready ? READY_L : CUT_L;
            case RIGHT -> ready ? READY_R : CUT_R;
            default -> ready ? READY_BOTH : CUT_BOTH;
        };
        action.request(manual ? MechActionAPI.MANUAL : MechActionAPI.MELEE, groups);
    }

    static void afterDecision(ShipAPI ship, float dt) {
        KshatriyaSaberCombo combo = current(ship);
        if (combo != null && combo.action != null) combo.applyDecision();
    }

    private void applyDecision() {
        if (approach && MechActions.free(ship, "BODY")) aim.approach(ship);
        if (!action.isGranted()) {
            if (active()) stopCombo();
            // A tap gets one opportunity. Holding the trigger retries until the first grant.
            retry = held;
            if (!held) pressed = null;
            return;
        }
        if (active() || requestedHands == SaberHands.NONE) return;
        if (requestedTarget == null && pressed == null) {
            readyHands = requestedHands;
            return;
        }
        firingGroup = requestedGroup;
        aiControlled = requestedTarget != null;
        background = aiControlled && piloting();
        singleHand = requestedHands != SaberHands.DUAL;
        singleLeft = requestedHands == SaberHands.LEFT;
        target = requestedTarget;
        pressed = null;
        held = retry = false;
        aimRate = 0f;
        previousPosition.set(ship.getLocation());
        previousFacing = ship.getFacing();
        boolean chain = followupGroup == firingGroup && followupHands == requestedHands
                && followupAuto == aiControlled && (!background || followupMove == Move.TWIN_CUT
                || followupMove == Move.SINGLE_1 || followupMove == Move.SINGLE_2);
        Move opener = singleHand ? Move.SINGLE_1 : background ? Move.TWIN_CUT : Move.CROSS_CUT;
        begin(chain ? followupMove : opener);
    }

    // Enter the first phase of an attack, either from rest or straight out of the previous attack.
    private void begin(Move next) {
        followupGroup = null;
        move = next;
        cut = next.entry;
        time = 0f;
        wingsRetracting = false;
        aimDelay = cutEntry = 0f;
        resetHits();
        leftStart = (float) Math.IEEEremainder(leftArm.getCurrAngle() - ship.getFacing(), 360);
        rightStart = (float) Math.IEEEremainder(rightArm.getCurrAngle() - ship.getFacing(), 360);
        switch (next) {
            case CROSS_CUT -> {
                // From rest the arms fold inward first and the blades ignite at the inward stop.
                aimDelay = TUCK - IGNITION;
                plannedAngle = requestedRate = aimRate = 0f;
                wingDirection = 0;
                acquireTarget();
            }
            case TWIN_CUT -> {
                // A manual follow-up and a buffered second press both enter here. An autonomous
                // weapon group must never take the player's propulsion wings.
                if (isBackgroundAutofire()) startTwinSwing();
                else {
                    attackBearing = ship.getFacing();
                    plannedAngle = requestedRate = aimRate = 0f;
                    wingDirection = 0;
                }
            }
            case SPIN_CUT -> {
                // A fresh grant follows releaseMove(), which cleared the previous target.
                acquireTarget();
                plannedAngle = requestedRate = aimRate = 0f;
                wingDirection = 0;
                spinTravel = 0f;
                spinFacing = attackBearing = ship.getFacing();
            }
            case SINGLE_1, SINGLE_2 -> {
                if (!isBackgroundAutofire()) assist.begin(activeSaberRange());
                startAngle = plannedAngle;
                cueWings();
            }
            case SINGLE_3 -> {
                plannedAngle = requestedRate = aimRate = 0f;
                wingDirection = 0;
                acquireTarget();
                attackBearing = ship.getFacing();
                if (validTarget(target)) {
                    attackBearing = (float) Math.toDegrees(Math.atan2(
                            target.getLocation().y - ship.getLocation().y,
                            target.getLocation().x - ship.getLocation().x));
                }
            }
        }
    }

    private void startTwinSwing() {
        // Keep any third press made during the retreat. Acquire the surface lock from the new position.
        cut = 0;
        time = 0f;
        leftStart = (float) Math.IEEEremainder(leftArm.getCurrAngle() - ship.getFacing(), 360);
        rightStart = (float) Math.IEEEremainder(rightArm.getCurrAngle() - ship.getFacing(), 360);
        if (!isBackgroundAutofire()) assist.begin(activeSaberRange());
        startAngle = plannedAngle;
        cueWings();
    }

    private float activeSaberRange() {
        WeaponAPI ref = singleHand ? (singleLeft ? leftSaber : rightSaber)
                : (rightSaber != null ? rightSaber : leftSaber);
        return ref != null ? ref.getSpec().getMaxRange() : 220f;
    }

    private boolean validTarget(ShipAPI candidate) {
        return candidate!=null && candidate.getOwner()==1-ship.getOwner() && candidate.isAlive()
                && !candidate.isPiece() && !candidate.isPhased() && engine.isEntityInPlay(candidate)
                && engine.isAwareOf(ship.getOwner(),candidate);
    }

    private void acquireTarget() {
        if (aiControlled && validTarget(target)) return;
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

    private void finishMove() {
        // The second half of a twin cut stays inside the same move. All other transitions,
        // including an AI continuation, must win a fresh grant with the current loadout.
        boolean follow = aiControlled || pressed != null || cut == CROSS && piloting() && ship.getSelectedGroupAPI() == firingGroup;
        followupGroup = follow ? firingGroup : null;
        followupHands = currentHands();
        followupMove = follow ? nextMove(move) : null;
        followupAuto = aiControlled;
        followupRemaining = CHAIN_WINDOW;
        releaseMove();
    }

    private void releaseMove() {
        firingGroup=null;
        aiControlled=background=false;
        singleHand=false;
        wingsRetracting=false;
        requestedRate=plannedAngle=aimRate=0f;
        wingDirection=0;
        target = null;
        resetHits();
    }

    private void stopCombo() {
        if (active()) releaseMove();
        followupGroup = pressed = null;
        held = retry = false;
        readyHands = SaberHands.NONE;
        aim.clear();
    }

    private void spinContacts(float first,float last,float dt) {
        if (last <= first) return;
        for (KshatriyaWingSaber wing : wings) if (wing.powered())
            wing.contact(this,engine,first,last,-time,dt,previousPosition,previousFacing);
    }

    private void advanceSpin(float dt) {
        if (!hasPoweredWing()) {
            stopCombo();
            return;
        }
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
            // Fold the wing blades before releasing the move. A fresh grant is needed to strike again.
            cut=RELEASE;
            time=requestedRate=aimRate=0f;
            wingDirection=0;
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
        if (time>=aimDelay+IGNITION && Math.abs(error)<4f && Math.abs(ship.getAngularVelocity())<21f) {
            cut=CROSS;time=0;aimRate=0;attackBearing=ship.getFacing();
        } else if (time>aimDelay+3.2f) stopCombo();
    }

    @Override public void advance(float amount, List<InputEventAPI> events) {
        advanceCombo(amount);
        if (active() && amount > 0f && !engine.isPaused() && !engine.isInFastTimeAdvance()) {
            SaberAudio.playLoop(leftSaber, extension(true, false));
            SaberAudio.playLoop(rightSaber, extension(false, false));
            float level = wingExtension();
            if (level > 0f) {
                for (KshatriyaWingSaber wing : wings) if (wing.powered()) SaberAudio.playLoop(wing.cover, level);
            }
        }
    }

    private void advanceCombo(float amount) {
        if (!ship.isAlive() || ship.wasRemoved() || engine.isCombatOver() || !engine.isEntityInPlay(ship)) {
            stopCombo();
            ship.removeCustomData(KEY);
            engine.removePlugin(this);
            return;
        }
        if (engine.isPaused()) return;
        if (!canShipSwing() || active() && !enabled(currentHands())) stopCombo();
        float dt = amount * ship.getMutableStats().getTimeMult().getModifiedValue();
        if (dt <= 0f) return;
        if (followupGroup != null) {
            followupRemaining -= dt;
            if (followupRemaining <= 0f || !followupAuto && (!piloting() || ship.getSelectedGroupAPI() != followupGroup)
                    || handsFor(followupGroup, false) != followupHands) followupGroup = null;
        }
        for (KshatriyaWingSaber wing : wings) wing.track(dt);
        if (!active()) return;
        if (cut==SPIN || cut==AIM || cut==RETREAT || cut==RELEASE) {
            if (cut==SPIN) advanceSpin(dt);
            else if (cut==AIM) advanceAim(dt);
            else {
                time += dt;
                if (cut == RETREAT && time >= RETREAT_TIME) startTwinSwing();
                else if (cut == RELEASE && time >= RELEASE_TIME) finishMove();
            }
            previousPosition.set(ship.getLocation());previousFacing=ship.getFacing();
            return;
        }
        float remaining = dt;
        while (remaining > 0f) {
            float end = recoverAt() + (cut == 0 ? TWIN_HANDOFF : recoveryDuration());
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
                finishMove();
                return;
            }
        }
        previousPosition.set(ship.getLocation());
        previousFacing = ship.getFacing();
        cueWings();
        float goal = 0f;
        if (cut == SINGLE_THRUST && validTarget(target)) {
            float targetBearing = (float) Math.toDegrees(Math.atan2(
                    target.getLocation().y - ship.getLocation().y,
                    target.getLocation().x - ship.getLocation().x));
            float error = (float) Math.IEEEremainder(targetBearing - ship.getFacing(), 360f);
            goal = Math.max(-180f, Math.min(180f, error * 7f));
        } else if ((cut < 2 || cut == SINGLE_SLASH_1 || cut == SINGLE_SLASH_2) && assist.update(dt)) {
            float error = (float)Math.IEEEremainder(assist.bearing()+plannedAngle-ship.getFacing(),360f);
            goal = Math.max(-170f,Math.min(170f,error*8f));
            // Finish braking before the symmetric cross cut starts.
            if (cut==1 && time>recoverAt()) goal *= 1f-profile((time-recoverAt())/RECOVERY,.85f);
        }
        aimRate += (goal-aimRate)*(float)-Math.expm1(-dt/.075f);
        if (cut>=SPIN && !isSingleCut()) aimRate=0f;
    }
}
