package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.nio.FloatBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;

/** Integrates the original sprite's color and coverage over the shutter interval. */
final class WolfArmExposure {
    static final int SAMPLES = 32;
    private static final String VERTEX = """
        #version 120
        varying vec2 point;
        void main() {
            point = gl_Vertex.xy;
            gl_ClipVertex = gl_ModelViewMatrix * gl_Vertex;
            gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
        }
        """;
    private static final String FRAGMENT = """
        #version 120
        uniform sampler2D original;
        uniform vec4 poses[32];
        uniform vec4 texRect, tint;
        uniform vec2 size, rows;
        varying vec2 point;
        void main() {
            vec4 sum = vec4(0.0);
            for (int i = 0; i < 32; ++i) {
                vec4 pose = poses[i];
                vec2 d = point - pose.xy;
                vec2 uv = vec2(dot(d, pose.zw), dot(d, vec2(-pose.w, pose.z))) / size + 0.5;
                if (uv.x >= 0.0 && uv.x <= 1.0 && uv.y >= rows.x && uv.y <= rows.y) {
                    vec4 texel = texture2D(original, texRect.xy + uv * texRect.zw);
                    // A slightly front-weighted shutter keeps fingertips readable at impact.
                    float weight = (1.45 - 0.90 * (float(i) + 0.5) / 32.0) / 32.0;
                    sum += vec4(texel.rgb * texel.a, texel.a) * weight;
                }
            }
            if (sum.a < 0.001) discard;
            gl_FragColor = vec4(sum.rgb / sum.a * tint.rgb, sum.a * tint.a);
        }
        """;
    private static int program, transforms, rectangle, color, dimensions, rows, sampler;
    private static boolean unavailable;
    private final FloatBuffer poses = BufferUtils.createFloatBuffer(SAMPLES * 4);

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader,source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader,GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(shader,4096);
            GL20.glDeleteShader(shader);
            throw new IllegalStateException(log);
        }
        return shader;
    }

    private static boolean ready() {
        if (program != 0) return true;
        if (unavailable) return false;
        int vertex = 0, fragment = 0, linked = 0;
        try {
            if (!GLContext.getCapabilities().OpenGL20) throw new IllegalStateException("OpenGL 2.0 unavailable");
            vertex = compile(GL20.GL_VERTEX_SHADER,VERTEX);
            fragment = compile(GL20.GL_FRAGMENT_SHADER,FRAGMENT);
            linked = GL20.glCreateProgram();
            GL20.glAttachShader(linked,vertex);
            GL20.glAttachShader(linked,fragment);
            GL20.glLinkProgram(linked);
            if (GL20.glGetProgrami(linked,GL20.GL_LINK_STATUS) == 0)
                throw new IllegalStateException(GL20.glGetProgramInfoLog(linked,4096));
            transforms = GL20.glGetUniformLocation(linked,"poses[0]");
            rectangle = GL20.glGetUniformLocation(linked,"texRect");
            color = GL20.glGetUniformLocation(linked,"tint");
            dimensions = GL20.glGetUniformLocation(linked,"size");
            rows = GL20.glGetUniformLocation(linked,"rows");
            sampler = GL20.glGetUniformLocation(linked,"original");
            program = linked;
            return true;
        } catch (RuntimeException ex) {
            Global.getLogger(WolfArmExposure.class).warn("Arm motion blur unavailable",ex);
            unavailable = true;
            return false;
        } finally {
            if (linked != 0 && program == 0) GL20.glDeleteProgram(linked);
            if (vertex != 0) GL20.glDeleteShader(vertex);
            if (fragment != 0) GL20.glDeleteShader(fragment);
        }
    }

    boolean draw(SpriteAPI sprite, float[] path, float lowRow, float highRow, Color tint, float alpha) {
        return draw(sprite,sprite.getTextureId(),path,lowRow,highRow,tint,alpha);
    }

    boolean draw(SpriteAPI sprite, int texture, float[] path, float lowRow, float highRow, Color tint, float alpha) {
        if (!ready()) return false;
        float width = sprite.getWidth(), height = sprite.getHeight();
        float left = Float.POSITIVE_INFINITY, bottom = left, right = -left, top = right;
        poses.clear();
        for (int i = 0; i < path.length; i += 4) {
            float x = path[i], y = path[i+1], c = path[i+2], s = path[i+3];
            float halfWidth = (Math.abs(c)*width + Math.abs(s)*height)*.5f;
            float halfHeight = (Math.abs(s)*width + Math.abs(c)*height)*.5f;
            left = Math.min(left,x-halfWidth); right = Math.max(right,x+halfWidth);
            bottom = Math.min(bottom,y-halfHeight); top = Math.max(top,y+halfHeight);
        }
        poses.put(path).flip();
        int previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_ENABLE_BIT);
        try {
            GL20.glUseProgram(program);
            GL20.glUniform1i(sampler,0);
            GL20.glUniform4(transforms,poses);
            GL20.glUniform2f(dimensions,width,height);
            GL20.glUniform2f(rows,lowRow,highRow);
            GL20.glUniform4f(rectangle,sprite.getTexX(),sprite.getTexY(),sprite.getTexWidth(),sprite.getTexHeight());
            GL20.glUniform4f(color,tint.getRed()/255f,tint.getGreen()/255f,tint.getBlue()/255f,alpha*tint.getAlpha()/255f);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glVertex2f(left,bottom); GL11.glVertex2f(right,bottom);
            GL11.glVertex2f(right,top); GL11.glVertex2f(left,top);
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(previous);
            GL11.glPopAttrib();
            GL13.glActiveTexture(activeTexture);
        }
        return true;
    }
}
