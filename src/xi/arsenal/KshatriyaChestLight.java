package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.units.Moci_NightingaleOptics;
import org.lwjgl.util.vector.Vector2f;

import static org.lwjgl.opengl.GL11.*;

/** Render only to the live native ray endpoint, including shield and I-field interceptions. */
final class KshatriyaChestLight extends BaseCombatLayeredRenderingPlugin {
    private final KshatriyaChestCannon cannon;
    private final ShipAPI ship;
    private static final float SOCKET_LENGTH=16f;
    private static final int SOCKET_SAMPLES=6, BODY_SAMPLES=16;
    // Radii relative to the luminous body. The last stop is transparent bloom.
    private static final float[] RADII={0f,.28f,.55f,.85f,1f,1.38f,2.4f};
    private static final float[][] COLORS={
            {.55f,1f,.66f,.96f},{.39f,1f,.56f,.92f},{.18f,1f,.34f,.83f},
            {.035f,.96f,.19f,.62f},{.014f,.86f,.18f,.40f},
            {.006f,.77f,.24f,.14f},{0f,.54f,.19f,0f}
    };
    // Near and far palettes run from the dense core out to transparent bloom.
    private static final float[][] SCATTER_NEAR={
            {1f,1f,.96f,1f},{.97f,1f,.74f,1f},{.60f,.98f,.28f,.99f},
            {.24f,.88f,.16f,.87f},{.10f,.72f,.25f,.60f},
            {.04f,.45f,.30f,.24f},{.04f,.31f,.28f,0f}
    };
    private static final float[][] SCATTER_FAR={
            {.92f,1f,.97f,1f},{.62f,.98f,.83f,.99f},{.16f,.90f,.62f,.96f},
            {.045f,.73f,.51f,.83f},{.045f,.53f,.48f,.60f},
            {.055f,.35f,.40f,.25f},{.05f,.22f,.35f,0f}
    };
    private final Vector2f[] line=new Vector2f[KshatriyaChestCannon.BEND_STEPS+SOCKET_SAMPLES+BODY_SAMPLES+2];
    private final float[] distance=new float[line.length];
    private final float[] softness=new float[line.length], opacity=new float[line.length];
    private final float[] scatterTint=new float[line.length];
    private final float[] scatterWidth=new float[line.length];
    private final float[] normalX=new float[line.length], normalY=new float[line.length];
    private final boolean[] used=new boolean[KshatriyaChestCannon.SCATTER_COUNT];
    private final float[] emission=new float[used.length];
    private final Vector2f limitedEnd=new Vector2f();
    private final java.util.Random random=new java.util.Random();
    private final Mote[] motes=new Mote[256];
    private int moteCount;
    private final boolean useEndpointFx;
    private float lastCharge, muzzleCharge, muzzleDischarge, fadeTime, muzzleAlpha;
    private boolean muzzleScatter;
    private static final class Mote {
        float x,y,vx,vy,age,life,radius,brightness,tint;
    }

    KshatriyaChestLight(KshatriyaChestCannon cannon){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.cannon=cannon;ship=cannon.gun.getShip();
        useEndpointFx = cannon.endpoints != null;
        for(int i=0;i<line.length;i++)line[i]=new Vector2f();
        for(int i=0;i<motes.length;i++)motes[i]=new Mote();
    }
    @Override public float getRenderRadius(){return cannon.gun.getRange()+340f;}
    @Override public boolean isExpired(){return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);}
    @Override public void advance(float dt){
        entity.getLocation().set(ship.getLocation());
        if(dt<=0f || Global.getCombatEngine().isPaused())return;
        if (useEndpointFx) updateMuzzle(dt);
        for(int i=moteCount-1;i>=0;i--){
            Mote p=motes[i];
            p.age+=dt;
            if(p.age>=p.life){
                motes[i]=motes[--moteCount];motes[moteCount]=p;
                continue;
            }
            p.x+=p.vx*dt;p.y+=p.vy*dt;
        }
        java.util.Arrays.fill(used,false);
        for(BeamAPI beam:cannon.gun.getBeams()){
            if(ship.isPhased() || beam.getBrightness()<.08f)continue;
            int index=cannon.rayIndex(beam,used);
            if(index<0)continue;
            used[index]=true;
            var ray=cannon.rays[index];
            float rate=cannon.scatter?8f*cannon.waveLight(ray):33f;
            emission[index]+=rate*dt*beam.getBrightness();
            int count=(int)emission[index];
            emission[index]-=count;
            if(count>0 && moteCount<motes.length){
                emit(beam,ray,Math.min(count,motes.length-moteCount));
            }
        }
    }

    private void updateMuzzle(float dt) {
        float level = cannon.charge;
        if (level >= .005f && (level > lastCharge || (fadeTime == 0f && level == lastCharge))) {
            muzzleCharge = level;
            muzzleDischarge = cannon.dischargeTime;
            muzzleScatter = cannon.scatter;
            muzzleAlpha = 1f;
            fadeTime = 0f;
        } else if (muzzleAlpha > 0f) {
            fadeTime += dt;
            muzzleAlpha = Moci_NightingaleOptics.chestFadeBrightness(fadeTime);
        }
        lastCharge = level;
    }

    private float bodyRadius(KshatriyaChestCannon.Ray ray){return cannon.scatter?1.32f*ray.radius+.30f:5.6f;}

    private void emit(BeamAPI beam,KshatriyaChestCannon.Ray ray,int count){
        if(useEndpointFx)cannon.endpoints.resolve(beam,ray);
        Vector2f p=beam.getFrom(),end=useEndpointFx?cannon.endpoints.tip:KshatriyaChestCannon.visibleEnd(beam);
        float vx=end.x-p.x,vy=end.y-p.y,straight=(float)Math.hypot(vx,vy);
        float curve=cannon.scatter?cannon.curvedDistance(ray):0f;
        float length=cannon.scatter?Math.min(cannon.waveReach(ray),curve+straight):straight;
        if(length<1f)return;
        for(int i=0;i<count;i++){
            float zone=random.nextFloat();
            boolean terminal=zone<.42f;
            float along=terminal?length-random.nextFloat()*Math.min(length*.18f,90f)
                    :random.nextFloat()*(zone<.64f?Math.min(length,155f):length);
            float side=random.nextBoolean()?1f:-1f;
            float offset=bodyRadius(ray)*(.72f+random.nextFloat()*.46f)*side;
            float outward=(terminal?21f:11f)+random.nextFloat()*(terminal?47f:24f);
            float forward=terminal?-7f+random.nextFloat()*12f:12f+random.nextFloat()*26f;
            float x,y,dx,dy;
            if(along<curve){
                float at=along*KshatriyaChestCannon.BEND_STEPS/cannon.bendLength;
                int j=Math.min(ray.exit-1,(int)at);
                Vector2f a=ray.path[j],b=ray.path[j+1];
                dx=b.x-a.x;dy=b.y-a.y;
                x=a.x+(at-j)*dx;y=a.y+(at-j)*dy;
                float step=cannon.bendLength/KshatriyaChestCannon.BEND_STEPS;
                dx/=step;dy/=step;
            }else{
                dx=vx/Math.max(.001f,straight);dy=vy/Math.max(.001f,straight);
                x=p.x+(along-curve)*dx;y=p.y+(along-curve)*dy;
            }
            Mote m=motes[moteCount++];
            m.x=x-dy*offset;m.y=y+dx*offset;
            m.vx=dx*forward-dy*side*outward;m.vy=dy*forward+dx*side*outward;
            m.age=0f;m.life=.56f+random.nextFloat()*.56f;
            m.radius=(terminal?2.5f:1.6f)+random.nextFloat()*(terminal?3.5f:2.3f);
            m.brightness=beam.getBrightness()*(.60f+.36f*random.nextFloat());
            m.tint=cannon.scatter?Math.min(1f,along/Math.max(1f,cannon.gun.getRange())):-1f;
        }
    }

    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        if(ship.isPhased() || ship.isDoNotRender() || !Global.getCombatEngine().isAwareOf(0,ship))return;
        var beams=cannon.gun.getBeams();
        if(cannon.charge<.005f && muzzleAlpha<=0f && beams.isEmpty() && moteCount==0)return;
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_TEXTURE_BIT|GL_LIGHTING_BIT);
        try{
            glDisable(GL_TEXTURE_2D);glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);glDisable(GL_LIGHTING);
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE);glShadeModel(GL_SMOOTH);
            float alpha=view.getAlphaMult()*ship.getCombinedAlphaMult();
            java.util.Arrays.fill(used,false);
            for(BeamAPI beam:beams){
                float b=beam.getBrightness();
                if(b<=.005f)continue;
                int i=cannon.rayIndex(beam,used);
                if(i<0)continue;
                used[i]=true;
                var ray=cannon.rays[i];
                float light=b*alpha*(cannon.scatter?cannon.waveLight(ray):1f);
                if(light<=.001f)continue;
                if(cannon.scatter && cannon.waveReach(ray)<cannon.curvedDistance(ray))
                    drawEmergingBend(ray,cannon.waveReach(ray)/cannon.bendLength,light);
                else drawBeam(ray,beam,i,light);
            }
            for(int i=0;i<4;i++)drawCharge(cannon.ports[i],i,alpha);
            drawMotes(alpha);
        }finally{glPopAttrib();}
    }
    private void drawCharge(Vector2f p,int port,float alpha){
        float c=useEndpointFx ? muzzleCharge : cannon.charge;
        if(useEndpointFx)alpha*=muzzleAlpha;
        if(c<.005f || alpha<=.001f)return;
        boolean scatter = useEndpointFx ? muzzleScatter : cannon.scatter;
        float gain=KshatriyaChestCannon.smooth(c/.52f);
        float orb=KshatriyaChestCannon.smooth((c-KshatriyaChestCannon.ORB_START)/
                (KshatriyaChestCannon.ORB_READY-KshatriyaChestCannon.ORB_START));
        float release=KshatriyaChestCannon.smooth((useEndpointFx ? muzzleDischarge : cannon.dischargeTime)/.23f);
        float inflow=gain*(1f-.54f*orb);
        for(int n=0;n<22;n++){
            float u=(cannon.time*(.72f+.09f*(n%5))+n*.618034f+port*.137f)%1f;
            double a=n*2.39996+port*1.37+(1-u)*.85;
            float r=(21+gain*40)*(1f-.35f*release)*(1-u)*(1-u);
            float dx=(float)Math.cos(a),dy=(float)Math.sin(a);
            float x=p.x+dx*r,y=p.y+dy*r;
            float fade=(float)Math.sin(Math.PI*u)*inflow*alpha;
            float tail=2f+4f*u;
            glBegin(GL_TRIANGLES);paint(.09f,.96f,.22f,.64f*fade);
            glVertex2f(x-dy,y+dx);glVertex2f(x+dy,y-dx);
            paint(.04f,.67f,.24f,0);glVertex2f(x+tail*dx,y+tail*dy);glEnd();
            glow(x,y,1.2f+u*1.8f,.16f+.30f*u,1f,.34f+.23f*u,.91f*fade);
        }
        float radius=(2.4f+8.6f*orb)*(1f-.59f*release);
        float ball=alpha*gain*(1f-.29f*release);
        if(scatter && cannon.emitted && fadeTime==0f){
            float pulse=0f;
            for(int i=port*KshatriyaChestCannon.PER_PORT;i<(port+1)*KshatriyaChestCannon.PER_PORT;i++){
                float age=cannon.dischargeTime-cannon.rays[i].delay;
                if(age>0f && age<.105f)pulse=Math.max(pulse,
                        KshatriyaChestCannon.smooth(age/.018f)*(1f-KshatriyaChestCannon.smooth(age/.105f)));
            }
            glow(p.x,p.y,13f+8f*pulse,.12f,.85f,.35f,.34f*pulse*alpha);
            radius*=1f+.55f*pulse;
        }
        glow(p.x,p.y,radius*2.05f,.015f,.74f,.38f,.32f*ball);
        glow(p.x,p.y,radius*1.18f,.10f,.98f,.24f,.67f*ball);
        glow(p.x,p.y,radius*.74f,scatter?.86f:.63f,1f,scatter?.39f:.53f,.79f*ball);
        double facing=Math.toRadians(ship.getFacing());
        float dx=(float)Math.cos(facing),dy=(float)Math.sin(facing);
        float highlight=(1f-release)*radius*.16f;
        glow(p.x+highlight*dx,p.y+highlight*dy,
                radius*.41f,.89f,1f,.79f,.88f*ball);
        if(release>0f){
            // Drain the round charge into a short luminous throat embedded in the physical aperture.
            glBegin(GL_TRIANGLE_FAN);
            paint(.47f,1f,.75f,.65f*ball*release);
            glVertex2f(p.x+2f*dx,p.y+2f*dy);
            paint(.03f,.86f,.42f,0f);
            for(int j=0;j<=16;j++){
                double angle=j*Math.PI/8;
                float along=3f+8f*(float)Math.cos(angle),across=5.5f*(float)Math.sin(angle);
                glVertex2f(p.x+along*dx-across*dy,p.y+along*dy+across*dx);
            }
            glEnd();
        }
    }
    private void drawBeam(KshatriyaChestCannon.Ray ray,BeamAPI beam,int id,float alpha){
        int exit=ray.exit;
        for(int j=0;j<exit;j++)line[j].set(ray.path[j]);
        line[exit].set(beam.getFrom());
        if(useEndpointFx)cannon.endpoints.resolve(beam,ray);
        Vector2f p=line[exit],end=useEndpointFx?cannon.endpoints.tip:KshatriyaChestCannon.visibleEnd(beam);
        float dx=end.x-p.x,dy=end.y-p.y,len=(float)Math.hypot(dx,dy);
        boolean hit=useEndpointFx?cannon.endpoints.hit:beam.getDamageTarget()!=null;
        if(cannon.scatter && !useEndpointFx){
            float allowed=Math.max(0f,cannon.waveReach(ray)-cannon.curvedDistance(ray));
            if(len>allowed && len>0f){
                dx*=allowed/len;dy*=allowed/len;len=allowed;
                limitedEnd.set(p.x+dx,p.y+dy);end=limitedEnd;hit=false;
            }
        }
        float tail=Math.min(len*.24f,cannon.scatter?130f:215f);
        int last=exit;
        // The short socket transition follows the animated emitter.
        if(exit==0 && len>.01f){
            for(int j=1;j<=SOCKET_SAMPLES;j++){
                float d=SOCKET_LENGTH*j/SOCKET_SAMPLES;
                if(d>=len)break;
                line[++last].set(p.x+dx*d/len,p.y+dy*d/len);
            }
        }
        Vector2f bodyStart=line[last];
        for(int j=1;j<=BODY_SAMPLES;j++){
            float u=j/(float)BODY_SAMPLES;
            line[++last].set(bodyStart.x+(end.x-bodyStart.x)*u,bodyStart.y+(end.y-bodyStart.y)*u);
        }
        float range=Math.max(1f,cannon.gun.getRange());
        float rangeFraction=Math.min(1f,(len+(cannon.scatter?cannon.curvedDistance(ray):0f))/range);
        float freeEnd=hit?0f:KshatriyaChestCannon.smooth((rangeFraction-.88f)/.12f);
        drawRibbon(ray,last,rangeFraction,freeEnd,alpha);
        float w=bodyRadius(ray);
        if(cannon.scatter && hit && !useEndpointFx){
            glow(end.x,end.y,w*4.2f,.08f,.74f,.42f,.40f*alpha);
            glow(end.x,end.y,w*2.1f,.60f,1f,.74f,.78f*alpha);
            glow(end.x,end.y,w*.82f,1f,1f,.90f,.94f*alpha);
        }
        if(len<12f)return;
        dx/=len;dy/=len;
        if(!hit && cannon.dischargeTime-(cannon.scatter?ray.delay:0f)<.53f && rangeFraction<.995f){
            // A convex wave at the advancing native endpoint, with both shoulders trailing it.
            float front=w*(cannon.scatter?3.4f:4.1f);
            float light=alpha*.83f*(1f-KshatriyaChestCannon.smooth((rangeFraction-.65f)/.35f));
            glBegin(GL_TRIANGLE_STRIP);
            for(int j=-8;j<=8;j++){
                float side=j/8f,back=side*side*front*.78f,off=side*front;
                float x=end.x-dx*back-dy*off,y=end.y-dy*back+dx*off;
                paint(.52f,1f,.77f,light*(1f-side*side));
                glVertex2f(x,y);
                paint(.035f,.91f,.38f,0f);
                glVertex2f(x-dx*w*2.5f,y-dy*w*2.5f);
            }
            glEnd();
        }
        if(useEndpointFx)return;
        for(int k=-2;k<=2;k++){
            if(k==0)continue;
            float drift=.09f*(float)Math.sin(cannon.time*7f+id*.8f+k);
            glBegin(GL_TRIANGLE_STRIP);
            for(int n=0;n<=6;n++){
                float u=n/6f;
                float offset=w*k*(.24f+(1.40f+drift)*u*u);
                float x=end.x-dx*tail*(1f-u)-dy*offset,y=end.y-dy*tail*(1f-u)+dx*offset;
                float width=w*(.10f+.17f*u);
                paint(.18f,1f,.44f,alpha*.54f*(float)Math.sin(Math.PI*u));
                glVertex2f(x-dy*width,y+dx*width);glVertex2f(x+dy*width,y-dx*width);
            }
            glEnd();
        }
        if(hit && !cannon.scatter)glow(end.x,end.y,w*3.2f,.26f,1f,.40f,.56f*alpha);
    }

    private void drawEmergingBend(KshatriyaChestCannon.Ray ray,float progress,float alpha){
        float at=Math.min(ray.exit,progress*KshatriyaChestCannon.BEND_STEPS);
        int last=(int)at;
        for(int j=0;j<=last;j++)line[j].set(ray.path[j]);
        if(at>last && last<ray.exit){
            Vector2f a=ray.path[last],b=ray.path[last+1];
            float f=at-last;
            line[++last].set(a.x+(b.x-a.x)*f,a.y+(b.y-a.y)*f);
        }
        if(last>0){
            float fraction=cannon.waveReach(ray)/Math.max(1f,cannon.gun.getRange());
            drawRibbon(ray,last,fraction,0f,alpha);
            Vector2f tip=line[last];
            // The leading crest straddles the ribbon and trails backward along its actual tangent.
            float w=bodyRadius(ray),nx=normalX[last],ny=normalY[last];
            glBegin(GL_TRIANGLE_STRIP);
            for(int j=-8;j<=8;j++){
                float u=j/8f,bulge=u*u*w*2.3f,side=u*w*2.15f;
                float x=tip.x+nx*side-ny*bulge,y=tip.y+ny*side+nx*bulge;
                paint(.82f,1f,.79f,alpha*.77f*(1f-u*u));glVertex2f(x,y);
                paint(.10f,.78f,.48f,0f);glVertex2f(x-ny*w*2.8f,y+nx*w*2.8f);
            }
            glEnd();
            glow(tip.x,tip.y,w*2.1f,.92f-.34f*fraction,1f,.68f+.28f*fraction,alpha*.66f);
        }
    }

    private void drawRibbon(KshatriyaChestCannon.Ray ray,int last,float rangeFraction,float freeEnd,float alpha){
        distance[0]=0;
        for(int j=1;j<=last;j++)distance[j]=distance[j-1]+(float)Math.hypot(line[j].x-line[j-1].x,line[j].y-line[j-1].y);
        if(distance[last]<.01f)return;
        float w=bodyRadius(ray);
        float reach=cannon.scatter?cannon.waveReach(ray):0f;
        float frontGain=cannon.scatter?1f-KshatriyaChestCannon.smooth((rangeFraction-.85f)/.15f):0f;
        for(int j=0;j<=last;j++){
            Vector2f before=line[Math.max(0,j-1)],after=line[Math.min(last,j+1)];
            float vx=after.x-before.x,vy=after.y-before.y,length=(float)Math.hypot(vx,vy);
            normalX[j]=length>0f?-vy/length:0f;
            normalY[j]=length>0f?vx/length:0f;
            float u=distance[j]/distance[last];
            softness[j]=KshatriyaChestCannon.smooth(u*rangeFraction);
            float endFade=1f-freeEnd*KshatriyaChestCannon.smooth((u-.77f)/.23f);
            if(cannon.scatter){
                // Sample against full range so the colour stays on the arc while the wavefront advances.
                // Fine rays cool sooner than the thicker cores.
                scatterTint[j]=KshatriyaChestCannon.smooth(u*rangeFraction+(4f-ray.radius)*.095f);
                float behindHead=Math.max(0f,reach-distance[j]);
                float crest=frontGain*(1f-KshatriyaChestCannon.smooth(behindHead/(48f+6f*w)));
                scatterWidth[j]=1f+.28f*crest;
                float depth=j<=ray.exit?.93f+.07f*ray.depth[j]:1f;
                opacity[j]=(1f-.24f*softness[j])*depth*endFade;
            }else{
                opacity[j]=(1f-.46f*softness[j])*endFade;
            }
        }
        for(int band=0;band<RADII.length-1;band++){
            for(int side=-1;side<=1;side+=2){
                glBegin(GL_TRIANGLE_STRIP);
                for(int j=0;j<=last;j++){
                    float t=distance[j]/distance[last];
                    float socket=KshatriyaChestCannon.smooth(distance[j]/SOCKET_LENGTH);
                    float width=w*(.28f+.72f*socket);
                    if(cannon.scatter)width*=scatterWidth[j];
                    edge(j,band,side,width,t,socket,alpha);
                    edge(j,band+1,side,width,t,socket,alpha);
                }
                glEnd();
            }
        }
    }

    private void edge(int j,int band,int side,float width,float t,float socket,float alpha){
        float radius=RADII[band];
        float offset=side*width*radius*(1f+.24f*softness[j]*Math.min(1f,radius));
        if(cannon.scatter){
            float[] warm=SCATTER_NEAR[band],cool=SCATTER_FAR[band];
            float mix=scatterTint[j];
            paint(warm[0]+(cool[0]-warm[0])*mix,warm[1]+(cool[1]-warm[1])*mix,
                    warm[2]+(cool[2]-warm[2])*mix,alpha*opacity[j]*(warm[3]+(cool[3]-warm[3])*mix));
        }else{
            float[] c=COLORS[band];
            paint(c[0]*(1f-.26f*softness[j])+.13f*(1f-socket),c[1],c[2]+.08f*t,alpha*c[3]*opacity[j]);
        }
        glVertex2f(line[j].x+normalX[j]*offset,line[j].y+normalY[j]*offset);
    }

    private void drawMotes(float alpha){
        glBegin(GL_TRIANGLES);
        for(int i=0;i<moteCount;i++){
            Mote m=motes[i];
            float t=m.age/m.life;
            float light=alpha*m.brightness*(1f-t*t)*Math.min(1f,.35f+t*12f);
            float size=m.radius*(1f-.45f*t);
            // A soft green fringe and small mint centre stay in world space after the beam fades.
            if(m.tint>=0f){
                float cool=m.tint+(1f-m.tint)*t;
                spark(m.x,m.y,size*2.1f,.07f,.64f-.22f*cool,.33f+.18f*cool,light*.48f);
                spark(m.x,m.y,size,.95f-.56f*cool,.98f,.51f+.39f*cool,light);
            }else{
                spark(m.x,m.y,size*2.1f,.035f,.85f,.24f,light*.42f);
                spark(m.x,m.y,size,.47f,1f,.64f,light);
            }
        }
        glEnd();
    }
    private void paint(float r,float g,float b,float a){
        float[] m=cannon.tint;
        if(m==null)glColor4f(r,g,b,a);
        else glColor4f(m[0]*r+m[1]*g+m[2]*b,m[3]*r+m[4]*g+m[5]*b,m[6]*r+m[7]*g+m[8]*b,a);
    }
    private void spark(float x,float y,float size,float r,float g,float b,float alpha){
        float dx=size,dy=0f;
        for(int i=0;i<4;i++){
            paint(r,g,b,alpha);glVertex2f(x,y);
            paint(r,g,b,0f);glVertex2f(x+dx,y+dy);glVertex2f(x-dy,y+dx);
            float oldX=dx;dx=-dy;dy=oldX;
        }
    }
    private void glow(float x,float y,float radius,float r,float g,float b,float alpha){
        glBegin(GL_TRIANGLE_FAN);paint(r,g,b,alpha);glVertex2f(x,y);paint(r,g,b,0);
        for(int j=0;j<=16;j++){
            double angle=j*Math.PI/8;glVertex2f(x+radius*(float)Math.cos(angle),y+radius*(float)Math.sin(angle));
        }
        glEnd();
    }
}
