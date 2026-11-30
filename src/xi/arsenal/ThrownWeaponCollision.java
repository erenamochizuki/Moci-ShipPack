package xi.arsenal;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;

/** Swept capsule of the real weapon silhouette; no enlarged owner pickup volume. */
final class ThrownWeaponCollision {
    private ThrownWeaponCollision() { }
    private static Vector2f sub(Vector2f a,Vector2f b){return Vector2f.sub(a,b,null);}
    private static float cross(Vector2f a,Vector2f b){return a.x*b.y-a.y*b.x;}
    private static Vector2f closest(Vector2f p,Vector2f a,Vector2f b){Vector2f d=sub(b,a);float den=d.lengthSquared(),u=den<.0001f?0:Math.max(0,Math.min(1,Vector2f.dot(sub(p,a),d)/den));return new Vector2f(a.x+d.x*u,a.y+d.y*u);}
    private static Vector2f intersect(Vector2f a,Vector2f b,Vector2f c,Vector2f d){Vector2f ab=sub(b,a),cd=sub(d,c),ca=sub(c,a);float det=cross(ab,cd);if(Math.abs(det)<.0001f)return null;float t=cross(ca,cd)/det,u=cross(ca,ab)/det;return t>=0&&t<=1&&u>=0&&u<=1?new Vector2f(a.x+t*ab.x,a.y+t*ab.y):null;}
    private static boolean inside(Vector2f p,Vector2f[] poly){boolean positive=false,negative=false;for(int i=0;i<poly.length;i++){float c=cross(sub(poly[(i+1)%poly.length],poly[i]),sub(p,poly[i]));positive|=c>.001f;negative|=c<-.001f;}return !(positive&&negative);}
    static Vector2f contact(Vector2f before,Vector2f now,float facing,float halfLength,float radius,ShipAPI target){
        if(sub(closest(target.getLocation(),before,now),target.getLocation()).length()>target.getCollisionRadius()+halfLength+radius)return null;
        Vector2f axis=BimanualRifleKinematics.rotate(new Vector2f(halfLength,0),facing);
        Vector2f[] polygon={Vector2f.add(before,axis,null),Vector2f.add(now,axis,null),sub(now,axis),sub(before,axis)};
        BoundsAPI bounds=target.getExactBounds();if(bounds==null||bounds.getSegments().isEmpty())return closest(target.getLocation(),before,now);
        bounds.update(target.getLocation(),target.getFacing());float best=Float.POSITIVE_INFINITY;Vector2f point=null;boolean area=sub(before,now).lengthSquared()>.001f&&Math.abs(cross(axis,sub(now,before)))>.001f;
        for(BoundsAPI.SegmentAPI edge:bounds.getSegments()){
            Vector2f a=edge.getP1(),b=edge.getP2();if(area&&(inside(a,polygon)||inside(b,polygon)))return new Vector2f(a);
            for(int i=0;i<polygon.length;i++){
                Vector2f c=polygon[i],d=polygon[(i+1)%polygon.length],hit=intersect(a,b,c,d);if(hit!=null)return hit;
                for(Vector2f p:new Vector2f[]{c,d}){Vector2f q=closest(p,a,b);float gap=sub(p,q).lengthSquared();if(gap<best){best=gap;point=q;}}
                for(Vector2f p:new Vector2f[]{a,b}){float gap=sub(p,closest(p,c,d)).lengthSquared();if(gap<best){best=gap;point=p;}}
            }
        }
        return best<=radius*radius?new Vector2f(point):null;
    }
}
