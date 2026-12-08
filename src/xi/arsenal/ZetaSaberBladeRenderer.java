package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import java.awt.Color;
import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.Objects;
import org.lwjgl.opengl.*;
import org.lwjgl.util.vector.Vector2f;

/** Draws the Zeta blade and its sweep using the native beam's current clipped endpoints. */
public final class ZetaSaberBladeRenderer extends BaseCombatLayeredRenderingPlugin {
    private static final float TRAIL_LIFETIME = .14f;
    private static final float SAMPLE_INTERVAL = .012f;
    private static final int MAX_SAMPLES = 18;
    private static final int BLADE_SECTIONS = 32;
    private static final float WIDEST_POINT = .11f;
    private static final float[] RIBBON_FRACTIONS = {.54f, .68f, .83f, .93f, .978f, 1f};
    private static final float[] RIBBON_ALPHA = {0f, .07f, .27f, .68f, 1f, 0f};
    private static final Color HALO = new Color(207, 66, 248);
    private static final Color EDGE = new Color(213, 72, 216);
    private static final Color PLASMA = new Color(255, 141, 223);
    private static final Color CORE = new Color(255, 248, 253);

    private final CombatEngineAPI engine;
    private final WeaponAPI weapon;
    private final ArrayDeque<SweepSample> sweep = new ArrayDeque<>();
    private BeamAPI beam;
    private Color nativeCore = Color.WHITE;
    private Color nativeFringe = new Color(125, 0, 155);
    private boolean released;
    private long swing = -1;
    private float clock;

    private record SweepSample(float x, float y, float dx, float dy, float at, float light) {}

    ZetaSaberBladeRenderer(CombatEngineAPI engine, WeaponAPI weapon) {
        this.engine = Objects.requireNonNull(engine);
        this.weapon = Objects.requireNonNull(weapon);
    }

    void observeAndHide(BeamAPI current) {
        if (current.getWeapon() != weapon) throw new IllegalArgumentException("Native saber weapon changed");
        beam = current;
        Color core = current.getCoreColor();
        Color fringe = current.getFringeColor();
        if (core != null && core.getAlpha() > 0) nativeCore = core;
        if (fringe != null && fringe.getAlpha() > 0) nativeFringe = fringe;
        current.setCoreColor(transparent(nativeCore));
        current.setFringeColor(transparent(nativeFringe));
    }

    void release() {
        released = true;
        sweep.clear();
        if (beam != null) restore(beam);
        beam = null;
    }

    private void restore(BeamAPI current) {
        current.setCoreColor(nativeCore);
        current.setFringeColor(nativeFringe);
    }

    private static Color transparent(Color color) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), 0);
    }

    public static float profile(float t) {
        if (!Float.isFinite(t) || t < 0 || t > 1) throw new IllegalArgumentException("Invalid blade fraction");
        float shoulder = .42f + .58f * smooth(t / WIDEST_POINT);
        float taper = 1f - clamp((t - WIDEST_POINT) / (1f - WIDEST_POINT));
        return shoulder * (float) Math.pow(taper, .83);
    }

    public static float widthProfile(float t, boolean overdrive) {
        return profile(t) * (overdrive ? 1.60f : 1f);
    }

    public static float rootHalfWidth(float nativeWidth) {
        return Float.isFinite(nativeWidth) && nativeWidth > 0
                ? Math.max(3f, Math.min(8f, nativeWidth * .18f))
                : 3f;
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
    }

    @Override public float getRenderRadius() { return Math.max(500, weapon.getRange() + 100); }

    @Override public boolean isExpired() {
        ShipAPI ship = weapon.getShip();
        return released || ship == null || !ship.isAlive() || ship.wasRemoved() || Global.getCombatEngine() != engine;
    }

    @Override public void advance(float dt) {
        if (entity != null) entity.getLocation().set(weapon.getLocation());
        if (engine.isPaused()) return;
        if (Float.isFinite(dt) && dt > 0) clock += dt;
        while (!sweep.isEmpty() && clock - sweep.getFirst().at >= TRAIL_LIFETIME) sweep.removeFirst();
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired()) return;
        ShipAPI ship = weapon.getShip();
        if (ship.isPhased() || ship.isDoNotRender()) {
            sweep.clear();
            return;
        }
        ZetaSaberMotion motion = ZetaSaberMotion.instance(ship);
        long currentSwing = motion == null ? -1 : motion.trailSwing(weapon);
        if (currentSwing != swing) {
            sweep.clear();
            swing = currentSwing;
        }
        float viewportAlpha = clamp(viewport.getAlphaMult()) * clamp(ship.getCombinedAlphaMult());
        boolean overdrive = ZetaOverdriveLifecycle.immune(ship);
        SweepSample blade = sampleBlade(motion, viewport);
        if (blade != null && !engine.isPaused()) remember(blade);
        if (viewportAlpha <= .001f || blade == null && sweep.size() < 2) return;

        try (State ignored = new State()) {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            drawSweep(viewportAlpha);
            if (blade == null) return;
            float halfWidth = rootHalfWidth(beam != null ? beam.getWidth() : 30f);
            float light = viewportAlpha * blade.light;
            drawBlade(blade, halfWidth * 1.50f, .50f, light * .25f, HALO, overdrive);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            drawBlade(blade, halfWidth, .79f, light * .98f, EDGE, overdrive);
            drawBlade(blade, halfWidth * .78f, .59f, light * .98f, PLASMA, overdrive);
            drawBlade(blade, halfWidth * .35f, .46f, light, CORE, overdrive);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            drawEmitter(blade, halfWidth, light);
        }
    }

    private SweepSample sampleBlade(ZetaSaberMotion motion, ViewportAPI viewport) {
        if (motion == null) return null;
        ZetaSaberMotion.ComboBladeSample comboSample = motion.liveBladeSample();
        if (comboSample != null) {
            float length = (float) Math.hypot(comboSample.dx(), comboSample.dy());
            float light = clamp(comboSample.extension());
            if (!Float.isFinite(length) || length <= .001f || light <= .001f
                    || !viewport.isNearViewport(new Vector2f(comboSample.rootX(), comboSample.rootY()), length + 40f)) {
                return null;
            }
            return new SweepSample(comboSample.rootX(), comboSample.rootY(),
                    comboSample.dx(), comboSample.dy(), clock, light);
        }
        if (beam == null || !ZetaSaberMotion.nativeBladeVisible(weapon)
                || !weapon.getBeams().contains(beam)) return null;
        Vector2f from = beam.getFrom();
        Vector2f to = beam.getTo();
        float dx = to.x - from.x;
        float dy = to.y - from.y;
        float length = (float) Math.hypot(dx, dy);
        float light = clamp(beam.getBrightness());
        if (!Float.isFinite(length) || length <= .001f || light <= .001f
                || !viewport.isNearViewport(from, length + 40f)) return null;
        return new SweepSample(from.x, from.y, dx, dy, clock, light);
    }

    private void remember(SweepSample blade) {
        SweepSample previous = sweep.peekLast();
        if (previous != null) {
            if (blade.at - previous.at < SAMPLE_INTERVAL) return;
            if (Math.hypot(blade.x - previous.x, blade.y - previous.y) > weapon.getRange() * .55f) sweep.clear();
        }
        sweep.addLast(blade);
        if (sweep.size() > MAX_SAMPLES) sweep.removeFirst();
    }

    private void drawSweep(float opacity) {
        if (sweep.size() < 2) return;
        for (int band = 1; band < RIBBON_FRACTIONS.length; band++) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            try {
                for (SweepSample point : sweep) {
                    float remaining = clamp(1f - (clock - point.at) / TRAIL_LIFETIME);
                    float fade = remaining * remaining * point.light * opacity * .46f;
                    ribbonVertex(point, band - 1, fade);
                    ribbonVertex(point, band, fade);
                }
            } finally {
                GL11.glEnd();
            }
        }
    }

    private static void ribbonVertex(SweepSample sample, int band, float fade) {
        float t = RIBBON_FRACTIONS[band];
        GL11.glColor4f(.66f + t * .34f, .13f + t * .48f, .78f + t * .17f, fade * RIBBON_ALPHA[band]);
        GL11.glVertex2f(sample.x + sample.dx * t, sample.y + sample.dy * t);
    }

    private static void drawBlade(SweepSample blade, float halfWidth, float coreRatio,
                                  float alpha, Color color, boolean overdrive) {
        float inverse = 1f / (float) Math.hypot(blade.dx, blade.dy);
        float nx = -blade.dy * inverse;
        float ny = blade.dx * inverse;
        float red = color.getRed() / 255f;
        float green = color.getGreen() / 255f;
        float blue = color.getBlue() / 255f;
        for (int band = 0; band < 3; band++) {
            float low = band == 0 ? -1f : band == 1 ? -coreRatio : coreRatio;
            float high = band == 0 ? -coreRatio : band == 1 ? coreRatio : 1f;
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            try {
                for (int i = 0; i <= BLADE_SECTIONS; i++) {
                    float t = i / (float) BLADE_SECTIONS;
                    float width = halfWidth * widthProfile(t, overdrive);
                    float x = blade.x + blade.dx * t;
                    float y = blade.y + blade.dy * t;
                    float light = alpha * (.59f + .41f * smooth(t / .063f)) * (1f - .17f * t);
                    GL11.glColor4f(red, green, blue, band == 0 ? 0f : light);
                    GL11.glVertex2f(x + nx * low * width, y + ny * low * width);
                    GL11.glColor4f(red, green, blue, band == 2 ? 0f : light);
                    GL11.glVertex2f(x + nx * high * width, y + ny * high * width);
                }
            } finally {
                GL11.glEnd();
            }
        }
    }

    private static void drawEmitter(SweepSample blade, float halfWidth, float light) {
        float inverse = 1f / (float) Math.hypot(blade.dx, blade.dy);
        float forwardX = blade.dx * inverse;
        float forwardY = blade.dy * inverse;
        float x = blade.x + forwardX * 1.8f;
        float y = blade.y + forwardY * 1.8f;
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        try {
            GL11.glColor4f(1f, .72f, .95f, .73f * light);
            GL11.glVertex2f(x, y);
            GL11.glColor4f(1f, .27f, .78f, 0f);
            for (int i = 0; i <= 24; i++) {
                double angle = 2 * Math.PI * i / 24;
                float along = (float) Math.cos(angle) * halfWidth * .58f;
                float across = (float) Math.sin(angle) * halfWidth * 1.48f;
                GL11.glVertex2f(x + forwardX * along - forwardY * across,
                        y + forwardY * along + forwardX * across);
            }
        } finally {
            GL11.glEnd();
        }
    }

    private static float clamp(float value) { return Float.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0; }
    private static float smooth(float value) { float t = clamp(value); return t * t * (3f - 2f * t); }

    private static final class State implements AutoCloseable {
        private final int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        private final int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);

        State() {
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
            GL20.glUseProgram(0);
            int units = GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS);
            for (int i = 0; i < units; i++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
                GL11.glDisable(GL11.GL_TEXTURE_1D);
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glDisable(GL12.GL_TEXTURE_3D);
                GL11.glDisable(GL13.GL_TEXTURE_CUBE_MAP);
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glShadeModel(GL11.GL_SMOOTH);
        }

        @Override public void close() {
            GL11.glPopAttrib();
            GL20.glUseProgram(program);
            GL13.glActiveTexture(activeTexture);
        }
    }
}
