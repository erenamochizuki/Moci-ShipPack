package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.render.Moci_ShaderManager;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.EnumSet;
import org.lwjgl.BufferUtils;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

/** Backlight the moving silhouette, then light the exposed gilt in the ship render. */
public final class Moci_PlatinumGoldLight extends BaseCombatLayeredRenderingPlugin {
    private static final String DISABLED = "moci.platinum.goldLightDisabled";
    private static final CombatEngineLayers HALO = CombatEngineLayers.UNDER_SHIPS_LAYER;
    private static final CombatEngineLayers TRIM = CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER;
    private final ShipAPI ship;
    private final Moci_PlatinumSilhouette silhouette;
    private final SpriteAPI ventRays;
    private final boolean originalVentHidden;
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private int program = -1, passId, cropId, opacityId, timeId;
    private int scene, capacityX, capacityY;
    private float elapsed;

    Moci_PlatinumGoldLight(ShipAPI ship, Moci_PlatinumSilhouette silhouette) {
        this.ship = ship;
        this.silhouette = silhouette;
        ventRays = Global.getSettings().getSprite("graphics/fx/radial_fx.png");
        originalVentHidden = ship.isDoNotRenderVentingAnimation();
    }

    public static void toggle(ShipAPI ship) {
        if (ship.getCustomData().containsKey(DISABLED)) ship.removeCustomData(DISABLED);
        else ship.setCustomData(DISABLED, true);
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return EnumSet.of(HALO, TRIM); }
    @Override public float getRenderRadius() { return 320f; }
    @Override public boolean isExpired() {
        return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);
    }
    @Override public void advance(float amount) {
        entity.getLocation().set(ship.getLocation());
        boolean enabled = !ship.getCustomData().containsKey(DISABLED);
        ship.setDoNotRenderVentingAnimation(enabled || originalVentHidden);
        if (!Global.getCombatEngine().isPaused())
            elapsed += amount * (ship.getFluxTracker().isVenting() ? 1.55f : 1f);
    }
    @Override public void cleanup() {
        ship.setDoNotRenderVentingAnimation(originalVentHidden);
        if (scene != 0) glDeleteTextures(scene);
    }

    private void initProgram() {
        String dir = "graphics/fx/platinum_reentry/";
        program = Moci_ShaderManager.getInstance().createShader(dir + "shield.vert", dir + "gilding.frag", "Moci_PlatinumGoldLight");
        if (program == 0) return;
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program, "silhouette"), 0);
        glUniform1i(glGetUniformLocation(program, "paint"), 1);
        glUniform1i(glGetUniformLocation(program, "ventRays"), 2);
        glUniform4f(glGetUniformLocation(program, "rayUV"), ventRays.getTexX(), ventRays.getTexY(),
                ventRays.getTexWidth(), ventRays.getTexHeight());
        passId = glGetUniformLocation(program, "trimPass");
        cropId = glGetUniformLocation(program, "crop");
        opacityId = glGetUniformLocation(program, "opacity");
        timeId = glGetUniformLocation(program, "time");
    }

    // Read the actual visible paint, including native weapon order and module occlusion.
    private boolean capturePaint(ViewportAPI view) {
        viewport.clear();
        glGetInteger(GL_VIEWPORT, viewport);
        int vx = viewport.get(0), vy = viewport.get(1), vw = viewport.get(2), vh = viewport.get(3);
        float scaleX = vw / view.getVisibleWidth(), scaleY = vh / view.getVisibleHeight();
        float cx = vx + (ship.getLocation().x - view.getLLX()) * scaleX;
        float cy = vy + (ship.getLocation().y - view.getLLY()) * scaleY;
        float radius = silhouette.size * .5f;
        int x = Math.max(vx, (int)Math.floor(cx - radius * scaleX));
        int y = Math.max(vy, (int)Math.floor(cy - radius * scaleY));
        int w = Math.min(vx + vw, (int)Math.ceil(cx + radius * scaleX)) - x;
        int h = Math.min(vy + vh, (int)Math.ceil(cy + radius * scaleY)) - y;
        if (w <= 0 || h <= 0) return false;
        if (scene == 0) scene = glGenTextures();
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, scene);
        if (w > capacityX || h > capacityY) {
            capacityX = Math.max(capacityX, (w + 63) & ~63);
            capacityY = Math.max(capacityY, (h + 63) & ~63);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, capacityX, capacityY, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer)null);
        }
        glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, x, y, w, h);
        glUniform4f(cropId, x, y, 1f / capacityX, 1f / capacityY);
        return true;
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
        if (isExpired() || ship.isPhased() || ship.isDoNotRender() || ship.getCustomData().containsKey(DISABLED)
                || !Global.getCombatEngine().isAwareOf(0, ship)) return;
        Moci_PlatinumJump.Transit transit = Moci_PlatinumJump.state(ship);
        if (transit != null && (transit.driving || transit.wipe > 0 || transit.frost >= 0)) return;
        float opacity = ship.getCombinedAlphaMult() * view.getAlphaMult();
        if (opacity <= 0f) return;
        int previous = glGetInteger(GL_CURRENT_PROGRAM), unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ENABLE_BIT | GL_TEXTURE_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT);
        glPushMatrix();
        try {
            if (program < 0) initProgram();
            if (program == 0) return;
            glUseProgram(program);
            boolean trim = layer == TRIM;
            if (trim && !capturePaint(view)) return;
            if (!trim) {
                glActiveTexture(GL_TEXTURE2);
                ventRays.bindTexture();
            }
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, silhouette.texture());
            glUniform1i(passId, trim ? 1 : 0);
            glUniform1f(opacityId, opacity);
            glUniform1f(timeId, elapsed);
            glTranslatef(ship.getLocation().x, ship.getLocation().y, 0);
            glRotatef(ship.getFacing(), 0, 0, 1);
            glEnable(GL_BLEND);
            glBlendFunc(GL_ONE, GL_ONE);
            glColorMask(true, true, true, false);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_CULL_FACE);
            float halfSize = silhouette.size * .5f;
            glBegin(GL_QUADS);
            vertex(-halfSize, -halfSize); vertex(halfSize, -halfSize);
            vertex(halfSize, halfSize); vertex(-halfSize, halfSize);
            glEnd();
        } finally {
            glPopMatrix(); glUseProgram(previous); glPopAttrib(); glActiveTexture(unit);
        }
    }

    private static void vertex(float x, float y) { glTexCoord2f(x, y); glVertex2f(x, y); }
}
