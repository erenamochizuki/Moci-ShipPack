package data.hullmods.ships.nadesico;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.loading.specs.BaseWeaponSpec;
import com.fs.starfarer.loading.specs.HullVariantSpec;

/** A removable refit option and a built-in controller that also runs when the option is removed. */
public class Moci_GravityBlastRefit extends BaseHullMod {
    private static final String MOUNT = "Moci_GravityBlastMount";
    private static final String REFIT = "Moci_GravityBlastRefit";
    private static final String SLOT = "MAIN_01";
    private static final String ORIGINAL = "Moci_GravityWaveCannon";
    private static final String GRAVITY_BLAST = "Moci_GravityBlast";

    @Override
    public boolean showInRefitScreenModPickerFor(ShipAPI ship) {
        return isApplicableToShip(ship);
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return ship != null && ship.getHullSpec().isBuiltInMod(MOUNT);
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        ShipVariantAPI variant = stats.getVariant();
        if (!MOUNT.equals(id) || variant == null || !variant.getHullSpec().isBuiltInMod(MOUNT)) return;
        String desired = variant.hasHullMod(REFIT) ? GRAVITY_BLAST : ORIGINAL;
        String current = variant.getWeaponId(SLOT);
        if (desired.equals(current) || !(ORIGINAL.equals(current) || GRAVITY_BLAST.equals(current))) return;

        // 0.98a's public two-argument overload skips built-ins. This overload writes only
        // this variant's slot entry, preserving the hull specification and the player's groups.
        BaseWeaponSpec spec = (BaseWeaponSpec) Global.getSettings().getWeaponSpec(desired);
        ((HullVariantSpec) variant).addWeapon(SLOT, spec, true);
    }
}
