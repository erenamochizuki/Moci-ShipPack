package data.scripts.gn;

import java.awt.Color;
import org.lazywizard.lazylib.ui.LazyFont;
import org.lwjgl.opengl.GL11;

/** 已排版的单行力场标签，直接采样 LazyFont 的原生字形贴图，不分配每字 VBO。 */
public final class Moci_FieldLabel {
    private final int texture;
    private final float[] glyphs;
    private final int used;
    public final float width, height;

    /** I 力场按整串计算字偶距，GN 标签延续独立字形、八成字进。 */
    public Moci_FieldLabel(LazyFont font, String text, boolean compact) {
        texture = font.getTextureId();
        height = font.getBaseHeight();
        glyphs = new float[text.length() * 8];
        float pen = 0f;
        int next = 0;
        LazyFont.LazyChar previous = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\t') {
                float tab = height * 2f;
                pen = compact ? pen + font.calcWidth("\t", height) * .8f
                        : (float)Math.ceil((pen + .001f) / tab) * tab;
                previous = null;
                continue;
            }
            LazyFont.LazyChar glyph = font.getChar(c);
            if (!compact && previous != null) pen += glyph.getKerning(previous.getId());
            float left = pen + glyph.getXOffset();
            float top = -glyph.getYOffset();
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) {
                glyphs[next++] = left;
                glyphs[next++] = top;
                glyphs[next++] = left + glyph.getWidth();
                glyphs[next++] = top - glyph.getHeight();
                glyphs[next++] = glyph.getTx1();
                glyphs[next++] = glyph.getTy1();
                glyphs[next++] = glyph.getTx2();
                glyphs[next++] = glyph.getTy2();
            }
            pen += glyph.getAdvance() * (compact ? .8f : 1f);
            previous = glyph;
        }
        width = pen;
        used = next;
    }

    /** 调用方统一保护 GL 状态并设置普通透明混合。保持 LazyFont.TOP_LEFT 的 0.01 像素偏移。 */
    public void draw(float left, float top, Color color, float alpha) {
        if (used == 0) return;
        left += .01f;
        top += .01f;
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glColor4ub((byte)color.getRed(), (byte)color.getGreen(), (byte)color.getBlue(), (byte)(int)(255f * alpha));
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < used; i += 8) {
            float x0 = left + glyphs[i], y0 = top + glyphs[i+1];
            float x1 = left + glyphs[i+2], y1 = top + glyphs[i+3];
            float u0 = glyphs[i+4], v0 = glyphs[i+5], u1 = glyphs[i+6], v1 = glyphs[i+7];
            GL11.glTexCoord2f(u0, v0); GL11.glVertex3f(x0, y0, .01f);
            GL11.glTexCoord2f(u0, v1); GL11.glVertex3f(x0, y1, .01f);
            GL11.glTexCoord2f(u1, v1); GL11.glVertex3f(x1, y1, .01f);
            GL11.glTexCoord2f(u1, v0); GL11.glVertex3f(x1, y0, .01f);
        }
        GL11.glEnd();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
    }
}
