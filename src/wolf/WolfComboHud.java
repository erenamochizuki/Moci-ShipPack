package wolf;

import com.fs.starfarer.api.Global;
import org.lazywizard.lazylib.ui.FontException;
import org.lazywizard.lazylib.ui.LazyFont;

import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL11.*;
import static wolf.WolfComboGuide.*;

/** 手操巴巴托斯的右上角出招表。只读控制器已提交的页面，不监听或消费游戏输入。 */
final class WolfComboHud {
    private static final int ICE = 0x86ddff, WHITE = 0xf2fcff, GREEN = 0xb7ee66, GOLD = 0xffd477,
            DIM = 0xb4d2e3, NEXT = 0xd9edf7, LINE = 0x699db9, DARK = 0x0a1b2e;
    private static final int WIDTH = 470, RIGHT = 255, ROWS = 102, CX = 435, CY = 35;
    private static final int SEGMENTS = 96;
    private static final float[] X = new float[SEGMENTS + 1], Y = new float[SEGMENTS + 1];
    private static final String[] DIGITS = {"0","1","2","3","4","5","6","7","8","9"};
    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double a = i * (Math.PI * 2 / SEGMENTS);
            X[i] = (float)Math.sin(a);
            Y[i] = -(float)Math.cos(a);
        }
    }

    private final LazyFont font;
    private final Map<String, Label> labels = new HashMap<>();
    private boolean textPass;
    private float pixel, density;

    WolfComboHud() {
        LazyFont loaded;
        try {
            loaded = LazyFont.loadFont("graphics/fonts/insignia15LTaa.fnt");
        } catch (FontException ex) {
            Global.getLogger(WolfComboHud.class).error("[MOCI-WOLF] 无法加载出招表字库，回退到状态栏", ex);
            loaded = null;
        }
        font = loaded;
    }

    boolean available() { return font != null; }

    void draw(WolfComboGuide guide) {
        float w = Global.getSettings().getScreenWidth(), h = Global.getSettings().getScreenHeight();
        float scale = Math.min(1.14f, Math.max(.76f, Math.min(w * (1f / 1540f), h * (1f / 870f))));
        float ui = Global.getSettings().getScreenScaleMult();
        density = ui * scale;
        pixel = 1f / density;
        float x = Math.round((w - Math.max(122f, 149f * scale) - WIDTH * scale) * ui) / ui;
        float y = Math.round(21f * density) / ui;
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT | GL_TEXTURE_BIT | GL_TRANSFORM_BIT);
        glMatrixMode(GL_PROJECTION);
        glPushMatrix();
        glLoadIdentity();
        glOrtho(0, w, h, 0, -1, 1);
        glMatrixMode(GL_MODELVIEW);
        glPushMatrix();
        try {
            glLoadIdentity();
            glTranslatef(x, y, 0f);
            glScalef(scale, scale, 1f);
            glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_LIGHTING);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glDisable(GL_TEXTURE_2D);
            batch(guide, false);
            glEnable(GL_TEXTURE_2D);
            glBindTexture(GL_TEXTURE_2D, font.getTextureId());
            glTexEnvi(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE, GL_MODULATE);
            batch(guide, true);
        } finally {
            glPopMatrix();
            glMatrixMode(GL_PROJECTION);
            glPopMatrix();
            glPopAttrib();
        }
    }

    // 几何和字形各提交一批。字形坐标按短标签缓存，倒计时单独排数字，不生成逐帧字符串。
    private void batch(WolfComboGuide guide, boolean text) {
        textPass = text;
        glBegin(GL_QUADS);
        try {
            header(guide);
            float t = guide.slide;
            if (t < 1f) {
                for (int i = 0; i < guide.previous.size; i++) {
                    Row r = guide.previous.rows[i];
                    boolean picked = r == guide.outgoing;
                    float fade = picked ? ease((t - .17f) * 1.45f) : ease(t * 3.3f);
                    if (fade >= 1f) continue;
                    item(picked ? -RIGHT * fade : 0, ROWS + r.y, r.key, r.label, false,
                            1f - fade, picked, false);
                    if (t < .28f) branches(guide.previous, i, 0, 1f - ease(t * (1f / .28f)));
                }
            }
            for (int i = 0; i < guide.current.size; i++) {
                Row row = guide.current.rows[i];
                float enter = ease((t - .15f) * 1.35f);
                float x = (guide.outgoing != null ? RIGHT : 25f) * (1f - enter);
                float y = row.y;
                if (guide.outgoing != null) {
                    Row source = guide.outgoing;
                    float start = source.y;
                    for (int j = 0; j < source.children.length; j++) {
                        Edge child = source.children[j];
                        if (child.key() == row.key && child.next() == row.next) {
                            start = source.firstChild + j * 29;
                            break;
                        }
                    }
                    y = start + (y - start) * enter;
                }
                boolean queued = row.key == guide.queued;
                item(x, ROWS + y, row.key, row.label, false, ease((t - .12f) * 4f),
                        queued && guide.pulse > .55f, queued);
                float reveal = ease((t - .38f) * (1f / .62f));
                branches(guide.current, i, 32f * (1f - reveal), reveal);
            }
        } finally {
            glEnd();
        }
    }

    private void header(WolfComboGuide g) {
        Menu menu = g.current;
        Page page = menu.page;
        boolean timed = g.remaining > 0, automatic = !menu.rows[0].key.manual();
        boolean closing = menu.rows[0].key == Key.END;
        int tone = timed ? (g.remaining <= 30 ? 0xffae58 : GREEN) : page.booked() ? GOLD : ICE;
        String style = (menu.flags & SWORD_MODE) != 0 ? "巨剑" : (menu.flags & MACE_MODE) != 0
                ? ((menu.flags & GIANT) != 0 ? "巨锤" : "持械打击") : "近身格斗";
        String caption = page.booked() ? "已预约双手" : (menu.flags & HOLDING) != 0 ? "长按投锤"
                : g.queued != null ? "已续段" : page == Page.CONTEST ? "连续点击"
                : page == Page.FRENZY ? "追加 0/3" : page == Page.EXTRA_ONE ? "追加 1/3"
                : page == Page.EXTRA_TWO ? "追加 2/3" : page == Page.EXTRA_THREE ? "追加 3/3"
                : page == Page.CROSS ? ((menu.flags & SECOND_HAND) == 0 ? "左手抓放" : "右手抓放")
                : timed ? "输入窗口" : automatic ? "无需输入" : "当前可选";
        String status = page == Page.DISABLED ? "受限" : menu.rows[0].key == Key.WAIT || page == Page.CHANGE
                ? "等待" : closing ? "收招" : automatic ? "自动" : page.root() || page == Page.LOOSE ? "就绪" : "衔接";
        if (!textPass) {
            gradient(0,0,425,69,0x0d2942,0x051424,.97f);
            gradient(0,0,421,1.3f,ICE,0x224259,1f);
            gradient(0,68,421,1,LINE,0x18364c,.8f);
            emblem(28,34);
            for (int i = 0; i < page.count; i++) {
                float x = 389f - (page.count - i) * 14f;
                color(i < page.index ? tone : 0x35536b,1);
                quad(x+2,48,x+13,48,x+11,52,x,52);
            }
            rect(78,86,142,pixel,LINE,.35f);
            rect(RIGHT+90,86,123,pixel,LINE,.35f);
            ring(tone, timed ? g.fraction : automatic ? 0f : 1f);
            return;
        }
        label(style,55,22,14,ICE,1);
        label(page.step,125,22,14,DIM,1);
        if ((menu.flags & RELEASED) != 0) label("限制解除",210,22,14,GOLD,1);
        label(page.title,55,46,20,WHITE,1);
        right(caption,386,page.count > 0 ? 30 : 35,14,tone,1);
        if (timed) {
            int n = Math.min(9999, g.remaining);
            float x = n >= 1000 ? CX-21 : CX-15;
            if (n >= 1000) { center(DIGITS[n / 1000],x,CY,19,tone,1); x += 11; }
            center(DIGITS[n / 100 % 10],x,CY,20,tone,1);
            label(".",x+7,CY,20,tone,1);
            center(DIGITS[n / 10 % 10],x+18,CY,20,tone,1);
            center(DIGITS[n % 10],x+30,CY,20,tone,1);
        } else center(status,CX,CY,15,tone,1);
        label(automatic ? "动作进程" : "当前可选",0,86,14,ICE,1);
        label(page == Page.SWORD ? "独立招式" : automatic ? "后续动作" : page == Page.CLAW
                ? "下一级·命中" : "下一级",RIGHT,86,14,DIM,1);
    }

    private void branches(Menu menu, int i, float offset, float alpha) {
        if (alpha <= 0f) return;
        Row r = menu.rows[i];
        int joint = 237;
        if (!textPass) rect(221, ROWS + r.y, joint - 220, pixel, LINE, alpha);
        if (i != r.groupStart) return;
        float first = ROWS + r.firstChild;
        if (!textPass) {
            float top = Math.min(first, ROWS + r.y);
            float end = Math.max(first + (r.children.length - 1)*29, ROWS + menu.rows[r.groupEnd].y);
            rect(joint, top, pixel, end-top+pixel, LINE, alpha);
            diamond(joint, (top+end)*.5f, 2.7f, LINE, alpha);
        }
        for (int j = 0; j < r.children.length; j++) {
            Edge child = r.children[j];
            float cy = first + j * 29;
            if (!textPass) rect(joint, cy, RIGHT + offset - joint, pixel, LINE, alpha);
            item(RIGHT + offset, cy, child.key(), child.label(), true, alpha, false, false);
        }
    }

    private void item(float x, float y, Key key, String name, boolean preview, float alpha, boolean flash, boolean queued) {
        if (alpha <= 0f) return;
        float w = preview ? 215 : 221, h = preview ? 26 : 36;
        int text = flash ? DARK : preview ? NEXT : WHITE;
        int keyColor = flash ? DARK : queued || key == Key.HIT ? GOLD : !key.manual() ? DIM : preview ? ICE : GREEN;
        if (!textPass) {
            if (flash) rect(x, y-h*.5f, w, h, GOLD, alpha);
            else gradient(x,y-h*.5f,w,h,preview ? 0x0c2439 : 0x102f49,0x071728,.94f*alpha);
            int stripe = preview ? LINE : queued ? GOLD : key.manual() ? ICE : DIM;
            rect(x, y-h*.5f, preview ? pixel : 3, h, stripe, alpha);
            if (!preview) {
                rect(x,y-h*.5f,w,pixel,LINE,alpha*.55f);
                rect(x,y+h*.5f-pixel,w,pixel,LINE,alpha*.32f);
                if (key.manual()) {
                    line(x+w-12,y-4,x+w-8,y,1.5f,flash ? DARK : stripe,alpha);
                    line(x+w-8,y,x+w-12,y+4,1.5f,flash ? DARK : stripe,alpha);
                }
            }
        }
        float at = x + 10;
        if (!key.manual()) {
            if (!textPass) diamond(at+3,y,3.6f,keyColor,alpha);
            else label(key.label,at+13,y,14,keyColor,alpha);
        } else {
            if (!key.label.isEmpty()) {
                float width = key.mouse == 0 ? 61 : key.label.length() == 1 ? 20 : 34;
                if (textPass) center(key.label, at+width*.5f,y,14,keyColor,alpha);
                else border(at,y-10,width,20,keyColor,alpha);
                at += width + 3;
                if (key.mouse != 0) {
                    if (textPass) center("+",at+5,y,13,flash ? DARK : DIM,alpha);
                    at += 12;
                }
            }
            if (key.mouse > 0) {
                if (!textPass) mouse(at,y,key.mouse==1,keyColor,alpha);
                else label(key.mouse == 1 ? "左键" : "右键", at+17,y,14,keyColor,alpha);
            }
        }
        if (textPass) label(name, x + (preview && (key.mouse < 0 || key.label.isEmpty()) ? 71 : 108),
                y, preview ? 16 : 17, text, alpha);
    }

    private void mouse(float x,float y,boolean left,int ink,float a) {
        border(x,y-9,13,18,ink,a);
        rect(x+1,y-1,11,pixel,ink,a);
        rect(x+6,y-8,pixel,7,ink,a);
        rect(x+(left ? 1.7f : 7.6f),y-7,3.8f,5.4f,ink,a);
    }

    private void emblem(float x,float y) {
        for (int sign = -1; sign <= 1; sign += 2) {
            line(x+14*sign,y-11,x+5*sign,y-7,1.6f,ICE,1);
            line(x+5*sign,y-7,x,y-9,1.6f,ICE,1);
            line(x+14*sign,y-11,x+11*sign,y+4,1.6f,ICE,1);
            line(x+11*sign,y+4,x+4*sign,y+9,1.6f,ICE,1);
            line(x+4*sign,y+9,x,y+14,1.6f,ICE,1);
            color(ICE,1);
            quad(x+11*sign,y-7,x,y-2,x,y+7,x+7*sign,y+3);
            color(DARK,1);
            quad(x+8*sign,y-2,x+2*sign,y,x+2*sign,y+2,x+5*sign,y+1);
        }
    }

    private void ring(int tone,float fraction) {
        color(0x051423,1);
        for (int i=0;i<SEGMENTS;i++) {
            quad(CX,CY,CX+34*X[i],CY+34*Y[i],CX+34*X[i+1],CY+34*Y[i+1],CX,CY);
        }
        int lit = Math.round(fraction*SEGMENTS);
        for (int i=0;i<SEGMENTS;i++) {
            color(i < lit ? tone : 0x29485f,1);
            quad(CX+27*X[i],CY+27*Y[i],CX+31*X[i],CY+31*Y[i],
                    CX+31*X[i+1],CY+31*Y[i+1],CX+27*X[i+1],CY+27*Y[i+1]);
            if (i % 4 == 0) {
                float r = i % 24 == 0 ? 32 : 34;
                line(CX+r*X[i],CY+r*Y[i],CX+36*X[i],CY+36*Y[i],1.3f,tone,.9f);
            }
        }
    }

    private void border(float x,float y,float w,float h,int ink,float a) {
        rect(x+1,y,w-2,pixel,ink,a);
        rect(x+1,y+h-pixel,w-2,pixel,ink,a);
        rect(x,y+1,pixel,h-2,ink,a);
        rect(x+w-pixel,y+1,pixel,h-2,ink,a);
    }

    private static void line(float x,float y,float x2,float y2,float width,int ink,float a) {
        float dx=x2-x, dy=y2-y;
        float k=width*.5f / (float)Math.sqrt(dx*dx+dy*dy);
        dx*=k; dy*=k;
        color(ink,a);
        quad(x-dy,y+dx,x+dy,y-dx,x2+dy,y2-dx,x2-dy,y2+dx);
    }
    private static void diamond(float x,float y,float r,int ink,float a) {
        color(ink,a);
        quad(x-r,y,x,y-r,x+r,y,x,y+r);
    }
    private static void rect(float x,float y,float w,float h,int ink,float a) {
        color(ink,a);
        quad(x,y,x+w,y,x+w,y+h,x,y+h);
    }
    private static void gradient(float x,float y,float w,float h,int left,int right,float a) {
        color(left,a);
        glVertex2f(x,y);glVertex2f(x,y+h);
        color(right,a);
        glVertex2f(x+w,y+h);glVertex2f(x+w,y);
    }
    private static void color(int rgb,float alpha) {
        glColor4ub((byte)(rgb>>16),(byte)(rgb>>8),(byte)rgb,(byte)Math.round(255f*alpha));
    }
    private static void quad(float x,float y,float u,float v,float a,float b,float c,float d) {
        glVertex2f(x,y);glVertex2f(u,v);glVertex2f(a,b);glVertex2f(c,d);
    }
    private static float ease(float t) {
        float u = Math.max(0f,Math.min(1f,t));
        return u*u*(3f-2f*u);
    }

    private final class Label {
        final LazyFont.LazyChar[] chars;
        final float width;
        Label(String s) {
            chars = new LazyFont.LazyChar[s.length()];
            int total = 0;
            for (int i = 0; i < chars.length; i++) {
                chars[i] = font.getChar(s.charAt(i));
                total += chars[i].getAdvance();
            }
            width = total / font.getBaseHeight();
        }
    }

    private Label lookup(String text) {
        Label label = labels.get(text);
        if (label == null) {
            label = new Label(text);
            labels.put(text, label);
        }
        return label;
    }
    private float fontHeight(float size) {
        return Math.max(13, Math.round(size * density)) * pixel;
    }
    private void center(String text,float x,float cy,float size,int col,float alpha) {
        label(text,x-lookup(text).width*fontHeight(size)*.5f,cy,size,col,alpha);
    }
    private void right(String text,float x,float cy,float size,int col,float alpha) {
        label(text,x-lookup(text).width*fontHeight(size),cy,size,col,alpha);
    }
    private void label(String text,float x,float cy,float size,int col,float alpha) {
        float height = fontHeight(size);
        float factor = height / font.getBaseHeight();
        float y = cy - height*.5f;
        color(col,alpha);
        for (LazyFont.LazyChar glyph : lookup(text).chars) {
            float x1 = Math.round((x + glyph.getXOffset()*factor)*density)*pixel;
            float y1 = Math.round((y + glyph.getYOffset()*factor)*density)*pixel;
            float x2 = x1 + Math.round(glyph.getWidth()*factor*density)*pixel;
            float y2 = y1 + Math.round(glyph.getHeight()*factor*density)*pixel;
            glTexCoord2f(glyph.getTx1(),glyph.getTy1());glVertex2f(x1,y1);
            glTexCoord2f(glyph.getTx2(),glyph.getTy1());glVertex2f(x2,y1);
            glTexCoord2f(glyph.getTx2(),glyph.getTy2());glVertex2f(x2,y2);
            glTexCoord2f(glyph.getTx1(),glyph.getTy2());glVertex2f(x1,y2);
            x += glyph.getAdvance()*factor;
        }
    }
}
