package xi.arsenal;

import org.lwjgl.util.vector.Vector2f;

/** A rigid group per arm: native weapon pivots are never redefined. */
public final class RifleBraceNativeKinematics {
    /** The two complete arm/shoulder groups first clear the head together. */
    public static final float SHARED_FORWARD=13f;
    private RifleBraceNativeKinematics() {}
    public record Solution(boolean reachable,float bodyYaw,float leftAngle,float rightForward,float leftForward,
            Vector2f rightOrigin,Vector2f leftOrigin,float supportError,float leftInward) {
        public Solution(boolean reachable,float bodyYaw,float leftAngle,float rightForward,float leftForward,Vector2f rightOrigin,Vector2f leftOrigin,float supportError){this(reachable,bodyYaw,leftAngle,rightForward,leftForward,rightOrigin,leftOrigin,supportError,0);}
    }
    public static Solution solve(Vector2f body,Vector2f right,Vector2f left,Vector2f palm,
            Vector2f support,Vector2f rightPalm,Vector2f gunGrip,Vector2f head,float facing,float aim,float restLeft,RifleBraceProfile profile){
        if (!profile.scaledRig()) {
            // With the Xi's widely spaced shoulders, a 100-degree torso turn lets the left
            // hand follow the gun even at the full right stop. Limit the torso, not the rifle.
            float minimumYaw = profile == RifleBraceProfile.XI ? -80f : -100f;
            return solve(body, right, left, palm, support, facing, aim, restLeft, minimumYaw);
        }
        if(profile==RifleBraceProfile.HINU)return HiNuBraceKinematics.solve(body,right,left,palm,support,head,facing,aim,restLeft);
        // Right arm remains straight and defines the rifle line. Only the
        // complete left shoulder/forearm group accommodates the support.
        // Its small move is forward/inward under torso armour, never outward.
        float preferred=Math.max(-55,Math.min(25,BimanualRifleKinematics.shortest(facing,aim)-35));
        Vector2f s=BimanualRifleKinematics.rotate(support,aim);float radius=palm.length();
        Solution best=null;float bestScore=Float.POSITIVE_INFINITY;
        for(int step=0;step<=340;step++){
            float yaw=step==0?preferred:preferred+((step&1)==1?1:-1)*((step+1)/2)*.5f;
            if(yaw< -55||yaw>30)continue;
            float turn=BimanualRifleKinematics.shortest(facing+yaw,aim);if(turn<0||turn>60)continue;
            Vector2f r=BimanualRifleKinematics.orbit(right,body,yaw),l=BimanualRifleKinematics.orbit(left,body,yaw);
            Vector2f common=BimanualRifleKinematics.rotate(new Vector2f(profile.sharedForward(),0),facing+yaw);Vector2f.add(r,common,r);Vector2f.add(l,common,l);
            Vector2f h=BimanualRifleKinematics.orbit(head,body,yaw),headToGun=BimanualRifleKinematics.rotate(Vector2f.sub(h,r,null),-aim);
            if(Math.abs(headToGun.y-profile.gunLineLeft())<(profile==RifleBraceProfile.ZETA?10:12))continue;
            Vector2f forward=BimanualRifleKinematics.rotate(new Vector2f(1,0),facing+yaw),leftAxis=new Vector2f(-forward.y,forward.x);
            Vector2f hand=Vector2f.add(r,s,null);
            for(int inward=0;inward<=4;inward++){
                Vector2f shifted=new Vector2f(l.x-leftAxis.x*inward,l.y-leftAxis.y*inward),delta=Vector2f.sub(hand,shifted,null);
                float projection=delta.x*forward.x+delta.y*forward.y,disc=projection*projection-(delta.lengthSquared()-radius*radius);
                if(disc<0)continue;
                for(int branch:new int[]{-1,1}){
                    float extension=projection+branch*(float)Math.sqrt(disc);if(extension<0||extension>6)continue;
                    Vector2f origin=new Vector2f(shifted.x+forward.x*extension,shifted.y+forward.y*extension),reach=Vector2f.sub(hand,origin,null);
                    float angle=BimanualRifleKinematics.angle(reach)-BimanualRifleKinematics.angle(palm),leftTurn=BimanualRifleKinematics.shortest(restLeft+yaw,angle);
                    if(leftTurn< -55||leftTurn>0||BimanualRifleKinematics.rotate(reach,-(facing+yaw)).y>=0)continue;
                    float score=4*(yaw-preferred)*(yaw-preferred)+2*extension*extension+inward*inward;
                    if(score<bestScore){bestScore=score;best=new Solution(true,yaw,angle,profile.sharedForward(),profile.sharedForward()+extension,r,origin,Math.abs(reach.length()-radius),inward);}
                }
            }
        }
        return best==null?empty(right,left):best;
    }

    public static Solution solve(Vector2f body,Vector2f rightOrigin,Vector2f leftOrigin,
            Vector2f leftPalm,Vector2f gunSupport,float facing,float aim,float restLeft) {
        return solve(body, rightOrigin, leftOrigin, leftPalm, gunSupport, facing, aim, restLeft, -100f);
    }

    private static Solution solve(Vector2f body, Vector2f rightOrigin, Vector2f leftOrigin,
            Vector2f leftPalm, Vector2f gunSupport, float facing, float aim, float restLeft, float minimumYaw) {
        float radius=leftPalm.length();
        if(!Float.isFinite(radius)||radius<1)return empty(rightOrigin,leftOrigin);
        float rel=BimanualRifleKinematics.shortest(facing,aim);
        float preferred=Math.max(-85,Math.min(-20,rel-55));
        Vector2f support=BimanualRifleKinematics.rotate(gunSupport,aim);
        Solution best=null;double scoreBest=Double.POSITIVE_INFINITY;
        for(int step=0;step<=180;step++){
            float yaw=step==0?preferred:preferred+((step&1)==1?1:-1)*((step+1)/2);
            if(yaw<minimumYaw||yaw>35)continue;
            float rightTurn=BimanualRifleKinematics.shortest(facing+yaw,aim);
            if(rightTurn<0||rightTurn>60)continue;
            // "Forward" is the posed torso's axis, not the unturned hull axis.
            Vector2f forward=BimanualRifleKinematics.rotate(new Vector2f(1,0),facing+yaw);
            Vector2f r=BimanualRifleKinematics.orbit(rightOrigin,body,yaw);
            Vector2f l=BimanualRifleKinematics.orbit(leftOrigin,body,yaw);
            // Give the support hand a little extra clearance from Xi's large torso.
            for(int leftForward=4;leftForward<=8;leftForward+=2){
                Vector2f left=new Vector2f(l.x+forward.x*leftForward,l.y+forward.y*leftForward);
                Vector2f delta=Vector2f.sub(Vector2f.add(r,support,null),left,null);
                double projection=delta.x*forward.x+delta.y*forward.y;
                double disc=projection*projection-(delta.lengthSquared()-radius*radius);
                if(disc<0)continue;
                for(int branch:new int[]{-1,1}){
                    float rightForward=(float)(-projection+branch*Math.sqrt(disc));
                    // The common forward move already gives clearance; keep the
                    // right-only adjustment small so its shoulder stays attached.
                    if(rightForward<0||rightForward>7)continue;
                    Vector2f right=new Vector2f(r.x+forward.x*rightForward,r.y+forward.y*rightForward);
                    Vector2f hand=Vector2f.add(right,support,null),toHand=Vector2f.sub(hand,left,null);
                    float leftAngle=BimanualRifleKinematics.angle(toHand)-BimanualRifleKinematics.angle(leftPalm);
                    float leftTurn=BimanualRifleKinematics.shortest(restLeft+yaw,leftAngle);
                    if(leftTurn< -55||leftTurn>0)continue;
                    Vector2f inward=BimanualRifleKinematics.rotate(toHand,-(facing+yaw));
                    if(inward.y>=0)continue;
                    // Prefer clearance in front of the torso, but only while the
                    // shoulder/arm/gun group stays within its bounded movement.
                    Vector2f fromBody=BimanualRifleKinematics.rotate(Vector2f.sub(hand,body,null),-aim);
                    double score=3*(yaw-preferred)*(yaw-preferred)+.25*rightForward*rightForward+2*leftForward*leftForward
                            +.04*leftTurn*leftTurn+Math.max(0,10-fromBody.x)*Math.max(0,10-fromBody.x);
                    if(score>=scoreBest)continue;
                    Vector2f shared=new Vector2f(forward.x*SHARED_FORWARD,forward.y*SHARED_FORWARD);
                    Vector2f.add(right,shared,right);Vector2f.add(left,shared,left);
                    best=new Solution(true,yaw,leftAngle,rightForward+SHARED_FORWARD,leftForward+SHARED_FORWARD,right,left,
                            Math.abs(toHand.length()-radius));scoreBest=score;
                }
            }
        }
        return best==null?empty(rightOrigin,leftOrigin):best;
    }
    private static Solution empty(Vector2f r,Vector2f l){return new Solution(false,0,0,0,0,new Vector2f(r),new Vector2f(l),Float.POSITIVE_INFINITY);}
}
