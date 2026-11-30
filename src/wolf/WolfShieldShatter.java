package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.opengl.*;
import org.lwjgl.util.vector.Vector2f;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import static org.lwjgl.opengl.GL11.*;

/** A short-lived impression of the shield material, captured before native overload. */
final class WolfShieldShatter extends BaseCombatLayeredRenderingPlugin {
    private static final float FREEZE=.16f, SPREAD=.46f, BREAK=.69f, END=1.43f;
    private final CombatEngineAPI engine;
    private final ShipAPI source;
    private final Vector2f center, drift;
    private final float radius, extent;
    private final List<Pane> panes=new ArrayList<>();
    private float age;
    private int texture;

    static void spawn(CombatEngineAPI engine,ShipAPI target,Vector2f grip,WolfShieldRip opened){
        ShieldAPI sh=target.getShield();
        if(!(sh instanceof com.fs.starfarer.combat.systems.G nativeShield))return;
        WolfShieldShatter effect=new WolfShieldShatter(engine,target,grip);
        try{
            effect.texture=effect.capture(nativeShield,grip,opened);
            if(effect.texture!=0)engine.addLayeredRenderingPlugin(effect).getLocation().set(effect.center);
        } catch(RuntimeException e){
            effect.cleanup();
            Global.getLogger(WolfShieldShatter.class).warn("Could not capture the ruptured shield",e);
        }
    }
    private WolfShieldShatter(CombatEngineAPI engine,ShipAPI target,Vector2f grip){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.engine=engine;source=target;
        center=new Vector2f(target.getShield().getLocation());
        drift=new Vector2f(target.getVelocity());
        radius=target.getShield().getRadius();extent=radius*1.12f+8f;
        buildPanes(Vector2f.sub(grip,center,null),new Random(Misc.random.nextLong()));
    }
    private int capture(com.fs.starfarer.combat.systems.G shield,Vector2f at,WolfShieldRip opened){
        // Render just the native shield into a transparent target, including the existing tear mask.
        var caps=GLContext.getCapabilities();
        boolean core=caps.OpenGL30 || caps.GL_ARB_framebuffer_object;
        if(!core && !caps.GL_EXT_framebuffer_object)return 0;
        int binding=core?GL30.GL_DRAW_FRAMEBUFFER:EXTFramebufferObject.GL_FRAMEBUFFER_EXT;
        int previous=glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int fb=core?GL30.glGenFramebuffers():EXTFramebufferObject.glGenFramebuffersEXT();
        int size=extent<=120?256:extent<=310?512:1024;
        int id=glGenTextures();
        int oldProgram=glGetInteger(GL20.GL_CURRENT_PROGRAM);
        boolean ready=false,skip=shield.isSkipRendering();
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        glMatrixMode(GL_PROJECTION);glPushMatrix();glLoadIdentity();
        glOrtho(center.x-extent,center.x+extent,center.y-extent,center.y+extent,-1,1);
        glMatrixMode(GL_MODELVIEW);glPushMatrix();glLoadIdentity();
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        glMatrixMode(GL_TEXTURE);glPushMatrix();glLoadIdentity();glMatrixMode(GL_MODELVIEW);
        try{
            GL20.glUseProgram(0);
            glBindTexture(GL_TEXTURE_2D,id);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,size,size,0,GL_RGBA,GL_UNSIGNED_BYTE,(java.nio.ByteBuffer)null);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);
            if(core){
                GL30.glBindFramebuffer(binding,fb);
                GL30.glFramebufferTexture2D(binding,GL30.GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,id,0);
            }else{
                EXTFramebufferObject.glBindFramebufferEXT(binding,fb);
                EXTFramebufferObject.glFramebufferTexture2DEXT(binding,GL30.GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,id,0);
            }
            glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);
            int status=core?GL30.glCheckFramebufferStatus(binding):EXTFramebufferObject.glCheckFramebufferStatusEXT(binding);
            if(status!=GL30.GL_FRAMEBUFFER_COMPLETE)return 0;
            glViewport(0,0,size,size);glDisable(GL_SCISSOR_TEST);glDisable(GL_STENCIL_TEST);glDisable(GL_DEPTH_TEST);
            glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);glDisable(GL_LIGHTING);glDisable(GL_FOG);
            glColorMask(true,true,true,true);glClearColor(0,0,0,0);glClear(GL_COLOR_BUFFER_BIT);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);glDisable(GL_TEXTURE_2D);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_MODULATE);
            if(opened!=null)opened.openShield(shield,at,1f,engine.getViewport());
            else{
                Vector2f hull=source.getLocation();
                glTranslatef(hull.x,hull.y,0);shield.render(source.getCombinedAlphaMult());
            }
            ready=true;
            return id;
        }finally{
            shield.setSkipRendering(skip);
            if(opened!=null)opened.close();
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            glMatrixMode(GL_TEXTURE);glPopMatrix();glMatrixMode(GL_MODELVIEW);glPopMatrix();
            glMatrixMode(GL_PROJECTION);glPopMatrix();
            if(core){GL30.glBindFramebuffer(binding,previous);GL30.glDeleteFramebuffers(fb);}
            else{EXTFramebufferObject.glBindFramebufferEXT(binding,previous);EXTFramebufferObject.glDeleteFramebuffersEXT(fb);}
            glPopAttrib();GL20.glUseProgram(oldProgram);
            if(!ready)glDeleteTextures(id);
        }
    }

    // Every pane samples one region of the same image. Adjacent panes share edges;
    // opening the boundaries exposes the background and also determines precisely where the glass separates.
    // Rays leave the actual tear. Each bank has its own break distances, so the
    // short cross-fractures join long splinters at different depths.
    private void buildPanes(Vector2f grip,Random rng){
        int count=Math.max(16,Math.min(34,15+Math.round(radius/16)));
        float step=(float)(Math.PI*2/count);
        float startAngle=rng.nextFloat()*step;
        Vector2f origin=new Vector2f(grip.x*.94f,grip.y*.94f);
        List<List<Vector2f>> rays=new ArrayList<>(count);
        for(int i=0;i<count;i++){
            float angle=startAngle+(i+(rng.nextFloat()-.5f)*.42f)*step;
            List<Vector2f> ray=new ArrayList<>();
            ray.add(origin);
            float distance=radius*(.10f+.21f*rng.nextFloat());
            while(true){
                float a=angle+(rng.nextFloat()-.5f)*step*.26f;
                ray.add(new Vector2f(origin.x+distance*(float)Math.cos(a),origin.y+distance*(float)Math.sin(a)));
                if(distance>=3*extent)break;
                distance+=radius*(.17f+.37f*rng.nextFloat());
            }
            rays.add(ray);
        }
        for(int i=0;i<count;i++){
            List<Vector2f> l=rays.get(i),r=rays.get((i+1)%count);
            addPane(List.of(origin,l.get(1),r.get(1)),grip,rng);
            int j=1,k=1;
            while(j+1<l.size() || k+1<r.size()){
                float dl=j+1<l.size()?distance(l.get(j+1),origin):Float.POSITIVE_INFINITY;
                float dr=k+1<r.size()?distance(r.get(k+1),origin):Float.POSITIVE_INFINITY;
                Vector2f a=l.get(j),b=r.get(k);
                if(Math.abs(dl-dr)<radius*.24f && rng.nextFloat()<.68f)
                    addPane(List.of(a,l.get(++j),r.get(++k),b),grip,rng);
                else if(dl<dr)addPane(List.of(a,l.get(++j),b),grip,rng);
                else addPane(List.of(a,r.get(++k),b),grip,rng);
            }
        }
    }
    private static float distance(Vector2f a,Vector2f b){return (float)Math.hypot(a.x-b.x,a.y-b.y);}
    private void addPane(List<Vector2f> poly,Vector2f grip,Random rng){
        float x=0,y=0;
        for(Vector2f p:poly){x+=p.x;y+=p.y;}
        Vector2f mid=new Vector2f(x/poly.size(),y/poly.size());
        float reach=0;
        for(Vector2f p:poly)reach=Math.max(reach,distance(mid,p));
        if(mid.length()-reach>extent)return;
        ShieldAPI sh=source.getShield();
        if(mid.length()>reach && sh.getActiveArc()<359.9f){
            double bearing=Math.toDegrees(Math.atan2(mid.y,mid.x));
            double margin=Math.toDegrees(Math.asin(Math.min(1,reach/mid.length())));
            if(Math.abs(Math.IEEEremainder(bearing-sh.getFacing(),360))>sh.getActiveArc()*.5+margin+6)return;
        }
        panes.add(new Pane(poly,grip,radius,rng));
    }
    private static float clamp(float t){return Math.max(0,Math.min(1,t));}
    private static float smooth(float t){t=clamp(t);return t*t*(3-2*t);}
    private static final class Pane {
        final Vector2f[] corners;
        final float[] arrival,gap;
        float tx,ty,cos,sin,foreshorten;
        void pose(float age){
            float dt=Math.max(0,age-BREAK-lag),travel=dt/(1+.68f*dt);
            tx=x+vx*travel;ty=y+vy*travel;
            double angle=Math.toRadians(spin*travel);
            cos=(float)Math.cos(angle);sin=(float)Math.sin(angle);foreshorten=(float)Math.cos(tilt*dt);
            for(int i=0;i<gap.length;i++)gap[i]=smooth((age-arrival[i])/.12f);
        }
        final float x,y,vx,vy,spin,tilt,lag;
        Pane(List<Vector2f> poly,Vector2f grip,float radius,Random rng){
            corners=poly.toArray(new Vector2f[0]);
            arrival=new float[corners.length];gap=new float[corners.length];
            float sx=0,sy=0;
            for(int i=0;i<corners.length;i++){
                Vector2f p=corners[i];sx+=p.x;sy+=p.y;
                arrival[i]=FREEZE+SPREAD*clamp((float)Math.hypot(p.x-grip.x,p.y-grip.y)/(2.12f*radius));
            }
            x=sx/corners.length;y=sy/corners.length;
            // Outward release follows the load wave, with a little lateral dispersion.
            float dx=x-.36f*grip.x,dy=y-.36f*grip.y;
            float speed=(.38f+.36f*rng.nextFloat())*radius/Math.max(1f,(float)Math.hypot(dx,dy));
            vx=dx*speed+(rng.nextFloat()-.5f)*radius*.24f;
            vy=dy*speed+(rng.nextFloat()-.5f)*radius*.24f;
            spin=(rng.nextFloat()-.5f)*210f;tilt=(.8f+rng.nextFloat()*2.7f);
            lag=.11f*clamp((float)Math.hypot(x-grip.x,y-grip.y)/(2*radius))+.05f*rng.nextFloat();
        }
    }
    @Override public void advance(float dt){
        if(engine.isPaused())return;
        age+=dt;center.translate(drift.x*dt,drift.y*dt);
        entity.getLocation().set(center);
    }
    @Override public float getRenderRadius(){return extent+radius*.9f;}
    @Override public boolean isExpired(){return age>=END;}
    @Override public void cleanup(){if(texture!=0){glDeleteTextures(texture);texture=0;}}

    private void vertex(Pane pane,int i,float inset){
        Vector2f p=pane.corners[i];
        glTexCoord2f(.5f+p.x/(2*extent),.5f+p.y/(2*extent));
        float x=(p.x-pane.x)*pane.foreshorten,y=p.y-pane.y;
        glVertex2f(pane.tx+(x*pane.cos-y*pane.sin)*(1-inset),pane.ty+(x*pane.sin+y*pane.cos)*(1-inset));
    }
    private void bevelVertex(Pane pane,int i,boolean inner,float fade){
        float open=pane.gap[i];
        float light=open*fade*(inner?.24f:1f);
        glColor4f(.80f*light,.89f*light,light,1);
        vertex(pane,i,open*(inner?.13f:.022f));
    }
    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        if(texture==0 || age>=END)return;
        ShipAPI observer=engine.getPlayerShip();
        if(observer!=null && !engine.isAwareOf(observer.getOwner(),source))return;
        float fade=1-smooth((age-(BREAK+.18f))/(END-BREAK-.18f));
        for(Pane pane:panes)pane.pose(age);
        glPushAttrib(GL_ENABLE_BIT|GL_TEXTURE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_TRANSFORM_BIT);
        glMatrixMode(GL_MODELVIEW);glPushMatrix();
        try{
            GL13.glActiveTexture(GL13.GL_TEXTURE0);glEnable(GL_TEXTURE_2D);glBindTexture(GL_TEXTURE_2D,texture);
            glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_MODULATE);
            glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE);
            glTranslatef(center.x,center.y,0);
            glColor4f(fade,fade,fade,1);
            glBegin(GL_TRIANGLES);
            for(Pane pane:panes){
                for(int i=1;i+1<pane.corners.length;i++){
                    vertex(pane,0,.068f*pane.gap[0]);
                    vertex(pane,i,.068f*pane.gap[i]);
                    vertex(pane,i+1,.068f*pane.gap[i+1]);
                }
            }
            glEnd();
            if(age<FREEZE)return;
            // Native alpha gates the bevel highlights, including at the gap and at the arc ends.
            glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL13.GL_COMBINE);
            glTexEnvi(GL_TEXTURE_ENV,GL13.GL_COMBINE_RGB,GL_MODULATE);
            glTexEnvi(GL_TEXTURE_ENV,GL13.GL_SOURCE0_RGB,GL_TEXTURE);
            glTexEnvi(GL_TEXTURE_ENV,GL13.GL_OPERAND0_RGB,GL_SRC_ALPHA);
            glTexEnvi(GL_TEXTURE_ENV,GL13.GL_SOURCE1_RGB,GL13.GL_PRIMARY_COLOR);
            glTexEnvi(GL_TEXTURE_ENV,GL13.GL_OPERAND1_RGB,GL_SRC_COLOR);
            glTexEnvf(GL_TEXTURE_ENV,GL13.GL_RGB_SCALE,4f);
            glBegin(GL_QUADS);
            for(Pane pane:panes){
                for(int i=0;i<pane.corners.length;i++){
                    int j=(i+1)%pane.corners.length;
                    bevelVertex(pane,i,false,fade);bevelVertex(pane,j,false,fade);
                    bevelVertex(pane,j,true,fade);bevelVertex(pane,i,true,fade);
                }
            }
            glEnd();
        }finally{glPopMatrix();glPopAttrib();}
    }
}
