package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.weapons.blade.Moci_BladeMotion;
import data.scripts.weapons.blade.Moci_BladeMotionRegistry;
import data.scripts.weapons.melee.Moci_MeleeDamage;
import data.scripts.weapons.melee.Moci_MeleeHitEffects;
import java.awt.Color;
import java.util.*;
import org.lazywizard.lazylib.CollisionUtils;
import org.lwjgl.util.vector.Vector2f;
import wolf.KshatriyaMeleeAssist;

/**
 * Z高达左手光束军刀动作与连招控制器（刹帝利同款单手三段派生：左手镜像 右斩 -> 左斩 -> 前冲突刺 -> 循环）。
 * 保留与 ZetaTetherCombo、ZetaSaberBladeRenderer、ZetaHeadEffect、DszSaberCurve 的全部既有接缝。
 */
public final class ZetaSaberMotion implements AutoCloseable, Moci_BladeMotion {
    public static final String KEY = "xi.arsenal.zeta.saber", WEAPON = "Moci_MSZ_006_arm_left_gun_Sabre", SLOT = "ARM_L_SOURCE";
    private static final String SWING = "MOCI_BLADE_SWING_ACTIVE_LEFT", FLAG_OWNER = KEY + ".flagOwner";
    public static final float BODY_SIDE = 28f, MAX_SHOULDER_RELATIVE = 65f, RECOVERY_SECONDS = .30f;
    public static final float DRAW_FRACTION = .45f, DRAW_BODY = 20f, DRAW_BLADE = 35f;
    public static final float FINAL_LEFT_BODY = 24f, FINAL_SWEEP_END = .97f;

    // 刹帝利同款单手剑招节奏常量（左手镜像：右起内->外横斩、左起外->内反手回斩、前冲突刺）
    private static final float IGNITION = .085f;
    private static final float SINGLE_SWING_START = .40f, SINGLE_SWEEP = .28f, SINGLE_RECOVERY = .38f;
    private static final float SINGLE_THRUST_START = .36f, SINGLE_THRUST_SWEEP = .32f, SINGLE_THRUST_RECOVERY = .40f;
    private static final float CHAIN_WINDOW = .65f;
    private static final float SAMPLE_SECONDS = 1f / 500f;
    private static final float INV_SAMPLE_SECONDS = 500f;
    private static final float THRUST_MAX_SPEED = 365f;
    private static final float SWING_FLUX_COST = 45f;
    private static final Color HIT_FRINGE = new Color(213, 72, 216);

    public enum Stage { IDLE, DRAW, WARMUP, STAB, RIGHT_CUT, LEFT_SLASH, RECOVERY, CLOSED }
    public record Frame(Stage stage, float bodyDegrees, float bladeRelative, float progress) {}
    public enum NativeFollowupState { WAITING_NATIVE, PREPARING, STRIKING, RECOVERING, SUCCEEDED, CANCELLED }
    public record FollowupCheck(boolean accepted, String reason, float distance, float range, float angleError) {}
    public record FollowupRequest(boolean accepted, String reason, FollowupLease lease) {}

    /** 供 ZetaSaberBladeRenderer 读取的实时刀身采样（无需原生 BeamAPI 即可渲染）。 */
    record ComboBladeSample(float rootX, float rootY, float dx, float dy, float extension, float width) {}

    private enum ComboMove {
        SINGLE_1, // 左手右斩：右内侧(-halfArc) -> 左外侧(+halfArc)
        SINGLE_2, // 左手左斩：左外侧(+halfArc) -> 右内侧(-halfArc)
        SINGLE_3  // 前冲突刺：微收蓄势 -> 突进直刺
    }

    /** A caller owns only this request, never the Mod clock or another action's pose. */
    public final class FollowupLease implements AutoCloseable {
        private final ShipAPI target;
        private final Vector2f localHitPoint;
        private final long initialBursts;
        private NativeFollowupState state = NativeFollowupState.WAITING_NATIVE;
        private boolean released;
        private float waitingLocal;
        private String detail = "准备单手光剑连段追击";

        private FollowupLease(ShipAPI target, Vector2f worldPoint) {
            this.target = target;
            localHitPoint = rotate(Vector2f.sub(worldPoint, target.getLocation(), null), -target.getFacing());
            initialBursts = nativeBursts;
        }

        public NativeFollowupState state() { requireThread(); return state; }
        public boolean done() { requireThread(); return released || terminal(); }
        public boolean succeeded() { requireThread(); return state == NativeFollowupState.SUCCEEDED; }
        public Object armOwner() { return ZetaSaberMotion.this; }
        public void cancel(String why) {
            requireThread();
            if (followup == this && !terminal()) {
                ZetaSaberMotion.this.cancel(why == null ? "钢索后续军刀已取消" : why);
                suppress();
            }
        }
        public Map<String, Object> status() {
            requireThread();
            return Map.of("state", state.name(), "done", done(), "succeeded", succeeded(),
                    "reason", detail, "waitingLocal", waitingLocal,
                    "nativeBursts", nativeBursts - initialBursts, "anchor", point(worldPoint()));
        }
        private boolean terminal() { return state == NativeFollowupState.SUCCEEDED || state == NativeFollowupState.CANCELLED; }
        private Vector2f worldPoint() { return Vector2f.add(target.getLocation(), rotate(localHitPoint, target.getFacing()), null); }
        @Override public void close() {
            requireThread();
            if (released) return;
            if (!terminal()) cancel("钢索后续军刀租约已关闭");
            released = true;
            if (followup == this) followup = null;
        }
    }

    private final Thread thread = Thread.currentThread();
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final WeaponAPI blade, follow;
    private final KshatriyaMeleeAssist assist;
    private final Moci_MeleeHitEffects contactEffects = new Moci_MeleeHitEffects();
    private final Set<CombatEntityAPI> hitThisMove = new HashSet<>();
    private final ArrayList<CombatEntityAPI> nearby = new ArrayList<>();
    private final Vector2f previousPos = new Vector2f();
    private final Vector2f assistVel = new Vector2f();
    private final BaseEveryFrameCombatPlugin inputPlugin;

    private ZetaTetherPose pose;
    private Stage stage = Stage.IDLE;
    private ComboMove move = ComboMove.SINGLE_1;
    private boolean closed, oldFlagPresent, activeCombo, queued, awaitingChain, aiControlled;
    private Object oldFlag;
    private WeaponGroupAPI firingGroup;
    private ShipAPI comboTarget;

    private float moveTime, chainTimer, attackBearing, previousFacing;
    private float startBody, startBlade, lastBody, lastBlade, aimRelative, progress;
    private long weaponSteps, nativeBursts, originalWeaponCalls, originalBeamCalls, mutedCallbacks, cancellations;
    private FollowupLease followup;
    private ZetaSaberBladeRenderer renderer;
    private String reason = "单手光剑三段连招 · 右斩、左斩、前冲突刺";

    public static boolean supports(ShipAPI ship) {
        return ship != null && ZetaMobility.supports(ship)
                && ship.getAllWeapons().stream().anyMatch(w -> w.getSlot() != null
                && SLOT.equals(w.getSlot().getId()) && WEAPON.equals(w.getId()) && w.isBeam());
    }

    public ZetaSaberMotion(CombatEngineAPI engine, ShipAPI ship) {
        this.engine = Objects.requireNonNull(engine);
        this.ship = Objects.requireNonNull(ship);
        if (!supports(ship)) throw new IllegalArgumentException("Original complete Zeta left saber required");
        blade = ZetaRifleMount.slot(ship, SLOT);
        follow = ZetaRifleMount.slot(ship, "ARM_L_FOLLOW");
        if (ship.getCustomData().containsKey(KEY + ".owner")) throw new IllegalStateException("Saber motion already owned");
        blade.ensureClonedSpec();
        assist = new KshatriyaMeleeAssist(engine, ship);
        ship.setCustomData(KEY + ".owner", this);
        inputPlugin = new BaseEveryFrameCombatPlugin() {
            @Override public void processInputPreCoreControls(float amount, List<InputEventAPI> events) {
                handlePlayerInput(events);
            }
        };
        engine.addPlugin(inputPlugin);
        Moci_BladeMotionRegistry.register(blade, this);
        publish();
    }

    public static ZetaSaberMotion instance(ShipAPI ship) {
        Object owner = ship == null ? null : ship.getCustomData().get(KEY + ".owner");
        return owner instanceof ZetaSaberMotion s && !s.closed ? s : null;
    }

    public boolean isComboActive() { return !closed && activeCombo && pose != null; }
    public boolean isAiAttacking() { return isComboActive() && aiControlled; }
    public void clearAiControl() { if (aiControlled && activeCombo) stopCombo("AI控制已释放"); }

    private boolean piloting() {
        CombatUIAPI ui = engine.getCombatUI();
        return ship == engine.getPlayerShip() && ship.isAlive() && !ship.controlsLocked()
                && !ship.isPhased() && !ship.getFluxTracker().isOverloadedOrVenting()
                && ui != null && !ui.isAutopilotOn();
    }

    private void handlePlayerInput(List<InputEventAPI> events) {
        if (closed || events == null || engine.isPaused() || !piloting() || engine.isUIShowingDialog()
                || engine.getCombatUI().isShowingCommandUI()
                || engine.getCombatUI().isShowingDeploymentDialog()) return;
        WeaponGroupAPI group = ship.getSelectedGroupAPI();
        if (group == null || group != ship.getWeaponGroupFor(blade)) return;

        for (InputEventAPI event : events) {
            if (event.isConsumed() || event.isRepeat() || !event.isControlDownEvent("SHIP_FIRE")) continue;
            if (activeCombo) {
                if (aiControlled) {
                    aiControlled = false;
                    firingGroup = group;
                }
                if (awaitingChain) {
                    beginMove(nextMove(move), false);
                } else {
                    queued = true;
                }
            } else if (blocked().isEmpty()) {
                firingGroup = group;
                aiControlled = false;
                comboTarget = null;
                startCombo(ComboMove.SINGLE_1);
            }
            if (group.getWeaponsCopy().stream().allMatch(w -> w == blade || w == follow)) {
                event.consume();
            }
            break;
        }
    }

    /** AI / 自动开火入口：由 ZetaSaberAutofireAI 调用。 */
    public boolean triggerAiAttack(WeaponGroupAPI group, ShipAPI enemy) {
        if (closed || engine == null || engine.isPaused() || group == null || !validTarget(enemy)) return false;
        if (group != ship.getWeaponGroupFor(blade)) return false;
        if (piloting() && !group.isAutofiring()) return false;
        if (!blocked().isEmpty()) return false;

        if (activeCombo) {
            if (!aiControlled) return false;
            comboTarget = enemy;
            if (awaitingChain) {
                beginMove(nextMove(move), false);
            } else {
                queued = true;
            }
            return true;
        }
        firingGroup = group;
        aiControlled = true;
        comboTarget = enemy;
        return startCombo(ComboMove.SINGLE_1);
    }

    public FollowupCheck canNativeFollowup(ShipAPI target, Vector2f worldPoint, Object outgoingArmOwner) {
        requireThread();
        String why = closed ? "军刀控制器已关闭"
                : pose != null || followup != null && !followup.terminal() ? "军刀动作正在执行"
                : blocked(outgoingArmOwner);
        if (!why.isEmpty()) return new FollowupCheck(false, why, 0, Math.max(0, bladeRange()), 0);
        return followupGeometry(target, worldPoint);
    }

    public FollowupRequest requestNativeFollowup(ShipAPI target, Vector2f worldPoint) {
        requireThread();
        FollowupCheck check = canNativeFollowup(target, worldPoint, null);
        if (!check.accepted()) return new FollowupRequest(false, check.reason(), null);
        FollowupLease next = new FollowupLease(target, new Vector2f(worldPoint));
        followup = next;
        comboTarget = target;
        firingGroup = ship.getWeaponGroupFor(blade);
        aiControlled = false;
        if (!startCombo(ComboMove.SINGLE_1)) {
            followup = null;
            return new FollowupRequest(false, reason, null);
        }
        reason = "钢索命中，衔接单手光剑连段追击";
        publish();
        return new FollowupRequest(true, reason, next);
    }

    private FollowupCheck followupGeometry(ShipAPI target, Vector2f worldPoint) {
        float range = bladeRange();
        if (!Float.isFinite(range) || range <= 0) return new FollowupCheck(false, "原生军刀射程不可用", 0, 0, 0);
        if (target == null || target == ship || !target.isAlive() || target.isHulk() || target.wasRemoved()
                || target.isPhased() || !engine.isEntityInPlay(target) || target.getOwner() == ship.getOwner()) {
            return new FollowupCheck(false, "钢索目标不再是可命中的敌舰", 0, range, 0);
        }
        if (worldPoint == null || !finite(worldPoint.x, worldPoint.y)) {
            return new FollowupCheck(false, "缺少真实钢索挂接点", 0, range, 0);
        }
        float distance = Vector2f.sub(worldPoint, blade.getFirePoint(0), null).length();
        float angle = Math.abs(shortest(angleFromShip(worldPoint) - ship.getFacing()));
        if (distance > range + 20f) return new FollowupCheck(false, "尚未拉入原生军刀有效距离", distance, range, angle);
        if (angle > halfArc() + 10f) return new FollowupCheck(false, "钢索挂点超出真实军刀射界", distance, range, angle);
        return new FollowupCheck(true, "挂接点在军刀距离和射界内", distance, range, angle);
    }

    public static Vector2f currentLeftAperture(ShipAPI ship) {
        WeaponAPI arm = ship == null ? null : ZetaRifleMount.slot(ship, "ARM_L");
        if (arm == null || arm.getSprite() == null) throw new IllegalStateException("Actual Zeta left wrist is unavailable");
        return ZetaWristMount.visibleMuzzleWorld(arm, true, 0);
    }

    private boolean startCombo(ComboMove firstMove) {
        if (ship.getCustomData().containsKey(LeftArmAttachments.KEY)) {
            reason = "前一动作收势未结束，等待左臂附件归还";
            return false;
        }
        Object arms = ship.getCustomData().get(ZetaRifleModes.ARM_ACTION_KEY);
        if (arms != null && arms != this) return false;
        Object flag = ship.getCustomData().get(SWING);
        if (Boolean.TRUE.equals(flag)) {
            reason = "另一个光剑动作占用左臂";
            return false;
        }
        oldFlagPresent = ship.getCustomData().containsKey(SWING);
        oldFlag = flag;
        ship.setCustomData(ZetaRifleModes.ARM_ACTION_KEY, this);
        try {
            pose = new ZetaTetherPose(ship, this);
            ship.setCustomData(FLAG_OWNER, this);
            ship.setCustomData(SWING, Boolean.TRUE);
        } catch (RuntimeException failure) {
            releasePose();
            throw failure;
        }
        ensureRenderer();
        activeCombo = true;
        queued = false;
        awaitingChain = false;
        chainTimer = 0f;
        lastBody = 0f;
        WeaponAPI arm = ZetaRifleMount.slot(ship, "ARM_L");
        lastBlade = clampAngle(shortest((arm == null ? blade : arm).getCurrAngle() - ship.getFacing()), halfArc());
        previousPos.set(ship.getLocation());
        previousFacing = ship.getFacing();
        beginMove(firstMove, true);
        return true;
    }

    private void beginMove(ComboMove next, boolean fromRest) {
        move = next;
        moveTime = 0f;
        queued = false;
        awaitingChain = false;
        chainTimer = 0f;
        progress = 0f;
        nativeBursts++;
        hitThisMove.clear();
        nearby.clear();
        contactEffects.endSwing();
        startBody = fromRest ? 0f : lastBody;
        startBlade = lastBlade;
        float aim = aimAngle();
        aimRelative = clampAngle(shortest(aim - ship.getFacing()), halfArc());
        attackBearing = aim;
        if (SWING_FLUX_COST > 0f && !ship.getFluxTracker().isOverloadedOrVenting()) {
            ship.getFluxTracker().increaseFlux(SWING_FLUX_COST, false);
        }
        switch (next) {
            case SINGLE_1 -> {
                stage = Stage.RIGHT_CUT;
                assist.begin(bladeRange());
                reason = "单手连段第一段 · 右斩";
            }
            case SINGLE_2 -> {
                stage = Stage.LEFT_SLASH;
                assist.begin(bladeRange());
                reason = "单手连段第二段 · 左斩";
            }
            case SINGLE_3 -> {
                stage = Stage.STAB;
                acquireThrustTarget();
                if (validTarget(comboTarget)) {
                    attackBearing = angleFromShip(comboTarget.getLocation());
                    aimRelative = clampAngle(shortest(attackBearing - ship.getFacing()), halfArc());
                } else {
                    attackBearing = aimAngle();
                    aimRelative = clampAngle(shortest(attackBearing - ship.getFacing()), halfArc());
                }
                reason = "单手连段第三段 · 前冲突刺";
            }
        }
    }

    private static ComboMove nextMove(ComboMove current) {
        return switch (current) {
            case SINGLE_1 -> ComboMove.SINGLE_2;
            case SINGLE_2 -> ComboMove.SINGLE_3;
            case SINGLE_3 -> ComboMove.SINGLE_1;
        };
    }

    private float swingStart() { return move == ComboMove.SINGLE_3 ? SINGLE_THRUST_START : SINGLE_SWING_START; }
    private float sweepDuration() { return move == ComboMove.SINGLE_3 ? SINGLE_THRUST_SWEEP : SINGLE_SWEEP; }
    private float recoverAt() { return swingStart() + sweepDuration(); }
    private float recoveryDuration() { return move == ComboMove.SINGLE_3 ? SINGLE_THRUST_RECOVERY : SINGLE_RECOVERY; }

    private void ensureRenderer() {
        if (renderer == null) {
            renderer = new ZetaSaberBladeRenderer(engine, blade);
            engine.addLayeredRenderingPlugin(renderer);
        }
    }

    private void nativeStep(float dt) {
        requireThread();
        if (closed || engine.isPaused()) return;
        if (!Float.isFinite(dt) || dt < 0) throw new IllegalArgumentException("Invalid native saber step");
        weaponSteps++;
        // 由连招控制器接管全部挥砍节奏，屏蔽原生 0.6s 蓄力与 1.5s 冷却阻塞
        blade.setForceNoFireOneFrame(true);

        String blockReason = blocked();
        if (!blockReason.isEmpty()) {
            if (activeCombo || pose != null || followup != null && !followup.terminal()) {
                cancel(blockReason);
            } else {
                reason = blockReason;
            }
            suppress();
            publish();
            return;
        }
        if (!activeCombo || pose == null) {
            publish();
            return;
        }

        // 控制权校验：玩家切走武器组或关闭自动开火时安全收招
        if (followup == null) {
            boolean controlLost = aiControlled
                    ? (firingGroup == null || (piloting() && !firingGroup.isAutofiring()))
                    : (!piloting() || firingGroup != ship.getSelectedGroupAPI());
            if (controlLost) {
                stopCombo("切换武器组，收刀结束连段");
                publish();
                return;
            }
        }

        if (awaitingChain) {
            chainTimer += dt;
            float q = smooth(clamp(chainTimer / Math.max(.001f, RECOVERY_SECONDS)));
            lastBody = mix(lastBody, 0f, Math.min(1f, dt * 7f));
            lastBlade = mix(lastBlade, 0f, Math.min(1f, dt * 7f));
            pose.advanceSaber(dt, lastBody, lastBlade);
            reassert();
            if (chainTimer >= CHAIN_WINDOW || q >= 1f && chainTimer >= .42f) {
                stopCombo("连段窗口结束，收刀回位");
            }
            previousPos.set(ship.getLocation());
            previousFacing = ship.getFacing();
            publish();
            return;
        }

        float end = recoverAt() + recoveryDuration();
        float prevTime = moveTime;
        float nextTime = Math.min(end, moveTime + dt);
        float first = Math.max(prevTime, swingStart());
        float last = Math.min(nextTime, recoverAt());
        if (last > first) {
            advanceSweepContacts(first, last, dt);
        } else {
            contactEffects.endSwing();
        }
        moveTime = nextTime;

        float bodyDeg = evalBody(move, moveTime);
        float bladeRel = evalBlade(move, moveTime);
        float axialShift = evalAxialShift(move, moveTime);
        lastBody = bodyDeg;
        lastBlade = bladeRel;
        progress = clamp((moveTime - swingStart()) / sweepDuration());
        pose.advanceSaber(dt, lastBody, lastBlade, axialShift);
        reassert();

        // 突刺/挥砍推进辅助（玩家手动或 AI 驾驶时生效；玩家手操下由自动开火触发时不抢舵）
        if (!(aiControlled && piloting())) {
            applyMovementAssist(dt);
        }

        float ext = comboExtension();
        if (ext > 0f && !engine.isInFastTimeAdvance()) {
            Vector2f root = liveEmitterWorld();
            Global.getSoundPlayer().playLoop("moci_wpn_beam_sabre", blade, 1f, ext, root, ship.getVelocity());
        }

        if (moveTime >= end) {
            // 钢索追击自动打完三段后结算成功
            if (followup != null && !followup.terminal()) {
                if (move != ComboMove.SINGLE_3) {
                    beginMove(nextMove(move), false);
                } else {
                    followup.state = NativeFollowupState.SUCCEEDED;
                    followup.detail = "钢索单手三段追击完成";
                    stopCombo("钢索三段追击完成");
                }
            } else if (queued) {
                beginMove(nextMove(move), false);
            } else {
                awaitingChain = true;
                chainTimer = 0f;
                stage = Stage.RECOVERY;
                reason = "连段衔接窗口中，可继续点击派生下一段";
            }
        }

        previousPos.set(ship.getLocation());
        previousFacing = ship.getFacing();
        publish();
    }

    private void applyMovementAssist(float dt) {
        if (move == ComboMove.SINGLE_3) {
            float speed = THRUST_MAX_SPEED * profile((moveTime - .16f) * (1f / .18f), 1f)
                    * (1f - profile((moveTime - .62f) * (1f / .26f), 1f));
            if (validTarget(comboTarget)) {
                Vector2f origin = ship.getLocation(), enemy = comboTarget.getLocation();
                float gap = Misc.getDistance(origin, enemy)
                        - hullReachToward(comboTarget, origin) - hullReachToward(ship, enemy) - 16f;
                speed = Math.min(speed, Math.max(0f, gap) * 6.5f);
                attackBearing = angleFromShip(enemy);
                float err = shortest(attackBearing - ship.getFacing());
                float targetOmega = Math.max(-180f, Math.min(180f, err * 6.5f));
                float blend = (float) -Math.expm1(-dt * 12f);
                ship.setAngularVelocity(ship.getAngularVelocity() + (targetOmega - ship.getAngularVelocity()) * blend);
            }
            if (speed > 1f) {
                double rad = Math.toRadians(attackBearing);
                float vx = speed * (float) Math.cos(rad);
                float vy = speed * (float) Math.sin(rad);
                float k = (float) -Math.expm1(-dt * 14f);
                ship.getVelocity().x += (vx - ship.getVelocity().x) * k;
                ship.getVelocity().y += (vy - ship.getVelocity().y) * k;
            }
            return;
        }
        if (assist.update(dt) && assist.velocity(assistVel)) {
            float k = (float) -Math.expm1(-dt * 10f);
            ship.getVelocity().x += (assistVel.x - ship.getVelocity().x) * k;
            ship.getVelocity().y += (assistVel.y - ship.getVelocity().y) * k;
        }
    }

    private float evalBlade(ComboMove m, float t) {
        float half = halfArc();
        float inward = -half; // 左手内侧（向右）
        float outward = half; // 左手外侧（向左）
        if (m == ComboMove.SINGLE_1) {
            if (t < SINGLE_SWING_START) return blend(startBlade, inward, t * (1f / SINGLE_SWING_START), 1.25f);
            if (t < recoverAt()) return blend(inward, outward, (t - SINGLE_SWING_START) * (1f / SINGLE_SWEEP), 1.45f);
            return blend(outward, 0f, (t - recoverAt()) * (1f / SINGLE_RECOVERY), .80f);
        }
        if (m == ComboMove.SINGLE_2) {
            if (t < SINGLE_SWING_START) return blend(startBlade, outward, t * (1f / SINGLE_SWING_START), 1.25f);
            if (t < recoverAt()) return blend(outward, inward, (t - SINGLE_SWING_START) * (1f / SINGLE_SWEEP), 1.45f);
            return blend(inward, 0f, (t - recoverAt()) * (1f / SINGLE_RECOVERY), .80f);
        }
        // SINGLE_3 前冲突刺
        float wind = half * .36f;
        float aim = clampAngle(aimRelative, half * .55f);
        if (t < SINGLE_THRUST_START) return blend(startBlade, wind, t * (1f / SINGLE_THRUST_START), 1.2f);
        if (t < recoverAt()) return blend(wind, aim, (t - SINGLE_THRUST_START) * (1f / (SINGLE_THRUST_SWEEP * .45f)), 1.5f);
        return blend(aim, 0f, (t - recoverAt()) * (1f / SINGLE_THRUST_RECOVERY), .80f);
    }

    private float evalAxialShift(ComboMove m, float t) {
        if (m != ComboMove.SINGLE_3) return 0f;
        // 蓄势时左臂明显后撤（-9px），突刺瞬间猛力前捅（+13px），收招回位
        if (t < SINGLE_THRUST_START) return blend(0f, -9f, t * (1f / SINGLE_THRUST_START), 1.25f);
        if (t < recoverAt()) return blend(-9f, 13f, (t - SINGLE_THRUST_START) * (1f / (SINGLE_THRUST_SWEEP * .45f)), 1.55f);
        return blend(13f, 0f, (t - recoverAt()) * (1f / SINGLE_THRUST_RECOVERY), .82f);
    }

    private float evalBody(ComboMove m, float t) {
        if (m == ComboMove.SINGLE_1) {
            if (t < SINGLE_SWING_START) return blend(startBody, -18f, t * (1f / SINGLE_SWING_START), 1.2f);
            if (t < recoverAt()) return blend(-18f, 22f, (t - SINGLE_SWING_START) * (1f / SINGLE_SWEEP), 1.35f);
            return blend(22f, 0f, (t - recoverAt()) * (1f / SINGLE_RECOVERY), .82f);
        }
        if (m == ComboMove.SINGLE_2) {
            if (t < SINGLE_SWING_START) return blend(startBody, 22f, t * (1f / SINGLE_SWING_START), 1.2f);
            if (t < recoverAt()) return blend(22f, -20f, (t - SINGLE_SWING_START) * (1f / SINGLE_SWEEP), 1.35f);
            return blend(-20f, 0f, (t - recoverAt()) * (1f / SINGLE_RECOVERY), .82f);
        }
        // SINGLE_3：左臂在 +Y 侧，躯干 +24° 逆时针旋转将左肩大幅拉后蓄势，突刺瞬间顺时针甩至 -24° 将左肩猛力顶出
        if (t < SINGLE_THRUST_START) return blend(startBody, 24f, t * (1f / SINGLE_THRUST_START), 1.2f);
        if (t < recoverAt()) return blend(24f, -24f, (t - SINGLE_THRUST_START) * (1f / (SINGLE_THRUST_SWEEP * .48f)), 1.5f);
        return blend(-24f, 0f, (t - recoverAt()) * (1f / SINGLE_THRUST_RECOVERY), .82f);
    }

    float comboExtension() {
        if (!activeCombo || awaitingChain) return 0f;
        if (moveTime < recoverAt()) {
            float igniteStart = Math.max(0f, swingStart() - IGNITION);
            return blend(0f, 1f, (moveTime - igniteStart) * (1f / IGNITION), 1f);
        }
        return blend(1f, 0f, (moveTime - recoverAt()) * (1f / (.65f * recoveryDuration())), 1f);
    }

    private float bladeRange() {
        float base = blade.getRange();
        if (!Float.isFinite(base) || base <= 0f) base = blade.getSpec().getMaxRange();
        if (base <= 0f) base = 150f;
        return ZetaOverdriveLifecycle.immune(ship) ? base * 1.25f : base;
    }

    private Vector2f liveEmitterWorld() {
        Vector2f fp = blade.getFirePoint(0);
        if (fp != null && finite(fp.x, fp.y)) return new Vector2f(fp);
        return new Vector2f(blade.getLocation());
    }

    ComboBladeSample liveBladeSample() {
        float ext = comboExtension();
        if (!isComboActive() || ext <= .001f) return null;
        Vector2f root = liveEmitterWorld();
        float heading = blade.getCurrAngle();
        double rad = Math.toRadians(heading);
        float ux = (float) Math.cos(rad), uy = (float) Math.sin(rad);
        float reach = bladeRange() * ext;
        float visible = visibleLength(root, ux, uy, reach);
        if (visible < 1f) return null;
        return new ComboBladeSample(root.x, root.y, ux * visible, uy * visible, ext, 30f);
    }

    private float visibleLength(Vector2f root, float ux, float uy, float reach) {
        if (nearby.isEmpty()) return reach;
        Vector2f tip = new Vector2f(root.x + ux * reach, root.y + uy * reach);
        float length = reach;
        for (CombatEntityAPI entity : nearby) {
            if (!(entity instanceof ShipAPI s) || !s.isAlive() || s.isPhased()) continue;
            Vector2f edge = surface(s, root, tip);
            if (edge != null) length = Math.min(length, Misc.getDistance(root, edge));
        }
        return length;
    }

    private void advanceSweepContacts(float first, float last, float dt) {
        Vector2f now = ship.getLocation();
        float reach = bladeRange();
        float travel = Misc.getDistance(now, previousPos) + 70f;
        nearby.clear();
        for (ShipAPI other : engine.getShips()) {
            if (other.getOwner() != 1 - ship.getOwner() || !other.isAlive() || other.isPiece()
                    || other.isPhased() || other.getCollisionClass() == CollisionClass.NONE) continue;
            float radius = other.getCollisionRadius();
            if (other.getShield() != null && other.getShield().isOn()) {
                radius = Math.max(radius, other.getShield().getRadius()
                        + Misc.getDistance(other.getLocation(), other.getShield().getLocation()));
            }
            float maxR = reach + radius + travel + other.getVelocity().length() * dt;
            float dx = other.getLocation().x - now.x, dy = other.getLocation().y - now.y;
            if (dx * dx + dy * dy <= maxR * maxR) nearby.add(other);
        }
        if (blade.getSpec().hasTag("MOCI_BLADE")) {
            for (MissileAPI m : engine.getMissiles()) {
                if (m.getOwner() == 1 - ship.getOwner() && !m.isFlare() && !m.isFizzling() && !m.isFading()
                        && m.getCollisionClass() != CollisionClass.NONE && !hitThisMove.contains(m)
                        && engine.isMissileAlive(m)) {
                    float maxR = reach + m.getCollisionRadius() + travel + m.getVelocity().length() * dt;
                    float dx = m.getLocation().x - now.x, dy = m.getLocation().y - now.y;
                    if (dx * dx + dy * dy <= maxR * maxR) nearby.add(m);
                }
            }
        }
        if (nearby.isEmpty()) {
            contactEffects.endSwing();
            return;
        }
        float rotation = shortest(ship.getFacing() - previousFacing);
        int steps = Math.max(1, (int) Math.ceil((last - first) * INV_SAMPLE_SECONDS));
        float invSteps = 1f / steps;
        float invDt = dt > 1e-5f ? 1f / dt : 0f;
        float invTimeMult = 1f / Math.max(.01f, ship.getMutableStats().getTimeMult().getModifiedValue());
        Vector2f slotLocal = blade.getSlot().getLocation();
        Vector2f prevRoot = null, prevTip = null;
        float prevAge = 0f;
        for (int i = 0; i <= steps && !nearby.isEmpty(); i++) {
            float t = first + (last - first) * i * invSteps;
            float frac = clamp((t - moveTime) * invDt + 1f);
            float sx = previousPos.x + (now.x - previousPos.x) * frac;
            float sy = previousPos.y + (now.y - previousPos.y) * frac;
            float facing = previousFacing + rotation * frac;
            float rel = evalBlade(move, t);
            float heading = facing + rel;
            double fRad = Math.toRadians(facing);
            float fc = (float) Math.cos(fRad), fs = (float) Math.sin(fRad);
            double hRad = Math.toRadians(heading);
            float hx = (float) Math.cos(hRad), hy = (float) Math.sin(hRad);
            // ARM_L_SOURCE slot location + axial thrust shift + turretOffset (30, -3.5)
            float axial = evalAxialShift(move, t);
            float rx = sx + fc * slotLocal.x - fs * slotLocal.y + hx * (30f + axial) + hy * 3.5f;
            float ry = sy + fs * slotLocal.x + fc * slotLocal.y + hy * (30f + axial) - hx * 3.5f;
            Vector2f root = new Vector2f(rx, ry);
            Vector2f tip = new Vector2f(rx + hx * reach, ry + hy * reach);
            float age = (1f - frac) * dt * invTimeMult;

            CombatEntityAPI nearest = null;
            Vector2f nearestPoint = null;
            float nearestDistSq = Float.POSITIVE_INFINITY;
            for (int j = nearby.size() - 1; j >= 0; j--) {
                CombatEntityAPI target = nearby.get(j);
                Vector2f rootNow = inTargetFrame(root, target, age);
                Vector2f tipNow = inTargetFrame(tip, target, age);
                Vector2f point = surface(target, rootNow, tipNow);
                if (point == null && prevRoot != null) {
                    Vector2f lastTip = inTargetFrame(prevTip, target, prevAge);
                    Vector2f lastRoot = inTargetFrame(prevRoot, target, prevAge);
                    point = surface(target, lastTip, tipNow);
                    if (point == null) point = surface(target, lastRoot, rootNow);
                    if (point == null) point = surface(target, lastRoot, tipNow);
                }
                if (point == null) continue;
                float dx = point.x - rootNow.x, dy = point.y - rootNow.y;
                float d2 = dx * dx + dy * dy;
                if (d2 < nearestDistSq) {
                    nearest = target;
                    nearestDistSq = d2;
                    nearestPoint = point;
                }
            }
            if (i > 0) {
                Vector2f from = nearest == null ? root : inTargetFrame(root, nearest, age);
                boolean hullContact = nearest instanceof ShipAPI && !shieldCovers(nearest, nearestPoint);
                contactEffects.advanceContact((last - first) * invSteps, engine, from,
                        nearest == null ? tip : nearestPoint, nearest, hullContact, HIT_FRINGE,
                        clamp((t - swingStart()) / sweepDuration()));
            }
            if (nearest != null && !hitThisMove.contains(nearest)) {
                strike(nearest, nearestPoint);
            }
            prevRoot = root;
            prevTip = tip;
            prevAge = age;
        }
    }

    private void strike(CombatEntityAPI target, Vector2f point) {
        hitThisMove.add(target);
        float damage = Moci_MeleeDamage.calculateFullDamage(blade, 1f);
        float emp = target instanceof ShipAPI ? damage * .2f : 0f;
        engine.applyDamage(blade, target, point, damage, blade.getDamageType(), emp, false, false, ship, true);
        if (!engine.isInFastTimeAdvance()) {
            Global.getSoundPlayer().playSound("moci_wpn_beam_sabre_hit", 1f, .55f, point, target.getVelocity());
        }
    }

    private void acquireThrustTarget() {
        if (validTarget(comboTarget)) return;
        ShipAPI selected = ship.getShipTarget();
        if (validTarget(selected)) {
            comboTarget = selected;
            return;
        }
        comboTarget = null;
        float best = 650f;
        for (ShipAPI other : engine.getShips()) {
            if (!validTarget(other) || other.isStationModule()) continue;
            float gap = Misc.getDistance(ship.getLocation(), other.getLocation()) - other.getCollisionRadius();
            if (gap < best) {
                best = gap;
                comboTarget = other;
            }
        }
    }

    private boolean validTarget(ShipAPI candidate) {
        return candidate != null && candidate.getOwner() == 1 - ship.getOwner() && candidate.isAlive()
                && !candidate.isHulk() && !candidate.isPiece() && !candidate.isPhased()
                && engine.isEntityInPlay(candidate) && engine.isAwareOf(ship.getOwner(), candidate);
    }

    private static float hullReachToward(ShipAPI hull, Vector2f from) {
        Vector2f center = hull.getLocation();
        BoundsAPI bounds = hull.getExactBounds();
        if (bounds == null) return hull.getCollisionRadius();
        bounds.update(center, hull.getFacing());
        Vector2f edge = CollisionUtils.getCollisionPoint(from, center, hull);
        return edge == null ? hull.getCollisionRadius() : Misc.getDistance(center, edge);
    }

    private static Vector2f inTargetFrame(Vector2f point, CombatEntityAPI target, float age) {
        Vector2f v = target.getVelocity();
        Vector2f now = new Vector2f(point.x + v.x * age, point.y + v.y * age);
        if (age > 0f && target.getAngularVelocity() != 0f) {
            Vector2f center = target.getLocation();
            float x = now.x - center.x, y = now.y - center.y;
            double a = Math.toRadians(target.getAngularVelocity() * age);
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            now.set(center.x + x * c - y * s, center.y + x * s + y * c);
        }
        return now;
    }

    private static boolean shieldCovers(CombatEntityAPI target, Vector2f point) {
        ShieldAPI shield = target.getShield();
        return shield != null && shield.isOn() && shield.isWithinArc(point)
                && Misc.getDistance(point, shield.getLocation()) <= shield.getRadius() + 1f;
    }

    private static Vector2f surface(CombatEntityAPI target, Vector2f from, Vector2f to) {
        if (target instanceof MissileAPI) {
            return Misc.intersectSegmentAndCircle(from, to, target.getLocation(), target.getCollisionRadius());
        }
        Vector2f hull;
        if (target.getExactBounds() != null) {
            target.getExactBounds().update(target.getLocation(), target.getFacing());
            hull = CollisionUtils.getCollisionPoint(from, to, target);
        } else {
            hull = Misc.getDistance(from, target.getLocation()) <= target.getCollisionRadius() ? from
                    : Misc.intersectSegmentAndCircle(from, to, target.getLocation(), target.getCollisionRadius());
        }
        ShieldAPI shield = target.getShield();
        if (shield == null || !shield.isOn()) return hull;
        Vector2f edge = Misc.intersectSegmentAndCircle(from, to, shield.getLocation(), shield.getRadius());
        if (edge != null && shield.isWithinArc(edge)
                && (hull == null || Misc.getDistance(from, edge) <= Misc.getDistance(from, hull))) {
            return edge;
        }
        return hull;
    }

    private void stopCombo(String why) {
        activeCombo = false;
        queued = false;
        awaitingChain = false;
        aiControlled = false;
        firingGroup = null;
        comboTarget = null;
        hitThisMove.clear();
        nearby.clear();
        contactEffects.endSwing();
        releasePose();
        stage = Stage.IDLE;
        reason = why;
    }

    private String blocked() { return blocked(null); }

    private String blocked(Object outgoingArmOwner) {
        if (!ship.isAlive() || ship.isHulk() || ship.wasRemoved() || !engine.isEntityInPlay(ship) || engine.isCombatOver()) {
            return "机体或战场失效";
        }
        if (!ZetaRifleModes.msForm(ship)) return "仅完整MS形态使用军刀";
        if (ship.controlsLocked() || ship.getFluxTracker().isOverloadedOrVenting()
                || ship.isHoldFire() || ship.isHoldFireOneFrame()) {
            return "机体控制、过载或排幅阻止军刀";
        }
        if (blade.isDisabled() || blade.isForceDisabled()) return "真实左刀部位失效";
        Object arms = ship.getCustomData().get(ZetaRifleModes.ARM_ACTION_KEY);
        boolean handingOff = outgoingArmOwner != null && arms == outgoingArmOwner;
        if (arms != null && arms != this && !handingOff) return "其他技能占用双臂";
        if (pose != null && arms != this) return "军刀动作租约已失效";
        if (pose == null && ship.getCustomData().containsKey(LeftArmAttachments.KEY) && !handingOff) {
            return "前一动作收势未结束，等待左臂附件归还";
        }
        ZetaRifleModes rifle = ZetaRifleModes.instance(ship);
        if (pose == null && rifle != null
                && !Set.of("IDLE", "COOLDOWN").contains(String.valueOf(rifle.status().get("phase")))) {
            return "步枪动作尚未归还";
        }
        return "";
    }

    float bladeAngle() { return blade.getCurrAngle(); }

    private float aimAngle() {
        Vector2f to = followup != null && !followup.terminal() ? followup.worldPoint() : null;
        if (to == null && validTarget(comboTarget)) to = comboTarget.getLocation();
        if (to == null && engine.getPlayerShip() == ship && ship.getMouseTarget() != null
                && Vector2f.sub(ship.getMouseTarget(), ship.getLocation(), null).lengthSquared() > 1f) {
            to = ship.getMouseTarget();
        }
        ShipAPI target = ship.getShipTarget();
        if (to == null && validTarget(target)) to = target.getLocation();
        if (to == null) return ship.getFacing();
        return angleFromShip(to);
    }

    private float angleFromShip(Vector2f point) {
        return (float) Math.toDegrees(Math.atan2(point.y - ship.getLocation().y, point.x - ship.getLocation().x));
    }

    private float halfArc() { return Math.max(1f, Math.min(47.5f, blade.getSlot().getArc() * .5f)); }

    public static Frame preparation(float charge, float side, float aim, float halfArc, float start) {
        if (!finite(charge, side, aim, halfArc, start) || halfArc <= 0 || halfArc > 47.5f || side > 0 || side < -BODY_SIDE) {
            throw new IllegalArgumentException("Finite native saber preparation required");
        }
        float c = clamp(charge), target = clampAngle(aim, halfArc), draw = clampAngle(target - DRAW_BLADE, halfArc);
        float body = Math.min(DRAW_BODY, Math.max(0, MAX_SHOULDER_RELATIVE + draw));
        if (c < DRAW_FRACTION) {
            float q = smooth(c / DRAW_FRACTION);
            return new Frame(Stage.DRAW, body * q, mix(clampAngle(start, halfArc), draw, q), c);
        }
        float q = smooth((c - DRAW_FRACTION) / (1 - DRAW_FRACTION));
        return new Frame(Stage.WARMUP, mix(body, side, q), mix(draw, target, q), c);
    }

    public static Frame sequence(float progress, float side, float aim, float halfArc) {
        if (!finite(progress, side, aim, halfArc) || halfArc <= 0 || halfArc > 47.5f || side > 0 || side < -BODY_SIDE) {
            throw new IllegalArgumentException("Finite original saber articulation required");
        }
        float p = clamp(progress), start = clampAngle(aim, halfArc);
        if (p < .22f) return new Frame(Stage.STAB, side, start, p);
        if (p < .57f) {
            float q = smooth((p - .22f) / .35f);
            return new Frame(Stage.RIGHT_CUT, side * (1 - q), mix(start, -halfArc, q), p);
        }
        if (p < .63f) return new Frame(Stage.RIGHT_CUT, 0, -halfArc, p);
        float q = smooth((p - .63f) / (FINAL_SWEEP_END - .63f));
        return new Frame(Stage.LEFT_SLASH, FINAL_LEFT_BODY * q, mix(-halfArc, halfArc, q), p);
    }

    private void suppress() { blade.setForceNoFireOneFrame(true); blade.stopFiring(); }
    private boolean validDamage() { return !closed && pose != null && ship.getCustomData().get(ZetaRifleModes.ARM_ACTION_KEY) == this && blocked().isEmpty(); }
    static boolean nativeBladeVisible(WeaponAPI weapon) {
        ZetaSaberMotion own = instance(weapon == null ? null : weapon.getShip());
        return own != null && own.rayPhase(weapon) != 0;
    }

    public static float cumulativeDamageFraction(Stage phase) {
        return switch (Objects.requireNonNull(phase)) {
            case STAB -> .25f;
            case RIGHT_CUT -> .60f;
            case LEFT_SLASH -> 1f;
            default -> 0f;
        };
    }

    @Override public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (weapon != blade) return;
        nativeStep(amount);
        reassert();
        originalWeaponCalls++;
    }

    @Override public void beamFrame(CombatEngineAPI engine, BeamAPI beam) {
        if (beam == null || beam.getWeapon() != blade) return;
        ensureRenderer();
        renderer.observeAndHide(beam);
        reassert();
        if (validDamage()) originalBeamCalls++;
        else mutedCallbacks++;
    }

    @Override public void lateReassert(WeaponAPI weapon) { if (weapon == blade) reassert(); }
    @Override public boolean ownsAim(WeaponAPI weapon) { return weapon == blade && pose != null; }
    @Override public boolean isActionActive(WeaponAPI weapon) { return weapon == blade && validDamage(); }
    @Override public float damageBudgetFraction(WeaponAPI weapon) { return weapon == blade && validDamage() ? 1f : 0f; }
    @Override public int rayPhase(WeaponAPI weapon) { return weapon == blade && isComboActive() && comboExtension() > .01f ? 1 : 0; }
    @Override public long trailSwing(WeaponAPI weapon) { return weapon == blade ? nativeBursts : -1; }
    @Override public float collisionProgress(WeaponAPI weapon) { return weapon == blade ? progress : 0f; }

    public static void reassert(WeaponAPI weapon) {
        LeftArmAttachments.apply(weapon);
        ZetaSaberMotion own = instance(weapon == null ? null : weapon.getShip());
        if (own != null) own.reassert();
    }

    private void reassert() {
        if (pose == null || ship.getCustomData().get(ZetaRifleModes.ARM_ACTION_KEY) != this) return;
        ZetaTetherPose.apply(blade);
        if (follow != null) {
            follow.setForceNoFireOneFrame(true);
            follow.stopFiring();
            ZetaTetherPose.apply(follow);
        }
        WeaponAPI arm = ZetaRifleMount.slot(ship, "ARM_L");
        if (arm != null) ZetaTetherPose.apply(arm);
        WeaponAPI cover = ZetaRifleMount.slot(ship, "SHIELD_L_COVER");
        if (cover != null) ZetaTetherPose.apply(cover);
    }

    public void cancel(String why) {
        requireThread();
        if (closed) return;
        boolean request = followup != null && !followup.terminal();
        if (activeCombo || pose != null || request) {
            cancellations++;
            stopCombo(why);
        }
        if (request) {
            followup.state = NativeFollowupState.CANCELLED;
            followup.detail = why;
        }
        publish();
    }

    private void releasePose() {
        try {
            if (pose != null) pose.close();
        } finally {
            pose = null;
            if (ship.getCustomData().get(FLAG_OWNER) == this) {
                if (Boolean.TRUE.equals(ship.getCustomData().get(SWING))) {
                    if (oldFlagPresent) ship.setCustomData(SWING, oldFlag);
                    else ship.removeCustomData(SWING);
                }
                ship.removeCustomData(FLAG_OWNER);
            }
            if (ship.getCustomData().get(ZetaRifleModes.ARM_ACTION_KEY) == this) {
                ship.removeCustomData(ZetaRifleModes.ARM_ACTION_KEY);
            }
        }
    }

    public Map<String, Object> status() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("closed", closed);
        r.put("stage", stage.name());
        r.put("move", move.name());
        r.put("active", isComboActive());
        r.put("awaitingChain", awaitingChain);
        r.put("weaponSteps", weaponSteps);
        r.put("moveTime", moveTime);
        r.put("burstProgress", progress);
        r.put("nativeBursts", nativeBursts);
        r.put("nativeFollowup", followup == null ? Map.of() : followup.status());
        r.put("originalWeaponCallbacks", originalWeaponCalls);
        r.put("originalBeamCallbacks", originalBeamCalls);
        r.put("mutedCallbacks", mutedCallbacks);
        r.put("cancellations", cancellations);
        r.put("bodyDegrees", lastBody);
        r.put("bladeRelative", lastBlade);
        r.put("sourceAngle", blade.getCurrAngle());
        r.put("reason", reason);
        r.put("pose", pose == null ? Map.of() : pose.status());
        return Collections.unmodifiableMap(r);
    }

    private void publish() {
        if (followup != null && !followup.terminal()) {
            followup.state = pose == null ? NativeFollowupState.WAITING_NATIVE
                    : awaitingChain ? NativeFollowupState.RECOVERING
                    : comboExtension() > .01f ? NativeFollowupState.STRIKING : NativeFollowupState.PREPARING;
            followup.detail = reason;
        }
        ship.setCustomData(KEY, status());
    }

    private void requireThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Saber motion requires native battle thread");
    }

    @Override public void close() {
        requireThread();
        if (closed) return;
        if (engine != null && inputPlugin != null) engine.removePlugin(inputPlugin);
        if (renderer != null) {
            renderer.release();
            renderer = null;
        }
        Moci_BladeMotionRegistry.unregister(blade, this);
        if (followup != null && !followup.terminal()) {
            followup.state = NativeFollowupState.CANCELLED;
            followup.detail = "军刀控制器已关闭";
        }
        stopCombo("军刀控制器已关闭");
        closed = true;
        stage = Stage.CLOSED;
        if (ship.getCustomData().get(KEY + ".owner") == this) ship.removeCustomData(KEY + ".owner");
        publish();
    }

    private static float profile(float progress, float timing) {
        float t = clamp(progress);
        t /= t + timing * (1f - t);
        return t * t * t * (10f + t * (-15f + 6f * t));
    }

    private static float blend(float from, float to, float progress, float timing) {
        return from + (to - from) * profile(progress, timing);
    }

    private static Vector2f rotate(Vector2f point, float degrees) {
        double r = Math.toRadians(degrees);
        float c = (float) Math.cos(r), s = (float) Math.sin(r);
        return new Vector2f(point.x * c - point.y * s, point.x * s + point.y * c);
    }

    private static float clamp(float n) { return Float.isFinite(n) ? Math.max(0f, Math.min(1f, n)) : 0f; }
    private static float smooth(float n) { float t = clamp(n); return t * t * (3f - 2f * t); }
    private static float mix(float a, float b, float t) { return a + (b - a) * t; }
    private static float shortest(float a) { return ((a % 360f) + 540f) % 360f - 180f; }
    private static float clampAngle(float n, float half) { return Math.max(-half, Math.min(half, n)); }
    private static boolean finite(float... values) { for (float v : values) if (!Float.isFinite(v)) return false; return true; }
    private static List<Float> point(Vector2f p) { return p == null ? List.of() : List.of(p.x, p.y); }
}
