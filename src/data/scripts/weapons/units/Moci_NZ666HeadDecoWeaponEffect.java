package data.scripts.weapons.units;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.WeaponEffectPluginWithInit;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

/** The head follows aim; its mono-eye follows the locked enemy. */
public class Moci_NZ666HeadDecoWeaponEffect implements EveryFrameWeaponEffectPlugin, WeaponEffectPluginWithInit {
    private static final float FOLLOW_RATIO = 0.4f;
    private static final float ROTATION_SPEED = 8f;
    private static final float FRAMES_PER_DEGREE = 1f / 15f;
    private static final int CENTER_FRAME = 4;
    private static final int OFF_FRAME = 9;
    private WeaponAPI eye;
    private boolean searchedForEye;

    private static boolean isEye(WeaponAPI part) {
        return part != null && part.getSlot() != null && "HEAD_LIGHT".equals(part.getSlot().getId())
                && "Moci_NZ_666_head_light".equals(part.getId()) && part.getAnimation() != null;
    }

    @Override
    public void init(WeaponAPI weapon) {
        if (isEye(weapon)) {
            weapon.getAnimation().pause();
            weapon.getAnimation().setFrame(OFF_FRAME);
        }
    }

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI head) {
        if (engine == null || head == null || head.getSlot() == null
                || !"HEAD".equals(head.getSlot().getId()) || head.getShip() == null) return;
        ShipAPI ship = head.getShip();
        if (!searchedForEye) {
            searchedForEye = true;
            for (WeaponAPI part : ship.getAllWeapons()) {
                if (isEye(part)) {
                    eye = part;
                    break;
                }
            }
        }

        if (!ship.isAlive() || ship.isHulk()) {
            syncEye(head, OFF_FRAME);
            return;
        }
        float facing = ship.getFacing();
        if (!engine.isPaused()) {
            float bearing = bearingTo(head, aimPoint(engine, ship), facing);
            float desired = facing + FOLLOW_RATIO * MathUtils.getShortestRotation(facing, bearing);
            float rotation = MathUtils.getShortestRotation(head.getCurrAngle(), desired);
            float step = Math.min(Math.abs(rotation), ROTATION_SPEED * amount);
            head.setCurrAngle(head.getCurrAngle() + Math.copySign(step, rotation));
        }

        ShipAPI locked = ship.getShipTarget();
        if (locked == null || locked.getOwner() == ship.getOwner() || locked.getOwner() == 100
                || !locked.isAlive() || locked.isHulk() || locked.wasRemoved() || !engine.isEntityInPlay(locked)) {
            syncEye(head, OFF_FRAME);
            return;
        }
        float bearing = bearingTo(head, locked.getLocation(), facing);
        float eyeAngle = MathUtils.getShortestRotation(head.getCurrAngle(), bearing);
        int frame = Math.round(CENTER_FRAME - eyeAngle * FRAMES_PER_DEGREE);
        syncEye(head, Math.max(0, Math.min(OFF_FRAME - 1, frame)));
    }

    private static float bearingTo(WeaponAPI head, Vector2f point, float fallback) {
        if (point == null) return fallback;
        float dx = point.x - head.getLocation().x;
        float dy = point.y - head.getLocation().y;
        return dx * dx + dy * dy > 1f ? (float) Math.toDegrees(Math.atan2(dy, dx)) : fallback;
    }

    private Vector2f aimPoint(CombatEngineAPI engine, ShipAPI ship) {
        if (engine.getPlayerShip() == ship && engine.getCombatUI() != null && !engine.getCombatUI().isAutopilotOn()
                && !ship.controlsLocked() && ship.getMouseTarget() != null) return ship.getMouseTarget();
        if (ship.getShipAI() != null && ship.getAIFlags() != null) {
            Object systemTarget = ship.getAIFlags().getCustom(ShipwideAIFlags.AIFlags.TARGET_FOR_SHIP_SYSTEM);
            if (systemTarget instanceof ShipAPI target && target.isAlive()) return target.getLocation();
        }
        ShipAPI target = ship.getShipTarget();
        return target != null && target.isAlive() ? target.getLocation() : null;
    }

    private void syncEye(WeaponAPI head, int frame) {
        if (eye == null) return;
        eye.setCurrAngle(head.getCurrAngle());
        eye.getAnimation().setFrame(frame);
    }
}
