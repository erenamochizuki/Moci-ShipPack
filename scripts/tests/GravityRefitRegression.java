package data.hullmods.ships.nadesico;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.loading.WeaponGroupSpec;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.loading.specs.BaseWeaponSpec;
import com.fs.starfarer.loading.specs.HullVariantSpec;
import com.fs.starfarer.loading.specs.privatesuper;

import java.lang.reflect.Proxy;
import java.util.List;

/** Real variant and weapon group, with only the settings lookup and stats owner simulated. */
public final class GravityRefitRegression {
    private static final String MOUNT = "Moci_GravityCannonMount";
    private static final String BLAST = "Moci_GravityBlast", STREAM = "Moci_GravityStream";
    private static final String SLOT = "MAIN_01";
    private static final Moci_GravityCannonRefit CONTROLLER = new Moci_GravityCannonRefit();

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void refresh(HullVariantSpec variant) {
        MutableShipStatsAPI stats = (MutableShipStatsAPI) Proxy.newProxyInstance(
                MutableShipStatsAPI.class.getClassLoader(), new Class<?>[]{MutableShipStatsAPI.class},
                (self, method, args) -> {
                    if (method.getName().equals("getVariant")) return variant;
                    throw new AssertionError(method);
                });
        CONTROLLER.applyEffectsBeforeShipCreation(ShipAPI.HullSize.CAPITAL_SHIP, stats, MOUNT);
    }

    private static void testHull(String id) {
        var hull = new privatesuper(id);
        hull.setHullId(id);
        hull.addBuiltInMod(MOUNT);
        // Populate the fixture after construction so lookup does not require the game's full content store.
        var variant = new HullVariantSpec("test", hull);
        hull.addBuiltInWeapon(SLOT, BLAST);
        variant.addWeapon(SLOT, new BaseWeaponSpec(BLAST), true);
        var group = new WeaponGroupSpec(WeaponGroupType.ALTERNATING);
        group.addSlot("OTHER");
        group.addSlot(SLOT);
        group.setAutofireOnByDefault(true);
        variant.addWeaponGroup(group);
        variant.addMod("other");
        if (id.endsWith("_A")) {
            refresh(variant);
            check(!variant.hasHullMod(BLAST + "Refit") && !variant.hasHullMod(STREAM + "Refit"), "A changed");
            return;
        }
        for (String gun : List.of(BLAST, STREAM, BLAST, STREAM)) {
            refresh(variant);
            refresh(variant);
            check(variant.hasHullMod(gun + "Refit"), "missing mode " + gun);
            check(!variant.hasHullMod((gun.equals(BLAST) ? STREAM : BLAST) + "Refit"), "two modes");
            check(gun.equals(variant.getWeaponId(SLOT)), "weapon did not switch");
            check(variant.hasHullMod("other"), "other mod removed");
            check(variant.getWeaponGroups().size() == 1 && variant.getGroup(0) == group, "group lost");
            check(group.isAutofireOnByDefault() && group.getType() == WeaponGroupType.ALTERNATING
                    && group.getSlots().equals(List.of("OTHER", SLOT)), "group changed");
            check(BLAST.equals(hull.getBuiltInWeapons().get(SLOT)), "shared hull changed");
            variant.removeMod(gun + "Refit");
            variant.addWeapon(SLOT, new BaseWeaponSpec(BLAST), true);
        }
        variant.addMod(STREAM + "Refit");
        variant.addMod(BLAST + "Refit");
        refresh(variant);
        check(STREAM.equals(variant.getWeaponId(SLOT)) && !variant.hasHullMod(BLAST + "Refit"), "explicit refit");
    }

    public static void main(String[] args) {
        Global.setSettings((SettingsAPI) Proxy.newProxyInstance(SettingsAPI.class.getClassLoader(),
                new Class<?>[]{SettingsAPI.class}, (self, method, params) -> {
                    if (method.getName().equals("getWeaponSpec")) return new BaseWeaponSpec((String) params[0]);
                    throw new AssertionError(method);
                }));
        check(!CONTROLLER.showInRefitScreenModPickerFor(null), "picker");
        check(CONTROLLER.getDisplayCategoryIndex() == 0 && CONTROLLER.getDisplaySortOrder() < 0, "mode placement");
        testHull("Moci_Nadesico");
        testHull("Moci_Nadesico_default_D");
        testHull("Moci_Nadesico_A");
        System.out.println("Nadesico B: four mode refreshes, slot, grouping, autofire, D hull and A exclusion passed");
    }
}
