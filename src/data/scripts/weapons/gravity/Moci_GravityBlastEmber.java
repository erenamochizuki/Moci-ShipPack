package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.boxutil.base.BaseControlData;
import org.boxutil.base.api.RenderDataAPI;
import org.boxutil.config.BoxConfigs;
import org.boxutil.define.BoxEnum;
import org.boxutil.manager.CombatRenderingManager;
import org.boxutil.units.standard.entity.FlareEntity;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/** A brief lens flare left in the bow aperture when a completed discharge goes dark. */
final class Moci_GravityBlastEmber extends BaseControlData {
    private static final Color ICE = new Color(110, 175, 255, 170);
    private static final Color WHITE_HOT = new Color(231, 246, 255, 225);
    private static final float RISE = 0.025f, FADE = 0.28f, LIFETIME = RISE + 0.035f + FADE;
    private final CombatEngineAPI engine;
    private final WeaponAPI weapon;

    private Moci_GravityBlastEmber(CombatEngineAPI engine, WeaponAPI weapon) {
        this.engine = engine;
        this.weapon = weapon;
    }

    static void release(CombatEngineAPI engine, WeaponAPI weapon) {
        if (!BoxConfigs.isShaderEnable() || !(BoxConfigs.isMultiPassBeauty() || BoxConfigs.isMultiPassColor())) return;
        Vector2f point = weapon.getFirePoint(0);
        if (!engine.getViewport().isNearViewport(point, 32f)) return;
        Moci_GravityBlastEmber control = new Moci_GravityBlastEmber(engine, weapon);
        if (!control.visible(point)) return;

        FlareEntity flare = new FlareEntity();
        flare.setSmoothDisc();
        flare.setFlick(false);
        flare.setNoisePower(0f);
        flare.setAspect(3.2f);
        flare.setDiscRatio(0.75f);
        flare.setGlowPower(0.65f);
        flare.setGlobalAlpha(0f);
        flare.setFringeColor(ICE);
        flare.setCoreColor(WHITE_HOT);
        flare.setSize(15f, 4f);
        flare.setStateVanilla(point, weapon.getCurrAngle() + 90f);
        flare.setAdditiveBlend();
        flare.setLayer(CombatEngineLayers.BELOW_SHIPS_LAYER);
        flare.setControlData(control);
        // Use a single linear clock. BoxUtil carries normalized overshoot between multi-stage timers.
        flare.setGlobalTimer(0f, 0f, LIFETIME);
        if (CombatRenderingManager.addEntity(flare) != BoxEnum.STATE_SUCCESS) flare.delete();
    }

    private boolean visible(Vector2f point) {
        ShipAPI ship = weapon.getShip();
        FogOfWarAPI fog = engine.getFogOfWar(0);
        return ship.isAlive() && engine.isEntityInPlay(ship) && !weapon.isDisabled()
                && (fog == null || (fog.isVisible(ship) && fog.isVisible(point)));
    }

    @Override
    public void controlBeforeRenderingAdvance(RenderDataAPI entity, float amount) {
        FlareEntity flare = (FlareEntity) entity;
        Vector2f point = weapon.getFirePoint(0);
        if (entity.isGlobalTimerOver() || !visible(point)) {
            flare.setCoreAlpha(0f);
            flare.setFringeAlpha(0f);
            entity.setGlobalTimerOnce();
            return;
        }
        float remaining = entity.getGlobalTimerAlpha();
        float strength = Math.min(1f, Math.min((1f - remaining) * LIFETIME / RISE, remaining * LIFETIME / FADE));
        // BoxUtil's vertex shader already multiplies the global alpha by its timer.
        flare.setGlobalAlpha(strength / Math.max(0.0001f, remaining));
        flare.setSize(15f + 31f * strength, 4f + 11f * strength);
        flare.setStateVanilla(point, weapon.getCurrAngle() + 90f);
    }

    // Let BoxUtil's last render remove the entry from its draw list before the logic thread drops it.
    @Override public boolean controlRemoveBasedTimer(RenderDataAPI entity) { return false; }
    @Override public boolean controlIsOnceRender(RenderDataAPI entity) {
        return entity.isGlobalTimerOver() || entity.isGlobalTimerOnce();
    }
}
