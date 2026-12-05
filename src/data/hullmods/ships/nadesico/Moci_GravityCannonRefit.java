package data.hullmods.ships.nadesico;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.loading.specs.BaseWeaponSpec;
import com.fs.starfarer.loading.specs.HullVariantSpec;

/**
 * 抚子(B)舰首重力波炮的切换：一个内置的控制器船插（Moci_GravityCannonMount）
 * 加一个可装可拆的改装船插（Moci_GravityStreamRefit），两者共用本类。
 * 没装改装船插时为默认的重力冲击，装上后换成引力奔流。
 */
public class Moci_GravityCannonRefit extends BaseHullMod {
    private static final String MOUNT = "Moci_GravityCannonMount";
    private static final String REFIT = "Moci_GravityStreamRefit";
    private static final String SLOT = "MAIN_01";
    private static final String DEFAULT_CANNON = "Moci_GravityBlast";
    private static final String STREAM = "Moci_GravityStream";
    // 旧版默认炮。仍可能出现在别处复制来的配装里，同样允许被替换
    private static final String LEGACY = "Moci_GravityWaveCannon";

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
        String desired = variant.hasHullMod(REFIT) ? STREAM : DEFAULT_CANNON;
        String current = variant.getWeaponId(SLOT);
        if (desired.equals(current)) return;
        if (!(DEFAULT_CANNON.equals(current) || STREAM.equals(current) || LEGACY.equals(current))) return;

        // 0.98a's public two-argument overload skips built-ins. This overload writes only
        // this variant's slot entry, preserving the hull specification and the player's groups.
        BaseWeaponSpec spec = (BaseWeaponSpec) Global.getSettings().getWeaponSpec(desired);
        ((HullVariantSpec) variant).addWeapon(SLOT, spec, true);
    }
}
