package xi.arsenal;
import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;

/** Visible fist sweep, prioritizing the actual active shield arc before native hull edges. */
public final class HiNuMeleeContact {
 public record Touch(Vector2f point,boolean shield) {public Touch{point=new Vector2f(point);}}
 private HiNuMeleeContact(){}
 private static Vector2f closest(Vector2f p,Vector2f a,Vector2f b){Vector2f d=Vector2f.sub(b,a,null);float den=d.lengthSquared(),t=den<.00001f?0:Math.max(0,Math.min(1,Vector2f.dot(Vector2f.sub(p,a,null),d)/den));return new Vector2f(a.x+d.x*t,a.y+d.y*t);}
 private static float cross(Vector2f a,Vector2f b){return a.x*b.y-a.y*b.x;}
 public static Touch sweep(Vector2f a,Vector2f b,ShipAPI target,float radius){
  ShieldAPI shield=target.getShield();if(shield!=null&&shield.isOn()){
   Vector2f center=shield.getLocation(),nearest=closest(center,a,b),d=Vector2f.sub(nearest,center,null);float distance=d.length();
   if(distance<=shield.getRadius()+radius){
    Vector2f along=Vector2f.sub(b,a,null),offset=Vector2f.sub(a,center,null);float aa=along.lengthSquared(),bb=2*Vector2f.dot(offset,along),cc=offset.lengthSquared()-shield.getRadius()*shield.getRadius(),disc=bb*bb-4*aa*cc;
    if(aa>.00001f&&disc>=0)for(float t:new float[]{(-bb-(float)Math.sqrt(disc))/(2*aa),(-bb+(float)Math.sqrt(disc))/(2*aa)})if(t>=0&&t<=1){Vector2f p=new Vector2f(a.x+along.x*t,a.y+along.y*t);if(shield.isWithinArc(p))return new Touch(p,true);}
    // A fist starting well inside the bubble cannot grab a distant shield shell.
    if(distance>=Math.max(0,shield.getRadius()-radius)){if(distance<.001f)d.set(1,0);else d.scale(1/distance);d.scale(shield.getRadius());Vector2f p=Vector2f.add(center,d,null);if(shield.isWithinArc(p))return new Touch(p,true);}
   }
  }
  Vector2f nearest=closest(target.getLocation(),a,b);if(Vector2f.sub(nearest,target.getLocation(),null).length()>target.getCollisionRadius()+radius)return null;
  BoundsAPI bounds=target.getExactBounds();if(bounds==null||bounds.getSegments().isEmpty()){Vector2f d=Vector2f.sub(nearest,target.getLocation(),null);if(d.lengthSquared()<1)return new Touch(nearest,false);d.normalise().scale(target.getCollisionRadius());return new Touch(Vector2f.add(target.getLocation(),d,null),false);}
  bounds.update(target.getLocation(),target.getFacing());Vector2f best=null;float distance=Float.POSITIVE_INFINITY;
  for(BoundsAPI.SegmentAPI edge:bounds.getSegments()){Vector2f c=edge.getP1(),d=edge.getP2(),ab=Vector2f.sub(b,a,null),cd=Vector2f.sub(d,c,null);float det=cross(ab,cd);
   if(Math.abs(det)>.0001f){Vector2f ca=Vector2f.sub(c,a,null);float t=cross(ca,cd)/det,u=cross(ca,ab)/det;if(t>=0&&t<=1&&u>=0&&u<=1)return new Touch(new Vector2f(a.x+t*ab.x,a.y+t*ab.y),false);}
   for(Vector2f v:new Vector2f[]{a,b}){Vector2f q=closest(v,c,d);float gap=Vector2f.sub(v,q,null).lengthSquared();if(gap<distance){distance=gap;best=q;}}
   for(Vector2f v:new Vector2f[]{c,d}){float gap=Vector2f.sub(v,closest(v,a,b),null).lengthSquared();if(gap<distance){distance=gap;best=v;}}
  }
  return distance<=radius*radius?new Touch(best,false):null;
 }
}
