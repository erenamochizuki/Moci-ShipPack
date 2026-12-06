package data.scripts.weapons.units;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.WeaponAPI;

/**
 * 海牛 HWS “双联MEGA粒子炮”武器组的占位武器：自己永远不开火，只负责登记 {@link Moci_HiNuShieldCannon}。
 * 标题画面假槽位（ship 为空）时直接不工作。
 */
public final class Moci_HiNuShieldCannonLink implements EveryFrameWeaponEffectPlugin {
    @Override public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null || weapon.getShip() == null) return;
        weapon.setForceNoFireOneFrame(true);
        if (!engine.isPaused()) Moci_HiNuShieldCannon.ensure(weapon);
    }
}
