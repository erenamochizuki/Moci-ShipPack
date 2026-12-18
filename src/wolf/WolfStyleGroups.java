package wolf;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.combat.entities.Ship;
import com.fs.starfarer.combat.systems.WeaponGroup;
import java.util.ArrayList;
import java.util.List;

/** Temporary native HUD groups for the player. Preserve the loadout groups for AI handoff. */
final class WolfStyleGroups {
    private final Ship ship;
    private final List<WeaponGroup> original;
    private final int originalSelection;

    static WolfStyleGroups attach(ShipAPI pilot) {
        if (!(pilot instanceof Ship ship)) return null;
        WeaponAPI left = null, right = null;
        for (WeaponAPI w : ship.getAllWeapons()) {
            if ("Moci_ASW_G_08_arm_left_gun".equals(w.getId())) left = w;
            if ("Moci_ASW_G_08_arm_right_gun".equals(w.getId())) right = w;
        }
        if (left == null || right == null) return null;
        return new WolfStyleGroups(ship, left, right);
    }

    private WolfStyleGroups(Ship ship, WeaponAPI left, WeaponAPI right) {
        this.ship = ship;
        original = new ArrayList<>(ship.getGroups());
        originalSelection = original.indexOf(ship.getSelectedGroup());
        ship.getGroups().clear();
        ship.resetSelectedGroup();
        for (WeaponAPI arm : List.of(left, right)) {
            WeaponGroup group = new WeaponGroup();
            group.setType(WeaponGroupType.LINKED);
            group.addWeaponAPI(arm);
            ship.addGroup(group);
        }
        for (WeaponGroup group : original) {
            if (!group.getWeapons().contains(left) && !group.getWeapons().contains(right)) {
                ship.addGroup(group);
                continue;
            }
            WeaponGroup rest = new WeaponGroup();
            rest.setType(group.getType());
            for (WeaponAPI w : group.getWeapons()) if (w != left && w != right) rest.addWeaponAPI(w);
            if (!rest.getWeapons().isEmpty()) {
                ship.addGroup(rest);
                if (group.isAutofiring()) rest.toggleOn();
            }
        }
        ship.setCustomData("moci.wolf.styleGroups", true);
        ship.setNeedsWeaponGroupUIUpdate(true);
    }

    private WeaponGroup armedGroup;
    void available(boolean available) {
        if (armedGroup==null) armedGroup=ship.getGroups().get(1);
        boolean present=ship.getGroups().contains(armedGroup);
        if (present==available) return;
        if (available) ship.getGroups().add(1,armedGroup);
        else {
            ship.getGroups().remove(armedGroup);
            ship.resetSelectedGroup();
            ship.giveCommand(ShipCommand.SELECT_GROUP,null,0);
        }
        ship.setNeedsWeaponGroupUIUpdate(true);
    }

    void select(boolean armed) {
        int index = armed ? 1 : 0;
        if (ship.getSelectedGroup() != ship.getWeaponGroup(index))
            ship.giveCommand(ShipCommand.SELECT_GROUP, null, index);
        else
            ship.blockCommandForOneFrame(ShipCommand.SELECT_GROUP);
    }

    void detach() {
        ship.getGroups().clear();
        ship.resetSelectedGroup();
        for (WeaponGroup group : original) ship.addGroup(group);
        if (originalSelection >= 0)
            ship.giveCommand(ShipCommand.SELECT_GROUP, null, originalSelection);
        ship.removeCustomData("moci.wolf.styleGroups");
        ship.setNeedsWeaponGroupUIUpdate(true);
    }
}
