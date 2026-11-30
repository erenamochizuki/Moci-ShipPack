package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** Wrap the vanilla flame texture along each nozzle's recent exhaust in world space. */
final class WolfExhaust extends BaseCombatLayeredRenderingPlugin {
    private final ShipAPI ship;
    private final Ribbon[] flames;
    private final SpriteAPI texture,aperture;

    WolfExhaust(ShipAPI ship,EngineSlotAPI left,EngineSlotAPI right) {
        super(CombatEngineLayers.BELOW_SHIPS_LAYER);
        this.ship=ship;
        flames=new Ribbon[]{new Ribbon(left),new Ribbon(right)};
        try{Global.getSettings().loadTexture("graphics/fx/particlealpha64linear.png");}
        catch(java.io.IOException e){throw new IllegalStateException("Missing native aperture falloff",e);}
        aperture=Global.getSettings().getSprite("graphics/fx/particlealpha64linear.png");
        texture=Global.getSettings().getSprite("graphics/fx/engineflame32.png");
    }

    private boolean poseDrawsRoots;

    @Override public java.util.EnumSet<CombatEngineLayers> getActiveLayers() {
        return java.util.EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER,CombatEngineLayers.ABOVE_SHIPS_LAYER);
    }

    void setPoseDrawsRoots(boolean active) {
        poseDrawsRoots = active;
    }

    void renderOverStowedWeapon() {
        if(poseDrawsRoots)renderFlames(true);
    }

    void sample(int side,float dt,float thrust,float motion,float boost) {
        flames[side].thrust=thrust;
        flames[side].sample(ship,dt,thrust*motion,boost*thrust);
    }
    @Override public float getRenderRadius(){return ship.getCollisionRadius()+360f;}
    @Override public boolean isExpired(){return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);}
    @Override public void render(CombatEngineLayers layer,ViewportAPI view) {
        boolean above=layer==CombatEngineLayers.ABOVE_SHIPS_LAYER;
        if(!above || !poseDrawsRoots)renderFlames(above);
    }

    private void renderFlames(boolean nozzlePass) {
        var engine=Global.getCombatEngine();
        if(ship.isPhased() || !ship.isAlive() || !engine.isAwareOf(0,ship) || ship.getCombinedAlphaMult()<=.01f)return;
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT);
        try {
            glEnable(GL_TEXTURE_2D);glEnable(GL_BLEND);glDisable(GL_ALPHA_TEST);glDisable(GL_CULL_FACE);
            glBlendFunc(GL_SRC_ALPHA,GL_ONE);
            texture.bindTexture();
            for(Ribbon flame:flames)flame.draw(ship,texture,poseDrawsRoots,nozzlePass);
            if(nozzlePass){
                aperture.bindTexture();
                for(Ribbon flame:flames){
                    if(flame.thrust<=0)continue;
                    Vector2f p=flame.slot.computePosition(ship.getLocation(),ship.getFacing());
                    float radius=2.6f+.55f*flame.thrust;
                    glColor4f(.36f,.73f,1f,(.52f+.35f*flame.thrust)*ship.getCombinedAlphaMult());
                    glBegin(GL_QUADS);
                    glTexCoord2f(0,0);glVertex2f(p.x-radius,p.y-radius);
                    glTexCoord2f(aperture.getTexWidth(),0);glVertex2f(p.x+radius,p.y-radius);
                    glTexCoord2f(aperture.getTexWidth(),aperture.getTexHeight());glVertex2f(p.x+radius,p.y+radius);
                    glTexCoord2f(0,aperture.getTexHeight());glVertex2f(p.x-radius,p.y+radius);
                    glEnd();
                }
            }
        } finally { glPopAttrib(); }
    }

    private static final class Ribbon {
        private static final float STEP=1f/100f, LIFE=.50f;
        private static final int SIZE=54;
        private final EngineSlotAPI slot;
        private final float[] x=new float[SIZE],y=new float[SIZE],dir=new float[SIZE],power=new float[SIZE],boosts=new float[SIZE];
        private final float[] cx=new float[SIZE+1],cy=new float[SIZE+1],level=new float[SIZE+1],ages=new float[SIZE+1],foreground=new float[SIZE+1],jet=new float[SIZE+1];
        private final Vector2f previous=new Vector2f();
        private float previousDir,previousPower,previousBoost,remainder,thrust;
        private int newest,count;
        private boolean ready;

        Ribbon(EngineSlotAPI slot){this.slot=slot;}
        void sample(ShipAPI ship,float dt,float strength,float boost) {
            Vector2f center=ship.getLocation();
            float angle=slot.computeMidArcAngle(ship.getFacing());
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
        void draw(ShipAPI ship,SpriteAPI tex,boolean articulated,boolean nozzlePass) {
            if(count<2)return;
            Vector2f mouth=slot.computePosition(ship.getLocation(),ship.getFacing());
            float angle=slot.computeMidArcAngle(ship.getFacing());
            cx[0]=mouth.x; cy[0]=mouth.y; level[0]=previousPower;
            ages[0]=0;jet[0]=previousBoost;
            double facing=Math.toRadians(ship.getFacing());
            float forwardX=(float)Math.cos(facing),forwardY=(float)Math.sin(facing);
            float hullX=ship.getLocation().x,hullY=ship.getLocation().y;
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
                cx[n]=cx[n-1]+dx; cy[n]=cy[n-1]+dy;
                level[n]=previousPower+(power[k]-previousPower)*drift;
                if(articulated)level[n]=Math.max(level[n],.60f*thrust*Math.max(0,1-age/.045f));
                ages[n++]=age;
                hullX=x[k]; hullY=y[k];
            }
            if(n<3)return;
            // Only the portion crossing the carried weapon needs the higher layer.
            // During articulated poses that pass runs immediately after stowed.png.
            for(int i=0;i<n;i++) {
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
            stroke(n,tex,ship.getCombinedAlphaMult(),false,nozzlePass);
            stroke(n,tex,ship.getCombinedAlphaMult(),true,nozzlePass);
        }
        private void stroke(int n,SpriteAPI tex,float alpha,boolean core,boolean nozzlePass){
            glBegin(GL_QUAD_STRIP);
            for(int i=0;i<n;i++){
                int prev=Math.max(0,i-1),next=Math.min(n-1,i+1);
                float dx=cx[next]-cx[prev],dy=cy[next]-cy[prev];
                float inv=1f/Math.max(.001f,(float)Math.hypot(dx,dy));
                float age=ages[i];
                float u=Math.min(1,age/LIFE);
                float width=(core?2.05f:5.2f)*(.46f+.54f*level[i])*(1-.70f*u);
                // Round the leading cross-section at the lip before opening into the plume.
                float root=Math.min(1f,age/.038f);
                root=root*root*(3f-2f*root);
                width*=.34f+.66f*root;
                // The faster exhaust opens downstream of the lip, then tapers into a blue jet.
                float opening=1f-(float)Math.exp(-age/.045f);
                width*=1f+jet[i]*opening*(core?1.45f:1.85f)*(1f-.55f*u);
                float fade=(1-u)*(core?1-u:1)*root;
                fade*=nozzlePass?foreground[i]:1f-foreground[i];
                if(core)glColor4f(.62f,.89f,1f,alpha*level[i]*fade);
                else glColor4f(.16f,.54f,1f,alpha*level[i]*fade);
                float nx=-dy*inv*width,ny=dx*inv*width;
                float tx=(.50f+.48f*u)*tex.getTexWidth();
                glTexCoord2f(tx,.012f*tex.getTexHeight());glVertex2f(cx[i]-nx,cy[i]-ny);
                glTexCoord2f(tx,.988f*tex.getTexHeight());glVertex2f(cx[i]+nx,cy[i]+ny);
            }
            glEnd();
        }
    }
}
