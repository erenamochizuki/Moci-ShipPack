package data.scripts.weapons.mech;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.MissileRenderDataAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.WeaponGroupAPI;
import data.hullmods.module.Moci_ShieldModuleController;
import data.scripts.util.Moci_ColorData;
import data.scripts.weapons.units.Moci_HiNuShieldCannon;
import org.lwjgl.util.vector.Vector2f;
import xi.arsenal.ShieldGuardManager;

import java.util.List;

/**
 * 实体盾臂的原生动作入口。这里处理手操、挥刀、外观和近敌时的预备姿态。
 * 自适应拦截仍在 advanceAfter 阶段写关节，两个阶段共用同一场战斗的威胁管理器。
 */
public class Moci_MechProjDecoWeaponEffect_shield_arm implements EveryFrameWeaponEffectPlugin {
    private static final float TURN_SPEED = 35f;
    private static final float GUARD_OFFSET = -50f;

    // 各型的优先级沿用原武器声明。Z 高达的 FOLLOW 与盾面也必须跟随当前动作。
    protected enum Control { STANDARD, KEEP_DEFENSE, FOLLOW_ONLY, ZETA }
    private final Control control;
    protected ShipAPI ship, shield;
    protected WeaponAPI source, sourceFollow, coverWeapon;
    private boolean init;
    private String shieldId;
    private int shieldFrame;

    public Moci_MechProjDecoWeaponEffect_shield_arm() {
        this(Control.STANDARD);
    }

    protected Moci_MechProjDecoWeaponEffect_shield_arm(Control control) {
        this.control = control;
    }

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null) return;
        if (engine.isPaused()) {
            hideWeapon(sourceFollow);
            return;
        }
        if (!init && !bind(weapon)) return;
        if (!prepareArm(weapon)) return;
        if ("ARM_L".equals(weapon.getSlot().getId()) && Moci_HiNuShieldCannon.ownsArm(ship)) {
            hideWeapon(sourceFollow);
            return;
        }

        if (control == Control.FOLLOW_ONLY) followSource();
        if (control != Control.KEEP_DEFENSE && Moci_MechDecoWeaponMutexControl.isBladeSwingActive(weapon)) {
            if (source != null) {
                Moci_MechDecoWeaponMutexControl.syncAngleOnly(weapon, source);
                followSource();
                if (control == Control.ZETA) faceShield(source.getCurrAngle());
            }
            return;
        }

        if (control == Control.STANDARD || control == Control.ZETA) {
            WeaponAPI manual = manualWeapon();
            if (manual != null) {
                float angle = manual.getCurrAngle();
                weapon.setCurrAngle(angle);
                if (source != null && source != manual) source.setCurrAngle(angle);
                if (sourceFollow != null && sourceFollow != manual) sourceFollow.setCurrAngle(angle);
                if (control == Control.ZETA || sourceFollow != manual) hideWeapon(sourceFollow);
                faceShield(angle);
                return;
            }
        }

        if (control != Control.FOLLOW_ONLY) followSource();
        if (canGuard() && ShieldGuardManager.hasNearbyThreat(engine, ship)) {
            float offset = normalize(weapon.getCurrAngle() - ship.getFacing());
            if (offset < GUARD_OFFSET) offset = Math.min(offset + TURN_SPEED * amount, GUARD_OFFSET);
            else if (offset > GUARD_OFFSET) offset = Math.max(offset - TURN_SPEED * amount, GUARD_OFFSET);
            float angle = ship.getFacing() + offset;
            weapon.setCurrAngle(angle);
            if (source != null) source.setCurrAngle(angle);
            if (control == Control.ZETA && sourceFollow != null) {
                sourceFollow.setCurrAngle(angle);
                hideWeapon(sourceFollow);
            }
        } else if (source != null) {
            float facing = ship.getFacing();
            weapon.setCurrAngle(facing + normalize(source.getCurrAngle() - facing));
        }
        if (source != null) faceShield(source.getCurrAngle());
        else if (control == Control.ZETA) faceShield(weapon.getCurrAngle());
    }

    private boolean bind(WeaponAPI weapon) {
        ship = weapon.getShip();
        if (ship == null || weapon.getSlot() == null) return false;
        String slot = weapon.getSlot().getId();
        if (slot == null) return false;
        shieldId = "SHIELD_" + slot.substring(slot.lastIndexOf('_') + 1);
        for (ShipAPI part : ship.getChildModulesCopy()) {
            if (part.getStationSlot() != null && shieldId.equals(part.getStationSlot().getId())) {
                shield = part;
                shieldFrame = "Moci_RX_93_v2_shield_hws".equals(part.getHullSpec().getHullId()) ? 2 : 1;
                break;
            }
        }
        String sourceId = slot + "_SOURCE", followId = slot + "_FOLLOW", coverId = shieldId + "_COVER";
        List<WeaponAPI> weapons = ship.getAllWeapons();
        for (WeaponAPI w : weapons) {
            if (w.getSlot() == null) continue;
            String id = w.getSlot().getId();
            if (sourceId.equals(id)) source = w;
            if (followId.equals(id)) sourceFollow = w;
            if (coverId.equals(id)) coverWeapon = w;
        }
        if (sourceFollow != null && (source != null || control == Control.ZETA)) {
            syncMuzzle(weapon, sourceFollow);
            hideWeapon(sourceFollow);
        }
        onBound(weapons);
        init = true;
        return true;
    }

    protected void onBound(List<WeaponAPI> weapons) {}

    /** 特殊机体在此处理盖板、变形等先于常规动作的逻辑。 */
    protected boolean prepareArm(WeaponAPI weapon) {
        var animation = weapon.getAnimation();
        if (animation != null) {
            int frame = shieldAlive() ? shieldFrame : 0;
            if (control == Control.STANDARD) frame = Math.max(0, Math.min(frame, animation.getNumFrames() - 1));
            animation.setFrame(frame);
        }
        return true;
    }

    protected WeaponAPI manualWeapon() {
        WeaponGroupAPI group = ship.getSelectedGroupAPI();
        if (group == null || (source == null && sourceFollow == null)) return null;
        WeaponAPI active = group.getActiveWeapon();
        if (active == sourceFollow || active == source) return active;
        List<WeaponAPI> members = group.getWeaponsCopy();
        if (sourceFollow != null && members.contains(sourceFollow)) return sourceFollow;
        return source != null && members.contains(source) ? source : null;
    }

    private boolean canGuard() {
        if (control == Control.FOLLOW_ONLY) return false;
        if (control != Control.KEEP_DEFENSE && ship.getShield() != null && ship.getShield().isOn()) return false;
        if (source != null && source.isFiring()) return false;
        if (control == Control.ZETA && sourceFollow != null && sourceFollow.isFiring()) return false;
        return shieldAlive();
    }

    protected boolean shieldAlive() {
        return Moci_ShieldModuleController.isAttached(ship, shield, shieldId);
    }

    protected final void faceShield(float angle) {
        if (shieldAlive()) shield.setFacing(angle);
    }

    private void followSource() {
        if (source == null || sourceFollow == null) return;
        sourceFollow.setCurrAngle(source.getCurrAngle());
        hideWeapon(sourceFollow);
    }

    protected static void syncMuzzle(WeaponAPI arm, WeaponAPI sync) {
        Vector2f diff = Vector2f.sub(arm.getSlot().getLocation(), sync.getSlot().getLocation(), new Vector2f());
        List<Vector2f> offsets = arm.getSpec() == null ? null : arm.getSpec().getTurretFireOffsets();
        syncFirePoint(sync, diff, offsets == null || offsets.isEmpty() ? null : offsets.get(0));
    }

    /** 保留旧版对外入口。克隆开火点时不要写入共享武器定义。 */
    public static void syncFirePoint(WeaponAPI sync, Vector2f diff, Vector2f override) {
        Moci_MechProjDecoWeaponEffect.syncFirePoint(sync, diff, override);
        hideMissiles(sync);
    }

    protected static void hideWeapon(WeaponAPI weapon) {
        if (weapon == null) return;
        var sprite = weapon.getSprite();
        if (sprite != null) sprite.setColor(Moci_ColorData.NONE);
        sprite = weapon.getBarrelSpriteAPI();
        if (sprite != null) sprite.setColor(Moci_ColorData.NONE);
        sprite = weapon.getUnderSpriteAPI();
        if (sprite != null) sprite.setColor(Moci_ColorData.NONE);
        sprite = weapon.getGlowSpriteAPI();
        if (sprite != null) sprite.setColor(Moci_ColorData.NONE);
        hideMissiles(weapon);
    }

    private static void hideMissiles(WeaponAPI weapon) {
        List<MissileRenderDataAPI> missiles = weapon.getMissileRenderData();
        if (missiles == null) return;
        for (MissileRenderDataAPI missile : missiles) {
            var sprite = missile.getSprite();
            sprite.setWidth(0);
            sprite.setHeight(0);
        }
    }

    private static float normalize(float angle) {
        angle %= 360f;
        if (angle > 180f) angle -= 360f;
        if (angle < -180f) angle += 360f;
        return angle;
    }
}
