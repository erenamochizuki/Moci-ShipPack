package data.scripts.visual;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.scripts.weapons.mech.vaisaga.Moci_VaisagaCombat;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL11.*;

/** 每场战斗一个绘制器，肩后挂边随舰体和上身转动，布面只作视觉表现。 */
public final class Moci_CloakClothRenderer extends BaseCombatLayeredRenderingPlugin {
    private static final String KEY = "moci.vaisaga.cloth";
    private static final float REACH = 270f;
    private final CombatEngineAPI engine;
    private final Moci_CloakMesh mesh = new Moci_CloakMesh();
    private final List<Cloak> cloaks = new ArrayList<>();
    private final SpriteAPI hem = Global.getSettings().getSprite("mociVaisaga", "hem");
    private final float radius;

    private Moci_CloakClothRenderer(CombatEngineAPI engine) {
        super(CombatEngineLayers.BELOW_SHIPS_LAYER);
        this.engine = engine;
        radius = Math.max(engine.getMapWidth(), engine.getMapHeight()) + REACH;
    }

    public static boolean attach(CombatEngineAPI engine, ShipAPI ship) {
        if (ship.getCustomData().get(KEY) instanceof Cloak c && c.ship == ship) return false;
        Moci_CloakClothRenderer renderer;
        if (engine.getCustomData().get(KEY) instanceof Moci_CloakClothRenderer current) {
            renderer = current;
        } else {
            renderer = new Moci_CloakClothRenderer(engine);
            engine.getCustomData().put(KEY, renderer);
            engine.addLayeredRenderingPlugin(renderer);
        }
        Cloak cloak = new Cloak(ship);
        renderer.cloaks.add(cloak);
        ship.setCustomData(KEY, cloak);
        return true;
    }

    private static final class Cloak {
        final ShipAPI ship;
        final SpriteAPI hull;
        final Moci_CloakMotion motion;
        Cloak(ShipAPI ship) {
            this.ship = ship;
            hull = ship.getSpriteAPI();
            int seed = ship.getId() == null ? 0 : ship.getId().hashCode();
            motion = new Moci_CloakMotion((seed & 1023) * (Moci_CloakMotion.TAU / 1024f));
            update(0f);
        }

        void update(float amount) {
            Vector2f at = ship.getLocation(), velocity = ship.getVelocity();
            Moci_VaisagaCombat action = Moci_VaisagaCombat.get(ship);
            float gather = action == null ? 0f : action.gather();
            float flare = action == null ? 0f : action.flare();
            float torso = action == null ? 0f : action.shoulderAngle();
            float facing = ship.getFacing();
            double rad = Math.toRadians(facing);
            float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
            float inv = 1f / Math.max(60f, ship.getMaxSpeedWithoutBoost());
            float forward = (cos * velocity.x + sin * velocity.y) * inv;
            float right = (sin * velocity.x - cos * velocity.y) * inv;
            boolean braking = ship.getEngineController() != null && ship.getEngineController().isDecelerating();
            motion.advance(amount, at.x, at.y, (float) Math.toRadians(90f - facing - torso),
                    forward, right, braking, gather, flare);
        }
    }

    @Override public void advance(float amount) {
        if (engine.isPaused()) return;
        for (int i = cloaks.size() - 1; i >= 0; i--) {
            Cloak c = cloaks.get(i);
            if (!c.ship.isAlive() || c.ship.isHulk() || !engine.isEntityInPlay(c.ship)) {
                c.ship.removeCustomData(KEY);
                cloaks.remove(i);
            } else {
                c.update(amount * c.ship.getMutableStats().getTimeMult().getModifiedValue());
            }
        }
    }

    @Override public float getRenderRadius() { return radius; }

    @Override public void cleanup() {
        for (Cloak c : cloaks) c.ship.removeCustomData(KEY);
        cloaks.clear();
        engine.getCustomData().remove(KEY, this);
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
        if (layer != this.layer || cloaks.isEmpty()) return;
        var fog = engine.getFogOfWar(0);
        int program = glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int unit = glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int array = glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int elements = glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING);
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
        try {
            GL20.glUseProgram(0);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL13.glClientActiveTexture(GL13.GL_TEXTURE0);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, 0);
            glEnable(GL_TEXTURE_2D);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glDisable(GL_LIGHTING);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glDisable(GL_ALPHA_TEST);
            hem.bindTexture();
            glEnableClientState(GL_VERTEX_ARRAY);
            glEnableClientState(GL_TEXTURE_COORD_ARRAY);
            glEnableClientState(GL_COLOR_ARRAY);
            glTexCoordPointer(2, 0, mesh.uv);
            for (int i = 0; i < cloaks.size(); i++) {
                Cloak c = cloaks.get(i);
                ShipAPI ship = c.ship;
                Vector2f at = ship.getLocation();
                if (!view.isNearViewport(at, REACH) || !ship.isAlive() ||
                        (ship.getOwner() != 0 && fog != null && !fog.isVisible(ship))) continue;
                Color color = c.hull.getColor();
                float alpha = ship.getCombinedAlphaMult() * view.getAlphaMult() * color.getAlpha() * (1f / 255f);
                if (ship.isPhased()) alpha *= .35f;
                if (ship.getFluxTracker().isOverloadedOrVenting()) alpha *= .65f;
                if (alpha <= .001f) continue;
                mesh.build(c.motion, at.x, at.y, color.getRed() * (1f / 255f), color.getGreen() * (1f / 255f),
                        color.getBlue() * (1f / 255f), alpha);
                glVertexPointer(2, 0, mesh.xy);
                glColorPointer(4, 0, mesh.colors);
                glDrawElements(GL_TRIANGLES, mesh.indices);
            }
        } finally {
            glPopClientAttrib();
            glPopAttrib();
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, array);
            GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, elements);
            GL13.glActiveTexture(unit);
            GL20.glUseProgram(program);
        }
    }
}
