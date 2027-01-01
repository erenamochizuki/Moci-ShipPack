import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.loading.specs.BaseWeaponSpec;
import data.hullmods.weaponswitch.Moci_WeaponSwitchHullMod2;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/** Run with JDK 17 after building the pack:
 * java -noverify -cp "MociShipPack/jars/*;lib/*;lib97/*" scripts/tests/WeaponCycleCargoRegression.java
 */
public class WeaponCycleCargoRegression {
    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static CargoStackAPI weapon(String id) {
        var spec = new BaseWeaponSpec(id);
        return proxy(CargoStackAPI.class, (o, m, a) -> switch (m.getName()) {
            case "isWeaponStack" -> true;
            case "getWeaponSpecIfWeapon" -> spec;
            default -> throw new AssertionError(m);
        });
    }

    public static void main(String[] args) {
        var stacks = new ArrayList<CargoStackAPI>();
        var cargo = proxy(CargoAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getStacksCopy" -> new ArrayList<>(stacks);
            case "removeStack" -> { stacks.removeIf(s -> s == a[0]); yield null; }
            default -> throw new AssertionError(m);
        });
        var fleet = proxy(CampaignFleetAPI.class, (o, m, a) -> {
            if (m.getName().equals("getCargo")) return cargo;
            throw new AssertionError(m);
        });
        Global.setSector(proxy(SectorAPI.class, (o, m, a) -> {
            if (m.getName().equals("getPlayerFleet")) return fleet;
            throw new AssertionError(m);
        }));
        // Skip mounting, exercise the real post-creation cleanup with both owner values.
        var variant = proxy(ShipVariantAPI.class, (o, m, a) -> {
            if (m.getName().equals("getSlot")) return null;
            throw new AssertionError(m);
        });
        for (int owner : new int[]{0, -1}) {
            var ship = proxy(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
                case "getVariant" -> variant;
                case "getOriginalOwner" -> owner;
                default -> throw new AssertionError(m);
            });
            for (var test : List.of(
                    List.of("Moci_MSN_04_2_right_mode_axe", "Moci_MSN_04_2_arm_right_rifle", "Moci_MSN_04_2_arm_right_Axe"),
                    List.of("Moci_MSN_04_2_right_mode_megacannon", "Moci_MSN_04_2_body_beam", "Moci_MSN_04_2_body_beam_improved"),
                    List.of("Moci_RX_93_WeaponSwap_rifle", "Moci_RX_93_v2_arm_right_gun_Sabre", "Moci_RX_93_arm_right_gun_bazooka"))) {
                String mod = test.get(0);
                stacks.clear();
                var keep = List.of("Moci_heavry_vulcan", "Moci_MSN_04_2_arm_right_Sabre",
                        "Moci_MSN_04_2_body", "Moci_RX_93_v2_arm_right_gun_hws_rifle");
                keep.forEach(id -> stacks.add(weapon(id)));
                test.subList(1, test.size()).forEach(id -> stacks.add(weapon(id)));
                var mode = Moci_WeaponSwitchHullMod2.HULL_MOD_CONFIGS.get(mod);
                mode.applyEffectsAfterShipCreation(ship, mod);
                var remaining = stacks.stream().map(s -> s.getWeaponSpecIfWeapon().getWeaponId()).toList();
                if (owner < 0 ? !remaining.equals(keep) : remaining.size() != keep.size() + 2) {
                    throw new AssertionError(mod + " owner=" + owner + " remaining=" + remaining);
                }
            }
        }
        System.out.println("Weapon cycle cargo checks passed");
    }
}
