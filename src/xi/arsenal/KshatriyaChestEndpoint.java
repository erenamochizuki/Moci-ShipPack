package xi.arsenal;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import org.lazywizard.lazylib.CollisionUtils;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

import java.util.Arrays;
import java.util.List;

/** Resolves the end of each native NZ-666 beam after collision and I-field interception. */
final class KshatriyaChestEndpoint {
    private final KshatriyaChestCannon cannon;
    final Vector2f tip = new Vector2f();
    boolean hit;
    private boolean atRange;
    private final Vector2f shieldPoint = new Vector2f(), roundHullPoint = new Vector2f();

    private final boolean[] detonated = new boolean[KshatriyaChestCannon.SCATTER_COUNT];
    private boolean volleyActive;
    // A moving target can leave its collision point before the next weapon advance.
    private final BeamAPI[] contactBeams = new BeamAPI[detonated.length];
    private final Vector2f[] contacts = new Vector2f[detonated.length];

    KshatriyaChestEndpoint(KshatriyaChestCannon cannon) {
        this.cannon = cannon;
        for (int i=0; i<detonated.length; i++) {
            contacts[i] = new Vector2f();
        }
    }

    void rememberContact(BeamAPI beam, CombatEntityAPI target, Vector2f point) {
        if (!cannon.emitted || target == null || point == null || beam.getDamageTarget() != target) return;
        int id = cannon.gun.getBeams().indexOf(beam);
        if (id < 0 || id >= cannon.count || detonated[id]) return;
        contacts[id].set(point);
        contactBeams[id] = beam;
    }

    // Called before the native weapon rebuilds its rays for the new world step.
    void advance(CombatEngineAPI engine) {
        if (!cannon.emitted) {
            if (volleyActive) {
                Arrays.fill(detonated,false);
                Arrays.fill(contactBeams,null);
                volleyActive = false;
            }
            return;
        }
        volleyActive = true;
        List<BeamAPI> beams = cannon.gun.getBeams();
        int count = Math.min(beams.size(),cannon.count);
        for (int id=0; id<count; id++) {
            if (detonated[id]) continue;
            BeamAPI beam = beams.get(id); // the engine's barrel order matches the configured offsets
            KshatriyaChestCannon.Ray ray = cannon.rays[id];
            float brightness = beam.getBrightness();
            if (cannon.scatter) brightness *= cannon.waveLight(ray);
            if (brightness <= .08f) continue;
            if (contactBeams[id] == beam && MathUtils.getDistanceSquared(contacts[id],beam.getTo()) <= 1f) {
                // The scatter damage callback already checked travel to this point. Keep the
                // world-space contact even if the target has moved toward the gun this step.
                tip.set(contacts[id]);
                hit = true;
            } else resolve(beam,ray);
            if (!hit && !atRange) continue;
            detonated[id] = true;
            KshatriyaChestFlak.detonate(engine,cannon.gun,new Vector2f(tip),cannon.scatter);
        }
        Arrays.fill(contactBeams,null);
    }

    // Cap the straight portion with the remaining travel along this particular ray.
    // A native damage target may already exist beyond this wave, or behind a clipped I-field ray.
    void resolve(BeamAPI beam,KshatriyaChestCannon.Ray ray){
        Vector2f from=beam.getFrom(),to=beam.getTo();
        float dx=to.x-from.x,dy=to.y-from.y;
        float nativeLength=(float)Math.hypot(dx,dy);
        tip.set(from);
        hit=false;
        atRange=false;
        if(nativeLength<.001f)return;
        float inverse=1f/nativeLength;
        dx*=inverse;dy*=inverse;
        float range=cannon.gun.getRange();
        float curve=cannon.scatter?cannon.curvedDistance(ray):0f;
        float reach=cannon.scatter?cannon.waveReach(ray):range;
        float length=Math.min(nativeLength,Math.max(0f,reach-curve));
        if(length<=0f)return;
        tip.set(from.x+dx*length,from.y+dy*length);

        CombatEntityAPI target=beam.getDamageTarget();
        if(target!=null){
            Vector2f hull=target.getExactBounds()!=null ? CollisionUtils.getCollisionPoint(from,tip,target)
                    : circleEntry(from,dx,dy,length,target.getLocation(),target.getCollisionRadius(),roundHullPoint);
            ShieldAPI shield=target.getShield();
            if(shield!=null && shield.isOn()){
                Vector2f p=circleEntry(from,dx,dy,length,shield.getLocation(),shield.getRadius(),shieldPoint);
                if(p!=null && shield.isWithinArc(p) && (hull==null ||
                        (p.x-hull.x)*dx+(p.y-hull.y)*dy<=0f)){
                    tip.set(p);hit=true;
                    return;
                }
            }
            if(hull!=null){
                tip.set(hull);hit=true;
                return;
            }
        }
        atRange=reach>=range && curve+length>=range-.01f;
    }

    private static Vector2f circleEntry(Vector2f from,float dx,float dy,float length,Vector2f center,
                                        float radius,Vector2f result){
        float x=center.x-from.x,y=center.y-from.y;
        float side=x*dy-y*dx, chord=radius*radius-side*side;
        if(chord<0f)return null;
        float entry=x*dx+y*dy-(float)Math.sqrt(chord);
        if(entry<-.01f || entry>length+.01f)return null;
        float at=Math.max(0f,Math.min(length,entry));
        result.set(from.x+at*dx,from.y+at*dy);
        return result;
    }

}
