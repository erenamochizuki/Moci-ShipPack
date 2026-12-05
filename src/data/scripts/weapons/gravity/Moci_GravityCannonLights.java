package data.scripts.weapons.gravity;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import org.dark.shaders.light.LightShader;
import org.dark.shaders.light.StandardLight;
import org.dark.shaders.util.ShaderAPI;
import org.dark.shaders.util.ShaderHook;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.util.vector.Vector2f;

/** 重力波炮（引力奔流、重力冲击）和波动炮共用的 GraphicsLib 光源：炮口、沿光束中线的线光源、主命中点。 */
public final class Moci_GravityCannonLights {
    private static final String LIGHT_DATA = "shaderlib_LightShader";
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private Object registry;
    private StandardLight globe, line, impact;

    public Moci_GravityCannonLights(CombatEngineAPI engine, ShipAPI ship) {
        this.engine = engine;
        this.ship = ship;
    }

    /**
     * @param muzzleLevel 炮口亮度（充能或光束亮度）
     * @param beamLevel   光束亮度，0 表示没有光束
     * @param impactLevel 主命中点亮度，0 表示没有命中
     */
    public void update(Vector2f muzzle, float muzzleLevel, Vector2f beamEnd, float beamLevel,
                Vector2f impactPoint, float impactLevel, boolean visible) {
        if (!visible || (muzzleLevel <= 0f && beamLevel <= 0f && impactLevel <= 0f)
                || Global.getCombatEngine() != engine || engine.isCombatOver()
                || !ship.isAlive() || !engine.isEntityInPlay(ship)
                || !ShaderHook.enableShaders || !ShaderLib.areShadersAllowed() || !ShaderLib.areBuffersAllowed()) {
            clear();
            return;
        }
        Object data = engine.getCustomData().get(LIGHT_DATA);
        ShaderAPI shader = ShaderLib.getShaderAPI(LightShader.class);
        if (data == null || shader == null || !shader.isEnabled()) {
            clear();
            return;
        }
        if (data != registry) {
            clear();
            registry = data;
        }
        float alpha = ship.getAlphaMult() * ship.getExtraAlphaMult() * ship.getExtraAlphaMult2();

        if (muzzleLevel > 0.001f) {
            boolean create = globe == null;
            if (create) globe = new StandardLight();
            globe.setLocation(muzzle);
            globe.setColor(0.55f, 0.72f, 1f);
            globe.setSize(80f + 240f * muzzleLevel);
            globe.setHeight(20f + 50f * muzzleLevel);
            globe.setIntensity(1.5f * muzzleLevel * alpha);
            if (create) LightShader.addLight(globe);
        } else {
            remove(globe);
            globe = null;
        }

        if (beamLevel > 0.001f && beamEnd != null) {
            boolean create = line == null;
            if (create) {
                line = new StandardLight();
                line.setType(1);
                line.setColor(0.50f, 0.74f, 1f);
            }
            line.setLocation(muzzle);
            line.setLocation2(beamEnd);
            line.setSize(260f * (float) Math.pow(beamLevel, 0.65));
            line.setHeight(30f);
            line.setIntensity(0.75f * beamLevel * alpha);
            if (create) LightShader.addLight(line);
        } else {
            remove(line);
            line = null;
        }

        if (impactLevel > 0.001f && impactPoint != null) {
            boolean create = impact == null;
            if (create) {
                impact = new StandardLight();
                impact.setColor(0.70f, 0.82f, 1f);
            }
            impact.setLocation(impactPoint);
            impact.setSize(330f * impactLevel);
            impact.setHeight(25f);
            impact.setIntensity(1.6f * impactLevel * alpha);
            if (create) LightShader.addLight(impact);
        } else {
            remove(impact);
            impact = null;
        }
    }

    public void clear() {
        if (registry == null) return;
        remove(globe);
        remove(line);
        remove(impact);
        globe = line = impact = null;
        registry = null;
    }

    private void remove(StandardLight light) {
        // 换场后旧的光源表已经不存在，只在同一张表里才移除
        if (light != null && registry != null && Global.getCombatEngine() == engine
                && registry == engine.getCustomData().get(LIGHT_DATA)) {
            LightShader.removeLight(light);
        }
    }
}
