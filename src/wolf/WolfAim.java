package wolf;

import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;
import java.util.List;

public final class WolfAim {
    /** A mission can request continuous facing while its pilot strafes around the native lock. */
    public static final String TRACK_FACING = "moci.wolf.trackFacing";
    static ShipAPI facingTarget(ShipAPI ship) {
        if (!Boolean.TRUE.equals(ship.getCustomData().get(TRACK_FACING))) return null;
        return nativeEnemyLock(com.fs.starfarer.api.Global.getCombatEngine(),ship);
    }
    static float bearingTo(ShipAPI ship, ShipAPI target) {
        Vector2f p=ship.getLocation(), q=target.getLocation();
        return p.x==q.x && p.y==q.y ? ship.getFacing() :
                (float)Math.toDegrees(Math.atan2(q.y-p.y,q.x-p.x));
    }
    static final float SNAP_PIXELS = 24f;
    public enum Source { NATIVE_LOCK, CURSOR_TARGET, CURSOR }
    public final Source source;
    public final ShipAPI target;
    public final float pointX, pointY, heading;

    private WolfAim(Source source, ShipAPI target, Vector2f point, Vector2f origin, float facing) {
        this.source = source;
        this.target = target;
        pointX = point.x;
        pointY = point.y;
        heading = headingFrom(origin, facing);
    }

    static WolfAim follow(ShipAPI pilot,ShipAPI target){
        return new WolfAim(Source.NATIVE_LOCK,target,target.getLocation(),pilot.getLocation(),pilot.getFacing());
    }

    public float headingFrom(Vector2f origin, float fallback) {
        float deltaX = pointX-origin.x, deltaY = pointY-origin.y;
        if (deltaX == 0f && deltaY == 0f) return fallback;
        return ((float)Math.toDegrees(Math.atan2(deltaY, deltaX)) + 360f) % 360f;
    }

    static ShipAPI nativeEnemyLock(CombatEngineAPI engine, ShipAPI pilot) {
        ShipAPI target = pilot.getShipTarget();
        if (target == null || !isEnemy(pilot.getOwner(), target)) return null;
        if (target.isHulk() || target.isPiece() || target.isExpired() || !target.isAlive() || !engine.isEntityInPlay(target)) {
            pilot.setShipTarget(null);
            return null;
        }
        if (attackable(engine,pilot,target)) return target;
        if (target.isPhased()) return null;
        ShipAPI nearest = null;
        float best = Float.POSITIVE_INFINITY;
        for (ShipAPI child : target.getChildModulesCopy()) {
            if (!attackable(engine,pilot,child)) continue;
            Vector2f origin = pilot.getLocation();
            float gap = hullGapSquared(child,origin,Vector2f.sub(child.getLocation(),origin,null).lengthSquared(),child.getCollisionRadius());
            if (gap < best) { best = gap; nearest = child; }
        }
        return nearest;
    }

    // Modules can be struck while attached. Native targetability applies to selecting an
    // aim point; an untargetable armor plate can still physically intercept a swing.
    static boolean solidEnemy(ShipAPI pilot, ShipAPI target) {
        return target != null && isEnemy(pilot.getOwner(), target) && target.isAlive()
                && !target.isHulk() && !target.isPiece() && !target.isExpired() && !target.isPhased()
                && target.getCollisionClass() != com.fs.starfarer.api.combat.CollisionClass.NONE;
    }
    static boolean attackable(CombatEngineAPI engine, ShipAPI pilot, ShipAPI target) {
        return solidEnemy(pilot,target) && target.isTargetable() && engine.isEntityInPlay(target);
    }

    private static boolean isEnemy(int owner, ShipAPI ship) {
        return (owner == 0 || owner == 1) && ship.getOwner() == 1-owner;
    }

    static WolfAim resolve(CombatEngineAPI engine, ShipAPI pilot, float projectileSpeed) {
        Vector2f origin = pilot.getLocation();
        ShipAPI target = nativeEnemyLock(engine, pilot);
        Source source = Source.NATIVE_LOCK;
        if (target == null) {
            Vector2f cursor = pilot.getMouseTarget();
            if (cursor == null) return new WolfAim(Source.CURSOR, null, origin, origin, pilot.getFacing());
            float margin = engine.getViewport().convertScreenWidthToWorldWidth(SNAP_PIXELS);
            target = pick(engine, pilot, cursor, margin);
            if (target == null) return new WolfAim(Source.CURSOR, null, cursor, origin, pilot.getFacing());
            source = Source.CURSOR_TARGET;
        }
        Vector2f point = WolfClawSurface.aim(target,pilot.getMouseTarget());
        if (projectileSpeed > 0f) {
            Vector2f lead = engine.getAimPointWithLeadForAutofire(pilot, 1f, target, projectileSpeed);
            if (lead != null && Float.isFinite(lead.x) && Float.isFinite(lead.y))
                point = Vector2f.add(lead,Vector2f.sub(point,target.getLocation(),null),null);
        }
        return new WolfAim(source, target, point, origin, pilot.getFacing());
    }

    static ShipAPI pick(CombatEngineAPI engine, ShipAPI pilot, Vector2f cursor, float margin) {
        int owner = pilot.getOwner();
        if (owner != 0 && owner != 1) return null;
        FogOfWarAPI fog = engine.getFogOfWar(owner);
        ShipAPI best = null;
        float bestGap = margin*margin, bestCenter = Float.POSITIVE_INFINITY;
        for (ShipAPI ship : engine.getShips()) {
            if (!solidEnemy(pilot,ship) || !ship.isTargetable()) continue;
            Vector2f center = ship.getLocation();
            float deltaX = center.x-cursor.x, deltaY = center.y-cursor.y;
            float distance = deltaX*deltaX + deltaY*deltaY;
            float radius = ship.getCollisionRadius();
            float reach=Math.max(radius,WolfClawSurface.reach(ship))+margin;
            if (distance > reach*reach || !engine.isEntityInPlay(ship) || (fog != null && !fog.isVisible(ship))) continue;
            float gap = WolfClawSurface.componentAt(ship,cursor)!=null?0f:hullGapSquared(ship, cursor, distance, radius);
            if (gap < bestGap || (gap == bestGap && (distance < bestCenter ||
                    (distance == bestCenter && best != null && ship.getId().compareTo(best.getId()) < 0)))) {
                best = ship;
                bestGap = gap;
                bestCenter = distance;
            }
        }
        return best;
    }

    static float hullGapSquared(ShipAPI ship, Vector2f cursor, float centerDistanceSquared, float radius) {
        BoundsAPI bounds = ship.getExactBounds();
        if (bounds != null) {
            bounds.update(ship.getLocation(), ship.getFacing());
            List<BoundsAPI.SegmentAPI> segments = bounds.getSegments();
            if (segments != null && segments.size() >= 3) {
                boolean inside = false;
                float nearest = Float.POSITIVE_INFINITY;
                for (BoundsAPI.SegmentAPI segment : segments) {
                    Vector2f start = segment.getP1(), end = segment.getP2();
                    float edgeX = end.x-start.x, edgeY = end.y-start.y;
                    float mouseX = cursor.x-start.x, mouseY = cursor.y-start.y;
                    if ((start.y > cursor.y) != (end.y > cursor.y) && mouseX < edgeX*mouseY/edgeY) inside = !inside;
                    float length = edgeX*edgeX + edgeY*edgeY;
                    float along = length == 0f ? 0f : Math.max(0f, Math.min(1f, (mouseX*edgeX+mouseY*edgeY)/length));
                    float gapX = mouseX-along*edgeX, gapY = mouseY-along*edgeY;
                    nearest = Math.min(nearest, gapX*gapX + gapY*gapY);
                }
                return inside ? 0f : nearest;
            }
        }
        float gap = Math.max(0f, (float)Math.sqrt(centerDistanceSquared)-radius);
        return gap*gap;
    }
}
