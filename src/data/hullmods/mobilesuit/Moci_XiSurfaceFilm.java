package data.hullmods.mobilesuit;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.render.Moci_ShaderManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.util.vector.Vector2f;
import org.moci.filmshield.api.FilmShield;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.IdentityHashMap;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

/** Sample the already-rendered armor and space through the same 5-pixel outline used for hits. */
final class Moci_XiSurfaceFilm extends BaseCombatLayeredRenderingPlugin {
    private final Moci_XiBeamBarrier.Field field;
    private final IdentityHashMap<Moci_NZ666FieldShape,Integer> masks = new IdentityHashMap<>();
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private int scene, sizeX, sizeY, program = -1;
    private int crop, extent, clock, zoom, impact, hasPlate, opacity;
    private float hitTime = -10, hitX, hitY;

    Moci_XiSurfaceFilm(Moci_XiBeamBarrier.Field field) {
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.field=field;
    }
    @Override public boolean isExpired() { return !field.ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(field.ship); }
    @Override public float getRenderRadius() { return 450; }
    @Override public void advance(float dt) { entity.getLocation().set(field.ship.getLocation()); }
    void contact(Vector2f point) {
        float now=Global.getCombatEngine().getTotalElapsedTime(false);
        if (now-hitTime<.22f) return;
        double a=Math.toRadians(field.ship.getFacing());
        float x=point.x-field.ship.getLocation().x, y=point.y-field.ship.getLocation().y;
        hitX=(float)(x*Math.cos(a)+y*Math.sin(a)); hitY=(float)(y*Math.cos(a)-x*Math.sin(a));
        hitTime=now;
    }
    @Override public void cleanup() {
        FilmShield.unregisterVisual(field.ship,field);
        for (int texture:masks.values()) glDeleteTextures(texture);
        masks.clear();
        if (scene!=0) glDeleteTextures(scene);
        scene=0;
    }
    private static void parameters() {
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
    }
    private int texture(Moci_NZ666FieldShape shape) {
        Integer cached=masks.get(shape);
        if (cached!=null) return cached;
        ByteBuffer data=BufferUtils.createByteBuffer(shape.width*shape.height);
        for(int y=0;y<shape.height;y++) for(int x=0;x<shape.width;x++) data.put((byte)(shape.inside(x,y)?255:0));
        data.flip();
        int id=glGenTextures(); glBindTexture(GL_TEXTURE_2D,id); parameters();
        glPixelStorei(GL_UNPACK_ALIGNMENT,1);
        glTexImage2D(GL_TEXTURE_2D,0,GL_LUMINANCE8,shape.width,shape.height,0,GL_LUMINANCE,GL_UNSIGNED_BYTE,data);
        masks.put(shape,id); return id;
    }
    private void initShader() {
        String path="data/shaders/Moci_XiFilm";
        program=Moci_ShaderManager.getInstance().createShader(path+".vert",path+".frag","Moci_XiFilm");
        if(program==0)return;
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program,"scene"),0);
        glUniform1i(glGetUniformLocation(program,"outline"),1);
        glUniform1i(glGetUniformLocation(program,"plate"),2);
        crop=glGetUniformLocation(program,"crop"); extent=glGetUniformLocation(program,"extent"); clock=glGetUniformLocation(program,"clock");
        zoom=glGetUniformLocation(program,"zoom"); impact=glGetUniformLocation(program,"impact");
        hasPlate=glGetUniformLocation(program,"hasPlate"); opacity=glGetUniformLocation(program,"opacity");
    }
    @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
        var engine=Global.getCombatEngine();
        if (!field.raised() || !engine.isAwareOf(0,field.ship) || !view.isNearViewport(field.ship.getLocation(),450)) return;
        float time=engine.getTotalElapsedTime(false);
        field.update(time);
        int priorProgram=glGetInteger(GL_CURRENT_PROGRAM), priorUnit=glGetInteger(GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ENABLE_BIT|GL_TEXTURE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_POLYGON_BIT);
        glPushClientAttrib(GL_CLIENT_PIXEL_STORE_BIT);
        try {
            if (program<0) initShader();
            if (program==0) return;
            glUseProgram(program);
            viewport.clear(); glGetInteger(GL_VIEWPORT,viewport);
            int vx=viewport.get(0), vy=viewport.get(1), vw=viewport.get(2), vh=viewport.get(3);
            if(vw<1 || vh<1)return;
            float px=vw/view.getVisibleWidth(), py=vh/view.getVisibleHeight();
            Vector2f center=field.ship.getLocation();
            float radius=0;
            for(var part:field.body) if(part.mask!=null) {
                float x=Math.max(part.originX,part.mask.width-part.originX)/part.sx;
                float y=Math.max(part.originY,part.mask.height-part.originY)/part.sy;
                radius=Math.max(radius,(float)(Math.hypot(x,y)+Math.hypot(part.cx-center.x,part.cy-center.y)));
            }
            float cx=vx+(center.x-view.getLLX())*px, cy=vy+(center.y-view.getLLY())*py;
            int x0=Math.max(vx,(int)Math.floor(cx-radius*px)-12), x1=Math.min(vx+vw,(int)Math.ceil(cx+radius*px)+12);
            int y0=Math.max(vy,(int)Math.floor(cy-radius*py)-12), y1=Math.min(vy+vh,(int)Math.ceil(cy+radius*py)+12);
            if(x1<=x0 || y1<=y0)return;
            glActiveTexture(GL_TEXTURE0);
            if(scene==0)scene=glGenTextures();
            glBindTexture(GL_TEXTURE_2D,scene);
            if(x1-x0>sizeX || y1-y0>sizeY) {
                sizeX=Math.max(sizeX,(x1-x0+63)&~63); sizeY=Math.max(sizeY,(y1-y0+63)&~63);
                parameters(); glTexImage2D(GL_TEXTURE_2D,0,GL_RGB8,sizeX,sizeY,0,GL_RGB,GL_UNSIGNED_BYTE,(ByteBuffer)null);
            }
            glCopyTexSubImage2D(GL_TEXTURE_2D,0,0,0,x0,y0,x1-x0,y1-y0);
            glUniform2f(extent,x1-x0,y1-y0);
            glUniform4f(crop,x0,y0,sizeX,sizeY); glUniform1f(clock,time); glUniform1f(zoom,px);
            glUniform3f(impact,hitX,hitY,time-hitTime);
            glUniform1f(opacity,field.ship.getCombinedAlphaMult()*view.getAlphaMult());
            var plate=field.plate;
            boolean exclude=plate!=null && plate.mask!=null;
            glUniform1i(hasPlate,exclude?1:0);
            glActiveTexture(GL_TEXTURE2);
            if(exclude)glBindTexture(GL_TEXTURE_2D,texture(plate.mask));
            glDisable(GL_BLEND); glDisable(GL_ALPHA_TEST); glDisable(GL_CULL_FACE); glDisable(GL_DEPTH_TEST);
            glActiveTexture(GL_TEXTURE1);
            double a=Math.toRadians(field.ship.getFacing());
            float c=(float)Math.cos(a),s=(float)Math.sin(a);
            for(var part:field.body) {
                if(part.mask==null)continue;
                glBindTexture(GL_TEXTURE_2D,texture(part.mask));
                glBegin(GL_QUADS);
                vertex(part,0,0,exclude?plate:null,center,c,s); vertex(part,1,0,exclude?plate:null,center,c,s);
                vertex(part,1,1,exclude?plate:null,center,c,s); vertex(part,0,1,exclude?plate:null,center,c,s);
                glEnd();
            }
        } finally {
            glUseProgram(priorProgram); glPopClientAttrib(); glPopAttrib(); glActiveTexture(priorUnit);
        }
    }
    private static void vertex(Moci_XiBeamBarrier.Layer p,float u,float v,Moci_XiBeamBarrier.Layer plate,Vector2f center,float c,float s) {
        float x=(u*p.mask.width-p.originX)/p.sx, y=(p.originY-v*p.mask.height)/p.sy;
        float wx=p.cx+p.cos*x-p.sin*y, wy=p.cy+p.sin*x+p.cos*y;
        glMultiTexCoord2f(GL_TEXTURE0,u,v);
        if(plate!=null) {
            float dx=wx-plate.cx,dy=wy-plate.cy;
            glMultiTexCoord2f(GL_TEXTURE1,(plate.originX+(dx*plate.cos+dy*plate.sin)*plate.sx)/plate.mask.width,
                (plate.originY+(dx*plate.sin-dy*plate.cos)*plate.sy)/plate.mask.height);
        }
        float dx=wx-center.x,dy=wy-center.y;
        glMultiTexCoord2f(GL_TEXTURE2,c*dx+s*dy,c*dy-s*dx);
        glVertex2f(wx,wy);
    }
}
