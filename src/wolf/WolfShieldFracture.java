package wolf;

import java.util.Random;

/** Distances run inward from the grip in material coordinates of the native field. */
final class WolfShieldFracture {
    private static final int INTERVALS=40;
    // Transverse positions measured on the stock 48px crack textures. Each row samples a
    // single native fracture, not the surrounding decals. Rows 0/3 are from variant 0.
    private static final int[][] TRACES={
        {24,24,22,24,24,23,21,18,17,15,14,12,11,11,8,5,5},
        {14,15,15,12,11,11,11,11,10,9,7,7,7,5,4,5,7},
        {35,37,38,38,38,36,32,28,26,24,22,21,20,20,15,11,9},
        {28,29,28,30,32,33,34,35,36,37,38,40,40,40,40,40,40},
        {36,38,38,36,34,29,27,25,23,22,22,23,24,25,26,27,29}
    };
    final float maxDepth;
    private final float phase;
    private final float[] path=new float[INTERVALS+1],yieldAt=new float[INTERVALS+1];
    private final float[][] compliance=new float[2][INTERVALS+1],opening=new float[2][INTERVALS+1];
    private final float[][] pin=new float[2][INTERVALS+1];
    private float firstSpan=-1f;
    private int released=1;
    private float front=1f/INTERVALS, mouth;
    WolfShieldFracture(float radius,Random random){
        maxDepth=Math.min(142f,radius*.57f);
        phase=random.nextFloat()*6.28f;
        int spine=random.nextInt(TRACES.length),secondary=(spine+1+random.nextInt(TRACES.length-1))%TRACES.length;
        boolean reverse=random.nextBoolean();
        float reach=Math.min(radius*.075f,18f)*(random.nextBoolean()?1f:-1f);
        float lean=(2f*random.nextFloat()-1f)*.70f;
        for(int i=0;i<=INTERVALS;i++){
            float s=i/(float)INTERVALS;
            path[i]=reach*(trace(spine,reverse,s)+.24f*trace(secondary,!reverse,s)+lean*s);
            for(int side=0;side<2;side++)
                compliance[side][i]=trace((secondary+side+1)%TRACES.length,side==0,s);
        }
        // Adjacent pieces release together; the next intact stretch can still bear load.
        for(int i=2;i<=INTERVALS;){
            int count=Math.min(INTERVALS-i+1,3+random.nextInt(6));
            float threshold=Math.max(yieldAt[i-1]+.035f,.035f+.87f*i/INTERVALS+random.nextFloat()*.045f);
            for(int j=0;j<count;j++)yieldAt[i++]=threshold+.009f*j/count;
        }
        for(int side=0;side<2;side++){
            for(int pos=4+random.nextInt(4);pos<INTERVALS-2;pos+=7+random.nextInt(7)){
                float hold=.42f+.37f*random.nextFloat();
                pin[side][pos-1]=.44f*hold;pin[side][pos]=hold;pin[side][pos+1]=.72f*hold;
            }
        }
    }
    private static float trace(int index,boolean reverse,float s){
        int[] row=TRACES[index];
        float t=reverse?1f-s:s, at=t*(row.length-1);
        int k=Math.min(row.length-2,(int)at);
        float a=row[k]+(row[k+1]-row[k])*(at-k);
        return (a-row[0]-(row[row.length-1]-row[0])*t)/6f;
    }
    void advance(float dt,float pull,float halfSpan){
        if(firstSpan<0f)firstSpan=halfSpan;
        mouth=halfSpan;
        float load=Math.min(pull,.12f+Math.max(0f,halfSpan-firstSpan)/17f);
        while(released<INTERVALS && load>=yieldAt[released+1])released++;
        front=Math.min(released/(float)INTERVALS,front+3.3f*dt);
        int last=Math.min(INTERVALS,(int)Math.ceil(front*INTERVALS));
        for(int i=0;i<=last;i++){
            float s=i/(float)INTERVALS,behind=Math.max(0f,Math.min(1f,(front-s)*10f));
            for(int side=0;side<2;side++){
                float grain=compliance[side][i];
                float local=Math.max(0f,Math.min(1f,(pull-yieldAt[i]-.11f+.13f*grain)*3.4f));
                float ligament=pin[side][i];
                float slip=Math.max(0f,Math.min(1f,(load-yieldAt[i]-.19f-ligament*.45f)*13f));
                float widthLoss=1f-ligament*(1f-.58f*slip);
                float want=mouth*(1f-s)*behind*(.08f+.92f*local)*(.93f+.22f*grain)*widthLoss;
                float response=1f-(float)Math.exp(-dt*(18f+7f*local));
                opening[side][i]+=(want-opening[side][i])*response;
            }
        }
        opening[0][0]=mouth;opening[1][0]=mouth;
    }
    float depth(){return Math.max(.1f,maxDepth*front);}
    // u is relative to the current visible tip. Look up the original strip before
    // sampling a bend, so the advancing tip reveals it rather than stretching it.
    float lip(int side,float u,float time){
        u=Math.max(0f,Math.min(1f,u));
        float s=front*(1f-u),at=s*INTERVALS;
        int i=Math.min(INTERVALS-1,(int)at);
        float f=at-i;
        float[] bank=opening[side<0?0:1];
        float width=(bank[i]+(bank[i+1]-bank[i])*f)*Math.min(1f,u*13f);
        float ripple=(float)Math.sin(time*10f-22f*s+phase+side)*.065f*Math.min(width,12f)*Math.min(1f,s*22f);
        return path[i]+(path[i+1]-path[i])*f+side*(width+ripple);
    }
}
