package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.hullmods.mobilesuit.Moci_NZ666FieldShape;
import org.lwjgl.util.vector.Vector2f;

/** A staging bearing follows the target's translation. Hull rotation only changes the clearance radius. */
final class XiMissileApproach {
    private final float fraction, clearance;
    private final Moci_NZ666FieldShape silhouette;
    private double bearing;
    private float radius, sampledFacing;
    private boolean usingGap;
    private boolean replanned;
    private final Vector2f world = new Vector2f();
    final Vector2f flyBy = new Vector2f();
    private final float legX, legY;
    boolean maneuvering = true, aiming, diving;
    float aimTime;

    XiMissileApproach(MissileAPI missile, ShipAPI target, float lane, float clearance, float fraction) {
        this.fraction = fraction;
        this.clearance = clearance;
        silhouette = loadSilhouette(target);
        selectPoint(target, partialShield(target));

        Vector2f goal = point(target), start = missile.getLocation();
        float dx = goal.x - start.x, dy = goal.y - start.y;
        float length = (float) Math.hypot(dx, dy);
        double course = length < 1 ? Math.toRadians(missile.getFacing()) : Math.atan2(dy, dx);
        float offset = Math.copySign(Math.max(140, Math.min(360, length * .31f))
                * (.72f + .28f * Math.abs(lane)), lane);
        flyBy.set(start.x + dx * .45f - (float) Math.sin(course) * offset,
                start.y + dy * .45f + (float) Math.cos(course) * offset);
        legX = flyBy.x - start.x;
        legY = flyBy.y - start.y;
    }

    private static Moci_NZ666FieldShape loadSilhouette(ShipAPI target) {
        SpriteAPI sprite = target.getSpriteAPI();
        if (sprite == null || sprite.getWidth() <= 0 || sprite.getHeight() <= 0) return null;
        String path = target.getHullSpec().getSpriteName();
        Object frame = target.getCustomData().get("moci.nz666.wingSpritePath");
        if (frame instanceof String active) path = active;
        if (path == null) return null;
        try {
            return Moci_NZ666FieldShape.load(path, 0);
        } catch (IllegalStateException badTexture) {
            Global.getLogger(XiMissileApproach.class).warn("Unavailable missile target silhouette " + path, badTexture);
            return null;
        }
    }

    private static ShieldAPI partialShield(ShipAPI target) {
        ShieldAPI shield = target.getShield();
        if (shield == null || !shield.isOn() || shield.getRadius() <= 0) return null;
        float arc = shield.getActiveArc();
        return arc > 0 && arc < 359.99f ? shield : null;
    }

    void updateShield(ShipAPI target) {
        if (aiming) return;
        ShieldAPI shield = partialShield(target);
        Vector2f p = point(target), origin = target.getLocation();
        if (usingGap && shield == null) {
            // During the fly-by all bearings are available again. On final approach keep
            // the selected station so dropping the shield cannot send a missile back around.
            if (maneuvering) selectPoint(target, null);
            usingGap = false;
        }
        // One new opening may be chosen in transit. A tracking omni shield cannot restart the attack indefinitely.
        if (!replanned && shield != null && (!usingGap || covered(origin, p.x - origin.x, p.y - origin.y, shield))) {
            selectPoint(target, shield);
            replanned = true;
        } else if (Math.abs(Math.IEEEremainder(target.getFacing() - sampledFacing, 360)) > 10) {
            measureRadius(target);
        }
    }

    // Check where the actual inbound course pierces the shield, including displaced shield centers.
    private static boolean covered(Vector2f origin, double dx, double dy, ShieldAPI shield) {
        double length = Math.hypot(dx, dy);
        if (length == 0) return false;
        dx /= length;
        dy /= length;
        Vector2f center = shield.getLocation();
        double cx = center.x - origin.x, cy = center.y - origin.y;
        double along = cx * dx + cy * dy, side = cx * dy - cy * dx;
        double discriminant = shield.getRadius() * (double) shield.getRadius() - side * side;
        if (discriminant < 0) return false;
        double chord = Math.sqrt(discriminant);
        return onShield(along + chord, dx, dy, cx, cy, shield)
                || onShield(along - chord, dx, dy, cx, cy, shield);
    }

    private static boolean onShield(double t, double dx, double dy, double cx, double cy, ShieldAPI shield) {
        if (t < 0) return false;
        double bearing = Math.toDegrees(Math.atan2(t * dy - cy, t * dx - cx));
        return Math.abs(Math.IEEEremainder(bearing - shield.getFacing(), 360)) <= shield.getActiveArc() * .5;
    }

    private void selectPoint(ShipAPI target, ShieldAPI shield) {
        usingGap = shield != null;
        double rotation = Math.toRadians(target.getFacing() - 90);
        double local = fraction * 2 * Math.PI;
        if (shield != null) {
            float gap = 360 - shield.getActiveArc();
            float margin = Math.min(14, gap * .22f);
            double opening = Math.toRadians(shield.getFacing() + 180 + (fraction - .5) * (gap - 2 * margin));
            Vector2f center = shield.getLocation(), origin = target.getLocation();
            double dx = center.x - origin.x + Math.cos(opening) * shield.getRadius();
            double dy = center.y - origin.y + Math.sin(opening) * shield.getRadius();
            double worldAngle = Math.atan2(dy, dx);
            // A displaced shield can lie entirely outside the hull pivot. Its far rim may hide its gap.
            if (covered(origin, dx, dy, shield)) {
                worldAngle = Math.atan2(origin.y - center.y, origin.x - center.x) + (fraction - .5) * Math.PI;
            }
            local = worldAngle - rotation;
        }
        bearing = local + rotation;
        measureRadius(target);
    }

    private void measureRadius(ShipAPI target) {
        sampledFacing = target.getFacing();
        double local = bearing - Math.toRadians(sampledFacing - 90);
        float nx = (float) Math.cos(local), ny = (float) Math.sin(local);
        radius = silhouette == null ? Float.NaN
                : silhouette.standoffRadius(nx, ny, target.getSpriteAPI(), clearance);
        if (!Float.isFinite(radius)) radius = boundsRadius(target, bearing, clearance);
    }

    // For articulated hulls with a transparent root sprite, intersect the clearance-expanded native edges.
    private static float boundsRadius(ShipAPI target, double angle, float clearance) {
        BoundsAPI bounds = target.getExactBounds();
        double farthest = Double.NEGATIVE_INFINITY;
        if (bounds != null) {
            Vector2f origin = target.getLocation();
            bounds.update(origin, target.getFacing());
            double nx = Math.cos(angle), ny = Math.sin(angle);
            for (BoundsAPI.SegmentAPI edge : bounds.getSegments()) {
                Vector2f a = edge.getP1(), b = edge.getP2();
                double ax = (a.x-origin.x)*nx + (a.y-origin.y)*ny, ay = (a.y-origin.y)*nx - (a.x-origin.x)*ny;
                double bx = (b.x-origin.x)*nx + (b.y-origin.y)*ny, by = (b.y-origin.y)*nx - (b.x-origin.x)*ny;
                if (Math.abs(ay) <= clearance) {
                    farthest = Math.max(farthest, ax + Math.sqrt(clearance*clearance - ay*ay));
                }
                double ex = bx-ax, ey = by-ay, len = Math.hypot(ex, ey);
                if (ey == 0) continue;
                // Outward side of the capsule in ray-aligned coordinates; the end caps are the vertices above.
                double normalY = -Math.copySign(1, ey) * ex / len;
                double u = -(ay + clearance*normalY) / ey;
                if (u >= 0 && u <= 1) farthest = Math.max(farthest, ax + u*ex + clearance*Math.abs(ey)/len);
            }
        }
        return farthest > 0 ? (float) farthest : target.getCollisionRadius() + clearance;
    }

    boolean onFlyByLeg(Vector2f here) {
        if (maneuvering) {
            float dx = flyBy.x - here.x, dy = flyBy.y - here.y;
            maneuvering = dx*dx + dy*dy > 65*65 && dx*legX + dy*legY > 0;
        }
        return maneuvering;
    }

    Vector2f point(ShipAPI target) {
        world.set(target.getLocation().x + (float)Math.cos(bearing) * radius,
                target.getLocation().y + (float)Math.sin(bearing) * radius);
        return world;
    }
}
