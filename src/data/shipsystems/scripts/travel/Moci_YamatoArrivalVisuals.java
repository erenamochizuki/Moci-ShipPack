package data.shipsystems.scripts.travel;

import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import data.scripts.weapons.render.Moci_ShaderManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GLContext;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

/** Samples the live scene twice: the exit bends the background and the bow that has emerged. */
final class Moci_YamatoArrivalVisuals {
    private static final String DIR = "graphics/fx/yamato_arrival/";
    private static final float SCALE = (Moci_YamatoArrivalPass.BOW - Moci_YamatoArrivalPass.STERN) * (1f / 175f);
    private final Moci_YamatoArrivalPass arrival;
    private final ShipAPI ship;
    private final Moci_YamatoArrivalSilhouette mask;
    private final Moci_YamatoArrivalFrost frost = new Moci_YamatoArrivalFrost();
    private final Capture hull = new Capture(2), gate = new Capture(1);
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private int frostProgram = -1, breachProgram = -1;
    private int mode, exitPlane, cropOrigin, texSize, cropExtent, pose;
    private int pass, params, crop, extent, basis, section;

    Moci_YamatoArrivalVisuals(Moci_YamatoArrivalPass arrival) {
        this.arrival = arrival;
        ship = arrival.ship;
        mask = new Moci_YamatoArrivalSilhouette(ship);
    }

    void invalidate() { mask.invalidate(); }

    private static final class Capture {
        final int[] textures;
        int x, y, width, height, capacityX, capacityY;
        float pixelsX, pixelsY, centerX, centerY;

        Capture(int layers) { textures = new int[layers]; }

        void prepare(IntBuffer viewport, ViewportAPI view, float wx, float wy, float radius, int filter) {
            int vx = viewport.get(0), vy = viewport.get(1), vw = viewport.get(2), vh = viewport.get(3);
            pixelsX = vw / view.getVisibleWidth();
            pixelsY = vh / view.getVisibleHeight();
            centerX = vx + (wx - view.getLLX()) * pixelsX;
            centerY = vy + (wy - view.getLLY()) * pixelsY;
            x = Math.max(vx, (int) Math.floor(centerX - radius * pixelsX));
            y = Math.max(vy, (int) Math.floor(centerY - radius * pixelsY));
            width = Math.min(vx + vw, (int) Math.ceil(centerX + radius * pixelsX)) - x;
            height = Math.min(vy + vh, (int) Math.ceil(centerY + radius * pixelsY)) - y;
            if (!visible() || width <= capacityX && height <= capacityY) return;
            capacityX = Math.max(capacityX, (width + 63) & ~63);
            capacityY = Math.max(capacityY, (height + 63) & ~63);
            for (int i = 0; i < textures.length; i++) {
                if (textures[i] == 0) textures[i] = glGenTextures();
                glBindTexture(GL_TEXTURE_2D, textures[i]);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, capacityX, capacityY, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
            }
        }

        boolean visible() { return width > 0 && height > 0; }

        void copy(int index) {
            glBindTexture(GL_TEXTURE_2D, textures[index]);
            glCopyTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, x, y, width, height);
        }

        void cleanup() { for (int texture : textures) if (texture != 0) glDeleteTextures(texture); }
    }

    void render(CombatEngineLayers layer, ViewportAPI view) {
        if (!GLContext.getCapabilities().GL_EXT_framebuffer_object) return;
        float reveal = arrival.age - Moci_YamatoArrivalPass.PRELUDE;
        boolean breach = layer == CombatEngineLayers.ABOVE_PARTICLES_LOWER;
        if (breach ? reveal >= 1.44f : reveal < 0f) return;
        int previous = glGetInteger(GL_CURRENT_PROGRAM), unit = glGetInteger(GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_TEXTURE_BIT | GL_CURRENT_BIT);
        try {
            glActiveTexture(GL_TEXTURE0);
            viewport.clear();
            glGetInteger(GL_VIEWPORT, viewport);
            glDisable(GL_CULL_FACE);
            glDisable(GL_ALPHA_TEST);
            if (breach) {
                drawBreach(view, reveal);
            } else if (layer == CombatEngineLayers.ASTEROIDS_LAYER) {
                hull.prepare(viewport, view, ship.getLocation().x, ship.getLocation().y, 393f, GL_NEAREST);
                if (hull.visible()) hull.copy(0);
            } else if (hull.visible()) {
                drawFrost(reveal);
            }
        } finally {
            glUseProgram(previous);
            glPopAttrib();
            glActiveTexture(unit);
        }
    }

    private void drawBreach(ViewportAPI view, float reveal) {
        if (breachProgram == -1) {
            breachProgram = Moci_ShaderManager.getInstance().createShader(DIR + "breach.vert", DIR + "breach.frag", "Moci_YamatoArrivalBreach");
            if (breachProgram != 0) {
                glUseProgram(breachProgram);
                glUniform1i(glGetUniformLocation(breachProgram, "scene"), 0);
                glUniform1i(glGetUniformLocation(breachProgram, "sectionMask"), 1);
                pass = glGetUniformLocation(breachProgram, "pass");
                params = glGetUniformLocation(breachProgram, "params");
                crop = glGetUniformLocation(breachProgram, "crop");
                extent = glGetUniformLocation(breachProgram, "extent");
                basis = glGetUniformLocation(breachProgram, "basis");
                section = glGetUniformLocation(breachProgram, "hullSection");
            }
        }
        if (breachProgram == 0) return;
        glUseProgram(breachProgram);
        glDisable(GL_BLEND);
        if (reveal >= 0 && reveal < 1.05f) {
            int texture = mask.texture();
            glActiveTexture(GL_TEXTURE1);
            glBindTexture(GL_TEXTURE_2D, texture);
            glActiveTexture(GL_TEXTURE0);
            float side = (arrival.exitY - ship.getLocation().y) * arrival.x - (arrival.exitX - ship.getLocation().x) * arrival.y;
            float unit = 1f / Moci_YamatoArrivalSilhouette.SIZE;
            glUniform4f(section, .5f + arrival.exitPlane() * unit, .5f + side * unit, SCALE * unit, 1);
        } else glUniform4f(section, 0, 0, 0, 0);
        if (reveal < 1.05f) refract(view, 7, SCALE, 240f, 229f, 229f, arrival.age, reveal);
        float age = .20f + reveal;
        if (age > 0) {
            float glow = Math.min(1f, age * (1f / .12f)) * Math.min(1f, (1.64f - age) * (1f / .48f));
            refract(view, 3, 1.45f, 215f, 125f, 178f, age, glow);
        }
    }

    private void refract(ViewportAPI view, int kind, float scale, float radius, float halfWidth, float halfHeight, float age, float strength) {
        gate.prepare(viewport, view, arrival.exitX, arrival.exitY, scale * radius, GL_LINEAR);
        if (!gate.visible()) return;
        gate.copy(0);
        glUniform1i(pass, kind);
        glUniform4f(crop, gate.x, gate.y, gate.capacityX, gate.capacityY);
        glUniform2f(extent, gate.width, gate.height);
        glUniform4f(basis, arrival.x * gate.pixelsX * scale, arrival.y * gate.pixelsY * scale,
                -arrival.y * gate.pixelsX * scale, arrival.x * gate.pixelsY * scale);
        glUniform4f(params, age, strength, 0f, view.getAlphaMult());
        quad(arrival.exitX, arrival.exitY, arrival.bearing, scale, halfWidth, halfHeight);
    }

    private void drawFrost(float reveal) {
        if (frostProgram == -1) {
            frostProgram = Moci_ShaderManager.getInstance().createShader(DIR + "frost.vert", DIR + "frost.frag", "Moci_YamatoArrivalFrost");
            if (frostProgram != 0) {
                glUseProgram(frostProgram);
                glUniform1i(glGetUniformLocation(frostProgram, "background"), 0);
                glUniform1i(glGetUniformLocation(frostProgram, "painted"), 1);
                glUniform1i(glGetUniformLocation(frostProgram, "silhouette"), 2);
                mode = glGetUniformLocation(frostProgram, "mode");
                exitPlane = glGetUniformLocation(frostProgram, "exitPlane");
                cropOrigin = glGetUniformLocation(frostProgram, "cropOrigin");
                texSize = glGetUniformLocation(frostProgram, "texSize");
                cropExtent = glGetUniformLocation(frostProgram, "cropExtent");
                pose = glGetUniformLocation(frostProgram, "screenPose");
            }
        }
        if (frostProgram == 0) return;
        int texture = mask.texture();
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, texture);
        glActiveTexture(GL_TEXTURE1);
        hull.copy(1);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, hull.textures[0]);
        glUseProgram(frostProgram);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glUniform2f(cropOrigin, hull.x, hull.y);
        glUniform2f(texSize, hull.capacityX, hull.capacityY);
        glUniform2f(cropExtent, hull.width, hull.height);
        double facing = Math.toRadians(ship.getFacing());
        glUniform4f(pose, hull.centerX - hull.x, hull.centerY - hull.y,
                hull.pixelsX * (float) Math.cos(facing), hull.pixelsX * (float) Math.sin(facing));
        float plane = arrival.exitPlane();
        boolean surfacing = reveal < 2.65f && plane > Moci_YamatoArrivalPass.STERN - 60f;
        glUniform1f(exitPlane, surfacing ? plane : -512f);
        if (surfacing) {
            glUniform1i(mode, 5);
            quad(ship.getLocation().x, ship.getLocation().y, ship.getFacing(), 1f, 512f, 256f);
        }
        frost.draw(arrival, mode, hull.textures[0]);
    }

    private static void quad(float x, float y, float facing, float scale, float w, float h) {
        glPushMatrix();
        glTranslatef(x, y, 0);
        glRotatef(facing, 0, 0, 1);
        glScalef(scale, scale, 1);
        glBegin(GL_QUADS);
        glTexCoord2f(-w, -h); glVertex2f(-w, -h);
        glTexCoord2f(w, -h); glVertex2f(w, -h);
        glTexCoord2f(w, h); glVertex2f(w, h);
        glTexCoord2f(-w, h); glVertex2f(-w, h);
        glEnd();
        glPopMatrix();
    }

    void cleanup() {
        hull.cleanup();
        gate.cleanup();
        frost.cleanup();
        mask.cleanup();
    }
}
