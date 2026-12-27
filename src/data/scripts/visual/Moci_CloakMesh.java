package data.scripts.visual;

import org.lwjgl.BufferUtils;

import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;

import static data.scripts.visual.Moci_CloakMotion.*;

/**
 * 斩魂者的俯视布面。XY 为投影，Z 只参与折痕、受光与布面自身遮挡。
 * 同一场的所有可见机体轮流使用同一套顶点和索引缓冲，不往战场深度缓冲写数据。
 */
final class Moci_CloakMesh {
    static final int COLS = 48, ROWS = 36, STRIDE = COLS + 1;
    static final int COUNT = STRIDE * (ROWS + 1);
    private static final int TRIANGLES = COLS * ROWS * 2;
    private static final float DU = 1f / COLS, DV = 1f / ROWS;
    private static final int SAMPLES = 8192;
    private static final float[] SINE = new float[SAMPLES];
    private static final int[] VELVET = {
            0x150d1b, 0x230f20, 0x321022, 0x431224, 0x561628, 0x6a1a2c,
            0x7c202f, 0x912733, 0xa3323b, 0xbf494a, 0xdf6c60
    };
    private static final float[] COLOR = new float[256 * 3];

    static {
        for (int i = 0; i < SAMPLES; i++) SINE[i] = (float) Math.sin(i * (TAU / SAMPLES));
        // Preserve broad cel shadows and a softer falloff inside each fold.
        for (int i = 0; i < 256; i++) {
            float light = i * (1f / 255f);
            float band = (int) (light * 6f + .48f) * (1f / 6f);
            float value = (light * .39f + band * .61f) * 10f;
            int a = Math.min(9, (int) value);
            for (int c = 0; c < 3; c++) {
                int shift = (2 - c) * 8;
                int lo = (VELVET[a] >> shift) & 255;
                int hi = (VELVET[a + 1] >> shift) & 255;
                COLOR[3 * i + c] = (lo + (hi - lo) * (value - a)) * (1f / 255f);
            }
        }
    }

    private static float sin(float angle) {
        return SINE[(int) (angle * (SAMPLES / TAU)) & (SAMPLES - 1)];
    }

    private static float cos(float angle) { return sin(angle + TAU * .25f); }

    final FloatBuffer xy = BufferUtils.createFloatBuffer(COUNT * 2);
    final FloatBuffer uv = BufferUtils.createFloatBuffer(COUNT * 2);
    final FloatBuffer colors = BufferUtils.createFloatBuffer(COUNT * 4);
    final ShortBuffer indices = BufferUtils.createShortBuffer(TRIANGLES * 3);

    private final float[] x = new float[COUNT], y = new float[COUNT];
    private final float[] z = new float[COUNT], ridges = new float[COUNT];
    private final short[] faces = new short[TRIANGLES * 3];
    private final int[] depth = new int[TRIANGLES], counts = new int[128];
    private final Pose row = new Pose(), side = new Pose();

    Moci_CloakMesh() {
        int at = 0;
        for (int j = 0; j <= ROWS; j++) {
            for (int i = 0; i <= COLS; i++) {
                // The hem mask is 256 x 256. Inset the UVs by half a texel to exclude the opposite edge.
                uv.put((.5f + 255f * i * DU) * (1f / 256f));
                uv.put(1f - (.5f + 255f * j * DV) * (1f / 256f));
                if (j == ROWS || i == COLS) continue;
                int k = j * STRIDE + i;
                faces[at++] = (short) k;
                faces[at++] = (short) (k + 1);
                faces[at++] = (short) (k + STRIDE);
                faces[at++] = (short) (k + STRIDE);
                faces[at++] = (short) (k + 1);
                faces[at++] = (short) (k + STRIDE + 1);
            }
        }
        uv.flip();
    }

    void build(Moci_CloakMotion motion, float worldX, float worldY, float r, float g, float b, float alpha) {
        float w = motion.phase, a = motion.now.yaw;
        float mx = -sin(a) * 7f, my = cos(a) * 7f;
        xy.clear();
        for (int j = 0; j <= ROWS; j++) {
            float v = j * DV, lag = v * (.41f + .08f * v);
            motion.sample(lag, row);
            motion.sample(.85f * v, side);
            float billow = sin(3*w - 4.8f*v + .3f) + .45f*sin(5*w - 7.5f*v + 2.8f);
            float turn = 1.42f*(row.yaw - a) + .12f*(side.yaw - a) + v*row.wind;
            float angle = a + Math.max(-1.35f, Math.min(1.35f, turn)) +
                    v*((.26f - .16f*row.drive)*billow - .14f + .17f*row.flare - .33f*row.stop + .22f*row.recover);
            float length = 105f + 58f*row.drive - 34f*row.tuck + 4f*row.flare - 23f*row.stop + 8f*row.recover;
            float sa = sin(angle), ca = cos(angle);
            if (j != 0) {
                float ds = length * (1f + .085f*sin(4*w - 7*v)*v*(1f - row.drive)) * DV;
                mx -= sa * ds;
                my += ca * ds;
            }
            float cross = a + (angle - a)*(.30f + .34f*v);
            float cx = cos(cross), cy = sin(cross);
            float spread = smooth(v * (1f / .9f));
            float trailing = smooth((v - .44f) * (1f / .56f));
            float roll = smooth((v - .03f) * (1f / .65f));
            float belly = sin(v * TAU * .5f);

            for (int i = 0; i <= COLS; i++) {
                int k = j * STRIDE + i;
                float u = i * DU, s = 2f*u - 1f, sv = s*v, edge = s*s;
                motion.sample(lag + .082f*sv, side);
                float half = 23f + (39f - 36f*side.drive - 19f*side.tuck + 25f*side.flare
                        + 23f*side.stop - 9f*side.recover) * spread;
                half += belly * (6f - 4f*side.drive - 6f*side.tuck + 12f*side.flare + 9f*side.stop);
                float ripple = sin(4*w - 8*v + 3.1f*s + .36f*sin(2*w + 4*s));
                float lift = sin(3*w - 6*v - 2.5f*s + .85f);
                float flick = sin(7*w - 11*v + 6.2f*s + 1.7f);
                float flap = (1f - .42f*side.drive)*(.74f + side.stop*.45f + .24f*side.flare);
                float curl = sin(4*w - 8.4f*v + 2*s) + .35f*sin(5*w - 9*v + 4.5f*s);
                float across = s*half + v*flap*(s*(6*ripple + 3*flick) + edge*6*lift) + 2*sv*sin(3*w - 6*v);
                float along = -edge*(12 - 8*side.drive)*v + flap*(9*lift + 6*ripple + 3*flick)*v
                        + v*v*(6*sin(7*s + 1) - 4*cos(11*s) - side.drive*(10*s + 8*sin(6*s) + 5*edge));
                along += edge*trailing*flap*(5.5f*curl + 5*flick) + sv*(11*side.stop - 9*side.flare);

                float fold = TAU*(u*4.63f + .12f*sin(3*w - 5.5f*v + 5*s) + .125f*sin(10*u + 1.65f*v)
                        + .20f*sin(4.9f*v - 2*w + 3*u)*v + .067f*sin(5*w - 9*v + 7*s)*v);
                float ridge = sin(14*u + v*4.4f - 2*w + sin(w + u*5)*.85f);
                float pleat = sin(13*v - 2*w + 7*u + 2*sin(5*u + w));
                float fan = sin(17.5f*u - 2.1f*v + 1.1f*sin(4*v - 2*w + u*4) + 1.3f);
                float folds = (.78f + .35f*ridge)*sin(fold) + .18f*sin(2*fold + .9f)
                        + .25f*sin(1.93f*fold - 3.7f*v + 1.2f) + .55f*fan + .19f*pleat;
                float strength = (2.4f + 2.3f*spread)*(1f - .27f*side.drive + .39f*sin(4.5f*v + 6*u - 2*w));
                float height = strength*folds + v*(8.3f*lift + 5*ripple)*flap
                        + 4*(1f - edge)*sin(3.5f*v + .7f) + 10*sin(4*v)*side.stop;

                // Fold the selvages back over the front. Every displacement vanishes at v = 0.
                float back = flap*roll*smooth((Math.abs(s) - .68f)*(1f / .32f))*(.53f + .47f*sin(3*w - 7.3f*v + 2.6f*s));
                across -= s*back*(25f + 13f*side.stop);
                along += back*8f;
                across += v*(1.3f*cos(fold) + .75f*sin(1.69f*fold + v*6 - w*3));
                x[k] = mx + cx*across - sa*along;
                y[k] = my + cy*across + ca*along;
                z[k] = height + back*20f;
                ridges[k] = folds + .22f*pleat + .32f*ridge;
                xy.put(worldX + x[k]).put(worldY - y[k]);
            }
        }
        xy.flip();
        shade(r, g, b, alpha);
        order();
    }

    private void shade(float r, float g, float b, float alpha) {
        colors.clear();
        for (int j = 0; j <= ROWS; j++) {
            float occlusion = .21f*(1f - smooth((j*DV - .02f) * 4f));
            for (int i = 0; i <= COLS; i++) {
                int k = j * STRIDE + i;
                int right = i == COLS ? k : k + 1, left = i == 0 ? k : k - 1;
                int bottom = j == ROWS ? k : k + STRIDE, top = j == 0 ? k : k - STRIDE;
                float ax = x[right]-x[left], ay = y[right]-y[left], az = z[right]-z[left];
                float bx = x[bottom]-x[top], by = y[bottom]-y[top], bz = z[bottom]-z[top];
                float nx = ay*bz-az*by, ny = az*bx-ax*bz, nz = ax*by-ay*bx;
                float inv = 1f / (float) Math.sqrt(.0001f + nx*nx + ny*ny + nz*nz);
                float light = (-nx*.56f - ny*.51f + nz*.65f)*inv;
                float shading = .294f + .363f*light + .119f*ridges[k] + z[k]*.0095f - occlusion;
                float back = smooth((.19f - nz*inv) * (1f / .36f));
                shading += back * (.13f + .16f*Math.max(0f, -light) - shading);
                int base = 3 * Math.max(10, Math.min(255, (int) (shading*255f + .5f)));
                colors.put(COLOR[base] * r).put(COLOR[base + 1] * g).put(COLOR[base + 2] * b).put(alpha);
            }
        }
        colors.flip();
    }

    // Stable counting sort by local triangle depth. No whole-scene depth test or per-face allocations.
    private void order() {
        Arrays.fill(counts, 0);
        for (int f = 0; f < TRIANGLES; f++) {
            int i = f * 3;
            float sum = z[faces[i]] + z[faces[i + 1]] + z[faces[i + 2]];
            int bucket = Math.min(127, Math.max(0, (int) (sum * (1f / 3f) + 50f)));
            depth[f] = bucket;
            counts[bucket] += 3;
        }
        int index = 0;
        for (int n = 0; n < counts.length; n++) {
            int size = counts[n];
            counts[n] = index;
            index += size;
        }
        for (int f = 0; f < TRIANGLES; f++) {
            int i = f * 3, bucket = depth[f], at = counts[bucket];
            indices.put(at, faces[i]).put(at + 1, faces[i + 1]).put(at + 2, faces[i + 2]);
            counts[bucket] += 3;
        }
    }
}
