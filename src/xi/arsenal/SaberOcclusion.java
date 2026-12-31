package xi.arsenal;

import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Vector2f;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

/** Use the actual pose and current atlas region of every cover, including separately moving underlays. */
final class SaberOcclusion {
    private static final Shader WINGS = new Shader(3);
    private static final Shader SHOULDERS = new Shader(5);
    private final Shader shader;
    private final Mask[] masks;
    private int previousProgram, previousUnit;
    private boolean started;

    SaberOcclusion(WeaponAPI... covers) {
        shader = switch (covers.length) {
            case 3 -> WINGS;
            case 5 -> SHOULDERS;
            default -> throw new IllegalArgumentException("Unsupported saber cover count: " + covers.length);
        };
        masks = new Mask[covers.length];
        for (int i = 0; i < covers.length; i++) masks[i] = new Mask(covers[i]);
    }

    void enabled(int index, boolean enabled) {
        masks[index].enabled = enabled;
    }

    /** Returns with texture unit zero selected for the caller's blade texture. */
    void begin() {
        previousProgram = glGetInteger(GL_CURRENT_PROGRAM);
        previousUnit = glGetInteger(GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_TEXTURE_BIT | GL_CURRENT_BIT);
        started = true;
        boolean ready = false;
        try {
            glUseProgram(shader.program());
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_CULL_FACE);
            for (int i = 0; i < masks.length; i++) masks[i].bind(i, shader.regions[i]);
            glActiveTexture(GL_TEXTURE0);
            ready = true;
        } finally {
            if (!ready) end();
        }
    }

    void coords(float x, float y) {
        for (int i = 0; i < masks.length; i++) masks[i].coords(i, x, y);
    }

    void end() {
        if (!started) return;
        started = false;
        glUseProgram(previousProgram);
        glActiveTexture(GL_TEXTURE0);
        glPopAttrib();
        glActiveTexture(previousUnit);
    }

    private static final class Mask {
        private final WeaponAPI cover;
        private float x, y, c, s, cx, cy, inverseWidth, inverseHeight;
        private boolean enabled = true, active;

        Mask(WeaponAPI cover) {
            this.cover = cover;
        }

        void bind(int index, int region) {
            SpriteAPI sprite = enabled && cover != null ? cover.getSprite() : null;
            active = sprite != null && sprite.getWidth() > 0 && sprite.getHeight() > 0;
            if (!active) return;
            glActiveTexture(GL_TEXTURE1 + index);
            sprite.bindTexture();
            glUniform4f(region, sprite.getTexX(), sprite.getTexY(), sprite.getTexWidth(), sprite.getTexHeight());
            Vector2f offset = cover.getRenderOffsetForDecorativeBeamWeaponsOnly();
            Vector2f pivot = cover.getLocation();
            x = pivot.x;
            y = pivot.y;
            if (offset != null && (offset.x != 0f || offset.y != 0f)) {
                // Decorative beam offsets are forward/port in the hull frame, even as the arm turns.
                double facing = Math.toRadians(cover.getShip().getFacing());
                float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
                x += offset.x * cos - offset.y * sin;
                y += offset.x * sin + offset.y * cos;
            }
            double angle = Math.toRadians(cover.getCurrAngle() - 90f);
            c = (float) Math.cos(angle);
            s = (float) Math.sin(angle);
            cx = sprite.getCenterX();
            cy = sprite.getCenterY();
            inverseWidth = 1f / sprite.getWidth();
            inverseHeight = 1f / sprite.getHeight();
        }

        void coords(int index, float worldX, float worldY) {
            if (!active) {
                glMultiTexCoord2f(GL_TEXTURE1 + index, -1f, -1f);
                return;
            }
            float dx = worldX - x, dy = worldY - y;
            glMultiTexCoord2f(GL_TEXTURE1 + index, (cx + c * dx + s * dy) * inverseWidth,
                    (cy - s * dx + c * dy) * inverseHeight);
        }
    }

    /** Compile once per GL context and layout. The three wing masks never sample Xi's two extra units. */
    private static final class Shader {
        private ContextCapabilities context;
        private int shaderProgram;
        private final int[] regions;

        Shader(int count) { regions = new int[count]; }

        int program() {
            ContextCapabilities current = GLContext.getCapabilities();
            if (context == current && shaderProgram != 0) return shaderProgram;
            String header = "#version 120\n#define COVER_COUNT " + regions.length + "\n";
            String vertex = header + """
                void main() {
                    gl_Position = ftransform();
                    gl_FrontColor = gl_Color;
                    gl_TexCoord[0] = gl_MultiTexCoord0;
                    gl_TexCoord[1] = gl_MultiTexCoord1;
                    gl_TexCoord[2] = gl_MultiTexCoord2;
                    gl_TexCoord[3] = gl_MultiTexCoord3;
                #if COVER_COUNT == 5
                    gl_TexCoord[4] = gl_MultiTexCoord4;
                    gl_TexCoord[5] = gl_MultiTexCoord5;
                #endif
                }
                """;
            String fragment = header + """
                uniform sampler2D blade, cover0, cover1, cover2;
                uniform vec4 region0, region1, region2;
                #if COVER_COUNT == 5
                uniform sampler2D cover3, cover4;
                uniform vec4 region3, region4;
                #endif
                float clearFraction(sampler2D mask, vec2 uv, vec4 region) {
                    if (any(lessThan(uv,vec2(0.0))) || any(greaterThan(uv,vec2(1.0)))) return 1.0;
                    return 1.0-texture2D(mask,region.xy+uv*region.zw).a;
                }
                void main() {
                    vec4 light=texture2D(blade,gl_TexCoord[0].xy)*gl_Color;
                    light.a *= clearFraction(cover0,gl_TexCoord[1].xy,region0)
                             * clearFraction(cover1,gl_TexCoord[2].xy,region1)
                             * clearFraction(cover2,gl_TexCoord[3].xy,region2);
                #if COVER_COUNT == 5
                    light.a *= clearFraction(cover3,gl_TexCoord[4].xy,region3)
                             * clearFraction(cover4,gl_TexCoord[5].xy,region4);
                #endif
                    gl_FragColor=light;
                }
                """;
            int vert = compile(GL_VERTEX_SHADER,vertex), frag = 0, p = 0;
            try {
                frag = compile(GL_FRAGMENT_SHADER,fragment);
                p = glCreateProgram();
                glAttachShader(p,vert);
                glAttachShader(p,frag);
                glLinkProgram(p);
                if (glGetProgrami(p,GL_LINK_STATUS) == GL_FALSE)
                    throw new IllegalStateException(glGetProgramInfoLog(p,2048));
                glUseProgram(p);
                glUniform1i(glGetUniformLocation(p,"blade"),0);
                for (int i=0; i<regions.length; i++) {
                    glUniform1i(glGetUniformLocation(p,"cover"+i),i+1);
                    regions[i] = glGetUniformLocation(p,"region"+i);
                }
                context = current;
                shaderProgram = p;
                return p;
            } finally {
                glDeleteShader(vert);
                if (frag != 0) glDeleteShader(frag);
                if (p != 0 && p != shaderProgram) glDeleteProgram(p);
            }
        }
    }
    private static int compile(int type,String code) {
        int shader=glCreateShader(type);glShaderSource(shader,code);glCompileShader(shader);
        if(glGetShaderi(shader,GL_COMPILE_STATUS)==GL_FALSE) {
            String error=glGetShaderInfoLog(shader,2048);glDeleteShader(shader);throw new IllegalStateException(error);
        }
        return shader;
    }
}
