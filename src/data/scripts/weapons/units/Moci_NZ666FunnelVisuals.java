package data.scripts.weapons.units;

import data.scripts.combat.Moci_ProjectileVisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;
import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import static org.lwjgl.opengl.GL11.*;

final class Moci_NZ666FunnelVisuals extends Moci_ProjectileVisuals.Effect {
    private static final EnumSet<CombatEngineLayers> LAYERS = EnumSet.of(
            CombatEngineLayers.BELOW_SHIPS_LAYER, CombatEngineLayers.BELOW_INDICATORS_LAYER,
            CombatEngineLayers.ABOVE_SHIPS_LAYER);
    private final Moci_PsycommuScan control;
    private final SpriteAPI flame = Global.getSettings().getSprite("graphics/fx/engineflame32.png");
    private static final float DISSOLVE = .34f;
    private static final int MAX_STEPS = 256;
    private static final float[] PROFILE = {-2.6f,-1.4f,-.65f,-.22f,0,.30f,.85f,1.65f,2.6f};
    private static final float[] OPACITY = {0,.07f,.28f,.79f,1,.76f,.31f,.065f,0};
    private final float[] dx = new float[MAX_STEPS+1], dy = new float[MAX_STEPS+1];
    private final float[] crest = new float[MAX_STEPS+1], spread = new float[MAX_STEPS+1], light = new float[MAX_STEPS+1];
    private float phase;
    private final ArrayList<Echo> echoes = new ArrayList<>();
    private static final class Echo {
        final Vector2f origin;
        final float radius, direction, phase;
        final boolean radial;
        float age;
        Echo(Vector2f at,float radius,float direction,boolean radial,float phase) {
            origin=new Vector2f(at);
            this.radius=radius; this.direction=direction; this.radial=radial;
            this.phase = phase;
        }
    }
    Moci_NZ666FunnelVisuals(Moci_PsycommuScan control) { this.control = control; }
    @Override public boolean isExpired() { return control.expired(); }
    @Override public Vector2f center() { return control.ship.getLocation(); }
    @Override public float getRenderRadius() { return 6500; }
    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return LAYERS; }
    @Override public void advance(float dt) {
        if (!control.engine.isPaused()) echoes.removeIf(e -> (e.age += dt) >= DISSOLVE);
    }
    void beginScan() { phase = (phase + 2.40f) % 6.2831855f; }
    void releaseScan() { echoes.add(new Echo(control.origin,control.radius,control.direction,control.radial,phase)); }
    void releaseShortWave(Moci_PsycommuScan.ShortWave wave) {
        echoes.add(new Echo(wave.origin,wave.radius,wave.direction,false,wave.phase));
    }
    @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
        if (isExpired()) return;
        boolean visible = control.engine.isAwareOf(0, control.ship);
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT | GL_LINE_BIT | GL_TEXTURE_BIT | GL_LIGHTING_BIT);
        try {
            if (layer == CombatEngineLayers.BELOW_SHIPS_LAYER || layer == CombatEngineLayers.BELOW_INDICATORS_LAYER) {
                if (!(control instanceof Moci_NZ666FunnelControl funnels)) {
                    control.drawPayloadTrails(layer,flame);
                    return;
                }
                boolean under = layer == CombatEngineLayers.BELOW_SHIPS_LAYER;
                SpriteAPI ghost = funnels.droneSprite;
                if (ghost != null) {
                    ghost.setNormalBlend();
                    ghost.setColor(new Color(175,220,249));
                }
                for (var bay : funnels.bays) for (var craft : bay.cells) {
                    if (!visible(craft, view)) continue;
                    craft.drawTrail(craft.orbit == null ? ghost : craft.orbit.sprite(funnels.atlas, true), under);
                }
                if (ghost != null) {
                    ghost.setColor(Color.WHITE); ghost.setAlphaMult(1); ghost.setAngle(0);
                }
                glEnable(GL_BLEND); glEnable(GL_TEXTURE_2D); glDisable(GL_ALPHA_TEST); glDisable(GL_CULL_FACE);
                glBlendFunc(GL_SRC_ALPHA, GL_ONE);
                flame.bindTexture();
                CombatEngineLayers bodyLayer = under
                        ? CombatEngineLayers.UNDER_SHIPS_LAYER : CombatEngineLayers.ABOVE_SHIPS_LAYER;
                for (var bay : funnels.bays) for (var craft : bay.cells)
                    if (craft.drone != null && craft.drone.getLayer() == bodyLayer && visible(craft, view))
                        craft.drawExhaust(flame);
                if (funnels.atlas != null) {
                    for (var bay : funnels.bays) for (var craft : bay.cells) {
                        ShipAPI drone = craft.drone;
                        if (drone == null || drone.getLayer() != bodyLayer || !visible(craft, view)) continue;
                        craft.orbit.draw(funnels.atlas, drone, view.getAlphaMult() * drone.getCombinedAlphaMult());
                    }
                }
                return;
            }
            if (!visible) return;
            glDisable(GL_TEXTURE_2D); glDisable(GL_ALPHA_TEST); glDisable(GL_CULL_FACE);
            glEnable(GL_BLEND); glBlendFunc(GL_SRC_ALPHA, GL_ONE);
            glShadeModel(GL_SMOOTH);
            if (control.scanning) wave(control.origin, control.radius, control.direction, control.radial, phase, 0);
            for (var front : control.shortWaves) wave(front.origin,front.radius,front.direction,false,front.phase,0);
            for (Echo e : echoes) wave(e.origin, e.radius, e.direction, e.radial, e.phase, e.age);
            for (var entry : control.locks.entrySet()) {
                CombatEntityAPI target = entry.getKey();
                if (control.ship.getOwner() != 0 && !control.engine.isAwareOf(0, target)) continue;
                float age = control.lockLifetime() - entry.getValue(), settle = Math.min(1, age/.20f);
                float r = target.getCollisionRadius() + 8 + 28*(1-settle);
                float alpha = .87f*Math.min(1, entry.getValue()/.24f);
                for (int i=0; i<4; i++) {
                    float angle = 45 + i*90 + 28*(1-settle);
                    band(target.getLocation(), r, 4, angle-12, angle+12, alpha);
                }
            }
        } finally { glPopAttrib(); }
    }

    private boolean visible(Moci_NZ666Funnel craft, ViewportAPI view) {
        return craft.drone != null && view.isNearViewport(craft.drone.getLocation(), 150f)
                && control.engine.isAwareOf(0, craft.drone);
    }

    private static float smooth(float x) {
        x = Math.max(0,Math.min(1,x));
        return x*x*(3-2*x);
    }

    private void wave(Vector2f center, float radius, float direction, boolean radial, float seed, float releaseAge) {
        float t = radius / Moci_NZ666FunnelControl.WAVE_SPEED + releaseAge;
        float dissolve = releaseAge / DISSOLVE;
        // Start the afterglow at the last contact radius and let it coast out as its light disperses.
        float r = radius + 108f*(float)-Math.expm1(-releaseAge*Moci_NZ666FunnelControl.WAVE_SPEED/108f);
        float scale = smooth(r/115);
        float alpha = smooth(r/68)*(1-smooth(dissolve))*(1-.23f*Math.min(1,r/Moci_NZ666FunnelControl.RANGE));
        float half = radial ? 180 : Moci_NZ666FunnelControl.HALF_ARC + 3 + 4*dissolve;
        int steps = Math.max(radial ? 112 : 28, Math.min(MAX_STEPS,(int)Math.ceil(2*half*Math.PI/180*r/12)));
        for (int wake=0; wake<2; wake++) {
            for (int i=0; i<=steps; i++) {
                float u = 2f*i/steps-1;
                double a = Math.toRadians(direction + u*half);
                // Integer harmonics meet at the seam of the full circle. Nothing is randomized per frame.
                float swell = (float)Math.sin(7*a-5*t+seed);
                float ripple = (float)Math.sin(16*a+8*t-seed+.85*swell);
                float drift = (float)Math.sin(3*a+3*t+seed);
                float grain = (float)Math.sin(27*a-9*t+seed+.8*drift);
                dx[i] = (float)Math.cos(a); dy[i] = (float)Math.sin(a);
                float taper = radial ? 1 : smooth((1-Math.abs(u))/.25f);
                float bend = scale*(7*swell+3*ripple+1.5f*grain);
                float breath = .55f+.45f*ripple;
                crest[i] = r+bend;
                spread[i] = scale*(6+4*breath+16*dissolve);
                light[i] = alpha*taper*(.46f+.15f*swell+.08f*drift);
                if (wake==1) {
                    crest[i] -= scale*(20+10*drift+7*ripple+32*dissolve);
                    spread[i] = scale*(6+7*breath+12*dissolve);
                    light[i] *= .48f*smooth(.50f+.48f*drift+.24f*grain);
                }
            }
            for (int band=1; band<PROFILE.length; band++) {
                glBegin(GL_QUAD_STRIP);
                for (int i=0; i<=steps; i++) {
                    waveVertex(center,i,band-1,wake);
                    waveVertex(center,i,band,wake);
                }
                glEnd();
            }
        }
    }

    private void waveVertex(Vector2f center, int i, int band, int wake) {
        float r = Math.max(0,crest[i]+PROFILE[band]*spread[i]);
        float peak = OPACITY[band];
        glColor4f(.20f+.45f*peak,.69f+.27f*peak, wake==0 ? .90f : .97f, light[i]*peak);
        glVertex2f(center.x+dx[i]*r,center.y+dy[i]*r);
    }

    private static void band(Vector2f center, float radius, float width, float start, float end, float alpha) {
        int steps = Math.max(4, (int)Math.ceil((end-start)/3));
        glBegin(GL_QUAD_STRIP);
        for (int i=0; i<=steps; i++) {
            double a = Math.toRadians(start+(end-start)*i/steps);
            float x = (float)Math.cos(a), y = (float)Math.sin(a);
            glColor4f(.45f,1,.91f,alpha);
            glVertex2f(center.x+radius*x,center.y+radius*y);
            float inner = Math.max(0, radius-width);
            glColor4f(.18f,.78f,.82f,0);
            glVertex2f(center.x+inner*x,center.y+inner*y);
        }
        glEnd();
    }
}
