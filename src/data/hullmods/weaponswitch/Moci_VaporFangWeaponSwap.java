package data.hullmods.weaponswitch;

import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.combat.WeaponAPI;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 复用元祖的移除轮换。三种涂装共用船插，武器则随底盘选取。 */
public class Moci_VaporFangWeaponSwap extends Moci_WeaponSwitchHullMod {
    private static final String BASE = "Moci_VaporFangDragon";
    private static final String PREFIX = BASE + "_WeaponSwap_";
    private static final Set<String> HULLS = Set.of(BASE, BASE + "_LXVI", BASE + "_VIII");
    private static final List<String> RIGHT = List.of("cannon", "railgun", "machinegun", "magnum");
    private static final List<String> LEFT = List.of("shield", "gatling");
    private static final List<String> SHOULDERS = List.of("bare", "missile", "torpedo");

    static void registerModes() {
        Moci_WeaponSwitchHullMod2.registerCycle(PREFIX, HULLS, 3800, RIGHT);
        Moci_WeaponSwitchHullMod2.registerCycle(PREFIX, HULLS, 3810, LEFT);
        Moci_WeaponSwitchHullMod2.registerCycle(PREFIX, HULLS, 3820, SHOULDERS);
        Moci_WeaponSwitchHullMod2.registerCycle(PREFIX, HULLS, 3830, List.of("heavy", "light"));
        Moci_WeaponSwitchHullMod2.registerCycle(PREFIX, Set.of(BASE), 3840, List.of("amber", "green"));
    }

    private static String selected(ShipVariantAPI variant, List<String> modes) {
        for (String mode : modes) {
            if (variant.hasHullMod(PREFIX + mode)) return mode;
        }
        return modes.get(0);
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        super.applyEffectsBeforeShipCreation(size, stats, id);
        ShipVariantAPI variant = stats.getVariant();
        if (variant == null) return;
        String hull = variant.getHullSpec().getBaseHullId();
        if (!HULLS.contains(hull)) return;

        // 在引擎构造武器前装好，也覆盖从空白装配首次生成舰船的情况。
        boolean shield = "shield".equals(selected(variant, LEFT));
        String shoulder = selected(variant, SHOULDERS);
        String rack = "bare".equals(shoulder) ? null : hull + "_shoulder_" + shoulder;
        boolean changed = fit(variant, "ARM_R_SOURCE", hull + "_arm_right_weapon_" + selected(variant, RIGHT));
        changed |= fit(variant, "ARM_L_SOURCE", shield ? null : hull + "_arm_left_weapon_machinegun");
        changed |= fit(variant, "SHOULDERWEAPON_L", rack);
        changed |= fit(variant, "SHOULDERWEAPON_R", rack);
        if (changed && variant.hasUnassignedWeapons()) variant.assignUnassignedWeapons();
        if (shield) stats.getShieldDamageTakenMult().modifyMult(id, 0.85f);
        else stats.getShieldDamageTakenMult().unmodify(id);
    }

    private static boolean fit(ShipVariantAPI variant, String slot, String weapon) {
        String current = variant.getWeaponId(slot);
        if (Objects.equals(current, weapon)) return false;
        if (current != null) variant.clearSlot(slot);
        if (weapon != null) variant.addWeapon(slot, weapon);
        return true;
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        super.applyEffectsAfterShipCreation(ship, id);
        ShipVariantAPI variant = ship.getVariant();
        int armor = variant.hasHullMod(PREFIX + "light") ? 1 : 0;
        boolean green = variant.hasHullMod(PREFIX + "green");
        for (WeaponAPI weapon : ship.getAllWeapons()) {
            switch (weapon.getSlot().getId()) {
                case "HEAD" -> setFrame(weapon, armor + (green ? 2 : 0));
                case "BACKPACK" -> setFrame(weapon, armor);
                case "SHIELD_L" -> setFrame(weapon, variant.hasHullMod(PREFIX + "gatling") ? 1 : 0);
            }
        }
    }

    private static void setFrame(WeaponAPI weapon, int frame) {
        weapon.getAnimation().pause();
        weapon.getAnimation().setFrame(frame);
    }
}
