package wolf;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL20.*;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;

/** Local axes: +Y toward the face, X across the visor. Dimensions in combat units. */
public final class EyeRibbon {
    static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0)
            throw new IllegalStateException(glGetShaderInfoLog(shader, 4096));
        return shader;
    }

    private final MotionWake wake=new MotionWake(.26f);
    private float forwardFlow;
    private SpriteAPI face;
    private int lensShader;
    private final java.nio.FloatBuffer plane=org.lwjgl.BufferUtils.createFloatBuffer(4);
    private void texturePlane(int coord,float x,float y,float offset){
        plane.clear();plane.put(x).put(y).put(0f).put(offset).flip();
        glTexGen(coord,GL_EYE_PLANE,plane);
    }
    private void maskLensWithArmor(){
        if(face==null){
            face=Global.getSettings().getSprite("graphics/ships/Mobile_Suit/ASW_G_08/combat/strike/head.png");
            String vertex="""
                #version 120
                varying vec2 head;
                void main(){
                    vec4 eye=gl_ModelViewMatrix*gl_Vertex;
                    head=vec2(dot(gl_EyePlaneS[0],eye),dot(gl_EyePlaneT[0],eye));
                    gl_FrontColor=gl_Color;
                    gl_Position=ftransform();
                }
                """;
            String fragment="""
                #version 120
                varying vec2 head;
                uniform sampler2D armor;
                uniform vec4 mapping;
                float visor(vec2 tex){
                    vec4 c=texture2D(armor,tex);
                    return smoothstep(.009,.085,c.r-c.b)*smoothstep(.005,.05,c.r-c.g)*c.a;
                }
                void main(){
                    float lateral=abs(head.x);
                    float visible=1.;
                    if(lateral<12. && abs(head.y)<12.){
                        vec2 tex=head*mapping.xy+mapping.zw;
                        float gold=max(visor(tex),visor(tex-vec2(sign(head.x)*.45,.27)*mapping.xy));
                        // Only a slit opens between the cheek and the brow. Outside the
                        // brow the arc is free to widen to its normal thickness.
                        float browHeight=3.80-1.05*(min(lateral,7.)-5.6)-.08*max(0.,lateral-7.);
                        float slit=(1.-smoothstep(.23,.46,abs(head.y-browHeight)))
                                   *smoothstep(4.94,5.34,lateral);
                        float beyond=smoothstep(6.95,9.65,lateral);
                        visible=(1.-gold)*mix(slit,1.,beyond);
                    }
                    gl_FragColor=vec4(gl_Color.rgb,gl_Color.a*visible);
                }
                """;
            lensShader=glCreateProgram();
            int vs=compile(GL_VERTEX_SHADER,vertex),fs=compile(GL_FRAGMENT_SHADER,fragment);
            glAttachShader(lensShader,vs);glAttachShader(lensShader,fs);glLinkProgram(lensShader);
            if(glGetProgrami(lensShader,GL_LINK_STATUS)==0)throw new IllegalStateException(glGetProgramInfoLog(lensShader,4096));
            glDeleteShader(vs);glDeleteShader(fs);
        }
        face.bindTexture();
        float u=face.getTextureWidth()/face.getWidth(),v=face.getTextureHeight()/face.getHeight();
        texturePlane(GL_S,1,0,0);
        texturePlane(GL_T,0,1,0);
        glUseProgram(lensShader);
        glUniform4f(glGetUniformLocation(lensShader,"mapping"),u,v,face.getCenterX()*u,face.getCenterY()*v);
    }
    private static final float EYE_X=5.6f,EYE_Y=3.8f;
    private static float sin(double v){return (float)Math.sin(v);}
    private static float smooth(float v){v=Math.max(0,Math.min(1,v));return v*v*(3-2*v);}
    private final Discharge[] eyes={new Discharge(5027),new Discharge(9133)};
    private final float[] x=new float[40],y=new float[40],width=new float[40],voltage=new float[40];
    private int points;

    // One shot contains rigid polylines. Only the visible length and wind change between strikes.
    private static final class Channel {
        final float[] x=new float[40],y=new float[40],at=new float[40];
        int count;
        void add(float px,float py,float distance){
            x[count]=px;y[count]=py;at[count]=distance;count++;
        }
    }
    private static final class Discharge {
        final java.util.Random random;
        final Channel main=new Channel();
        final Channel[] fork={new Channel(),new Channel(),new Channel(),new Channel()};
        int branches;
        float next;
        Discharge(int seed){random=new java.util.Random(seed);}
        float between(float lo,float hi){return lo+(hi-lo)*random.nextFloat();}
        void update(float t){
            if(t<next)return;
            next=t+between(.041f,.078f);
            main.count=0;
            main.add(0,0,0);
            main.add(1.40f,-1.47f,.024f);
            main.add(4.40f,-1.71f,.077f);
            int corners=6+random.nextInt(5);
            float reach=between(51,58), drop=between(40,50);
            float bank=between(-4,4);
            for(int j=1;j<=corners;j++){
                float u=j==corners?1:(j+between(-.34f,.34f))/corners;
                float s=.077f+.923f*u;
                float offset=between(-5.8f,5.8f)*Math.min(1,u*5)*(j==corners?.55f:1f);
                float px=4.40f+(reach-4.40f)*u+.54f*offset;
                float py=-1.71f-u*(14+(drop-15.71f)*u)+offset+bank*4*u*(1-u);
                int last=main.count-1;
                if(j>1 && random.nextFloat()<.62f){
                    float f=between(.36f,.72f),jag=between(1.5f,3.7f)*(random.nextBoolean()?1:-1);
                    main.add(main.x[last]+f*(px-main.x[last])+.35f*jag,
                             main.y[last]+f*(py-main.y[last])+jag,
                             main.at[last]+f*(s-main.at[last]));
                }
                main.add(px,py,s);
            }
            branches=2+random.nextInt(3);
            for(int j=0;j<branches;j++){
                Channel arm=fork[j];arm.count=0;
                // Choose an actual junction from a different section for each fork.
                float target=.17f+.57f*(j+random.nextFloat())/branches;
                int root=1;
                while(root<main.count-2 && main.at[root]<target)root++;
                float ox=main.x[root],oy=main.y[root],start=main.at[root];
                arm.add(ox,oy,start);
                float dx=between(5.5f,13.0f),dy=between(3.5f,9f)*(random.nextBoolean()?1:-1)-dx*.42f;
                float span=Math.min(1-start,between(.09f,.21f));
                int joints=2+random.nextInt(3);
                for(int k=1;k<=joints;k++){
                    float f=k==joints?1:(k+between(-.25f,.25f))/joints;
                    float nick=k==joints?0:between(-2.3f,2.3f);
                    arm.add(ox+dx*f+.4f*nick,oy+dy*f+nick,start+span*f);
                }
            }
        }
    }
    private void path(Channel channel,int side,float extent,boolean trunk,float t){
        points=0;
        if(extent<=channel.at[0])return;
        for(int j=0;j<channel.count;j++){
            float s=channel.at[j],px=channel.x[j],py=channel.y[j];
            boolean tip=s>=extent;
            if(tip && j>0){
                float f=(extent-channel.at[j-1])/(s-channel.at[j-1]);
                px=channel.x[j-1]+(px-channel.x[j-1])*f;
                py=channel.y[j-1]+(py-channel.y[j-1])*f;s=extent;
            }
            float dx=side*px,dy=py;
            float aim=(float)Math.atan2(dx*wake.y-dy*wake.x,dx*wake.x+dy*wake.y);
            float drift=smooth((s-.17f)/.83f)*wake.load;
            float lag=drift*(Math.max(-.64f,Math.min(.64f,aim))+.14f*wake.turn);
            x[j]=side*EYE_X+(float)(dx*Math.cos(lag)-dy*Math.sin(lag))+wake.x*.11f*drift;
            float inward=forwardFlow*smooth((s-.17f)/.62f);
            x[j]-=(x[j]-side*EYE_X)*.27f*inward;
            y[j]=EYE_Y+(float)(dx*Math.sin(lag)+dy*Math.cos(lag))+wake.y*.11f*drift;
            float f=(s-channel.at[0])/(channel.at[channel.count-1]-channel.at[0]);
            width[j]=(trunk?1.5f:.68f)*(1-.50f*f);
            if(trunk)width[j]*=.26f+.74f*smooth(s/.115f);
            if(j==channel.count-1 || tip)width[j]=.035f;
            voltage[j]=.55f+.45f*sin(29*s-102*t+side);
            points++;
            if(tip)break;
        }
    }
    private float timePhase;
    private void strip(float size,float r,float g,float b,float alpha){
        glBegin(GL_TRIANGLE_STRIP);
        for(int i=0;i<points;i++){
            int l=Math.max(0,i-1),h=Math.min(points-1,i+1);
            float dx=x[h]-x[l],dy=y[h]-y[l],k=size*width[i]/Math.max(.001f,(float)Math.hypot(dx,dy));
            float f=(float)i/(points-1);
            float crest=.5f+.5f*sin(19*f-timePhase*3f+1.7f*sin(8*f-timePhase));
            float opacity=alpha*(1f-.33f*f)*(.83f+.17f*crest);
            float ember=(1-f)*.32f+crest*.22f;
            float light=(r*.31f+g*.52f+b*.17f);
            float muted=.085f+.13f*f;
            float cr=r*(1-muted)+light*muted;
            float cg=g*(1-muted)+light*muted+ember*.035f;
            float cb=b*(1-muted)+light*muted+(.6f-ember)*.047f;
            if(size<.4f){
                opacity*=.53f+.47f*voltage[i];
                cg+=.18f*voltage[i];cb+=.10f*voltage[i];
            }else if(size<1f){
                cr=Math.min(1f,cr+.15f*voltage[i]);
                opacity*=.74f+.37f*voltage[i];
            }
            glColor4f(cr,cg,cb,opacity);glVertex2f(x[i]-dy*k,y[i]+dx*k);glVertex2f(x[i]+dy*k,y[i]-dx*k);
        }glEnd();
    }
    private void glow(float cx,float cy,float size,float a){
        glBegin(GL_TRIANGLE_FAN);glColor4f(1,.12f,.16f,a);glVertex2f(cx,cy);
        glColor4f(1,.015f,.04f,0);for(int i=0;i<=32;i++){
            double v=i*Math.PI/16;glVertex2f(cx+size*(float)Math.cos(v),cy+.56f*size*sin(v));
        }glEnd();
    }
    private static float pulse(float t,float peak,float rise,float decay){
        float u=(t-peak)/(t<peak?rise:decay);
        return (float)Math.exp(-u*u*2);
    }
    private void ray(float length,float width,float power){
        glBegin(GL_TRIANGLE_FAN);
        glColor4f(.65f,1f,.85f,power);glVertex2f(0,0);
        glColor4f(.04f,.86f,.61f,0);glVertex2f(0,width);
        glColor4f(.08f,.96f,.72f,.05f*power);glVertex2f(length,0);
        glColor4f(.04f,.86f,.61f,0);glVertex2f(0,-width);
        glEnd();
    }
    private void greenHalo(float radius,float power){
        glBegin(GL_TRIANGLE_FAN);
        glColor4f(.17f,.98f,.57f,power);glVertex2f(0,0);
        glColor4f(.02f,.60f,.34f,0);
        for(int i=0;i<=36;i++){
            double a=i*Math.PI/18;glVertex2f(radius*(float)Math.cos(a),radius*(float)Math.sin(a));
        }
        glEnd();
    }
    private static final float[] LENS_RAYS = {7f,2.7f,1.9f,2.1f};

    private void drawLenses(float t, boolean red, float weight) {
        for(int side=-1;side<=1;side+=2){
            // Both lenses are powered at rest. Short local interruptions precede common shutdown.
            float dt=t+(side<0?0:.042f);
            float dropout=.79f*pulse(dt,1.51f,.095f,.14f)
                         +.93f*pulse(dt,1.96f,.11f,.16f)
                         +.86f*pulse(dt,2.37f,.10f,.13f);
            float power=.68f*(1-dropout)*(1-smooth((t-2.64f)/.36f));
            if(red)power=.92f*smooth(t/.16f);
            float rayLength = .62f+.38f*power;
            power *= weight;
            glPushMatrix();glTranslatef(side*EYE_X,EYE_Y,0);
            glScalef(side,1,1);glRotatef(-46f,0,0,1);
            glPushMatrix();glScalef(1.55f,.67f,1);
            if(red){
                glow(0,0,3.4f,.32f*power);glow(0,0,1.9f,.53f*power);
            }else{
                greenHalo(3.4f,.32f*power);greenHalo(1.9f,.53f*power);
            }
            glPopMatrix();
            // Narrow inner end and broad outer corner follow the visor bevel.
            glBegin(GL_QUADS);
            if(red)glColor4f(.98f,.041f,.066f,power*.86f);
            else glColor4f(.07f,.72f,.63f,power*.65f);
            glVertex2f(-2.3f,0);glVertex2f(-.7f,.78f);
            if(red)glColor4f(1f,.19f,.16f,power);
            else glColor4f(.17f,.94f,.85f,power);
            glVertex2f(2.1f,.57f);glVertex2f(.5f,-.70f);glEnd();
            // Mirror the flares about the visor. The medial ray stays inside its own lens.
            if(!red)for(float span:LENS_RAYS){
                ray(span*rayLength,.91f,power*.26f);
                ray(span*.79f,.33f,power*.38f);
                glRotatef(90,0,0,1);
            }
            glPopMatrix();
        }
    }

    private void drawConductor(float t) {
        // Restore the exposed conductor on the dark socket lip after the head pass.
        // It uses the very same nodes, reveal front and armor mask as the discharge.
        float reveal=Math.min(.105f,smooth(t/2.65f));
        for(int side=-1;side<=1;side+=2){
            Discharge shot=eyes[(side+1)/2];
            path(shot.main,side,reveal,true,t);
            if(points<2)continue;
            glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
            strip(.89f,1f,.07f,.105f,.98f);
            strip(.34f,1f,.38f,.29f,.83f);
        }
    }

    void drawSurface(float cx,float cy,float angle,float t,boolean red,boolean conductor,float[] shutter){
        int old=glGetInteger(GL_CURRENT_PROGRAM),matrix=glGetInteger(GL_MATRIX_MODE);
        glPushAttrib(GL_ALL_ATTRIB_BITS);glMatrixMode(GL_MODELVIEW);
        glUseProgram(0);glDisable(GL_TEXTURE_2D);glDisable(GL_ALPHA_TEST);glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);glDepthMask(false);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE);
        // One armor mask per sampled socket. All lens samples share one additive pass.
        int samples = shutter == null ? 1 : 6;
        for (int i = 0; i < samples; i++) {
            glPushMatrix();
            float weight = 1f;
            if (shutter == null) {
                glTranslatef(cx,cy,0);glRotatef(angle,0,0,1);
            } else {
                float u = (i + .5f) / samples;
                int tap = 4 * (int)(u * WolfArmExposure.SAMPLES);
                glTranslatef(shutter[tap],shutter[tap+1],0);
                glRotatef((float)Math.toDegrees(Math.atan2(shutter[tap+3],shutter[tap+2])),0,0,1);
                weight = (1.45f - .90f*u) / samples;
            }
            maskLensWithArmor();
            if (conductor) drawConductor(t);
            else drawLenses(t,red,weight);
            glPopMatrix();
        }
        glMatrixMode(matrix);glUseProgram(old);glPopAttrib();
    }
    void dispose(){if(lensShader!=0)glDeleteProgram(lensShader);}
    void draw(float cx,float cy,float angle,float time,float arcAge,float bodyForward){
        timePhase=time;wake.sample(cx,cy,angle,time);
        // The ship axis controls convergence; head yaw only locates the sockets.
        forwardFlow=smooth(bodyForward/300f)*wake.load;
        float extent=smooth(arcAge/2.65f);if(extent==0)return;
        int prog=glGetInteger(GL_CURRENT_PROGRAM),matrix=glGetInteger(GL_MATRIX_MODE);
        glPushAttrib(GL_ALL_ATTRIB_BITS);glMatrixMode(GL_MODELVIEW);glPushMatrix();
        glTranslatef(cx,cy,0);glRotatef(angle,0,0,1);glUseProgram(0);glDisable(GL_TEXTURE_2D);
        glDisable(GL_ALPHA_TEST);glDisable(GL_DEPTH_TEST);glDepthMask(false);glDisable(GL_CULL_FACE);glEnable(GL_BLEND);
        maskLensWithArmor();
        for(int side=-1;side<=1;side+=2){
            Discharge shot=eyes[(side+1)/2];
            shot.update(time);
            for(int branch=0;branch<=shot.branches;branch++){
                path(branch==0?shot.main:shot.fork[branch-1],side,extent,branch==0,time);
                if(points<2)continue;
                glBlendFunc(GL_SRC_ALPHA,GL_ONE);strip(4.5f,.77f,.01f,.06f,.05f);strip(2.55f,.95f,.02f,.055f,.115f);
                glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);strip(1.5f,.52f,.115f,.15f,.64f);
                strip(.85f,1f,.085f,.14f,.96f);strip(.33f,1f,.77f,.71f,1f);
            }
        }
        glPopMatrix();glMatrixMode(matrix);glUseProgram(prog);glPopAttrib();
    }
}
