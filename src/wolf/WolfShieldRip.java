package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** Deforms only the live shield field. The target's own renderer supplies its face and rim. */
final class WolfShieldRip {
    static final float OVERLOAD_SECONDS=1f;
    private final ShipAPI target;
    private final float radius;
    private final Color inner, rim;
    private final SpriteAPI faceTexture;
    private final SpriteAPI rimTexture;
    private int maskId, maskTick=-1;
    private static final int MASK_SIZE=192;
    private final java.nio.ByteBuffer mask=org.lwjgl.BufferUtils.createByteBuffer(MASK_SIZE*MASK_SIZE);
    private final java.nio.FloatBuffer plane=org.lwjgl.BufferUtils.createFloatBuffer(4);
    private final WolfShieldContest grip;
    private final float[] originalRim=new float[MASK_SIZE],rimFade=new float[MASK_SIZE];
    private final WolfShieldFracture fracture;
    private float age;
    private int waveStage;

    // FilmShield.find() and visual() publish these per-ship entries, including on modules.
    static boolean film(ShipAPI ship) {
        if(ship==null)return false;
        var data=ship.getCustomData();
        return data.containsKey("moci_filmshield.controller.v1") || data.containsKey("moci_filmshield.visual.v1")
                || usesFilmProvider(ship,"filmshield_surface") || usesFilmProvider(ship,"Moci_GNShield")
                || usesFilmProvider(ship,"Moci_GNFieldDefenseSystem");
    }
    private static boolean usesFilmProvider(ShipAPI ship,String id){
        var v=ship.getVariant();
        return v!=null && v.hasHullMod(id) && !v.getSuppressedMods().contains(id);
    }
    static ShieldAPI field(ShipAPI ship){return ship==null || film(ship)?null:ship.getShield();}
    static boolean near(ShipAPI target,Vector2f point,float tolerance) {
        ShieldAPI s=field(target);
        return s!=null && s.isOn() && s.getActiveArc()>.1f && s.isWithinArc(point)
                && Math.abs(Misc.getDistance(s.getLocation(),point)-s.getRadius())<=tolerance;
    }
    static Vector2f firstShield(ShipAPI target,Vector2f from) {
        if(field(target)==null || !target.getShield().isOn())return null;
        Vector2f at=WolfClawSurface.hullOrShield(target,from,target.getLocation());
        return at!=null && near(target,at,1f)?at:null;
    }
    static void gripLight(CombatEngineAPI engine,ShipAPI target,Vector2f hand){
        ShieldAPI shield=target.getShield();
        if(shield==null || shield.isSkipRendering() || !near(target,hand,14f))return;
        Vector2f center=shield.getLocation(),delta=Vector2f.sub(hand,center,null);
        if(delta.lengthSquared()<.01f)return;
        delta.scale(shield.getRadius()/delta.length());delta.translate(center.x,center.y);
        engine.addSmoothParticle(delta,target.getVelocity(),15f,.6f,.13f,shield.getRingColor());
        WolfMeleeContact.hit(engine,target,delta,70f,true,WolfMeleeContact.Kind.CLAW);
        float angle=Misc.getAngleInDegrees(center,delta);
        for(int side=-1;side<=1;side+=2){
            Vector2f to=org.lazywizard.lazylib.MathUtils.getPointOnCircumference(center,shield.getRadius()-2f,angle+side*650f/shield.getRadius());
            if(!shield.isWithinArc(to))continue;
            var arc=engine.spawnEmpArcVisual(hand,target,to,target,1.9f,shield.getRingColor(),Color.WHITE);
            if(arc!=null){arc.setSingleFlickerMode(true);arc.setCoreWidthOverride(.85f);arc.setRenderGlowAtStart(false);}
        }
    }
    static boolean tear(CombatEngineAPI engine,ShipAPI target,Vector2f at,float overload,WolfShieldRip opened) {
        if(!near(target,at,15f))return false;
        ShieldAPI shield=target.getShield();
        if(!shield.isSkipRendering()){
            WolfShieldShatter.spawn(engine,target,at,opened);
            var burst=new EmpArcEntityAPI.EmpArcParams();
            Color fringe=Global.getSettings().getWeaponSpec("ioncannon").getGlowColor();
            burst.glowSizeMult=.12f;
            float angle=Misc.getAngleInDegrees(shield.getLocation(),at);
            for(int side=-1;side<=1;side+=2){
                Vector2f end=org.lazywizard.lazylib.MathUtils.getPointOnCircumference(shield.getLocation(),
                        shield.getRadius(),angle+side*800f/shield.getRadius());
                if(!shield.isWithinArc(end))continue;
                var arc=engine.spawnEmpArcVisual(at,target,end,target,2.4f,fringe,Color.WHITE,burst);
                if(arc!=null){arc.setSingleFlickerMode(true);arc.setRenderGlowAtStart(false);arc.setRenderGlowAtEnd(false);}
            }
            if(Global.getSettings().getModManager().isModEnabled("BoxUtil"))
                WolfImpactResponse.ImpactRing.spawn(at,.44f);
        }
        target.getFluxTracker().beginOverloadWithTotalBaseDuration(overload);
        shield.toggleOff();shield.setActiveArc(0);
        return true;
    }
    WolfShieldRip(WolfShieldContest grip) {
        this.grip=grip;
        this.target=grip.target;
        ShieldAPI s=target.getShield();radius=s.getRadius();
        fracture=new WolfShieldFracture(radius,Misc.random);
        inner=s.getInnerColor();rim=s.getRingColor();
        String size=radius>=128f?"256":radius>=64f?"128":"64";
        faceTexture=texture("graphics/fx/shields"+size+(size.equals("128")?"c":"")+".png");
        // G.render draws its animated rim with this native 8px strip.
        rimTexture=texture("graphics/hud/line8x8.png");
    }
    private static SpriteAPI texture(String path){
        try{Global.getSettings().loadTexture(path);}
        catch(java.io.IOException e){throw new IllegalStateException(path,e);}
        return Global.getSettings().getSprite(path);
    }
    private static float smooth(float x){
        x=Math.max(0f,Math.min(1f,x));return x*x*(3f-2f*x);
    }

    // Grip-local coordinates are radial (x) and tangential (y). Keep the original
    // material axis fixed; moving hands bend just the outer portion of each bank.
    private final Vector2f[] mouths={new Vector2f(),new Vector2f()};
    private boolean contacts;
    private float lowerX,upperX,span,nx,ny;
    boolean hasContacts(){return contacts;}
    private void track(ShieldAPI sh,Vector2f at){
        Vector2f a=grip.palmOr(0,null), b=grip.palmOr(1,null);
        contacts=a!=null && b!=null;
        if(!contacts)return;
        Vector2f center=sh.getLocation();
        nx=at.x-center.x;ny=at.y-center.y;
        float inv=1f/Math.max(.01f,(float)Math.hypot(nx,ny));nx*=inv;ny*=inv;
        float ay=(a.y-center.y)*nx-(a.x-center.x)*ny,by=(b.y-center.y)*nx-(b.x-center.x)*ny;
        Vector2f left=ay<=by?a:b,right=ay<=by?b:a;
        mouths[0].set((left.x-center.x)*nx+(left.y-center.y)*ny,Math.min(ay,by));
        mouths[1].set((right.x-center.x)*nx+(right.y-center.y)*ny,Math.max(ay,by));
        span=2f*Math.max(66f,Math.max(-mouths[0].y,mouths[1].y)+38f);
        lowerX=Math.min(radius-fracture.maxDepth,Math.min(mouths[0].x,mouths[1].x))-5f;
        upperX=Math.max(radius+Math.min(35f,.14f*radius),Math.max(mouths[0].x,mouths[1].x))+8f;
    }
    private float tipX(){
        return Math.min(radius-fracture.depth(),Math.min(mouths[0].x,mouths[1].x)-.6f);
    }
    private float contour(int side,float x,float time){
        float u=1f-(radius-x)/fracture.depth();
        return fracture.lip(side,u,time);
    }
    private float bankY(int side,float x,float time){
        Vector2f m=mouths[side<0?0:1];
        x=Math.min(m.x,x);
        float drag=smooth(1f-(m.x-x)/Math.max(.5f,Math.min(43f,m.x-tipX())));
        return contour(side,x,time)+drag*(m.y-contour(side,m.x,time));
    }
    private float rimX(float y){
        return (float)Math.sqrt(Math.max(1f,radius*radius-y*y));
    }
    private float shoulder(float distance){return smooth(1f-Math.max(0f,distance)/29f);}
    private Vector2f world(ShieldAPI sh,float x,float y,Vector2f dst){
        Vector2f c=sh.getLocation();
        dst.set(c.x+nx*x-ny*y,c.y+ny*x+nx*y);
        return dst;
    }
    float openingWidth(){return contacts?mouths[1].y-mouths[0].y:0f;}
    private float centerY(float x){return (bankY(-1,x,age)+bankY(1,x,age))*.5f;}
    Vector2f gapAim(ShieldAPI sh,Vector2f at){
        track(sh,at);
        if(openingWidth()<3.5f)return null;
        return guide(sh,0f,new Vector2f());
    }
    // A rigid blade needs a fair approach through the open material. Average
    // neighbouring stations in shield space before fitting the last approach.
    Vector2f thrustGuide(float depth,int side,float offset,Vector2f out){
        float w=0f,y=0f;
        for(int i=-4;i<=4;i++){
            float weight=5-Math.abs(i);
            y+=centerY(radius-Math.max(0f,depth+i*4f))*weight;w+=weight;
        }
        y/=w;
        float bias=depth<0f?offset*(1f-depth/40f):offset*(float)Math.exp(-depth/40f);
        return world(target.getShield(),radius-depth,y+side*bias,out);
    }
    boolean leadsToHull(){
        ShieldAPI sh=target.getShield();
        if(openingWidth()<5f || sh==null)return false;
        BoundsAPI bounds=target.getExactBounds();
        if(bounds!=null)bounds.update(target.getLocation(),target.getFacing());
        Vector2f before=guide(sh,0f,new Vector2f()),after=new Vector2f();
        float max=radius-tipX();
        for(float depth=3f;depth<=max;depth+=3f){
            guide(sh,depth,after);
            if(clearance(sh,after)<.55f)return false;
            if(bounds!=null){
                for(BoundsAPI.SegmentAPI seg:bounds.getSegments())
                    if(Misc.intersectSegments(before,after,seg.getP1(),seg.getP2())!=null)return true;
            }else if(Misc.getDistance(after,target.getLocation())<=target.getCollisionRadius())return true;
            if(WolfClawSurface.componentAt(target,after)!=null)return true;
            before.set(after);
        }
        return false;
    }
    // Depth is measured from the original field into the shield plane. Outside
    // the two hands keep the approach lined up with the actual mouth.
    Vector2f guide(ShieldAPI sh,float depth,Vector2f out){
        float x=radius-depth;
        return world(sh,x,centerY(x),out);
    }
    // Signed clearance to BOTH torn banks at this material depth. Outside
    // the active field there is no membrane. Intact material has zero passage.
    float clearance(ShieldAPI sh,Vector2f p){
        float dx=p.x-sh.getLocation().x,dy=p.y-sh.getLocation().y;
        float x=dx*nx+dy*ny,y=dy*nx-dx*ny;
        if(!sh.isWithinArc(p))return Float.POSITIVE_INFINITY;
        if(dx*dx+dy*dy>radius*radius && (!contacts || x>upperX || x<0f || Math.abs(y)>span*.5f))
            return Float.POSITIVE_INFINITY;
        if(!contacts)return Float.NEGATIVE_INFINITY;
        Vector2f m=mouths[y<(mouths[0].y+mouths[1].y)*.5f?0:1];
        float rim=rimX(y)+(m.x-rimX(m.y))*shoulder(Math.abs(y-m.y));
        if(x>Math.max(rim,rimX(y)) && x>0f)return Float.POSITIVE_INFINITY;
        if(x<=tipX())return Float.NEGATIVE_INFINITY;
        return Math.min(y-bankY(-1,x,age),bankY(1,x,age)-y);
    }
    // During take-up the line can run around an intact rim or between the
    // lips. A slack sample may not cut across the adjacent shield face.
    void constrainWire(ShieldAPI sh,Vector2f knot,boolean threaded){
        if(!contacts || !sh.isOn() || !sh.isWithinArc(knot))return;
        float dx=knot.x-sh.getLocation().x,dy=knot.y-sh.getLocation().y;
        float x=dx*nx+dy*ny,y=dy*nx-dx*ny;
        float distance=(float)Math.hypot(dx,dy);
        if(distance>radius+1.2f)return;
        if(threaded && x>tipX() && x>0){
            float left=bankY(-1,x,age),right=bankY(1,x,age);
            world(sh,x,Math.max(left,Math.min(right,y)),knot);
        }else if(distance>.01f){
            float scale=(radius+1.2f)/distance;
            knot.set(sh.getLocation().x+dx*scale,sh.getLocation().y+dy*scale);
        }
    }
    Vector2f edge(ShieldAPI shield,Vector2f at,int side,float u){
        track(shield,at);
        if(!contacts)return new Vector2f(at);
        if(u>=1f){
            Vector2f mouth=mouths[side<0?0:1];
            return world(shield,mouth.x,mouth.y,new Vector2f());
        }
        float x=tipX()+(mouths[side<0?0:1].x-tipX())*u;
        return world(shield,x,bankY(side,x,age),new Vector2f());
    }
    void advance(float dt,ShieldAPI shield,Vector2f at,float progress){
        age+=dt;track(shield,at);
        if(!contacts)return;
        fracture.advance(dt,progress,(mouths[1].y-mouths[0].y)*.5f);
        if(waveStage<2 && progress>=(waveStage==0?.38f:.72f)){
            waveStage++;
            if(Global.getSettings().getModManager().isModEnabled("shaderLib")){
                Vector2f point=edge(shield,at,waveStage==1?-1:1,.63f);
                FieldWave.pull(point,target.getVelocity(),Misc.getAngleInDegrees(at,shield.getLocation()),progress);
            }
        }
    }
    private static final class FieldWave {
        static void pull(Vector2f at,Vector2f velocity,float heading,float load){
            var wave=new org.dark.shaders.distortion.WaveDistortion(at,velocity);
            wave.setSize(10f+13f*load);wave.setIntensity(1.6f+2f*load);
            wave.setArc(heading-68f,heading+68f);wave.setArcAttenuationWidth(24f);
            wave.fadeOutIntensity(.14f);
            org.dark.shaders.distortion.DistortionShader.addDistortion(wave);
        }
    }
    // A single extra fixed-function texture unit attenuates the native face AND rim.
    // White outside the aperture leaves the animated shield unaltered on that fragment.
    private void bindMask(){
        if(maskId==0){
            maskId=glGenTextures();glBindTexture(GL_TEXTURE_2D,maskId);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexImage2D(GL_TEXTURE_2D,0,GL_ALPHA8,MASK_SIZE,MASK_SIZE,0,GL_ALPHA,GL_UNSIGNED_BYTE,(java.nio.ByteBuffer)null);
        }else glBindTexture(GL_TEXTURE_2D,maskId);
        int tick=(int)(age*40f);
        maskTick=tick;mask.clear();
        for(int i=0;i<MASK_SIZE;i++){
            float y=((i+.5f)/MASK_SIZE-.5f)*span;
            Vector2f nearest=y<.5f*(mouths[0].y+mouths[1].y)?mouths[0]:mouths[1];
            originalRim[i]=rimX(y);
            rimFade[i]=shoulder(Math.abs(y-nearest.y))*smooth(Math.abs(nearest.x-rimX(nearest.y))/3f);
        }
        for(int row=0;row<MASK_SIZE;row++){
            float x=lowerX+(row+.5f)/MASK_SIZE*(upperX-lowerX),time=tick/40f;
            float l=bankY(-1,x,time),r=bankY(1,x,time);
            float tip=smooth((x-tipX())/2.8f);
            for(int col=0;col<MASK_SIZE;col++){
                float y=((col+.5f)/MASK_SIZE-.5f)*span;
                float outside=Math.max(l-y,y-r);
                float transmission=1f-tip*(1f-smooth((outside+.60f)/1.55f));
                transmission*=1f-rimFade[col]*smooth((x-originalRim[col]+8f)/5f);
                mask.put((byte)Math.round(255f*transmission));
            }
        }
        mask.flip();
        glTexSubImage2D(GL_TEXTURE_2D,0,0,0,MASK_SIZE,MASK_SIZE,GL_ALPHA,GL_UNSIGNED_BYTE,mask);
    }
    void close(){
        if(maskId!=0){glDeleteTextures(maskId);maskId=0;maskTick=-1;}
    }
    private void eyePlane(int coordinate,float x,float y,float constant){
        plane.clear();plane.put(x).put(y).put(0f).put(constant).flip();
        glTexGeni(coordinate,GL_TEXTURE_GEN_MODE,GL_EYE_LINEAR);
        glTexGen(coordinate,GL_EYE_PLANE,plane);
    }
    private void contactRims(ShieldAPI shield,float heading,float alpha){
        for(int side=-1;side<=1;side+=2){
            Vector2f m=mouths[side<0?0:1];
            float shift=m.x-rimX(m.y);
            float strength=smooth(Math.abs(shift)/3f);
            if(strength<.01f)continue;
            for(int band=0;band<2;band++){
                boolean rimBand=band==1;
                SpriteAPI tex=rimBand?rimTexture:faceTexture;
                Color color=rimBand?rim:inner;
                tex.bindTexture();
                glBegin(GL_QUAD_STRIP);
                for(int i=0;i<=20;i++){
                    float dist=29f*i/20f,y=m.y+side*dist;
                    float falloff=shoulder(dist),x=rimX(y)+shift*falloff;
                    float angle=heading+(float)Math.toDegrees(Math.atan2(y,x));
                    float included=shield.getActiveArc()>=359.9f ||
                            Math.abs(Math.IEEEremainder(angle-shield.getFacing(),360))<=shield.getActiveArc()*.5f?1f:0f;
                    for(int row=0;row<2;row++){
                        float depth=rimBand?row*4.3f:row*(9f+Math.abs(shift)*falloff);
                        float opacity=alpha*falloff*strength*included;
                        if(!rimBand)opacity*=row==1?0f:.62f;
                        glColor4f(color.getRed()/255f,color.getGreen()/255f,color.getBlue()/255f,opacity);
                        if(rimBand)glTexCoord2f(0f,row*tex.getTextureHeight());
                        else glTexCoord2f((.87f-.05f*row)*tex.getTextureWidth(),.45f*tex.getTextureHeight());
                        glVertex2f(x-depth,y);
                    }
                }
                glEnd();
            }
        }
    }
    private void crossSection(ShieldAPI shield,Vector2f grip,float p,float alpha){
        float time=maskTick/40f;
        float heading=(float)Math.toDegrees(Math.atan2(ny,nx));
        for(int side=-1;side<=1;side+=2){
            Vector2f end=org.lazywizard.lazylib.MathUtils.getPointOnCircumference(shield.getLocation(),radius,
                    heading+(float)Math.toDegrees(Math.atan2(mouths[side<0?0:1].y,mouths[side<0?0:1].x)));
            if(!shield.isWithinArc(end))continue;
            for(int band=0;band<3;band++){
                // From intact membrane into the opening: translucent shoulder,
                // rolled-over shield material, then a narrow luminous inner edge.
                boolean crest=band==2;
                SpriteAPI tex=crest?rimTexture:faceTexture;
                tex.bindTexture();
                glBegin(GL_QUAD_STRIP);
                for(int i=0;i<=48;i++){
                    float u=i/48f;
                    float x=tipX()+(mouths[side<0?0:1].x-tipX())*u,y=bankY(side,x,time);
                    float localWidth=.5f*Math.abs(y-bankY(-side,x,time));
                    float envelope=(float)Math.sin(Math.PI*u);
                    float fold=Math.min(localWidth*.40f,11f)*smooth(u/.17f)*smooth((1f-u)/.06f)*(.16f+.84f*envelope);
                    float glint=.5f+.5f*(float)Math.cos(12*u-6*age+side);
                    float visibility=alpha*smooth(u/.12f)*(.25f+.75f*(float)Math.sqrt(envelope<0?0:envelope));
                    for(int row=0;row<2;row++){
                        float offset=band==0?(row==0?1.55f:.10f):band==1?(row==0?.10f:-.66f):(row==0?-.60f:-.78f);
                        float a=band==0?(row==0?0f:.35f):band==1?(row==0?.63f:.30f):(row==0?.58f:.12f);
                        float light=band==0?.10f:band==1?.14f+.24f*(1-row):.48f+.28f*glint;
                        Color tint=crest?rim:inner;
                        glColor4f(light+(1-light)*tint.getRed()/255f,light+(1-light)*tint.getGreen()/255f,
                                light+(1-light)*tint.getBlue()/255f,visibility*a);
                        if(crest)glTexCoord2f(0f,row*tex.getTextureHeight());
                        else glTexCoord2f((.82f+.05f*u)*tex.getTextureWidth(),(.42f+.11f*row)*tex.getTextureHeight());
                        glVertex2f(x+offset*fold*.38f,y+side*offset*fold);
                    }
                }
                glEnd();
            }
        }
    }
    float getRenderRadius(){return radius*1.25f+32f;}
    void openShield(ShieldAPI sh,Vector2f grip,float progress,ViewportAPI view){
        if(!(sh instanceof com.fs.starfarer.combat.systems.G nativeShield))return;
        Vector2f center=sh.getLocation(),origin=target.getLocation();
        track(sh,grip);
        float bearing=(float)Math.toDegrees(Math.atan2(ny,nx)),alpha=view.getAlphaMult()*target.getCombinedAlphaMult();
        if(!contacts){
            glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_TEXTURE_BIT|GL_CURRENT_BIT);glPushMatrix();
            try{glTranslatef(origin.x,origin.y,0f);sh.setSkipRendering(false);nativeShield.render(alpha);}
            finally{sh.setSkipRendering(true);glPopMatrix();glPopAttrib();}
            return;
        }
        int unit=glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_TEXTURE_BIT|GL_CURRENT_BIT|GL_TRANSFORM_BIT);
        org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE1);
        glMatrixMode(GL_TEXTURE);glPushMatrix();glLoadIdentity();glMatrixMode(GL_MODELVIEW);
        try{
            bindMask();glEnable(GL_TEXTURE_2D);glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_MODULATE);
            glPushMatrix();
            glTranslatef(center.x,center.y,0f);glRotatef(bearing,0f,0f,1f);
            eyePlane(GL_S,0f,1f/span,.5f);
            eyePlane(GL_T,1f/(upperX-lowerX),0f,-lowerX/(upperX-lowerX));
            glPopMatrix();
            glEnable(GL_TEXTURE_GEN_S);glEnable(GL_TEXTURE_GEN_T);
            org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
            glPushMatrix();
            try{
                glTranslatef(origin.x,origin.y,0f);sh.setSkipRendering(false);
                nativeShield.render(alpha);
            }finally{sh.setSkipRendering(true);glPopMatrix();}
        }finally{
            org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE1);
            glMatrixMode(GL_TEXTURE);glPopMatrix();glMatrixMode(GL_MODELVIEW);
            glPopAttrib();org.lwjgl.opengl.GL13.glActiveTexture(unit);
        }
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_TEXTURE_BIT|GL_CURRENT_BIT);glPushMatrix();
        try{
            org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0);
            glTranslatef(center.x,center.y,0f);glRotatef(bearing,0f,0f,1f);
            glEnable(GL_TEXTURE_2D);glDisable(GL_CULL_FACE);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE);
            contactRims(sh,bearing,alpha);
            crossSection(sh,grip,progress,alpha);
        }finally{glPopMatrix();glPopAttrib();org.lwjgl.opengl.GL13.glActiveTexture(unit);}
    }
}
