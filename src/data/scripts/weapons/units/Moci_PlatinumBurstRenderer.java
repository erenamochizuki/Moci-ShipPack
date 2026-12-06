package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.render.Moci_ShaderManager;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.BufferUtils;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;

/** Render the wake in hull lengths. The two apertures and the shed rings live in world space. */
final class Moci_PlatinumBurstRenderer extends BaseCombatLayeredRenderingPlugin {
    private static final CombatEngineLayers NOSPARK=CombatEngineLayers.UNDER_SHIPS_LAYER;
    private static final CombatEngineLayers LIGHT=CombatEngineLayers.ABOVE_PARTICLES_LOWER;
    private static final int ENTRY=1,EXIT=3,COMET_WAVE=5,ARRIVAL=7;
    private static final float WAVE_DURATION=.36f;
    private final ShipAPI ship;
    private final List<Moci_PlatinumThrusters.Port> ports;
    private final Moci_PlatinumSilhouette silhouette;
    private final ByteBuffer section;
    private final Random random=new Random();
    private final ArrayList<Spark> sparks=new ArrayList<>();
    private float nextContact;
    private static final class Spark {float depth,side,born,life,aft,lateral,length,width,kink;}
    private final ArrayList<Ring> rings=new ArrayList<>();
    private final int[] mouthIds=new int[6];
    private final float[][] mouths=new float[6][3];
    private Moci_PlatinumJump.Transit owner;
    private float clock,nextRing,scale,rootX,rootY;
    private float previousFlight,headX,headY,waveX,waveY;
    private int program=-1,passId,paramsId,timeId,countId,recoilId,mouthId,feedId,passageId;
    private int scene,sceneWidth,sceneHeight,cropId,basisId,extentId,sectionId;
    private final IntBuffer viewport=BufferUtils.createIntBuffer(16);
    private static final class Ring {float x,y,age,dx,dy,bearing,scale;}
    Moci_PlatinumBurstRenderer(ShipAPI ship,List<Moci_PlatinumThrusters.Port> ports,Moci_PlatinumSilhouette silhouette){
        this.ship=ship;this.ports=ports;this.silhouette=silhouette;
        section=BufferUtils.createByteBuffer(64*silhouette.size);
    }
    private static float unit(float v){return Math.min(1,Math.max(0,v));}
    private void locate(Moci_PlatinumJump.Transit t){
        rootX=0;rootY=0;
        if(t.jumped)return;
        if(ports.isEmpty()){
            rootX=Math.min(t.entryPlane(ship),t.offset-279.5f*t.lengthScale);
            return;
        }
        for(int i=0;i<ports.size();i++){
            var port=ports.get(i);port.locate(ship);
            float dx=port.lip.x-ship.getLocation().x,dy=port.lip.y-ship.getLocation().y;
            float[] m=mouths[i];
            m[0]=t.offset+(dx*t.x+dy*t.y)*t.lengthScale;
            m[1]=(dy*t.x-dx*t.y)*t.widthAt(m[0]);
            m[2]=(float)Math.sin(Math.toRadians(port.angle-t.bearing));
            rootX+=m[0];rootY+=m[1];
        }
        rootX/=ports.size();rootY/=ports.size();
        float seal=Moci_PlatinumJump.ease(t.collapse,.94f,1);
        rootX+=(t.entryPlane(ship)-rootX)*seal;rootY*=1-seal;
        for(int i=0;i<ports.size();i++){
            float[] m=mouths[i];
            m[0]+=(rootX-m[0])*seal;m[1]*=1-seal;m[2]*=1-seal;
        }
    }
    @Override public void advance(float dt){
        entity.getLocation().set(ship.getLocation());
        if(dt<=0 || Global.getCombatEngine().isPaused())return;
        for(int i=rings.size()-1;i>=0;i--){
            Ring r=rings.get(i);r.age+=dt;
            if(r.age>=.82f)rings.remove(i);
        }
        Moci_PlatinumJump.Transit t=Moci_PlatinumJump.state(ship);
        if(t==null || !t.singularity || !t.driving)return;
        if(owner!=t){owner=t;clock=nextContact=previousFlight=0;sparks.clear();nextRing=.22f;scale=(t.nose-t.stern)/175;}
        clock+=dt;
        float flight=t.flightAge(),x=ship.getLocation().x,y=ship.getLocation().y;
        if(!t.deployment && previousFlight<Moci_PlatinumJump.COMET_FADE_END && flight>=Moci_PlatinumJump.COMET_FADE_END){
            float u=(Moci_PlatinumJump.COMET_FADE_END-previousFlight)/(flight-previousFlight);
            waveX=headX+u*(x-headX);waveY=headY+u*(y-headY);
        }
        previousFlight=flight;headX=x;headY=y;
        for(int i=sparks.size()-1;i>=0;i--)if(clock-sparks.get(i).born>=sparks.get(i).life)sparks.remove(i);

        locate(t);
        if(!t.jumped && clock>=nextRing){
            Ring r=new Ring();r.scale=scale;r.dx=t.x;r.dy=t.y;r.bearing=t.bearing;
            float length=525;
            float d=rootX-scale*.70f*length;
            r.x=ship.getLocation().x+d*t.x-rootY*t.y;r.y=ship.getLocation().y+d*t.y+rootY*t.x;
            rings.add(r);nextRing=clock+.56f;
        }
    }
    @Override public EnumSet<CombatEngineLayers> getActiveLayers(){return EnumSet.of(NOSPARK,LIGHT);}
    @Override public float getRenderRadius(){return 4600;}
    @Override public boolean isExpired(){return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);}
    @Override public void cleanup(){if(scene!=0)glDeleteTextures(scene);}
    private void quad(float x,float y,float angle,float zoom,float left,float right,float height){
        glPushMatrix();glTranslatef(x,y,0);glRotatef(angle,0,0,1);glScalef(zoom,zoom,1);
        glBegin(GL_QUADS);
        glTexCoord2f(left,-height);glVertex2f(left,-height);
        glTexCoord2f(right,-height);glVertex2f(right,-height);
        glTexCoord2f(right,height);glVertex2f(right,height);
        glTexCoord2f(left,height);glVertex2f(left,height);
        glEnd();glPopMatrix();
    }
    private void setup(){
        String dir="graphics/fx/platinum_reentry/";
        program=Moci_ShaderManager.getInstance().createShader(dir+"shield.vert",dir+"singularity.frag","Moci_PlatinumSingularity");
        if(program==0)return;
        mouthId=glGetUniformLocation(program,"mouth");recoilId=glGetUniformLocation(program,"recoil");passId=glGetUniformLocation(program,"pass");paramsId=glGetUniformLocation(program,"params");
        timeId=glGetUniformLocation(program,"time");countId=glGetUniformLocation(program,"mouthCount");
        cropId=glGetUniformLocation(program,"crop");basisId=glGetUniformLocation(program,"basis");
        extentId=glGetUniformLocation(program,"extent");
        sectionId=glGetUniformLocation(program,"hullSection");
        feedId=glGetUniformLocation(program,"feed");
        passageId=glGetUniformLocation(program,"passage");
        int previous=glGetInteger(GL_CURRENT_PROGRAM);
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program,"sectionMask"),1);
        glUseProgram(previous);
        for(int i=0;i<6;i++)mouthIds[i]=glGetUniformLocation(program,"mouths["+i+"]");
    }
    private void emitAtEdge(float depth,float side,int outward,float pressure){
        float zoom=Math.min(1.45f,scale);
        int count=1+(int)(pressure*(2+random.nextFloat()*3));
        for(int n=0;n<count;n++){
            Spark s=new Spark();s.depth=depth;s.side=side;s.born=clock;
            s.life=.09f+.30f*random.nextFloat();
            s.aft=zoom*(140+330*random.nextFloat());
            s.lateral=outward*s.aft*(.10f+.59f*random.nextFloat());
            s.width=zoom*(.45f+.70f*random.nextFloat());
            s.length=.012f+.037f*random.nextFloat();
            s.kink=(random.nextFloat()-.5f)*5*zoom;
            sparks.add(s);
        }
    }
    private void sampleContact(Moci_PlatinumJump.Transit t){
        if(clock<nextContact || t.jumped || t.pressure<.003f)return;
        nextContact=clock+.032f;
        float plane=t.entryPlane(ship),center=silhouette.size*.5f+(plane-t.offset)/t.lengthScale;
        float widthInAtlas=t.mouthWidth()/t.lengthScale;
        int first=Math.max(0,(int)Math.floor(center-.36f*widthInAtlas));
        int last=Math.min(silhouette.size-1,(int)Math.floor(center+.76f*widthInAtlas)),columns=last-first+1;
        t.sectionLow=t.sectionHigh=0;
        if(columns<=0)return;
        silhouette.readSection(first,columns,section);
        float width=t.rigidHull?1:t.widthAt(plane);
        int middle=Math.max(0,Math.min(columns-1,(int)Math.floor(center)-first));
        int low=silhouette.size,high=-1;
        for(int i=0;i<silhouette.size;i++){
            if((section.get(i*columns+middle)&255)<88)continue;
            low=Math.min(low,i);high=i+1;
        }
        if(high>low){
            t.sectionLow=(low-silhouette.size*.5f)*width;
            t.sectionHigh=(high-silhouette.size*.5f)*width;
        }
        // Every opaque interval has two cut edges, including a separated wing or rifle.
        boolean inside=false;
        for(int i=0;i<=silhouette.size;i++){
            float side=(i-silhouette.size*.5f)*width;
            float depth=t.lipDepth(side);
            int col=(int)Math.floor(center+depth/t.lengthScale)-first;
            boolean solid=i<silhouette.size && col>=0 && col<columns && (section.get(i*columns+col)&255)>=88;
            if(solid!=inside){
                emitAtEdge(depth,side,solid?-1:1,t.pressure);
                inside=solid;
            }
        }
    }
    private void drawContact(Moci_PlatinumJump.Transit t,float opacity){
        if(sparks.isEmpty())return;
        glUniform1i(passId,4);
        glUniform4f(paramsId,0,0,0,opacity);
        glPushMatrix();glTranslatef(t.gateX,t.gateY,0);glRotatef(t.bearing,0,0,1);
        glBegin(GL_QUADS);
        for(Spark s:sparks){
            float age=clock-s.born,tail=Math.max(0,age-s.length),width=s.width;
            float alpha=1-Moci_PlatinumJump.ease(age,s.life*.53f,s.life);
            for(int segment=0;segment<2;segment++){
                float u0=segment*.5f,u1=u0+.5f;
                float t0=tail+(age-tail)*u0,t1=tail+(age-tail)*u1;
                float y0=s.side+s.lateral*t0+(segment==1?s.kink:0)*unit(age/.05f);
                float y1=s.side+s.lateral*t1+(segment==0?s.kink:0)*unit(age/.05f);
                glTexCoord2f(alpha*(.18f+.82f*u0),-1);glVertex2f(s.depth-s.aft*t0,y0-width);
                glTexCoord2f(alpha*(.18f+.82f*u1),-1);glVertex2f(s.depth-s.aft*t1,y1-width);
                glTexCoord2f(alpha*(.18f+.82f*u1),1);glVertex2f(s.depth-s.aft*t1,y1+width);
                glTexCoord2f(alpha*(.18f+.82f*u0),1);glVertex2f(s.depth-s.aft*t0,y0+width);
            }
        }
        glEnd();glPopMatrix();
    }
    // The entry bends the background before hulls draw. The exit bends the
    // completed scene, including the emerging bow and its frost.
    private void refract(Moci_PlatinumJump.Transit t,ViewportAPI view,int pass,float wx,float wy,float age,float strength){
        float zoom=pass==ARRIVAL?scale:Math.min(1.45f,scale);
        viewport.clear();glGetInteger(GL_VIEWPORT,viewport);
        int vx=viewport.get(0),vy=viewport.get(1),vw=viewport.get(2),vh=viewport.get(3);
        float px=vw/view.getVisibleWidth(),py=vh/view.getVisibleHeight();
        float reach=pass==ENTRY?266:(pass==ARRIVAL?240:215);
        float cx=vx+(wx-view.getLLX())*px,cy=vy+(wy-view.getLLY())*py;
        int x=Math.max(vx,(int)Math.floor(cx-reach*zoom*px)),y=Math.max(vy,(int)Math.floor(cy-reach*zoom*py));
        int w=Math.min(vx+vw,(int)Math.ceil(cx+reach*zoom*px))-x;
        int h=Math.min(vy+vh,(int)Math.ceil(cy+reach*zoom*py))-y;
        if(w<=0 || h<=0)return;
        glActiveTexture(GL_TEXTURE0);
        if(scene==0)scene=glGenTextures();
        glBindTexture(GL_TEXTURE_2D,scene);
        if(w>sceneWidth || h>sceneHeight){
            sceneWidth=Math.max(sceneWidth,(w+63)&~63);sceneHeight=Math.max(sceneHeight,(h+63)&~63);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGB8,sceneWidth,sceneHeight,0,GL_RGB,GL_UNSIGNED_BYTE,(ByteBuffer)null);
        }
        glCopyTexSubImage2D(GL_TEXTURE_2D,0,0,0,x,y,w,h);
        glDisable(GL_BLEND);glUniform1i(passId,pass);
        glUniform4f(cropId,x,y,sceneWidth,sceneHeight);glUniform2f(extentId,w,h);
        glUniform4f(basisId,t.x*px*zoom,t.y*py*zoom,-t.y*px*zoom,t.x*py*zoom);
        glUniform4f(paramsId,age,strength,pass==ENTRY?t.pressure:0,view.getAlphaMult());
        if(pass==ENTRY)quad(wx,wy,t.bearing,zoom,-245,245,245);
        else if(pass==EXIT)quad(wx,wy,t.bearing,zoom,-125,125,178);
        else if(pass==ARRIVAL)quad(wx,wy,t.bearing,zoom,-229,229,229);
        else quad(wx,wy,t.bearing,zoom,-80,80,200);
        glEnable(GL_BLEND);
    }
    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        Moci_PlatinumJump.Transit t=owner;
        if(t==null || isExpired() || (!t.driving && rings.isEmpty()))return;
        if(ship!=Global.getCombatEngine().getPlayerShip() && !Global.getCombatEngine().isAwareOf(0,ship))return;
        if(program<0)setup();
        if(program==0)return;
        int old=glGetInteger(GL_CURRENT_PROGRAM),unit=glGetInteger(GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_TEXTURE_BIT);
        try{
            glDisable(GL_ALPHA_TEST);glDisable(GL_CULL_FACE);glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE);
            glUseProgram(program);glUniform1f(timeId,clock);
            float flight=t.flightAge();
            float crossing=t.tailCrossingTime();
            float u=unit(flight/crossing);
            float passed=u*(.85f+.15f*u);
            float shrink=Moci_PlatinumJump.ease(flight,crossing,Moci_PlatinumJump.COMET_FADE_END);
            float meteorAlpha=1-Moci_PlatinumJump.ease(flight,crossing+.04f,Moci_PlatinumJump.COMET_FADE_END);
            float zoom=Math.min(1.45f,scale);
            glUniform4f(passageId,passed,Moci_PlatinumJump.COMET_SPEED*crossing/scale,
                    zoom/scale,flight-crossing);
            glUniform1f(recoilId,Moci_PlatinumJump.ease(flight,0,crossing));
            glUniform2f(mouthId,t.mouthWidth()/zoom,t.mouthHeight()/zoom);
            float gap=t.jumped?0:Math.max(0,(t.entryPlane(ship)-rootX)/zoom);
            float coupling=t.jumped?1:1-Moci_PlatinumJump.ease(gap,0,100);
            glUniform3f(feedId,coupling,Math.min(gap,100),t.closure());
            float sealed=Moci_PlatinumJump.CLOSURE_DURATION;
            float intensity=unit(clock/.16f)*(1-Moci_PlatinumJump.ease(t.closingAge(),sealed,sealed+.26f));
            if(layer==NOSPARK){
                if(t.deployment)return;
                if(!t.jumped && t.driving && t.pressure>.003f){
                    sampleContact(t);
                    float width=t.rigidHull?1:t.widthAt(t.entryPlane(ship));
                    int mask=silhouette.texture();
                    glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,mask);glActiveTexture(GL_TEXTURE0);
                    glUniform4f(sectionId,.5f+(t.entryPlane(ship)-t.offset)/(t.lengthScale*silhouette.size),
                            zoom/(width*silhouette.size),1f/silhouette.size,1);
                }else glUniform4f(sectionId,.5f,0,0,0);
                if(!t.jumped && t.driving){
                    int count=ports.size();
                    glUniform1i(countId,count);
                    for(int i=0;i<count;i++)
                        glUniform3f(mouthIds[i],(mouths[i][0]-rootX)/scale,(mouths[i][1]-rootY)/scale,mouths[i][2]);
                    glUniform1i(passId,0);
                    glUniform4f(paramsId,0,0,0,view.getAlphaMult());
                    quad(ship.getLocation().x+t.x*rootX-t.y*rootY,ship.getLocation().y+t.y*rootX+t.x*rootY,t.bearing,scale,-880,115,154);
                }
                if(t.driving && t.jumped && !t.emerged && meteorAlpha>0){
                    float cometScale=scale*(1-.94f*shrink);
                    float distance=Math.max(0,-t.entryPlane(ship)/cometScale);
                    glUniform1i(countId,0);glUniform1i(passId,6);
                    glUniform4f(paramsId,flight,0,distance,view.getAlphaMult()*meteorAlpha);
                    quad(ship.getLocation().x,ship.getLocation().y,t.bearing,cometScale,-880,115,154);
                }
                glUniform1i(passId,2);
                for(Ring r:rings){
                    float d=r.scale*r.age*228;
                    glUniform4f(paramsId,r.age/.82f,0,0,view.getAlphaMult()*(1-passed));
                    quad(r.x-d*r.dx,r.y-d*r.dy,r.bearing,r.scale,-25,25,82);
                }
                if(t.driving && intensity>0)refract(t,view,ENTRY,t.gateX,t.gateY,t.foldAge-.40f,intensity);
                float waveAge=(flight-Moci_PlatinumJump.COMET_FADE_END)/WAVE_DURATION;
                if(t.driving && previousFlight>=Moci_PlatinumJump.COMET_FADE_END && waveAge>=0 && waveAge<1)
                    refract(t,view,COMET_WAVE,waveX,waveY,waveAge,1);
            }else if(t.driving){
                drawContact(t,view.getAlphaMult());
                if(t.jumped){
                    float reveal=t.emerged?t.frost:flight-Moci_PlatinumJump.EXIT_PRELUDE-
                            (t.deployment?0:Moci_PlatinumJump.COMET_DURATION);
                    float arrival=reveal+Moci_PlatinumJump.EXIT_PRELUDE;
                    if(arrival>0 && reveal<1.05f){
                        if(t.emerged){
                            int mask=silhouette.texture();
                            glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,mask);glActiveTexture(GL_TEXTURE0);
                            float side=(t.exitY-ship.getLocation().y)*t.x-(t.exitX-ship.getLocation().x)*t.y;
                            glUniform4f(sectionId,.5f+t.exitPlane(ship)/silhouette.size,.5f+side/silhouette.size,
                                    scale/silhouette.size,1);
                        }else glUniform4f(sectionId,0,0,0,0);
                        refract(t,view,ARRIVAL,t.exitX,t.exitY,arrival,reveal);
                    }
                    float age=Math.max(0,.20f+reveal);
                    float glow=unit(age/.12f)*unit((1.64f-age)/.48f);
                    if(glow>0)refract(t,view,EXIT,t.exitX,t.exitY,age,glow);
                }
            }
        }finally{glUseProgram(old);glPopAttrib();glActiveTexture(unit);}
    }
}
