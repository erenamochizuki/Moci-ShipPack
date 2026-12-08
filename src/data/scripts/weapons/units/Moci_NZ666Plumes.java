package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;
import wolf.WolfExhaustRibbon;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;
import static org.lwjgl.opengl.GL11.*;
import static data.scripts.weapons.units.Moci_NZ666PoseDrive.Mode;

/** Four independent animated wings. All sixteen mouths, both ribbon passes and sparks are below armor. */
final class Moci_NZ666Plumes extends BaseCombatLayeredRenderingPlugin {
    // Left-front 210 x 252 sprite, pixel centers. Side, opposite side, auxiliary, main.
    private static final int[][] PIXELS={
        {74,98,88,82,97,72,108,87},{72,102,85,84,90,73,105,87},
        {67,100,85,83,82,68,98,86},{66,105,81,85,71,83,89,96},
        {58,102,73,85,62,90,79,105},{56,110,68,90,55,108,72,121},
        {60,118,71,96,52,121,73,129},{58,126,65,103,51,139,72,145},
        {60,133,67,111,53,151,74,149}
    };
    private final ShipAPI ship;
    private final SpriteAPI texture=Global.getSettings().getSprite("graphics/fx/engineflame32.png");
    private final List<Wing> wings=new ArrayList<>(4);
    private final List<Spark> sparks=new ArrayList<>();
    private final List<Wake> wakes=new ArrayList<>();
    private final ArrayDeque<WolfExhaustRibbon> spareRibbons=new ArrayDeque<>();
    private static final float WAKE_TIME=.50f;
    private static final float NOZZLE_SETTLE_TIME=.055f;
    private final Random random=new Random();
    private float burst;
    private static final class Mouth {
        WolfExhaustRibbon ribbon=new WolfExhaustRibbon();
        final Vector2f pos=new Vector2f(), flowCenter=new Vector2f();
        final Vector2f localGuide=new Vector2f(), localFlow=new Vector2f();
        float angle,width=1,glow;
        boolean lit;
    }
    private static final class Wing {
        final WeaponAPI cover;
        final boolean left,back;
        boolean hasNozzlePose;
        final Mouth[] mouths={new Mouth(),new Mouth(),new Mouth(),new Mouth()};
        Wing(WeaponAPI cover,String slot) {
            this.cover=cover;
            left=slot.startsWith("WING_L"); back=slot.contains("B_COVER");
        }
    }
    private static final class Spark {
        float x,y,vx,vy,dx,dy,life,duration,size;
    }
    private static final class Wake {
        WolfExhaustRibbon ribbon;
        float vx,vy,age,width;
    }
    Moci_NZ666Plumes(ShipAPI ship) {
        super(CombatEngineLayers.UNDER_SHIPS_LAYER);
        this.ship=ship;
        for (WeaponAPI w:ship.getAllWeapons()) {
            String slot=w.getSlot().getId();
            if (slot.startsWith("WING_") && slot.endsWith("_COVER")) wings.add(new Wing(w,slot));
        }
    }
    void sample(float dt, Mode mode, int turn, boolean enabled, float throttle, boolean ignition, boolean saberTurn, int goalLeft, int goalRight, Vector2f assistJet, float aimBurn, float pulseAngle, float steeringJet) {
        if(entity!=null) entity.getLocation().set(ship.getLocation());
        burst=ignition?1:Math.max(0,burst-dt/.34f);
        wakes.removeIf(w -> {
            w.age+=dt;
            if(w.age<WAKE_TIME)return false;
            spareRibbons.add(w.ribbon);
            return true;
        });
        sparks.removeIf(s -> {s.x+=s.vx*dt; s.y+=s.vy*dt; s.life-=dt; return s.life<=0;});
        float follow=(float)-Math.expm1(-dt/NOZZLE_SETTLE_TIME);
        for (Wing wing:wings) {
            int frame=wing.cover.getAnimation().getFrame();
            if(frame<0 || frame>8 || !Moci_NZ666FunnelBay.powered(wing.cover)){
                wing.hasNozzlePose=false;
                for(Mouth mouth:wing.mouths){release(mouth);mouth.glow=0;}
                continue;
            }
            int[] row=PIXELS[wing.back?8-frame:frame];
            double basis=Math.toRadians(wing.cover.getCurrAngle()-90);
            float c=(float)Math.cos(basis),s=(float)Math.sin(basis);
            Vector2f origin=wing.cover.getLocation();
            for(int i=0;i<4;i++) {
                int x=row[2*i],y=row[2*i+1];
                if(wing.back){x+=2; y=245-y;}
                if(!wing.left)x=209-x;
                float dx=x+.5f-105,dy=126-y-.5f;
                Mouth mouth=wing.mouths[i];
                mouth.pos.set(origin.x+c*dx-s*dy,origin.y+s*dx+c*dy);
                // Filter only wing articulation in cover space. Hull translation and rotation stay exact.
                if(!wing.hasNozzlePose || dt>.12f) {
                    mouth.localGuide.set(dx,dy);
                    mouth.localFlow.set(dx,dy);
                } else {
                    mouth.localGuide.translate((dx-mouth.localGuide.x)*follow,(dy-mouth.localGuide.y)*follow);
                    mouth.localFlow.translate((mouth.localGuide.x-mouth.localFlow.x)*follow,
                            (mouth.localGuide.y-mouth.localFlow.y)*follow);
                }
                mouth.flowCenter.set(origin.x+c*mouth.localFlow.x-s*mouth.localFlow.y,
                        origin.y+s*mouth.localFlow.x+c*mouth.localFlow.y);
            }
            wing.hasNozzlePose=true;
            Vector2f a=wing.mouths[0].pos,b=wing.mouths[1].pos;
            float sideAngle=(float)Math.toDegrees(Math.atan2(a.y-b.y,a.x-b.x));
            // Reaction torque for a jet pointing away from its opposite side port.
            float torque=(a.y-ship.getLocation().y)*(a.x-b.x)-(a.x-ship.getLocation().x)*(a.y-b.y);
            int selected=(mode==Mode.FORWARD && turn!=0 || steeringJet>0f) ? (turn*torque>=0?0:1) : -1;
            boolean forward=mode==Mode.FORWARD || (mode==Mode.LEFT && !wing.left)
                    || (mode==Mode.RIGHT && wing.left);
            float thrust = !saberTurn || frame==(wing.left?goalLeft:goalRight) ? throttle : 0f;
            float sideThrust = steeringJet > 0f ? steeringJet : thrust * .5f;
            float bankHeat = saberTurn ? .12f + .55f*thrust : (thrust > 0f ? .6f : 1f);
            for(int i=0;i<4;i++) {
                Mouth m=wing.mouths[i];
                float level = switch (i) {
                    case 3 -> thrust;
                    case 2 -> thrust * .55f;
                    default -> i == selected ? sideThrust : 0f;
                };
                float angle=i<2 ? sideAngle+180*i : ship.getFacing()+(forward?180:0);
                if(i>=2 && !Float.isNaN(pulseAngle))angle=pulseAngle;
                if(i==2)angle+=(wing.left?1:-1)*(forward?-14:14);
                if(i>=2 && !wing.back)angle+=(wing.left?1:-1)*(forward?-24:24);
                if(i>=2 && (assistJet.lengthSquared()>.0001f || Math.abs(aimBurn)>.01f)) {
                    double radians=Math.toRadians(angle);
                    float turnBurn=(wing.left?1f:-1f)*aimBurn*(frame==(wing.left?goalLeft:goalRight)?1f:0f);
                    double facing=Math.toRadians(ship.getFacing());
                    float jetX=(float)Math.cos(radians)*level+(assistJet.x+turnBurn*(float)Math.cos(facing))*(i==3?1f:.55f);
                    float jetY=(float)Math.sin(radians)*level+(assistJet.y+turnBurn*(float)Math.sin(facing))*(i==3?1f:.55f);
                    angle=(float)Math.toDegrees(Math.atan2(jetY,jetX));
                    level=Math.min(1f,(float)Math.hypot(jetX,jetY));
                }
                float heat=enabled && i>=2 && (mode!=Mode.IDLE || !Float.isNaN(pulseAngle)) ? bankHeat : 0;
                m.glow+=(heat-m.glow)*(float)-Math.expm1(-dt/(heat>m.glow?.06f:.20f));
                if(level<.002f){release(m);continue;}
                if(ignition && m.lit)release(m);
                if(m.lit && Math.abs(Math.IEEEremainder(angle-m.angle,360f))>65f)release(m);
                m.angle=angle;
                if(!m.lit)m.ribbon.restart();
                m.lit=true;
                float boost=(saberTurn ? 1.85f : .55f+1.15f*burst)*level;
                boolean pivot=mode==Mode.LEFT || mode==Mode.RIGHT;
                m.width=i==3?(pivot?1.45f:2f)+burst*(pivot?.6f:1.5f):i==2?.95f:.65f;
                m.ribbon.sampleAtNozzle(m.flowCenter,m.pos,m.angle,dt,level,boost);
                if(ignition && i>=2)flash(m,i==3);
            }
        }
    }
    private void release(Mouth m) {
        if(!m.lit)return;
        Wake wake=new Wake();
        wake.ribbon=m.ribbon;wake.width=m.width;
        double angle=Math.toRadians(m.angle);
        wake.vx=.65f*ship.getVelocity().x+64*(float)Math.cos(angle);
        wake.vy=.65f*ship.getVelocity().y+64*(float)Math.sin(angle);
        wakes.add(wake);
        m.ribbon=spareRibbons.isEmpty()?new WolfExhaustRibbon():spareRibbons.removeFirst();
        m.lit=false;
    }
    private void flash(Mouth mouth,boolean main) {
        for(int k=0;k<(main?12:5);k++) {
            double angle=Math.toRadians(mouth.angle+(random.nextFloat()-.5f)*245);
            float dx=(float)Math.cos(angle),dy=(float)Math.sin(angle),speed=(main?160:110)+random.nextFloat()*180;
            Spark s=new Spark();
            s.dx=dx;s.dy=dy;s.size=(main?1.25f:.8f)+random.nextFloat();
            s.x=mouth.pos.x+4*dx;s.y=mouth.pos.y+4*dy;
            s.vx=ship.getVelocity().x+speed*dx;s.vy=ship.getVelocity().y+speed*dy;
            s.life=s.duration=.20f+random.nextFloat()*.20f;sparks.add(s);
        }
    }
    @Override public boolean isExpired(){return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);}
    @Override public float getRenderRadius(){return ship.getCollisionRadius()+600;}
    @Override public void render(CombatEngineLayers layer,ViewportAPI viewport) {
        if(layer!=CombatEngineLayers.UNDER_SHIPS_LAYER || isExpired() || ship.isPhased()
                || !Global.getCombatEngine().isAwareOf(0,ship))return;
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_TEXTURE_BIT|GL_LIGHTING_BIT);
        try {
            glEnable(GL_BLEND);glEnable(GL_TEXTURE_2D);glDisable(GL_ALPHA_TEST);glDisable(GL_CULL_FACE);
            glBlendFunc(GL_SRC_ALPHA,GL_ONE);texture.bindTexture();
            for(Wake w:wakes){
                float t=w.age/WAKE_TIME;
                float fade=1-t*t*(3-2*t);
                glPushMatrix();
                glTranslatef(w.vx*w.age,w.vy*w.age,0);
                w.ribbon.drawReleased(ship,texture,w.width*(1-.36f*t),fade);
                glPopMatrix();
            }
            for(Wing wing:wings) {
                if(wing.cover.getAnimation().getFrame()>8) continue;
                for(Mouth m:wing.mouths)if(m.lit)m.ribbon.drawWorld(ship,texture,m.flowCenter,m.angle,false,false,true,m.width);
            }
            glDisable(GL_TEXTURE_2D);glShadeModel(GL_SMOOTH);
            float alpha=ship.getCombinedAlphaMult();
            for(Wing wing:wings){
                if(wing.cover.getAnimation().getFrame()>8)continue;
                for(int i=2;i<4;i++){
                    Mouth m=wing.mouths[i];
                    if(m.glow<.01f)continue;
                    float ignition=m.lit?burst:0;
                    float radius=(i==3?53:37)*m.glow+(i==3?38:24)*ignition;
                    halo(m.pos,radius,alpha*(.83f*m.glow+.95f*ignition));
                }
            }
            glBegin(GL_QUADS);
            for(Spark s:sparks){
                float t=s.life/s.duration;
                float r=s.size*(.4f+.6f*t),length=4+10*t;
                glColor4f(.16f,.47f,1,0);
                glVertex2f(s.x-s.dx*length,s.y-s.dy*length);
                glColor4f(.38f,.78f,1,alpha*t);glVertex2f(s.x-s.dy*r,s.y+s.dx*r);
                glColor4f(.85f,.96f,1,alpha*t);glVertex2f(s.x+s.dx*2*r,s.y+s.dy*2*r);
                glColor4f(.38f,.78f,1,alpha*t);glVertex2f(s.x+s.dy*r,s.y-s.dx*r);
            }
            glEnd();
        } finally {glPopAttrib();}
    }
    private static final float[] CIRCLE_X=new float[25], CIRCLE_Y=new float[25];
    static {
        for(int i=0;i<CIRCLE_X.length;i++){
            double angle=Math.PI*2*i/(CIRCLE_X.length-1);
            CIRCLE_X[i]=(float)Math.cos(angle);CIRCLE_Y[i]=(float)Math.sin(angle);
        }
    }
    private static void halo(Vector2f pos,float radius,float alpha) {
        glBegin(GL_TRIANGLE_FAN);
        glColor4f(.28f,.75f,1,Math.min(1,alpha));glVertex2f(pos.x,pos.y);
        glColor4f(.05f,.30f,1,0);
        for(int i=0;i<CIRCLE_X.length;i++)glVertex2f(pos.x+radius*CIRCLE_X[i],pos.y+radius*CIRCLE_Y[i]);
        glEnd();
    }
}
