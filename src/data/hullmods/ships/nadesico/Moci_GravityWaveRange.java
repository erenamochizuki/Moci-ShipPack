package data.hullmods.ships.nadesico;

import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.ViewportAPI;
import data.hullmods.Moci_GravityReceiver;
import org.lwjgl.util.vector.Vector2f;

import static org.lwjgl.opengl.GL11.*;

/** 重力波的实际接收边界。细线固定在判定半径，只有内侧余光和沿线波峰在动。 */
public final class Moci_GravityWaveRange {
    private static final int STEPS = 768;
    private static final float[] X = new float[STEPS + 1];
    private static final float[] Y = new float[STEPS + 1];
    static {
        for (int i = 0; i <= STEPS; i++) {
            double angle = Math.PI * 2 * i / STEPS;
            X[i] = (float) Math.cos(angle);
            Y[i] = (float) Math.sin(angle);
        }
    }

    // 每个舰级只有标准和衰减两种距离，同型接收机再多也只画一次。
    private final float[] ranges = new float[HullSize.values().length * 2];
    private int count;

    public void clearRanges() {
        count = 0;
    }

    public void addRange(float range) {
        for (int i = 0; i < count; i++) if (ranges[i] == range) return;
        ranges[count++] = range;
    }

    public void render(ViewportAPI view, Vector2f center, float personalRange, float time) {
        float pixel = view.convertScreenWidthToWorldWidth(1f);
        float alpha = view.getAlphaMult();
        if (pixel <= 0f || alpha <= 0f) return;
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT | GL_LIGHTING_BIT);
        try {
            glDisable(GL_TEXTURE_2D);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glShadeModel(GL_SMOOTH);
            if (personalRange > 0f || count == 0) {
                float radius = personalRange > 0f ? personalRange : Moci_GravityReceiver.FIGHTER_RANGE;
                ring(view, center, radius, pixel, alpha, time);
            } else {
                for (int i = 0; i < count; i++) {
                    ring(view, center, ranges[i], pixel, count == 1 ? alpha : alpha * .72f, time);
                }
            }
        } finally {
            glPopAttrib();
        }
    }

    private static void ring(ViewportAPI view, Vector2f c, float r, float px, float alpha, float time) {
        if (!view.isNearViewport(c, r + px * 2f)) return;
        float x = Math.abs(c.x - view.getCenter().x) + view.getVisibleWidth() * .5f;
        float y = Math.abs(c.y - view.getCenter().y) + view.getVisibleHeight() * .5f;
        float inner = r - 10f * px;
        if (inner > 0f && x * x + y * y < inner * inner) return; // 整个视口都在圈内

        int step = r < 500f * px ? 4 : (r < 1800f * px ? 2 : 1);
        float phase = time * .85f + r * .002f;
        float cos = (float) Math.cos(phase), sin = (float) Math.sin(phase);
        // 四段很短的流光掠过圆周，姿态不随天线舰自转。
        for (int band = 0; band < 3; band++) {
            float from = band == 0 ? inner : band == 1 ? r - 1.35f * px : r;
            float to = band == 0 ? r - 1.35f * px : band == 1 ? r : r + 1.1f * px;
            glBegin(GL_TRIANGLE_STRIP);
            for (int i = 0; i <= STEPS; i += step) {
                int k = (i * 4) % STEPS;
                float wave = Math.max(0f, X[k] * cos + Y[k] * sin);
                wave *= wave;
                wave *= wave;
                wave *= wave;
                float a = alpha * (.55f + .39f * wave);
                glColor4f(.26f, .85f, 1f, band == 0 ? 0f : band == 1 ? .16f * a : a);
                glVertex2f(c.x + X[i] * from, c.y + Y[i] * from);
                glColor4f(.34f, .93f, 1f, band == 0 ? .16f * a : band == 1 ? a : 0f);
                glVertex2f(c.x + X[i] * to, c.y + Y[i] * to);
            }
            glEnd();
        }

        // 朝内的小刻度标出覆盖侧，近看只露出一小段圆弧时也能分清内外。
        glBegin(GL_TRIANGLES);
        glColor4f(.59f, .98f, 1f, .72f * alpha);
        for (int i = 0; i < STEPS; i += STEPS / 24) {
            float dx = X[i], dy = Y[i];
            float length = (i % (STEPS / 4) == 0 ? 9f : 4.5f) * px;
            float half = length * .34f;
            float tx = c.x + dx * r, ty = c.y + dy * r;
            glVertex2f(tx - half * dy, ty + half * dx);
            glVertex2f(tx + half * dy, ty - half * dx);
            glVertex2f(tx - length * dx, ty - length * dy);
        }
        glEnd();
    }
}
