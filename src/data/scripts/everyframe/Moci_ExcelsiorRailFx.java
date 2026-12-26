package data.scripts.everyframe;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import data.scripts.combat.Moci_ProjectileDistortionPlugin;
import data.scripts.combat.Moci_ProjectileVisuals;
import data.scripts.combat.Moci_VisualStrip;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/** 超分流加农炮 1～5 档。原生 MovingRay 仍负责弹芯，附着层和世界余迹分别收尾。 */
final class Moci_ExcelsiorRailFx extends Moci_ProjectileVisuals.Effect {
    private static final float TWO_PI = (float) (2 * Math.PI);
    private final DamagingProjectileAPI shot;
    private final Wake wake;
    private final Moci_VisualStrip pen;
    private float lastX, lastY, ux, uy, travel, next;

    static void track(CombatEngineAPI engine, DamagingProjectileAPI shot, Moci_ExcelsiorBand band, Moci_VisualStrip brush) {
        Moci_ExcelsiorRailFx body = new Moci_ExcelsiorRailFx(shot, band, brush);
        // 余迹先推进时钟，随后弹体按本帧实际位移补样。命中只会注销附着层。
        Moci_ProjectileVisuals.world(engine, body.wake);
        Moci_ProjectileVisuals.attach(engine, shot, body);
        Moci_ProjectileDistortionPlugin.attachMjolnir(engine, shot, band.cannonDistortionScale());
    }

    private Moci_ExcelsiorRailFx(DamagingProjectileAPI shot, Moci_ExcelsiorBand band, Moci_VisualStrip brush) {
        this.shot = shot;
        pen = brush;
        Vector2f start = shot.getSpawnLocation();
        if (start == null) start = shot.getLocation();
        lastX = start.x;
        lastY = start.y;
        double angle = Math.toRadians(shot.getFacing());
        ux = (float) Math.cos(angle);
        uy = (float) Math.sin(angle);
        wake = new Wake(band, brush, start, band.cannonTrailLife(shot.getMoveSpeed()));
    }

    @Override public float getRenderRadius() { return 146f; }

    @Override public void advance(float amount) {
        Vector2f at = shot.getLocation();
        float dx = at.x - lastX, dy = at.y - lastY;
        float length = (float) Math.sqrt(dx*dx + dy*dy);
        if (!(length > .0001f) || !Float.isFinite(length)) return;
        float inv = 1f / length;
        ux = dx * inv;
        uy = dy * inv;
        float end = travel + length;
        // 跨帧传送不能画一条跨地图的连接线，单帧补点量也受限。
        if (length > Math.max(256f, shot.getMoveSpeed() * amount * 3f)) {
            wake.clear();
            next = end;
        }
        if (!Float.isFinite(end)) return;
        next = Math.max(next, end - (Wake.CAPACITY - 1) * wake.step);
        float brightness = clamp(shot.getBrightness());
        for (int n = 0; n < Wake.CAPACITY && next <= end; n++) {
            float offset = next - travel;
            wake.sample(lastX + ux*offset, lastY + uy*offset, ux, uy, next,
                    wake.time - amount * (1f - offset * inv), brightness);
            next += wake.step;
        }
        travel = end;
        lastX = at.x;
        lastY = at.y;
    }

    @Override public void cleanup() { wake.released = true; }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        float alpha = clamp(shot.getBrightness()) * viewport.getAlphaMult();
        if (alpha <= .002f) return;
        Vector2f at = shot.getLocation(), tail = shot.getTailEnd();
        float x = at.x, y = at.y, vx = ux, vy = uy;
        if (tail != null) {
            float dx = x - tail.x, dy = y - tail.y, d2 = dx*dx + dy*dy;
            if (d2 > .001f) {
                float inv = 1f / (float) Math.sqrt(d2);
                vx = dx * inv;
                vy = dy * inv;
            }
        }
        float t = shot.getElapsed();
        pen.begin(alpha);
        try {
            switch (wake.band) {
                case FLASH, SPLIT -> {
                    for (int j = 0; j < 2; j++) {
                        float d = 61 + j*43;
                        if (travel <= d) continue;
                        float a = smooth((travel-d)*.09f) * (1.08f - .25f*j) * (.75f + .25f*cos(18*t+2*j));
                        float px = x - vx*d, py = y - vy*d;
                        if (wake.band == Moci_ExcelsiorBand.SPLIT) {
                            pen.glow(px, py, vx, vy, 2.2f, 12.5f, wake.core, 1.12f*a);
                        }
                        pen.glow(px, py, vx, vy, 17, 4, wake.fringe, .67f*a);
                        pen.glow(px, py, vx, vy, 8, 1.75f, wake.core, a);
                        pen.glow(px, py, vx, vy, 1.75f, 8, wake.core, .8f*a);
                    }
                }
                case HELIX -> {
                    pen.glow(x-14*vx, y-14*vy, vx, vy, 37, 15, wake.fringe, .46f);
                    pen.glow(x-12*vx, y-12*vy, vx, vy, 17, 7, wake.core, .65f);
                }
                case ARC -> {
                    float flicker = .84f + .16f*sin((int)(t*29)*4f);
                    pen.glow(x-4*vx, y-4*vy, vx, vy, 35, 1.9f, wake.core, flicker);
                    pen.glow(x-4*vx, y-4*vy, vx, vy, 1.9f, 25, wake.core, flicker);
                    pen.glow(x-4*vx, y-4*vy, vx, vy, 26, 23, wake.fringe, .38f);
                }
                case SURGE -> {
                    pen.glow(x-13*vx, y-13*vy, vx, vy, 45, 23, wake.fringe, .52f);
                    for (int j = 0; j < 3; j++) {
                        pen.reset();
                        for (int i = 0; i <= 20; i++) {
                            float u = i*.05f, d = Math.min(travel, 104)*u;
                            float theta = 7*u - 14*t + j*(TWO_PI/3f);
                            float side = (5+7*u)*sin(theta) + (random((int)(25*t)*557+i*17+j*139)-.5f)*6;
                            pen.point(x-vx*d-vy*side, y-vy*d+vx*side, 1.3f+.6f*cos(theta),
                                    smooth(u*12)*smooth((1-u)*4)*(.7f+.3f*cos(theta)));
                        }
                        pen.stroke(wake.fringe, 3.1f, .44f);
                        pen.stroke(wake.core, .85f, .89f);
                    }
                }
                default -> { }
            }
        } finally { pen.end(); }
    }

    /** 不持有弹体、武器或发射舰。环形缓冲区只保存真实经过的点，独立于镜头和弹丸亮度。 */
    private static final class Wake extends Moci_ProjectileVisuals.Effect {
        static final int CAPACITY = 128;
        private static final int MASK = CAPACITY - 1;
        final Moci_ExcelsiorBand band;
        final Color fringe, core, tail;
        final Moci_VisualStrip pen;
        final float step, invStep, invLife, lifetime;
        final float[] x = new float[CAPACITY], y = new float[CAPACITY], birth = new float[CAPACITY],
                tx = new float[CAPACITY], ty = new float[CAPACITY], distance = new float[CAPACITY],
                light = new float[CAPACITY], age = new float[CAPACITY], intensity = new float[CAPACITY];
        final Vector2f middle;
        float time;
        boolean released;
        int first, count;

        Wake(Moci_ExcelsiorBand band, Moci_VisualStrip pen, Vector2f start, float life) {
            this.band = band;
            this.pen = pen;
            fringe = band.color(false);
            core = band.core(false);
            tail = band.tail(false);
            middle = new Vector2f(start);
            layer = CombatEngineLayers.CONTRAILS_LAYER;
            step = switch (band) {
                case SPLIT -> 4;
                case HELIX -> 5;
                case ARC -> 10;
                case SURGE -> 7;
                default -> 6;
            };
            invStep = 1f / step;
            invLife = 1f / life;
            // 03 火星稍迟散尽，仍短于 04 主迹。05 的尾环保留原来的 672 单位。
            lifetime = switch (band) {
                case HELIX -> life * 1.09f;
                case SURGE -> life * (672f / 512f);
                default -> life;
            };
        }

        void clear() { first = count = 0; }

        void sample(float px, float py, float ux, float uy, float d, float born, float alpha) {
            int i = (first + count) & MASK;
            if (count == CAPACITY) first = (first+1) & MASK;
            else count++;
            x[i] = px; y[i] = py; tx[i] = ux; ty[i] = uy;
            distance[i] = d; birth[i] = born;
            light[i] = alpha * smooth(.03f*d);
        }

        @Override public void advance(float amount) {
            time += amount;
            while (count > 0 && time - birth[first] >= lifetime) {
                first = (first + 1) & MASK;
                count--;
            }
        }

        @Override public boolean isExpired() { return released && count == 0; }
        @Override public Vector2f center() {
            int i = (first + count/2) & MASK;
            middle.set(x[i], y[i]);
            return middle;
        }
        @Override public float getRenderRadius() { return step*count + 85f; }

        void point(int i, float normal, float width, float alpha) {
            pen.point(x[i]-ty[i]*normal, y[i]+tx[i]*normal, width, alpha);
        }

        @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
            if (count == 0 || viewport.getAlphaMult() <= .002f) return;
            pen.begin(viewport.getAlphaMult());
            try {
                pen.reset();
                for (int j = 0; j < count; j++) {
                    int i = (first+j)&MASK;
                    float a = time-birth[i];
                    age[i] = a;
                    intensity[i] = light[i]*smooth(a*68)*smooth(1-a*invLife);
                    point(i, 0, 2.2f+band.ordinal()*.17f, intensity[i]);
                }
                pen.stroke(tail, 3.6f, .24f);
                pen.stroke(fringe, 1.38f, .59f);
                pen.stroke(core, .55f, .6f);
                switch (band) {
                    case SPLIT -> helix();
                    case HELIX -> comet();
                    case ARC -> lance();
                    case SURGE -> magnum();
                    default -> { }
                }
            } finally { pen.end(); }
        }

        private void helix() {
            for (int arm = 0; arm < 4; arm++) {
                pen.reset();
                for (int j = 0; j < count; j++) {
                    int i = (first+j)&MASK;
                    float theta = distance[i]*.049f-8*birth[i]+arm*(TWO_PI*.25f);
                    float z = .5f+.5f*cos(theta), r = 2+11*smooth(age[i]*4.6f);
                    point(i, r*sin(theta), 1.1f+1.3f*z, intensity[i]*(.2f+.8f*z));
                }
                pen.stroke(tail, 3.4f, .35f);
                pen.stroke(fringe, 1.33f, .78f);
                pen.stroke(core, .52f, .46f);
            }
            for (int j = 6; j < count; j++) {
                int i = (first+j)&MASK;
                if (index(i)%23 != 16 || age[i] >= .155f) continue;
                pen.reset();
                for (int m = 0; m <= 6; m++) {
                    int h = (i-m)&MASK;
                    point(h, 10*(random(index(i)*71+m+(int)(age[i]*25)*23)-.5f), 1.04f,
                            intensity[i]*smooth(1-age[i]*(1f/.155f)));
                }
                pen.stroke(fringe, 3, .51f);
                pen.stroke(core, .88f, .76f);
            }
        }

        private void comet() {
            for (int arm = 0; arm < 8; arm++) {
                pen.reset();
                for (int j = 0; j < count; j++) {
                    int i = (first+j)&MASK;
                    if (age[i] * invLife >= 1f) continue;
                    float p = distance[i]*(.032f+.003f*arm) - age[i]*(11+arm)+arm*2.41f;
                    float r = sin(p+.61f*sin(.11f*distance[i]+2*arm)), h = cos(1.32f*p+.047f*distance[i]);
                    float side = arm*(1f/7f)-.5f;
                    float offset = side*9+(5*r+2*h+side*15)*smooth(age[i]*9);
                    point(i, offset, (3.2f+1.55f*r+1.1f*h)*(1-.32f*age[i]*invLife),
                            intensity[i]*(.51f+.26f*r+.17f*h));
                }
                pen.stroke(tail, 3.35f, .26f);
                pen.stroke(fringe, 1.45f, .63f);
                pen.stroke(core, .54f, .38f);
            }
            for (int j = 0; j < count; j++) {
                int i = (first+j)&MASK, id = index(i);
                float life = lifetime*(.57f+.43f*random(id+52)), t = age[i];
                if (t >= life) continue;
                float a = light[i]*smooth(t*68)*smooth(1-t/life);
                float side = (random(id+77)>.5f?1:-1)*(1.7f+(1-(float)Math.exp(-3.1f*t))*(7+39*random(id+18)));
                float along = (random(id+9)-.4f)*32*t, r = .68f+1.48f*random(id+83);
                float px = x[i]+tx[i]*along-ty[i]*side, py = y[i]+ty[i]*along+tx[i]*side;
                pen.glow(px, py, tx[i], ty[i], r*2.7f, r*2.1f, fringe, .46f*a);
                pen.glow(px, py, tx[i], ty[i], r*1.3f, r, core, a);
            }
        }

        private float bolt(int i) {
            int id = index(i);
            float slow = random(id+(int)(age[i]*8)*783), fast = random(id*71+(int)(age[i]*29)*37);
            return (.76f*(slow-.5f)+.48f*(fast-.5f))*(6+34*smooth(age[i]*6+.15f));
        }

        private void lance() {
            pen.reset();
            for (int j = 0; j < count; j++) {
                int i = (first+j)&MASK;
                point(i, bolt(i), 1.88f, intensity[i]);
            }
            pen.stroke(tail, 6, .31f);
            pen.stroke(fringe, 2.76f, .73f);
            pen.stroke(core, 1.13f, 1.04f);
            for (int j = 0; j < count; j++) {
                int i = (first+j)&MASK, id = index(i);
                if (id%5 != 0 || distance[i]<36) continue;
                int n = id/5;
                float side = random(n+164)>.5f?1:-1, base = bolt(i);
                pen.reset();
                point(i, base, 1.88f, intensity[i]);
                for (int m = 1; m <= 5; m++) {
                    float d = m*(4+2*random(n));
                    float offset = base+side*(m*(2+3*random(n+91))+(random(n*37+m+(int)(age[i]*16)*47)-.5f)*8);
                    pen.point(x[i]-tx[i]*d-ty[i]*offset, y[i]-ty[i]*d+tx[i]*offset,
                            1.35f-.17f*m, intensity[i]*(1-.16f*m));
                }
                pen.stroke(fringe, 3.2f, .7f);
                pen.stroke(core, .95f, 1f);
            }
        }

        private void magnum() {
            for (int arm = 0; arm < 3; arm++) {
                pen.reset();
                for (int j = 0; j < count; j++) {
                    int i = (first+j)&MASK;
                    float p = distance[i]*.051f+arm*(TWO_PI/3f);
                    float side = (4+10*smooth(age[i]*6))*sin(p)
                            +(random(index(i)*17+37*arm+(int)(age[i]*24)*19)-.5f)*7;
                    point(i, side, 1.9f+.55f*cos(p), intensity[i]*(.69f+.28f*cos(p)));
                }
                pen.stroke(tail, 5.1f, .29f);
                pen.stroke(fringe, 2.1f, .78f);
                pen.stroke(core, .65f, .72f);
            }
            for (int j = 0; j < count; j++) {
                int i = (first+j)&MASK;
                if (index(i)%17 != 7) continue;
                float r = 3+31*(1-(float)Math.exp(-4.9f*age[i]));
                float a = light[i]*smooth(68*age[i])*smooth(1-age[i]/lifetime);
                pen.reset();
                for (int m = 0; m <= 36; m++) {
                    float theta = m*(TWO_PI/36f), d = cos(theta)*r*.27f, side = sin(theta)*r;
                    pen.point(x[i]+tx[i]*d-ty[i]*side, y[i]+ty[i]*d+tx[i]*side,
                            1.9f-.8f*age[i], a*(.58f+.42f*cos(theta)));
                }
                pen.stroke(fringe, 3.1f, .48f);
                pen.stroke(fringe, 1.36f, .81f);
                pen.stroke(core, .54f, .69f);
            }
        }

        private int index(int i) { return Math.round(distance[i] * invStep); }
    }

    private static float clamp(float x) { return Math.max(0f, Math.min(1f, x)); }
    private static float smooth(float x) { x = clamp(x); return x*x*(3-2*x); }
    private static float sin(float x) { return (float) Math.sin(x); }
    private static float cos(float x) { return (float) Math.cos(x); }
    private static float random(int n) {
        int x = (n+717)*0x45d9f3b;
        x = (x^(x>>>16))*0x45d9f3b;
        return ((x^(x>>>16))>>>8)*(1f/16777216f);
    }
}
