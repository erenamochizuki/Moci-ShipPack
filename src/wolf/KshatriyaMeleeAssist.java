package wolf;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;

/** Resolves the same surface lock as a Wolf claw sweep. Only the NZ-666 flight controller applies thrust. */
public final class KshatriyaMeleeAssist {
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final Vector2f sightLocal=new Vector2f(), outwardLocal=new Vector2f();
    private final Vector2f contact=new Vector2f();
    private ShipAPI target;
    private float reach,age;

    public KshatriyaMeleeAssist(CombatEngineAPI engine,ShipAPI ship) {
        this.engine=engine;
        this.ship=ship;
    }

    public void begin(float bladeLength) {
        age=0f;
        reach=bladeLength+105f;
        WolfAim aim=WolfAim.resolve(engine,ship,0f);
        target=aim.target;
        Vector2f sight=new Vector2f(aim.pointX,aim.pointY);
        if (target==null) {
            target=nearbyTarget();
            if (target==null) return;
            sight.set(target.getLocation());
        }
        Vector2f origin=ship.getLocation();
        Vector2f p=WolfClawSurface.hullOrShield(target,origin,sight);
        if (p==null) p=sight;
        Vector2f outward=Vector2f.sub(origin,p,null);
        float gap=outward.length();
        if (gap>reach || gap<.01f) { target=null; return; }
        // The blade can reach across the wings. Stop before the armor envelopes touch.
        outward.scale((bladeLength*.94f)/gap);
        outwardLocal.set(WolfGrip.rotate(outward.x,outward.y,-target.getFacing()));
        sightLocal.set(WolfGrip.rotate(sight.x-target.getLocation().x,sight.y-target.getLocation().y,-target.getFacing()));
        contact.set(p);
    }

    private ShipAPI nearbyTarget() {
        ShipAPI best=null;
        float score=Float.POSITIVE_INFINITY;
        Vector2f origin=ship.getLocation(), axis=WolfGrip.rotate(1,0,ship.getFacing());
        FogOfWarAPI fog=engine.getFogOfWar(ship.getOwner());
        for (ShipAPI other : engine.getShips()) {
            if (!WolfAim.attackable(engine,ship,other) || fog!=null && !fog.isVisible(other)) continue;
            float radius=other.getCollisionRadius();
            if (other.getShield()!=null && other.getShield().isOn()) radius=Math.max(radius,
                    other.getShield().getRadius()+Vector2f.sub(other.getShield().getLocation(),other.getLocation(),null).length());
            if (Vector2f.sub(other.getLocation(),origin,null).lengthSquared()>(reach+radius)*(reach+radius)) continue;
            Vector2f p=WolfClawSurface.hullOrShield(other,origin,other.getLocation());
            if (p==null) continue;
            Vector2f ray=Vector2f.sub(p,origin,p);
            float gap=ray.length(), alignment=Vector2f.dot(ray,axis)/Math.max(.01f,gap);
            float rank=gap+48f*(1f-alignment);
            if (gap<=reach && alignment>=.34f && rank<score) { score=rank; best=other; }
        }
        return best;
    }

    public boolean update(float dt) {
        if (target==null) return false;
        if (!WolfAim.attackable(engine,ship,target) || !engine.isAwareOf(ship.getOwner(),target)) {
            target=null; return false;
        }
        Vector2f sight=WolfGrip.rotate(sightLocal.x,sightLocal.y,target.getFacing());
        sight.translate(target.getLocation().x,target.getLocation().y);
        Vector2f p=WolfClawSurface.hullOrShield(target,ship.getLocation(),sight);
        contact.set(p==null?sight:p);
        if (Vector2f.sub(contact,ship.getLocation(),null).lengthSquared()>reach*reach*1.44f) {
            target=null; return false;
        }
        age+=dt;
        return true;
    }

    public float bearing() {
        return (float)Math.toDegrees(Math.atan2(contact.y-ship.getLocation().y,contact.x-ship.getLocation().x));
    }

    public boolean velocity(Vector2f out) {
        if (target==null) return false;
        Vector2f offset=WolfGrip.rotate(outwardLocal.x,outwardLocal.y,target.getFacing());
        offset.translate(contact.x-ship.getLocation().x,contact.y-ship.getLocation().y);
        float gap=offset.length();
        float speed=Math.min(430f*(1f-(float)Math.exp(-age/.05f)),Math.max(0f,gap-1.5f)*8f);
        offset.scale(speed/Math.max(.01f,gap));
        Vector2f.add(target.getVelocity(),offset,out);
        return true;
    }
}
