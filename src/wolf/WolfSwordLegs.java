package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.io.IOException;
import org.lwjgl.util.vector.Vector2f;

/** 新狼王 PSD 的 0–8 号腿姿，以躯干原点 (215,154) 为髋座，左右在原图中线分开。 */
final class WolfSwordLegs {
    private static final float[] CENTER_Y = {32.5f, 30.5f, 26.5f, 20.5f, 13f, 3.5f, -5.5f, -16.5f, -21.5f};
    private final Side left, right;
    private final Vector2f previous = new Vector2f();
    private float facing;
    private boolean ready;

    WolfSwordLegs() throws IOException {
        left = new Side("left", -1);
        right = new Side("right", 1);
    }

    void reset() {
        ready = false;
        left.position = right.position = WolfTravelLegs.STANDING;
    }

    void advance(float dt, Vector2f center, float angle, WolfSwordTravel flight) {
        if (dt <= 0f) return;
        if (flight != null) {
            // 自由航行只随纵向受力同步屈伸。限速用于从挥砍收势过渡回来。
            float goal = WolfTravelLegs.STANDING + flight.brace;
            left.approach(goal, dt);
            right.approach(goal, dt);
        } else if (ready) {
            float turn = (float)Math.IEEEremainder(angle - facing, 360.0);
            double axis = Math.toRadians(facing + .5f * turn);
            float dx = center.x - previous.x, dy = center.y - previous.y;
            float forward = dy * (float)Math.cos(axis) - dx * (float)Math.sin(axis);
            // 两脚距髋轴各约 19 像素。转身时外脚前送、内脚后蹬，直线突进时同向伸展。
            float arc = 19f * (float)Math.toRadians(turn);
            float inverse = 1f / dt;
            float follow = (float)-Math.expm1(-dt * 17f);
            left.step((forward - arc) * inverse, dt, follow);
            right.step((forward + arc) * inverse, dt, follow);
        }
        previous.set(center);
        facing = angle;
        ready = true;
    }

    void draw(WolfArmorOutline outline, WolfClawBlur blur, int leftLeg, int rightLeg, Vector2f center,
              float[] world, Color tint, float alpha) {
        left.draw(outline, blur, leftLeg, center, world[leftLeg * 3 + 2], tint, alpha);
        right.draw(outline, blur, rightLeg, center, world[rightLeg * 3 + 2], tint, alpha);
    }

    private static final class Side {
        final SpriteAPI[] sprites = new SpriteAPI[CENTER_Y.length];
        final String[] paths = new String[CENTER_Y.length];
        final int side;
        float position = WolfTravelLegs.STANDING;

        Side(String name, int side) throws IOException {
            this.side = side;
            for (int i = 0; i < sprites.length; i++) {
                paths[i] = WolfSwordClip.ROOT + "legs/" + name + "0" + i + ".png";
                Global.getSettings().loadTexture(paths[i]);
                sprites[i] = Global.getSettings().getSprite(paths[i]);
            }
        }

        void step(float speed, float dt, float follow) {
            float goal = WolfTravelLegs.STANDING + 4f * (float)Math.tanh(speed * (1f / 285f));
            approach(position + (goal - position) * follow, dt);
        }

        void approach(float goal, float dt) {
            float limit = dt * 21f;
            position += Math.max(-limit, Math.min(limit, goal - position));
        }

        void draw(WolfArmorOutline outline, WolfClawBlur blur, int part, Vector2f center,
                  float angle, Color tint, float alpha) {
            double axis = Math.toRadians(angle);
            float cos = (float)Math.cos(axis), sin = (float)Math.sin(axis);
            int low = (int)position;
            int high = Math.min(low + 1, sprites.length - 1);
            float u = position - low;
            float centerY = CENTER_Y[low] + (CENTER_Y[high] - CENTER_Y[low]) * u;
            // 03–05 的脚尖都在图像顶端。按脚尖对齐裁切高度不同的相邻帧，消除制动重影。
            float heightDelta = low == 3 || low == 4 ? sprites[high].getHeight() - sprites[low].getHeight() : 0f;
            int solid = Math.round(position);
            float fade = Math.max(0f, Math.min(1f, (u - .28f) * (1f / .44f)));
            fade = fade * fade * (3f - 2f * fade);
            for (int i = low; i <= high; i++) {
                if (outline != null && i != solid) continue;
                SpriteAPI sprite = sprites[i];
                float x = side * sprite.getWidth() * .5f;
                float y = centerY + .5f * heightDelta * (i == low ? u : u - 1f);
                float wx = center.x + cos * x - sin * y;
                float wy = center.y + sin * x + cos * y;
                if (outline != null) {
                    outline.addWorld(paths[i], sprite, wx, wy, angle);
                    continue;
                }
                float opacity = alpha * (i == low ? 1f - fade : fade);
                if (opacity < .005f) continue;
                sprite.setAngle(angle);
                sprite.setColor(tint);
                sprite.setAlphaMult(opacity);
                if (i != solid || !blur.drawOffset(sprite, part, x, y, 0f, 1f, tint, opacity))
                    sprite.renderAtCenter(wx, wy);
            }
        }
    }
}
