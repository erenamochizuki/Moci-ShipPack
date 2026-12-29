package data.scripts.weapons.units;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import data.hullmods.module.Moci_ShieldModuleController;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;
import xi.arsenal.AdaptiveShieldGuard;

/**
 * 海牛 HWS 左手盾牌上两门光束加农炮的主动使用（用户 2026-12-05 定：单独武器组“双联MEGA粒子炮”）。
 *
 * <ul>
 *   <li>武器组里的“双联MEGA粒子炮”是隐藏槽 ARM_L_MAIN 上的占位武器，本身永不开火；HWS 变体里已编好这一组。</li>
 *   <li>玩家选中这一组：手动。左臂把盾举起来，炮口跟着鼠标；按住开火键，盾上两门原生炮一起开火。</li>
 *   <li>没选中但这一组开着自动开火，或由 AI 驾驶：目标进入射程且在左臂转动范围内就自动举盾对准开火。</li>
 * </ul>
 *
 * <p>两门炮只由本类控制：每帧禁火，只有本类决定开火时才放行（已开始的一轮照射让它打完），
 * 盾牌模块自己的武器 AI 不再随盾牌朝向乱开，不会和这一组抢炮。
 * 伤害全部来自盾牌模块上原有的两门原生炮，本类只转左臂 / 盾牌朝向并放行开火。
 * 左臂姿态在左臂自己的 advanceAfter 最后一步写入（{@link #applyArm}），盖过自适应护盾的防御朝向。</p>
 */
public final class Moci_HiNuShieldCannon implements AutoCloseable, Moci_CombatSink {
    public static final String KEY = "moci.hinu.shieldCannon";
    public static final String HULL = "Moci_RX_93_v2_HWS", LINK_ID = "Moci_RX_93_v2_shield_cannon_link", LINK_SLOT = "ARM_L_MAIN",
            SHIELD_HULL = "Moci_RX_93_v2_shield_hws", CANNON_ID = "Moci_RX_93_v2_shield_cannon";
    /** 举盾转速（度/秒）、判定已对准的角度误差（盾炮射界 5°，取一半）、AI 重新选目标的间隔。 */
    private static final float TURN_SPEED = 300f, AIM_TOLERANCE = 2.5f, RETARGET_SECONDS = .25f, AI_MAX_FLUX = .8f;

    private final ShipAPI ship;
    private final CombatEngineAPI engine;
    private final WeaponAPI link;
    private boolean installed, closed, fireHeld, owning, aimed;
    private ShipAPI shield, aiTarget;
    private final List<WeaponAPI> cannons = new ArrayList<>();
    private float local, appliedLocal, retarget;
    private String reason = "待命";

    private Moci_HiNuShieldCannon(ShipAPI ship, CombatEngineAPI engine, WeaponAPI link) {
        this.ship = ship; this.engine = engine; this.link = link;
    }

    /** 占位武器的每帧回调调用：只登记，安装（补武器组）放到下一次总线更新。 */
    public static Moci_HiNuShieldCannon ensure(WeaponAPI link) {
        ShipAPI ship = link == null ? null : link.getShip();
        if (ship == null || Global.getCurrentState() != GameState.COMBAT || ship.getHullSpec() == null || !HULL.equals(ship.getHullSpec().getHullId())) return null;
        if (link.getSlot() == null || !LINK_SLOT.equals(link.getSlot().getId())) return null;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isCombatOver() || !ship.isAlive() || ship.isHulk()) return null;
        Object existing = ship.getCustomData().get(KEY);
        if (existing instanceof Moci_HiNuShieldCannon own) return own.closed ? null : own;
        Moci_HiNuShieldCannon created = new Moci_HiNuShieldCannon(ship, engine, link);
        ship.setCustomData(KEY, created);
        Moci_CombatBus.register(created);
        return created;
    }

    public static Moci_HiNuShieldCannon instance(ShipAPI ship) {
        Object value = ship == null ? null : ship.getCustomData().get(KEY);
        return value instanceof Moci_HiNuShieldCannon own && own.installed && !own.closed ? own : null;
    }

    /** 瞄准和回正期间，自动防御都必须把左臂留给盾炮。 */
    public static boolean ownsArm(ShipAPI ship) {
        Moci_HiNuShieldCannon own = instance(ship);
        return own != null && own.owning && own.attached(own.shield);
    }

    /** 左臂 advanceAfter 的最后一步（AdaptiveShieldArmEffects 调用）：瞄准期间由本类写左臂与盾牌朝向。 */
    public static void applyArm(WeaponAPI arm) {
        if (arm == null || arm.getSlot() == null || !"ARM_L".equals(arm.getSlot().getId())) return;
        Moci_HiNuShieldCannon own = instance(arm.getShip());
        if (own == null || !own.owning) return;
        // 总线算出目标角度后，受击可能在本次武器回调前解除挂载。
        if (own.shield == null || !own.engine.isEntityInPlay(own.shield)
                || !AdaptiveShieldGuard.writeJointPose(own.ship, arm, own.shield, own.local)) {
            own.loseShield();
            return;
        }
        own.appliedLocal = own.local;
    }

    // ---------------------------------------------------------------- 总线
    @Override public void advance(float amount, List<InputEventAPI> events) {
        if (closed) return;
        if (Global.getCombatEngine() != engine || engine.isCombatOver() || !ship.isAlive() || ship.isHulk() || !engine.isEntityInPlay(ship)) { close(); return; }
        installed = true;
        if (engine.isPaused()) return;
        float time = ship.getMutableStats().getTimeMult().getModifiedValue();
        if (!Float.isFinite(time) || time < 0) throw new IllegalStateException("Invalid HWS shield cannon local time");
        tick(amount * time);
    }

    @Override public void processInput(float amount, List<InputEventAPI> events) {
        if (closed || !installed || events == null) return;
        if (!playerOwned() || !linkSelected()) { fireHeld = false; return; }
        for (InputEventAPI event : events) {
            if (event == null || event.isRepeat()) continue;
            if (event.isControlDownEvent("SHIP_FIRE")) fireHeld = true;
            else if (event.isControlUpEvent("SHIP_FIRE")) fireHeld = false;
        }
        if (!org.lwjgl.opengl.Display.isActive()) fireHeld = false;
    }

    private void tick(float dt) {
        findShield();
        WeaponAPI arm = Moci_MsRifleProfile.slot(ship, "ARM_L");
        if (shield == null || arm == null || cannons.isEmpty()) { release(dt, arm, "盾牌模块已失去"); gate(false); return; }
        boolean player = playerOwned(), selected = player && linkSelected();
        WeaponGroupAPI group = ship.getWeaponGroupFor(link);
        // 和原生武器组一致：被玩家选中的组由玩家手动操作，自动开火只对没选中的组生效。
        boolean manual = selected, auto = !manual && (!player || group != null && group.isAutofiring());
        String block = blocked();
        Vector2f aimPoint = null;
        boolean wantFire = false;
        if (block.isEmpty()) {
            if (manual) { aimPoint = ship.getMouseTarget(); wantFire = fireHeld; reason = fireHeld ? "开火" : "举盾瞄准 · 按住开火"; }
            else if (auto) {
                retarget -= dt;
                if (retarget <= 0 || aiTarget != null && !valid(aiTarget)) { retarget = RETARGET_SECONDS; aiTarget = pickTarget(arm); }
                if (aiTarget != null && cannonsReady() && ship.getFluxLevel() < AI_MAX_FLUX) { aimPoint = aiTarget.getLocation(); wantFire = true; reason = "自动瞄准开火"; }
                else reason = "自动：等待目标进入射程";
            } else reason = "待命";
        } else reason = block;

        if (aimPoint == null) {
            release(dt, arm, reason);
            gate(false);
            hud(selected);
            return;
        }
        float half = arm.getSlot().getArc() * .5f, center = arm.getSlot().getAngle();
        float wanted = shortest(angle(arm.getLocation(), aimPoint) - ship.getFacing());
        float offset = shortest(wanted - center), clamped = center + Math.max(-half, Math.min(half, offset));
        if (!owning) { local = shortest(arm.getCurrAngle() - ship.getFacing()); owning = true; }
        local = approach(local, clamped, TURN_SPEED * dt);
        aimed = Math.abs(shortest(local - wanted)) <= AIM_TOLERANCE;
        gate(wantFire && aimed);
        hud(selected);
    }

    /** 两门炮的唯一放行点：要开火就强制开火；否则禁火，但已开始的一轮（蓄能 / 照射中）让它打完。 */
    private void gate(boolean fire) {
        for (WeaponAPI cannon : cannons) {
            if (fire) cannon.setForceFireOneFrame(true);
            else if (!cannon.isInBurst() && !(cannon.isFiring() && cannon.getChargeLevel() > 0)) cannon.setForceNoFireOneFrame(true);
        }
    }

    /** 不再瞄准：左臂匀速转回正前方后交还给原有的左臂回调 / 自适应护盾。 */
    private void release(float dt, WeaponAPI arm, String why) {
        aimed = false; reason = why;
        if (!owning) return;
        if (arm == null || shield == null) { owning = false; return; }
        local = approach(local, 0, TURN_SPEED * dt);
        if (Math.abs(local) < .5f) owning = false;
    }

    private String blocked() {
        if (ship.controlsLocked()) return "机体控制已锁定";
        if (ship.isPhased()) return "相位中";
        if (ship.getFluxTracker().isOverloadedOrVenting()) return "过载或排幅中";
        if (ship.isHoldFire() || ship.isHoldFireOneFrame()) return "停火中";
        if (Boolean.TRUE.equals(ship.getCustomData().get("xi.arsenal.pose.blockShield"))) return "其他动作正在占用左臂";
        if (playerOwned() && (engine.isUIShowingDialog() || engine.getCombatUI() != null && engine.getCombatUI().isShowingCommandUI())) return "界面正在占用输入";
        return "";
    }

    private boolean attached(ShipAPI module) {
        return Moci_ShieldModuleController.isAttached(ship, module, "SHIELD_L") && engine.isEntityInPlay(module);
    }

    private void loseShield() {
        shield = null;
        cannons.clear();
        owning = aimed = false;
        aiTarget = null;
        retarget = 0;
        reason = "盾牌模块已失去";
    }

    private void findShield() {
        if (attached(shield)) return;
        if (shield != null) loseShield();
        for (ShipAPI module : ship.getChildModulesCopy()) {
            if (!attached(module) || module.getHullSpec() == null || !SHIELD_HULL.equals(module.getHullSpec().getHullId())) continue;
            shield = module;
            for (WeaponAPI weapon : module.getAllWeapons()) if (CANNON_ID.equals(weapon.getId())) cannons.add(weapon);
            return;
        }
    }

    private boolean cannonsReady() {
        for (WeaponAPI cannon : cannons) if (!cannon.isDisabled() && !cannon.isForceDisabled() && (cannon.getCooldownRemaining() <= 0 || cannon.isFiring())) return true;
        return false;
    }

    private float range() {
        float range = 0;
        for (WeaponAPI cannon : cannons) range = Math.max(range, cannon.getRange());
        return range;
    }

    /** 优先当前锁定目标，其次最近的敌舰；都要在射程内、且方向在左臂转动范围内。 */
    private ShipAPI pickTarget(WeaponAPI arm) {
        float range = range(), half = arm.getSlot().getArc() * .5f, center = arm.getSlot().getAngle();
        ShipAPI locked = ship.getShipTarget();
        if (locked != null && valid(locked) && reachable(arm, locked, range, center, half)) return locked;
        ShipAPI best = null;
        float bestDistance = Float.MAX_VALUE;
        for (ShipAPI other : engine.getShips()) {
            if (!valid(other)) continue;
            float dx = other.getLocation().x - ship.getLocation().x, dy = other.getLocation().y - ship.getLocation().y, d = dx * dx + dy * dy;
            if (d < bestDistance && reachable(arm, other, range, center, half)) { bestDistance = d; best = other; }
        }
        return best;
    }

    private boolean valid(ShipAPI other) {
        return other != null && other.isAlive() && !other.isHulk() && !other.isFighter() && !other.isPhased()
                && other.getOwner() != ship.getOwner() && other.getOwner() != 100 && engine.isEntityInPlay(other);
    }

    private boolean reachable(WeaponAPI arm, ShipAPI other, float range, float center, float half) {
        float dx = other.getLocation().x - arm.getLocation().x, dy = other.getLocation().y - arm.getLocation().y;
        float reach = range + other.getCollisionRadius() * .5f;
        if (dx * dx + dy * dy > reach * reach) return false;
        float relative = shortest(angle(arm.getLocation(), other.getLocation()) - ship.getFacing() - center);
        return Math.abs(relative) <= half;
    }

    private boolean linkSelected() {
        WeaponGroupAPI selected = ship.getSelectedGroupAPI();
        return selected != null && selected.getWeaponsCopy().contains(link);
    }
    private boolean playerOwned() { return engine.getPlayerShip() == ship && ship.getShipAI() == null; }

    private void hud(boolean selected) {
        if (!selected || engine.getPlayerShip() != ship) return;
        engine.maintainStatusForPlayerShip(KEY, "graphics/icons/hullsys/high_energy_focus.png", "双联MEGA粒子炮",
                owning && aimed ? "已对准 · " + reason : reason, false);
    }

    private static float angle(Vector2f from, Vector2f to) { return (float) Math.toDegrees(Math.atan2(to.y - from.y, to.x - from.x)); }
    private static float shortest(float degrees) { float v = ((degrees % 360) + 360) % 360; return v > 180 ? v - 360 : v; }
    private static float approach(float current, float target, float step) {
        float delta = shortest(target - current);
        return Math.abs(delta) <= step ? target : current + Math.copySign(step, delta);
    }

    public Map<String, Object> status() {
        // 每帧先在武器回调写关节，再由总线算下一步。回正时这两个角度会相差一帧。
        return Map.of("installed", installed, "owning", owning, "aimed", aimed, "local", local, "fireHeld", fireHeld,
                "appliedLocal", appliedLocal, "cannons", cannons.size(), "reason", reason);
    }

    @Override public void close() {
        if (closed) return;
        closed = true; owning = false; fireHeld = false;
        Moci_CombatBus.unregister(this);
        if (ship.getCustomData().get(KEY) == this) ship.removeCustomData(KEY);
    }
}
