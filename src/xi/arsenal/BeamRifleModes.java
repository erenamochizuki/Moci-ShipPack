package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.WeaponRangeModifier;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.loading.WeaponGroupType;
import data.scripts.weapons.units.Moci_RX104FFLegAnimationController;
import lunalib.lunaSettings.LunaSettings;
import org.lwjgl.input.Keyboard;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.lwjgl.util.vector.Vector2f;
import org.moci.mechlib.api.MechActionAPI;
import org.moci.mechlib.api.MechActionAPI.Action;

/** Authoritative semantic actions separated from the local mapped-input adapter.
 * Native mode groups and actual native first-light own firing/ammunition/flux. */
public final class BeamRifleModes implements AutoCloseable {
    public static final String KEY="xi.arsenal.rifle.modes",CHARGE_SLOT="ARSENAL_RIFLE_CHARGE",XI_CHARGE="Moci_RX_105_rifle_charge",PENELOPE_CHARGE="Moci_RX_104FF_rifle_charge";
    /** 远程接管标记：xi 语义所有权的唯一外部写入点，为将来的机魂/多单位接管预留。
     *  当前全仓无写入方，因此等价于「只有本地驾驶机体拥有 xi 语义」。 */
    public static final String REMOTE_CONTROL=KEY+".remoteControl";
    /** 常驻排查开关（不依赖 devMode）：开启后每条装配/跳过决定都会在日志里留下 [MOCI-RIFLE] 行。 */
    static final boolean TRACE_OWNERSHIP=false;
    /** MAX_HOLD is the legacy normal-full visual alias, never a held-time cap. */
    /** 照射时长固定 1.5 秒（用户 2026-12-05 定）：蓄力只涨伤害倍率 1～2.5×，不再拉长照射。 */
    public static final float MIN_HOLD=.2f,MAX_HOLD=3f,MIN_DURATION=1.5f,MAX_DURATION=1.5f,MAX_DAMAGE_SCALE=2.5f,COOLDOWN=2.4f;
    /** 破限总开关（用户 2026-12-05 关闭）：false 时按住超过 10 秒也只停在满蓄 2.5×，不进破限、不锁右臂。
     *  所有破限表现（伤害、射程、宽度、拉长的甩枪、电弧、宕机）都从 estimate() 的 overlimit 派生，关这一处即全关。 */
    public static final boolean OVERLIMIT_ENABLED=false;
    public static final float NORMAL_FULL_HOLD=MAX_HOLD,OVERLIMIT_HOLD=10f,OVERLIMIT_FULL_HOLD=15f,MAX_ACTUAL_DAMAGE_SCALE=4f,OVERLIMIT_LOCKOUT_SECONDS=5f;
    /** 佩涅罗佩和 Z 超载时的 AI 间隔。柯西实弹只读原生武器冷却。 */
    static final float AI_PULSE_INTERVAL = .60f;
    private static final float AI_RIFLE_FLUX_LIMIT = .75f;
    /** 处决那一发额外 ×2（m01502 裁决）：直接乘进光束伤害倍率本身，HUD 显示的就是这个合成值。
     *  刻意不再使用独立 modifier id —— 那样 HUD 显示与实际伤害是两套数，且容易漏摘。 */
    public static final float EXECUTION_DAMAGE_MULT=2f;
    /** 收势最长时限：姿态正常约 RECOVER_SECONDS 收完；超过这个值无论姿态怎么说都强制释放。 */
    private static final float RECOVERY_DEADLINE=RifleExecutionPose.RECOVER_SECONDS+1f;
    /** 最终伤害倍率上限：处决 ×2 叠加之后仍允许到 4.0× 的原始上限，故为 4.0×2。 */
    public static final float MAX_FINAL_DAMAGE_SCALE=MAX_ACTUAL_DAMAGE_SCALE*EXECUTION_DAMAGE_MULT;
    public enum Mode{PULSE,CHARGE}
    public enum Phase{IDLE,HOLDING,PRESENTING,RELEASING,FIRING,COOLDOWN,CLOSED}
    public record Request(boolean accepted,String reason){}
    public record Charge(float duration,float damageScale,boolean overlimit,float overlimitPower,float rangeMultiplier,float width){}
    private static final Charge XI_BEAM = new Charge(1.5f, 1f, false, 0f, 1f, 48f);
    private static final String XI_SELECTION = KEY + ".xiSelection";
    private static final String XI_COOLDOWN = KEY + ".xiCooldown";
    private final int switchKey;
    // 切档只决定下一发。照射中 mode 仍指向当前正在出光的武器。
    private Mode selectedMode = Mode.PULSE;
    private final Thread owner=Thread.currentThread();
    private final ShipAPI ship;
    private final CombatEngineAPI engine;
    private final WeaponAPI pulse,beam;
    private final Vector2f beamMuzzle = new Vector2f();
    private final RifleUnifiedGroup groups;
    private final UnicornMagnumAmmo ammo;
    private final WeaponRangeModifier rangeModifier;
    /** 自动驾驶不处理玩家输入，也不启动处决。 */
    private final boolean aiMode;
    private final BeamRifleAutofireAI rifleAI;
    private static final String[] SUPPORT = {"ARM_L", "BODY"};
    private boolean background, aiPrepared, aiWantsBeam, pressPending;
    private ShipAPI openingTarget;
    private double nextPenelopePulse;
    private Mode mode=Mode.PULSE;
    private Phase phase=Phase.IDLE;
    private boolean fireDown,confirmed,closed,wasLocal,mappedInput,pulseTapQueued;
    private float hold,duration,scale=1,fired,cooldown,wait,presenting;
    private double localElapsed,firstLightLocal=-1;
    private String reason="就绪",authorityOwner="";
    /** 抬枪阶段最后卡在哪道闸门上；只写进 status 供排查，不显示给玩家，不参与任何判定。 */
    private String gateNote="";
    /** 处决门（锁定 + 超载/残血/无防护之一）的只读判定结论；详细原因只写进 status 供排查，不参与任何判定。 */
    private String executionNote="";
    /** 处决门此刻是否放行；状态栏只显示这一个结论。 */
    private boolean executionOpen;
    private long authorityEpoch,shots,cancellations;
    private BooleanSupplier authority;
    private float activeRangeMult=1,shotWidth=42,overlimitPower,lockoutRemaining,lockoutAge=-1;
    private boolean overlimit,lockoutPending,lockoutApplied,rangeNeedsReset;
    private long lockoutEpoch;
    private double watchdogElapsed;
    private int staleTicks;
    private final boolean executionProfile;
    public static final int PULSE_EXECUTION_ROUNDS=14;
    private double pulseDeadline;
    private boolean pulseExecution;
    private int pulseExecutionRounds;
    private final RifleStancePolicy stancePolicy=new RifleStancePolicy();
    private final XiSingleHandRecoil singleRecoil;
    private final XiPulseExecutionSpread.Recoil pulseGunShake=new XiPulseExecutionSpread.Recoil();
    private float executionPresentationSeconds() {
        return DskRifleCurveV2.toPresentation(overlimit ? overlimitPower : 0f).total();
    }
    private boolean sampleXi(){return XiRifleIdentity.isXi(ship);}

    private RifleExecutionPose executionPose;
    private RifleExecutionTimeLease executionTime;
    private ShipAPI executionTarget;
    private RifleBracedPose bracePose;
    private boolean whipRelease;
    private ShipAPI pendingExecutionTarget;
    private Map<String,Object> executionEntry=Map.of(),lastExecution=Map.of();
    private float executionElapsed,executionRecovery,executionFactor=1,executionRecoveryFactor=1,executionMaxFactor=1;
    /** 原生首亮之后的照射计时：时缓只在这段时间里递增。 */
    private float executionStrike;
    private boolean executionRecovering;
    private long executionAttempts,executionShots,executionCancelled;
    public BeamRifleModes(ShipAPI ship){this(ship,null);}
    BeamRifleModes(ShipAPI ship,UnicornMagnumGroups.Access groupAccess){
        this.ship=Objects.requireNonNull(ship);
        engine=Objects.requireNonNull(Global.getCombatEngine());
        pulse=ship.getAllWeapons().stream()
                .filter(w->BeamRiflePalette.isOwnRifle(w.getId())&&w.getSlot()!=null&&"ARM_R_SOURCE".equals(w.getSlot().getId()))
                .findFirst()
                .orElseThrow(()->new IllegalStateException("Owned visible right rifle missing"));
        String id=BeamRiflePalette.PENELOPE_WEAPON.equals(pulse.getId())?PENELOPE_CHARGE:XI_CHARGE;
        beam=ship.getAllWeapons().stream()
                .filter(w->id.equals(w.getId())&&w.getSlot()!=null&&CHARGE_SLOT.equals(w.getSlot().getId()))
                .findFirst()
                .orElseThrow(()->new IllegalStateException("Owned native charge rifle missing: "+id));
        if(!beam.isBeam()||beam.isBurstBeam()||pulse.isBeam())throw new IllegalStateException("Expected native pulse plus continuous beam");
        if(ship.getCustomData().containsKey(KEY+".owner"))throw new IllegalStateException("Rifle mode owner already installed");
        executionProfile=sampleXi();
        aiMode=!controlOwned(ship,engine);
        switchKey = executionProfile && !aiMode ? xiSwitchKey() : 0;
        if (executionProfile) {
            if (!aiMode && ship.getCustomData().get(XI_SELECTION) instanceof Mode previous) {
                selectedMode = mode = previous;
            }
            if (ship.getCustomData().get(XI_COOLDOWN) instanceof Float remaining && remaining > 0f) {
                cooldown = remaining;
                phase = Phase.COOLDOWN;
            }
            applyCharge(XI_BEAM);
        }
        rifleAI = aiMode || executionProfile ? BeamRifleAutofireAI.forPulse(ship, pulse) : null;
        rangeModifier=new WeaponRangeModifier(){
            public float getWeaponRangePercentMod(ShipAPI s,WeaponAPI w){return 0;}
            public float getWeaponRangeFlatMod(ShipAPI s,WeaponAPI w){return 0;}
            public float getWeaponRangeMultMod(ShipAPI s,WeaponAPI w){return s==ship&&w==beam?activeRangeMult:1;}
        };
        // Installation runs on one combat thread. Record each inverse before a native setter can fail.
        Deque<Runnable> rollback = new ArrayDeque<>();
        try {
            singleRecoil = executionProfile && ship instanceof com.fs.starfarer.combat.entities.Ship
                    ? new XiSingleHandRecoil(ship, pulse) : null;
            if (singleRecoil != null) rollback.push(singleRecoil::close);
            int oldPulseAmmo = pulse.getAmmo(), oldBeamAmmo = beam.getAmmo();
            var tracker = beam.getAmmoTracker();
            float oldRegen = tracker.getAmmoPerSecond();
            rollback.push(() -> tracker.setAmmoPerSecond(oldRegen));
            rollback.push(() -> beam.setAmmo(oldBeamAmmo));
            rollback.push(() -> pulse.setAmmo(oldPulseAmmo));
            ammo = new UnicornMagnumAmmo(pulse, beam);
            if (aiMode) {
                groups = null;
                RifleUnifiedGroup.unlistBeam(ship, beam, groupAccess);
            } else {
                WeaponGroupAPI previousGroup = ship.getSelectedGroupAPI();
                groups = groupAccess == null ? new RifleUnifiedGroup(ship, pulse, beam)
                        : new RifleUnifiedGroup(ship, pulse, beam, groupAccess);
                rollback.push(() -> {
                    if (previousGroup == null) ship.resetSelectedGroup();
                    else {
                        int index = ship.getWeaponGroupsCopy().indexOf(previousGroup);
                        if (index >= 0) ship.giveCommand(ShipCommand.SELECT_GROUP, null, index);
                    }
                });
                rollback.push(groups::close);
            }
            rollback.push(() -> ship.removeListener(rangeModifier));
            ship.addListener(rangeModifier);
            wasLocal = engine.getPlayerShip() == ship;
            rollback.push(() -> {
                if (ship.getCustomData().get(KEY + ".owner") == this) ship.removeCustomData(KEY + ".owner");
            });
            ship.setCustomData(KEY + ".owner", this);
            if (!aiMode) {
                boolean oldPulseBlock = pulse.isForceNoFireOneFrame(), oldBeamBlock = beam.isForceNoFireOneFrame();
                rollback.push(() -> pulse.setForceNoFireOneFrame(oldPulseBlock));
                rollback.push(() -> beam.setForceNoFireOneFrame(oldBeamBlock));
            }
            prime();
            Map<String,Object> state = status();
            Object previous = ship.getCustomData().get(KEY);
            rollback.push(() -> {
                if (ship.getCustomData().get(KEY) == state) {
                    if (previous == null) ship.removeCustomData(KEY);
                    else ship.setCustomData(KEY, previous);
                }
            });
            ship.setCustomData(KEY, state);
        } catch (RuntimeException | LinkageError failure) {
            closed = true;
            for (Runnable undo : rollback) {
                try { undo.run(); }
                catch (RuntimeException | LinkageError cleanup) {
                    if (failure != cleanup) failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }
    /** 玩家手动驾驶或显式远程接管时才接受扳机输入。 */
    public static boolean controlOwned(ShipAPI ship,CombatEngineAPI engine){
        if(ship==null)return false;
        /* 判据是 ShipAI，不是 getPlayerShip()：玩家亲手驾驶的舰没有 ShipAI；
           一旦按 U 进入 UI 自动驾驶，引擎立刻给它挂上 ShipAI，从此与非玩家舰完全同构，
           开火本就该走 AI 逻辑。显式远程接管（REMOTE_CONTROL）仍按玩家语义处理。 */
        if(Boolean.TRUE.equals(ship.getCustomData().get(REMOTE_CONTROL)))return true;
        return ship.getShipAI()==null;
    }
    public static boolean controlOwned(ShipAPI ship){return controlOwned(ship,Global.getCombatEngine());}
    /** 结构装配判据：与所有权无关，只看这条船体有没有装齐「可见步枪 + 蓄力枪」。 */
    public static boolean supports(ShipAPI ship){
        return ship!=null
                &&!ship.isFighter()
                &&!ship.isStationModule()
                &&ship.getAllWeapons().stream().anyMatch(w->BeamRiflePalette.isOwnRifle(w.getId()));
    }
    /** 手动与自动驾驶都由同一宿主管理步枪。 */
    public static boolean hostEligible(ShipAPI ship){
        return supports(ship)&&(controlOwned(ship)||aiDrivable(ship));
    }
    private static boolean aiDrivable(ShipAPI ship){
        return ship!=null&&ship.isAlive()&&!ship.isHulk()&&!ship.wasRemoved();
    }
    /** true 表示自动驾驶。 */
    public boolean aiMode(){return aiMode;}
    boolean managed() { return executionProfile && MechActions.managed(ship); }
    private boolean automatic() { return aiMode || background; }
    private boolean allowed() { return !managed() || MechActions.allowed(ship, MechActions.RIFLE); }
    private boolean supportAllowed() {
        return managed() ? MechActions.owns(ship, MechActions.RIFLE, "ARM_L")
                : !FullSalvoPose.isBlockingRifle(ship);
    }
    private boolean rifleBlocked() {
        return managed() ? !allowed() : FullSalvoPose.isBlockingRifle(ship);
    }
    private boolean active(WeaponGroupAPI group) {
        return group != null && (group.getType() != WeaponGroupType.ALTERNATING || group.getActiveWeapon() == pulse);
    }
    private boolean manualGroup() {
        WeaponGroupAPI group = ship.getWeaponGroupFor(pulse);
        return group == ship.getSelectedGroupAPI() && active(group);
    }
    boolean automaticPulseAllowed() {
        return automatic() && pulseTapQueued && allowed() && blockAi().isEmpty() && !pulse.isForceNoFireOneFrame();
    }
    /** The AI can track a nearby ship with its rifle before the hull AI has a hard lock. */
    ShipAPI trackedShip() { return rifleAI == null ? null : rifleAI.getTargetShip(); }
    public static BeamRifleModes instance(ShipAPI ship){
        Object p=ship==null?null:ship.getCustomData().get(KEY+".owner");
        return p instanceof BeamRifleModes m&&!m.closed?m:null;
    }
    public static boolean isCharge(WeaponAPI w){return w!=null&&(XI_CHARGE.equals(w.getId())||PENELOPE_CHARGE.equals(w.getId()));}
    public WeaponAPI source(){check();return pulse;}
    public WeaponAPI chargeWeapon(){check();return beam;}
    public float shotOverlimitPower(){check();return overlimit?overlimitPower:0;}
    public boolean rightArmLocked(){check();return lockoutPending||lockoutRemaining>0;}
    private float presentationSeconds(){
        return executionPose!=null
                ?executionPresentationSeconds()
                :pendingExecutionTarget!=null
                        ?RifleBracedPose.EXIT_SECONDS+executionPresentationSeconds()
                        :RifleBracedPose.ENTER_SECONDS;
    }
    /** Existing semantic schema identifies real arm attacks. No slot-name similarity or shared damage state is used. */
    static Set<String> boundRightArmSlots(Map<?,?> aliases,Map<?,?> capabilities,Collection<String> attacks){
        Object root=aliases.get("ARM_R");
        if(!(root instanceof String canonical)||!(capabilities.get(canonical) instanceof Map<?,?> description)||!"ARM_R".equals(description.get("bodySlot")))return Set.of();
        Set<String> result=new TreeSet<>();
        for(String slot:attacks)if(canonical.equals(aliases.get(slot)))result.add(slot);
        return Collections.unmodifiableSet(result);
    }
    private List<WeaponAPI> rightArmAttacks(){
        List<WeaponAPI> attacks=ship.getAllWeapons().stream().filter(w->!w.isDecorative()&&w.getSlot()!=null).limit(MociWeaponTargetBindings.MAX_WEAPONS).toList();
        Set<String> slots=Set.of();
        Object raw=engine.getCustomData().get(MociWeaponTargetBindings.KEY);
        if(raw instanceof Map<?,?> bridge&&bridge.get("schema") instanceof Number n&&n.intValue()==1
                &&bridge.get("bindings") instanceof Map<?,?> bindings&&bindings.get(ship) instanceof Map<?,?> aliases
                &&bridge.get("capabilities") instanceof Map<?,?> caps&&caps.get(ship) instanceof Map<?,?> descriptions)
            slots=boundRightArmSlots(aliases,descriptions,attacks.stream().map(w->w.getSlot().getId()).toList());
        Set<String> bound=slots;
        return attacks.stream().filter(w->w==pulse||w==beam||bound.contains(w.getSlot().getId())).toList();
    }
    public static Charge estimate(float held){
        if(!Float.isFinite(held)||held<0)throw new IllegalArgumentException("Hold duration must be finite and nonnegative");
        float q=Math.max(0,Math.min(1,(held-MIN_HOLD)/(NORMAL_FULL_HOLD-MIN_HOLD)));
        boolean over=OVERLIMIT_ENABLED&&held>OVERLIMIT_HOLD;
        float power=over?.2f+.8f*Math.max(0,Math.min(1,(held-OVERLIMIT_HOLD)/(OVERLIMIT_FULL_HOLD-OVERLIMIT_HOLD))):0;
        return new Charge(MIN_DURATION+(MAX_DURATION-MIN_DURATION)*q,over?MAX_DAMAGE_SCALE+(MAX_ACTUAL_DAMAGE_SCALE-MAX_DAMAGE_SCALE)*power:1+(MAX_DAMAGE_SCALE-1)*q,over,power,1+.25f*power,over?110+30*power:42+18*q);
    }
    /** Host-side controller capability. Caller authenticates and binds its player before installing this guard. */
    public Request bindAuthority(String controller,long epoch,BooleanSupplier valid){
        check();
        if(controller==null||controller.isBlank()||epoch<=authorityEpoch||valid==null)return no("控制代次无效");
        cancel("控制权已重新绑定");
        authorityOwner=controller;
        authorityEpoch=epoch;
        authority=valid;
        publish();
        return new Request(true,"权威动作控制已绑定");
    }
    public void releaseAuthority(String controller,long epoch){
        check();
        if(authority!=null&&authorityOwner.equals(controller)&&authorityEpoch==epoch){cancel("控制权已释放");authority=()->false;publish();}
    }
    private static int xiSwitchKey() {
        if (Global.getSettings() != null && Global.getSettings().getModManager() != null
                && Global.getSettings().getModManager().isModEnabled("lunalib")) {
            Integer configured = LunaSettings.getInt("moci_shippack", "Moci_RifleModeSwitchKey");
            if (configured != null && configured > 0 && configured < Keyboard.KEYBOARD_SIZE) return configured;
        }
        return Keyboard.KEY_G;
    }

    public Request requestMode(Mode wanted){
        check();
        Objects.requireNonNull(wanted);
        if(groups==null)return no("AI 载机不接管原生武器组");
        if(!live())return no("机体失效");
        if (executionProfile) {
            if (!manualGroup()) return no("未选择步枪组");
            if (wanted != selectedMode) {
                clearXiTrigger();
                selectedMode = wanted;
                ship.setCustomData(XI_SELECTION, wanted);
                if (!shotInProgress()) mode = wanted;
            }
            publish();
            return new Request(true, "步枪模式已切换");
        }
        if(wanted!=mode)cancel("切换步枪模式");
        if(!groups.select(wanted==Mode.CHARGE))return no("原生武器组已被移除");
        mode=wanted;
        publish();
        return new Request(true,"原生武器组选择已请求");
    }
    static boolean isShortTap(float heldSeconds) {
        return heldSeconds + 1e-5f < MIN_HOLD;
    }
    public Request requestFire(boolean down){
        check();
        selection();
        if (aiMode) return no("AI使用原生武器语义");
        if (executionProfile) return xiFire(down);
        if (down) {
            if (!fireDown) {
                if (pulseTapQueued || pulse.isInBurst()) return no("等待本次点射结束");
                mode = Mode.CHARGE;
            }
            return beginCharge();
        }
        if (fireDown && phase == Phase.HOLDING && isShortTap(hold)) {
            String why = block();
            if (!why.isEmpty()) {
                cancel(why);
                return no(why);
            }
            cancel("短按点射");
            mode = Mode.PULSE;
            return requestPulseShot();
        }
        return releaseCharge();
    }
    private boolean shotInProgress() {
        return phase == Phase.PRESENTING || phase == Phase.RELEASING || phase == Phase.FIRING;
    }

    static void collect(ShipAPI ship, Action action, float dt) {
        BeamRifleModes own = instance(ship);
        if (own != null && own.executionProfile && own.aiMode != controlOwned(ship))
            own.collect(action, dt);
    }

    private void collect(Action action, float dt) {
        WeaponGroupAPI group = ship.getWeaponGroupFor(pulse);
        boolean selected = group == ship.getSelectedGroupAPI() && active(group);
        if (!selected) fireDown = mappedInput = pressPending = false;
        boolean busy = shotInProgress() || executionPose != null || pendingExecutionTarget != null
                || pulse.isInBurst() || !dark();
        // A shot retains its original source through first light and recovery. Do not turn a
        // selected automatic shot into a manual execution (or interrupt it on a group switch).
        if (!busy) {
            boolean next = !aiMode && authority == null && engine.getPlayerShip() == ship
                    && group != null && group != ship.getSelectedGroupAPI() && group.isAutofiring() && active(group);
            if (background != next) {
                background = next;
                rifleAI.reset();
                pulseTapQueued = false;
            }
        }
        aiPrepared = false;
        if (busy) {
            action.commit();
            return;
        }
        if (automatic()) {
            if (!active(group) || !blockAi().isEmpty()) return;
            boolean beamReady = phase == Phase.IDLE && cooldown <= 0f;
            aiWantsBeam = rifleAI.updateXi(engine, beam, dt, beamReady, null);
            aiPrepared = true;
            if (rifleAI.getTargetShip() == null) return;
            boolean ready = ship.getFluxLevel() < AI_RIFLE_FLUX_LIMIT && ammo.reserve() > 0
                    && (aiWantsBeam ? beamReady : pulse.getCooldownRemaining() <= 0f);
            action.request(ready ? MechActionAPI.NORMAL : 1);
        } else {
            if (!selected || !live() || weaponsSuppressed() || ship.controlsLocked() || ship.isPhased()
                    || ship.getFluxTracker().isOverloadedOrVenting()) return;
            boolean ready = (pressPending || fireDown || pulseTapQueued) && ammo.reserve() > 0
                    && (selectedMode == Mode.PULSE ? pulse.getCooldownRemaining() <= 0f : phase == Phase.IDLE);
            action.request(ready ? MechActionAPI.MANUAL : 1);
        }
        // A flying Xi only needs the right arm. The optional pair is all-or-nothing and
        // yields to an independent left-hand action even when the rifle is manually fired.
        float max = RifleStancePolicy.MAX_BRACED_SPEED;
        if (ship.getVelocity().lengthSquared() <= max * max || !automatic()
                && selectedMode == Mode.CHARGE && (pressPending || fireDown) && ship.getShipTarget() != null)
            action.prefer(SUPPORT);
    }

    static void afterDecision(ShipAPI ship, float dt) {
        BeamRifleModes own = instance(ship);
        if (own == null || !own.executionProfile || own.aiMode == controlOwned(ship)) return;
        if (!own.supportAllowed()) own.closeBrace();
        own.advance(dt);
        own.pressPending = false;
        own.applyDecision();
    }

    /** Projectile triggers are sampled before their effect runs. Only write them here, once. */
    private void applyDecision() {
        boolean permitted = allowed() && block().isEmpty();
        boolean pulseWanted = permitted && (pulseExecution ? firingOpening() : pulseTapQueued);
        boolean beamWanted = permitted && !pulseExecution && firingOpening();
        if (pulseWanted && !pulse.isForceNoFireOneFrame()) pulse.setForceFireOneFrame(true);
        else if (!pulse.isInBurst() || !permitted) pulse.setForceNoFireOneFrame(true);
        if (beamWanted && !beam.isForceNoFireOneFrame()) beam.setForceFireOneFrame(true);
        else beam.setForceNoFireOneFrame(true);
    }

    private void clearXiTrigger() {
        fireDown = mappedInput = pressPending = false;
        if (pulseTapQueued) {
            pulseTapQueued = false;
            pulse.setForceFireOneFrame(false);
        }
    }

    private Request xiFire(boolean down) {
        if (!down) {
            fireDown = false;
            return new Request(true, "停止连续射击");
        }
        if (managed()) {
            if (!manualGroup()) return no("未选择步枪组");
            fireDown = pressPending = true;
            return new Request(true, "已按下扳机");
        }
        String why = block();
        if (!why.isEmpty()) return no(why);
        fireDown = true;
        ammo.observe();
        advanceXiTrigger();
        return new Request(true, "已按下扳机");
    }

    private void advanceXiTrigger() {
        if (!shotInProgress()) mode = selectedMode;
        if (!fireDown && !pulseTapQueued && !pressPending) return;
        if (managed() && !allowed()) {
            if (!manualGroup() || weaponsSuppressed() || ship.controlsLocked() || ship.isPhased()
                    || ship.getFluxTracker().isOverloadedOrVenting()) clearXiTrigger();
            else pulseTapQueued = false;
            return;
        }
        if (!block().isEmpty() || rifleBlocked() || ship.isPhased()) {
            clearXiTrigger();
            return;
        }
        if (!fireDown && pulseTapQueued && localElapsed >= pulseDeadline) clearXiTrigger();
        if ((!fireDown && !pressPending) || shotInProgress() || pulseExecution || executionPose != null
                || pendingExecutionTarget != null || ammo.reserve() < 1 || !dark()) return;
        if (mode == Mode.PULSE) {
            // 单击只保留已就绪的一发，按住时由原生冷却和 onFire 驱动下一发。
            if (pulseTapQueued || pulse.isInBurst() || pulse.getCooldownRemaining() > 0f) return;
            queueXiPulse();
        } else if (phase == Phase.IDLE && cooldown <= 0f && !pulse.isInBurst()) {
            presentBeam(XI_BEAM);
        }
    }

    private void queueXiPulse() {
        pulseTapQueued = true;
        pulseDeadline = localElapsed + .35;
        if (!managed() && !pulse.isForceNoFireOneFrame()) pulse.setForceFireOneFrame(true);
    }

    private Request beginCharge(){
        if(lockoutPending||lockoutRemaining>0)return no(String.format(Locale.ROOT,"破限后右臂武装宕机 %.1f秒",lockoutPending?OVERLIMIT_LOCKOUT_SECONDS:lockoutRemaining));
        if(fireDown)return new Request(true,"保持蓄力");
        if(phase==Phase.PRESENTING||phase==Phase.RELEASING){cancel("上一次释放未完成，重新开始蓄力");}
        String block=block();
        if(!block.isEmpty())return no(block);
        if(phase!=Phase.IDLE)return no("步枪状态未就绪："+phase.name());
        if(cooldown>0||!dark())return no("步枪冷却或光束余辉未结束");
        /* 点射冷却只属于点射模式，蓄力模式不受它影响 */
        if(mode==Mode.PULSE&&pulse.getCooldownRemaining()>.0001f)return no("点射冷却未完成");
        ammo.observe();if(ammo.reserve()<1)return no("步枪弹仓为空");
        fireDown=true;hold=0;confirmed=false;overlimit=false;overlimitPower=0;lockoutApplied=false;activeRangeMult=1;shotWidth=42;firstLightLocal=-1;phase=Phase.HOLDING;reason="按住蓄力，松手照射";executionNote="";executionOpen=false;
        prime();
        publish();
        return new Request(true,reason);
    }
    private Request releaseCharge(){
        if(!fireDown||phase!=Phase.HOLDING)return new Request(false,reason);
        fireDown=false;
        String block=block();
        if(!block.isEmpty()){cancel(block);return no(block);}
        if(isShortTap(hold)){cancel("蓄力不足0.2秒");return no(reason);}
        return presentBeam(estimate(hold));
    }
    private Request presentBeam(Charge charge) {
        applyCharge(charge);
        confirmed = false;
        firstLightLocal = -1f;
        executionOpen = false;
        executionNote = "";
        phase=Phase.PRESENTING;presenting=wait=fired=0;confirmed=false;
        if(executionProfile&&!aiMode){ // 处决姿态与时间缓只属于本地驾驶机体语义，AI 不触发。
            ShipAPI target=ship.getShipTarget();
            RifleExecutionGate.Snapshot candidate=RifleExecutionGate.evaluate(engine,ship,target);
            executionEntry=candidate.status();
            executionNote=executionVerdict(candidate,target);
            if(candidate.allowed()&&supportAllowed()&&engine.getPlayerShip()==ship&&ContentTargetLocks.inRange(ship,target,beam.getRange())
                    &&(!sampleXi()||startExecutionTime())){
                if(bracePose!=null){
                    pendingExecutionTarget=target;
                    reason="处决窗口："+candidate.reason()+" · 同一发锁定射击";
                }else if(beginExecution(target)){
                    reason="处决窗口："+candidate.reason()+" · 同一发锁定射击";
                }else{
                    /* 处决动作起不来（骨架被别的动作占用、租约冲突、曲线不可用）时，
                       绝不允许吞掉这一发：beginExecution() 保持 PRESENTING 并已写好降级 reason，
                       下面 armAfterPresenting() 按普通托握照射继续。 */
                }
            }else reason="普通照射";
        }else reason="端枪对准后照射";
        if(sampleXi()&&!aiMode&&executionPose==null&&pendingExecutionTarget==null)startXiChargePose();
        prime();
        align();
        if(executionPose==null&&pendingExecutionTarget==null)armAfterPresenting();
        publish();
        return new Request(true,reason);
    }
    public Request requestPulseShot(){
        check();if(aiMode)return no("AI使用原生武器语义");selection();if(ship.getSelectedGroupAPI()!=groups.pulseGroup||engine.isPaused()||ship.controlsLocked()||ship.isHoldFire()||ship.isHoldFireOneFrame()||pulse.isDisabled()||pulse.isForceDisabled()||engine.getPlayerShip()!=ship&&authority==null)return no("当前点射控制不可用");ammo.observe();if(ammo.reserve()<1)return no("步枪弹仓为空");if(mode!=Mode.PULSE||phase!=Phase.IDLE||executionPose!=null||pendingExecutionTarget!=null||pulse.getCooldownRemaining()>0||!live()||ship.getFluxTracker().isOverloadedOrVenting()||rightArmLocked())return no("点射尚未就绪");
        // 手动驾驶只发一枚实弹。旧连射动作只供显式绑定的外部控制器调用，也遵守原生冷却。
        if (executionProfile && authority == null) {
            if (managed()) pressPending = true;
            else queueXiPulse();
            return new Request(true, "实弹射击");
        }
        if (managed() && (!allowed() || !supportAllowed())) return no("步枪姿态尚未就绪");
        ShipAPI target=ship.getShipTarget();var entry=RifleExecutionGate.evaluate(engine,ship,target);executionEntry=entry.status();
        if(!sampleXi()||!entry.allowed()){queueXiPulse();return new Request(true,"原生点射");}
        if(engine.getPlayerShip()!=ship||!ContentTargetLocks.inRange(ship,target,pulse.getRange()))return no("处决目标不可达");
        pulseExecution=true;pulseExecutionRounds=0;pulseGunShake.reset();confirmed=false;overlimit=false;overlimitPower=0;activeRangeMult=1;lockoutApplied=false;duration=3f;phase=Phase.PRESENTING;presenting=wait=fired=0;
        if(!startExecutionTime()){pulseExecution=false;phase=Phase.IDLE;return no("处决时间控制不可用");}
        if(bracePose!=null)pendingExecutionTarget=target;else if(!beginExecution(target)){pulseExecution=false;phase=Phase.IDLE;closeExecutionTime();return no(reason);}
        prime();publish();return new Request(true,"点射处决准备");
    }
    public static void nativePulseFired(WeaponAPI weapon){
        nativePulseFired(weapon,null);
    }
    public static void nativePulseFired(WeaponAPI weapon,DamagingProjectileAPI projectile){
        BeamRifleModes m=instance(weapon.getShip());
        if(m==null || weapon!=m.pulse)return;
        if (m.automatic()) {
            if (!m.executionProfile) m.nextPenelopePulse = m.localElapsed + AI_PULSE_INTERVAL;
            m.pulseTapQueued = false;
            m.rifleAI.allowPulse(false);
            if (m.singleHand()) m.singleRecoil.trigger();
            return;
        }
        m.pulseTapQueued=false;
        if(!m.pulseExecution){if(m.singleHand())m.singleRecoil.trigger();return;}
        if(m.phase!=Phase.RELEASING&&m.phase!=Phase.FIRING)return;
        if(m.phase==Phase.RELEASING){m.confirmed=true;m.phase=Phase.FIRING;m.fired=0;m.executionStrike=0;m.executionPose.onNativeFirstLight();m.firstLightLocal=m.localElapsed;}
        m.shots++;m.executionShots++;m.pulseExecutionRounds++;
        if(projectile!=null)m.pulseGunShake.impulse(XiPulseExecutionSpread.apply(projectile,m.pulseExecutionRounds));
        if(m.pulseExecutionRounds>=PULSE_EXECUTION_ROUNDS){m.phase=Phase.COOLDOWN;m.cooldown=COOLDOWN;m.finishConfirmedShot();m.beginExecutionRecovery();weapon.setForceFireOneFrame(false);weapon.setForceNoFireOneFrame(true);m.reason="14连发处决完成，收势";}
    }
    public void cancelCharge(String reason){check();cancel(reason==null?"蓄力已取消":reason);publish();}
    public void processInput(List<InputEventAPI> events){
        check();
        if(aiMode||engine.getPlayerShip()!=ship||authority!=null||events==null)return;
        if (executionProfile) {
            if (engine.isPaused() || uiOccupied() || ship.controlsLocked() || ship.getShipAI()!=null
                    || !org.lwjgl.opengl.Display.isActive()) {
                clearXiTrigger();
                return;
            }
            for (InputEventAPI event : events) {
                if (event.isConsumed() || event.isRepeat()) continue;
                if (event.isControlUpEvent("SHIP_FIRE") && mappedInput) {
                    requestFire(false);
                    mappedInput = false;
                    if (groups.group != null && groups.group.getWeaponsCopy().size() == 1) event.consume();
                } else if (manualGroup()) {
                    if (event.isControlDownEvent("SHIP_FIRE")) {
                        mappedInput = true;
                        requestFire(true);
                        if (groups.group.getWeaponsCopy().size() == 1) event.consume();
                    } else if (event.isKeyDownEvent() && event.isUnmodified() && event.getEventValue() == switchKey) {
                        requestMode(selectedMode == Mode.PULSE ? Mode.CHARGE : Mode.PULSE);
                        event.consume();
                    }
                }
            }
            return;
        }
        /* 暂停中不处理扳机：否则一次「暂停 + 松手」会把已经蓄好的这一发 cancel 掉。
           恢复后重新松手即可正常释放。 */
        if(engine.isPaused())return;
        for(var event:events){
            if(event.isConsumed()||event.isRepeat())continue;
            if (event.isControlDownEvent("SHIP_FIRE") && ship.getSelectedGroupAPI() == groups.chargeGroup) {
                mappedInput = true;
                requestFire(true);
                event.consume();
            } else if (event.isControlUpEvent("SHIP_FIRE") && (mappedInput || fireDown)) {
                if (fireDown) requestFire(false);
                mappedInput = false;
                event.consume();
            }
        }
    }
    public void advance(float localStep){
        try{
            check();
            if(engine.isPaused()){
                if (executionProfile && !aiMode && mappedInput) clearXiTrigger();
                reconcileExecutionOwnership();return;
            }
            if(!Float.isFinite(localStep)||localStep<0)throw new IllegalArgumentException("Invalid rifle local time");
            localElapsed+=localStep;
            tickLockout(localStep);
            ammo.observe();
            reconcileExecutionOwnership();
            if (BeamRiflePalette.XI_WEAPON.equals(pulse.getId())) stancePolicy.update(ship.getVelocity().length());
            if (automatic()) {
                Mode before = mode;
                Phase previous = phase;
                advanceAi(localStep);
                advanceRecoil(localStep);
                if (executionProfile && (mode != before || phase != previous)) publish();
                if (background) hud();
                return;
            }
            confirm();
            selection();
            if(!executionProfile && groups.chargeGroup.isAutofiring())groups.chargeGroup.toggleOff();
            trackLocalOwnership();
            enforceActionBlock();
            advancePhase(localStep);
            if (executionProfile) advanceXiTrigger();
            else if(phase==Phase.IDLE&&!fireDown&&!pulseExecution)mode=Mode.PULSE;
            ShipAPI facingTarget=pendingExecutionTarget!=null?pendingExecutionTarget:executionTarget;
            if(sampleXi()&&facingTarget!=null&&!executionRecovering&&facingTarget.isAlive())XiExecutionFacing.advance(ship,facingTarget);
            pulseGunShake.advance(localStep);
            advanceBrace(localStep);
            advanceExecution(localStep);
            advanceXiChargePose(localStep);
            advanceRecoil(localStep);
            prime();
            if (allowed()) align();
            armAfterPresenting();
            settleShot();
            publish();
            hud();
        }catch(RuntimeException|LinkageError failure){fail("步枪控制器异常："+failure);}
    }
    private boolean singleHand() {
        return singleRecoil != null && !whipRelease && bracePose == null && executionPose == null
                && (stancePolicy.flying() || !supportAllowed());
    }
    private void advanceRecoil(float dt) {
        if (singleRecoil != null)
            singleRecoil.advance(dt, live() && singleHand() && allowed() && !rightArmLocked());
    }
    /** 超限锁出计时：remaining 归零时同步关掉 age 视图。 */
    private void tickLockout(float localStep){
        if(lockoutRemaining>0){lockoutAge+=localStep;lockoutRemaining=Math.max(0,lockoutRemaining-localStep);if(lockoutRemaining<=0)lockoutAge=-1;}
    }
    /** 本地驾驶权跟踪：只在「本轮本来是本地、现在不是」时放弃蓄力。 */
    private void trackLocalOwnership(){
        boolean local=engine.getPlayerShip()==ship;
        if(authority==null&&wasLocal&&!local)cancel("驾驶机体已切换");
        wasLocal=local;
    }
    /** 佩涅罗佩保留脱战预蓄。柯西每次依据实际射线重新选择弹种。 */
    private void advanceAi(float dt) {
        confirm();
        if (phase != Phase.HOLDING) advancePhase(dt);
        settleShot();
        boolean blocked = !blockAi().isEmpty();
        boolean busy = rifleBlocked();
        boolean canSpend = ship.getFluxLevel() < AI_RIFLE_FLUX_LIMIT;
        if (executionProfile) {
            advanceXiAi(dt, !blocked && !busy, canSpend);
            return;
        }
        rifleAI.update(engine, beam, dt, phase == Phase.HOLDING || firingOpening(), firingOpening() ? openingTarget : null);
        if (!blocked && !busy) rifleAI.trackIfNeeded(dt);
        if (blocked) {
            if (phase == Phase.HOLDING || firingOpening()) cancel("自动驾驶步枪暂不可用");
        } else if (firingOpening()) {
            if (busy || !rifleAI.canHit(engine, beam.getRange())) {
                cancel("照射目标或姿态失效");
            }
        } else if (phase == Phase.IDLE || phase == Phase.HOLDING) {
            if (!rifleAI.hasContact() && ammo.reserve() > 0) {
                if (phase == Phase.IDLE) {
                    phase = Phase.HOLDING;
                    hold = 0f;
                    confirmed = false;
                }
                if (hold < MAX_HOLD) {
                    hold = Math.min(MAX_HOLD, hold + dt);
                    applyCharge(estimate(hold));
                }
            } else if (phase == Phase.HOLDING) {
                if (isShortTap(hold) || ammo.reserve() == 0) {
                    cancel("预蓄不足，转点射");
                } else if (!busy && canSpend && rifleAI.stableTarget()
                        && rifleAI.canHit(engine, beam.getRange()) && ammo.reserveBeam()) {
                    openingTarget = rifleAI.getTargetShip();
                    phase = Phase.RELEASING;
                    wait = fired = 0f;
                }
            }
        }
        boolean opening = phase == Phase.HOLDING || firingOpening();
        if (!firingOpening()) openingTarget = null;
        mode = opening ? Mode.CHARGE : Mode.PULSE;
        // 从原生 onFire 回调计时，瞄准失败、转身、排幅都不消耗射击机会。
        pulseTapQueued = !blocked && !busy && !opening && canSpend && localElapsed + 1e-6 >= nextPenelopePulse
                && pulse.getCooldownRemaining() <= 0f && ammo.reserve() > 0 && dark()
                && rifleAI.canHit(engine, pulse.getRange());
        rifleAI.allowPulse(pulseTapQueued);
        advanceBrace(dt);
        if (firingOpening()) align();
    }

    private void advanceXiAi(float dt, boolean available, boolean canSpend) {
        boolean beamReady = phase == Phase.IDLE && cooldown <= 0f && dark();
        boolean wantsBeam = aiPrepared ? aiWantsBeam
                : rifleAI.updateXi(engine, beam, dt, beamReady, firingOpening() ? openingTarget : null);
        aiPrepared = false;
        if (available) rifleAI.trackIfNeeded(dt);
        if (firingOpening()) {
            if (!available || !rifleAI.canHit(engine, beam.getRange())) {
                cancel("照射目标或姿态失效");
                // 失去射线后要重新稳定跟踪，不能沿用被挡住前的计时。
                rifleAI.reset();
            }
        } else if (available && canSpend && beamReady && wantsBeam && rifleAI.stableTarget()
                && rifleAI.canHit(engine, beam.getRange()) && ammo.reserveBeam()) {
            applyCharge(XI_BEAM);
            confirmed = false;
            firstLightLocal = -1f;
            openingTarget = rifleAI.getTargetShip();
            phase = Phase.RELEASING;
            wait = fired = 0f;
        }
        if (!firingOpening()) openingTarget = null;
        mode = wantsBeam || firingOpening() ? Mode.CHARGE : Mode.PULSE;
        pulseTapQueued = available && canSpend && mode == Mode.PULSE
                && pulse.getCooldownRemaining() <= 0f && ammo.reserve() > 0 && dark()
                && rifleAI.canHit(engine, pulse.getRange());
        // 由同一轮裁决在武器组处理前扣扳机，不覆盖外部禁火。
        if (pulseTapQueued) queueXiPulse();
        rifleAI.allowPulse(pulseTapQueued);
        advanceBrace(dt);
        if (firingOpening()) align();
    }

    private boolean firingOpening() {
        return phase == Phase.RELEASING || phase == Phase.FIRING;
    }

    /** 只在步枪 AI 已承诺照射时占用双臂，预蓄不会阻挡导弹或米加炮。 */
    static boolean aiBeamActive(ShipAPI ship) {
        BeamRifleModes own = instance(ship);
        return own != null && own.automatic() && own.firingOpening();
    }

    private String blockAi(){
        if(ship.getCustomData().containsKey(Moci_RX104FFLegAnimationController.FLIGHT_ARMOR_ACTIVE_KEY))return "侧滚中";
        if(closed||!live()||Global.getCombatEngine()!=engine)return "机体或战场失效";
        if(engine.isPaused()||ship.controlsLocked())return "当前控制已暂停";
        if(ship.isPhased()||ship.isHoldFire()||ship.isHoldFireOneFrame()||controlOwned(ship) && !background)return "当前步枪禁火";
        if(ship.getFluxTracker().isOverloadedOrVenting())return "过载或排幅取消蓄力";
        if(rifleDisabled())return "步枪已禁火";
        return "";
    }
    /** 检查步枪本体和隐藏光束的部位状态。 */
    private boolean rifleDisabled(){
        return pulse.isDisabled()||beam.isDisabled()||pulse.isForceDisabled()||beam.isForceDisabled()
                || pulse.isPermanentlyDisabled() || beam.isPermanentlyDisabled();
    }
    private void beforeWeaponAi(WeaponAPI weapon){
        if (rifleBlocked() || !blockAi().isEmpty()) {
            weapon.setForceNoFireOneFrame(true);
            return;
        }
        if (weapon == beam) {
            if (firingOpening()) align();
            suppressOrReleaseBeam(beam);
        } else if (weapon == pulse) {
            BeamRifleMount.reconcileNativePose(pulse);
            // 选中联动组时，引擎会跳过自动开火回调。两条路径都服从同一次点射决定。
            if (!pulseTapQueued) pulse.setForceNoFireOneFrame(true);
            else if (!pulse.isForceNoFireOneFrame()) pulse.setForceFireOneFrame(true);
        }
    }
    private void afterWeaponAi(WeaponAPI weapon){
        if (weapon == beam) confirm();
        if (firingOpening() && (weapon == pulse || weapon == beam)) {
            align();
        } else if (managed() && (weapon == pulse || weapon == beam)) {
            followIdleMuzzle();
        } else if (executionProfile && bracePose != null && (weapon == pulse
                || weapon.getSlot() != null && "ARM_R".equals(weapon.getSlot().getId()))) {
            // 原生跟踪和手臂动作结束后，实弹与照射都从同一处可见枪口发射。
            applyVisibleMuzzleToNativeBeam();
        }
    }
    /** 蓄力/抬枪/释放/照射期间任何阻断条件都立刻取消。 */
    private void enforceActionBlock(){
        if(phase==Phase.HOLDING||phase==Phase.PRESENTING||phase==Phase.RELEASING||phase==Phase.FIRING){String why=block();if(!why.isEmpty())cancel(why);}
    }
    /** 相位时钟推进；原生首亮仍由 confirm() 触发，不在这里臆测。 */
    private void advancePhase(float localStep){
        if(phase==Phase.HOLDING){hold+=localStep;applyCharge(estimate(hold));}else if(phase==Phase.PRESENTING){presenting+=localStep;if(presenting>((executionPose!=null||pendingExecutionTarget!=null)?Math.max(8f,presentationSeconds()+1.5f):presentationSeconds()+1.5f))cancel("抬枪对准超时，已撤销本次释放");}else if(phase==Phase.RELEASING){wait+=localStep;if(wait>.35f)cancel("原生首亮未确认，已撤销预留");}else if(phase==Phase.FIRING){fired+=localStep;if(fired>=duration){phase=Phase.COOLDOWN;cooldown=COOLDOWN;finishConfirmedShot();reason="照射结束";}}else if(phase==Phase.COOLDOWN){cooldown=Math.max(0,cooldown-localStep);if(cooldown<=0&&dark()){phase=Phase.IDLE;reason="就绪";}}
    }
    /** 把任意角度归一化到 (-180,180]，避免处决姿态把 360° 外的绝对角直接写进武器。 */
    private static float shortest(float x){float v=((x%360)+360)%360;return v>180?v-360:v;}
    /** 处决瞄准角：贴脸时枪口可能已经越进目标碰撞体，muzzle->center 向量会退化甚至反向；
     *  此时改用「本舰->目标」轴，仍然是瞄准目标本体，只是方向更稳定。 */
    private float executionAim(){
        Vector2f muzzle=BeamRifleMount.visibleMuzzleWorld(pulse),goal=executionTarget.getLocation(),origin=ship.getLocation();
        if(muzzle==null||goal==null||origin==null)return ship.getFacing();
        float dx=goal.x-muzzle.x,dy=goal.y-muzzle.y;
        float radius=Math.max(1f,executionTarget.getCollisionRadius());
        if(!Float.isFinite(dx)||!Float.isFinite(dy)||(float)Math.sqrt(dx*dx+dy*dy)<radius+20f){dx=goal.x-origin.x;dy=goal.y-origin.y;}
        if(!Float.isFinite(dx)||!Float.isFinite(dy)||(float)Math.sqrt(dx*dx+dy*dy)<1f)return ship.getFacing();
        return shortest((float)Math.toDegrees(Math.atan2(dy,dx)));
    }
    /** 时钟失步看门狗：相位仍会强推原生光束、但 advance 已不再推进时强制收火。 */
    private void watchdog(){
        if(phase==Phase.RELEASING||phase==Phase.FIRING){
            if(localElapsed==watchdogElapsed){if(++staleTicks>8)fail("步枪时钟失步，强制收火");}else{staleTicks=0;watchdogElapsed=localElapsed;}
        }else{staleTicks=0;}
    }
    /** 异常兜底：退回安全相位并停掉原生光束，绝不让异常逃到战斗总线（总线会 detach 整个 sink）。 */
    private void fail(String why){
        try{cancel(why);}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.fail",ignored);}
        try{phase=Phase.COOLDOWN;cooldown=Math.max(cooldown,COOLDOWN);beam.stopFiring();beam.setForceNoFireOneFrame(true);pulse.setForceNoFireOneFrame(true);closeExecutionTime();}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.fail",ignored);}
        /* 控制器级异常必须连处决姿态一起收掉。姿态租约一旦泄漏，任何「舰船死亡/换乘/解锁」
           判据都救不回来：braceWanted() 恒 false、releaseCharge() 恒 beginExecution() 失败，
           表现就是「卡在处决里、蓄力不发射」。closeExecution() 幂等且逐项独立兜底。 */
        try{if(executionPose!=null)closeExecution();}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.fail",ignored);}
        Global.getLogger(BeamRifleModes.class).warn("Beam rifle controller recovered: "+why);
    }
    private void selection(){
        if(groups==null)return; // AI 载机不接管原生武器组
        if (managed()) {
            if (!manualGroup() && !background) clearXiTrigger();
            return;
        }
        if(ship.getSelectedGroupAPI()!=groups.group&&(fireDown||pulseTapQueued||phase==Phase.PRESENTING||phase==Phase.RELEASING||phase==Phase.FIRING))cancel("原生武器组已切换");
    }
    /** 空串 = 当前允许原生开火；非空 = 阻断原因（也是日志里的可读原因）。 */
    private String block(){
        if(ship.getCustomData().containsKey(Moci_RX104FFLegAnimationController.FLIGHT_ARMOR_ACTIVE_KEY))return "侧滚中";
        if(automatic())return blockAi();
        if(closed||!live()||Global.getCombatEngine()!=engine)return "机体或战场失效";
        if(engine.isPaused()||ship.controlsLocked())return "当前控制已暂停";
        if(authority==null&&engine.getPlayerShip()!=ship)return "不是当前本地驾驶机体";
        if(authority!=null&&!authority.getAsBoolean())return "远程控制代次已失效";
        if(authority==null&&mappedInput&&!org.lwjgl.opengl.Display.isActive())return "失去窗口焦点，取消本地蓄力";
        if(authority==null&&uiOccupied())return "界面正在占用操作";
        if (managed() ? !shotInProgress() && !manualGroup()
                : ship.getSelectedGroupAPI() != (pulseExecution ? groups.pulseGroup : groups.chargeGroup))
            return "未选择当前步枪组";
        if (ship.isPhased()) return "当前步枪禁火";
        if(ship.getFluxTracker().isOverloadedOrVenting())return "过载或排幅取消蓄力";
        String poseBlock=RifleFiringPose.blockedReason(ship);
        if(!poseBlock.isEmpty())return poseBlock;
        if(weaponsSuppressed())return "步枪已禁火";
        return "";
    }
    private boolean uiOccupied(){
        return engine.isUIShowingDialog()||engine.getCombatUI()!=null&&(engine.getCombatUI().isShowingCommandUI()||engine.getCombatUI().isShowingDeploymentDialog());
    }
    private boolean weaponsSuppressed(){
        return rifleDisabled() || ship.isHoldFire() || ship.isHoldFireOneFrame();
    }
    private boolean live(){return ship.isAlive()&&!ship.isHulk()&&!ship.wasRemoved()&&engine.isEntityInPlay(ship);}
    private boolean dark(){
        for (BeamAPI ray : beam.getBeams()) if (ray.getBrightness() > .0001f) return false;
        return true;
    }
    private void cancel(String why) {
        if ((aiMode || executionProfile) && firingOpening()) {
            // 原生扳机可能已排到下一帧。撤销预留前同时撤掉它，避免失锁退款后仍短暂出光。
            beam.setForceFireOneFrame(false);
            beam.setForceNoFireOneFrame(true);
        }
        if(phase==Phase.HOLDING||phase==Phase.PRESENTING||phase==Phase.RELEASING||phase==Phase.FIRING){
            cancellations++;
            if(!confirmed){ammo.cancelReservation();activeRangeMult=1;overlimit=false;overlimitPower=0;}
            if(confirmed){phase=Phase.COOLDOWN;cooldown=Math.max(cooldown,COOLDOWN);finishConfirmedShot();}else phase=Phase.IDLE;
            reason=why;
        }
        fireDown=false;mappedInput=false;pressPending=false;pulseTapQueued=false;pulse.setForceFireOneFrame(false);hold=wait=presenting=0;
        pendingExecutionTarget=null;
        if(whipRelease){whipRelease=false;RifleFiringPose.clear(ship);}
        if(executionPose==null){pulseExecution=false;pulseGunShake.reset();}
        if(executionPose!=null){
            if(!executionRecovering)executionCancelled++;
            beginExecutionRecovery();
            phase=Phase.COOLDOWN;
            cooldown=Math.max(cooldown,RifleExecutionPose.RECOVER_SECONDS);
        }
        closeExecutionTime();
        align();
    }
    private void applyCharge(Charge q){
        duration=q.duration;scale=q.damageScale;overlimit=q.overlimit;overlimitPower=q.overlimitPower;activeRangeMult=q.rangeMultiplier;shotWidth=q.width;
    }
    private void finishConfirmedShot(){rangeNeedsReset=true;if(overlimit&&!lockoutApplied)lockoutPending=true;}
    private void settleShot(){
        if(!dark())return;
        if(rangeNeedsReset){activeRangeMult=1;rangeNeedsReset=false;}
        if(lockoutPending){lockoutPending=false;lockoutApplied=true;lockoutRemaining=OVERLIMIT_LOCKOUT_SECONDS;lockoutAge=0;lockoutEpoch++;}
    }
    private Request no(String why){reason=why;publish();return new Request(false,why);}
    /** 原生禁火闸门：没有 xi 所有者的载机一律不碰（AI 走原生语义）。 */
    private void prime(){
        if(aiMode || managed())return;
        if(rightArmLocked())for(WeaponAPI attack:rightArmAttacks())attack.setForceNoFireOneFrame(true);
        if(nativeBeamHoldBlocked())beam.setForceNoFireOneFrame(true);
        if(nativePulseHoldBlocked())pulse.setForceNoFireOneFrame(true);
    }
    private boolean nativeBeamHoldBlocked(){return pulseExecution||phase!=Phase.RELEASING&&phase!=Phase.FIRING||lockoutPending||lockoutRemaining>0;}
    private boolean nativePulseHoldBlocked(){return pulseExecution?(phase!=Phase.RELEASING&&phase!=Phase.FIRING):!pulseTapQueued&&!pulse.isInBurst()||mode==Mode.CHARGE||phase==Phase.FIRING||(!executionProfile&&cooldown>0)||lockoutPending||lockoutRemaining>0;}
    public static void beforeWeapon(WeaponAPI weapon){
        try{
            BeamRifleModes own=instance(weapon.getShip());
            if(own==null){suppressOwnerlessChargeRifle(weapon);return;}
            if (own.managed()) {
                if (own.allowed()) own.align();
                return;
            }
            if(own.aiMode){own.beforeWeaponAi(weapon);return;}
            own.selection();
            own.align();
            own.suppressRightArmAttacks(weapon);
            if(weapon==own.pulse)own.suppressPulse(weapon);
            else if(weapon==own.beam)own.suppressOrReleaseBeam(weapon);
        }catch(RuntimeException|LinkageError failure){
            BeamRifleModes failed=instance(weapon==null?null:weapon.getShip());
            if(failed!=null)failed.fail("步枪开火回调异常："+failure);
        }
    }
    /** 安装和换乘的间隙也禁止隐藏光束自行开火。 */
    private static void suppressOwnerlessChargeRifle(WeaponAPI weapon){
        if(isCharge(weapon))weapon.setForceNoFireOneFrame(true);
    }
    private void suppressRightArmAttacks(WeaponAPI weapon){
        if(rightArmLocked()&&rightArmAttacks().contains(weapon))weapon.setForceNoFireOneFrame(true);
    }
    private void suppressPulse(WeaponAPI weapon){
        if(pulseExecution){
            if((phase==Phase.RELEASING||phase==Phase.FIRING)&&!weapon.isForceNoFireOneFrame()){
                weapon.setForceFireOneFrame(true);
            }else weapon.setForceNoFireOneFrame(true);
            return;
        }
        if(nativePulseHoldBlocked()||phase==Phase.HOLDING||phase==Phase.PRESENTING||phase==Phase.RELEASING||ship.getSelectedGroupAPI()!=groups.group)weapon.setForceNoFireOneFrame(true);
        else if(pulseTapQueued)weapon.setForceFireOneFrame(true);
    }
    private void suppressOrReleaseBeam(WeaponAPI weapon){
        watchdog();
        if(pulseExecution||(phase!=Phase.RELEASING&&phase!=Phase.FIRING)||lockoutPending||lockoutRemaining>0||!block().isEmpty())weapon.setForceNoFireOneFrame(true);
        else if(!weapon.isForceNoFireOneFrame())weapon.setForceFireOneFrame(true);
    }
    public static void afterWeapon(WeaponAPI weapon){
        try{
            BeamRifleModes own=instance(weapon.getShip());
            if(own!=null){
                if (!own.allowed()) {
                    if (weapon == own.pulse || weapon == own.beam) own.followIdleMuzzle();
                    return;
                }
                if(own.automatic()){own.afterWeaponAi(weapon);return;}
                own.align();own.armAfterPresenting();if(weapon==own.beam)own.confirm();own.settleShot();
            }
        }catch(RuntimeException|LinkageError failure){
            BeamRifleModes failed=instance(weapon==null?null:weapon.getShip());
            if(failed!=null)failed.fail("步枪瞄准回调异常："+failure);
        }
    }
    private void align(){
        aimBeamAndPulse();
        if(pulseExecution&&executionPose!=null)pulse.setCurrAngle(pulse.getCurrAngle()+pulseGunShake.angle);
        if(executionPose!=null)executionPose.applyAll();else if(bracePose!=null)bracePose.applyAll();
        if(singleRecoil!=null)singleRecoil.apply();
        applyVisibleMuzzleToNativeBeam();
    }
    /** 处决姿态 > 蓄力模式 > 点射模式：谁在主导这一帧的枪口角，就由谁写两个武器件。 */
    private void aimBeamAndPulse(){
        float aim=shortest(pulse.getCurrAngle());
        if(executionPose!=null&&!executionRecovering&&executionTarget!=null&&executionTarget.isAlive()&&!executionTarget.isHulk()){
            aim=executionAim();
            pulse.setCurrAngle(shortest(executionPose.aimAngle(aim)));
        }else if(whipRelease&&(phase==Phase.PRESENTING||phase==Phase.RELEASING)){
            // 原版瞄准追踪器（0.98a trackers.oOOO）被 setCurrAngle 写过后，下一次更新跳过自动转向。
            // 所以只在甩枪举枪到等待首亮这段写枪口，并且甩向准星；照射和收势交还原生炮塔转向。
            // 以前整个甩枪期间都写、且拿枪自己的角度当目标：枪先甩到胸前左侧被夹在射界最左，再也甩不回来。
            aim=RifleFiringPose.gunAimAngle(pulse,intendedAim());
            pulse.setCurrAngle(aim);
        }
        beam.setCurrAngle(aim);
    }
    /** 甩枪要甩向的方向：本地玩家驾驶时取准星方向并夹在步枪槽射界内；其余情况沿用原生炮塔当前角度。 */
    private float intendedAim(){
        float current=pulse.getCurrAngle();
        if(authority!=null||engine.getPlayerShip()!=ship||ship.getShipAI()!=null)return current;
        Vector2f mouse=ship.getMouseTarget(),at=pulse.getLocation();if(mouse==null||at==null)return current;
        float wanted=(float)Math.toDegrees(Math.atan2(mouse.y-at.y,mouse.x-at.x));
        float center=ship.getFacing()+pulse.getSlot().getAngle(),half=pulse.getSlot().getArc()*.5f;
        float offset=((wanted-center)%360+540)%360-180;
        return center+Math.max(-half,Math.min(half,offset));
    }
    /** 原生光束的发射点必须落在可见枪口上：先同步可见炮管，再把本地枪口写进三组 fireOffsets。 */
    private void applyVisibleMuzzleToNativeBeam(){
        BeamRifleMount.reconcileNativePose(pulse);
        copyMuzzleToBeam();
    }

    // A denied rifle must still move its hidden emitter after native tracking. Read the actual
    // barrel without touching the visible gun, pose, trigger, or the other action's ownership.
    private void followIdleMuzzle() {
        beam.setCurrAngle(pulse.getCurrAngle());
        copyMuzzleToBeam();
    }

    private void copyMuzzleToBeam() {
        var spec = beam.getSpec();
        if (spec == null) return;
        BeamRifleMount.visibleMuzzleWorld(pulse, beamMuzzle);
        Vector2f pivot = beam.getLocation();
        double a = Math.toRadians(beam.getCurrAngle());
        float c = (float)Math.cos(a), s = (float)Math.sin(a);
        float x = beamMuzzle.x - pivot.x, y = beamMuzzle.y - pivot.y;
        beamMuzzle.set(x*c + y*s, -x*s + y*c);
        writeOffsets(spec.getTurretFireOffsets());
        writeOffsets(spec.getHardpointFireOffsets());
        writeOffsets(spec.getHiddenFireOffsets());
        beam.updateBeamFromPoints();
    }

    private void writeOffsets(List<Vector2f> offsets) {
        for (int i=0; i<offsets.size(); i++) offsets.get(i).set(beamMuzzle);
    }
    private void armAfterPresenting(){
        if(automatic())return;
        if(phase!=Phase.PRESENTING||pendingExecutionTarget!=null)return;
        if(executionPose!=null){
            if(!executionPose.readyForBeam()||sampleXi()&&executionTarget!=null&&!XiExecutionFacing.ready(ship,executionTarget)){
                gateNote="处决姿态未就绪["+(executionPose.blockedReason().isEmpty()?"":executionPose.blockedReason()+" · ")
                        +"poseReady="+RifleFiringPose.readyForBeam(ship)+" · blocked="
                        +(RifleFiringPose.blockedReason(ship).isEmpty()?"无":RifleFiringPose.blockedReason(ship))+"]";
                return;
            }
        }else if(whipRelease){
            if(!RifleFiringPose.readyForBeam(ship)){gateNote="等待甩手动作完成";return;}
        }else if(bracePose==null){
            if(!sampleXi()&&!stancePolicy.flying()){gateNote="托握姿态尚未建立";return;}
        }else if(!bracePose.canRelease()){
            gateNote=String.format(Locale.ROOT,"托握姿态未就绪[右差 %.2f/允许 %.2f 左差 %.2f 权重 %.2f]",
                    bracePose.rightError(),bracePose.rightTolerance(),bracePose.leftError(),bracePose.weight());
            return;
        }
        float difference=shortest(pulse.getCurrAngle()-beam.getCurrAngle());
        if(Math.abs(difference)>.05f){gateNote=String.format(Locale.ROOT,"枪口未对齐 %.2f°",difference);return;}
        String why=block();
        if(!why.isEmpty()){cancel(why);return;}
        if(!pulseExecution&&!ammo.reserveBeam()){cancel("步枪弹仓为空");return;}
        gateNote="";
        phase=Phase.RELEASING;
        wait=0;
        reason="即将照射";
        publish();
    }
    private void confirm(){
        if(pulseExecution)return;
        if(phase!=Phase.RELEASING||dark())return;
        if(!ammo.reservationPending())throw new IllegalStateException("Unpaid native rifle charge beam");
        ammo.confirmBeam();
        confirmed=true;
        phase=Phase.FIRING;
        executionStrike=0; // 时缓只从原生首亮这一帧开始给：抬枪/对准阶段不再减速。
        fired=0;
        firstLightLocal=localElapsed;
        shots++;
        if(whipRelease)RifleFiringPose.onNativeFirstLight(ship);
        else if(singleHand())singleRecoil.trigger();
        if(executionPose!=null){executionPose.onNativeFirstLight();executionShots++;}
        align();
        reason=executionPose!=null?"处决照射中 · 同一发弹药":whipRelease||bracePose!=null?"端枪照射中":"单手照射中";
        if(Global.getSoundPlayer()!=null)Global.getSoundPlayer().playSound("moci_wpn_rx105_beam_rifle_shot",1f,.9f,pulse.getFirePoint(0),ship.getVelocity());
        publish();
    }
    private void advanceBrace(float dt){
        if(bracePose!=null&&!supportAllowed())closeBrace();
        boolean wanted=braceWanted();
        if(bracePose==null&&wanted&&!ship.getCustomData().containsKey(RifleFiringPose.KEY)&&!ship.getCustomData().containsKey(RifleFiringPose.KEY+".releaseRig"))bracePose=new RifleBracedPose(ship,pulse);
        if(bracePose!=null){
            bracePose.advance(dt, wanted, executionProfile || rifleAI != null || mode == Mode.PULSE
                    ? pulse.getCurrAngle() : beam.getCurrAngle());
            if(bracePose.finished())closeBrace();
        }
        if(bracePose==null&&pendingExecutionTarget!=null){
            ShipAPI target=pendingExecutionTarget;
            pendingExecutionTarget=null;
            /* 处决起不来就降级为普通托握照射：重置举枪计时，托握按普通蓄力重建后照常放这一发。 */
            if(!beginExecution(target)){
                presenting=0;
                if(sampleXi())startXiChargePose();
            }
        }
    }

    /** 没有处决目标时的蓄力释放：不再甩枪（甩枪只给处决用，和 DS柯西一致）。
     *  站立时托枪保持到照射结束，由 armAfterPresenting 等托握就绪后放这一发；飞行时单手照射。 */
    private void startXiChargePose(){
        whipRelease=false;
    }

    private void advanceXiChargePose(float dt){
        if(!whipRelease)return;
        if(phase==Phase.PRESENTING)RifleFiringPose.advance(ship,RifleFiringPose.Stage.PRESENTING,dt);
        else if(phase==Phase.FIRING)RifleFiringPose.advance(ship,RifleFiringPose.Stage.FIRING,dt);
        else if(phase==Phase.RELEASING)return;
        else{
            RifleFiringPose.advance(ship,RifleFiringPose.Stage.CLOSING,dt);
            whipRelease=ship.getCustomData().containsKey(RifleFiringPose.KEY);
        }
    }
    /** 收掉托握姿态并把可见枪口写回原生武器（否则枪口停在动画中间帧）。 */
    private void closeBrace(){
        if(bracePose==null)return;
        bracePose.close();
        bracePose=null;
        BeamRifleMount.reconcileNativePose(pulse);
    }
    /** 双手托握是否该存在：蓄力组被选中、无处决动作、机体可用且拥有 xi 语义。 */
    private boolean braceWanted(){
        if (!supportAllowed()) return false;
        if (automatic()) {
            return blockAi().isEmpty()
                    && (rifleAI.getTargetShip() != null || phase == Phase.HOLDING || firingOpening());
        }
        if (engine.getPlayerShip()!=ship || groups==null || (ship.getSelectedGroupAPI()!=groups.group
                && !(managed() && shotInProgress()))
                || whipRelease || stancePolicy.flying() || mode!=Mode.CHARGE && !sampleXi()) return false;
        return executionPose==null && pendingExecutionTarget==null && live() && !ship.getFluxTracker().isOverloadedOrVenting()
                && !rightArmLocked() && !ship.controlsLocked();
    }
    private boolean beginExecution(ShipAPI target){
        RifleExecutionTimeLease temporal=null;RifleExecutionPose pose=null;
        try{
            temporal=executionTime==null?new RifleExecutionTimeLease(engine,ship):executionTime;
            pose=new RifleExecutionPose(ship,pulse,overlimit?overlimitPower:0);
        }catch(RuntimeException|LinkageError blocked){
            /* 两项各自兜底释放：租约一旦泄漏，本场之后每次处决都会报 "Execution time already has a battle owner"。
               相位保持 PRESENTING 不动：两个调用方都按普通托握照射继续，不能把这一发吞掉。 */
            try{if(pose!=null)pose.close();}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.beginExecution",ignored);}
            try{if(temporal!=null)temporal.close();}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.beginExecution",ignored);}
            if(!(blocked instanceof IllegalStateException))Global.getLogger(BeamRifleModes.class).warn("Execution start failed, falling back to normal beam: "+blocked);
            if(executionTime==temporal){executionTime=null;executionFactor=1;}
            String detail=blocked.getMessage()!=null?blocked.getMessage():blocked.getClass().getSimpleName();
            executionNote="处决动作不可用："+detail;executionOpen=false;reason="改为普通照射";return false;
        }
        executionTime=temporal;executionPose=pose;executionTarget=target;
        executionElapsed=executionRecovery=0;executionFactor=executionRecoveryFactor=executionMaxFactor=1;executionRecovering=false;executionAttempts++;
        return true;
    }
    /** Ownership checks also run while paused; no animation clock is consumed. */
    public void reconcileExecutionOwnership(){
        if(pendingExecutionTarget!=null&&!RifleExecutionGate.stillLocked(engine,ship,pendingExecutionTarget)){cancel("处决目标已解锁，撤销动作");return;}
        /* 失去座舰（换乘、被击毁、按 U 交给 AI）时，姿态与时间租约都不再有人驱动：
           在这里无条件收掉，不依赖异常路径。 */
        if(!closed&&(!live()||!controlOwned(ship,engine))){
            pendingExecutionTarget=null;
            closeExecution(); // Also release time acquired while waiting for the brace to clear.
            return;
        }
        if(closed||executionPose==null||executionRecovering)return;
        // A killing first tick can precede this actor's frame callback. Pay and
        // count the already emitted native shot before treating a dead target as loss.
        if(phase==Phase.RELEASING&&!dark())confirm();
        if(executionTime!=null&&!executionTime.valid()){cancel("处决控制权已失效");return;}
        if(executionTarget==null||!executionTarget.isAlive()||executionTarget.isHulk()||executionTarget.wasRemoved()||!engine.isEntityInPlay(executionTarget)){
            if(confirmed&&phase==Phase.FIRING){beam.stopFiring();phase=Phase.COOLDOWN;cooldown=Math.max(cooldown,COOLDOWN);finishConfirmedShot();beginExecutionRecovery();reason="处决射击结束，收势";}
            else cancel("处决目标已失效，撤销未发射的动作");
        }else if(!RifleExecutionGate.stillLocked(engine,ship,executionTarget))cancel("处决目标已解锁或切换，撤销动作");
        else if(!ContentTargetLocks.inRange(ship,executionTarget,pulseExecution?pulse.getRange():beam.getRange()))cancel("处决目标已离开射程");
    }
    private void beginExecutionRecovery(){
        if(executionPose==null||executionRecovering)return;
        executionRecovering=true;executionRecovery=0;executionRecoveryFactor=executionFactor;
    }
    private void advanceExecution(float dt){
        if(executionPose==null)return;
        if(phase!=Phase.PRESENTING&&phase!=Phase.RELEASING&&phase!=Phase.FIRING)beginExecutionRecovery();
        if(executionRecovering){
            executionRecovery+=dt;
            if(executionTime!=null){executionFactor=sampleXi()?3:1+(executionRecoveryFactor-1)*(1-smoother(executionRecovery/.2f));if(!executionTime.setFactor(executionFactor))closeExecutionTime();else if(!sampleXi()&&executionRecovery>=.2f)closeExecutionTime();}
            /* 收势必须有界：正常靠 recovered()，异常或超时靠这里的硬截止。
               没有这条截止，只要姿态在收势里抛一次，就会每帧重抛、姿态永不释放。 */
            boolean done=executionRecovery>=RECOVERY_DEADLINE;
            if(!done){
                try{executionPose.advance(dt,RifleExecutionPose.Stage.RECOVER);done=executionPose.recovered();}
                catch(RuntimeException|LinkageError failure){CaughtLog.once("BeamRifleModes.advanceExecution",failure);done=true;}
            }
            if(done)closeExecution();
            return;
        }
        executionElapsed+=dt;
        if(phase==Phase.FIRING)executionStrike+=dt;
        /* m01502 裁决：时缓从「进入处决动作、开始摆姿势」那一刻就拉起，不再等原生首亮。
           PRESENTING/RELEASING/FIRING 全程减速，结束时由收势曲线对称回落到 1。 */
        executionFactor=sampleXi()?3:1+2*smoother(executionElapsed/.25f);
        executionMaxFactor=Math.max(executionMaxFactor,executionFactor);
        if(executionFactor>1.0001f&&(executionTime==null||!executionTime.setFactor(executionFactor))){cancel("处决时间控制已失效");return;}
        try{
            executionPose.advance(dt,phase==Phase.FIRING?RifleExecutionPose.Stage.FIRING:RifleExecutionPose.Stage.PRESENTING);
            /* 处决骨架只要被瞬时占用一帧就会被 markInterrupted()，此后 readyForBeam() 永久 false：
               以前这里不查 recovered()，只能一路白等到抬枪超时，而且玩家蓄好的这一发会被吞掉。
               现在当场退出处决分支、复位抬枪窗口，退回普通托握释放，让这一发照样打得出去；
               打断原因照样写进 reason，HUD 与日志都看得到。FIRING 中途不降级，仍走下面的 cancel。 */
            if(phase!=Phase.FIRING&&executionPose.recovered()){
                closeExecution();pendingExecutionTarget=null;presenting=0;
                reason="处决姿态被打断，改为普通托握照射";
                armAfterPresenting();
                return;
            }
            String block=executionPose.blockedReason();if(!block.isEmpty())cancel(block);
        }catch(RuntimeException|LinkageError failure){CaughtLog.once("BeamRifleModes.advanceExecution",failure);
            /* 姿态所有权被外力改写（骨架被别的动作抢占、租约被替换）时 advance() 会抛。
               以前它穿透到 fail()，而 fail() 不关姿态 ⇒ 每帧重抛、永久卡死。
               这里就地转入有界收势，下一帧由 RECOVERY_DEADLINE 保证收干净。 */
            executionNote="处决姿态异常："+failure.getMessage();reason="处决中断，收势";
            beginExecutionRecovery();
        }
    }
    private static float smoother(float value){float t=Math.max(0,Math.min(1,value));return t*t*t*(t*(t*6-15)+10);}
    private boolean startExecutionTime() {
        try {
            if (executionTime == null) executionTime = new RifleExecutionTimeLease(engine, ship);
            if (executionTime.setFactor(3f)) {
                executionFactor = executionMaxFactor = 3f;
                return true;
            }
        } catch (RuntimeException | LinkageError failure) {
            Global.getLogger(BeamRifleModes.class).warn("Execution time unavailable: " + failure);
        }
        closeExecutionTime();
        return false;
    }
    private void closeExecutionTime(){if(executionTime!=null){executionTime.close();executionTime=null;}executionFactor=1;}
    private void closeExecution(){
        if(executionPose==null){closeExecutionTime();return;}
        /* 取快照本身可能抛（executionTime/executionPose 的状态查询），绝不能让它挡住收尾：
           租约必须无条件释放，否则 game 会停在时缓里出不来。 */
        try{lastExecution=executionStatus();}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.closeExecution",ignored);}
        /* 先摘字段、再关姿态。姿态的 close() 在骨架被外力替换时会抛
           「Execution cleanup left a foreign skeleton untouched」；
           若把置空写在 close() 之后，抛一次就永久留下一枚非空的 executionPose。 */
        RifleExecutionPose pose=executionPose;
        executionPose=null;executionTarget=null;executionRecovering=false;executionRecovery=0;pulseExecution=false;
        try{pose.close();}
        catch(RuntimeException|LinkageError failure){Global.getLogger(BeamRifleModes.class).warn("Execution pose cleanup skipped: "+failure);}
        finally{closeExecutionTime();}
        // 放在姿态和时缓都释放之后：它抛错也不会留下没人能关的处决姿态。
        pulseGunShake.reset();
    }
    public Map<String,Object> executionStatus(){
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("enabled",executionProfile);result.put("active",executionPose!=null||pendingExecutionTarget!=null);
        result.put("ordinaryChargePose","BIMANUAL_BRACE");result.put("state",executionPose==null?(pendingExecutionTarget==null?"IDLE":"UNBRACE"):executionRecovering?"RECOVER":phase.name());
        result.put("targetId",executionTarget==null?"":executionTarget.getId());result.put("entry",executionEntry);result.put("note",executionNote);result.put("attempts",executionAttempts);result.put("shots",executionShots);result.put("cancelled",executionCancelled);
        result.put("factor",executionFactor);result.put("maxFactor",executionMaxFactor);result.put("time",executionTime==null?Map.of("closed",true):executionTime.status());result.put("pose",executionPose==null?Map.of():executionPose.status());
        result.put("triggerPolicy","LOCKED_TARGET_AND_(OVERLOAD_OR_(HULL_LE_ARMOR_SCALED_THRESHOLD_AND_NO_ACTIVE_DEFENSE))");result.put("shotPolicy",pulseExecution?"NATIVE_PULSE_VOLLEY_EACH_ROUND_PAID":"SAME_NATIVE_CHARGE_SHOT_ONE_AMMO_NO_ADDITIONAL_SHOT");
        result.put("volleyRounds",pulseExecutionRounds);result.put("volleyLimit",PULSE_EXECUTION_ROUNDS);result.put("gunShake",pulseGunShake.status());result.put("facing",executionTarget==null?Map.of():XiExecutionFacing.status(ship,executionTarget));
        return Collections.unmodifiableMap(result);
    }
    public static float heldRatio(WeaponAPI weapon){BeamRifleModes own=instance(weapon.getShip());return own!=null&&own.phase==Phase.HOLDING?own.hold/MAX_HOLD:0;}
    /** 光束最终伤害倍率 = 蓄力倍率 × 处决窗口的 ×2。
     *  HUD 显示的、{@code BeamRifleChargeEffect} 写进 DamageAPI 的，都是这一个合成值。 */
    public static float firingScale(WeaponAPI weapon){
        BeamRifleModes own=instance(weapon.getShip());
        return own==null?1:own.scale*(executionStrikeActive(weapon)?EXECUTION_DAMAGE_MULT:1f);
    }
    /** HUD 用的显示倍率：与真正写进光束的 {@link #firingScale} 同源，处决期间含 ×2。 */
    private float displayScale(){return scale*(executionStrikeActive(pulse)?EXECUTION_DAMAGE_MULT:1f);}
    public static float firingWidth(WeaponAPI weapon){BeamRifleModes own=instance(weapon.getShip());return own==null?42:own.shotWidth;}
    public static float firingElapsed(WeaponAPI weapon){BeamRifleModes own=instance(weapon.getShip());return own==null||!own.confirmed?-1:own.fired;}
    public static float chargeRatio(WeaponAPI weapon){BeamRifleModes own=instance(weapon.getShip());return own==null||!(own.phase==Phase.HOLDING||own.phase==Phase.PRESENTING||own.phase==Phase.RELEASING||own.phase==Phase.FIRING)?0:Math.max(0,Math.min(1,own.hold/MAX_HOLD));}
    /** 处决那一发：本地驾驶机体正处于处决姿态、原生首亮已确认、且仍在 FIRING 窗口内。
     *  AI 没有处决语义（{@code executionPose} 恒 null），因此对 AI 恒 false。 */
    public static boolean executionStrikeActive(WeaponAPI weapon){
        if(weapon==null)return false;
        BeamRifleModes own=instance(weapon.getShip());
        return own!=null&&own.executionPose!=null&&own.confirmed&&own.phase==Phase.FIRING;
    }
    public Map<String,Object> status(){
        Map<String,Object> r=new LinkedHashMap<>();
        r.put("inputPolicy",executionProfile?"XI_KEY_SWITCH":"SINGLE_GROUP_CLICK_OR_HOLD_RELEASE");
        r.put("selectedMode",executionProfile&&!aiMode?selectedMode.name():mode.name());
        r.put("switchKey",switchKey);
        r.put("tapThreshold",executionProfile?0f:MIN_HOLD);r.put("pulseTapQueued",pulseTapQueued);r.put("singleRecoil",singleRecoil==null?Map.of():singleRecoil.status());r.put("flightStance",stancePolicy.flying());r.put("speed",ship.getVelocity().length());r.put("pulseExecution",pulseExecution);
        r.put("brace",bracePose==null?Map.of("active",false):bracePose.status());r.put("execution",executionStatus());r.put("lastExecution",lastExecution);
        r.put("mode",mode.name());r.put("phase",phase.name());r.put("heldLocal",hold);r.put("maximumHold",-1);r.put("normalFullHold",NORMAL_FULL_HOLD);
        r.put("overlimitThreshold",OVERLIMIT_HOLD);r.put("overlimitFullHold",OVERLIMIT_FULL_HOLD);r.put("holdHasHardCap",false);
        r.put("duration",duration);r.put("damageScale",scale);r.put("finalDamageScale",displayScale());r.put("firedLocal",fired);r.put("presentingLocal",presenting);r.put("presentSeconds",presentationSeconds());
        r.put("chargeRatio",chargeRatio(beam));r.put("firstLightLocal",firstLightLocal);r.put("localElapsed",localElapsed);
        r.put("aiMode",aiMode);r.put("background",background);r.put("aiChargeSeconds",aiMode && mode==Mode.CHARGE ? hold : 0f);
        r.put("aiChargeRatio",aiMode ? chargeRatio(beam) : 0f);r.put("aiChargeFiring",aiMode && phase==Phase.FIRING);
        r.put("overlimit",overlimit);r.put("overlimitPower",overlimitPower);r.put("lockoutRemaining",lockoutRemaining);r.put("lockoutAge",lockoutAge);r.put("lockoutEpoch",lockoutEpoch);
        r.put("rightArmLocked",lockoutPending||lockoutRemaining>0);r.put("armLockoutRemaining",lockoutPending?OVERLIMIT_LOCKOUT_SECONDS:lockoutRemaining);r.put("armLockoutAge",lockoutAge);r.put("armLockoutEpoch",lockoutEpoch);
        r.put("rightArmAttackSlots",rightArmAttacks().stream().map(w->w.getSlot().getId()).sorted().toList());
        r.put("armLockScope","This arm native SOURCE/CHARGE and exact declared arm binding attacks; no ship-wide disabled/repair writes");
        r.put("lockoutPending",lockoutPending);r.put("activeRangeMultiplier",activeRangeMult);r.put("chargeRange",beam.getRange());r.put("pointRange",pulse.getRange());
        r.put("firingWidth",shotWidth);r.put("cooldownRemaining",cooldown);r.put("sharedAmmo",ammo.reserve());r.put("ammo",ammo.status());r.put("reason",reason);r.put("gateNote",gateNote);
        r.put("shots",shots);r.put("cancellations",cancellations);r.put("authority",authority==null?"local-native-pilot":authorityOwner);r.put("possessionEpoch",authorityEpoch);
        r.put("groups",groups==null?Map.of("mode","ai-native"):groups.status());r.put("pose",RifleFiringPose.status(ship));r.put("closed",closed);
        return Collections.unmodifiableMap(r);
    }
    private void publish(){ship.setCustomData(KEY,status());}
    private void hud(){
        if(engine.getPlayerShip()!=ship)return;
        if (executionProfile) {
            String name = selectedMode == Mode.PULSE ? "动能实弹" : "高爆光束";
            if (mode != selectedMode && shotInProgress()) name = "下次" + name;
            String detail = switch (phase) {
                case IDLE -> ship.getSelectedGroupAPI() != groups.group ? "请先选中步枪组"
                        : selectedMode == Mode.PULSE ? "按住连射" : "照射 1.5 秒";
                case COOLDOWN -> selectedMode == Mode.PULSE ? "按住连射"
                        : String.format(Locale.ROOT, "光束冷却 %.1f 秒", cooldown);
                case FIRING -> String.format(Locale.ROOT, executionStrikeActive(beam)
                        ? "处决照射 %.1f 秒 · 伤害翻倍" : "照射剩余 %.1f 秒", Math.max(0f, duration - fired));
                case RELEASING -> "即将照射";
                default -> hudText();
            };
            engine.maintainStatusForPlayerShip(KEY, "graphics/icons/hullsys/temporal_shell.png",
                    "步枪 · " + name + " · " + ammoCount() + "发",
                    "[" + Keyboard.getKeyName(switchKey) + "] 切换 · " + detail, false);
            return;
        }
        engine.maintainStatusForPlayerShip(KEY,"graphics/icons/hullsys/temporal_shell.png","光束步枪 · "+(mode==Mode.PULSE?"点射":"蓄力照射")+" · "+ammoCount()+"发",(phase==Phase.IDLE?"点击点射 / 长按蓄力 · ":"")+hudText(),false);
    }
    private int ammoCount(){return ammo.reserve();}
    /** 把处决门的只读判定翻成一句人话，写进 status，并记下是否放行；不改判定本身。 */
    private String executionVerdict(RifleExecutionGate.Snapshot snapshot,ShipAPI target){
        executionOpen=false;
        if(!snapshot.allowed())return "处决不可触发 · "+snapshot.reason()+hullPercentText(snapshot);
        if(engine.getPlayerShip()!=ship)return "处决不可触发 · 非本地驾驶机体"+hullPercentText(snapshot);
        if(target==null||!ContentTargetLocks.inRange(ship,target,beam.getRange()))return "处决不可触发 · 目标超出蓄力枪射程"+hullPercentText(snapshot);
        executionOpen=true;
        return "处决可触发 · "+snapshot.reason()+hullPercentText(snapshot);
    }
    private String hullPercentText(RifleExecutionGate.Snapshot snapshot){
        float fraction=snapshot.hullFraction(),threshold=snapshot.hullThreshold();
        if(fraction<0f)return "";
        return threshold<0f
                ?String.format(Locale.ROOT,"（结构 %.0f%%）",fraction*100f)
                :String.format(Locale.ROOT,"（结构 %.0f%%/处决线 %.0f%%）",fraction*100f,threshold*100f);
    }
    private String hudText(){
        if(pulseExecution)return "处决连发 "+pulseExecutionRounds+" / "+PULSE_EXECUTION_ROUNDS;
        return lockoutPending||lockoutRemaining>0
                ?String.format(Locale.ROOT,"破限后右臂武装宕机 %.1f秒",lockoutPending?OVERLIMIT_LOCKOUT_SECONDS:lockoutRemaining)
                :phase==Phase.HOLDING
                        ?String.format(Locale.ROOT,(overlimit?"破限蓄力 %.1f秒 · 威力×%.2f":"蓄力 %.1f秒 · 松手照射"),hold,displayScale())
                                +(executionOpen?" · 可处决":"")
                        :phase==Phase.PRESENTING
                                ?String.format(Locale.ROOT,"抬枪对准 %.0f%%",Math.min(1,presenting/presentationSeconds())*100)
                                :phase==Phase.FIRING?String.format(Locale.ROOT,"照射 %.1f/%.1f秒 · 伤害×%.2f",fired,duration,displayScale())
                                        :phase==Phase.COOLDOWN?String.format(Locale.ROOT,"冷却 %.1f秒",cooldown):reason;
    }
    private void check(){
        if(Thread.currentThread()!=owner)throw new IllegalStateException("Rifle actions require authoritative combat thread");
        if(closed)throw new IllegalStateException("Rifle modes closed");
    }
    @Override public void close(){
        if(closed)return;
        if(rifleAI!=null)rifleAI.reset();
        /* 先立 closed 再收尾：任何一步抛异常，也绝不允许把「已关闭」这件事丢掉，
           否则下一次 ensure() 会把半个死状态机当活的重用。 */
        closed=true;
        try{cancel("步枪模式已结束");}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.close",ignored);}
        try{closeExecution();}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.close",ignored);}
        if (executionProfile) ship.setCustomData(XI_COOLDOWN, cooldown);
        if(bracePose!=null){try{bracePose.close();}catch(RuntimeException|LinkageError ignored){CaughtLog.once("BeamRifleModes.close",ignored);}bracePose=null;}
        if(singleRecoil!=null)singleRecoil.close();
        phase=Phase.CLOSED;
        pulse.setForceNoFireOneFrame(true);
        beam.setForceNoFireOneFrame(true);
        activeRangeMult=1;
        ship.removeListener(rangeModifier);
        lockoutRemaining=0;lockoutAge=-1;lockoutPending=false;
        ammo.close();
        if(groups!=null)groups.close();
        if(ship.getCustomData().get(KEY+".owner")==this)ship.removeCustomData(KEY+".owner");
        publish();
    }
}
