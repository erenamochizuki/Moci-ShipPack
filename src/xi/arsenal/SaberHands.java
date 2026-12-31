package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.WeaponGroupAPI;

/** A saber in another group only joins a manual cut when that group is on autofire. */
enum SaberHands {
    NONE(false, false), LEFT(true, false), RIGHT(false, true), DUAL(true, true);

    final boolean left, right;
    SaberHands(boolean left, boolean right) {
        this.left = left;
        this.right = right;
    }

    static boolean participates(ShipAPI ship, WeaponAPI saber, WeaponGroupAPI trigger, boolean pilot) {
        if (trigger == null || saber == null) return false;
        WeaponGroupAPI group = ship.getWeaponGroupFor(saber);
        return group != null && (group == trigger || group.isAutofiring()
                || !pilot && group == ship.getSelectedGroupAPI());
    }

    private static boolean ready(WeaponAPI weapon) {
        return weapon != null && !weapon.isDisabled() && !weapon.isPermanentlyDisabled() && !weapon.isForceDisabled();
    }

    static SaberHands selected(ShipAPI ship, WeaponAPI left, WeaponAPI right, boolean pilot) {
        WeaponGroupAPI l = ready(left) ? ship.getWeaponGroupFor(left) : null;
        WeaponGroupAPI r = ready(right) ? ship.getWeaponGroupFor(right) : null;
        WeaponGroupAPI trigger = ship.getSelectedGroupAPI();
        if (trigger == null || trigger != l && trigger != r) {
            if (pilot) return NONE;
            trigger = l != null && (r == null || !r.isAutofiring() || l.isAutofiring()) ? l : r;
        }
        if (trigger == null) return NONE;
        boolean useLeft = l != null && participates(ship, left, trigger, pilot);
        boolean useRight = r != null && participates(ship, right, trigger, pilot);
        return useLeft ? useRight ? DUAL : LEFT : useRight ? RIGHT : NONE;
    }
}
