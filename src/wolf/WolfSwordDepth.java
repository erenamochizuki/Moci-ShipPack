package wolf;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.util.ArrayList;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** 将整把剑和它的曝光轨迹放在外舷与上层装甲之间。 */
final class WolfSwordDepth {
    private static final int SHELL = 0x20, ARMOR = 0x40;
    private static final float WINDOW = 225f;
    private final ArrayList<ShipAPI> hulls = new ArrayList<>();
    private final ArrayList<ShipAPI> shields = new ArrayList<>();
    private ViewportAPI view;

    void clear() {
        hulls.clear();
        shields.clear();
    }

    boolean active() { return !hulls.isEmpty() || !shields.isEmpty(); }

    void update(CombatEngineAPI engine, ShipAPI owner, Vector2f edge, Vector2f tip) {
        clear();
        view = engine.getViewport();
        var ships = engine.getShipGrid().getCheckIterator(edge, 460f, 460f);
        while (ships.hasNext()) {
            if (!(ships.next() instanceof ShipAPI ship) || !WolfAim.solidEnemy(owner, ship)
                    || ship.isDoNotRender() || ship.isDoNotRenderSprite()) continue;
            float dx = tip.x - ship.getLocation().x, dy = tip.y - ship.getLocation().y;
            float range = ship.getCollisionRadius() + 230f;
            if (dx * dx + dy * dy <= range * range) hulls.add(ship);
            ShieldAPI field = ship.getShield();
            if (field == null || !field.isOn() || field.isSkipRendering() || field.getActiveArc() <= .1f) continue;
            dx = tip.x - field.getLocation().x;
            dy = tip.y - field.getLocation().y;
            range = field.getRadius() + 155f;
            if (dx * dx + dy * dy <= range * range && !WolfShieldRip.film(ship)) shields.add(ship);
        }
    }

    // 限制持剑进身的径向分量，保留沿盾弧横切的速度。超出的位移不在下一帧追回。
    void limitDrive(Vector2f pos, Vector2f tip, Vector2f velocity, Vector2f origin, float dt) {
        if (shields.isEmpty()) return;
        float blade = (float)Math.hypot(tip.x - pos.x, tip.y - pos.y);
        for (ShipAPI ship : shields) {
            ShieldAPI field = ship.getShield();
            Vector2f center = field.getLocation();
            float dx = pos.x - center.x, dy = pos.y - center.y;
            float radius = field.getRadius();
            if (dx * dx + dy * dy <= radius * radius || (!field.isWithinArc(pos) && !field.isWithinArc(tip))) continue;
            float distance = (float)Math.hypot(dx, dy);
            if (distance > radius + blade + 70f) continue;
            float inverse = 1f / distance;
            float nx = dx * inverse, ny = dy * inverse;
            // 背向盾面收剑时不施加径向修正。
            if ((tip.x - pos.x) * nx + (tip.y - pos.y) * ny >= 0f) continue;
            float depth = Math.min(62f, radius * .35f);
            float clearance = distance - radius - blade + depth;
            float travel = ((velocity.x - ship.getVelocity().x) * nx
                    + (velocity.y - ship.getVelocity().y) * ny) * dt;
            float lost = Math.min(dt * 260f, -clearance) - travel;
            if (lost <= 0f) continue;
            origin.translate(nx * lost, ny * lost);
            float correction = lost / dt;
            velocity.translate(nx * correction, ny * correction);
        }
    }

    void push() {
        glPushAttrib(GL_COLOR_BUFFER_BIT | GL_STENCIL_BUFFER_BIT | GL_ENABLE_BIT |
                GL_SCISSOR_BIT | GL_CURRENT_BIT | GL_TEXTURE_BIT);
    }

    void mask(float x, float y, ShipAPI owner) {
        // 限定到剑身与快门覆盖区域，模板的其他位留给战斗渲染器。
        int left = (int)Math.floor(view.convertWorldXtoScreenX(x - WINDOW));
        int bottom = (int)Math.floor(view.convertWorldYtoScreenY(y - WINDOW));
        int width = (int)Math.ceil(view.convertWorldXtoScreenX(x + WINDOW)) - left;
        int height = (int)Math.ceil(view.convertWorldYtoScreenY(y + WINDOW)) - bottom;
        glEnable(GL_SCISSOR_TEST);
        glScissor(left, bottom, width, height);
        glEnable(GL_STENCIL_TEST);
        glStencilMask(ARMOR);
        glClearStencil(0);
        glClear(GL_STENCIL_BUFFER_BIT);
        glColorMask(false, false, false, false);
        glEnable(GL_ALPHA_TEST);
        glAlphaFunc(GL_GREATER, .12f);
        glStencilOp(GL_KEEP, GL_KEEP, GL_REPLACE);
        for (ShipAPI ship : hulls) cover(ship, owner.getLocation());
        glDisable(GL_ALPHA_TEST);
        glColorMask(true, true, true, true);
        glStencilMask(0);
        glStencilFunc(GL_EQUAL, 0, ARMOR);
        glStencilOp(GL_KEEP, GL_KEEP, GL_KEEP);
    }

    private void cover(ShipAPI ship, Vector2f from) {
        SpriteAPI body = ship.getSpriteAPI();
        Vector2f p = ship.getLocation();
        float dx = p.x - from.x, dy = p.y - from.y;
        // 单张船壳贴图没有高度信息。取真实轮廓与向内偏移轮廓的交集模拟上甲板，
        // 保留近侧外舷，孔隙及舰体外面的剑身仍按原图显示。
        float inset = Math.min(21f, ship.getCollisionRadius() * .16f);
        float scale = inset / Math.max(1f, (float)Math.hypot(dx, dy));
        glStencilMask(SHELL);
        glClear(GL_STENCIL_BUFFER_BIT);
        glStencilFunc(GL_ALWAYS, SHELL, SHELL);
        stamp(body, p.x, p.y, ship.getFacing());
        glStencilMask(ARMOR);
        glStencilFunc(GL_EQUAL, SHELL | ARMOR, SHELL);
        stamp(body, p.x + dx * scale, p.y + dy * scale, ship.getFacing());

        if (ship.isDoNotRenderWeapons()) return;
        glStencilFunc(GL_ALWAYS, ARMOR, ARMOR);
        for (WeaponAPI weapon : ship.getAllWeapons()) {
            if (weapon.getSlot().isHidden()) continue;
            Vector2f mount = weapon.getLocation();
            stamp(weapon.getSprite(), mount.x, mount.y, weapon.getCurrAngle());
            stamp(weapon.getBarrelSpriteAPI(), mount.x, mount.y, weapon.getCurrAngle());
        }
    }

    private static void stamp(SpriteAPI sprite, float x, float y, float facing) {
        if (sprite == null || sprite.getWidth() <= 0f || sprite.getAlphaMult() <= 0f) return;
        float old = sprite.getAngle();
        try {
            sprite.setAngle(facing - 90f);
            sprite.renderAtCenter(x, y);
        } finally {
            sprite.setAngle(old);
        }
    }

    // 船壳遮挡完成后复用 SHELL 位，只在可见的实刃上还原盾色和盾弧。
    void markBlade() {
        if (shields.isEmpty()) return;
        glStencilMask(SHELL);
        glClear(GL_STENCIL_BUFFER_BIT);
        glStencilFunc(GL_EQUAL, SHELL, ARMOR);
        glStencilOp(GL_KEEP, GL_KEEP, GL_REPLACE);
        glEnable(GL_ALPHA_TEST);
        glAlphaFunc(GL_GREATER, .08f);
    }

    void overlay(float alpha) {
        if (shields.isEmpty()) return;
        glStencilMask(0);
        glStencilFunc(GL_EQUAL, SHELL, SHELL);
        glDisable(GL_ALPHA_TEST);
        glDisable(GL_TEXTURE_2D);
        glDisable(GL_CULL_FACE);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        for (ShipAPI ship : shields) {
            ShieldAPI field = ship.getShield();
            if (field == null || !field.isOn() || field.isSkipRendering()) continue;
            float arc = field.getActiveArc();
            if (arc <= .1f) continue;
            Vector2f center = field.getLocation();
            float radius = field.getRadius();
            double start = Math.toRadians(field.getFacing() - arc * .5f);
            int steps = Math.max(1, (int)Math.ceil(arc * .25f));
            double step = Math.toRadians(arc) / steps;
            var face = field.getInnerColor();
            var rim = field.getRingColor();
            float inner = Math.max(0f, radius - 3.5f);
            glBegin(GL_TRIANGLE_FAN);
            glColor4f(face.getRed() * (1f / 255f), face.getGreen() * (1f / 255f),
                    face.getBlue() * (1f / 255f), .23f * alpha);
            glVertex2f(center.x, center.y);
            for (int i = 0; i <= steps; i++) {
                double angle = start + i * step;
                glVertex2f(center.x + inner * (float)Math.cos(angle), center.y + inner * (float)Math.sin(angle));
            }
            glEnd();
            // 用窄渐变接上原生亮边，颜色和弧度都取自当前护盾。
            float red = rim.getRed() * (1f / 255f);
            float green = rim.getGreen() * (1f / 255f);
            float blue = rim.getBlue() * (1f / 255f);
            for (int side = 0; side < 2; side++) {
                float outer = side == 0 ? inner : radius + 1.6f;
                glBegin(GL_QUAD_STRIP);
                for (int i = 0; i <= steps; i++) {
                    double angle = start + i * step;
                    float c = (float)Math.cos(angle), s = (float)Math.sin(angle);
                    glColor4f(red, green, blue, .78f * alpha);
                    glVertex2f(center.x + radius * c, center.y + radius * s);
                    glColor4f(red, green, blue, 0f);
                    glVertex2f(center.x + outer * c, center.y + outer * s);
                }
                glEnd();
            }
        }
    }

    void end() {
        glStencilMask(SHELL | ARMOR);
        glClear(GL_STENCIL_BUFFER_BIT);
        glPopAttrib();
    }
}
