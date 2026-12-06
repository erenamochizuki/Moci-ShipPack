package data.scripts.weapons.units;

import xi.arsenal.*;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/**
 * 海牛 / 夜莺的单组“点击点射、长按蓄力照射”控制器（用户 2026-12-05 定，规则照搬 Z 光束步枪）。
 *
 * <ul>
 *   <li>短按（不到 0.2 秒）：放行 ARM_R_SOURCE 上原有步枪的一次原生射击。</li>
 *   <li>长按：蓄力 0.2～3 秒，伤害倍率 1～2.5；松手后隐藏槽里的原生连续光束照射固定 1.5 秒。</li>
 *   <li>锁定目标满足处决条件时松手：整机转向目标（海牛再加甩枪动作），这一发伤害 ×2，带时缓。</li>
 *   <li>点射与照射共用一个弹仓，每次照射扣 1 发；AI 驾驶时只用原生点射。</li>
 * </ul>
 *
 * <p>所有伤害都来自真实安装的原生武器，本类只负责放行/禁火、对齐枪口与姿态。
 * 由步枪自己的每帧回调惰性创建；改武器组只在总线相位里做，不在武器迭代中做。</p>
 */
public final class Moci_MsRifleModes implements AutoCloseable, Moci_CombatSink {
    public static final String KEY = "xi.arsenal.msRifle";
    /** 与柯西 / Z 相同：照射时长固定 1.5 秒，蓄力只涨伤害倍率。 */
    public static final float MIN_HOLD = .2f, FULL_HOLD = 3f, DURATION = 1.5f, MAX_DAMAGE = 2.5f, COOLDOWN = 2.4f,
            EXECUTION_FACING_GRACE = 3f;
    public enum Phase { IDLE, HOLDING, PRESENTING, RELEASING, FIRING, COOLDOWN, CLOSED }

    private final ShipAPI ship;
    private final CombatEngineAPI engine;
    private final Moci_MsRifleProfile profile;
    private WeaponAPI pulse, beam;
    private Moci_MsRifleMagazine ammo;
    private AutoCloseable poseLease;
    private RifleBracedPose bracePose;
    private final RifleStancePolicy stancePolicy = new RifleStancePolicy();
    private boolean installed, closed, fireDown, mappedInput, tapPending, confirmed, whipRelease, wasLocal;
    private Phase phase = Phase.IDLE;
    private float hold, scale = 1, width, fired, presenting, wait, cooldown;
    private ShipAPI executionTarget;
    private RifleExecutionTimeLease executionTime;
    private float executionElapsed, executionRecovery = -1, executionRecoveryFactor = 1, executionFactor = 1;
    private long shots, executions, cancellations;
    private String reason = "就绪";

    private Moci_MsRifleModes(ShipAPI ship, CombatEngineAPI engine, Moci_MsRifleProfile profile) {
        this.ship = ship; this.engine = engine; this.profile = profile; width = profile.minWidth;
    }

    /** 武器回调调用：只登记，真正安装放到下一次总线更新（那时不在武器迭代里，可以安全改武器组）。 */
    public static Moci_MsRifleModes ensure(ShipAPI ship) {
        if (ship == null || Global.getCurrentState() != GameState.COMBAT) return null;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isCombatOver() || !ship.isAlive() || ship.isHulk()) return null;
        Object existing = ship.getCustomData().get(KEY + ".owner");
        if (existing instanceof Moci_MsRifleModes own) return own.closed ? null : own;
        Moci_MsRifleProfile profile = Moci_MsRifleProfile.of(ship);
        if (profile == null) return null;
        Moci_MsRifleModes created = new Moci_MsRifleModes(ship, engine, profile);
        ship.setCustomData(KEY + ".owner", created);
        Moci_CombatBus.register(created);
        return created;
    }

    /** 已安装、可用的控制器；尚未安装或已关闭时返回 null。 */
    public static Moci_MsRifleModes instance(ShipAPI ship) {
        Object value = ship == null ? null : ship.getCustomData().get(KEY + ".owner");
        return value instanceof Moci_MsRifleModes own && own.installed && !own.closed ? own : null;
    }

    private void install() {
        pulse = Moci_MsRifleProfile.find(ship, Moci_MsRifleProfile.SOURCE_SLOT, profile.pulseId);
        beam = Moci_MsRifleProfile.find(ship, Moci_MsRifleProfile.BEAM_SLOT, profile.beamId);
        if (pulse == null || beam == null) throw new IllegalStateException("MS rifle drivers missing on " + ship.getHullSpec().getHullId());
        if (pulse.isBeam() || !beam.isBeam() || beam.isBurstBeam()) throw new IllegalStateException("MS rifle needs a native pulse plus a continuous beam");
        detachBeamGroups();
        Moci_MsRifleProfile.detachFireOffsets(beam);
        ammo = new Moci_MsRifleMagazine(pulse, List.of(pulse, beam));
        if (profile.whip || profile.braced) {
            poseLease = RifleFiringPose.attach(ship, new RifleReleaseRig() {
                public ShipAPI ship() { return ship; }
                public WeaponAPI source() { return pulse; }
                public int standingLegFrame() { return profile.standingLegFrame; }
            });
        }
        wasLocal = playerOwned();
        installed = true;
        prime();
        publish();
    }

    /**
     * 隐藏光束不进任何武器组：只能由本控制器放行，玩家和 AI 都选不到它（和柯西、Z 一样，武器组里只看得到步枪本身）。
     * 游戏会把内置的隐藏光束自动编成单独一组；只把光束拿出来会留下一个空组，选中空组时原版
     * WeaponGroup.getActiveWeapon 直接 IndexOutOfBounds 崩溃（2026-12-05 实测）。所以连空组一起删掉，再把选中组对回原来那组。
     * 公开 API 不能删武器组，沿用 xi.arsenal.RifleUnifiedGroup 的写法：0.98a 原生 Ship.getGroups()。
     */
    private void detachBeamGroups() {
        WeaponGroupAPI selected = ship.getSelectedGroupAPI();
        List<WeaponGroupAPI> emptied = new ArrayList<>();
        for (WeaponGroupAPI group : ship.getWeaponGroupsCopy()) {
            List<WeaponAPI> members = group.getWeaponsCopy();
            boolean had = false;
            for (int i = members.size() - 1; i >= 0; i--) if (members.get(i) == beam) { group.removeWeapon(i); had = true; }
            if (had && group.getWeaponsCopy().isEmpty()) emptied.add(group);
        }
        if (emptied.isEmpty()) return;
        if (!(ship instanceof com.fs.starfarer.combat.entities.Ship nativeShip))
            throw new IllegalStateException("Native ship required to drop the empty MS rifle beam group");
        nativeShip.getGroups().removeIf(group -> emptied.stream().anyMatch(gone -> gone == group));
        nativeShip.setNeedsWeaponGroupUIUpdate(true);
        WeaponGroupAPI wanted = selected == null || emptied.contains(selected) ? ship.getWeaponGroupFor(pulse) : selected;
        int index = wanted == null ? -1 : ship.getWeaponGroupsCopy().indexOf(wanted);
        if (index >= 0) ship.giveCommand(ShipCommand.SELECT_GROUP, null, index);
        else ship.resetSelectedGroup();
    }

    // ---------------------------------------------------------------- 总线
    @Override public void advance(float amount, List<InputEventAPI> events) {
        if (closed) return;
        if (Global.getCombatEngine() != engine || engine.isCombatOver() || !live()) { close(); return; }
        if (!installed) install();
        if (engine.isPaused()) return;
        float time = ship.getMutableStats().getTimeMult().getModifiedValue();
        if (!Float.isFinite(time) || time < 0) throw new IllegalStateException("Invalid MS rifle local time");
        tick(amount * time);
    }

    @Override public void processInput(float amount, List<InputEventAPI> events) {
        if (closed || !installed || events == null || !playerOwned()) return;
        // 暂停菜单、对话框、战术界面打开时：鼠标点击属于界面按钮，不拦截（只处理松手，免得蓄力卡住）。
        boolean uiOwnsMouse = engine.isPaused() || engine.isUIShowingDialog()
                || engine.getCombatUI() != null && (engine.getCombatUI().isShowingCommandUI() || engine.getCombatUI().isShowingDeploymentDialog());
        for (InputEventAPI event : events) {
            if (event == null || event.isConsumed() || event.isRepeat()) continue;
            // 按下被拒绝时没有蓄力可放：松手不再走释放流程，状态栏留着被拒绝的原因。
            if (event.isControlUpEvent("SHIP_FIRE") && (fireDown || mappedInput)) { if (fireDown) requestFire(false); mappedInput = false; if (!uiOwnsMouse) event.consume(); }
            else if (!uiOwnsMouse && event.isControlDownEvent("SHIP_FIRE") && pulseSelected()) { mappedInput = true; requestFire(true); event.consume(); }
        }
    }

    /** 照射光学层：海牛同 Z（品红光带 + 枪口蓄能），夜莺同柯西（光带 + 光斑，蓄能用夜莺自己的聚能特效）。 */
    @Override public void renderInWorldCoords(ViewportAPI viewport) {
        if (closed || !installed || viewport == null || ship.isPhased()) return;
        boolean gathering = phase == Phase.HOLDING || phase == Phase.PRESENTING;
        float time = engine.getTotalElapsedTime(false);
        List<BeamAPI> beams = beam.getBeams();
        List<PsychoOpticalRenderer.Segment> segments = new ArrayList<>();
        List<PsychoOpticalRenderer.Flare> flares = new ArrayList<>();
        boolean xi = profile == Moci_MsRifleProfile.NIGHTINGALE;
        int count = 0;
        for (BeamAPI ray : beams) {
            if (++count > RifleChargeOptics.MAX_RAYS || ray.getBrightness() < .001f) continue;
            Vector2f from = ray.getFrom(), to = ray.getTo();
            float ripple = xi ? 1.16f + .035f * (float) Math.sin(time * 17) : 1.10f + .025f * (float) Math.sin(time * 17);
            segments.add(new PsychoOpticalRenderer.Segment(from.x, from.y, to.x, to.y, ray.getWidth() * ripple, ray.getBrightness() * .95f, time * 8, profile.primary, profile.inner, true));
            flares.add(new PsychoOpticalRenderer.Flare(from.x, from.y, beam.getCurrAngle(), (xi ? 30 : 24) + ray.getWidth() * (xi ? .45f : .4f), ray.getBrightness() * .78f, profile.primary, profile.inner, false));
            if (ray.getDamageTarget() != null)
                flares.add(new PsychoOpticalRenderer.Flare(to.x, to.y, time * 56, (xi ? 44 : 36) + ray.getWidth() * (xi ? .55f : .5f), ray.getBrightness() * .85f, profile.primary, profile.inner, true));
        }
        if (!segments.isEmpty()) PsychoOpticalRenderer.render(segments, viewport);
        if (!flares.isEmpty()) PsychoOpticalRenderer.renderFlares(flares, viewport);
        if (profile == Moci_MsRifleProfile.HINU && (gathering || phase == Phase.FIRING)) {
            Vector2f muzzle = pulse.getFirePoint(0);
            RifleChargeOptics.render(muzzle, pulse.getCurrAngle(), time, Math.min(FULL_HOLD, hold), gathering,
                    phase == Phase.FIRING ? fired : -1, 0, muzzle, null, -1, beams, BeamRiflePalette.MAGENTA, viewport);
        }
    }

    // ---------------------------------------------------------------- 输入语义
    public boolean requestFire(boolean down) {
        if (down) {
            if (fireDown) return true;
            String block = blocked();
            if (!block.isEmpty()) return no(block);
            ammo.observe();
            if (phase != Phase.IDLE || cooldown > 0 || pulse.getCooldownRemaining() > 0 || !dark(beam) || ZetaRifleModes.cycleActive(pulse))
                return no("步枪冷却或上次射击未结束");
            if (ammo.reserve() < 1) return no("步枪弹仓为空");
            fireDown = true; hold = 0; confirmed = false; phase = Phase.HOLDING; apply(0);
            reason = "按住蓄力，松手释放"; prime(); publish(); return true;
        }
        if (!fireDown || phase != Phase.HOLDING) return no("没有待释放的蓄力");
        fireDown = false;
        if (hold + 1e-5f < MIN_HOLD) {
            String block = blocked();
            if (!block.isEmpty()) { cancel(block); return no(block); }
            cancel("短按点射");
            if (pulse.getCooldownRemaining() > 0) return no("等待本次点射冷却");
            ammo.observe();
            if (ammo.reserve() < 1) return no("步枪弹仓为空");
            tapPending = true; prime(); publish(); return true;
        }
        String block = blocked();
        if (!block.isEmpty()) { cancel(block); publish(); return false; }
        apply(hold);
        beginRelease();
        prime(); publish(); return true;
    }

    public void cancelCharge(String why) { if (!closed && installed) { cancel(why == null ? "蓄力已取消" : why); publish(); } }

    // ---------------------------------------------------------------- 每帧
    private void tick(float dt) {
        ammo.observe();
        stancePolicy.update(ship.getVelocity().length());
        boolean local = playerOwned();
        if (wasLocal && !local) cancel("驾驶机体已切换");
        wasLocal = local;
        if (activeCharge()) { String block = blocked(); if (!block.isEmpty()) cancel(block); }
        if (tapPending && !pulseSelected()) tapPending = false;
        switch (phase) {
            case HOLDING -> { hold += dt; apply(hold); if (profile == Moci_MsRifleProfile.NIGHTINGALE) Moci_NightingaleOptics.rifleCharge(engine, pulse, Math.min(1, hold * (1f / FULL_HOLD))); }
            case PRESENTING -> {
                presenting += dt;
                if (whipRelease) poseAdvance(RifleFiringPose.Stage.PRESENTING, dt);
                boolean poseReady = !whipRelease || RifleFiringPose.readyForBeam(ship);
                if (poseReady && executionFacingReady()) arm();
            }
            case RELEASING -> { wait += dt; if (wait > .5f) cancel("原生照射首亮未确认，已撤销预留"); }
            case FIRING -> { fired += dt; if (fired >= DURATION) finish("照射完成"); }
            case COOLDOWN -> {
                cooldown = Math.max(0, cooldown - dt * cooldownRate());
                if (cooldown <= 0 && dark(beam)) { phase = Phase.IDLE; confirmed = false; reason = "就绪"; }
            }
            default -> { }
        }
        if (poseLease != null) {
            if (phase == Phase.HOLDING && !stancePolicy.flying()) poseAdvance(RifleFiringPose.Stage.HOLDING, dt);
            else if (phase == Phase.FIRING && whipRelease) poseAdvance(RifleFiringPose.Stage.FIRING, dt);
            else if (phase != Phase.PRESENTING && phase != Phase.RELEASING) poseAdvance(RifleFiringPose.Stage.CLOSING, dt);
        }
        advanceExecution(dt);
        updateBrace(dt);
        align(); prime(); publish(); hud();
    }

    private void poseAdvance(RifleFiringPose.Stage stage, float dt) { if (poseLease != null) RifleFiringPose.advance(ship, stage, dt); }

    private void beginRelease() {
        whipRelease = false;
        boolean execution = beginExecution();
        if (execution) {
            whipRelease = profile.whip && poseLease != null;
            if (whipRelease) { closeBrace(); poseAdvance(RifleFiringPose.Stage.PRESENTING, 0); }
            phase = Phase.PRESENTING; presenting = 0;
            reason = whipRelease ? "处决：转身甩枪对准锁定目标" : "处决：转向锁定目标";
            return;
        }
        // 不处决就不甩枪：站立时保持双手托枪直接照射，飞行时单手照射（与 Z 一致）。
        if (poseLease != null) RifleFiringPose.clear(ship);
        arm();
    }

    private void arm() {
        if (!ammo.reserveBeam()) { cancel("步枪弹仓为空"); return; }
        phase = Phase.RELEASING; wait = 0; reason = "等待原生照射首亮";
    }

    private void confirm() {
        if (phase != Phase.RELEASING || dark(beam)) return;
        if (!ammo.pending()) throw new IllegalStateException("MS rifle native beam lacks its ammunition reservation");
        ammo.confirmBeam(); confirmed = true; phase = Phase.FIRING; fired = 0; shots++;
        if (whipRelease) RifleFiringPose.onNativeFirstLight(ship);
        reason = executionTarget != null ? "处决照射中" : "照射中";
        if (Global.getSoundPlayer() != null) Global.getSoundPlayer().playSound(profile.fireSound, 1, profile.fireVolume, beam.getFirePoint(0), ship.getVelocity());
        publish();
    }

    private void finish(String why) {
        phase = Phase.COOLDOWN; cooldown = Math.max(cooldown, COOLDOWN);
        whipRelease = false; executionTarget = null; fireDown = false; reason = why;
    }

    private void cancel(String why) {
        tapPending = false; whipRelease = false; executionTarget = null;
        pulse.setForceFireOneFrame(false); beam.setForceFireOneFrame(false);
        if (activeCharge()) {
            cancellations++;
            if (confirmed) finish(why);
            else { ammo.cancel(); phase = Phase.IDLE; }
        }
        fireDown = false; mappedInput = false; hold = presenting = wait = 0;
        if (poseLease != null) RifleFiringPose.clear(ship);
        reason = why; prime();
    }

    private void apply(float seconds) {
        float q = Math.max(0, Math.min(1, (seconds - MIN_HOLD) * (1f / (FULL_HOLD - MIN_HOLD))));
        scale = 1 + (MAX_DAMAGE - 1) * q;
        width = profile.minWidth + (profile.maxWidth - profile.minWidth) * q;
    }

    private boolean activeCharge() {
        return phase == Phase.HOLDING || phase == Phase.PRESENTING || phase == Phase.RELEASING || phase == Phase.FIRING;
    }

    // ---------------------------------------------------------------- 托枪（海牛）
    private void updateBrace(float dt) {
        if (!profile.braced) return;
        boolean flying = stancePolicy.flying(), selected = pulseSelected();
        String poseBlock = RifleFiringPose.blockedReason(ship);
        boolean wanted = playerOwned() && !flying && selected && phase != Phase.PRESENTING && !whipRelease
                && !ship.getCustomData().containsKey(RifleFiringPose.KEY) && poseBlock.isEmpty()
                && !ship.getFluxTracker().isOverloadedOrVenting();
        if (!wanted && bracePose != null && (flying || !selected || !poseBlock.isEmpty() || whipRelease)) { closeBrace(); return; }
        if (bracePose == null && wanted) bracePose = new RifleBracedPose(ship, pulse);
        if (bracePose != null) { bracePose.advance(dt, wanted, pulse.getCurrAngle()); if (bracePose.finished()) closeBrace(); }
    }

    private void closeBrace() { if (bracePose != null) { bracePose.close(); bracePose = null; } }

    // ---------------------------------------------------------------- 处决
    /** 蓄力松手时判断能否处决：本地玩家驾驶、锁定目标满足处决条件且在照射射程内，并取得处决时缓。 */
    private boolean beginExecution() {
        if (!playerOwned()) return false;
        ShipAPI target = ship.getShipTarget();
        if (!RifleExecutionGate.evaluate(engine, ship, target).allowed() || !ContentTargetLocks.inRange(ship, target, beam.getRange())) return false;
        // 时缓租约整场只能有一个所有者；取不到就不处决、按普通照射，并留日志（这是正常分支判断，不是吞异常）。
        try { if (executionTime == null) executionTime = new RifleExecutionTimeLease(engine, ship); }
        catch (IllegalStateException unavailable) {
            Global.getLogger(Moci_MsRifleModes.class).warn("[MOCI-MSRIFLE-EXEC] 处决时缓不可用，按普通照射：" + unavailable.getMessage());
            return false;
        }
        executionTarget = target; executionElapsed = 0; executionRecovery = -1; executions++;
        return true;
    }

    private void advanceExecution(float dt) {
        if (executionTarget != null && (phase == Phase.PRESENTING || phase == Phase.RELEASING || phase == Phase.FIRING)) {
            ShipAPI target = executionTarget;
            if (!target.isAlive() || target.isHulk() || target.wasRemoved() || !engine.isEntityInPlay(target)) {
                if (phase == Phase.FIRING) finish("处决目标已击毁，收势"); else cancel("处决目标已失效，撤销处决");
                return;
            }
            if (phase != Phase.FIRING && !RifleExecutionGate.stillLocked(engine, ship, target)) { cancel("处决目标已解锁或切换，撤销处决"); return; }
            XiExecutionFacing.advance(ship, target);
            executionElapsed += dt; executionFactor = 1 + 2 * smoother(executionElapsed * 4f);
            if (executionTime != null && !executionTime.setFactor(executionFactor)) { executionTime = null; executionFactor = 1; }
            return;
        }
        executionTarget = null;
        if (executionTime == null) return;
        if (executionRecovery < 0) { executionRecovery = 0; executionRecoveryFactor = executionFactor; }
        executionRecovery += dt; executionFactor = 1 + (executionRecoveryFactor - 1) * (1 - smoother(executionRecovery * 5f));
        if (executionRecovery >= .2f || !executionTime.setFactor(executionFactor)) closeExecutionTime();
    }

    private boolean executionFacingReady() {
        return executionTarget == null || XiExecutionFacing.ready(ship, executionTarget) || presenting > EXECUTION_FACING_GRACE;
    }
    private boolean executionStrike() { return executionTarget != null && confirmed && phase == Phase.FIRING; }
    private void closeExecutionTime() { if (executionTime != null) { executionTime.close(); executionTime = null; } executionFactor = 1; executionRecovery = -1; }
    private static float smoother(float value) { float t = Math.max(0, Math.min(1, value)); return t * t * t * (t * (t * 6 - 15) + 10); }

    /** 处决时枪口要对准的方向：锁定目标，夹在步枪槽射界内；没有就沿用当前角度。 */
    private float intendedAim() {
        float current = pulse.getCurrAngle();
        Vector2f at = pulse.getLocation();
        if (executionTarget == null || !executionTarget.isAlive() || at == null) return current;
        Vector2f goal = executionTarget.getLocation();
        float wanted = (float) Math.toDegrees(Math.atan2(goal.y - at.y, goal.x - at.x));
        float center = ship.getFacing() + pulse.getSlot().getAngle(), half = pulse.getSlot().getArc() * .5f;
        float offset = ((wanted - center) % 360 + 540) % 360 - 180;
        return center + Math.max(-half, Math.min(half, offset));
    }

    // ---------------------------------------------------------------- 放行 / 对齐
    private void align() {
        // 原版瞄准追踪器被 setCurrAngle 写过后会暂停自动转向，所以只在处决接管枪口时才写。
        boolean owning = executionTarget != null && (phase == Phase.PRESENTING || phase == Phase.RELEASING || phase == Phase.FIRING);
        if (owning) pulse.setCurrAngle(whipRelease ? RifleFiringPose.gunAimAngle(pulse, intendedAim()) : intendedAim());
        if (profile == Moci_MsRifleProfile.HINU && pulse.getEffectPlugin() instanceof HiNuRifleBraceEffect mount) mount.reconcile();
        beam.setCurrAngle(pulse.getCurrAngle());
        Moci_MsRifleProfile.setFirePoint(beam, pulse.getFirePoint(0));
        beam.updateBeamFromPoints();
    }

    private void prime() {
        boolean holdFire = ship.isHoldFire() || ship.isHoldFireOneFrame();
        boolean beamAllowed = phase == Phase.RELEASING || phase == Phase.FIRING;
        if (holdFire || !beamAllowed) beam.setForceNoFireOneFrame(true);
        boolean pulseAllowed = phase == Phase.IDLE && cooldown <= 0
                && (!playerOwned() || tapPending || ZetaRifleModes.cycleActive(pulse) || !pulseSelected());
        if (holdFire || !pulseAllowed) pulse.setForceNoFireOneFrame(true);
    }

    /** 武器自己的 advance 之前：对齐、禁火 / 放行。没有控制器时隐藏光束永远禁火（AI 也开不了它）。 */
    public static void beforeWeapon(WeaponAPI weapon) {
        if (weapon == null || weapon.getShip() == null) return;
        Moci_MsRifleModes own = instance(weapon.getShip());
        if (own == null) { if (Moci_MsRifleProfile.isBeam(weapon)) weapon.setForceNoFireOneFrame(true); return; }
        own.align(); own.prime();
        if (weapon == own.pulse && (own.tapPending || ZetaRifleModes.cycleActive(weapon)) && !weapon.isForceNoFireOneFrame() && own.blocked().isEmpty())
            weapon.setForceFireOneFrame(true);
        if (weapon == own.beam && (own.phase == Phase.RELEASING || own.phase == Phase.FIRING) && !weapon.isForceNoFireOneFrame() && own.blocked().isEmpty())
            weapon.setForceFireOneFrame(true);
    }

    public static void afterWeapon(WeaponAPI weapon) {
        if (weapon == null || weapon.getShip() == null) return;
        Moci_MsRifleModes own = instance(weapon.getShip());
        if (own == null) return;
        if (weapon == own.pulse && ZetaRifleModes.cycleActive(weapon)) own.tapPending = false;
        own.align(); own.confirm();
    }

    private String blocked() {
        if (closed || !live() || Global.getCombatEngine() != engine) return "机体或战场失效";
        if (engine.isPaused() || ship.controlsLocked()) return "机体控制已暂停";
        if (!playerOwned()) return "不是当前本地驾驶机体";
        if (mappedInput && !org.lwjgl.opengl.Display.isActive()) return "窗口失焦，取消本地蓄力";
        if (engine.isUIShowingDialog() || engine.getCombatUI() != null && (engine.getCombatUI().isShowingCommandUI() || engine.getCombatUI().isShowingDeploymentDialog())) return "界面正在占用输入";
        if (ship.getFluxTracker().isOverloadedOrVenting()) return "过载或排幅取消蓄力";
        if (ship.isHoldFire() || ship.isHoldFireOneFrame()) return "机体暂时禁火";
        if (pulse.isDisabled() || pulse.isForceDisabled() || beam.isDisabled() || beam.isForceDisabled()) return "步枪部位已禁用";
        if (!pulseSelected()) return "未选择步枪组";
        String pose = RifleFiringPose.blockedReason(ship);
        return pose;
    }

    private boolean pulseSelected() {
        WeaponGroupAPI selected = ship.getSelectedGroupAPI();
        return selected != null && selected.getWeaponsCopy().contains(pulse);
    }
    private boolean playerOwned() { return engine.getPlayerShip() == ship && ship.getShipAI() == null; }
    private boolean live() { return ship.isAlive() && !ship.isHulk() && !ship.wasRemoved() && engine.isEntityInPlay(ship); }
    private float cooldownRate() {
        float rate = ship.getMutableStats().getEnergyRoFMult().getModifiedValue();
        if (!Float.isFinite(rate) || rate < 0) throw new IllegalStateException("Invalid native energy fire rate");
        return Math.min(100, rate);
    }
    private static boolean dark(WeaponAPI weapon) { return weapon.getBeams().stream().noneMatch(b -> b.getBrightness() > .0001f); }

    // ---------------------------------------------------------------- 读数
    /** 照射伤害倍率：蓄力 1～2.5，处决这一发再 ×2。 */
    public static float firingScale(WeaponAPI weapon) {
        Moci_MsRifleModes own = instance(weapon.getShip());
        return own == null ? 1 : own.scale * (own.executionStrike() ? BeamRifleModes.EXECUTION_DAMAGE_MULT : 1f);
    }
    /** 照射光束的实际宽度（世界单位），蓄力越久越粗，范围见 Moci_MsRifleProfile 的 minWidth / maxWidth。 */
    public static float firingWidth(WeaponAPI weapon) { Moci_MsRifleModes own = instance(weapon.getShip()); return own == null ? -1 : own.width; }
    public Moci_MsRifleProfile profile() { return profile; }
    public WeaponAPI pulse() { return pulse; }

    public Map<String, Object> status() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("profile", profile.name()); row.put("inputPolicy", "SINGLE_GROUP_CLICK_OR_HOLD_RELEASE");
        row.put("phase", phase.name()); row.put("held", hold); row.put("damageScale", scale); row.put("width", width);
        row.put("fired", fired); row.put("cooldown", cooldown); row.put("tapPending", tapPending); row.put("fireDown", fireDown);
        row.put("executionActive", executionTarget != null); row.put("executionFactor", executionFactor); row.put("whip", whipRelease);
        row.put("shots", shots); row.put("executions", executions); row.put("cancellations", cancellations);
        row.put("sharedAmmo", ammo == null ? -1 : ammo.reserve()); row.put("brace", bracePose == null ? Map.of("active", false) : bracePose.status());
        row.put("reason", reason);
        return Collections.unmodifiableMap(row);
    }
    private boolean no(String why) { reason = why; publish(); return false; }
    private void publish() { ship.setCustomData(KEY, status()); }
    private void hud() {
        if (engine.getPlayerShip() != ship) return;
        String title = profile.label + " · " + (executionTarget != null ? "处决照射" : phase == Phase.IDLE ? "点射" : "蓄力照射");
        String text = phase == Phase.HOLDING ? String.format(Locale.ROOT, "蓄力 %.1f秒 · 伤害×%.2f · 松手释放", hold, scale)
                : phase == Phase.IDLE ? "点击点射 / 长按蓄力 · 弹仓 " + ammo.reserve() : reason;
        engine.maintainStatusForPlayerShip(KEY, "graphics/icons/hullsys/high_energy_focus.png", title, text, phase == Phase.COOLDOWN);
    }

    @Override public void close() {
        if (closed) return;
        Moci_CombatBus.unregister(this);
        if (installed) {
            closeBrace();
            cancel("步枪已关闭");
            closeExecutionTime();
            ammo.close();
            if (poseLease != null) {
                try { poseLease.close(); }
                catch (Exception failure) { throw new IllegalStateException("MS rifle pose lease cleanup failed", failure); }
            }
            beam.setForceNoFireOneFrame(true);
        }
        closed = true; phase = Phase.CLOSED;
        if (ship.getCustomData().get(KEY + ".owner") == this) ship.removeCustomData(KEY + ".owner");
        ship.removeCustomData(KEY);
    }
}
