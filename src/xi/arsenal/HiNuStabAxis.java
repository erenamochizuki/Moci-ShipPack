package xi.arsenal;
import org.lwjgl.util.vector.Vector2f;
/** Fixed saber axis, counter-rotating forearm; no independent limb translations. */
public final class HiNuStabAxis {
 public record Plan(float axis,float halfTurn,boolean reachable){}
 private HiNuStabAxis(){}
 public static float ease(float x){float t=Math.max(0,Math.min(1,x));return t*t*t*(10+t*(-15+6*t));}
 public static Plan solve(Vector2f toTarget,Vector2f shoulder,Vector2f aperture,float facing){float distance=toTarget.length(),bearing=BimanualRifleKinematics.angle(toTarget),axis=bearing,half=35;boolean reachable=distance>1;
  for(int i=0;i<12&&reachable;i++){half=Math.min(35,75-Math.abs(BimanualRifleKinematics.shortest(facing,axis)));if(half<12){reachable=false;break;}Vector2f k=Vector2f.add(BimanualRifleKinematics.rotate(shoulder,half),aperture,null);if(Math.abs(k.y)>=distance){reachable=false;break;}axis=bearing-(float)Math.toDegrees(Math.asin(k.y/distance));}
  half=Math.min(35,75-Math.abs(BimanualRifleKinematics.shortest(facing,axis)));return new Plan(axis,half,reachable&&half>=12);
 }
 /** Find a reachable straight stab while the other hand remains fixed to a heavy hull. */
 public static Plan solveHeld(Vector2f target,Vector2f grip,Vector2f left,Vector2f right,Vector2f aperture,float facing,float palmLength,float palmAngle){
  Plan base=solve(target,left,aperture,facing);if(!base.reachable())return base;
  Plan best=new Plan(base.axis(),base.halfTurn(),false);float bestCost=Float.POSITIVE_INFINITY;
  Vector2f difference=Vector2f.sub(right,left,null);
  for(float half=base.halfTurn();half>=12;half-=1)for(int step=-60;step<=60;step++){
   float delta=step*.5f,axis=base.axis()+delta;if(Math.abs(BimanualRifleKinematics.shortest(facing,axis))+half>74)continue;
   float line= BimanualRifleKinematics.rotate(left,half).y;
   boolean valid=true;
   for(int i=0;i<=24;i++){
    float q=half*(1-2*i/24f),normal=normal(grip,axis)-line-BimanualRifleKinematics.rotate(difference,q).y;
    if(Math.abs(normal)>palmLength-3){valid=false;break;}
    float along=(float)Math.sqrt(palmLength*palmLength-normal*normal);
    float joint=(float)Math.toDegrees(Math.atan2(normal,along))-q-palmAngle;
    if(Math.abs(joint)>80){valid=false;break;}
   }
   float cost=Math.abs(delta)*2+(base.halfTurn()-half)*.7f;
   if(valid&&cost<bestCost){bestCost=cost;best=new Plan(axis,half,true);}
  }
  return best;
 }
 public static float torso(float progress,float half){return half*(1-2*ease(progress));}
 public static float joint(float progress,float half){return -torso(progress,half);}
 /** Retraction follows the actual native blade fade instead of a second guessed timer. */
 public static float withdrawProgress(float start,float charge,float initial){float t=Math.max(0,Math.min(1,charge/Math.max(.001f,initial)));return Math.max(0,Math.min(start,start*(start>=.999f?t:1-ease(1-t))));}
 public static float normal(Vector2f v,float axis){double r=Math.toRadians(axis);return -v.x*(float)Math.sin(r)+v.y*(float)Math.cos(r);}
}
