package data.scripts.combat;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

import java.awt.Color;

/** 战斗线程复用的加法光带画笔，宽度为中线到边缘的世界距离。 */
public final class Moci_VisualStrip {
    private static final float[] COS = new float[17], SIN = new float[17];
    static {
        for (int i = 0; i <= 16; i++) {
            COS[i] = (float) Math.cos(i * Math.PI * .125);
            SIN[i] = (float) Math.sin(i * Math.PI * .125);
        }
    }

    private final float[] x, y, w, a;
    private int n, program, texture;
    private float gain;

    public Moci_VisualStrip(int capacity) {
        x = new float[capacity];
        y = new float[capacity];
        w = new float[capacity];
        a = new float[capacity];
    }

    public void begin(float opacity) {
        gain = opacity;
        program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        texture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_TEXTURE_BIT | GL11.GL_LIGHTING_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glShadeModel(GL11.GL_SMOOTH);
    }

    public void end() {
        GL11.glPopAttrib();
        GL13.glActiveTexture(texture);
        GL20.glUseProgram(program);
    }

    public void reset() { n = 0; }

    public void point(float px, float py, float width, float brightness) {
        x[n] = px;
        y[n] = py;
        w[n] = width;
        a[n++] = brightness;
    }

    public void stroke(Color color, float scale, float intensity) {
        if (n < 2) return;
        float r = color.getRed() * (1f / 255f), g = color.getGreen() * (1f / 255f), b = color.getBlue() * (1f / 255f);
        float light = intensity * gain;
        for (int side = -1; side <= 1; side += 2) {
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            try {
                for (int i = 0; i < n; i++) {
                    int prev = Math.max(0, i - 1), next = Math.min(n - 1, i + 1);
                    float dx = x[next] - x[prev], dy = y[next] - y[prev];
                    float d = side * w[i] * scale / (float) Math.sqrt(dx*dx + dy*dy + .000001f);
                    GL11.glColor4f(r, g, b, a[i] * light);
                    GL11.glVertex2f(x[i], y[i]);
                    GL11.glColor4f(r, g, b, 0);
                    GL11.glVertex2f(x[i] - dy*d, y[i] + dx*d);
                }
            } finally { GL11.glEnd(); }
        }
    }

    /** 旋转椭圆光斑。ux、uy 是弹道或光斑长轴的单位向量。 */
    public void glow(float cx, float cy, float ux, float uy, float rx, float ry, Color color, float intensity) {
        if (intensity * gain < .003f) return;
        float r = color.getRed() * (1f / 255f), g = color.getGreen() * (1f / 255f), b = color.getBlue() * (1f / 255f);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        try {
            GL11.glColor4f(r, g, b, intensity * gain);
            GL11.glVertex2f(cx, cy);
            GL11.glColor4f(r, g, b, 0);
            for (int i = 0; i <= 16; i++) {
                float u = rx * COS[i], v = ry * SIN[i];
                GL11.glVertex2f(cx + ux*u - uy*v, cy + uy*u + ux*v);
            }
        } finally { GL11.glEnd(); }
    }
}
