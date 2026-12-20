package data.scripts.weapons.misc;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import data.subsystems.excelsior.Moci_ExcelsiorMomentum;

/** Kept separate: the engine also invokes OnFireEffectPlugin on a weapon's every-frame effect. */
public final class Moci_ExcelsiorSight implements EveryFrameWeaponEffectPlugin {
    private int lastTier = -1;

    /** Only update the two tooltip strings at load, never the shared firing stats. */
    public static void loadTooltips() {
        for (String id : new String[]{Moci_FluxShuntOnFireEffect.RAIL, Moci_FluxShuntOnFireEffect.ROTARY}) {
            var trigger = (ProjectileWeaponSpecAPI) Global.getSettings().getWeaponSpec(id);
            boolean rotary = Moci_FluxShuntOnFireEffect.ROTARY.equals(id);
            float low = Float.MAX_VALUE, high = 0f;
            float minDamage = Float.MAX_VALUE, maxDamage = 0f;
            float minRange = Float.MAX_VALUE, maxRange = 0f;
            for (var band : Moci_ExcelsiorBand.values()) {
                var spec = band.spec(rotary);
                float cost = spec.getEnergyPerShot();
                if (!Float.isFinite(cost) || cost < 0f)
                    throw new IllegalArgumentException("Invalid energy/shot: " + band.weaponId(rotary));
                low = Math.min(low, cost);
                high = Math.max(high, cost);
                float damage = spec.getDerivedStats().getDamagePerShot();
                minDamage = Math.min(minDamage, damage);
                maxDamage = Math.max(maxDamage, damage);
                minRange = Math.min(minRange, spec.getMaxRange());
                maxRange = Math.max(maxRange, spec.getMaxRange());
            }
            trigger.setCustomPrimaryHL(span(minDamage, maxDamage) + " | " + span(low, high)
                    + " | " + span(minRange, maxRange));
        }
    }

    private static String span(float low, float high) {
        return low == high ? number(low) : number(low) + " 至 " + number(high);
    }

    private static String number(float value) {
        return value == (int) value ? Integer.toString((int) value) : Float.toString(value);
    }

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (weapon == null || weapon.getShip() == null || weapon.getSlot() == null
                || !weapon.getSlot().isBuiltIn() || engine == null || engine.isPaused()) return;
        int paid = Moci_FluxShuntOnFireEffect.tier(weapon.getShip().getCurrFlux());
        int level = Moci_ExcelsiorMomentum.firingTier(weapon.getShip(), paid);
        if (level == lastTier) return;
        // Match the lead indicator and autofire range to the slug currently available.
        weapon.ensureClonedSpec();
        boolean rotary = Moci_FluxShuntOnFireEffect.ROTARY.equals(weapon.getId());
        var round = Moci_ExcelsiorBand.at(level).spec(rotary);
        weapon.getSpec().setMaxRange(round.getMaxRange());
        weapon.getSpec().setProjectileSpeed(round.getProjectileSpeed(null, null));
        lastTier = level;
    }
}
