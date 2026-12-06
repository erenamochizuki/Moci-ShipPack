package data.scripts.combat.optics;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import java.awt.Color;
import java.util.IdentityHashMap;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** Visual reflection from the first struck facet of the animated armor silhouette. */
public final class Moci_ArmorBeamReflection extends BaseCombatLayeredRenderingPlugin {
    private static final float MAX_LENGTH=380f;
    private static final float[] DISTANCE={0f,.16f,.43f,.69f,.88f,1f};
    private static final float[] BRIGHTNESS={1f,.98f,.78f,.50f,.21f,0f};
    // Cross sections evolve from one hot contact to two broad bands of scattered light.
    private static final float[] SIDE={-1f,-.76f,-.57f,-.37f,-.16f,0f,.22f,.44f,.62f,.82f,1f};
    private static final float[] NEAR={0f,.08f,.19f,.48f,.84f,1f,.77f,.40f,.17f,.06f,0f};
    private static final float[] FAR={0f,.17f,.70f,.39f,.18f,.20f,.25f,.48f,.84f,.30f,0f};
    private final ShipAPI ship;
    private final IdentityHashMap<BeamAPI,Glint> glints=new IdentityHashMap<>();

    private static final class Glint {
        final Vector2f contact=new Vector2f();
        float direction,length,width,power,wanted,spread;
        Color core,fringe;
        boolean anchored;
    }

    public Moci_ArmorBeamReflection(ShipAPI ship){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.ship=ship;
    }
    @Override public boolean isExpired(){return !ship.isAlive();}
    @Override public float getRenderRadius(){return ship.getCollisionRadius()+MAX_LENGTH*1.05f+16f;}

    @Override public void advance(float dt){
        entity.getLocation().set(ship.getLocation());
        if(dt<=0f || Global.getCombatEngine().isPaused())return;
        for(Glint g:glints.values())g.wanted=0f;
        BoundsAPI bounds=ship.getExactBounds();
        if(bounds!=null){
            for(BeamAPI beam:Global.getCombatEngine().getBeams()){
                if(beam.getDamageTarget()!=ship || beam.getBrightness()<=0f)continue;
                bounds.update(ship.getLocation(),ship.getFacing());
                track(beam,bounds,dt);
            }
        }
        var it=glints.values().iterator();
        while(it.hasNext()){
            Glint g=it.next();
            float response=g.wanted>g.power?.035f:.095f;
            g.power+=(g.wanted-g.power)*(float)-Math.expm1(-dt/response);
            if(g.wanted==0f && g.power<.008f)it.remove();
        }
    }

    // A beam's damage endpoint can be inside the silhouette. Pick the first edge on the incoming ray.
    private void track(BeamAPI beam,BoundsAPI bounds,float dt){
        Vector2f from=beam.getFrom(),to=beam.getTo();
        float dx=to.x-from.x,dy=to.y-from.y;
        float range=(float)Math.hypot(dx,dy);
        if(range<1f)return;
        dx/=range;dy/=range;
        float first=range+1.5f;
        BoundsAPI.SegmentAPI face=null;
        for(var edge:bounds.getSegments()){
            Vector2f a=edge.getP1(),b=edge.getP2();
            float ex=b.x-a.x,ey=b.y-a.y,den=dx*ey-dy*ex;
            if(Math.abs(den)<.0001f)continue;
            float ax=a.x-from.x,ay=a.y-from.y;
            float t=(ax*ey-ay*ex)/den,u=(ax*dy-ay*dx)/den;
            if(t>=0f && t<first && u>=0f && u<=1f){first=t;face=edge;}
        }
        if(face==null)return;
        Vector2f hit=new Vector2f(from.x+dx*first,from.y+dy*first);
        Vector2f normal=facetNormal(bounds,face,hit,dx,dy);
        float dot=dx*normal.x+dy*normal.y;
        float angle=(float)Math.toDegrees(Math.atan2(dy-2f*dot*normal.y,dx-2f*dot*normal.x))-ship.getFacing();
        Vector2f local=Moci_BeamDeflection.rotate(hit.x-ship.getLocation().x,hit.y-ship.getLocation().y,-ship.getFacing());
        Glint g=glints.computeIfAbsent(beam,k->new Glint());
        float mx=local.x-g.contact.x,my=local.y-g.contact.y;
        boolean jumped=!g.anchored || mx*mx+my*my>144f;
        g.direction=jumped?angle:g.direction+(float)Math.IEEEremainder(angle-g.direction,360.0)*(float)-Math.expm1(-dt/.055f);
        g.contact.set(local);g.anchored=true;
        g.width=Math.min(12f,3f+.30f*beam.getWidth());
        g.length=Math.min(MAX_LENGTH,(205f+4.5f*beam.getWidth())*(1.12f-.16f*Math.abs(dot)));
        g.spread=.14f+.085f*Math.abs(dot);
        g.fringe=beam.getFringeColor();g.core=beam.getCoreColor();g.wanted=beam.getBrightness();
    }

    private static Vector2f facetNormal(BoundsAPI bounds,BoundsAPI.SegmentAPI face,Vector2f hit,float dx,float dy){
        Vector2f normal=new Vector2f();
        // Average several pixels of the struck armor face so a stair-stepped sprite edge acts like a bevel.
        for(var edge:bounds.getSegments()){
            var a=edge.getP1();var b=edge.getP2();
            float x=b.x-a.x,y=b.y-a.y,sq=x*x+y*y;
            if(sq<.0001f)continue;
            float u=Math.max(0f,Math.min(1f,((hit.x-a.x)*x+(hit.y-a.y)*y)/sq));
            float px=hit.x-a.x-u*x,py=hit.y-a.y-u*y,dist2=px*px+py*py;
            if(dist2>=36f)continue;
            float weight=(1f-dist2/36f)*Math.min(1f,6f/(float)Math.sqrt(sq));
            if(-y*dx+x*dy>0f)weight=-weight;
            normal.translate(-y*weight,x*weight);
        }
        if(normal.lengthSquared()<.0001f)normal.set(face.getP1().y-face.getP2().y,face.getP2().x-face.getP1().x);
        normal.normalise();return normal;
    }

    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        if(glints.isEmpty() || ship.isDoNotRender() || ship.isDoNotRenderSprite())return;
        var fog=Global.getCombatEngine().getFogOfWar(0);
        if(ship.getOwner()!=0 && fog!=null && !fog.isVisible(ship))return;
        float alpha=ship.getCombinedAlphaMult()*view.getAlphaMult();
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_LIGHTING_BIT);
        glDisable(GL_TEXTURE_2D);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE);glShadeModel(GL_SMOOTH);
        for(Glint g:glints.values()){
            Vector2f hit=Moci_BeamDeflection.rotate(g.contact.x,g.contact.y,ship.getFacing());
            Vector2f.add(hit,ship.getLocation(),hit);
            drawFan(g,hit,g.direction+ship.getFacing(),alpha*g.power);
        }
        glPopAttrib();
    }

    private static void drawFan(Glint g,Vector2f hit,float angle,float power){
        double heading=Math.toRadians(angle);
        float dx=(float)Math.cos(heading),dy=(float)Math.sin(heading);
        Color core=g.core,fringe=g.fringe;
        for(int i=1;i<DISTANCE.length;i++){
            glBegin(GL_TRIANGLE_STRIP);
            for(int j=0;j<SIDE.length;j++){
                float side=SIDE[j];
                float reach=1f-.11f*Math.abs(side)+.06f*side;
                for(int k=i-1;k<=i;k++){
                    float t=DISTANCE[k],along=g.length*reach*t;
                    float across=side*(g.width*.62f+along*g.spread);
                    float split=Math.min(1f,t/.55f);
                    float brightness=NEAR[j]+(FAR[j]-NEAR[j])*split;
                    float white=NEAR[j]*(1f-split)+.46f*FAR[j]*split;
                    glColor4f(channel(fringe.getRed(),core.getRed(),white),channel(fringe.getGreen(),core.getGreen(),white),
                            channel(fringe.getBlue(),core.getBlue(),white),
                            power*brightness*BRIGHTNESS[k]*channel(fringe.getAlpha(),core.getAlpha(),white));
                    glVertex2f(hit.x+dx*along-dy*across,hit.y+dy*along+dx*across);
                }
            }
            glEnd();
        }
    }
    private static float channel(int fringe,int core,float mix){return (fringe+(core-fringe)*mix)/255f;}
}
