package wolf;

import com.fs.graphics.Sprite;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.combat.entities.Ship;
import com.fs.starfarer.settings.OoOO;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.EXTFramebufferObject.*;

/** Reuses the live hull's stock armor decal batches in each animated part's rest coordinates. */
final class WolfDamagedParts {
    record Rest(float x,float y,float angle) {}
    private static final Map<String,Rest> bind=new HashMap<>();
    private static final int SIZE=256;
    private static int framebuffer;
    private static SpriteAPI surface;
    private final Ship hull;
    private final Sprite hullMask;
    private float checkedAt=Float.NaN;
    private boolean hasDecals;

    WolfDamagedParts(ShipAPI ship){
        hull=(Ship)ship;
        hullMask=new Sprite(ship.getHullSpec().getSpriteName());
        try {
            if(bind.isEmpty()){
                var clip=Global.getSettings().loadJSON(WolfClawStrike.ROOT+"strike/clip.json","moci_shippack");
                var parts=clip.getJSONArray("parts");
                var frame=clip.getJSONArray("frames").getJSONArray(0);
                for(int i=0;i<parts.length();i++)register(parts.getJSONObject(i).getString("file"),frame.getJSONArray(i));
                var upper=clip.getJSONArray("upperArmFrames").getJSONArray(0);
                register("strike/leftUpperArm.png",upper.getJSONArray(0));
                register("strike/rightUpperArm.png",upper.getJSONArray(1));
            }
        }catch(Exception e){throw new IllegalStateException("Wolf armor bind pose",e);}
    }
    private static void register(String path,JSONArray coords) throws org.json.JSONException{
        bind.put(WolfClawStrike.ROOT+path,new Rest((float)coords.getDouble(0),(float)coords.getDouble(1),(float)coords.getDouble(2)));
    }
    static Rest rest(String path){return bind.get(path);}
    boolean active(){
        float now=Global.getCombatEngine().getTotalElapsedTime(false);
        if(checkedAt==now)return hasDecals;
        checkedAt=now;
        float[][] grid=hull.getArmorGrid().getGrid();
        for(int x=0;x<grid.length;x++)for(int y=0;y<grid[x].length;y++){
            if(hull.getDecalRenderer().Ò00000(x,y,false)!=null)return hasDecals=true;
        }
        return hasDecals=false;
    }

    private static void allocate(){
        int texture=glGenTextures();
        glBindTexture(GL_TEXTURE_2D,texture);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,SIZE,SIZE,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        framebuffer=glGenFramebuffersEXT();
        glBindFramebufferEXT(GL_FRAMEBUFFER_EXT,framebuffer);
        glFramebufferTexture2DEXT(GL_FRAMEBUFFER_EXT,GL_COLOR_ATTACHMENT0_EXT,GL_TEXTURE_2D,texture,0);
        int stencil=glGenRenderbuffersEXT();
        int previousRenderbuffer=glGetInteger(GL_RENDERBUFFER_BINDING_EXT);
        glBindRenderbufferEXT(GL_RENDERBUFFER_EXT,stencil);
        glRenderbufferStorageEXT(GL_RENDERBUFFER_EXT,GL_STENCIL_INDEX8_EXT,SIZE,SIZE);
        glFramebufferRenderbufferEXT(GL_FRAMEBUFFER_EXT,GL_STENCIL_ATTACHMENT_EXT,GL_RENDERBUFFER_EXT,stencil);
        glBindRenderbufferEXT(GL_RENDERBUFFER_EXT,previousRenderbuffer);
        if(glCheckFramebufferStatusEXT(GL_FRAMEBUFFER_EXT)!=GL_FRAMEBUFFER_COMPLETE_EXT)
            throw new IllegalStateException("Incomplete armor render target");
        surface=new OoOO(new Sprite(new com.fs.graphics.Object(GL_TEXTURE_2D,texture)));
    }

    // The scratch texture is consumed immediately by either the sharp or shutter draw.
    SpriteAPI compose(SpriteAPI art,Rest rest,float dx,float dy){
        if(rest==null || !active())return art;
        int w=Math.round(art.getWidth()),h=Math.round(art.getHeight());
        if(w<=0 || h<=0 || w+2>SIZE || h+2>SIZE)return art;
        int previous=glGetInteger(GL_FRAMEBUFFER_BINDING_EXT), matrix=glGetInteger(GL_MATRIX_MODE);
        int program=glGetInteger(GL20.GL_CURRENT_PROGRAM),unit=glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
        glMatrixMode(GL_PROJECTION);glPushMatrix();glLoadIdentity();
        glOrtho(0,SIZE,0,SIZE,-1,1);
        glMatrixMode(GL_MODELVIEW);glPushMatrix();glLoadIdentity();
        try {
            if(surface==null)allocate();
            glBindFramebufferEXT(GL_FRAMEBUFFER_EXT,framebuffer);
            glViewport(0,0,SIZE,SIZE);
            glEnable(GL_SCISSOR_TEST);glScissor(0,0,w+2,h+2);
            glDisable(GL_DEPTH_TEST);glDisable(GL_STENCIL_TEST);glDisable(GL_ALPHA_TEST);
            GL20.glUseProgram(0);
            glColorMask(true,true,true,true);glClearColor(0,0,0,0);glStencilMask(0xff);glClearStencil(0);glClear(GL_COLOR_BUFFER_BIT|GL_STENCIL_BUFFER_BIT);
            glEnable(GL_TEXTURE_2D);glColor4f(1,1,1,1);
            glDisable(GL_BLEND);
            glBindTexture(GL_TEXTURE_2D,art.getTextureId());
            float u=art.getTexX(),v=art.getTexY(),u1=u+art.getTexWidth(),v1=v+art.getTexHeight();
            glBegin(GL_QUADS);
            glTexCoord2f(u,v);glVertex2f(1,1);glTexCoord2f(u1,v);glVertex2f(1+w,1);
            glTexCoord2f(u1,v1);glVertex2f(1+w,1+h);glTexCoord2f(u,v1);glVertex2f(1,1+h);
            glEnd();
            glColorMask(true,true,true,false);
            glEnable(GL_BLEND);
            glTranslatef(1+w*.5f-dx,1+h*.5f-dy,0);
            glRotatef(-rest.angle,0,0,1);
            glTranslatef(-rest.x,-rest.y,0);
            glPushMatrix();
            try {
                float hullAngle=hull.getFacing()-90f;
                glRotatef(-hullAngle,0,0,1);
                hullMask.setAngle(hullAngle);
                hull.getDecalRenderer().o00000(hullMask,1f);
            }finally{glPopMatrix();}
            // The stock renderer writes RGBA. Restore the moving part's exact alpha silhouette.
            glLoadIdentity();glColorMask(false,false,false,true);
            glDisable(GL_BLEND);glDisable(GL_ALPHA_TEST);glDisable(GL_STENCIL_TEST);
            glEnable(GL_TEXTURE_2D);glColor4f(1,1,1,1);
            glBindTexture(GL_TEXTURE_2D,art.getTextureId());
            glBegin(GL_QUADS);
            glTexCoord2f(u,v);glVertex2f(1,1);glTexCoord2f(u1,v);glVertex2f(1+w,1);
            glTexCoord2f(u1,v1);glVertex2f(1+w,1+h);glTexCoord2f(u,v1);glVertex2f(1,1+h);
            glEnd();
        }finally{
            glBindFramebufferEXT(GL_FRAMEBUFFER_EXT,previous);
            glMatrixMode(GL_MODELVIEW);glPopMatrix();glMatrixMode(GL_PROJECTION);glPopMatrix();glMatrixMode(matrix);
            glPopClientAttrib();glPopAttrib();GL20.glUseProgram(program);GL13.glActiveTexture(unit);
        }
        surface.setSize(w,h);surface.setCenter(art.getCenterX(),art.getCenterY());
        surface.setTexX(1f/SIZE);surface.setTexY(1f/SIZE);
        surface.setTexWidth((float)w/SIZE);surface.setTexHeight((float)h/SIZE);
        surface.setColor(art.getColor());surface.setAlphaMult(art.getAlphaMult());surface.setAngle(art.getAngle());
        return surface;
    }
}
