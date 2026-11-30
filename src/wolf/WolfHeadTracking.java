package wolf;

import com.fs.starfarer.api.combat.AutofireAIPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.launcher.ModManager;
import org.lwjgl.util.vector.Vector2f;

/** Keep the stock point-defense aim for the neck after excluding its mount from weapon groups. */
public final class WolfHeadTracking implements EveryFrameWeaponEffectPlugin {
    private static final String AI = "moci.wolf.headAimAI";

    @Override public void advance(float dt, CombatEngineAPI engine, WeaponAPI mount) {
        ShipAPI ship = mount.getShip();
        if (dt <= 0f || engine.isPaused() || ship == null || !ship.isAlive() || mount.isDisabled()) return;
        AutofireAIPlugin aim = (AutofireAIPlugin) ship.getCustomData().get(AI);
        if (aim == null || aim.getWeapon() != mount) {
            aim = ModManager.getInstance().pickWeaponAIPlugin(mount);
            if (aim == null) return;
            ship.setCustomData(AI, aim);
        }
        aim.advance(dt);
        Vector2f at = aim.getTarget();
        if (at == null && ship.getShipTarget() != null && ship.getShipTarget().isAlive())
            at = ship.getShipTarget().getLocation();
        float center = mount.getSlot().computeMidArcAngle(ship);
        float arc = mount.getArc() * .5f;
        float bearing = at == null ? center : (float)Math.toDegrees(Math.atan2(at.y-mount.getLocation().y, at.x-mount.getLocation().x));
        float goal = Math.max(-arc,Math.min(arc,(float)Math.IEEEremainder(bearing-center,360f)));
        float yaw = (float)Math.IEEEremainder(mount.getCurrAngle()-center,360f);
        // Decorative slots report an engine turn rate of 360. Use the original weapon rate.
        float step = Math.min(mount.getTurnRate(), mount.getSpec().getTurnRate()) * dt;
        mount.setCurrAngle(center + Math.max(-arc,Math.min(arc,yaw+Math.max(-step,Math.min(step,goal-yaw)))));
        if (ship.getShipAI()!=null && aim.shouldFire()) mount.setForceFireOneFrame(true);
    }
}
