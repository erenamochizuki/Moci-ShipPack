package xi.arsenal;

import data.scripts.weapons.mech.Moci_MechTransformController;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.WeaponRangeModifier;
import com.fs.starfarer.api.input.InputEventAPI;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.lwjgl.util.vector.Vector2f;

/** One held-charge clock and magazine follow the same rifle through MS/WR changes.
 * All damaging shots remain real installed native weapons. Callbacks only gate and align them. */
public final class ZetaRifleModes implements AutoCloseable {
    public static final String KEY="xi.arsenal.zeta.rifle",BURST="Moci_MSZ_006_rifle_burst",SNIPER="Moci_MSZ_006_rifle_sniper",
            SOURCE_SLOT="ARM_R_SOURCE",SNIPER_SLOT="ZETA_RIFLE_SNIPER",WR_SOURCE_SLOT="WR_MAINGUN",WR_SNIPER_SLOT="WR_RIFLE_SNIPER",WRIST="Moci_MSZ_006_wrist_grenade";
    /** 照射时长固定 1.5 秒（用户 2026-12-05 定）：蓄力只涨伤害倍率 1～2.5×，不再拉长照射。 */
    public static final float MIN_HOLD=.2f,FULL_HOLD=3f,MIN_DURATION=1.5f,MAX_DURATION=1.5f,MAX_DAMAGE=2.5f,MIN_WIDTH=34f,BASE_WIDTH=48f,COOLDOWN=2.4f;
    public enum Mode{BURST,SNIPER}
    public enum Phase{IDLE,HOLDING,WAITING_FORM,PRESENTING,RELEASING,FIRING,COOLDOWN,CLOSED}
    public enum Form{MS,WR,TRANSITION}
    public record Request(boolean accepted,String reason){}
    public record ReloadResult(boolean accepted,String reason,int added){}
    public record Charge(float duration,float damageScale,float rangeMultiplier,float width){}
    /** A trusted same-thread combo owns its physical pose; native firing still belongs to this controller. */
    public interface ComboRig{Object token();boolean valid();boolean readyForBeam();float gunAimAngle(float nativeAim);Vector2f gunTranslation();void onNativeFirstLight();}
    public record ComboRequest(boolean accepted,String reason,ComboLease lease){}
    public final class ComboLease implements AutoCloseable{
        private final ComboRig rig;private final Mode previousMode;private final WeaponGroupAPI originalSelection;private boolean released;
        private ComboLease(ComboRig rig){this.rig=rig;previousMode=mode;originalSelection=ship.getSelectedGroupAPI();}
        // Internal beam mode is independent of the player's selected manual group. In particular,
        // the paid native beam does not need the visible UI to leave the tether command group.
        public Request beginCharge(){checkLease();mode=Mode.SNIPER;comboCall=true;try{return requestFire(true);}finally{comboCall=false;}}
        public Request releaseCharge(){checkLease();comboCall=true;try{return requestFire(false);}finally{comboCall=false;}}
        public boolean active(){return !released&&!closed&&combo==this&&rig.valid();}
        private void checkLease(){check();if(!active())throw new IllegalStateException("Zeta combo lease is stale");}
        @Override public void close(){if(released)return;check();released=true;if(combo==this)try{cancel("连携步枪控制已归还");}finally{combo=null;mode=previousMode;pending=null;groupSyncFrames=0;publish();}}
    }
    private ComboLease combo;private boolean comboCall;
    private RifleBracedPose bracePose;private final RifleStancePolicy stancePolicy=new RifleStancePolicy();
    public static final String ARM_ACTION_KEY="xi.arsenal.zeta.armAction.owner";
    interface PoseDriver extends AutoCloseable{void advance(RifleFiringPose.Stage stage,float dt);boolean ready();void firstLight();void clear();float aim(float nativeAngle);}
    private final Thread owner=Thread.currentThread();private final ShipAPI ship;private final CombatEngineAPI engine;
    private final WeaponAPI msBurst,msBeam,wrBurst,wrBeam;private final List<WeaponAPI> weapons;private final ZetaRifleMagazine ammo;
    private BeamRifleAutofireAI rapidAim;
    private double nextAiRapid;
    private final PoseDriver pose;private final WeaponRangeModifier rangeModifier;
    private Mode mode=Mode.BURST,pending;private Phase phase=Phase.IDLE;private Form form=Form.MS,shotForm;private WeaponAPI shotBeam;
    private boolean closed,fireDown,wasLocal,mappedInput,confirmed,rapidHeld,rapidShot,overdriveWas,tapPending;private int groupSyncFrames;
    private boolean whipRelease;
    private boolean waitingForCooldown;
    /** 处决与柯西共用同一套判定（RifleExecutionGate）：蓄力松手时锁定目标满足处决条件才触发，甩枪只给处决用。
     *  时缓按 DS柯西的渐变：0.25 秒内 1 到 3 倍，收势 0.2 秒回落；处决这一发伤害 ×2。 */
    public static final float EXECUTION_FACING_GRACE=3f;
    private ShipAPI executionTarget;private RifleExecutionTimeLease executionTime;
    private float executionElapsed,executionRecovery=-1,executionRecoveryFactor=1,executionFactor=1;private long executions;
    private float hold,duration=MIN_DURATION,scale=1,range=1,width=MIN_WIDTH,fired,presenting,wait,cooldown;
    private double elapsed,firstLight=-1;private long frames,guardCalls,transitionWaitFrames,shots,cancellations,groupSelections;
    private String reason="就绪",refusal,authorityOwner="";private long authorityEpoch;private BooleanSupplier authority;
    public ZetaRifleModes(ShipAPI ship){this(ship,Objects.requireNonNull(Global.getCombatEngine()),null);}
    ZetaRifleModes(ShipAPI ship,CombatEngineAPI engine,PoseDriver testPose){
        this.ship=Objects.requireNonNull(ship);this.engine=Objects.requireNonNull(engine);
        if(!ZetaOverdriveStats.supports(ship))throw new IllegalArgumentException("Complete Zeta required");
        if(ship.getCustomData().containsKey(KEY+".owner"))throw new IllegalStateException("Zeta rifle owner already installed");
        msBurst=find(ship,SOURCE_SLOT,BURST);msBeam=find(ship,SNIPER_SLOT,SNIPER);wrBurst=find(ship,WR_SOURCE_SLOT,BURST);wrBeam=find(ship,WR_SNIPER_SLOT,SNIPER);
        weapons=List.of(msBurst,msBeam,wrBurst,wrBeam);
        if(!msBeam.isBeam()||msBeam.isBurstBeam()||!wrBeam.isBeam()||wrBeam.isBurstBeam()||msBurst.isBeam()||wrBurst.isBeam())throw new IllegalStateException("Zeta needs native pulse plus continuous beam in each form");
        prepareGroups(ship);ammo=new ZetaRifleMagazine(msBurst,weapons);
        if(testPose!=null)pose=testPose;
        else{
            AutoCloseable lease=RifleFiringPose.attach(ship,new RifleReleaseRig(){public ShipAPI ship(){return ship;}public WeaponAPI source(){return msBurst;}public int standingLegFrame(){return 4;}});
            pose=new PoseDriver(){public void advance(RifleFiringPose.Stage stage,float dt){RifleFiringPose.advance(ship,stage,dt);}public boolean ready(){return RifleFiringPose.readyForBeam(ship);}public void firstLight(){RifleFiringPose.onNativeFirstLight(ship);}public void clear(){RifleFiringPose.clear(ship);}public float aim(float angle){return RifleFiringPose.gunAimAngle(msBurst,angle);}public void close()throws Exception{lease.close();}};
        }
        rangeModifier=new WeaponRangeModifier(){public float getWeaponRangePercentMod(ShipAPI s,WeaponAPI w){return 0;}public float getWeaponRangeFlatMod(ShipAPI s,WeaponAPI w){return 0;}public float getWeaponRangeMultMod(ShipAPI s,WeaponAPI w){return s==ship&&(w==msBeam||w==wrBeam)?range:1;}};
        ship.addListener(rangeModifier);wasLocal=engine.getPlayerShip()==ship&&ship.getShipAI()==null;form=readForm(ship);ship.setCustomData(KEY+".owner",this);prime();publish();
    }
    public static Charge estimate(float seconds){if(!Float.isFinite(seconds)||seconds<0)throw new IllegalArgumentException("Invalid Zeta held charge");float q=Math.max(0,Math.min(1,(seconds-MIN_HOLD)/(FULL_HOLD-MIN_HOLD)));return new Charge(MIN_DURATION+(MAX_DURATION-MIN_DURATION)*q,1+(MAX_DAMAGE-1)*q,1f,MIN_WIDTH+(BASE_WIDTH-MIN_WIDTH)*q);}
    /** Only the outer actor may create native groups. Firing callbacks never edit a live group iterator. */
    public static void prepareGroups(ShipAPI ship){if(ship==null||!ZetaOverdriveStats.supports(ship))return;if(ZetaWeaponGroups.supported(ship)){ZetaWeaponGroups.ensure(ship);return;}for(WeaponAPI weapon:ship.getAllWeapons())if((BURST.equals(weapon.getId())||WRIST.equals(weapon.getId()))&&ship.getWeaponGroupFor(weapon)==null)throw new IllegalStateException("Native Ship needed to install missing Zeta groups");}
    public Request requestMode(Mode wanted){check();Objects.requireNonNull(wanted);if(combo!=null)return no("钢索连携正在独占步枪");if(!live())return no("机体失效");if(wanted!=mode)cancel("手动切换步枪模式");mode=wanted;pending=null;groupSyncFrames=4;if(form!=Form.TRANSITION)selectMode();publish();return new Request(true,"已请求原生步枪组");}
    public Request requestFire(boolean down){
        check();if(combo!=null&&!comboCall)return no("钢索连携正在独占步枪");updateForm(false);
        if (combo==null && !gestureOwned()) return no("当前由AI驾驶");
        if(combo==null&&overdrive()&&mode==Mode.BURST){if(!down){rapidHeld=false;return new Request(true,"停止超载连射");}String block=blocked();if(!block.isEmpty())return no(block);rapidHeld=true;tryRapid();publish();return new Request(true,"超载照射连发");}
        if(combo==null&&down&&!fireDown){if(selectedMode()==null)return no("未选择步枪组");if(tapPending)return no("等待本次点射结束");mode=Mode.SNIPER;}
        if (down) {
            if (fireDown) return new Request(true, "保持蓄力");
            if (mode != Mode.SNIPER) return no("请选择光束步枪组");
            ammo.observe();
            String block = chargeBlock();
            if (!block.isEmpty()) return no(block);
            if (rifleReady()) return beginHeldCharge();
            if (mappedInput && combo == null && !overdrive() && (phase == Phase.COOLDOWN || phase == Phase.IDLE)) {
                waitingForCooldown = true;
                reason = "保持按住，冷却结束后开始蓄力";
                publish();
                return new Request(true, reason);
            }
            return no("步枪冷却或上次射击未结束");
        }
        if (waitingForCooldown) {
            waitingForCooldown = false;
            reason = "已松手，取消等待蓄力";
            refusal = reason;
            publish();
            return new Request(true, reason);
        }
        if(!fireDown||phase!=Phase.HOLDING)return no("没有待释放的蓄力");fireDown=false;
        if(hold+1e-5f<MIN_HOLD){if(combo!=null){cancel("蓄力不足0.2秒");publish();return new Request(false,reason);}String block=blocked();if(!block.isEmpty()){cancel(block);return no(block);}cancel("短按点射");mode=Mode.BURST;if(nativeCooldown()>0||phase!=Phase.IDLE||cooldown>0)return no("等待本次点射冷却");ammo.observe();if(ammo.reserve()<1)return no("步枪弹仓为空");tapPending=true;burst().setForceNoFireOneFrame(false);prime();publish();return new Request(true,"原生点射");}
        String block=blocked();if(!block.isEmpty()){cancel(block);publish();return new Request(false,reason);}
        apply(estimate(hold));phase=Phase.WAITING_FORM;reason="等待形态就绪后释放";beginRelease();prime();publish();return new Request(true,reason);
    }
    public ComboRequest acquireCombo(ComboRig rig){
        closeBrace();
        check();Objects.requireNonNull(rig);Object arms=ship.getCustomData().get(ARM_ACTION_KEY);
        if(combo!=null||arms!=rig.token()||!rig.valid()||readForm(ship)!=Form.MS||!live()||engine.isPaused()||ship.controlsLocked()||ship.getFluxTracker().isOverloadedOrVenting())return new ComboRequest(false,"机体或双臂正在执行其他动作",null);
        if(waitingForCooldown||!rifleReady())return new ComboRequest(false,"等待步枪本次开火与冷却结束",null);
        ammo.observe();if(ammo.reserve()<1)return new ComboRequest(false,"步枪弹仓为空",null);
        if(authority==null&&engine.getPlayerShip()!=ship||authority!=null&&!authority.getAsBoolean())return new ComboRequest(false,"当前驾驶控制未授权",null);
        pose.clear();combo=new ComboLease(rig);pending=null;groupSyncFrames=0;prime();publish();return new ComboRequest(true,"取得连携步枪租约，保留当前手动武器组",combo);
    }
    public static Vector2f gunTranslation(WeaponAPI source){Vector2f brace=RifleBracedPose.gunTranslation(source);if(brace!=null)return brace;ZetaRifleModes own=instance(source.getShip());if(own!=null&&own.combo!=null)return new Vector2f(own.combo.rig.gunTranslation());if(ZetaTetherPose.blocksGuard(source.getShip()))return ZetaTetherPose.armTranslation(source.getShip(),false);return RifleFiringPose.gunTranslation(source);}
    public Request bindAuthority(String controller,long epoch,BooleanSupplier valid){check();if(controller==null||controller.isBlank()||epoch<=authorityEpoch||valid==null)return no("控制代次无效");cancel("驾驶控制已重新绑定");authorityOwner=controller;authorityEpoch=epoch;authority=valid;return new Request(true,"权威步枪动作已绑定");}
    public void releaseAuthority(String controller,long epoch){check();if(authority!=null&&authorityOwner.equals(controller)&&authorityEpoch==epoch){cancel("驾驶控制已释放");authority=()->false;publish();}}
    public void cancelCharge(String why){check();cancel(why==null?"蓄力已取消":why);publish();}
    /** Atomically refill all four native drivers. The caller owns/debits the E-cap inventory. */
    public ReloadResult refillMagazine(){
        check();if(!live()||Global.getCombatEngine()!=engine)return new ReloadResult(false,"机体或战场失效",0);
        if(ship.controlsLocked()||ship.getFluxTracker().isOverloaded())return new ReloadResult(false,"当前无法更换E-cap",0);
        ammo.observe();if(ammo.pending())return new ReloadResult(false,"等待照射首亮确认后再更换E-cap",0);
        int added=ammo.refill();publish();return new ReloadResult(added>0,added>0?"E-cap已补满共享弹匣":"共享弹匣已满",added);
    }
    public void processInput(List<InputEventAPI> events){check();if(events==null||engine.getPlayerShip()!=ship||ship.getShipAI()!=null||authority!=null||combo!=null)return;
        for(InputEventAPI event:events){if(event==null||event.isConsumed()||event.isRepeat())continue;
            // A refused press left nothing to release: stay quiet so the reason it was refused for stays on screen.
            if(event.isControlUpEvent("SHIP_FIRE")&&(fireDown||rapidHeld||mappedInput)){if(fireDown||rapidHeld||waitingForCooldown)requestFire(false);mappedInput=false;event.consume();}
            else if(event.isControlDownEvent("SHIP_FIRE")&&selectedMode()!=null){mappedInput=true;requestFire(true);event.consume();}}
    }
    public void advance(float localStep,boolean completeWr){
        check();if(!Float.isFinite(localStep)||localStep<0)throw new IllegalArgumentException("Invalid Zeta rifle local time");frames++;elapsed+=localStep;ammo.observe();stancePolicy.update(ship.getVelocity().length());updateForm(true);confirm();
        boolean local=engine.getPlayerShip()==ship && ship.getShipAI()==null;
        if(authority==null&&wasLocal!=local)cancel("驾驶机体已切换");
        wasLocal=local;
        boolean overloaded=overdrive();if(overdriveWas!=overloaded){if(combo==null){cancel("超载武装状态切换");mode=Mode.BURST;groupSyncFrames=3;}overdriveWas=overloaded;}
        if(combo==null&&groupSyncFrames>0&&form!=Form.TRANSITION){selectMode();groupSyncFrames--;}
        else if(!activeCharge()&&combo==null)refreshSelection();
        else if(gestureOwned()&&combo==null&&activeCharge()&&form!=Form.TRANSITION&&groupSyncFrames==0&&ship.getSelectedGroupAPI()!=null&&selectedMode()!=(rapidShot?Mode.BURST:Mode.SNIPER))cancel("原生武器组已切换");
        if (aiOverdrive()) advanceAiRapid(localStep);
        else rapidAim = null;
        if(activeCharge()){String block=blocked();if(!block.isEmpty())cancel(block);}
        if(tapPending&&selectedMode()==null)cancel("切组取消待发点射");
        if(phase==Phase.HOLDING){hold+=localStep;apply(estimate(hold));}
        else if(phase==Phase.WAITING_FORM){transitionWaitFrames++;beginRelease();}
        else if(phase==Phase.PRESENTING){presenting+=localStep;if(form==Form.MS){if(combo==null)pose.advance(RifleFiringPose.Stage.PRESENTING,localStep);if(combo==null?pose.ready()&&executionFacingReady():combo.rig.readyForBeam())arm();}}
        else if(phase==Phase.RELEASING){wait+=localStep;if(wait>.5f)cancel("原生照射首亮未确认，已撤销预留");}
        else if(phase==Phase.FIRING){fired+=localStep;if(fired>=duration)finish("照射完成");}
        else if(phase==Phase.COOLDOWN){cooldown=Math.max(0,cooldown-localStep*cooldownRate());if(cooldown<=0&&dark(msBeam)&&dark(wrBeam)){phase=Phase.IDLE;rapidShot=false;confirmed=false;reason="就绪";range=1;}}
        if (waitingForCooldown) {
            String block = chargeBlock();
            if (!block.isEmpty()) cancel(block);
            else if (rifleReady()) beginHeldCharge();
        }
        if(rapidHeld&&(selectedMode()!=Mode.BURST||!overloaded||!blocked().isEmpty()))rapidHeld=false;
        if(combo==null&&overloaded&&selectedMode()!=Mode.BURST)rapidHeld=false;
        if(rapidHeld)tryRapid();
        if(combo==null&&!rapidShot&&form==Form.MS){
            if(phase==Phase.HOLDING&&!stancePolicy.flying())pose.advance(RifleFiringPose.Stage.HOLDING,localStep);
            else if(phase==Phase.FIRING&&whipRelease)pose.advance(RifleFiringPose.Stage.FIRING,localStep);
            else if(phase!=Phase.PRESENTING&&phase!=Phase.RELEASING)pose.advance(RifleFiringPose.Stage.CLOSING,localStep);
        }else pose.clear();
        if(combo==null&&phase==Phase.IDLE&&!fireDown&&!rapidHeld)mode=Mode.BURST;
        // A refusal is only true while its cause lasts: once a press would be accepted, stop showing it.
        if(refusal!=null){if(!refusal.equals(reason))refusal=null;else if(combo==null&&!fireDown&&!rapidHeld&&!tapPending&&rifleReady()&&chargeBlock().isEmpty()){reason="就绪";refusal=null;}}
        advanceExecution(localStep);updateBrace(localStep);align();prime();publish();hud();
    }
    private void updateBrace(float dt){
        boolean owned=authority==null?engine.getPlayerShip()==ship&&ship.getShipAI()==null:authority.getAsBoolean();
        boolean wanted=owned&&ZetaRifleMount.slot(ship,"ARM_L")!=null&&ZetaRifleMount.slot(ship,"BODY")!=null&&form==Form.MS&&combo==null&&phase!=Phase.PRESENTING&&phase!=Phase.WAITING_FORM&&!overdrive()&&!stancePolicy.flying()
            &&selectedMode()!=null&&!ship.getCustomData().containsKey(ARM_ACTION_KEY)&&!ship.getCustomData().containsKey(RifleFiringPose.KEY)
            &&!ZetaTetherPose.blocksGuard(ship)&&!ZetaBeamDeflection.isBlockingRifle(ship)&&RifleFiringPose.blockedReason(ship).isEmpty();
        if(!wanted&&bracePose!=null&&(form!=Form.MS||stancePolicy.flying()||selectedMode()==null||combo!=null||ship.getCustomData().containsKey(ARM_ACTION_KEY)||!RifleFiringPose.blockedReason(ship).isEmpty())){closeBrace();return;}
        if(bracePose==null&&wanted)bracePose=new RifleBracedPose(ship,msBurst);
        if(bracePose!=null){bracePose.advance(dt,wanted,msBurst.getCurrAngle());if(bracePose.finished())closeBrace();}
    }
    private void closeBrace(){if(bracePose!=null){bracePose.close();bracePose=null;}}
    private void updateForm(boolean outer){Form next=readForm(ship);if(next==form)return;Form previous=form;form=next;
        if(next==Form.TRANSITION){pose.clear();if(phase==Phase.PRESENTING||phase==Phase.RELEASING){ammo.cancel();phase=Phase.WAITING_FORM;presenting=wait=0;reason="保留蓄力，等待变形完成";}else if(phase==Phase.FIRING)finish("变形中结束已发出的照射");}
        else{if(combo==null){groupSyncFrames=4;if(outer)selectMode();}if(previous==Form.TRANSITION&&phase==Phase.HOLDING)reason="形态就绪，保留原蓄力";}
    }
    private void beginRelease(){if(phase!=Phase.WAITING_FORM||form==Form.TRANSITION)return;if(combo==null){groupSyncFrames=Math.max(groupSyncFrames,3);selectMode();}
        // 甩枪动作只给处决用（和 DS柯西一致）：锁定目标满足处决条件才甩枪处决；
        // 否则不甩枪，站立时保持双手托枪直接照射、飞行时单手照射，托枪在照射期间继续保持。
        whipRelease=combo==null&&form==Form.MS&&beginExecution();
        if(whipRelease)closeBrace();
        if(form==Form.MS&&(combo!=null||whipRelease)){phase=Phase.PRESENTING;presenting=0;if(whipRelease)pose.advance(RifleFiringPose.Stage.PRESENTING,0);reason=whipRelease?"处决：转身甩枪对准锁定目标":"等待连携右臂瞄准门禁";}
        else{pose.clear();arm();}
    }
    private void arm(){if(form==Form.TRANSITION)return;if(!ammo.reserveBeam()){cancel("步枪弹仓为空");return;}shotForm=form;shotBeam=beam();phase=Phase.RELEASING;wait=0;reason="等待原生照射首亮";}
    private void confirm(){if(phase!=Phase.RELEASING||shotBeam==null||dark(shotBeam))return;if(!ammo.pending())throw new IllegalStateException("Zeta native beam lacks its ammunition reservation");ammo.confirmBeam();confirmed=true;phase=Phase.FIRING;fired=0;firstLight=elapsed;shots++;if(shotForm==Form.MS&&!rapidShot){if(combo!=null)combo.rig.onNativeFirstLight();else if(whipRelease)pose.firstLight();}reason="照射中";if(Global.getSoundPlayer()!=null)Global.getSoundPlayer().playSound("moci_wpn_magnum_03",1,.25f,shotBeam.getFirePoint(0),ship.getVelocity());publish();}
    private boolean overdrive(){return ZetaOverdriveLifecycle.immune(ship);}
    private boolean aiOverdrive() {
        return authority == null && combo == null && ship.getShipAI() != null && overdrive();
    }

    /** 超载会锁住普通三连射。AI 同样走原有短照射、扣弹和首亮流程，不模拟玩家按键。 */
    private void advanceAiRapid(float dt) {
        if (form == Form.TRANSITION || !blocked().isEmpty()) return;
        if (rapidAim == null || rapidAim.getWeapon() != burst()) rapidAim = new BeamRifleAutofireAI(burst());
        rapidAim.update(engine, beam(), dt, true, null);
        if (form == Form.MS) rapidAim.trackIfNeeded(dt);
        if (phase == Phase.IDLE && elapsed >= nextAiRapid && rapidAim.canHit(engine, beam().getRange())) {
            tryRapid();
            if (phase == Phase.RELEASING) nextAiRapid = elapsed + BeamRifleModes.AI_PULSE_INTERVAL;
        }
    }
    /** Short actual continuous-beam pulses reuse the installed beam, its native flux costs and
     * shared magazine. Dark/charge-down is mandatory; there is no extra scripted refire timer. */
    private void tryRapid(){if(combo!=null||!overdrive()||mode!=Mode.BURST||form==Form.TRANSITION||phase!=Phase.IDLE||!blocked().isEmpty()||!dark(msBeam)||!dark(wrBeam)||cycleActive(msBurst)||cycleActive(wrBurst))return;
        ammo.observe();if(ammo.reserve()<1)return;rapidShot=true;confirmed=false;hold=0;duration=.22f;scale=1;range=1f;width=BASE_WIDTH;fired=wait=0;arm();}
    private void finish(String why){phase=Phase.COOLDOWN;whipRelease=false;executionTarget=null;cooldown=rapidShot?0:Math.max(cooldown,COOLDOWN);fireDown=false;reason=why;}
    private void cancel(String why){waitingForCooldown=false;rapidHeld=false;whipRelease=false;executionTarget=null;tapPending=false;for(WeaponAPI w:weapons)w.setForceFireOneFrame(false);if(activeCharge()){cancellations++;if(confirmed)finish(why);else{ammo.cancel();phase=Phase.IDLE;range=1;}}fireDown=false;mappedInput=false;hold=presenting=wait=0;pose.clear();reason=why;prime();}
    private void apply(Charge charge){duration=charge.duration();scale=charge.damageScale();range=charge.rangeMultiplier();width=charge.width();}
    private boolean activeCharge(){return phase==Phase.HOLDING||phase==Phase.WAITING_FORM||phase==Phase.PRESENTING||phase==Phase.RELEASING||phase==Phase.FIRING;}
    private String blocked(){if(closed||!live()||Global.getCombatEngine()!=engine)return "机体或战场失效";if(engine.isPaused()||ship.controlsLocked())return "机体控制已暂停";
        if(!aiOverdrive()){
            if(authority==null&&engine.getPlayerShip()!=ship)return "不是当前本地驾驶机体";if(authority!=null&&!authority.getAsBoolean())return "远端驾驶代次失效";
            if(combo==null&&selectedMode()==null)return "未选择步枪组";
        }else if(ship.isPhased())return "相位中";
        if(authority==null&&mappedInput&&!org.lwjgl.opengl.Display.isActive())return "窗口失焦，取消本地蓄力";
        if(authority==null&&(engine.isUIShowingDialog()||engine.getCombatUI()!=null&&(engine.getCombatUI().isShowingCommandUI()||engine.getCombatUI().isShowingDeploymentDialog())))return "界面正在占用输入";
        if(ship.getFluxTracker().isOverloadedOrVenting())return "过载或排幅取消蓄力";
        if(ship.isHoldFire()||ship.isHoldFireOneFrame())return "机体暂时禁火";
        if(form!=Form.TRANSITION&&(burst().isDisabled()||burst().isForceDisabled()||beam().isDisabled()||beam().isForceDisabled()))return "步枪部位已禁用";
        Object arms=ship.getCustomData().get(ARM_ACTION_KEY);
        if(form==Form.MS&&arms!=null&&(combo==null||arms!=combo.rig.token()))return "其他技能正在占用双臂";
        if(combo!=null&&!combo.rig.valid())return "钢索连携控制已失效";
        if(form==Form.MS&&ZetaBeamDeflection.isBlockingRifle(ship))return "双臂正在执行光束弹开";
        if(form==Form.MS&&combo==null){String poseBlock=RifleFiringPose.blockedReason(ship);if(!poseBlock.isEmpty())return poseBlock;}return "";
    }
    private String chargeBlock() {
        String block = blocked();
        if (!block.isEmpty()) return block;
        return ammo.reserve() < 1 ? "步枪弹仓为空" : "";
    }
    private boolean rifleReady() {
        return phase == Phase.IDLE && cooldown <= 0 && nativeCooldown() <= 0 && dark(msBeam) && dark(wrBeam)
                && !cycleActive(msBurst) && !cycleActive(wrBurst);
    }
    private Request beginHeldCharge() {
        waitingForCooldown = false;
        mode = Mode.SNIPER;
        rapidShot = false;
        fireDown = true;
        hold = 0;
        confirmed = false;
        firstLight = -1;
        phase = Phase.HOLDING;
        apply(estimate(0));
        reason = "按住蓄力，松手释放；变形保留蓄力";
        prime();
        publish();
        return new Request(true, reason);
    }
    private void refreshSelection(){Mode wanted=selectedMode();if(wanted==null||wanted==mode){pending=null;return;}if(cycleActive(burst())||!dark(msBeam)||!dark(wrBeam)){pending=wanted;transitionWaitFrames++;}else{mode=wanted;pending=null;}}
    private Mode selectedMode(){WeaponGroupAPI selected=ship.getSelectedGroupAPI();if(selected==null)return null;for(WeaponAPI weapon:selected.getWeaponsCopy())if(weapon==burst())return mode;return null;}
    private boolean selectMode(){if(combo!=null)return false;WeaponAPI wanted=burst();List<WeaponGroupAPI> groups=ship.getWeaponGroupsCopy();for(int i=0;i<groups.size();i++)if(groups.get(i).getWeaponsCopy().stream().anyMatch(w->w==wanted)){if(ship.getSelectedGroupAPI()!=groups.get(i)){ship.giveCommand(ShipCommand.SELECT_GROUP,null,i);groupSelections++;}return true;}return false;}
    private boolean live(){return ship.isAlive()&&!ship.isHulk()&&!ship.wasRemoved()&&engine.isEntityInPlay(ship);}
    private float cooldownRate(){float rate=ship.getMutableStats().getEnergyRoFMult().getModifiedValue();if(!Float.isFinite(rate)||rate<0)throw new IllegalStateException("Invalid native optical fire rate");return Math.min(100,rate);}
    private float nativeCooldown(){return Math.max(msBurst.getCooldownRemaining(),wrBurst.getCooldownRemaining());}
    private WeaponAPI burst(){return form==Form.WR?wrBurst:msBurst;}
    private WeaponAPI beam(){return form==Form.WR?wrBeam:msBeam;}
    private void prime(){boolean holdFire=ship.isHoldFire()||ship.isHoldFireOneFrame();for(WeaponAPI weapon:weapons){boolean allowed;if(SNIPER.equals(weapon.getId()))allowed=weapon==shotBeam&&(phase==Phase.RELEASING||phase==Phase.FIRING)&&form==shotForm&&form!=Form.TRANSITION;
            else allowed=!overdrive()&&combo==null&&weapon==burst()&&form!=Form.TRANSITION&&mode==Mode.BURST&&phase==Phase.IDLE&&cooldown<=0&&(!gestureOwned()||tapPending||cycleActive(weapon))&&!(form==Form.MS&&ship.getCustomData().get(ARM_ACTION_KEY)!=null);
            if(holdFire||!allowed)weapon.setForceNoFireOneFrame(true);if(form==Form.TRANSITION)weapon.stopFiring();}}
    private void align(){
        if(form==Form.MS){
            // 原版瞄准追踪器（0.98a trackers.oOOO）只要被 setCurrAngle 写过，下一次更新就跳过自动转向、
            // 只把角度夹回射界。所以只在动作真正接管枪口时才写可见步枪；平时不写，让原生炮塔照常转向准星/目标。
            // 以前每帧无条件写，炮塔被冻住：甩枪动作把枪甩到胸前左侧（夹在射界最左）后就再也转不回来。
            Float owned=null;
            if(combo!=null)owned=combo.rig.gunAimAngle(msBurst.getCurrAngle());
            else if(ZetaTetherPose.blocksGuard(ship))owned=ZetaTetherPose.rightAimAngle(ship);
            else if(whipRelease&&(phase==Phase.PRESENTING||phase==Phase.RELEASING||phase==Phase.FIRING&&executionTarget!=null))owned=pose.aim(intendedAim());
            if(owned!=null)msBurst.setCurrAngle(owned);
            msBeam.setCurrAngle(msBurst.getCurrAngle());
        }
        if(form==Form.WR){wrBurst.setCurrAngle(ship.getFacing());wrBeam.setCurrAngle(ship.getFacing());}
        ZetaRifleWeaponEffect.reconcile(msBurst);ZetaRifleWeaponEffect.reconcile(wrBurst);
        ZetaRifleMount.synchronize(msBeam,msBurst);ZetaRifleMount.synchronize(wrBeam,wrBurst);}
    // 控制器缺失时的裁决：Moci_MSZ_006 的 ARM_R_SOURCE（TURRET、arc 95、BUILT_IN、非隐藏）挂着
    // Moci_MSZ_006_rifle_burst（projectileSpecId Moci_MSZ_006_rifle_burst_shot，真实伤害），AI 可原生开火，
    // 无条件禁火 = 永久哑火（P1 缺陷类别）；而 sniper 光束（ZETA_RIFLE_SNIPER / WR_RIFLE_SNIPER）与
    // WR 形态的 burst（WR_MAINGUN）全在 HIDDEN 槽，AI 无法原生开火、只能由控制器触发，继续禁火无害。
    // 判据见 XiWeaponControlOwnership。
    /** 甩枪要甩向的方向：处决时取锁定目标，否则本地玩家驾驶时取准星方向；都夹在步枪槽射界内，取不到就沿用原生炮塔当前角度。
     * 甩枪期间枪口由动作写入、原生转向暂停，所以不能拿枪自己的角度当目标，否则只会甩回原处。 */
    private float intendedAim(){
        float current=msBurst.getCurrAngle();Vector2f at=msBurst.getLocation(),goal=null;
        if(executionTarget!=null&&executionTarget.isAlive())goal=executionTarget.getLocation();
        else if(authority==null&&engine.getPlayerShip()==ship&&ship.getShipAI()==null)goal=ship.getMouseTarget();
        if(goal==null||at==null)return current;
        float wanted=(float)Math.toDegrees(Math.atan2(goal.y-at.y,goal.x-at.x));
        float center=ship.getFacing()+msBurst.getSlot().getAngle(),half=msBurst.getSlot().getArc()*.5f;
        float offset=((wanted-center)%360+540)%360-180;
        return center+Math.max(-half,Math.min(half,offset));
    }
    /** 蓄力松手时判断能否处决：本地玩家驾驶、锁定目标满足处决条件且在狙击射程内，并取得处决时缓。 */
    private boolean beginExecution(){
        if(authority!=null||engine.getPlayerShip()!=ship||ship.getShipAI()!=null)return false;
        ShipAPI target=ship.getShipTarget();
        if(!RifleExecutionGate.evaluate(engine,ship,target).allowed()||!ContentTargetLocks.inRange(ship,target,msBeam.getRange()))return false;
        // 时缓租约整场只能有一个所有者；取不到就不处决、按普通照射，并留日志（不是吞异常：这是正常的分支判断）。
        try{if(executionTime==null)executionTime=new RifleExecutionTimeLease(engine,ship);}
        catch(IllegalStateException unavailable){Global.getLogger(ZetaRifleModes.class).warn("[MOCI-ZETA-EXEC] 处决时缓不可用，按普通照射："+unavailable.getMessage());return false;}
        executionTarget=target;executionElapsed=0;executionRecovery=-1;executions++;return true;
    }
    /** 处决期间：转身对准、渐入时缓、目标失效或解锁就撤销；处决结束后按收势曲线把时缓回落到 1 并归还租约。 */
    private void advanceExecution(float dt){
        if(executionTarget!=null&&(phase==Phase.PRESENTING||phase==Phase.RELEASING||phase==Phase.FIRING)){
            ShipAPI target=executionTarget;
            if(!target.isAlive()||target.isHulk()||target.wasRemoved()||!engine.isEntityInPlay(target)){if(phase==Phase.FIRING)finish("处决目标已击毁，收势");else cancel("处决目标已失效，撤销处决");return;}
            if(phase!=Phase.FIRING&&!RifleExecutionGate.stillLocked(engine,ship,target)){cancel("处决目标已解锁或切换，撤销处决");return;}
            XiExecutionFacing.advance(ship,target);
            executionElapsed+=dt;executionFactor=1+2*smoother(executionElapsed*4f);
            if(executionTime!=null&&!executionTime.setFactor(executionFactor)){executionTime=null;executionFactor=1;}
            return;
        }
        executionTarget=null;
        if(executionTime==null)return;
        if(executionRecovery<0){executionRecovery=0;executionRecoveryFactor=executionFactor;}
        executionRecovery+=dt;executionFactor=1+(executionRecoveryFactor-1)*(1-smoother(executionRecovery*5f));
        if(executionRecovery>=.2f||!executionTime.setFactor(executionFactor))closeExecutionTime();
    }
    private boolean executionFacingReady(){return executionTarget==null||XiExecutionFacing.ready(ship,executionTarget)||presenting>EXECUTION_FACING_GRACE;}
    private boolean executionStrike(){return executionTarget!=null&&confirmed&&phase==Phase.FIRING;}
    private void closeExecutionTime(){if(executionTime!=null){executionTime.close();executionTime=null;}executionFactor=1;executionRecovery=-1;}
    private static float smoother(float value){float t=Math.max(0,Math.min(1,value));return t*t*t*(t*(t*6-15)+10);}
    private boolean gestureOwned(){return authority!=null||engine.getPlayerShip()==ship&&ship.getShipAI()==null;}
    public static void beforeWeapon(WeaponAPI weapon){ZetaRifleModes own=instance(weapon.getShip());if(own==null){XiWeaponControlOwnership.settleWithoutController(weapon);return;}own.guardCalls++;own.updateForm(false);own.align();own.prime();if(weapon==own.burst()&&(own.tapPending||cycleActive(weapon))&&!weapon.isForceNoFireOneFrame()&&own.blocked().isEmpty())weapon.setForceFireOneFrame(true);if(weapon==own.shotBeam&&(own.phase==Phase.RELEASING||own.phase==Phase.FIRING)&&own.form==own.shotForm&&!weapon.isForceNoFireOneFrame()&&own.blocked().isEmpty())weapon.setForceFireOneFrame(true);}
    public static void afterWeapon(WeaponAPI weapon){ZetaRifleModes own=instance(weapon.getShip());if(own!=null){if(weapon==own.burst()&&cycleActive(weapon))own.tapPending=false;own.align();own.confirm();}}
    public static boolean cycleActive(WeaponAPI weapon){boolean charging=weapon.isFiring()&&weapon.getChargeLevel()>.0001f;return weapon.isBeam()?charging||!dark(weapon):weapon.isInBurst()||charging;}
    private static boolean dark(WeaponAPI weapon){return weapon.getBeams().stream().noneMatch(b->b.getBrightness()>.0001f);}
    public static boolean msForm(ShipAPI ship){Object state=ship.getCustomData().get(Moci_MechTransformController.CUSTOM_TRANSFORM_STATE);return !Boolean.TRUE.equals(ship.getCustomData().get(Moci_MechTransformController.CUSTOM_TRANSFORMED))&&!Boolean.TRUE.equals(ship.getCustomData().get(Moci_MechTransformController.CUSTOM_PARTS_HIDDEN))&&(state==null||"NORMAL".equals(state));}
    static Form readForm(ShipAPI ship){if(msForm(ship))return Form.MS;Object state=ship.getCustomData().get(Moci_MechTransformController.CUSTOM_TRANSFORM_STATE);WeaponAPI pack=ZetaRifleMount.slot(ship,"BACKPACK");if("TRANSFORMED".equals(state)&&Boolean.TRUE.equals(ship.getCustomData().get(Moci_MechTransformController.CUSTOM_TRANSFORMED))&&pack!=null&&pack.getAnimation()!=null&&pack.getAnimation().getFrame()==11)return Form.WR;return Form.TRANSITION;}
    public static WeaponAPI activeDriver(ShipAPI ship){ZetaRifleModes own=instance(ship);return own==null?optional(ship,SOURCE_SLOT,BURST):own.mode==Mode.SNIPER?own.beam():own.burst();}
    public static void alignInactiveSource(ShipAPI ship){ZetaRifleModes own=instance(ship);if(own!=null)own.align();}
    public static ZetaRifleModes instance(ShipAPI ship){Object value=ship==null?null:ship.getCustomData().get(KEY+".owner");return value instanceof ZetaRifleModes own&&!own.closed?own:null;}
    public static float firingScale(WeaponAPI weapon){ZetaRifleModes own=instance(weapon.getShip());return own==null?1:own.scale*(own.executionStrike()?BeamRifleModes.EXECUTION_DAMAGE_MULT:1f);}
    public static float firingWidthMultiplier(WeaponAPI weapon){ZetaRifleModes own=instance(weapon.getShip());return own==null?MIN_WIDTH/BASE_WIDTH:own.width/BASE_WIDTH;}
    public static float heldRatio(ShipAPI ship){ZetaRifleModes own=instance(ship);return own==null?0:Math.min(1,own.hold/FULL_HOLD);}
    public Map<String,Object> status(){Map<String,Object> row=new LinkedHashMap<>();row.put("inputPolicy","SINGLE_GROUP_CLICK_OR_HOLD_RELEASE");row.put("executionActive",executionTarget!=null);row.put("executionFactor",executionFactor);row.put("executions",executions);row.put("tapThreshold",MIN_HOLD);row.put("tapPending",tapPending);row.put("rapidHeld",rapidHeld);row.put("rapidShot",rapidShot);row.put("overdrive",overdrive());row.put("closed",closed);row.put("comboExclusive",combo!=null);row.put("comboOriginalGroupIdentity",combo==null?"":groupIdentity(combo.originalSelection));row.put("selectedGroupIdentity",groupIdentity(ship.getSelectedGroupAPI()));row.put("comboUserChangedSelection",combo!=null&&ship.getSelectedGroupAPI()!=combo.originalSelection);row.put("comboSelectionPolicy","internal native beam never selects or restores a manual group");row.put("groupSelections",groupSelections);row.put("mode",mode.name());row.put("pendingMode",pending==null?"":pending.name());row.put("phase",phase.name());row.put("form",form.name());row.put("msEnabled",form==Form.MS&&!closed);row.put("heldLocal",hold);row.put("duration",duration);row.put("damageScale",scale);row.put("rangeMultiplier",range);row.put("firingWidth",width);row.put("firedLocal",fired);row.put("presentingLocal",presenting);row.put("presentSeconds",form==Form.WR?0:RifleFiringPose.presentation(0).total());row.put("firstLightLocal",firstLight);row.put("localElapsed",elapsed);row.put("shots",shots);row.put("cancellations",cancellations);row.put("fireDown",fireDown);row.put("sharedAmmo",ammo.reserve());row.put("ammo",ammo.status());row.put("cooldownRemaining",cooldown);row.put("reason",reason);row.put("frames",frames);row.put("guardCalls",guardCalls);row.put("transitionWaitFrames",transitionWaitFrames);row.put("sourceSlot",burst().getSlot().getId());row.put("sniperSlot",beam().getSlot().getId());row.put("sourceAngle",burst().getCurrAngle());row.put("sniperAngle",beam().getCurrAngle());groupFields(row,"burst",ship.getWeaponGroupFor(burst()));groupFields(row,"sniper",ship.getWeaponGroupFor(beam()));WeaponAPI wrist=optional(ship,"ZETA_WRIST_L",WRIST);groupFields(row,"wrist",wrist==null?null:ship.getWeaponGroupFor(wrist));return Collections.unmodifiableMap(row);}
    private static String groupIdentity(WeaponGroupAPI group){return group==null?"":Integer.toHexString(System.identityHashCode(group));}
    private void groupFields(Map<String,Object> row,String prefix,WeaponGroupAPI wanted){List<WeaponGroupAPI> groups=ship.getWeaponGroupsCopy();int index=-1;for(int i=0;i<groups.size();i++)if(groups.get(i)==wanted&&wanted!=null){index=i;break;}row.put(prefix+"GroupIndex",index);row.put(prefix+"GroupVisible",index>=0);if(index>=0)row.put(prefix+"GroupNumber",index+1);}
    private Request no(String why){reason=why;refusal=why;publish();return new Request(false,why);}
    private void publish(){ship.setCustomData(KEY,status());}
    private void hud(){if(engine.getPlayerShip()==ship)engine.maintainStatusForPlayerShip(KEY,"graphics/icons/hullsys/high_energy_focus.png","Z步枪 · "+(overdrive()?"超载照射连发":executionTarget!=null?"处决狙击":mode==Mode.SNIPER?"蓄力狙击":"三连点射"),phase==Phase.HOLDING?String.format(Locale.ROOT,"蓄力 %.1f秒 · 松手释放 · 变形保留",hold):phase==Phase.IDLE?"点击点射 / 长按蓄力 · "+reason:phase==Phase.COOLDOWN&&cooldown>0?String.format(Locale.ROOT,"冷却 %.1f秒 · %s",cooldown/Math.max(.01f,cooldownRate()),reason):reason,phase==Phase.COOLDOWN);}
    private void check(){if(Thread.currentThread()!=owner)throw new IllegalStateException("Zeta rifle requires its battle owner thread");if(closed)throw new IllegalStateException("Zeta rifle closed");}
    private static WeaponAPI find(ShipAPI ship,String slot,String id){WeaponAPI weapon=optional(ship,slot,id);if(weapon==null)throw new IllegalStateException("Zeta native rifle driver missing: "+slot+" / "+id);return weapon;}
    private static WeaponAPI optional(ShipAPI ship,String slot,String id){for(WeaponAPI weapon:ship.getAllWeapons())if(weapon.getSlot()!=null&&slot.equals(weapon.getSlot().getId())&&id.equals(weapon.getId()))return weapon;return null;}
    @Override public void close(){
        closeBrace();
        if(closed)return;if(combo!=null)combo.close();if(Thread.currentThread()!=owner)throw new IllegalStateException("Zeta rifle cleanup requires its owner thread");Throwable failure=null;
        for(AutoCloseable item:new AutoCloseable[]{()->cancel("步枪已关闭"),this::closeExecutionTime,ammo,pose,()->ship.removeListener(rangeModifier)})try{item.close();}catch(Throwable error){if(error instanceof VirtualMachineError fatal)throw fatal;if(failure==null)failure=error;else failure.addSuppressed(error);}
        closed=true;phase=Phase.CLOSED;for(WeaponAPI weapon:weapons)weapon.setForceNoFireOneFrame(true);if(ship.getCustomData().get(KEY+".owner")==this)ship.removeCustomData(KEY+".owner");publish();
        if(failure!=null)throw new IllegalStateException("Zeta rifle cleanup failed",failure);
    }
}
