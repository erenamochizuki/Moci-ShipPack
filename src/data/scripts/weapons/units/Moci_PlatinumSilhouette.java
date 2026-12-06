package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL14.glBlendFuncSeparate;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.EXTFramebufferObject.*;

/** A hull-local alpha mask of the currently assembled platinum suit. X points forward. */
final class Moci_PlatinumSilhouette {
    final int size;
    private final ShipAPI ship;
    private final List<Part> parts=new ArrayList<>();
    private int fbo,texture;
    private boolean dirty=true;

    private static class Part {
        final WeaponAPI weapon;
        final SpriteAPI[] frames;
        Part(WeaponAPI w){
            weapon=w;
            String path=w.getSpec().getTurretSpriteName();
            int count=w.getAnimation()==null?1:w.getAnimation().getNumFrames();
            if(count<2 || path==null || !path.endsWith("_00.png")){frames=null;return;}
            frames=new SpriteAPI[count];
            String base=path.substring(0,path.length()-6);
            for(int i=0;i<count;i++)frames[i]=Global.getSettings().getSprite(base+(i<10?"0":"")+i+".png");
        }
        SpriteAPI image(){return frames==null?weapon.getSprite():frames[weapon.getAnimation().getFrame()];}
    }
    Moci_PlatinumSilhouette(ShipAPI ship){this.ship=ship;size=Moci_PlatinumJump.yamato(ship)?1024:512;}
    void invalidate(){dirty=true;}
    // Read only the strip spanning the curved intersection with the mouth.
    void readSection(int column,int columns,ByteBuffer alpha){
        texture();
        boolean split=GLContext.getCapabilities().OpenGL30 || GLContext.getCapabilities().GL_EXT_framebuffer_blit;
        int target=split?org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER:GL_FRAMEBUFFER_EXT;
        int previous=glGetInteger(split?org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING:GL_FRAMEBUFFER_BINDING_EXT);
        glPushClientAttrib(GL_CLIENT_PIXEL_STORE_BIT);
        try{
            glBindFramebufferEXT(target,fbo);
            glReadBuffer(GL_COLOR_ATTACHMENT0_EXT);
            glPixelStorei(GL_PACK_ALIGNMENT,1);glPixelStorei(GL_PACK_ROW_LENGTH,0);
            glPixelStorei(GL_PACK_SKIP_ROWS,0);glPixelStorei(GL_PACK_SKIP_PIXELS,0);
            alpha.clear();
            glReadPixels(column,0,columns,size,GL_ALPHA,GL_UNSIGNED_BYTE,alpha);
        }finally{glBindFramebufferEXT(target,previous);glPopClientAttrib();}
    }
    void cleanup(){if(fbo!=0)glDeleteFramebuffersEXT(fbo);if(texture!=0)glDeleteTextures(texture);}
    private void allocate(int target){
        texture=glGenTextures();glBindTexture(GL_TEXTURE_2D,texture);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,size,size,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
        fbo=glGenFramebuffersEXT();glBindFramebufferEXT(target,fbo);
        glFramebufferTexture2DEXT(target,GL_COLOR_ATTACHMENT0_EXT,GL_TEXTURE_2D,texture,0);
        if(glCheckFramebufferStatusEXT(target)!=GL_FRAMEBUFFER_COMPLETE_EXT)
            throw new IllegalStateException("Incomplete platinum silhouette target");
    }
    int texture(){
        if(!dirty)return texture;
        if(parts.isEmpty())for(WeaponAPI w:ship.getAllWeapons())if(w.getSprite()!=null)parts.add(new Part(w));
        boolean split=GLContext.getCapabilities().OpenGL30 || GLContext.getCapabilities().GL_EXT_framebuffer_blit;
        int target=split?org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER:GL_FRAMEBUFFER_EXT;
        int previous=glGetInteger(GL_FRAMEBUFFER_BINDING_EXT),program=glGetInteger(GL_CURRENT_PROGRAM);
        int matrix=glGetInteger(GL_MATRIX_MODE),unit=glGetInteger(GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ALL_ATTRIB_BITS);
        glMatrixMode(GL_PROJECTION);glPushMatrix();glLoadIdentity();
        glOrtho(-size/2,size/2,-size/2,size/2,-1,1);
        glMatrixMode(GL_MODELVIEW);glPushMatrix();glLoadIdentity();
        glActiveTexture(GL_TEXTURE0);glMatrixMode(GL_TEXTURE);glPushMatrix();glLoadIdentity();glMatrixMode(GL_MODELVIEW);
        try{
            if(fbo==0)allocate(target);else glBindFramebufferEXT(target,fbo);
            glDrawBuffer(GL_COLOR_ATTACHMENT0_EXT);glViewport(0,0,size,size);
            glDisable(GL_SCISSOR_TEST);glDisable(GL_DEPTH_TEST);glDisable(GL_STENCIL_TEST);
            glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);glDisable(GL_LIGHTING);glDisable(GL_FOG);
            glColorMask(true,true,true,true);glClearColor(0,0,0,0);glClear(GL_COLOR_BUFFER_BIT);
            glUseProgram(0);
            int units=glGetInteger(GL_MAX_TEXTURE_UNITS);
            for(int i=1;i<units;i++){glActiveTexture(GL_TEXTURE0+i);glDisable(GL_TEXTURE_2D);}
            glActiveTexture(GL_TEXTURE0);glEnable(GL_TEXTURE_2D);glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_REPLACE);
            glEnable(GL_BLEND);glBlendFuncSeparate(GL_ONE,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
            stamp(ship.getSpriteAPI(),ship.getSpriteAPI(),ship.getLocation(),ship.getFacing(),null);
            for(Part p:parts){
                WeaponAPI w=p.weapon;
                stamp(p.image(),w.getSprite(),w.getLocation(),w.getCurrAngle(),w.getRenderOffsetForDecorativeBeamWeaponsOnly());
                var loaded=w.getMissileRenderData();
                if(loaded!=null)for(var item:loaded){
                    if(item.getBrightness()<=0 || item.getSprite()==null)continue;
                    var sprite=item.getSprite();
                    stamp(sprite,sprite,item.getMissileCenterLocation(),item.getMissileFacing(),null);
                }
            }
            for(ShipAPI module:ship.getChildModulesCopy())if(module.isAlive() && !module.isHulk())
                stamp(module.getSpriteAPI(),module.getSpriteAPI(),module.getLocation(),module.getFacing(),null);
            glBindFramebufferEXT(target,previous);glBindTexture(GL_TEXTURE_2D,texture);glGenerateMipmapEXT(GL_TEXTURE_2D);
            dirty=false;
        }finally{
            glBindFramebufferEXT(target,previous);
            glActiveTexture(GL_TEXTURE0);glMatrixMode(GL_TEXTURE);glPopMatrix();
            glMatrixMode(GL_MODELVIEW);glPopMatrix();glMatrixMode(GL_PROJECTION);glPopMatrix();glMatrixMode(matrix);
            glUseProgram(program);glPopAttrib();glActiveTexture(unit);
        }
        return texture;
    }
    private void stamp(SpriteAPI image,SpriteAPI pose,Vector2f location,float facing,Vector2f offset){
        if(image==null || pose==null || image.getTextureId()<=0)return;
        double a=Math.toRadians(ship.getFacing());
        float c=(float)Math.cos(a),s=(float)Math.sin(a);
        float wx=location.x-ship.getLocation().x,wy=location.y-ship.getLocation().y;
        float x=c*wx+s*wy,y=c*wy-s*wx;
        if(offset!=null){x+=offset.x;y+=offset.y;}
        glPushMatrix();glTranslatef(x,y,0);glRotatef(facing-ship.getFacing()-90,0,0,1);
        float l=-pose.getCenterX(),b=-pose.getCenterY(),r=l+pose.getWidth(),t=b+pose.getHeight();
        float u=image.getTexX(),v=image.getTexY(),u1=u+image.getTexWidth(),v1=v+image.getTexHeight();
        glBindTexture(GL_TEXTURE_2D,image.getTextureId());glBegin(GL_QUADS);
        glTexCoord2f(u,v);glVertex2f(l,b);glTexCoord2f(u1,v);glVertex2f(r,b);
        glTexCoord2f(u1,v1);glVertex2f(r,t);glTexCoord2f(u,v1);glVertex2f(l,t);
        glEnd();glPopMatrix();
    }
}
