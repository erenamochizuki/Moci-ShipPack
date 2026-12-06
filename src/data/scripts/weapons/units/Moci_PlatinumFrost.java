package data.scripts.weapons.units;

import com.fs.starfarer.api.combat.ShipAPI;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Random;
import org.lwjgl.opengl.GLContext;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.EXTFramebufferObject.*;

/** The polygons that cover the armor become the flying flakes. Their alpha is
 * sampled from the live surface on the release frame, including a turning rifle. */
final class Moci_PlatinumFrost {
    private static final float FIRST_CRACK=.24f, MAX_FLAKE_LIFE=1.27f;
    private static final float RIME_HOLD=.86f, SNOW_LIFE=.95f;
    private static float sweepDuration(Moci_PlatinumJump.Transit t){
        return t.singularity?Math.max(1.82f,(t.nose-t.stern)/220f):1.82f;
    }
    static float endTime(Moci_PlatinumJump.Transit t){
        return FIRST_CRACK+sweepDuration(t)+Math.max(MAX_FLAKE_LIFE,RIME_HOLD+.57f+SNOW_LIFE)+.20f;
    }
    private static final int SIZE=1024;
    private int half=320;
    private static final int[] DX = {2,1,-1,-2,-1,1}, DY = {0,1,1,0,-1,-1};
    private final ArrayList<Plate> plates = new ArrayList<>();
    private final ArrayList<Plate> releasing = new ArrayList<>();
    private int atlas, fbo;
    private Moci_PlatinumJump.Transit owner;
    private float lastDraw;
    private float bow,span,sweep;
    private int salt;

    private static class Plate {
        float[] x,y,altitude;
        float cx,cy,release,seed,life,spin,tilt;
        float wx,wy,vx,vy,sideX,sideY,angle,born,freeAt;
        boolean flying,passed;
        Snow[] snow;
    }
    private final class Snow {
        final float ax,ay,bx,by,cx,cy,x,y,seed,life;
        final float atA,atB,atC,first,last;
        float wx,wy,c,s,vx,vy;
        boolean lifted;
        Snow(float ax,float ay,float bx,float by,float cx,float cy,float earliest){
            this.ax=ax;this.ay=ay;this.bx=bx;this.by=by;this.cx=cx;this.cy=cy;
            x=(ax+bx+cx)/3;y=(ay+by+cy)/3;
            seed=.5f+jitter(Math.round(x*6),Math.round(y*6),salt);
            atA=Math.max(earliest,liftTime(ax,ay));atB=Math.max(earliest,liftTime(bx,by));
            atC=Math.max(earliest,liftTime(cx,cy));
            first=Math.min(atA,Math.min(atB,atC));last=Math.max(atA,Math.max(atB,atC));
            life=.58f+(SNOW_LIFE-.58f)*seed;
        }
    }
    private static float noise(float x,float y,int seed){
        int i=(int)Math.floor(x),j=(int)Math.floor(y);
        float u=x-i,v=y-j;u=u*u*(3-2*u);v=v*v*(3-2*v);
        float a=jitter(i,j,seed),b=jitter(i,j+1,seed);
        a+=u*(jitter(i+1,j,seed)-a);b+=u*(jitter(i+1,j+1,seed)-b);
        return a+(b-a)*v;
    }
    // A single time field spans the entire skin, including neighboring plates.
    private float liftTime(float x,float y){
        float a=.82f*x+.57f*y,b=.82f*y-.57f*x;
        float fronts=.67f*noise(a/66,b/39,salt)+.34f*noise(b/21,a/19,~salt)+.13f*noise(x/7,y/8,salt);
        return FIRST_CRACK+RIME_HOLD+sweep*Math.max(0,Math.min(1,(bow-x)/span))+fronts;
    }
    private Snow[] powder(Plate p){
        Snow[] cells=new Snow[4*p.x.length];
        float earliest=p.born+.28f;
        for(int i=0;i<p.x.length;i++){
            int j=(i+1)%p.x.length;
            float ax=p.cx,ay=p.cy,bx=p.x[i],by=p.y[i],cx=p.x[j],cy=p.y[j];
            float mx=(ax+bx)*.5f,my=(ay+by)*.5f,nx=(bx+cx)*.5f,ny=(by+cy)*.5f,ox=(cx+ax)*.5f,oy=(cy+ay)*.5f;
            cells[4*i]=new Snow(ax,ay,mx,my,ox,oy,earliest);
            cells[4*i+1]=new Snow(mx,my,bx,by,nx,ny,earliest);
            cells[4*i+2]=new Snow(ox,oy,nx,ny,cx,cy,earliest);
            cells[4*i+3]=new Snow(mx,my,nx,ny,ox,oy,earliest);
        }
        return cells;
    }
    private static float jitter(int x,int y,int salt) {
        int h = (x*73856093 ^ y*19349663 ^ salt) * 0x45d9f3b;
        h = (h ^ h >>> 16) * 0x45d9f3b;
        return ((h ^ h >>> 16) & 65535)/65535f-.5f;
    }
    private void add(float[] x,float[] y,int first,int count,float low,float high,Random random) {
        Plate p=new Plate();
        p.x=new float[count]; p.y=new float[count];
        for(int i=0;i<count;i++){
            int k=(first+i)%6;
            p.cx+=(p.x[i]=x[k]); p.cy+=(p.y[i]=y[k]);
        }
        p.cx/=count; p.cy/=count;
        p.altitude=new float[count];
        for(int i=0;i<count;i++){
            int j=(i+1)%count;
            float dx=p.x[j]-p.x[i],dy=p.y[j]-p.y[i];
            p.altitude[i]=Math.abs(dx*(p.cy-p.y[i])-dy*(p.cx-p.x[i]))/(float)Math.hypot(dx,dy);
        }
        p.seed=random.nextFloat();
        float front=(high-p.cx+(p.seed-.5f)*22+7*(float)Math.sin(p.cy*.095))/(high-low);
        p.release=FIRST_CRACK+sweepDuration(owner)*Math.max(0,Math.min(1,front));
        p.life=.78f+.49f*random.nextFloat();
        p.spin=(random.nextFloat()-.5f)*5;
        p.tilt=(1.8f+random.nextFloat()*3.8f);
        plates.add(p);
    }
    private void begin(Moci_PlatinumJump.Transit t,float low,float high,float gunX,float gunY){
        owner=t; plates.clear(); lastDraw=-1;
        half=Math.max(320,(int)Math.ceil(Math.max(-low,high))+16);
        salt=Float.floatToIntBits(t.dissolveSeed);
        bow=high;span=high-low;sweep=sweepDuration(t);
        Random random=new Random(salt);
        // Shared jittered vertices give adjacent plates identical fracture edges.
        for(int i=(int)Math.floor(low/10.35f)-1;i<=(int)Math.ceil(high/10.35f)+1;i++)for(int j=-24;j<=24;j++){
            int col=3*i,row=2*j+(i&1);
            float cx=col*3.45f,cy=row*5.45f;
            boolean onBody=cx>=low-12 && cx<=high+12 && Math.abs(cy)<97;
            if(!onBody && Math.hypot(cx-gunX,cy-gunY)>215)continue;
            float[] x=new float[6],y=new float[6];
            for(int k=0;k<6;k++){
                int a=col+DX[k],b=row+DY[k];
                x[k]=a*3.45f+3.5f*jitter(a,b,salt);
                y[k]=b*5.45f+4.8f*jitter(a,b,~salt);
            }
            if(random.nextFloat()<.40f){
                int cut=random.nextInt(6);
                add(x,y,cut,4,low,high,random);add(x,y,cut+3,4,low,high,random);
            }else add(x,y,0,6,low,high,random);
        }
    }
    private void ensureAtlas(){
        if(fbo!=0)return;
        atlas=glGenTextures();glBindTexture(GL_TEXTURE_2D,atlas);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,SIZE,SIZE,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
        fbo=glGenFramebuffersEXT();
    }
    private static void vertex(float u,float v,float edge,float x,float y){
        glMultiTexCoord2f(GL_TEXTURE0,u,v);
        glMultiTexCoord1f(GL_TEXTURE1,edge);
        glVertex2f(x,y);
    }
    private static void surface(Plate p,float age){
        glMultiTexCoord2f(GL_TEXTURE2,p.seed,p.release-age);
        int n=p.x.length;
        for(int i=0;i<n;i++){
            int j=(i+1)%n;
            vertex(p.cx,p.cy,p.altitude[i],p.cx,p.cy);
            vertex(p.x[i],p.y[i],0,p.x[i],p.y[i]);
            vertex(p.x[j],p.y[j],0,p.x[j],p.y[j]);
        }
    }
    // Only newly released areas are painted into the atlas. Each cell is written once.
    private void bake(boolean fresh,float age,int background){
        boolean split=GLContext.getCapabilities().OpenGL30 || GLContext.getCapabilities().GL_EXT_framebuffer_blit;
        int target=split ? org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER : GL_FRAMEBUFFER_EXT;
        int previous=glGetInteger(GL_FRAMEBUFFER_BINDING_EXT);
        glPushAttrib(GL_VIEWPORT_BIT|GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT);
        try{
            ensureAtlas();
            glBindTexture(GL_TEXTURE_2D,background);
            glBindFramebufferEXT(target,fbo);
            glFramebufferTexture2DEXT(target,GL_COLOR_ATTACHMENT0_EXT,GL_TEXTURE_2D,atlas,0);
            glDrawBuffer(GL_COLOR_ATTACHMENT0_EXT);glViewport(0,0,SIZE,SIZE);
            glDisable(GL_SCISSOR_TEST);glDisable(GL_STENCIL_TEST);glDisable(GL_DEPTH_TEST);glDisable(GL_BLEND);
            glColorMask(true,true,true,true);
            if(fresh && glCheckFramebufferStatusEXT(target)!=GL_FRAMEBUFFER_COMPLETE_EXT)
                throw new IllegalStateException("Incomplete platinum frost atlas");
            if(fresh){glClearColor(0,0,0,0);glClear(GL_COLOR_BUFFER_BIT);}
            glMatrixMode(GL_PROJECTION);glPushMatrix();glLoadIdentity();glOrtho(-half,half,-half,half,-1,1);
            glMatrixMode(GL_MODELVIEW);glPushMatrix();glLoadIdentity();
            glBegin(GL_TRIANGLES);
            for(Plate p:releasing)surface(p,age);
            glEnd();
            glPopMatrix();glMatrixMode(GL_PROJECTION);glPopMatrix();glMatrixMode(GL_MODELVIEW);
        }finally{glBindFramebufferEXT(target,previous);glPopAttrib();}
    }
    private void detach(Plate p,ShipAPI ship,float c,float s,float age){
        float side=(float)Math.tanh(p.cy/25f+(p.seed-.5f)*1.4f)*(34+48*p.seed);
        p.born=age;p.flying=true;p.angle=(float)Math.toRadians(ship.getFacing());
        p.wx=c*p.cx-s*p.cy;p.wy=s*p.cx+c*p.cy;
        if(owner.singularity){
            // Within the exit flow, a plate shares the hull's translation.
            // Give the narrow bow the same outward peel as the broad stern.
            float outward=p.cy==0?p.seed-.5f:p.cy;
            side=Math.copySign(Math.max(Math.abs(side),36+19*p.seed),outward);
            p.freeAt=-1;
        }else{
            p.wx+=ship.getLocation().x;p.wy+=ship.getLocation().y;
            p.vx=.78f*ship.getVelocity().x;p.vy=.78f*ship.getVelocity().y;
        }
        p.sideX=-s*side-c*(64+48*p.seed);p.sideY=c*side-s*(64+48*p.seed);
    }
    private void loose(Plate p,float age,ShipAPI ship){
        float dt=age-p.born;
        if(dt>p.life){p.flying=false;return;}
        float x=p.wx+p.sideX*dt,y=p.wy+p.sideY*dt;
        if(owner.singularity && p.freeAt<0){
            x+=ship.getLocation().x;y+=ship.getLocation().y;
            if(dt>=p.life-.29f){
                p.freeAt=dt;p.wx+=ship.getLocation().x;p.wy+=ship.getLocation().y;
                p.vx=ship.getVelocity().x;p.vy=ship.getVelocity().y;
            }
        }else{
            float travel=owner.singularity?dt-p.freeAt:(float)-Math.expm1(-2.5*dt)/2.5f;
            x+=p.vx*travel;y+=p.vy*travel;
        }
        float a=p.angle+p.spin*dt,c=(float)Math.cos(a),s=(float)Math.sin(a);
        float fold=(float)Math.cos(p.tilt*dt);
        float alpha=Math.min(1,(p.life-dt)/.29f);
        glMultiTexCoord2f(GL_TEXTURE2,alpha,Math.min(1,dt*5));
        for(int i=1;i+1<p.x.length;i++){
            looseVertex(p,0,x,y,c,s,fold);looseVertex(p,i,x,y,c,s,fold);looseVertex(p,i+1,x,y,c,s,fold);
        }
    }
    private void looseVertex(Plate p,int i,float x,float y,float c,float s,float fold){
        float u=p.x[i],v=p.y[i],dx=u-p.cx,dy=(v-p.cy)*fold;
        glMultiTexCoord2f(GL_TEXTURE0,(u+half)/(2*half),(v+half)/(2*half));
        glVertex2f(x+c*dx-s*dy,y+s*dx+c*dy);
    }
    private void snow(Plate p,ShipAPI ship,float age,float c,float s){
        boolean live=false;
        float uvScale=.5f/half;
        for(Snow g:p.snow){
            float dt=age-g.first+.14f;
            if(dt>=g.life)continue;
            live=true;
            float x=ship.getLocation().x+c*g.x-s*g.y,y=ship.getLocation().y+s*g.x+c*g.y;
            float turnC=c,turnS=s,size=1,alpha=1;
            if(age<g.last+.17f){
                glMultiTexCoord2f(GL_TEXTURE2,1,-1);
                snowTriangle(g,x,y,c,s,uvScale,age);
            }
            if(dt>=0){
                if(!g.lifted){
                    g.wx=x-ship.getVelocity().x*dt;g.wy=y-ship.getVelocity().y*dt;
                    g.c=c;g.s=s;g.vx=ship.getVelocity().x;g.vy=ship.getVelocity().y;g.lifted=true;
                }
                float progress=dt/g.life;
                float carry=(float)-Math.expm1(-1.8*dt)/1.8f;
                float aft=-(35+85*g.seed)*dt;
                float outward=Math.copySign(1,g.y+(g.seed-.5f)*17);
                float phase=6.28f*g.seed;
                float side=outward*(23+48*g.seed)*dt+
                           (4+6*g.seed)*(float)(Math.sin(phase+dt*6)-Math.sin(phase))*progress;
                x=g.wx+g.vx*carry+g.c*aft-g.s*side;y=g.wy+g.vy*carry+g.s*aft+g.c*side;
                float spin=dt*(g.seed-.5f)*7,co=(float)Math.cos(spin),si=(float)Math.sin(spin);
                turnC=g.c*co-g.s*si;turnS=g.s*co+g.c*si;
                float airborneSize=.38f+.29f*g.seed;
                size=1-(1-airborneSize)*Moci_PlatinumJump.ease(dt,0,.32f);
                alpha=1-Moci_PlatinumJump.ease(progress,.43f,1);
                glMultiTexCoord2f(GL_TEXTURE2,alpha,Math.min(1,dt/.30f));
                snowTriangle(g,x,y,turnC*size,turnS*size,uvScale,age);
            }
        }
        if(!live)p.snow=null;
    }
    private static void snowTriangle(Snow g,float x,float y,float c,float s,float uvScale,float age){
        snowVertex(g.ax,g.ay,g.x,g.y,x,y,c,s,uvScale,age-g.atA);
        snowVertex(g.bx,g.by,g.x,g.y,x,y,c,s,uvScale,age-g.atB);
        snowVertex(g.cx,g.cy,g.x,g.y,x,y,c,s,uvScale,age-g.atC);
    }
    private static void snowVertex(float u,float v,float cx,float cy,float x,float y,float c,float s,float uvScale,float age){
        glMultiTexCoord1f(GL_TEXTURE1,age);
        glTexCoord2f(.5f+u*uvScale,.5f+v*uvScale);
        glVertex2f(x+c*(u-cx)-s*(v-cy),y+s*(u-cx)+c*(v-cy));
    }
    void draw(Moci_PlatinumJump.Transit t,ShipAPI ship,float low,float high,float left,float right,
              float gunX,float gunY,int modeId,int background){
        float age=t.frost;
        boolean fresh=owner!=t;
        if(fresh)begin(t,low,high,gunX,gunY);
        double angle=Math.toRadians(ship.getFacing());float c=(float)Math.cos(angle),s=(float)Math.sin(angle);
        releasing.clear();
        float exit=t.singularity && t.driving?t.exitPlane(ship):-Float.MAX_VALUE;
        for(Plate p:plates){
            if(p.passed || p.release>age || p.cx-6<exit)continue;
            p.passed=true;
            if(p.cx<low-10 || p.cx>high+10 || p.cy<left-10 || p.cy>right+10)continue;
            if(age-lastDraw>.25f && age-p.release>p.life)continue;
            detach(p,ship,c,s,age);releasing.add(p);
            p.snow=powder(p);
        }
        lastDraw=age;
        glUniform1i(modeId,1);
        if(fresh || !releasing.isEmpty())bake(fresh,age,background);
        glPushMatrix();glTranslatef(ship.getLocation().x,ship.getLocation().y,0);glRotatef(ship.getFacing(),0,0,1);
        glBegin(GL_TRIANGLES);
        for(Plate p:plates)if(!p.passed && p.cx>=low-10 && p.cx<=high+10 && p.cy>=left-10 && p.cy<=right+10)surface(p,age);
        glEnd();glPopMatrix();
        glBindTexture(GL_TEXTURE_2D,atlas);
        glUniform1i(modeId,7);
        glBegin(GL_TRIANGLES);
        for(Plate p:plates)if(p.snow!=null)snow(p,ship,age,c,s);
        glEnd();
        glUniform1i(modeId,2);
        glBegin(GL_TRIANGLES);
        for(Plate p:plates)if(p.flying)loose(p,age,ship);
        glEnd();
    }
    void cleanup(){if(atlas!=0)glDeleteTextures(atlas);if(fbo!=0)glDeleteFramebuffersEXT(fbo);}
}
