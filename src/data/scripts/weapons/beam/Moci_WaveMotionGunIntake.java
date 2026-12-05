package data.scripts.weapons.beam;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import org.boxutil.base.BaseControlData;
import org.boxutil.base.api.RenderDataAPI;
import org.boxutil.config.BoxConfigs;
import org.boxutil.define.BoxEnum;
import org.boxutil.manager.CombatRenderingManager;
import org.boxutil.units.standard.entity.TrailEntity;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** The Wave Motion Gun's charging sparks and ribbons converge from the forward sector. */
public final class Moci_WaveMotionGunIntake {
    private static final float COLOR_CHANGE = 0.5f;
    private static final float COLLAPSE = 0.8f;
    private static final float TRAIL_DURATION = 0.6f;
    public enum Palette {
        WAVE_MOTION(
                new Tints(new Color(255, 180, 80), new Color(255, 200, 100), new Color(255, 180, 80, 100), new Color(255, 150, 50, 150)),
                new Tints(new Color(150, 200, 255), new Color(200, 220, 255), new Color(150, 180, 255, 100), new Color(180, 200, 255, 150))),
        GRAVITY_BLAST(
                new Tints(new Color(168, 173, 255), new Color(231, 224, 255), new Color(153, 146, 255, 100), new Color(184, 186, 255, 150)),
                new Tints(new Color(161, 227, 255), new Color(222, 249, 255), new Color(116, 207, 255, 100), new Color(167, 236, 255, 150)));

        private final Tints early, late;

        Palette(Tints early, Tints late) {
            this.early = early;
            this.late = late;
        }
    }

    private record Tints(Color particle, Color core, Color start, Color end) {}

    // BoxUtil 1.5.3 removes a one-shot object from its draw list on its last render.
    private static final BaseControlData LIFETIME = new BaseControlData() {
        @Override public boolean controlRemoveBasedTimer(RenderDataAPI entity) { return false; }
        @Override public boolean controlIsOnceRender(RenderDataAPI entity) {
            return entity.isGlobalTimerOnce() || entity.isGlobalTimerOver();
        }
    };

    private final CombatEngineLayers layer;
    private final Palette palette;
    private final List<Ribbon> activeTrails = new ArrayList<>();

    public Moci_WaveMotionGunIntake(CombatEngineLayers trailLayer) {
        this(trailLayer, Palette.WAVE_MOTION);
    }

    public Moci_WaveMotionGunIntake(CombatEngineLayers trailLayer, Palette palette) {
        layer = trailLayer;
        this.palette = palette;
    }

    /** Emits the original single-frame batch. The caller controls its sampling frequency. */
    public void emit(CombatEngineAPI engine, Vector2f muzzle, float facing, Vector2f shipVelocity, float chargeLevel) {
        if (!(chargeLevel > 0f && chargeLevel < 1f)) return;
        float spread = chargeLevel < COLLAPSE ? 1f : (1f - chargeLevel) / (1f - COLLAPSE);
        float range = chargeLevel < COLLAPSE ? 0.3f + 0.7f * chargeLevel : 0.86f * spread;
        int dots = chargeLevel < COLOR_CHANGE ? 3 : 4;
        if (chargeLevel >= COLLAPSE) dots = Math.random() < spread ? 1 : 0;
        float brightness = 0.5f + 0.5f * chargeLevel;
        for (int i = 0; i < dots; i++) {
            float distance = MathUtils.getRandomNumberInRange(100f * range, 400f * range);
            float angle = facing + MathUtils.getRandomNumberInRange(-80f * spread, 80f * spread);
            Vector2f start = MathUtils.getPointOnCircumference(muzzle, distance, angle);
            float duration = 0.4f * MathUtils.getRandomNumberInRange(0.5f, 1.5f);
            Vector2f velocity = MathUtils.getPointOnCircumference(shipVelocity, distance / duration, angle + 180f);
            boolean late = useLateColor(chargeLevel);
            float size = late ? MathUtils.getRandomNumberInRange(4f, 12f) : MathUtils.getRandomNumberInRange(6f, 16f);
            engine.addHitParticle(start, velocity, size * brightness, brightness, duration, late ? palette.late.particle : palette.early.particle);
        }

        if (chargeLevel >= COLLAPSE || !BoxConfigs.isShaderEnable() || !BoxConfigs.isTBOSupported()) return;
        int ribbons = chargeLevel < COLOR_CHANGE ? 1 : 2;
        for (int i = 0; i < ribbons; i++) {
            float distance = MathUtils.getRandomNumberInRange(80f * range, 450f * range);
            float angle = facing + MathUtils.getRandomNumberInRange(-64f, 64f);
            Vector2f start = MathUtils.getPointOnCircumference(muzzle, distance, angle);
            addRibbon(start, muzzle, shipVelocity, chargeLevel);
        }
    }

    private static boolean useLateColor(float charge) {
        return charge >= COLLAPSE || (charge >= COLOR_CHANGE && Math.random() < (charge - COLOR_CHANGE) / (COLLAPSE - COLOR_CHANGE));
    }

    private void addRibbon(Vector2f start, Vector2f muzzle, Vector2f shipVelocity, float charge) {
        boolean late = useLateColor(charge);
        Tints tints = late ? palette.late : palette.early;
        float width = 0.7f + 0.3f * charge;
        TrailEntity trail = new TrailEntity();
        trail.setControlData(LIFETIME);
        trail.getMaterialData().setDiffuse(Global.getSettings().getSprite("graphics/fx/beamfringeb.png"));
        trail.getMaterialData().setEmissive(Global.getSettings().getSprite("graphics/fx/beamcoreb.png"));
        trail.getMaterialData().setEmissiveColor(tints.core);
        trail.getMaterialData().setEmissiveColorAlpha(0.4f);
        trail.setStartColor(tints.start);
        trail.setEndColor(tints.end);
        trail.setStartWidth((late ? 1f : 2f) * width);
        trail.setEndWidth((late ? 5f : 8f) * width);
        trail.setJitterPower(0f);
        trail.setFlick(true);
        trail.setFlickMixValue(0.5f);
        trail.setTexturePixels(256f);
        trail.setTextureSpeed(100f);
        trail.setFillStartAlpha(0f);
        trail.setFillEndAlpha(0f);
        trail.setFillStartFactor(0.9f);
        trail.setFillEndFactor(0.9f);
        trail.setLayer(layer);
        trail.setAdditiveBlend();
        float dx = muzzle.x - start.x, dy = muzzle.y - start.y;
        trail.addNode(new Vector2f());
        trail.addNode(new Vector2f(dx * 0.01f, dy * 0.01f));
        trail.setLocation(start);
        trail.setStripLineMode(true);
        trail.setNodeRefreshAllFromCurrentIndex();
        trail.setGlobalTimer(0f, TRAIL_DURATION, 0.3f);
        if (trail.submitNodes() != BoxEnum.STATE_SUCCESS || CombatRenderingManager.addEntity(trail) != BoxEnum.STATE_SUCCESS) {
            trail.delete();
            return;
        }
        activeTrails.add(new Ribbon(trail, start, dx, dy, shipVelocity));
    }

    public boolean hasTrails() { return !activeTrails.isEmpty(); }

    public void advance(float amount) {
        if (activeTrails.isEmpty() || amount <= 0f) return;
        for (Iterator<Ribbon> it = activeTrails.iterator(); it.hasNext();) {
            Ribbon ribbon = it.next();
            if (ribbon.trail.hasDelete()) {
                it.remove();
                continue;
            }
            ribbon.age += amount;
            float progress = ribbon.age / TRAIL_DURATION;
            if (progress >= 1f) {
                retire(ribbon.trail);
                it.remove();
                continue;
            }
            ribbon.start.x += ribbon.vx * amount;
            ribbon.start.y += ribbon.vy * amount;
            ribbon.trail.setLocation(ribbon.start);
            ribbon.trail.getNodes().get(1).set(ribbon.dx * progress, ribbon.dy * progress);
            ribbon.trail.setNodeRefreshIndex(0);
            ribbon.trail.setNodeRefreshSize(2);
            ribbon.trail.submitNodes();
            if (progress > 0.7f) {
                int endAlpha = (int) (150f * (1f - progress) / 0.3f);
                ribbon.trail.setEndColorAlpha(endAlpha / 255f);
            }
        }
    }

    public void clear() {
        for (Ribbon ribbon : activeTrails) retire(ribbon.trail);
        activeTrails.clear();
    }

    private static void retire(TrailEntity trail) {
        if (trail.hasDelete()) return;
        trail.setStartColorAlpha(0f);
        trail.setEndColorAlpha(0f);
        trail.setStartEmissiveAlpha(0f);
        trail.setEndEmissiveAlpha(0f);
        trail.setGlobalTimerOnce();
    }

    private static final class Ribbon {
        final TrailEntity trail;
        final Vector2f start;
        final float dx, dy, vx, vy;
        float age;

        Ribbon(TrailEntity trail, Vector2f start, float dx, float dy, Vector2f shipVelocity) {
            this.trail = trail;
            this.start = start;
            this.dx = dx;
            this.dy = dy;
            this.vx = shipVelocity.x;
            this.vy = shipVelocity.y;
        }
    }
}
