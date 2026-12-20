package data.scripts.everyframe;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;
import org.magiclib.plugins.MagicTrailPlugin;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/** A single combat-local emitter. Only live Excelsior rounds are visited. */
public final class Moci_ExcelsiorTrails implements Moci_CombatSink {
    private static final String KEY = "Moci_ExcelsiorTrails";

    private final List<Trail> trails = new ArrayList<>();
    private final SpriteAPI streak = Global.getSettings().getSprite("fx", "Moci_trails_contrail");
    private final SpriteAPI diffusion = Global.getSettings().getSprite("fx", "Moci_trails_smooth");
    private final SpriteAPI arc = Global.getSettings().getSprite("fx", "Moci_trail_zappy");
    private final CombatEngineAPI engine;

    private Moci_ExcelsiorTrails(CombatEngineAPI engine) { this.engine = engine; }

    public static void track(CombatEngineAPI engine, DamagingProjectileAPI shot, boolean rotary, Moci_ExcelsiorBand band) {
        if (!Moci_CombatBus.owns(engine)) return;
        Moci_ExcelsiorTrails fx = (Moci_ExcelsiorTrails) engine.getCustomData().get(KEY);
        if (fx == null) {
            fx = new Moci_ExcelsiorTrails(engine);
            engine.getCustomData().put(KEY, fx);
            Moci_CombatBus.register(fx);
        }
        fx.trails.add(new Trail(shot, rotary, band));
    }

    @Override public boolean owns(CombatEngineAPI engine) { return engine == this.engine; }
    @Override public int order() { return ORDER_VISUAL; }
    @Override public void close() {
        trails.clear();
        engine.getCustomData().remove(KEY, this);
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (trails.isEmpty() || amount <= 0f || engine.isPaused()) return;
        for (int i = trails.size() - 1; i >= 0; i--) {
            Trail t = trails.get(i);
            DamagingProjectileAPI p = t.shot;
            if (p.isExpired() || p.didDamage() || !engine.isEntityInPlay(p)) {
                trails.remove(i);
                continue;
            }
            t.wait -= amount;
            if (t.wait > 0f) continue;
            t.wait = Math.max(0f, t.wait + 1f / 60f);
            if (!engine.getViewport().isNearViewport(p.getLocation(), 430f)) continue;
            float fade = Math.min(1f, Math.max(0f, p.getBrightness()));
            Color edge = t.band.color(t.rotary);
            Color hot = t.band.core(t.rotary);
            Color tail = t.band.tail(t.rotary);
            float width = t.rotary ? 3.2f + .60f * t.band.ordinal() : (6f + 2f * t.band.ordinal()) * t.scale;
            float life = t.rotary ? .104f : .178f;
            float size = t.rotary ? .52f : t.scale;
            draw(t, t.core, streak, 0f, width, size * 2f, hot, tail, .92f * fade, life);
            switch (t.band) {
                case NEEDLE -> { /* Clean, short tracer. */ }
                case FLASH -> draw(t, t.halo, diffusion, 0f, width * 2f, width * 3f,
                        edge, tail, .52f * fade, life * .7f);
                case ARC -> draw(t, t.halo, arc, 0f, width * 1.9f, width,
                        edge, tail, .84f * fade, life * 1.3f);
                case SPLIT, HELIX, SURGE -> {
                    boolean surge = t.band == Moci_ExcelsiorBand.SURGE;
                    float offset = t.band == Moci_ExcelsiorBand.SPLIT ? 5f
                            : (surge ? 12f : 8f) * (float) Math.sin(p.getElapsed() * (surge ? 73f : 52f));
                    offset *= size;
                    draw(t, t.halo, streak, offset, size * 5f, size, edge, tail, .85f * fade, life);
                    draw(t, t.edge, streak, -offset, size * 5f, size, edge, tail, .85f * fade, life);
                    if (surge) draw(t, t.sheath, arc, 0f, width * 2f, width * 1.6f,
                            edge, tail, .58f * fade, life * 1.25f);
                }
            }
        }
    }

    private static void draw(Trail t, Float id, SpriteAPI sprite, float offset, float width, float endWidth,
                             Color hot, Color cold, float alpha, float life) {
        Vector2f pos = new Vector2f(t.shot.getLocation());
        pos.translate(t.nx * offset, t.ny * offset);
        // Interpolate hot to cold over the segment lifetime, including fade-out.
        MagicTrailPlugin.addTrailMemberAdvanced(t.shot, id, sprite, pos,
                0f, 0f, t.shot.getFacing() - 180f, 0f, 0f, width, endWidth, hot, cold, alpha,
                0f, 0f, life, GL11.GL_SRC_ALPHA, GL11.GL_ONE, -1f, 0f, 0, t.drift, null,
                CombatEngineLayers.CONTRAILS_LAYER, 1f);
    }

    private static final class Trail {
        final DamagingProjectileAPI shot;
        final boolean rotary;
        final Moci_ExcelsiorBand band;
        final float nx, ny, scale;
        final Vector2f drift;
        final Float core, halo, edge, sheath;
        float wait;

        Trail(DamagingProjectileAPI shot, boolean rotary, Moci_ExcelsiorBand band) {
            this.shot = shot;
            this.rotary = rotary;
            this.band = band;
            this.scale = rotary ? 1f : band.cannonScale(shot);
            double angle = Math.toRadians(shot.getFacing());
            nx = -(float) Math.sin(angle);
            ny = (float) Math.cos(angle);
            drift = new Vector2f(shot.getSource().getVelocity());
            core = MagicTrailPlugin.getUniqueID();
            halo = band == Moci_ExcelsiorBand.NEEDLE ? null : MagicTrailPlugin.getUniqueID();
            edge = switch (band) {
                case SPLIT, HELIX, SURGE -> MagicTrailPlugin.getUniqueID();
                default -> null;
            };
            sheath = band == Moci_ExcelsiorBand.SURGE ? MagicTrailPlugin.getUniqueID() : null;
        }
    }
}
