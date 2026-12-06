package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.render.Moci_ShaderManager;
import java.nio.ByteBuffer;
import java.util.EnumSet;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

/** Capture the scene behind the suit so the cut line actually reveals the background. */
final class Moci_PlatinumTransitFilm extends BaseCombatLayeredRenderingPlugin {
    private final ShipAPI ship;
    private final Moci_PlatinumSilhouette silhouette;
    private WeaponAPI rifle;
    private float gunX,gunY,gunC,gunS,low,high,left,right,captureRadius;
    private int gunPoseId,spanId;
    // Opaque bounds in the 86 x 374 rifle sprite, relative to its pivot, plus recoil margin.
    private void updateExtent(){
        if(silhouette.size>512){
            low=-292;high=370;left=-75;right=75;captureRadius=393;
            return;
        }
        low=-145;high=186;left=-85;right=85;captureRadius=195;
        if(rifle==null){
            for(WeaponAPI w:ship.getAllWeapons())if(w.getSlot()!=null && "ARM_R_SOURCE".equals(w.getSlot().getId())){rifle=w;break;}
            if(rifle==null)return;
        }
        double hull=Math.toRadians(ship.getFacing());
        float dx=rifle.getLocation().x-ship.getLocation().x,dy=rifle.getLocation().y-ship.getLocation().y;
        gunX=(float)(dx*Math.cos(hull)+dy*Math.sin(hull));gunY=(float)(dy*Math.cos(hull)-dx*Math.sin(hull));
        double angle=Math.toRadians(rifle.getCurrAngle()-ship.getFacing());
        gunC=(float)Math.cos(angle);gunS=(float)Math.sin(angle);
        for(int a=-6;a<=196;a+=202)for(int b=-23;b<=31;b+=54){
            float u=gunX+gunC*a-gunS*b,v=gunY+gunS*a+gunC*b;
            low=Math.min(low,u);high=Math.max(high,u);left=Math.min(left,v);right=Math.max(right,v);
            captureRadius=Math.max(captureRadius,(float)Math.hypot(u,v)+5);
        }
    }
    private static final CombatEngineLayers WIPE_BACK=CombatEngineLayers.CLOUD_LAYER, WIPE_FRONT=CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER;
    // Separate armor from under-ship leg exhaust and over-ship wing exhaust.
    private static final CombatEngineLayers FROST_BACK=CombatEngineLayers.ASTEROIDS_LAYER,
            FROST_FRONT=CombatEngineLayers.BELOW_INDICATORS_LAYER;
    private final int[] tex=new int[2];
    private int capacityX,capacityY,x,y,w,h,program=-1,wipeId,seedId,originId,sizeId;
    private boolean captured;
    private final Moci_PlatinumFrost frostFilm=new Moci_PlatinumFrost();
    private int modeId,viewId,extentId,foldId,exitId,mouthId,sectionId;
    Moci_PlatinumTransitFilm(ShipAPI ship,Moci_PlatinumSilhouette silhouette){this.ship=ship;this.silhouette=silhouette;}
    @Override public boolean isExpired(){return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);}
    @Override public float getRenderRadius(){return 1700;}
    @Override public EnumSet<CombatEngineLayers> getActiveLayers(){return EnumSet.of(WIPE_BACK,WIPE_FRONT,FROST_BACK,FROST_FRONT);}
    @Override public void cleanup(){
        Moci_PlatinumJump.endDeployment(ship);
        for(int id:tex)if(id!=0)glDeleteTextures(id);
        frostFilm.cleanup();silhouette.cleanup();
    }
    @Override public void advance(float dt){
        entity.getLocation().set(ship.getLocation());
        if(dt<=0 || Global.getCombatEngine().isPaused())return;
        Moci_PlatinumJump.Transit t=Moci_PlatinumJump.state(ship);
        if(t!=null && t.deployment && t.driving)Moci_PlatinumJump.advanceDeployment(ship,t);
        if(t!=null && t.frost>=0){
            t.frost+=dt;
            if(t.frost>Moci_PlatinumFrost.endTime(t))t.frost=-1;
        }
    }
    private void copy(int idx){
        glBindTexture(GL_TEXTURE_2D,tex[idx]);glCopyTexSubImage2D(GL_TEXTURE_2D,0,0,0,x,y,w,h);
    }
    private void allocate(){
        if(w<=capacityX && h<=capacityY)return;
        capacityX=Math.max(capacityX,(w+63)&~63);capacityY=Math.max(capacityY,(h+63)&~63);
        for(int i=0;i<2;i++){
            if(tex[i]==0)tex[i]=glGenTextures();
            glBindTexture(GL_TEXTURE_2D,tex[i]);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,capacityX,capacityY,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
        }
    }
    private void v(float a,float b){glTexCoord2f(a,b);glVertex2f(a,b);}
    private void drawSuit(){
        float h=silhouette.size*.5f;
        glBegin(GL_QUADS);v(-h,-256);v(h,-256);v(h,256);v(-h,256);glEnd();
    }
    @Override public void render(CombatEngineLayers layer,ViewportAPI view){

        Moci_PlatinumJump.Transit t=Moci_PlatinumJump.state(ship);
        if(t==null || isExpired() || !Global.getCombatEngine().isAwareOf(0,ship))return;
        boolean folding=Moci_PlatinumJump.isFolding(ship) && !t.jumped;
        boolean surfacing=t.singularity && t.frost>=0 && t.frost<2.65f && t.exitPlane(ship)>t.stern-60;
        boolean filming=folding || (t.wipe>0 && t.wipe<1) || t.frost>=0;
        if(!filming)return;
        CombatEngineLayers back=t.frost>=0 || folding?FROST_BACK:WIPE_BACK;
        CombatEngineLayers front=t.frost>=0 && !t.singularity?FROST_FRONT:WIPE_FRONT;
        if(layer!=back && layer!=front)return;

        int previous=glGetInteger(GL_CURRENT_PROGRAM),unit=glGetInteger(GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_TEXTURE_BIT|GL_CURRENT_BIT);
        try{
            glActiveTexture(GL_TEXTURE0);
            if(layer==back){
                captured=false;
                float cx=view.convertWorldXtoScreenX(ship.getLocation().x),cy=view.convertWorldYtoScreenY(ship.getLocation().y);
                updateExtent();
                t.phaseRear=low;t.phaseNose=high;
                float r=view.convertWorldWidthToScreenWidth(t.frost>=0 || folding?captureRadius:365);
                x=Math.max(0,(int)(cx-r));y=Math.max(0,(int)(cy-r));
                w=Math.min(org.lwjgl.opengl.Display.getWidth(),(int)Math.ceil(cx+r))-x;
                h=Math.min(org.lwjgl.opengl.Display.getHeight(),(int)Math.ceil(cy+r))-y;
                if(w<=0 || h<=0)return;allocate();copy(0);captured=true;return;
            }
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);
            if(captured){
                if(program<0){
                    String base="graphics/fx/platinum_reentry/";
                    program=Moci_ShaderManager.getInstance().createShader(base+"transit.vert",base+"transit.frag","Moci_PlatinumTransit");
                    if(program!=0){
                        glUseProgram(program);glUniform1i(glGetUniformLocation(program,"background"),0);glUniform1i(glGetUniformLocation(program,"painted"),1);
                        originId=glGetUniformLocation(program,"cropOrigin");sizeId=glGetUniformLocation(program,"texSize");
                        glUniform1i(glGetUniformLocation(program,"silhouette"),2);
                        exitId=glGetUniformLocation(program,"exitPlane");
                        glUniform1f(glGetUniformLocation(program,"maskSize"),silhouette.size);
                        foldId=glGetUniformLocation(program,"foldPlane");
                        mouthId=glGetUniformLocation(program,"mouth");
                        sectionId=glGetUniformLocation(program,"contactSpan");
                        modeId=glGetUniformLocation(program,"mode");viewId=glGetUniformLocation(program,"screenPose");
                        extentId=glGetUniformLocation(program,"cropExtent");
                        gunPoseId=glGetUniformLocation(program,"gunPose");spanId=glGetUniformLocation(program,"span");
                        seedId=glGetUniformLocation(program,"dissolveSeed");wipeId=glGetUniformLocation(program,"wipe");
                    }
                }
                if(program!=0){
                    glBindTexture(GL_TEXTURE_2D,tex[0]);glActiveTexture(GL_TEXTURE1);copy(1);glActiveTexture(GL_TEXTURE0);
                    glUseProgram(program);glUniform2f(originId,x,y);glUniform2f(sizeId,capacityX,capacityY);
                    glUniform4f(gunPoseId,gunX,gunY,gunC,gunS);glUniform2f(spanId,low,high);
                    glUniform1f(seedId,t.dissolveSeed);glUniform1f(wipeId,t.wipe);
                    glUniform2f(exitId,t.singularity?1:0,surfacing?t.exitPlane(ship):-512);
                    if(t.singularity && t.frost>=0){
                        int mask=silhouette.texture();
                        glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,mask);glActiveTexture(GL_TEXTURE0);
                    }
                    if(surfacing){
                        glPushMatrix();glTranslatef(ship.getLocation().x,ship.getLocation().y,0);glRotatef(ship.getFacing(),0,0,1);
                        glUniform1i(modeId,5);drawSuit();glPopMatrix();
                    }
                    if(t.frost>=0 || folding){
                        double rad=Math.toRadians(ship.getFacing());
                        float px=view.convertWorldWidthToScreenWidth(1);
                        glUniform4f(viewId,view.convertWorldXtoScreenX(ship.getLocation().x)-x,
                                view.convertWorldYtoScreenY(ship.getLocation().y)-y,px*(float)Math.cos(rad),px*(float)Math.sin(rad));
                        glUniform2f(extentId,w,h);
                        if(t.frost>=0){
                            frostFilm.draw(t,ship,low,high,left,right,gunX,gunY,modeId,tex[0]);
                            return;
                        }
                    }
                    int mask=silhouette.texture();
                    glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,mask);glActiveTexture(GL_TEXTURE0);
                    glUniform1i(modeId,folding?(t.rigidHull?6:3):0);
                    if(folding){
                        glUniform3f(foldId,t.offset,t.lengthScale,t.entryPlane(ship));
                        glUniform3f(mouthId,t.mouthWidth(),t.mouthHeight(),t.rigidHull?1:t.widthAt(t.entryPlane(ship)));
                        glUniform2f(sectionId,t.sectionLow,t.sectionHigh);
                    }
                    glPushMatrix();glTranslatef(ship.getLocation().x,ship.getLocation().y,0);glRotatef(ship.getFacing(),0,0,1);
                    drawSuit();
                    if(folding && !t.rigidHull && t.lengthScale>.005f){
                        glUniform1i(modeId,4);
                        glBegin(GL_QUAD_STRIP);
                        for(int i=-silhouette.size/2;i<=silhouette.size/2;i+=4){
                            float forward=t.offset+i*t.lengthScale;
                            float halfWidth=256*t.widthAt(forward);
                            glTexCoord2f(i,-256);glVertex2f(forward,-halfWidth);
                            glTexCoord2f(i,256);glVertex2f(forward,halfWidth);
                        }
                        glEnd();
                    }
                    glPopMatrix();
                }
            }
        }finally{glUseProgram(previous);glPopAttrib();glActiveTexture(unit);}
    }
}
