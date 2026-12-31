package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static xi.arsenal.XiSaberMotion.*;

/** Only the left arm is replaced. The right-hand rifle always uses its native barrel and fire point. */
final class XiSaberRenderer extends BaseCombatLayeredRenderingPlugin {
    private final XiSaber pair;
    private final ShipAPI ship;
    private final SaberOcclusion mask;
    private final Parts left = new Parts("left");
    private final SpriteAPI blade = Global.getSettings().getSprite("fx", "moci_rx105_saber_blade");
    private final Vector2f root = new Vector2f();
    private float alpha;

    private static final class Parts {
        final SpriteAPI forearm, wrist, hilt;
        Parts(String side) {
            String key = "moci_rx105_arm_" + side;
            forearm = Global.getSettings().getSprite("fx", key + "_forearm");
            wrist = Global.getSettings().getSprite("fx", key + "_wrist");
            hilt = Global.getSettings().getSprite("fx", key + "_saber");
        }
    }

    XiSaberRenderer(XiSaber pair) {
        super(CombatEngineLayers.BELOW_INDICATORS_LAYER);
        this.pair = pair;
        ship = pair.ship;
        mask = new SaberOcclusion(pair.cover, ZetaRifleMount.slot(ship, "SHOULDER_L"),
                ZetaRifleMount.slot(ship, "SHOULDER_R"), ZetaRifleMount.slot(ship, "SHOULDER_L_UNDER"),
                ZetaRifleMount.slot(ship, "SHOULDER_R_UNDER"));
    }

    @Override public boolean isExpired() {
        return ship.wasRemoved() || !ship.isAlive() || ship.getCustomData().get(XiSaber.KEY) != pair;
    }
    @Override public float getRenderRadius() { return 360f; }
    @Override public void advance(float dt) { entity.getLocation().set(ship.getLocation()); }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (pair.swap <= 0 || isExpired() || ship.isDoNotRender() || ship.isPhased()
                || !Global.getCombatEngine().isAwareOf(0, ship)) return;
        alpha = ship.getCombinedAlphaMult() * viewport.getAlphaMult();
        mask.enabled(0, pair.shieldAttached());
        mask.begin();
        try {
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            var l = pair.left.displayed();
            arm(pair.left, left, l);
            // Both layers of each shoulder and the attached shield cover the core, glow and trail.
            glBlendFunc(GL_SRC_ALPHA, GL_ONE);
            blade.bindTexture();
            glBegin(GL_QUADS);
            try {
                exposure(pair.left, l);
            } finally {
                glEnd();
            }
            // Keep the green fringe visible against both white armour and a blue nebula.
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glColor4f(1f, 1f, 1f, alpha);
            glBegin(GL_QUADS);
            try {
                if (pair.left.extension > .001f) blades(pair.left, l);
            } finally {
                glEnd();
            }
        } finally {
            mask.end();
        }
    }

    private void arm(XiSaber.Hand hand, Parts parts, XiSaberSweep.Pose pose) {
        float angle = ship.getFacing() + hand.joint.arm();
        root.set(hand.arm.getLocation());
        translate(root, ship.getFacing(), hand.joint.forward(), 0f);
        part(parts.forearm, root, angle, 51f, 180f, 1f);
        part(parts.wrist, pose.grip(), pose.angle(), 59f, 140f, 1f);
        float grip = ease((hand.progress - .16f) * (1f / .17f));
        if (grip > 0f) part(parts.hilt, pose.grip(), pose.angle(), 59f, 140f, grip);
    }

    // The original 102 x 360 canvas uses anchors in top-left PNG pixels.
    private void part(SpriteAPI sprite, Vector2f at, float angle, float x, float y, float opacity) {
        double a = Math.toRadians(angle);
        sprite.bindTexture();
        glColor4f(1f, 1f, 1f, alpha * opacity);
        glBegin(GL_QUADS);
        try {
            quad(sprite, at, (float) Math.cos(a), (float) Math.sin(a), x, y - 360f, 102f, 360f, 1f);
        } finally {
            glEnd();
        }
    }

    private void exposure(XiSaber.Hand hand, XiSaberSweep.Pose pose) {
        if (hand.cutting()) {
            float shutter = Math.min(.068f, pair.time - hand.cut().start());
            Vector2f p = ship.getLocation(), v = ship.getVelocity();
            float travel = Math.abs(pose.angle() - hand.sample(pair.time - shutter, p.x, p.y, ship.getFacing()).angle());
            float density = Math.min(1f, travel * (1f / 28f));
            int count = Math.min(48, (int) Math.ceil(travel));
            if (count > 0) {
                float step = 1f / count;
                float worldTime = shutter / Math.max(.001f, ship.getMutableStats().getTimeMult().getModifiedValue());
                for (int i = count; i > 0; i--) {
                    float u = (i - .5f) * step, age = u * worldTime;
                    var past = hand.sample(pair.time - shutter * u, p.x - v.x * age, p.y - v.y * age,
                            ship.getFacing() - ship.getAngularVelocity() * age);
                    glColor4f(.28f, 1f, .82f, alpha * density * (1f - u * u) * 5.6f * step);
                    blades(hand, past, hand.projection(pair.time - shutter * u));
                }
            }
        }
    }

    private void blades(XiSaber.Hand hand, XiSaberSweep.Pose pose) {
        blades(hand, pose, hand.extension);
    }

    private void blades(XiSaber.Hand hand, XiSaberSweep.Pose pose, float extension) {
        double a = Math.toRadians(pose.angle());
        float c = (float) Math.cos(a), s = (float) Math.sin(a);
        float width = lerp(SaberSweep.IDLE_WIDTH, 1f, hand.level);
        edge(hand, pose.grip(), c, s, XiSaberSweep.FRONT * extension, 43f * width);
        edge(hand, pose.grip(), -c, -s, XiSaberSweep.REAR * extension, 32f * width);
    }

    private void edge(XiSaber.Hand hand, Vector2f grip, float c, float s, float reach, float width) {
        root.set(grip.x + c * XiSaberSweep.HALF_GRIP, grip.y + s * XiSaberSweep.HALF_GRIP);
        float visible = hand.level <= 0f ? reach : hand.sweep.visibleLength(root, c, s, reach);
        if (visible <= .1f) return;
        // Crop at the target without shortening the painted taper. The blade occupies y=5..175 from the base.
        float end = visible >= reach ? 1f : (5f + 170f * visible / reach) * (1f / 184f);
        float scale = reach * (1f / 170f);
        quad(blade, root, c, s, width * .5f, -5f * scale, width, 184f * scale, end);
    }

    private void quad(SpriteAPI image, Vector2f at, float c, float s,
                      float left, float back, float width, float height, float end) {
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1f : 0f, v = i >= 2 ? end : 0f;
            float forward = back + v * height, port = left - u * width;
            float x = at.x + c * forward - s * port, y = at.y + s * forward + c * port;
            glMultiTexCoord2f(GL_TEXTURE0, image.getTexX() + u * image.getTexWidth(),
                    image.getTexY() + v * image.getTexHeight());
            mask.coords(x, y);
            glVertex2f(x, y);
        }
    }
}
