package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.EnumSet;

final class Moci_ExcelsiorLights extends BaseCombatLayeredRenderingPlugin {
    private static final Color JET = new Color(108, 196, 255);
    private static final Color WHITE = new Color(213, 247, 255);
    private final ShipAPI ship;
    private final Moci_ExcelsiorPose pose;
    private final SpriteAPI flame;
    private float time;

    Moci_ExcelsiorLights(ShipAPI ship, Moci_ExcelsiorPose pose) {
        this.ship = ship;
        this.pose = pose;
        flame = Global.getSettings().getSprite("graphics/ships/excelsior/exhaust.png");
        flame.setAdditiveBlend();
    }

    @Override public float getRenderRadius() { return 132f; }
    @Override public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(CombatEngineLayers.UNDER_SHIPS_LAYER, CombatEngineLayers.ABOVE_SHIPS_LAYER);
    }

    @Override public void advance(float amount) {
        entity.getLocation().set(ship.getLocation());
        time += amount;
    }

    @Override public boolean isExpired() {
        return !ship.isAlive() || ship.isHulk() || !Global.getCombatEngine().isEntityInPlay(ship);
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired() || ship.isPhased() || ship.isDoNotRender() || ship.isDoNotRenderSprite()) return;
        FogOfWarAPI fog = Global.getCombatEngine().getFogOfWar(0);
        if (fog != null && ship.getOwner() != 0 && !fog.isVisible(ship)) return;
        float alpha = ship.getCombinedAlphaMult() * viewport.getAlphaMult();
        if (alpha <= 0f) return;
        Vector2f center = ship.getLocation();
        if (layer == CombatEngineLayers.ABOVE_SHIPS_LAYER) {
            if (ship.getFluxTracker().isOverloaded()) return;
            float power = Math.min(1f, ship.getCurrFlux() * (1f / 6000f));
            float pulse = .84f + .16f * (float) Math.sin(time * (4f + 8f * power));
            SpriteAPI glow = pose.glow();
            glow.setAngle(ship.getFacing() - 90f);
            glow.setAlphaMult(alpha * (.33f + .62f * power) * pulse);
            glow.renderAtCenter(center.x, center.y);
        } else if (Moci_ExcelsiorManeuvers.maneuvering(ship)) {
            drawExhaust(alpha, center);
        }
    }

    private void drawExhaust(float alpha, Vector2f center) {
        ShipEngineControllerAPI motors = ship.getEngineController();
        if (motors == null || motors.isDisabled() || motors.isFlamedOut()) return;
        Moci_ExcelsiorPose.Frame frame = pose.frame();
        float rad = (float) Math.toRadians(ship.getFacing());
        float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
        float pitch = Math.abs(frame.cosPitch);
        float throttle = motors.isAccelerating() ? 1f : motors.isAcceleratingBackwards() ? .28f : .56f;
        for (int i = 0; i < Math.min(3, motors.getShipEngines().size()); i++) {
            if (motors.getShipEngines().get(i).isDisabled()) continue;
            float x = frame.jets[i * 2], y = frame.jets[i * 2 + 1];
            float px = center.x + x * c - y * s, py = center.y + x * s + y * c;
            float width = i == 0 ? 21f : 14f;
            float length = (i == 0 ? 58f : 37f) * throttle * (.13f + .87f * pitch)
                    * (1f + .065f * (float) Math.sin(time * 51f + i));
            float spread = (i == 0 ? 0f : i == 1 ? -8f : 8f) * frame.cosRoll;
            flame.setAngle(ship.getFacing() - 90f + spread + (frame.cosPitch < 0 ? 180f : 0f));
            flame.setAlphaMult(alpha * (.4f + .45f * pitch));
            flame.setColor(JET);
            flame.setSize(width, length);
            flame.setCenter(.5f * width, .95f * length);
            flame.renderAtCenter(px, py);
            flame.setColor(WHITE);
            flame.setSize(.5f * width, .42f * length);
            flame.setCenter(.25f * width, .4f * length);
            flame.renderAtCenter(px, py);
        }
    }
}
