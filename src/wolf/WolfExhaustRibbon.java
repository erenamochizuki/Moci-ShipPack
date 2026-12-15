package wolf;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** World-space samples and two-pass blue flame shared by articulated nozzles. */
public class WolfExhaustRibbon {
    private static final float STEP=1f/100f, LIFE=.50f;
    private static final int SIZE=54;
    private final float[] x=new float[SIZE],y=new float[SIZE],dir=new float[SIZE],power=new float[SIZE],boosts=new float[SIZE];
    private final float[] cx=new float[SIZE+1],cy=new float[SIZE+1],level=new float[SIZE+1],ages=new float[SIZE+1],foreground=new float[SIZE+1],jet=new float[SIZE+1];
    // One normal and two widths per section, shared by both strokes and both hull layers.
    private final float[] normalX = new float[SIZE+1], normalY = new float[SIZE+1], uv = new float[SIZE+1];
    private final float[] outerWidth = new float[SIZE+1], innerWidth = new float[SIZE+1];
    private final float[] outerFade = new float[SIZE+1], innerFade = new float[SIZE+1];
    private final Vector2f previous=new Vector2f();
    private float lipOffsetX,lipOffsetY;
    private float previousDir,previousPower,previousBoost,remainder;
    protected float thrust;
    private int newest,count;
    private boolean ready;

    public void restart() { ready=false; count=0; remainder=0; }

    public void sampleWorld(Vector2f center, float angle, float dt, float strength, float boost) {
        lipOffsetX=lipOffsetY=0f;
        float dx=center.x-previous.x,dy=center.y-previous.y;
        if(!ready || dt>.12f || dx*dx+dy*dy>130*130) {
            count=0;remainder=0;ready=true;
        } else {
            float turn=(angle-previousDir+900)%360-180;
            for(float t=STEP-remainder;t<=dt;t+=STEP){
                float f=t/dt;
                newest=(newest+1)%SIZE;count=Math.min(SIZE,count+1);
                x[newest]=previous.x+f*dx;y[newest]=previous.y+f*dy;
                boosts[newest]=previousBoost+f*(boost-previousBoost);
                dir[newest]=previousDir+f*turn;power[newest]=previousPower+f*(strength-previousPower);
            }
            remainder=(remainder+dt)%STEP;
        }
        previous.set(center);previousDir=angle;previousPower=strength;previousBoost=boost;
    }
    /** Sample continuous flow, then attach the rendered root to the visible nozzle on this sprite frame. */
    public void sampleAtNozzle(Vector2f flowCenter, Vector2f lip, float angle, float dt, float strength, float boost) {
        sampleWorld(flowCenter,angle,dt,strength,boost);
        lipOffsetX=lip.x-flowCenter.x;
        lipOffsetY=lip.y-flowCenter.y;
    }

    public void drawWorld(ShipAPI ship, SpriteAPI tex, Vector2f mouth, float angle,
                          boolean articulated, boolean nozzlePass, boolean underOnly, float widthScale) {
        drawWorld(ship,tex,mouth,angle,articulated,nozzlePass,underOnly,widthScale,1,0);
    }

    /** Miniature thrusters keep the sampled bends and both flame passes within a world-space length. */
    public void drawShortWorld(ShipAPI ship, SpriteAPI tex, Vector2f mouth, float angle,
                               float widthScale, float maxLength) {
        drawWorld(ship,tex,mouth,angle,false,false,true,widthScale,1,maxLength);
    }

    /** A cut jet keeps its last world-space lip and flow history while the wing turns away. */
    public void drawReleased(ShipAPI ship,SpriteAPI tex,float width,float opacity) {
        drawWorld(ship,tex,previous,previousDir,false,false,true,width,opacity,0);
    }

    private void drawWorld(ShipAPI ship, SpriteAPI tex, Vector2f mouth, float angle,
                          boolean articulated, boolean nozzlePass, boolean underOnly, float widthScale,float opacity,
                          float maxLength) {
        int points = prepare(ship, mouth, angle, articulated, underOnly, widthScale, maxLength);
        drawPrepared(points, tex, ship.getCombinedAlphaMult()*opacity, nozzlePass);
    }

    /** Geometry is owned by this ribbon and remains valid until its next prepare call. */
    final int prepare(ShipAPI ship, Vector2f mouth, float angle, boolean articulated, boolean underOnly,
                      float widthScale, float maxLength) {
        if(count<2)return 0;
        cx[0]=mouth.x; cy[0]=mouth.y; level[0]=previousPower;
        ages[0]=0;jet[0]=previousBoost;
        double facing=Math.toRadians(ship.getFacing());
        float forwardX=(float)Math.cos(facing),forwardY=(float)Math.sin(facing);
        Vector2f anchor = underOnly ? mouth : ship.getLocation();
        float hullX=anchor.x,hullY=anchor.y;
        int n=1;
        // Integrate historical flow directions outwards from the current lip. Near the
        // nozzle, freshly emitted gas follows its axis even during a rapid torso swing.
        for(int j=0;j<count;j++){
            float age=remainder+j*STEP;
            if(age>=LIFE)break;
            if(age<.0001f)continue;
            int k=(newest-j+SIZE)%SIZE;
            float interval=age-ages[n-1];
            float turn=(dir[k]-angle+900)%360-180;
            float turnLimit=Math.min(98f,age*470f);
            double heading=Math.toRadians(angle+Math.max(-turnLimit,Math.min(turnLimit,turn)));
            jet[n]=boosts[k];
            float jetSpeed=48f+82f*power[k]+310f*jet[n];
            float drift=Math.min(1,age/.12f);
            float dx=(float)Math.cos(heading)*jetSpeed*interval+(x[k]-hullX)*drift;
            float dy=(float)Math.sin(heading)*jetSpeed*interval+(y[k]-hullY)*drift;
            if(underOnly){
                // Nozzle motion changes the historical flow tangent. Bound its curvature so a
                // fast pivot cannot reverse adjacent quad-strip normals and produce a fan.
                float fx=(float)Math.cos(heading), fy=(float)Math.sin(heading);
                float along=Math.max(jetSpeed*interval*.5f,dx*fx+dy*fy);
                float cross=Math.max(-.55f*along,Math.min(.55f*along,-dx*fy+dy*fx));
                dx=along*fx-cross*fy;dy=along*fy+cross*fx;
            }
            cx[n]=cx[n-1]+dx; cy[n]=cy[n-1]+dy;
            level[n]=previousPower+(power[k]-previousPower)*drift;
            if(articulated)level[n]=Math.max(level[n],.60f*thrust*Math.max(0,1-age/.045f));
            ages[n++]=age;
            hullX=x[k]; hullY=y[k];
        }
        if(n<3)return 0;
        if(lipOffsetX!=0f || lipOffsetY!=0f){
            // Blend across a section of the jet. A discrete pixel step never enters the downstream history.
            for(int i=0;i<n;i++){
                float u=Math.max(0f,1f-ages[i]/.30f);
                float weight=u*u*(3f-2f*u);
                cx[i]+=lipOffsetX*weight;
                cy[i]+=lipOffsetY*weight;
            }
        }
        if(maxLength>0){
            float length=0;
            for(int i=1;i<n;i++)length+=(float)Math.hypot(cx[i]-cx[i-1],cy[i]-cy[i-1]);
            float limit=maxLength*Math.min(1,ages[n-1]/.10f);
            if(length>limit){
                float scale=limit/length;
                for(int i=1;i<n;i++){
                    cx[i]=mouth.x+(cx[i]-mouth.x)*scale;
                    cy[i]=mouth.y+(cy[i]-mouth.y)*scale;
                }
            }
        }
        // Only the portion crossing the carried weapon needs the higher layer.
        // During articulated poses that pass runs immediately after stowed.png.
        for(int i=0;i<n;i++) {
            if (underOnly) {
                // The newborn jet has a finite leading edge before its history fills.
                float tip=Math.min(1f,(ages[n-1]-ages[i])/.065f);
                foreground[i]=1f-tip;
                continue;
            }
            float dx=cx[i]-ship.getLocation().x,dy=cy[i]-ship.getLocation().y;
            float outside;
            if(articulated){
                outside=(float)Math.hypot(dx,dy)-70f;
            }else{
                float across=-forwardY*dx+forwardX*dy;
                float along=forwardX*dx+forwardY*dy;
                // The stock hull bakes the 113 x 12 stowed weapon into its rear sprite.
                outside=Math.max(Math.abs(across-1.5f)-60f,Math.abs(along+29f)-10f);
            }
            foreground[i]=1f-Math.max(0,Math.min(1,outside/5f));
        }
        for(int i=0;i<n;i++){
            int prev=Math.max(0,i-1),next=Math.min(n-1,i+1);
            float dx=cx[next]-cx[prev],dy=cy[next]-cy[prev];
            float inv=1f/Math.max(.001f,(float)Math.hypot(dx,dy));
            float age=ages[i];
            float u=Math.min(1,age/LIFE);
            normalX[i] = -dy*inv;
            normalY[i] = dx*inv;
            uv[i] = .50f+.48f*u;
            float root = Math.min(1f, age/.038f);
            root = root*root*(3f-2f*root);
            float size = .46f+.54f*level[i];
            float taper = 1-.70f*u;
            float lip = .34f+.66f*root;
            float boost = jet[i]*(1f-(float)Math.exp(-age/.045f));
            outerWidth[i] = widthScale*5.2f*size*taper*lip*(1f+boost*1.85f*(1f-.55f*u));
            innerWidth[i] = widthScale*2.05f*size*taper*lip*(1f+boost*1.45f*(1f-.55f*u));
            outerFade[i] = (1-u)*root;
            innerFade[i] = (1-u)*(1-u)*root;
        }
        return n;
    }

    final void drawPrepared(int n, SpriteAPI tex, float alpha, boolean nozzlePass) {
        if (n < 3) return;
        stroke(n, tex, alpha, false, nozzlePass);
        stroke(n, tex, alpha, true, nozzlePass);
    }

    private void stroke(int n, SpriteAPI tex, float alpha, boolean core, boolean nozzlePass) {
        float[] widths = core ? innerWidth : outerWidth;
        float[] fades = core ? innerFade : outerFade;
        float tw = tex.getTexWidth(), th = tex.getTexHeight();
        glBegin(GL_QUAD_STRIP);
        for(int i=0;i<n;i++){
            float fade = fades[i]*(nozzlePass ? foreground[i] : 1f-foreground[i]);
            if(core)glColor4f(.62f,.89f,1f,alpha*level[i]*fade);
            else glColor4f(.16f,.54f,1f,alpha*level[i]*fade);
            float nx=normalX[i]*widths[i], ny=normalY[i]*widths[i];
            float tx=uv[i]*tw;
            glTexCoord2f(tx,.012f*th);glVertex2f(cx[i]-nx,cy[i]-ny);
            glTexCoord2f(tx,.988f*th);glVertex2f(cx[i]+nx,cy[i]+ny);
        }
        glEnd();
    }
}
