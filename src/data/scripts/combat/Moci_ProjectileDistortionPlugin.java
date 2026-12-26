package data.scripts.combat;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.WaveDistortion;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.util.vector.Vector2f;

import java.util.List;

/** 兼容仍在 settings.json 注册本类的旧数据包。中文包从弹体开火入口直接调用 track。 */
public final class Moci_ProjectileDistortionPlugin extends BaseEveryFrameCombatPlugin implements OnFireEffectPlugin {
    private static final String KEY = "Moci_ProjectileDistortions";
    private CombatEngineAPI engine;

    @Override public void init(CombatEngineAPI engine) { this.engine = engine; }

    @Override public void advance(float amount, List<InputEventAPI> events) {
        if (engine == null || engine.isPaused() || !ShaderLib.areShadersAllowed() || !ShaderLib.areBuffersAllowed()) return;
        for (DamagingProjectileAPI shot : engine.getProjectiles()) {
            if (!shot.didDamage() && shot.getElapsed() <= .2f) track(engine, shot);
        }
    }

    @Override public void onFire(DamagingProjectileAPI shot, WeaponAPI weapon, CombatEngineAPI engine) {
        if (shot != null) track(engine, shot);
    }

    private static void track(CombatEngineAPI engine, DamagingProjectileAPI shot) {
        String id = shot.getProjectileSpecId();
        if (!"Moci_mjolnir_shot".equals(id) && !"Moci_Yamato_ET_maingun_shot".equals(id)) return;
        attachMjolnir(engine, shot, 1f);
    }

    /** 复用 GraphicsLib 对 mjolnir_shot 的飞行波形和尺寸，只调强度。 */
    public static void attachMjolnir(CombatEngineAPI engine, DamagingProjectileAPI shot, float scale) {
        if (!(scale > 0f) || !Moci_CombatBus.owns(engine) || shot.getCustomData().containsKey(KEY)
                || !ShaderLib.areShadersAllowed() || !ShaderLib.areBuffersAllowed()) return;
        Distortion effect = new Distortion(shot, scale);
        shot.setCustomData(KEY, effect.wave);
        Moci_ProjectileVisuals.attach(engine, shot, effect);
    }

    private static final class Distortion extends Moci_ProjectileVisuals.Emitter {
        private final DamagingProjectileAPI shot;
        private final WaveDistortion wave;
        Distortion(DamagingProjectileAPI shot, float scale) {
            this.shot = shot;
            wave = new WaveDistortion(shot.getLocation(), new Vector2f());
            wave.setIntensity(5f * scale);
            wave.setSize(50f);
            wave.flip(true);
            DistortionShader.addDistortion(wave);
        }

        @Override public void advance(float amount) { wave.setLocation(shot.getLocation()); }
        @Override public void cleanup() { if (!wave.isFading()) wave.fadeOutIntensity(.2f); }
    }
}
