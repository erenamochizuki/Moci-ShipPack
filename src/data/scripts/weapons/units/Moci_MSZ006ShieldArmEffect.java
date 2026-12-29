package data.scripts.weapons.units;

import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.WeaponGroupAPI;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm;
import data.scripts.weapons.mech.Moci_MechTransformController;
import java.util.List;
import xi.arsenal.ZetaWristMount;

/** Z 高达保留变形收臂、腕部发射器和同组武器开火互斥，普通持盾交给统一控制器。 */
public class Moci_MSZ006ShieldArmEffect extends Moci_MechProjDecoWeaponEffect_shield_arm {
    private WeaponAPI wrist;

    public Moci_MSZ006ShieldArmEffect() {
        super(Control.ZETA);
    }

    @Override
    protected void onBound(List<WeaponAPI> weapons) {
        for (WeaponAPI w : weapons) {
            if (w.getSlot() != null && ZetaWristMount.LEFT_SLOT.equals(w.getSlot().getId())
                    && ZetaWristMount.WEAPON_ID.equals(w.getId())) wrist = w;
        }
    }

    @Override
    protected boolean prepareArm(WeaponAPI weapon) {
        if (!ship.isAlive() || ship.isHulk()) return false;
        var data = ship.getCustomData();
        Object state = data.get(Moci_MechTransformController.CUSTOM_TRANSFORM_STATE);
        if (!Boolean.TRUE.equals(data.get(Moci_MechTransformController.CUSTOM_PARTS_HIDDEN))
                && !Boolean.TRUE.equals(data.get(Moci_MechTransformController.CUSTOM_TRANSFORMED))
                && (state == null || "NORMAL".equals(String.valueOf(state)))) return true;
        float facing = ship.getFacing();
        weapon.setCurrAngle(facing);
        if (source != null) source.setCurrAngle(facing);
        if (sourceFollow != null) {
            sourceFollow.setCurrAngle(facing);
            hideWeapon(sourceFollow);
        }
        faceShield(facing);
        return false;
    }

    @Override
    protected boolean shieldAlive() {
        return super.shieldAlive() && !shield.isHulk() && shield.getHitpoints() > 0f;
    }

    @Override
    protected WeaponAPI manualWeapon() {
        WeaponGroupAPI group = ship.getSelectedGroupAPI();
        List<WeaponAPI> members = group == null ? List.of() : group.getWeaponsCopy();
        if (group != null && sourceFollow != null) {
            boolean main = source != null && members.contains(source);
            boolean follow = members.contains(sourceFollow);
            if (follow && source != null && (!main || source.getCooldownRemaining() > 0f)) {
                source.setForceNoFireOneFrame(true);
            } else {
                sourceFollow.setForceNoFireOneFrame(true);
            }
        }
        if (ZetaWristMount.aimsArm(wrist)) return wrist;
        if (group == null || members.isEmpty()) return null;
        WeaponAPI active;
        try {
            active = group.getActiveWeapon();
        } catch (IndexOutOfBoundsException staleSelection) {
            // 变形重排武器组的这一帧，仍按选中组里的实际成员判断手操。
            active = null;
        }
        if (active == sourceFollow || (sourceFollow != null && members.contains(sourceFollow))) return sourceFollow;
        return source != null && (active == source || members.contains(source)) ? source : null;
    }
}
