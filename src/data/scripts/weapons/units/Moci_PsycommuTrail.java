package data.scripts.weapons.units;

import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

/** Seven world-space afterimages sampled on the same clock for funnels and funnel missiles. */
public final class Moci_PsycommuTrail {
    private static final float STEP=.011f;
    private final float[] x=new float[7], y=new float[7], angle=new float[7];
    private final boolean[] below=new boolean[7];
    private int head,count;
    private float clock;

    public void reset() { head=count=0; clock=0; }
    public void sample(float dt,float oldX,float oldY,Vector2f p,float facing,boolean under) {
        if (dt<=0) return;
        clock+=dt;
        while (clock>=STEP) {
            clock-=STEP;
            float t=1-clock/dt;
            x[head]=oldX+(p.x-oldX)*t; y[head]=oldY+(p.y-oldY)*t;
            angle[head]=facing-90; below[head]=under;
            head=(head+1)%x.length; count=Math.min(count+1,x.length);
        }
    }
    public void draw(SpriteAPI sprite,Vector2f p,boolean under) {
        for (int k=count-1;k>=0;k--) {
            int i=(head-1-k+x.length)%x.length;
            if (below[i]!=under) continue;
            float separation=(float)Math.hypot(x[i]-p.x,y[i]-p.y);
            if (separation<2) continue;
            float fade=1-k/(float)x.length;
            sprite.setAlphaMult(.48f*fade*Math.min(1,separation/9));
            sprite.setAngle(angle[i]); sprite.renderAtCenter(x[i],y[i]);
        }
    }
}
