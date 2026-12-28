package data.hullmods.ships.nadesico;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

import java.util.Arrays;

import static org.lwjgl.opengl.GL11.*;

/** 同一张图集按屏幕尺寸绘制，舰体转动时保持朝上。 */
public final class Moci_GravitySignal {
    public enum Icon { ANTENNA, FULL, REDUCED, OFFLINE }

    private SpriteAPI atlas;
    private float pixel, left, right, bottom, top;
    private float[] positions = new float[96];
    private int used;

    public void begin(ViewportAPI view) {
        if (atlas == null) atlas = Global.getSettings().getSprite("mociFields", "signal");
        used = 0;
        pixel = view.convertScreenWidthToWorldWidth(1f);
        left = view.getLLX();
        bottom = view.getLLY();
        right = left + view.getVisibleWidth();
        top = bottom + view.getVisibleHeight();
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT | GL_TEXTURE_BIT);
        glEnable(GL_TEXTURE_2D);
        glEnable(GL_BLEND);
        glDisable(GL_ALPHA_TEST);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        atlas.bindTexture();
        glColor4f(1f, 1f, 1f, view.getAlphaMult());
        glBegin(GL_QUADS);
    }

    public void mark(ShipAPI ship, Icon icon) {
        Vector2f at = ship.getLocation();
        float half = pixel * (icon == Icon.ANTENNA ? 16f : ship.isFighter() ? 10f : 14f);
        float x = at.x, y = at.y + ship.getCollisionRadius() + half + 3f * pixel;
        if (x + half < left || x - half > right || y - half > top || y + half < bottom) return;
        // 舰船和座舰优先。编队密集时只略过会遮住前一枚标记的小型僚机。
        if (ship.isFighter() && icon != Icon.ANTENNA && ship != Global.getCombatEngine().getPlayerShip()) {
            for (int i = 0; i < used; i += 3) {
                float separation = half + positions[i + 2];
                if (Math.abs(x - positions[i]) < separation && Math.abs(y - positions[i + 1]) < separation) return;
            }
        }
        if (used == positions.length) positions = Arrays.copyOf(positions, used * 2);
        positions[used++] = x;
        positions[used++] = y;
        positions[used++] = half;
        float u = icon.ordinal() * .25f;
        glTexCoord2f(u, 0f);
        glVertex2f(x - half, y - half);
        glTexCoord2f(u + .25f, 0f);
        glVertex2f(x + half, y - half);
        glTexCoord2f(u + .25f, 1f);
        glVertex2f(x + half, y + half);
        glTexCoord2f(u, 1f);
        glVertex2f(x - half, y + half);
    }

    public void end() {
        glEnd();
        glPopAttrib();
    }
}
