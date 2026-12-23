package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.opengl.GLContext;
import static org.lwjgl.opengl.GL11.glGetInteger;
import static org.lwjgl.opengl.GL20.*;

/** Narrow the bilinear transition on magnified armor without changing the source textures. */
final class WolfPixelArt {
    private WolfPixelArt() {}

    private static final String FRAGMENT = """
        #version 130
        uniform sampler2D art;
        void main() {
            vec2 uv = gl_TexCoord[0].st;
            ivec2 size = textureSize(art, 0);
            vec2 p = uv * vec2(size);
            float footprint = max(length(dFdx(p)), length(dFdy(p)));
            vec4 nativeColor = texture2D(art, uv);
            if (footprint >= 1.0) {
                gl_FragColor = gl_Color * nativeColor;
                return;
            }
            float width = mix(0.65, 1.0, smoothstep(0.45, 1.0, footprint));
            vec2 samplePos = p - 0.5;
            vec2 blend = clamp((fract(samplePos) - 0.5) / width + 0.5, 0.0, 1.0);
            ivec2 base = ivec2(floor(samplePos));
            ivec2 lo = clamp(base, ivec2(0), size - 1);
            ivec2 hi = clamp(base + 1, ivec2(0), size - 1);
            vec4 bottom = mix(texelFetch(art, lo, 0), texelFetch(art, ivec2(hi.x, lo.y), 0), blend.x);
            vec4 top = mix(texelFetch(art, ivec2(lo.x, hi.y), 0), texelFetch(art, hi, 0), blend.x);
            gl_FragColor = gl_Color * mix(bottom, top, blend.y);
        }
        """;
    private static boolean initialized;
    private static int program;

    private static int program() {
        if (initialized) return program;
        initialized = true;
        if (!GLContext.getCapabilities().OpenGL30) return 0;
        int shader = glCreateShader(GL_FRAGMENT_SHADER);
        int candidate = glCreateProgram();
        try {
            glShaderSource(shader, FRAGMENT);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0)
                throw new IllegalStateException(glGetShaderInfoLog(shader, 4096));
            glAttachShader(candidate, shader);
            glLinkProgram(candidate);
            if (glGetProgrami(candidate, GL_LINK_STATUS) == 0)
                throw new IllegalStateException(glGetProgramInfoLog(candidate, 4096));
            // Sampler uniforms initially select texture unit zero, as does the native sprite pass.
            program = candidate;
        } catch (RuntimeException error) {
            Global.getLogger(WolfPixelArt.class).warn("Using native sprite filtering", error);
        } finally {
            glDeleteShader(shader);
            if (program == 0) glDeleteProgram(candidate);
        }
        return program;
    }

    static void draw(SpriteAPI sprite, float x, float y) {
        draw(sprite, x, y, 0f, 1f);
    }

    static void draw(SpriteAPI sprite, float x, float y, float low, float high) {
        int filtered = program();
        boolean apply = filtered != 0 && glGetInteger(GL_CURRENT_PROGRAM) == 0;
        if (apply) glUseProgram(filtered);
        try {
            if (low == 0f && high == 1f) sprite.renderAtCenter(x, y);
            else sprite.renderRegionAtCenter(x, y, 0f, low, 1f, high - low);
        } finally {
            if (apply) glUseProgram(0);
        }
    }
}
