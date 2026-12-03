package data.scripts.weapons.gravity;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import org.dark.shaders.light.LightShader;
import org.dark.shaders.light.StandardLight;
import org.dark.shaders.util.ShaderAPI;
import org.dark.shaders.util.ShaderHook;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.util.vector.Vector2f;

import java.util.List;

/** One charge globe shared by the fan, with a line light ending on each live ray. */
final class Moci_GravityBlastLights {
    private static final String LIGHT_DATA = "shaderlib_LightShader";
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final RayLight[] lines;
    private Object registry;
    private StandardLight globe;

    Moci_GravityBlastLights(CombatEngineAPI engine, ShipAPI ship, int barrels) {
        this.engine = engine;
        this.ship = ship;
        lines = new RayLight[barrels];
    }

    void update(Vector2f muzzle, float muzzleLevel, boolean ignited, float beamLevel, List<BeamAPI> rays) {
        if ((muzzleLevel <= 0f && beamLevel <= 0f) || Global.getCombatEngine() != engine || engine.isCombatOver()
                || !ship.isAlive() || ship.isPhased() || !engine.isEntityInPlay(ship)
                || !ShaderHook.enableShaders || !ShaderLib.areShadersAllowed() || !ShaderLib.areBuffersAllowed()) {
            clear();
            return;
        }
        Object data = engine.getCustomData().get(LIGHT_DATA);
        ShaderAPI shader = ShaderLib.getShaderAPI(LightShader.class);
        float alpha = ship.getAlphaMult() * ship.getExtraAlphaMult() * ship.getExtraAlphaMult2();
        FogOfWarAPI fog = engine.getFogOfWar(0);
        if (data == null || shader == null || !shader.isEnabled() || alpha <= 0f
                || (fog != null && (!fog.isVisible(ship) || !fog.isVisible(muzzle)))) {
            clear();
            return;
        }

        if (data != registry) {
            clear();
            registry = data;
        }
        if (muzzleLevel > 0f) {
            boolean create = globe == null;
            if (create) globe = new StandardLight();
            // Keep the centre luminous. Radius follows the globe drawn in the weapon shader.
            float size = ignited ? 0.014f + 0.986f * (float) Math.pow(muzzleLevel, 1.12)
                    : 0.13f + 0.87f * smoothstep(0.02f, 0.90f, muzzleLevel);
            float ice = ignited ? 1f : smoothstep(0.5f, 0.8f, muzzleLevel);
            globe.setLocation(muzzle);
            globe.setColor(0.62f, 0.61f + 0.24f * ice, 1f);
            globe.setSize(125f * size);
            globe.setHeight(4f + 50f * size);
            globe.setIntensity(1.48f * alpha);
            if (create) LightShader.addLight(globe);
        } else if (globe != null) {
            LightShader.removeLight(globe);
            globe = null;
        }

        int count = ignited && beamLevel > 0f && rays != null ? Math.min(lines.length, rays.size()) : 0;
        for (int i = 0; i < lines.length; i++) {
            BeamAPI ray = i < count ? rays.get(i) : null;
            float level = ray == null ? 0f : Math.min(beamLevel, ray.getBrightness());
            if (level <= (i == 0 ? 0.001f : 0.08f) || distanceSquared(ray.getFrom(), ray.getTo()) < 0.01f) {
                if (lines[i] != null) LightShader.removeLight(lines[i]);
                lines[i] = null;
                continue;
            }
            RayLight light = lines[i];
            boolean create = light == null;
            if (create) lines[i] = light = new RayLight();
            light.follow(ray, fog);
            float width = Math.max(0.014f, (float) Math.pow(level, 1.10));
            light.setSize(108f * width);
            light.setHeight(3f + 39f * width);
            // The barrels share one luminous fan. Shift the spill towards its axis as it closes.
            light.setIntensity((i == 0 ? 0.60f : 0.185f * level * level) * alpha);
            if (create) LightShader.addLight(light);
        }
    }

    void clear() {
        if (registry == null) return;
        boolean registered = Global.getCombatEngine() == engine && registry == engine.getCustomData().get(LIGHT_DATA);
        if (registered && globe != null) LightShader.removeLight(globe);
        globe = null;
        for (int i = 0; i < lines.length; i++) {
            if (registered && lines[i] != null) LightShader.removeLight(lines[i]);
            lines[i] = null;
        }
        registry = null;
    }

    private static float smoothstep(float start, float end, float value) {
        float t = Math.min(1f, Math.max(0f, (value - start) / (end - start)));
        return t * t * (3f - 2f * t);
    }

    private static float distanceSquared(Vector2f a, Vector2f b) {
        float dx = b.x - a.x, dy = b.y - a.y;
        return dx * dx + dy * dy;
    }

    private static final class RayLight extends StandardLight {
        private BeamAPI ray;
        private FogOfWarAPI fog;
        private boolean checked, clipped;
        private float fromX, fromY, toX, toY;

        private RayLight() {
            setType(1);
            setColor(0.51f, 0.77f, 1f);
        }

        private void follow(BeamAPI beam, FogOfWarAPI fog) {
            this.ray = beam;
            this.fog = fog;
            checked = false;
        }

        @Override public Vector2f getLocation() { return ray.getFrom(); }

        @Override public Vector2f getLocation2() {
            Vector2f end = ray.getTo();
            if (fog == null) return end;
            Vector2f start = ray.getFrom();
            // Collision resolution can shorten or extend the ray after advance. GraphicsLib
            // reads each endpoint several times per draw, so cache just the current segment.
            if (!checked || fromX != start.x || fromY != start.y || toX != end.x || toY != end.y) {
                fromX = start.x;
                fromY = start.y;
                toX = end.x;
                toY = end.y;
                checked = true;
                clipped = !fog.isVisible(end);
                if (clipped) {
                    float dx = toX - fromX, dy = toY - fromY;
                    float near = 0f, far = 1f;
                    for (int i = 0; i < 8; i++) {
                        float mid = (near + far) * 0.5f;
                        if (fog.isVisible(fromX + mid * dx, fromY + mid * dy)) near = mid;
                        else far = mid;
                    }
                    super.getLocation2().set(fromX + near * dx, fromY + near * dy);
                }
            }
            return clipped ? super.getLocation2() : end;
        }
    }
}
