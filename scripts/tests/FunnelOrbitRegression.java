package data.scripts.weapons.units;

import org.lwjgl.util.vector.Vector2f;

public final class FunnelOrbitRegression {
    public static void main(String[] args) {
        for (int rotation = 0; rotation < 360; rotation += 15) {
            for (int burst = 0; burst < 3; burst++) {
                Vector2f[] points = new Vector2f[24];
                int front = 0, back = 0;
                for (int i = 0; i < points.length; i++) {
                    Vector2f p = points[i] = new Vector2f();
                    float z = Moci_NZ666FunnelOrbit.project(i, burst, rotation, 500f, 0f, p);
                    if (Math.abs(p.lengthSquared() + z*z - 250000f) > .25f)
                        throw new AssertionError("Orbit is not spherical");
                    if (z > 10f) front++;
                    if (z < -10f) back++;
                    for (int j = 0; j < i; j++) {
                        float dx = p.x - points[j].x, dy = p.y - points[j].y;
                        if (dx*dx + dy*dy < 130f*130f) throw new AssertionError("Stacked funnels");
                    }
                    if ((i & 1) == 1 && Vector2f.add(p, points[i-1], null).lengthSquared() > .01f)
                        throw new AssertionError("Opposed attack pair lost");
                }
                if (front < 10 || back < 10) throw new AssertionError("Missing depth");
            }
        }
        System.out.println("Funnels: 72 projected attack formations passed.");
    }
}
