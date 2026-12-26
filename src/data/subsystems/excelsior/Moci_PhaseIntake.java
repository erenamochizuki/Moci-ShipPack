package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.BeamAPI;
import data.scripts.combat.Moci_VisualStrip;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/** 相位吸收的双股能流。由现有舰体灯光层绘制，接触点在世界轴上相对舰心记录。 */
final class Moci_PhaseIntake {
    private static final Color ICE = new Color(203, 248, 255);
    private static final Color VIOLET = new Color(142, 79, 255);
    private static final Color BLUE = new Color(55, 161, 255);
    private static final float TAU = 6.2831853f;
    private final Moci_VisualStrip pen = new Moci_VisualStrip(17);
    // 限制同屏叠光和绘制量。所有光束的碰撞与补能均在绘制之前独立结算。
    private final Contact[] contacts = new Contact[6];

    private static final class Contact {
        BeamAPI beam;
        float x, y, dx, dy, radius, power, fade;
        Color color;
    }

    void contact(Vector2f center, BeamAPI beam, float x, float y, float dx, float dy) {
        Contact slot = null;
        for (int i = 0; i < contacts.length; i++) {
            Contact c = contacts[i];
            if (c == null) {
                if (slot == null || slot.fade > 0f) contacts[i] = slot = new Contact();
                break;
            }
            if (c.beam == beam) {
                slot = c;
                break;
            }
            if (slot == null || slot.fade > c.fade) slot = c;
        }
        if (slot == null || slot.beam != beam && slot.fade > .8f) return;
        slot.beam = beam;
        slot.x = x - center.x;
        slot.y = y - center.y;
        slot.dx = dx;
        slot.dy = dy;
        slot.radius = Math.min(22f, 9f + beam.getWidth() * .5f);
        slot.power = Math.min(1f, beam.getBrightness());
        slot.color = beam.getFringeColor() == null ? BLUE : beam.getFringeColor();
        slot.fade = 1f;
    }

    void advance(float dt, boolean phased) {
        for (Contact c : contacts) {
            if (c == null) break;
            c.fade = phased ? Math.max(0f, c.fade - dt * 6f) : 0f;
            if (c.fade <= 0f) c.beam = null;
        }
    }

    void draw(Vector2f center, float time, float alpha) {
        float power = 0f;
        for (Contact c : contacts) {
            if (c == null) break;
            power = Math.max(power, c.fade * c.power);
        }
        if (power <= 0f) return;
        pen.begin(alpha);
        try {
            for (Contact c : contacts) {
                if (c == null) break;
                if (c.fade > 0f) drawContact(center, c, time);
            }
            float r = 11f + 2f * (float) Math.sin(time * 25f);
            pen.glow(center.x, center.y, 1f, 0f, r, r, VIOLET, power * .85f);
            pen.glow(center.x, center.y, 1f, 0f, 4f, 4f, ICE, power);
        } finally {
            pen.end();
        }
    }

    private void drawContact(Vector2f center, Contact c, float time) {
        float x = center.x + c.x, y = center.y + c.y;
        float a = c.fade * c.power, r = c.radius;
        pen.glow(x, y, c.dx, c.dy, r * 1.4f, r * 1.7f, c.color, .68f * a);
        pen.glow(x, y, c.dx, c.dy, r * .36f, r, ICE, a);
        // 两股弧光沿轮廓到反应堆收束。亮节向内行进，退相立即熄灭。
        float inv = 1f / (float) Math.sqrt(1f + c.x*c.x + c.y*c.y);
        for (int side = -1; side <= 1; side += 2) {
            pen.reset();
            for (int i = 0; i <= 16; i++) {
                float t = i * .0625f;
                float wave = (float) Math.sin(t * TAU - time * 15f);
                float bend = side * (1f + .24f * wave) * r * 2.8f * t * (1f - t) * inv;
                float pulse = .62f + .38f * (float) Math.cos(t * TAU * 2f - time * 26f);
                pen.point(x - c.x*t - c.y*bend, y - c.y*t + c.x*bend, 1f + 1.1f*pulse, pulse);
            }
            pen.stroke(VIOLET, 3.6f, a*.9f);
            pen.stroke(side < 0 ? c.color : ICE, 1f, a);
        }
    }
}
