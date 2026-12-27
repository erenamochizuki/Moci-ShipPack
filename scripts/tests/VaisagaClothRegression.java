package data.scripts.visual;

import java.nio.FloatBuffer;
import java.util.Arrays;

/** CPU side of the production geometry, no fake GL context. */
public final class VaisagaClothRegression {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void near(float x, float expected, float tolerance, String what) {
        check(Math.abs(x - expected) <= tolerance, what + ": " + x + " vs " + expected);
    }

    private static float[] read(FloatBuffer buffer) {
        float[] result = new float[buffer.remaining()];
        buffer.duplicate().get(result);
        return result;
    }

    private static void build(Moci_CloakMesh mesh, Moci_CloakMotion motion) {
        mesh.build(motion, 10f, 25f, 1f, 1f, 1f, .72f);
        check(mesh.xy.remaining() == 2 * Moci_CloakMesh.COUNT, "position count");
        check(mesh.uv.remaining() == mesh.xy.remaining(), "UV count");
        check(mesh.colors.remaining() == 2 * mesh.xy.remaining(), "color count");
        check(mesh.indices.remaining() == 6 * Moci_CloakMesh.COLS * Moci_CloakMesh.ROWS, "index count");
        double angle = motion.now.yaw;
        for (int i = 0; i <= Moci_CloakMesh.COLS; i++) {
            float across = 46f * i / Moci_CloakMesh.COLS - 23f;
            near(mesh.xy.get(i * 2), 10f + (float) (across * Math.cos(angle) - 7 * Math.sin(angle)), .035f, "pin X");
            near(mesh.xy.get(i * 2 + 1), 25f - (float) (across * Math.sin(angle) + 7 * Math.cos(angle)), .035f, "pin Y");
        }
        for (int i = 0; i < mesh.xy.limit(); i += 2) {
            float dx = mesh.xy.get(i) - 10f, dy = mesh.xy.get(i + 1) - 25f;
            check(dx*dx + dy*dy < 270f * 270f, "finite mesh within culling radius");
            near(mesh.colors.get(2*i + 3), .72f, .0001f, "solid hem");
        }
        boolean[] seen = new boolean[mesh.indices.limit() / 3];
        for (int i = 0; i < mesh.indices.limit(); i += 3) {
            int a = mesh.indices.get(i), b = mesh.indices.get(i + 1), c = mesh.indices.get(i + 2);
            int stride = Moci_CloakMesh.STRIDE;
            boolean first = b == a + 1 && c == a + stride;
            check(first || (b == a - stride + 1 && c == a + 1), "triangle topology");
            int k = first ? a : a - stride;
            int face = ((k / stride) * Moci_CloakMesh.COLS + (k % stride)) * 2 + (first ? 0 : 1);
            check(!seen[face], "duplicate triangle");
            seen[face] = true;
        }
    }

    public static void main(String[] args) {
        Moci_CloakMesh mesh = new Moci_CloakMesh();
        Moci_CloakMotion m = new Moci_CloakMotion(0f);
        Moci_CloakMotion.Pose old = new Moci_CloakMotion.Pose();
        m.advance(0f,0f,0f,0f,0f,0f,false,0f,0f);
        build(mesh, m);
        int tip = (Moci_CloakMesh.COUNT - 1 - Moci_CloakMesh.COLS / 2) * 2;
        float idle = mesh.xy.get(tip + 1);
        for (int i = 0; i < 100; i++) m.advance(1f/60,0f,0f,0f,1f,0f,false,0f,0f);
        build(mesh, m);
        check(mesh.xy.get(tip + 1) < idle - 25f, "thrust streams the cloth behind the ship");
        float[] before = read(mesh.xy);
        m.advance(0f,1f,0f,1f,0f,1f,true,1f,1f);
        build(mesh, m);
        check(Arrays.equals(before, read(mesh.xy)), "no advance while paused");
        for (int i = 1; i <= 20; i++) m.advance(1f/60,0f,0f,0f,0f,0f,true,0f,0f);
        check(m.now.stop > .8f, "braking");
        for (int i = 1; i <= 24; i++) m.advance(1f/60,0f,0f,0f,0f,0f,true,0f,0f);
        check(m.now.recover > .8f && m.now.stop < .1f, "one rebound");
        for (int rate : new int[]{20,30,60,120,240}) {
            m = new Moci_CloakMotion(0f);
            for (int i = 0; i <= rate * 2; i++) {
                float angle = (float) Math.toRadians((340f + 48f*i/rate) % 360f);
                m.advance(i == 0 ? 0 : 1f/rate,0,0,angle,0f,0f,false,0f,0f);
            }
            m.sample(.49f, old);
            near(m.now.yaw - old.yaw,(float) Math.toRadians(48f*.49f),.002f,"short arc and tail delay");
            build(mesh, m);
        }
        m.advance(.016f,5000,4000,-.35f,-1f,.6f,false,0f,0f);
        m.sample(.85f, old);
        near(old.yaw,-.35f,.0001f,"teleport discards old pose");
        check(m.now.tuck > .8f, "reverse contracts");
        for (int i = 1; i <= 80; i++) {
            float t = i * .1f;
            m.advance(.1f,5000,4000,t*3f,(float)Math.sin(t*4),(float)Math.cos(t),i%6==0,0f,i%4==0?1f:0f);
            build(mesh, m);
        }
        System.out.println("Vaisaga cloth: pins, projection, winding, pause, braking, reverse, 20-240 Hz, teleport passed");
    }
}
