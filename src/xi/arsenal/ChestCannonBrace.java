package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;

/**
 * Arm overlay for the chest cannon on the Xi frame. The cannon's own advance is the sole clock owner;
 * the arm and rifle advanceAfter hooks only reassert the stored angles after native aim.
 * The shield module follows ARM_L through its own controller.
 */
final class ChestCannonBrace {
    private static final String KEY = "moci.chestCannon.brace";
    private final ShipAPI ship;
    private WeaponAPI leftArm, rightArm, rifle, cover;
    private final float homeLeft, homeRight;
    private float left, right;

    private ChestCannonBrace(ShipAPI ship) {
        this.ship = ship;
        for (WeaponAPI weapon : ship.getAllWeapons()) {
            if (weapon.getSlot() == null) continue;
            switch (weapon.getSlot().getId()) {
                case "ARM_L" -> leftArm = weapon;
                case "ARM_R" -> rightArm = weapon;
                case "ARM_R_SOURCE" -> rifle = weapon;
                case "SHIELD_L_COVER" -> cover = weapon;
                default -> { }
            }
        }
        // The right hand and the carried rifle are one limb, led by the rifle's native aim.
        WeaponAPI lead = rifle != null ? rifle : rightArm;
        homeLeft = left = leftArm == null ? 0f : relative(leftArm);
        homeRight = right = lead == null ? 0f : relative(lead);
    }

    static boolean active(ShipAPI ship) {
        return current(ship) != null;
    }

    /** Once per frame, from the cannon. */
    static void advance(ShipAPI ship, KshatriyaChestCannon cannon, float dt) {
        ChestCannonBrace pose = current(ship);
        boolean wanted = cannon.ownsArms() && (MechActions.managed(ship) || !FullSalvoPose.ownsArms(ship));
        if (pose == null) {
            // The first frame only claims the arms, so a salvo pose that begins in the same frame
            // still captures them where they rest.
            if (wanted) ship.setCustomData(KEY, new ChestCannonBrace(ship));
            return;
        }
        if (wanted) {
            // The arms hold the brace while the charge lasts, then settle on where they started.
            boolean charging = cannon.charge > 0f;
            float restLeft = charging ? 0f : pose.homeLeft, restRight = charging ? 0f : pose.homeRight;
            pose.left = restLeft + cannon.braceYaw(true, pose.left - restLeft, dt);
            pose.right = restRight + cannon.braceYaw(false, pose.right - restRight, dt);
        } else {
            // Hand the limbs back where they were taken. Native aim owns them again from the next frame.
            pose.left = pose.homeLeft;
            pose.right = pose.homeRight;
            ship.removeCustomData(KEY);
        }
        pose.write(pose.leftArm);
        pose.write(pose.rightArm);
        pose.write(pose.rifle);
    }

    /** After that weapon's native aiming. Never advances the pose. */
    static void apply(WeaponAPI weapon) {
        if (weapon == null) return;
        ChestCannonBrace pose = current(weapon.getShip());
        if (pose != null) pose.write(weapon);
    }

    private void write(WeaponAPI weapon) {
        if (weapon == null) return;
        if (weapon == leftArm) {
            float world = normalize(ship.getFacing() + left);
            leftArm.setCurrAngle(world);
            if (cover != null) cover.setCurrAngle(world);
        } else if (weapon == rightArm) {
            rightArm.setCurrAngle(normalize(ship.getFacing() + right));
        } else if (weapon == rifle) {
            rifle.setCurrAngle(normalize(ship.getFacing() + right));
            if (!MechActions.managed(ship)) rifle.setForceNoFireOneFrame(true);
        }
    }

    private static ChestCannonBrace current(ShipAPI ship) {
        return ship != null && ship.getCustomData().get(KEY) instanceof ChestCannonBrace pose ? pose : null;
    }

    private float relative(WeaponAPI weapon) {
        float value = normalize(weapon.getCurrAngle() - ship.getFacing());
        return value > 180f ? value - 360f : value;
    }

    private static float normalize(float degrees) {
        float value = degrees % 360f;
        return value < 0f ? value + 360f : value;
    }
}
