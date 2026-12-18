package data.scripts.weapons.mech;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.shipsystems.scripts.Moci_Lidararray;
import org.lazywizard.lazylib.FastTrig;
import org.lazywizard.lazylib.MathUtils;

public class Moci_DecoLaserFacingController implements EveryFrameWeaponEffectPlugin {
    boolean init = false;
    WeaponAPI weapon = null;

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || engine.isPaused()) {
            return;
        }
        if (!init) {
            init = true;
            weapon.setSuspendAutomaticTurning(true);
            this.weapon = weapon;
            String key = weapon.getSlot().getLocation().x + "_" + weapon.getSlot().getLocation().y;
            Moci_Lidararray.registerDecoWeapon(weapon.getShip(), key, this);
        }
    }

    /**
     * @param effectLevel   系统充能进度
     * @param defaultFacing 飞船默认方向
     * @param rotateArc     武器最大旋转角
     */
    public void run(float effectLevel, float defaultFacing, float rotateArc) {
        float spread = (float) FastTrig.sin(Math.toRadians(effectLevel * 180f));
        applyDeflection(effectLevel > 0f, defaultFacing, spread * rotateArc);
    }

    public void applyDeflection(boolean active, float facing, float offset) {
        weapon.setCurrAngle(normalizeAngle(facing + weapon.getSlot().getAngle()) + offset);
        if (active) {
            weapon.setForceFireOneFrame(true);
        } else {
            weapon.setForceNoFireOneFrame(true);
        }
    }

    private static float normalizeAngle(float angle) {
        while (angle > 180) {
            angle -= 360;
        }
        while (angle < -180) {
            angle += 360;
        }
        return angle;
    }

    /**
     * FROM MagicLib
     *
     * @param x
     * @param start
     * @param end
     * @return
     */
    public static float smoothNormalizeRange(float x, float start, float end) {
        if (x <= start) {
            return 0;
        }
        if (x > end) {
            return 1;
        }
        return 0.5f - (float) (FastTrig.cos((x - start) * (1 / (end - start)) * MathUtils.FPI) / 2);
    }
}
