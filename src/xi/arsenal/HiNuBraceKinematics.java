package xi.arsenal;
import org.lwjgl.util.vector.Vector2f;

/** Ordinary HiNu only: its real 90x204 left forearm and shallow chest turn.
 * Zeta's short-arm layout and its approved pose are not reused here. */
public final class HiNuBraceKinematics {
 private HiNuBraceKinematics(){}
 public static RifleBraceNativeKinematics.Solution solve(Vector2f body,Vector2f right,Vector2f left,Vector2f palm,Vector2f support,Vector2f head,float facing,float aim,float restLeft){
  float relative=BimanualRifleKinematics.shortest(facing,aim),preferred=relative-28,radius=palm.length();
  Vector2f targetOffset=BimanualRifleKinematics.rotate(support,aim);RifleBraceNativeKinematics.Solution best=null;float bestScore=Float.POSITIVE_INFINITY;
  for(int k=0;k<=48;k++){
   float yaw=relative-22-k*.25f;if(yaw< -50||yaw>25)continue;
   Vector2f forward=BimanualRifleKinematics.rotate(new Vector2f(1,0),facing+yaw),side=new Vector2f(-forward.y,forward.x);
   Vector2f common=new Vector2f(forward.x*3,forward.y*3),r=BimanualRifleKinematics.orbit(right,body,yaw),l=BimanualRifleKinematics.orbit(left,body,yaw);
   Vector2f.add(r,common,r);Vector2f.add(l,common,l);Vector2f hand=Vector2f.add(r,targetOffset,null);
   Vector2f h=BimanualRifleKinematics.orbit(head,body,yaw),headRay=BimanualRifleKinematics.rotate(Vector2f.sub(h,r,null),-aim);if(Math.abs(headRay.y+6)<12)continue;
   for(int inward=0;inward<=4;inward++){
    Vector2f root=new Vector2f(l.x-side.x*inward,l.y-side.y*inward),d=Vector2f.sub(hand,root,null);float projection=d.x*forward.x+d.y*forward.y,disc=projection*projection-(d.lengthSquared()-radius*radius);if(disc<0)continue;
    for(int branch:new int[]{-1,1}){
     float move=projection+branch*(float)Math.sqrt(disc);if(move<0||move>8)continue;
     Vector2f origin=new Vector2f(root.x+forward.x*move,root.y+forward.y*move),reach=Vector2f.sub(hand,origin,null);float angle=BimanualRifleKinematics.angle(reach)-BimanualRifleKinematics.angle(palm),turn=BimanualRifleKinematics.shortest(restLeft+yaw,angle);
     if(turn< -55||turn>0||BimanualRifleKinematics.rotate(reach,-(facing+yaw)).y>=0)continue;
     float score=8*(yaw-preferred)*(yaw-preferred)+move*move+inward*inward;
     if(score<bestScore){bestScore=score;best=new RifleBraceNativeKinematics.Solution(true,yaw,angle,3,3+move,r,origin,Math.abs(reach.length()-radius),inward);}
    }
   }
  }
  return best==null?new RifleBraceNativeKinematics.Solution(false,0,0,0,0,new Vector2f(right),new Vector2f(left),Float.POSITIVE_INFINITY):best;
 }
}
