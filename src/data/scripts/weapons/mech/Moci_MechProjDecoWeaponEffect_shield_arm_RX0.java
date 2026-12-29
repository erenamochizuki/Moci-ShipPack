package data.scripts.weapons.mech;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.subsystems.Moci_NTDSubsystem;
import java.util.List;
import org.magiclib.subsystems.MagicSubsystemsManager;

/** RX-0 的盖板第 0 至 6 帧跟随 NTD 展开和收回，第 7 帧表示盾牌损毁。 */
public class Moci_MechProjDecoWeaponEffect_shield_arm_RX0 extends Moci_MechProjDecoWeaponEffect_shield_arm {
    private Moci_NTDSubsystem ntdSubsystem;

    @Override
    protected void onBound(List<WeaponAPI> weapons) {
        var subsystems = MagicSubsystemsManager.getSubsystemsForShipCopy(ship);
        if (subsystems != null) {
            for (var subsystem : subsystems) {
                if (subsystem instanceof Moci_NTDSubsystem ntd) {
                    ntdSubsystem = ntd;
                    break;
                }
            }
        }
        Global.getLogger(Moci_MechProjDecoWeaponEffect_shield_arm_RX0.class).info(ntdSubsystem == null
                ? "护盾臂控制器(RX0)：未找到NTD子系统" : "护盾臂控制器(RX0)：成功找到NTD子系统");
    }

    @Override
    protected boolean prepareArm(WeaponAPI weapon) {
        if (coverWeapon != null) {
            coverWeapon.setCurrAngle(weapon.getCurrAngle());
            if (coverWeapon.getAnimation() != null) coverWeapon.getAnimation().setFrame(coverFrame());
        }
        return true;
    }

    private int coverFrame() {
        if (shield == null || shield.isHulk() || !shield.isAlive()) return 7;
        if (ntdSubsystem == null) return 0;
        float level = ntdSubsystem.getCurrentEffectLevel();
        var state = ntdSubsystem.getCurrentState();
        if (state == Moci_NTDSubsystem.State.ACTIVE) return 6;
        if (state == Moci_NTDSubsystem.State.IN) return Math.max(0, Math.round(Math.min(level / .8f, 1f) * 6));
        if (state == Moci_NTDSubsystem.State.OUT) return Math.min(6, Math.round(Math.max((level - .2f) / .8f, 0f) * 6));
        return 0;
    }
}
