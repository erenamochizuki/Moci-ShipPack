package data.scripts.weapons.units;

import data.scripts.weapons.animation.Moci_RifleFireRing;
import xi.arsenal.*;

import com.fs.starfarer.api.combat.*;

/**
 * 海牛 / 夜莺隐藏蓄力光束的每帧回调：放行 / 禁火、枪口对齐、开火环。
 * AshLib 等在标题画面用假槽位构造武器时 ship 为空，直接不工作（规范：init 不能对非专用槽位抛异常）。
 */
public final class Moci_MsRifleBeamWeapon implements EveryFrameWeaponEffectPluginWithAdvanceAfter {
    private final Moci_RifleFireRing.BeamEdge fireRing = new Moci_RifleFireRing.BeamEdge();

    @Override public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null || weapon.getShip() == null || engine.isPaused()) return;
        Moci_MsRifleModes.ensure(weapon.getShip());
        Moci_MsRifleModes.beforeWeapon(weapon);
        fireRing.advance(engine, weapon, 1.35f, Moci_MsRifleModes.firingScale(weapon));
    }

    @Override public void advanceAfter(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null || weapon.getShip() == null || engine.isPaused()) return;
        Moci_MsRifleModes.afterWeapon(weapon);
    }
}
