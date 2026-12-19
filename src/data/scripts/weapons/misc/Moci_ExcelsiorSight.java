package data.scripts.weapons.misc;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.WeaponAPI;

/** Kept separate: the engine also invokes OnFireEffectPlugin on a weapon's every-frame effect. */
public final class Moci_ExcelsiorSight implements EveryFrameWeaponEffectPlugin {
    private int lastTier = -1;

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (weapon == null || weapon.getShip() == null || weapon.getSlot() == null
                || !weapon.getSlot().isBuiltIn() || engine == null || engine.isPaused()) return;
        int level = Moci_FluxShuntOnFireEffect.tier(weapon.getShip().getCurrFlux());
        if (level == lastTier) return;
        // Match the lead indicator and autofire range to the slug currently available.
        weapon.ensureClonedSpec();
        boolean rotary = Moci_FluxShuntOnFireEffect.ROTARY.equals(weapon.getId());
        weapon.getSpec().setMaxRange((rotary ? 530f : 600f) + level * 25f);
        weapon.getSpec().setProjectileSpeed(rotary ? 1250f + 95f * level : 1000f + 120f * level);
        lastTier = level;
    }
}
