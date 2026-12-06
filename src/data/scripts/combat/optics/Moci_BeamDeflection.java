package data.scripts.combat.optics;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.renderers.N;
import java.awt.Color;
import java.util.IdentityHashMap;
import java.util.SplittableRandom;
import java.util.Arrays;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** Flexible and rigid optical scattering from the Wolf trials. A caller supplies each real contact. */
public final class Moci_BeamDeflection extends BaseCombatLayeredRenderingPlugin {
    private static final float MAX_LENGTH=380f;
    private static final float JET_SPEED = 1470f;
    private static final int SECTIONS = 60;
    // Cross-sections from the original continuously swelling two-band fan.
    private static final float[] FAN_SIDE={-1f,-.76f,-.57f,-.37f,-.16f,0f,.22f,.44f,.62f,.82f,1f};
    private static final float[] FAN_NEAR={0f,.08f,.19f,.48f,.84f,1f,.77f,.40f,.17f,.06f,0f};
    private static final float[] FAN_FAR={0f,.17f,.70f,.39f,.18f,.20f,.25f,.48f,.84f,.30f,0f};
    private static final float[] FAN_T={0f,.07f,.16f,.25f,.34f,.43f,.52f,.61f,.69f,.79f,.88f,.95f,1f};
    private static final float[] FAN_LIGHT={1f,1f,.98f,.93f,.86f,.78f,.70f,.61f,.50f,.36f,.21f,.08f,0f};
    private enum Profile {
        FLEXIBLE(1f, 1f, .10f, .13f, .025f),
        RIGID(1.68f, 1.85f, .19f, .24f, .12f);
        final float reach, opening, lengthVariation, widthVariation, steering;
        Profile(float reach, float opening, float lengthVariation, float widthVariation, float steering) {
            this.reach = reach;
            this.opening = opening;
            this.lengthVariation = lengthVariation;
            this.widthVariation = widthVariation;
            this.steering = steering;
        }
    }
    // Signed fraction of the distance from the incident axis to the projected edge.
    private record Stream(float slope, float reach, float spread, float brightness,
                          float coreMix, float rootShare, float route) {}
    // A single hit feeds independent streams. They share the contact and their own emission
    // histories control how far, how wide and in which direction each packet travels.
    private static final Stream[] JET = {
        new Stream(0f,     1.00f, .155f, .24f, .16f, .25f, 0),
        new Stream(0f,     1.00f, .025f, .76f, .76f, .86f, 1),
        new Stream(-.123f,  .95f, .026f, .80f, .64f, .14f,-1),
        new Stream( .077f,  .98f, .024f, .81f, .62f, .16f, 0),
        new Stream( .158f,  .86f, .020f, .66f, .50f, .09f, 1),
        new Stream(-.058f,  .87f, .017f, .56f, .54f, .11f,-1),
        // Lower-contrast filaments fill the interior after the primary streams have separated.
        new Stream(-.092f,  .97f, .036f, .35f, .36f, 0f,-1),
        new Stream( .117f,  .95f, .033f, .36f, .38f, 0f, 1)
    };
    // Extra ray paths between the silhouette and the incident axis on the Xi shield.
    // They split from the same optical contact and carry the parent beam's pulses out of the field.
    private static final Stream[] PLATE_RAYS = {
        new Stream(-.139f, .49f, .006f, .89f, .66f, .50f, -.71f),
        new Stream(-.065f, .43f, .005f, .74f, .72f, .43f, -.34f),
        new Stream( .078f, .46f, .005f, .78f, .70f, .45f,  .37f),
        new Stream( .151f, .51f, .006f, .86f, .64f, .48f,  .74f)
    };
    // Cross sections of the live sprite silhouette, in the local frame of the stream.
    // The biased smoothing keeps the curve outside pixel steps and bridges small gaps at joints.
    private static final class Contour {
        static final int COUNT = 48;
        static final float SPACING = 3f;
        final float[][] edge = new float[2][COUNT], bank = new float[2][COUNT];
        final float[][] crossings = new float[COUNT][16];
        final int[] counts = new int[COUNT];
        final float[] neighborhood = new float[5];

        void trace(BoundsAPI bounds, float hx, float hy, float dx, float dy) {
            Arrays.fill(counts, 0);
            for (float[] e : edge) Arrays.fill(e, 0f);
            for (var segment : bounds.getSegments()) {
                var a = segment.getP1(); var b = segment.getP2();
                float ax = (a.x-hx)*dx + (a.y-hy)*dy, bx = (b.x-hx)*dx + (b.y-hy)*dy;
                float ay = (a.y-hy)*dx - (a.x-hx)*dy, by = (b.y-hy)*dx - (b.x-hx)*dy;
                // Half-open sections avoid counting a polygon vertex twice.
                int first = Math.max(0,(int)Math.ceil((Math.min(ax,bx)-.137f)/SPACING));
                int limit = Math.min(COUNT,(int)Math.ceil((Math.max(ax,bx)-.137f)/SPACING));
                for (int k=first; k<limit; k++) {
                    int count=counts[k]++;
                    if(count==crossings[k].length) crossings[k]=Arrays.copyOf(crossings[k],count*2);
                    crossings[k][count]=mix(ay,by,(k*SPACING+.137f-ax)/(bx-ax));
                }
            }
            float center=0f;
            boolean tracking=false;
            for (int k=0;k<COUNT;k++) {
                float[] c=crossings[k];
                Arrays.sort(c,0,counts[k]);
                float low=0f,high=0f,best=7f;
                for (int j=1;j<counts[k];j+=2) {
                    float distance=Math.max(0f,Math.max(c[j-1]-center,center-c[j]));
                    if(distance<best){best=distance;low=c[j-1];high=c[j];}
                }
                if(best==7f){
                    if(tracking)break;
                    continue;
                }
                tracking=true;
                // Track the contacted limb through its joint; another limb in this section
                // belongs to a different streamline family, even when their projections touch.
                center+=Math.max(-1.5f,Math.min(1.5f,.35f*((low+high)*.5f-center)));
                edge[0][k]=Math.max(0f,-low);
                edge[1][k]=Math.max(0f,high);
            }
            for (int b=0;b<2;b++) {
                // Reject transient, narrow protrusions such as the transverse weapon haft.
                for(int k=0;k<COUNT;k++){
                    for(int j=-2;j<=2;j++)neighborhood[j+2]=edge[b][Math.max(0,Math.min(COUNT-1,k+j))];
                    Arrays.sort(neighborhood);
                    bank[b][k]=neighborhood[2];
                }
                System.arraycopy(bank[b],0,edge[b],0,COUNT);
                // A streamline turns before the shoulder instead of following individual fingers.
                for (int k=COUNT-2;k>=0;k--)
                    edge[b][k]=Math.max(edge[b][k],edge[b][k+1]-SPACING*.84f);
                for (int k=1;k<COUNT;k++)
                    edge[b][k]=Math.max(edge[b][k],edge[b][k-1]*.93f);
                for (int k=0;k<COUNT;k++) {
                    float total=0f;
                    for (int j=-2;j<=2;j++) total+=(3-Math.abs(j))*edge[b][Math.max(0,Math.min(COUNT-1,k+j))];
                    bank[b][k]=total/9f;
                }
            }
        }
        float distance(float x, float side) {
            float[] values = bank[side<0?0:1];
            float pos = x/SPACING;
            int k=(int)pos;
            if (k>=COUNT-1) return values[COUNT-1]*(1f-smooth((pos-COUNT+1f)/24f));
            return mix(values[k],values[k+1],pos-k);
        }
    }
    private record Pulse(double start, double end, float distance, float aperture,
                         float angle, float peak, float rise, float hold) {}
    private static final class StreamHistory {
        // Even the shortest bursts leave over two seconds of history, longer than any flight.
        final Pulse[] pulses = new Pulse[32];
        final SplittableRandom random;
        int newest;
        double until;
        StreamHistory(long seed) {
            random = new SplittableRandom(seed);
            until = -1.8 - random.nextDouble();
            advance(0);
        }
        void advance(double time) {
            while (until <= time) {
                double end = until + .08 + .71 * Math.pow(random.nextDouble(), 1.45);
                Pulse last = pulses[newest];
                float distance = signed(), aperture = signed(), angle = signed();
                if (last != null) {
                    float turn = (float)(end - until) * 3.4f;
                    angle = last.angle + Math.max(-turn, Math.min(turn, angle - last.angle));
                    aperture = last.aperture + Math.max(-turn, Math.min(turn, aperture - last.aperture));
                }
                newest = (newest + 1) & 31;
                pulses[newest] = new Pulse(until, end, distance, aperture, angle,
                    (float)random.nextDouble(.22, 1.45), (float)random.nextDouble(.13,.55),
                    (float)random.nextDouble(.02,.22));
                until = end;
            }
        }
        private float signed() { return (float)random.nextDouble(-1,1); }
    }
    private final ShipAPI ship;
    private static final String RENDERER_KEY = "moci.optics.beamScatter";
    private final IdentityHashMap<Object,Glint> glints=new IdentityHashMap<>();
    private final float[] centerline = new float[SECTIONS + 1];
    private final float[] station = new float[SECTIONS + 1];
    private final float[] normalX = new float[SECTIONS + 1], normalY = new float[SECTIONS + 1];
    private final float[] fanCenter=new float[SECTIONS+1], fanBalance=new float[SECTIONS+1];
    private final float[] fanReach=new float[SECTIONS+1], fanOpening=new float[SECTIONS+1];
    private final float[] halfWidth = new float[SECTIONS + 1];
    private final float[] intensity = new float[SECTIONS + 1];
    private int beamSerial;

    /** Visual remainder of one intercepted shot, from its world-space tail to the moving surface. */
    private static final class BoltContact {
        final DamagingProjectileAPI bolt;
        final Vector2f tail, velocity;
        final N.o trail;
        final boolean compact;
        final float width, coreWidth, brightness, duration;

        BoltContact(DamagingProjectileAPI bolt, Vector2f hit, float dx, float dy) {
            this.bolt=bolt;
            var spec=bolt.getProjectileSpec();
            Vector2f nativeTail=bolt.getTailEnd(), tip=bolt.getLocation();
            compact=nativeTail==null;
            width=Math.max(1f, spec.getWidth());
            coreWidth=spec.getCoreWidthMult();
            brightness=Math.max(0f,Math.min(1f,bolt.getBrightness()));
            // Rewind this frame's overshoot so the last visible length meets the actual intercept.
            float length=compact ? 0f : Math.max(0f,(tip.x-nativeTail.x)*dx+(tip.y-nativeTail.y)*dy);
            Vector2f spawn=bolt.getSpawnLocation();
            if(spawn!=null) length=Math.min(length,Math.max(0f,(hit.x-spawn.x)*dx+(hit.y-spawn.y)*dy));
            tail=new Vector2f(hit.x-dx*length,hit.y-dy*length);
            velocity=new Vector2f(dx,dy);
            duration=Math.max(.085f,Math.min(.18f,length/Math.max(1f,bolt.getMoveSpeed())));
            // Use the projectile's own trail renderer and nose sprite as its light drains into the hit.
            trail=nativeTail!=null && length>1f ? new N.o(spec.getBulletSpriteName()) : null;
        }
    }

    private static final class Glint {
        final Vector2f contact=new Vector2f();
        int side;
        float direction,length,width,power,wanted;
        float sinceRelease, pulseDuration;
        BoltContact boltContact;
        Color core,fringe;
        final StreamHistory[] streams = new StreamHistory[JET.length];
        final double fanPhase;
        Profile profile = Profile.FLEXIBLE;
        final Contour contour = new Contour();
        float frontal;
        boolean xiShield;
        double age;

        Glint(long seed) {
            fanPhase=((int)seed * 2.39996323) % (2.0*Math.PI);
            SplittableRandom source = new SplittableRandom(seed);
            for (int i = 0; i < streams.length; i++) streams[i] = new StreamHistory(source.nextLong());
        }
    }

    private Moci_BeamDeflection(ShipAPI ship){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.ship=ship;
    }
    public static Moci_BeamDeflection forSurface(ShipAPI ship) {
        if (ship.getCustomData().get(RENDERER_KEY) instanceof Moci_BeamDeflection scatter) return scatter;
        Moci_BeamDeflection scatter=new Moci_BeamDeflection(ship);
        Global.getCombatEngine().addLayeredRenderingPlugin(scatter).getLocation().set(ship.getLocation());
        ship.setCustomData(RENDERER_KEY,scatter);
        return scatter;
    }
    @Override public boolean isExpired(){return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);}
    @Override public float getRenderRadius(){return ship.getCollisionRadius()+MAX_LENGTH*2.45f+16f;}

    @Override public void advance(float dt){
        entity.getLocation().set(ship.getLocation());
        if(dt<=0f || Global.getCombatEngine().isPaused())return;
        var it=glints.values().iterator();
        while(it.hasNext()){
            Glint g=it.next();
            g.age += dt;
            if (g.age <= g.pulseDuration) g.wanted=1f;
            for (StreamHistory stream : g.streams) stream.advance(g.age);
            g.sinceRelease = g.wanted > 0f ? 0f : g.sinceRelease + dt;
            float response=g.wanted>g.power?.035f:.095f;
            g.power+=(g.wanted-g.power)*(float)-Math.expm1(-dt/response);
            if(g.wanted==0f && g.sinceRelease > g.length*(1f+g.profile.lengthVariation)/JET_SPEED+.16f)it.remove();
            g.wanted=0f;
        }
    }

    /** Clip a sustained ray at the field boundary and return its instantaneous DPS for flux accounting. */
    public float intercept(BeamAPI beam, float x, float y, float dx, float dy, float incidence,
                           float rigidThreshold, ShipAPI surface) {
        DamageAPI damage = beam.getDamage();
        float dps = damage.getBaseDamage() * damage.getModifier().getModifiedValue() * beam.getBrightness();
        contact(beam, x, y, dx, dy, incidence, dps >= rigidThreshold, surface);
        beam.getTo().set(x, y);
        return dps;
    }

    /** Displace and shorten a ray at a repulsive field, using its original length. */
    public static void pushEndpoint(BeamAPI beam, Vector2f center, Vector2f contact, float distance) {
        float angle = Misc.getAngleInDegrees(center, contact);
        Vector2f normal = Misc.getUnitVectorAtDegreeAngle(angle);
        Vector2f from = beam.getFrom(), to = beam.getTo();
        float length = Misc.getDistance(from, to);
        to.translate(normal.x * distance, normal.y * distance);
        float shortened = Math.max(10f, length - distance);
        if (shortened < length) {
            float ratio = shortened / length;
            to.set(from.x + (to.x - from.x) * ratio, from.y + (to.y - from.y) * ratio);
        }
    }

    public void contact(BeamAPI beam,float hx,float hy,float dx,float dy,float incidence,boolean rigid,ShipAPI surface){
        contact(beam,hx,hy,dx,dy,incidence,rigid?Profile.RIGID:Profile.FLEXIBLE,surface,
                beam.getWidth(),beam.getFringeColor(),beam.getCoreColor(),beam.getBrightness());
    }

    /** One hit sustains the existing rigid streams for a finite time, then follows their normal release. */
    public void contactBolt(DamagingProjectileAPI bolt,Vector2f point,float incidence,float damage) {
        var spec=bolt.getProjectileSpec();
        Vector2f v=bolt.getVelocity();
        double angle=v.lengthSquared()>.001f?Math.atan2(v.y,v.x):Math.toRadians(bolt.getFacing());
        float dx=(float)Math.cos(angle),dy=(float)Math.sin(angle);
        if (!Float.isFinite(incidence)) {
            float nx=point.x-ship.getLocation().x,ny=point.y-ship.getLocation().y;
            incidence=Math.abs(nx*dx+ny*dy)/Math.max(.001f,(float)Math.hypot(nx,ny));
        }
        Color fringe=spec.getFringeColor(),core=spec.getCoreColor();
        Glint g=contact(bolt,point.x,point.y,dx,dy,incidence,Profile.RIGID,ship,spec.getWidth(),
                fringe==null?Color.WHITE:fringe,core==null?Color.WHITE:core,1f);
        if(g.boltContact==null) g.boltContact=new BoltContact(bolt,point,dx,dy);
        g.pulseDuration=.16f+.56f*(float)-Math.expm1(-Math.max(0f,damage)/420f);
    }

    private Glint contact(Object source,float hx,float hy,float dx,float dy,float incidence,Profile profile,
                          ShipAPI surface,float width,Color fringe,Color core,float brightness) {
        float rx=hx-ship.getLocation().x,ry=hy-ship.getLocation().y;
        float sideOffset=dx*ry-dy*rx, radius=ship.getCollisionRadius();
        Glint g=glints.computeIfAbsent(source,k->new Glint((((long)ship.getId().hashCode()) << 32) ^ ++beamSerial));
        g.profile=profile;
        // Pick the exposed side. A central hit follows the incident lateral motion; keep that choice
        // through small aim jitter until the beam clearly crosses to the opposite armor plate.
        float band=Math.max(5f,radius*.16f);
        if(g.side==0){
            double facing=Math.toRadians(ship.getFacing());
            float fx=(float)Math.cos(facing),fy=(float)Math.sin(facing);
            if(fx*dx+fy*dy<0f){fx=-fx;fy=-fy;}
            float turn=Math.abs(sideOffset)>band?sideOffset:fx*dy-fy*dx;
            g.side=turn>0f?1:-1;
        }else if(g.side*sideOffset < -1.55f*band)g.side=-g.side;
        float bend=39f-5f*Math.min(1f,Math.abs(sideOffset)/Math.max(1f,.55f*radius));
        float incoming=(float)Math.toDegrees(Math.atan2(dy,dx));
        // Blend from head-on flow below 22 degrees to single-sided deflection above 42 degrees.
        g.frontal=smooth((incidence-.743145f)/(.927184f-.743145f));
        g.xiShield=surface.getVariant()!=null && surface.getVariant().hasHullMod("Moci_XiShieldIField");
        if (g.xiShield) g.frontal=Math.max(g.frontal,.32f*incidence);
        g.direction=incoming+g.side*bend*(1f-g.frontal)-ship.getFacing();
        g.contact.set(rotate(rx,ry,-ship.getFacing()));
        if(g.frontal>0f && surface.getExactBounds()!=null){
            double axis=Math.toRadians(g.direction+ship.getFacing());
            BoundsAPI bounds=surface.getExactBounds();
            bounds.update(surface.getLocation(),surface.getFacing());
            g.contour.trace(bounds,hx,hy,(float)Math.cos(axis),(float)Math.sin(axis));
        }
        g.width=Math.min(12f,3f+.30f*width);
        g.length=Math.min(MAX_LENGTH,212f+4.2f*width) * g.profile.reach;
        g.fringe=fringe;g.core=core;g.wanted=brightness;
        return g;
    }

    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        if(glints.isEmpty() || ship.isPhased())return;
        var fog=Global.getCombatEngine().getFogOfWar(0);
        if(ship.getOwner()!=0 && fog!=null && !fog.isVisible(ship))return;
        float alpha=ship.getCombinedAlphaMult()*view.getAlphaMult();
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_LIGHTING_BIT);
        glDisable(GL_TEXTURE_2D);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE);glShadeModel(GL_SMOOTH);
        for(Glint g:glints.values()){
            Vector2f hit=rotate(g.contact.x,g.contact.y,ship.getFacing());
            Vector2f.add(hit,ship.getLocation(),hit);
            if(g.boltContact!=null && g.age<g.boltContact.duration) drawBoltContact(g,hit,alpha);
            float power=alpha*g.power;
            glPushMatrix();
            glTranslatef(hit.x,hit.y,0f);glRotatef(ship.getFacing()+g.direction,0f,0f,1f);
            if (g.profile==Profile.FLEXIBLE) drawFlexibleFan(g,power);
            else for (int i = 0; i < JET.length; i++) drawStream(g, JET[i], g.streams[i], power);
            if (g.xiShield) {
                for (int i=0;i<PLATE_RAYS.length;i++) drawStream(g,PLATE_RAYS[i],g.streams[i+1],power);
            }
            glPopMatrix();
        }
        glPopAttrib();
    }

    private static void drawBoltContact(Glint g,Vector2f hit,float alpha) {
        BoltContact c=g.boltContact;
        float t=(float)g.age/c.duration, remaining=1f-smooth(t);
        float light=alpha*c.brightness;
        // A native armor hit can keep rendering its own spent projectile for a few frames.
        if(c.trail!=null && !(c.bolt.didDamage() && Global.getCombatEngine().isEntityInPlay(c.bolt))) {
            Vector2f tail=new Vector2f(mix(hit.x,c.tail.x,remaining),mix(hit.y,c.tail.y,remaining));
            glPushAttrib(GL_TEXTURE_BIT|GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT);
            N.o00000(c.trail,c.velocity,g.fringe,g.core,hit,tail,c.width,c.coreWidth,light*(1f-smooth((t-.24f)/.76f)));
            glPopAttrib();
        }
        // Carry the shot's core into the throat while the original rigid streams open.
        float radius=Math.max(2f,Math.min(9f,.55f*c.width));
        // A compact plasma packet contracts at the root from its own impact diameter.
        if(c.compact) radius=mix(radius,.5f*c.width,remaining);
        radius*=.75f+.25f*remaining;
        glBegin(GL_TRIANGLE_FAN);
        glColor4f(g.core.getRed()/255f,g.core.getGreen()/255f,g.core.getBlue()/255f,light*remaining*g.core.getAlpha()/255f);
        glVertex2f(hit.x,hit.y);
        glColor4f(g.fringe.getRed()/255f,g.fringe.getGreen()/255f,g.fringe.getBlue()/255f,0f);
        for(int i=0;i<=16;i++) {
            double a=i*Math.PI/8;
            glVertex2f(hit.x+radius*(float)Math.cos(a),hit.y+radius*(float)Math.sin(a));
        }
        glEnd();
    }

    private void drawFlexibleFan(Glint g,float power) {
        int stop=0;
        for(int k=0;k<=SECTIONS;k++){
            float u=k/(float)SECTIONS;
            float t=u*(.20f+.80f*u);
            station[k]=t;
            while(stop<FAN_T.length-2 && t>FAN_T[stop+1])stop++;
            intensity[k]=mix(FAN_LIGHT[stop],FAN_LIGHT[stop+1],(t-FAN_T[stop])/(FAN_T[stop+1]-FAN_T[stop]));
            float nearEnvelope=.32f*g.frontal*smooth(t*g.length/42f)*(1f-smooth((t*g.length-70f)/90f));
            float envelope=Math.max(smooth(t),nearEnvelope);
            double time=g.age-.72*t, p=g.fanPhase;
            fanOpening[k]=envelope*(float)(.21*Math.sin(3.5*time+p)+.09*Math.sin(5.9*time-.7*p));
            fanCenter[k]=envelope*(float)(.21*Math.sin(2.8*time+1.3*p)+.10*Math.sin(5.2*time-p));
            fanBalance[k]=envelope*(float)(.66*Math.sin(4.4*time-1.7*p)+.34*Math.sin(2.1*time+.6*p));
            fanReach[k]=1f+.22f*fanOpening[k];
        }
        drawFlexibleBands(g,power,false);
        if(g.frontal>0f) drawFlexibleBands(g,power,true);
    }

    private void drawFlexibleBands(Glint g,float power,boolean skim){
        Color fringe=g.fringe, core=g.core;
        for(int j=0;j<FAN_SIDE.length-1;j++){
            int bank=FAN_SIDE[j]<0f?-1:1;
            glBegin(GL_TRIANGLE_STRIP);
            for(int k=0;k<=SECTIONS;k++){
                float t=station[k], split=Math.min(1f,t/.55f);
                for(int col=j;col<=j+1;col++){
                    float side=FAN_SIDE[col], absolute=Math.abs(side);
                    float x=g.length*t*(1f-.11f*absolute+.06f*side)*(fanReach[k]+.085f*side*fanBalance[k]);
                    float width=g.width*.54f+.20f*x;
                    float y=width*(side*(1f+fanOpening[k])+fanCenter[k]+.13f*side*side*fanBalance[k]);
                    float surface=g.frontal*(1f-smooth((x-50f)/92f));
                    float gain=1f;
                    if(skim){
                        y*=.48f;
                        gain=.15f*surface;
                    }else if(surface>0f){
                        float clearance=g.contour.distance(x,bank);
                        float lift=1f-1f/(1f+x/(3.5f+.11f*clearance));
                        float rim=bank*(clearance+2.2f*smooth(clearance/5f))*lift;
                        y=mix(y,.85f*y+rim,surface);
                        // Fade the inside edges separately so the gap between the two banks stays transparent.
                        gain=mix(1f,smooth(absolute/.32f),surface*smooth(x/8f));
                    }
                    float bright=mix(FAN_NEAR[col],FAN_FAR[col],split)*(1f+.40f*side*fanBalance[k]);
                    bright*=gain;
                    float white=mix(FAN_NEAR[col],.46f*FAN_FAR[col],split);
                    glColor4f(channel(fringe.getRed(),core.getRed(),white),channel(fringe.getGreen(),core.getGreen(),white),
                              channel(fringe.getBlue(),core.getBlue(),white),
                              power*bright*intensity[k]*channel(fringe.getAlpha(),core.getAlpha(),white));
                    glVertex2f(x,y);
                }
            }
            glEnd();
        }
    }

    private void drawStream(Glint g, Stream stream, StreamHistory history, float power) {
        Profile style = g.profile;
        float length = g.length * stream.reach;
        float extent = length * (1f + style.lengthVariation);
        float throat = 10f + g.width;
        int slot = history.newest;
        float pathLength = 0f, lastOffset = 0f;
        for (int i = 0; i <= SECTIONS; i++) {
            float u = i / (float)SECTIONS;
            float x = extent * u * (.12f + .88f*u);
            station[i] = x;
            float skirt = 0f;
            if (g.frontal>0f && stream.route!=0) {
                float distance = g.contour.distance(x,stream.route);
                float depart = 1f - 1f/(1f+x/(3.5f+.11f*distance));
                float clearance = (1.2f+35f*Math.abs(stream.slope)) * smooth(distance/5f);
                skirt = stream.route * (distance+clearance) * depart;
            }
            if(i>0) pathLength+=(float)Math.hypot(x-station[i-1],g.frontal*(skirt-lastOffset));
            lastOffset=skirt;
            // Pulses crawl along the coating, then accelerate into the freely expanding jet.
            float travel = pathLength / JET_SPEED + g.frontal*.14f*pathLength/(pathLength+30f);
            double emission = g.age - travel;
            while (emission < history.pulses[slot].start) slot = (slot - 1) & 31;
            Pulse pulse = history.pulses[slot];
            Pulse previous = history.pulses[(slot - 1) & 31];
            float progress = (float)((emission - pulse.start) / (pulse.end - pulse.start));
            float blend = smooth(progress / pulse.rise);
            // A brief flash can brighten immediately while the stream turns through its full pulse.
            float shape = smooth(progress);
            float end = length * (1f + style.lengthVariation * mix(previous.distance,pulse.distance,shape));
            float opening = style.opening * (1f + style.widthVariation * mix(previous.aperture,pulse.aperture,shape));
            float slope = stream.slope * opening + style.steering * mix(previous.angle,pulse.angle,shape);
            float decay = smooth((progress - pulse.rise - pulse.hold) / (1f - pulse.rise - pulse.hold));
            float packet = pulse.peak * blend * (1f - decay);
            // Open immediately, then resume the outer streams' existing far-field angle.
            float near = throat / (x + throat);
            float spreadDistance = x * (.98f + .85f * near * near);
            float freeJet = .20f+.80f*smooth((x-24f)/74f);
            float nearFlow = skirt + slope*spreadDistance*freeJet;
            centerline[i] = mix(g.side * (.30f * throat * x / (x + throat) + slope * spreadDistance),
                                nearFlow, g.frontal);
            float along = x / end;
            float tail = smooth((along - .18f) / .48f);
            halfWidth[i] = g.width * (.23f + .25f * stream.rootShare)
                         + stream.spread * opening * spreadDistance * (.81f + .30f * packet) * (1f + .24f * tail);
            float head = smooth((float)emission / .037f);
            float cutoff = g.sinceRelease > 0f ? 1f - smooth((g.sinceRelease - travel) / .055f) : 1f;
            float distanceFade = 1f - smooth((along - .25f) / .75f);
            float modulation = smooth(x / (2f * throat));
            float sustain = 1f + modulation * (-.66f + .08f * tail + 1.14f * packet);
            float emerge = stream.rootShare == 0f ? smooth((along - .13f) / .30f)
                                                  : mix(stream.rootShare, 1f, smooth(x / (throat * 2.6f)));
            float surface = g.frontal*(1f-smooth((x-42f)/64f));
            halfWidth[i] *= 1f-surface*.58f;
            if(stream.route==0) emerge=mix(emerge,.26f+.30f*packet,surface);
            else emerge+=.16f*surface*(1f-stream.rootShare)*smooth(x/12f);
            intensity[i] = power * stream.brightness * emerge * head * cutoff * distanceFade * sustain;
        }
        // Orient each strip across its tangent, including along the steep side of a forearm.
        for (int i=0;i<=SECTIONS;i++) {
            int before=Math.max(0,i-1),after=Math.min(SECTIONS,i+1);
            float vx=station[after]-station[before],vy=centerline[after]-centerline[before];
            float norm=(float)Math.hypot(vx,vy);
            normalX[i]=-vy/norm; normalY[i]=vx/norm;
        }
        Color core = g.core, fringe = g.fringe;
        float red = channel(fringe.getRed(), core.getRed(), stream.coreMix);
        float green = channel(fringe.getGreen(), core.getGreen(), stream.coreMix);
        float blue = channel(fringe.getBlue(), core.getBlue(), stream.coreMix);
        float alpha = channel(fringe.getAlpha(), core.getAlpha(), stream.coreMix);
        for (int side = -1; side <= 1; side += 2) {
            glBegin(GL_TRIANGLE_STRIP);
            for (int i = 0; i <= SECTIONS; i++) {
                glColor4f(red, green, blue, alpha * intensity[i]);
                glVertex2f(station[i], centerline[i]);
                glColor4f(red, green, blue, 0f);
                glVertex2f(station[i]+side*halfWidth[i]*normalX[i], centerline[i]+side*halfWidth[i]*normalY[i]);
            }
            glEnd();
        }
    }

    static Vector2f rotate(float x,float y,float degrees){
        double a=Math.toRadians(degrees);
        return new Vector2f((float)(x*Math.cos(a)-y*Math.sin(a)),(float)(x*Math.sin(a)+y*Math.cos(a)));
    }
    private static float smooth(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return x * x * (3f - 2f * x);
    }
    private static float mix(float a, float b, float t) { return a + (b-a)*t; }
    private static float channel(int fringe,int core,float mix){return (fringe+(core-fringe)*mix)/255f;}
}
