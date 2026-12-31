package xi.arsenal;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPluginWithAdvanceAfter;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_noHide;

/** Original noHide is inherited once; only own-variant arm angle gets an overlay. */
public final class FullSalvoArmEffect extends Moci_MechProjDecoWeaponEffect_noHide
        implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
    @Override protected void applySourceRecoil() {
        // 柯西的握把和枪口一起跟随右臂。通用复位会把托枪位移从枪管上抹掉。
        if (source != null && BeamRiflePalette.XI_WEAPON.equals(source.getId())) return;
        super.applySourceRecoil();
    }

    @Override public void advanceAfter(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || engine.isPaused()) return;
        FullSalvoPose.applyWeaponPose(weapon);
        RifleFiringPose.apply(weapon);
        AdaptiveShieldGuard.applyAfter(weapon);
        RifleBracedPose.apply(weapon);
        BeamRifleModes.afterWeapon(weapon);
        ChestCannonBrace.apply(weapon);
        XiSaber.applyArm(weapon);
    }
}
