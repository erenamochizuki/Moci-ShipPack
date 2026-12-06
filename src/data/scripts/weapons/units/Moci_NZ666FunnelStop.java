package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.mobilesuit.Moci_NZ666FieldShape;
import org.lazywizard.lazylib.CollisionUtils;
import org.lwjgl.util.vector.Vector2f;
import java.util.HashMap;
import java.util.Map;

final class Moci_NZ666FunnelStop {
    private static final int CLEARANCE = 10;
    private final Map<String,Moci_NZ666FieldShape> silhouettes = new HashMap<>();

    static float targetRadius(CombatEntityAPI target) {
        if (!(target instanceof ShipAPI ship)) return 0;
        ShieldAPI shield = ship.getShield();
        if (shield == null || !shield.isOn()) return ship.getCollisionRadius();
        return Math.max(ship.getCollisionRadius(),shield.getRadius()+Misc.getDistance(ship.getLocation(),shield.getLocation()));
    }

    boolean allowed(Vector2f point, ShipAPI drone, CombatEntityAPI target, float range, CombatEngineAPI engine) {
        if (Misc.getDistance(target.getLocation(),point) > range) {
            if (!(target instanceof ShipAPI ship)) return false;
            Vector2f hit = CollisionUtils.getCollisionPoint(point,ship.getLocation(),ship);
            if (hit == null || Misc.getDistance(hit,point) > range) {
                ShieldAPI shield = ship.getShield();
                if (shield == null || !shield.isOn()) return false;
                hit = Misc.intersectSegmentAndCircle(point,ship.getLocation(),shield.getLocation(),shield.getRadius());
                if (hit == null || !shield.isWithinArc(hit) || Misc.getDistance(hit,point)>range) return false;
            }
        }
        SpriteAPI craft = drone.getSpriteAPI();
        float footprint = .5f*(float)Math.hypot(craft.getWidth(),craft.getHeight());
        for (ShipAPI ship : engine.getShips()) {
            if (ship.getOwner() != 1-drone.getOwner() || !ship.isAlive() || ship.isPhased()
                    || ship.getCollisionClass() == CollisionClass.NONE) continue;
            if (overlaps(ship,point,footprint)) return false;
        }
        return true;
    }

    private boolean overlaps(ShipAPI ship, Vector2f point, float footprint) {
        SpriteAPI sprite = ship.getSpriteAPI();
        float dx = point.x-ship.getLocation().x, dy = point.y-ship.getLocation().y;
        float distanceSquared = dx*dx+dy*dy;
        if (sprite != null && sprite.getWidth()>0 && sprite.getHeight()>0) {
            float w=sprite.getWidth(), h=sprite.getHeight();
            float cx=sprite.getCenterX()<0 ? w*.5f : sprite.getCenterX();
            float cy=sprite.getCenterY()<0 ? h*.5f : sprite.getCenterY();
            double a=Math.toRadians(ship.getFacing()-90f), c=Math.cos(a), s=Math.sin(a);
            float x=(float)(dx*c+dy*s)+cx, y=h-(float)(dy*c-dx*s)-cy;
            Object active=ship.getCustomData().get(Moci_NZ666WingPose.ACTIVE_SPRITE);
            String path=active instanceof String frame ? frame : ship.getHullSpec().getSpriteName();
            if (path!=null) {
                if (!silhouettes.containsKey(path)) {
                    try { silhouettes.put(path,Moci_NZ666FieldShape.load(path,CLEARANCE)); }
                    catch (IllegalStateException e) {
                        silhouettes.put(path,null);
                        Global.getLogger(Moci_NZ666FunnelStop.class).warn("Unavailable funnel clearance sprite: "+path,e);
                    }
                }
                Moci_NZ666FieldShape mask=silhouettes.get(path);
                if (mask!=null) return mask.overlapsDisc(x,y,w,h,footprint);
            }
        }
        float radius = ship.getCollisionRadius()+footprint+CLEARANCE;
        return distanceSquared <= radius*radius;
    }
}
