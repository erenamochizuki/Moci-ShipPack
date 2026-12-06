package data.scripts.weapons.units;

import xi.arsenal.*;

import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_noHide;

/**
 * 普通海牛右臂：原 Moci 右臂回调每帧照常跑一次（跟随步枪、后坐），
 * 之后在 advanceAfter 套上托枪 / 处决甩枪姿态。没有姿态时两个 apply 都不做任何事。
 */
public final class Moci_HiNuRifleArmEffect extends Moci_MechProjDecoWeaponEffect_noHide implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
    @Override protected boolean shouldApplyRecoil(WeaponAPI weapon) {
        RifleBracedPose pose = RifleBracedPose.instance(weapon.getShip());
        return (pose == null || pose.weight() == 0) && super.shouldApplyRecoil(weapon);
    }

    @Override public void advanceAfter(float amount, CombatEngineAPI engine, WeaponAPI arm) {
        if (engine == null || engine.isPaused() || arm == null || arm.getShip() == null) return;
        if (Moci_MsRifleModes.instance(arm.getShip()) == null) return;
        WeaponAPI source = Moci_MsRifleProfile.slot(arm.getShip(), Moci_MsRifleProfile.SOURCE_SLOT);
        if (source != null) arm.setCurrAngle(source.getCurrAngle());
        RifleFiringPose.apply(arm);
        RifleBracedPose.apply(arm);
    }
}
