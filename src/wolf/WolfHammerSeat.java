package wolf;

import org.lwjgl.util.vector.Vector2f;

/** First solid face seen by the cable, in the 36 x 199 mace sprite's local coordinates. */
final class WolfHammerSeat {
    // Outline includes the gaps above both lugs and the handle that can occlude the head.
    private static final float[] DEFAULT_X={0,6,7,9,10,17,18,13,8,3,2,1,-1,-2,-3,-8,-13,-18,-17,-10,-9,-7,-6};
    private static final float[] DEFAULT_Y={99,91,70,53,46,52,48,44,39,34,29,-99,-99,29,34,39,44,48,52,46,53,70,91};
    private static final float[] DEFAULT_AIM_X={0,0,0,6,-6,8,-8,12,-12};
    private static final float[] DEFAULT_AIM_Y={52,70,88,43,43,52,52,46,46};

    private final float[] X,Y,AIM_X,AIM_Y;
    private final float neck;
    WolfHammerSeat(boolean giant){
        if(giant){
            X=new float[]{0,3,10,11,18,18,14,16,18,32,18,15,4,3,5,5,-5,-5,-3,-4,-15,-18,-32,-18,-16,-14,-18,-18,-11,-10,-3};
            Y=new float[]{147,138,130,115,103,93,84,65,51,41,33,24,16,-96,-102,-116,-116,-102,-96,16,24,33,41,51,65,84,93,103,115,130,138};
            AIM_X=new float[]{0,0,0,9,-9,12,-12,18,-18};
            AIM_Y=new float[]{54,91,123,36,36,87,87,42,42};
            neck=18f;
        }else{
            X=DEFAULT_X;Y=DEFAULT_Y;AIM_X=DEFAULT_AIM_X;AIM_Y=DEFAULT_AIM_Y;neck=34f;
        }
    }

    final Vector2f surface=new Vector2f(), seat=new Vector2f(), direction=new Vector2f();
    private int preferred=-1;

    void reset(){preferred=-1;}

    boolean select(float fromX,float fromY){
        float best=Float.POSITIVE_INFINITY;
        int chosen=-1;
        for(int i=0;i<AIM_X.length;i++){
            float dx=AIM_X[i]-fromX,dy=AIM_Y[i]-fromY;
            float length=(float)Math.hypot(dx,dy);
            if(length<.01f)continue;
            dx/=length;dy/=length;
            float first=Float.POSITIVE_INFINITY,next=Float.POSITIVE_INFINITY,incidence=0f;
            for(int a=X.length-1,b=0;b<X.length;a=b++){
                float ex=X[b]-X[a],ey=Y[b]-Y[a],den=dx*ey-dy*ex;
                if(Math.abs(den)<.00001f)continue;
                float ax=X[a]-fromX,ay=Y[a]-fromY;
                float t=(ax*ey-ay*ex)/den,edge=(ax*dy-ay*dx)/den;
                if(t<0 || edge<0 || edge>=1)continue;
                if(t<first){
                    next=first;first=t;incidence=Math.abs(den)/(float)Math.hypot(ex,ey);
                }else if(t<next)next=t;
            }
            if(!Float.isFinite(next))continue;
            float sy=fromY+dy*first,thickness=next-first;
            if(sy<neck || thickness<4f)continue;
            // Prefer solid backing and a clean bite over clipping a fin or grazing a parallel face.
            float score=first+20f*(1-incidence)+2f*Math.max(0f,12f-thickness)-(i==preferred?3f:0);
            if(score>=best)continue;
            best=score;chosen=i;
            direction.set(dx,dy);surface.set(fromX+dx*first,sy);
            float depth=Math.min(8f,thickness*.50f);
            seat.set(surface.x+depth*dx,surface.y+depth*dy);
        }
        if(chosen<0)return false;
        preferred=chosen;return true;
    }
}
