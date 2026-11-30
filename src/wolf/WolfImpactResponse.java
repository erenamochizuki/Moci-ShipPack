package wolf;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import org.lwjgl.util.vector.Vector2f;
import java.util.ArrayList;
import java.awt.Color;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.Misc;
import org.boxutil.config.BoxConfigs;
import org.boxutil.manager.CombatRenderingManager;
import org.boxutil.units.standard.entity.DistortionEntity;

/** One independent pulse per confirmed contact, in world space. */
public final class WolfImpactResponse implements AdvanceableListener {
    static final float ATTACK_DAMAGE_SCALE=.85f;
    static final float MELEE_DAMAGE_MULT=3.80f*ATTACK_DAMAGE_SCALE;
    static final float CANNON_DAMAGE_MULT=1.50f*ATTACK_DAMAGE_SCALE;
    private record Pulse(float x, float y, float degrees, float seconds, boolean travel, boolean shell) {}
    private static final class Contact {
        final Pulse pulse;
        float age;
        Contact(Pulse pulse) { this.pulse = pulse; }
    }
    // Each physics substep contributes momentum. After separation the contribution coasts
    // and damps independently of the target's engines and ordinary combat velocity.
    static final class HammerPressure {
        final ShipAPI ship;
        private final Axis x=new Axis(),y=new Axis(),turn=new Axis();
        private final float transferTime,linearCoast,angularCoast,direct;
        boolean registered;
        HammerPressure(ShipAPI ship){
            this.ship=ship;
            float mass=Math.max(1f,ship.getMass()),weight=mass/(mass+1200f);
            transferTime=.022f+.055f*weight;
            linearCoast=.106f+.054f*weight;
            angularCoast=.170f+.100f*weight;
            direct=.63f-.43f*weight;
        }

        // The local contact takes the first part of the impulse. The remainder
        // reaches the whole hull over time and continues transferring after release.
        private static final class Axis {
            float velocity,stored,pending;
            void advance(float coast,float transfer,float unspent,float arrival,float immediate){
                velocity=velocity*coast+stored*transfer+pending*immediate;
                stored=stored*unspent+pending*arrival;
                pending=0f;
            }
            float remaining(){return Math.abs(velocity)+Math.abs(stored);}
        }
        void impulse(float dx,float dy,float angular){
            if(!registered){
                responseFor(ship).pressures.add(this);
                registered=true;
            }
            x.pending+=dx;y.pending+=dy;turn.pending+=angular;
        }
        void advance(float dt){
            double drain=-Math.expm1(-(double)dt/transferTime);
            double mean=transferTime*drain/dt;
            advanceAxes(dt,linearCoast,drain,mean,x,y);
            advanceAxes(dt,angularCoast,drain,mean,turn,null);
        }

        private void advanceAxes(float dt,float coastTime,double drain,double mean,Axis first,Axis second){
            // Closed-form solution with the contact impulse distributed over this frame.
            double loss=-Math.expm1(-(double)dt/coastTime),ratio=1d-transferTime/coastTime;
            double coastMean=coastTime*loss/dt;
            float coast=(float)(1d-loss),transfer=(float)((drain-loss)/ratio),unspent=(float)(1d-drain);
            float arrival=(float)((1f-direct)*mean);
            float immediate=(float)(direct*coastMean+(1f-direct)*(coastMean-mean)/ratio);
            first.advance(coast,transfer,unspent,arrival,immediate);
            if(second!=null)second.advance(coast,transfer,unspent,arrival,immediate);
        }
    }
    private final ArrayList<HammerPressure> pressures=new ArrayList<>();

    private float lastSpin,lastTotalSpin;
    private final Vector2f shellVelocity=new Vector2f(),lastTotalVelocity=new Vector2f();
    private final ShipAPI target;
    private final ArrayList<Contact> contacts = new ArrayList<>();

    private WolfImpactResponse(ShipAPI target) { this.target = target; }

    static final class MountedArmGuns implements DamageDealtModifier {
        @Override public String modifyDamageDealt(Object source, CombatEntityAPI victim, DamageAPI damage,
                                                   Vector2f point, boolean shieldHit) {
            if (source instanceof DamagingProjectileAPI shell && victim instanceof ShipAPI ship && shell.getWeapon()!=null) {
                String id=shell.getWeapon().getId();
                if ("ASW_G_08_arm_left_gun".equals(id) || "ASW_G_08_arm_right_gun".equals(id))
                {
                    damage.getModifier().modifyMult("moci.wolf.armCannonDamage", CANNON_DAMAGE_MULT);
                    shellHit(ship,point,WolfGrip.rotate(1f,0f,shell.getFacing()),damage.getDamage());
                    return "moci.wolf.armCannonDamage";
                }
            }
            return null;
        }
    }

    /** Melee contact entry for heavy strikes. Supply the hammer head's actual sweep vector. */
    public static void meleeHit(CombatEngineAPI engine, ShipAPI attacker, ShipAPI target,
                                Vector2f point, Vector2f swing, float damage, DamageType type) {
        meleeHit(engine,attacker,target,point,swing,damage,type,false);
    }

    static void meleeHit(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f point,Vector2f swing,
                         float damage,DamageType type,boolean structuralTear){
        meleeHit(engine,attacker,target,point,swing,damage,type,structuralTear,WolfMeleeContact.Kind.CLAW);
    }
    static void meleeHit(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f point,Vector2f swing,
                         float damage,DamageType type,boolean structuralTear,WolfMeleeContact.Kind kind){
        boolean bypass=structuralTear && WolfShieldRip.film(target);
        WolfMeleeContact.hit(engine,target,point,damage,!bypass && shieldContact(target,point),kind);
        damageMelee(engine,attacker,target,point,damage,type,bypass);
        hit(target, point, swing, damage);
    }

    private static void damageMelee(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f point,
                                     float damage,DamageType type,boolean bypassControlArc) {
        float appliedDamage=damage*MELEE_DAMAGE_MULT;
        engine.applyDamage(target,point,appliedDamage,type,0f,bypassControlArc,false,attacker);
        ShieldAPI shield=target.getShield();
        if(bypassControlArc || shield==null || !shield.isOn() || !shield.isWithinArc(point) ||
                Vector2f.sub(point,shield.getLocation(),null).lengthSquared()>shield.getRadius()*shield.getRadius())
            WolfClawSurface.hurt(target,WolfClawSurface.componentAt(target,point),point,appliedDamage);
    }

    static void hammerHit(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f point,
                          Vector2f velocity,float power,boolean grinding,boolean sharpContact) {
        hammerHit(engine,attacker,target,point,velocity,power,grinding,sharpContact,true);
    }
    private static boolean shieldContact(ShipAPI target,Vector2f point){
        ShieldAPI shield=target.getShield();
        return shield!=null && shield.isOn() && shield.isWithinArc(point) &&
                Vector2f.sub(point,shield.getLocation(),null).length()<=shield.getRadius()+.05f;
    }
    static void hammerHit(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f point,
                          Vector2f velocity,float power,boolean grinding,boolean sharpContact,boolean head){
        hammerHit(engine,attacker,target,point,velocity,power,grinding,sharpContact,head,false);
    }
    static void hammerHit(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f point,
                          Vector2f velocity,float power,boolean grinding,boolean sharpContact,boolean head,boolean piercing){
        boolean blocked=shieldContact(target,point);
        WolfMeleeContact.hit(engine,target,point,power,blocked,head?WolfMeleeContact.Kind.HEAD:WolfMeleeContact.Kind.HAFT);
        WeaponAPI part=blocked?null:WolfClawSurface.at(target,point);
        // Use the native armor-effective damage multiplier only on an exposed thrust.
        DamageType type=piercing && !blocked ? DamageType.HIGH_EXPLOSIVE : DamageType.KINETIC;
        damageMelee(engine,attacker,target,point,power,type,false);
        if(!blocked && target.isAlive())WolfArmorWear.hammer(engine,target,part,point,velocity,power);
        float x=velocity.x/velocity.length(),y=velocity.y/velocity.length();
        if(!blocked)hammerBurst(engine,target,point,x,y,power,sharpContact);
        if(sharpContact){
            float load=power/(power+160f);
            float inertia=target.getMass()/(target.getMass()+1200f);
            if(Global.getSoundPlayer()!=null){
                Global.getSoundPlayer().playSound("hit_hull_heavy",.89f-.12f*inertia,.40f+.34f*load,point,target.getVelocity());
            }
        }
        if(sharpContact || !target.isAlive() || target.isStation() || target.isStationModule())return;
        float lever=(point.x-target.getLocation().x)*y-(point.y-target.getLocation().y)*x;
        float radius=Math.max(10f,target.getCollisionRadius());
        float impulse=320f*power/Math.max(1f,target.getMass());
        float travel=40f*(float)Math.tanh(impulse/110f);
        float degrees=52f*(float)Math.tanh(Math.toDegrees(impulse*lever*1.5f/(radius*radius))/52f);
        // The opening blow displaces the hull. Sustained torque is integrated at the moving contact.
        float kick=grinding?.42f:1f;
        travel*=kick;
        if(grinding)degrees*=.24f;
        addPulse(target,new Pulse(x*travel,y*travel,degrees,.48f,false,true));
    }

    private static void hammerBurst(CombatEngineAPI engine,ShipAPI target,Vector2f point,float x,float y,float power,boolean loadedHead){
        if(power<=0f)return;
        float strength=power/(power+160f);
        Vector2f outward=Vector2f.sub(point,target.getLocation(),null);
        if(outward.lengthSquared()>0f)outward.normalise();
        float heading=(float)Math.toDegrees(Math.atan2(outward.y+.55f*y,outward.x+.55f*x));
        int pieces=Math.round((loadedHead?2f:7f)*strength);
        if(pieces>0)
            engine.spawnDebrisSmall(point,target.getVelocity(),pieces,heading,70f,25f,65f,240f);
        var random=Misc.random;
        for(int i=0;i<Math.round((loadedHead?7f:16f)*strength);i++){
            float direction=heading+(random.nextFloat()-.5f)*108f;
            Vector2f drift=WolfGrip.rotate(65f+random.nextFloat()*240f,0f,direction);
            Vector2f.add(drift,target.getVelocity(),drift);
            Color spark=i%3==0?new Color(255,245,203):new Color(255,178,90);
            engine.addSmoothParticle(point,drift,1.6f+random.nextFloat()*2.7f,.95f,.09f+.12f*random.nextFloat(),spark);
        }
        for(int i=0;i<Math.round((loadedHead?2f:5f)*strength);i++){
            Vector2f drift=WolfGrip.rotate(18f+42f*random.nextFloat(),0f,heading+(random.nextFloat()-.5f)*85f);
            Vector2f.add(drift,target.getVelocity(),drift);
            engine.addNebulaSmokeParticle(point,drift,7f+7f*random.nextFloat(),1.9f,.10f,.45f,
                    .24f+.16f*random.nextFloat(),new Color(147,143,140,125));
        }
        if(strength>.18f && Global.getSettings().getModManager().isModEnabled("BoxUtil"))
            ImpactRing.spawn(point,strength);
    }

    static void crushArmor(CombatEngineAPI engine,ShipAPI target,Vector2f point,Vector2f inward,float power,boolean plate){
        float load=power/(power+160f);
        if(Global.getSoundPlayer()!=null)
            Global.getSoundPlayer().playSound("collision_ships",.89f-.16f*load,.52f+.46f*load,point,target.getVelocity());
        // Vent along the face of the plate. Larger chips separate through the slower dust.
        float normal=(float)Math.toDegrees(Math.atan2(-inward.y,-inward.x));
        for(int side=-1;side<=1;side+=2){
            float dir=normal+side*58f;
            // Eject material at the two shoulders of the crushed patch. Keep the
            // middle readable so the player can still see the loaded hammer face.
            float shoulder=(4f+5f*load)*side;
            Vector2f lip=new Vector2f(point).translate(-inward.y*shoulder,inward.x*shoulder);
            engine.spawnDebrisSmall(lip,target.getVelocity(),2,dir,27f,24f,88f,175f);
            if(!plate)engine.spawnDebrisMedium(lip,target.getVelocity(),1,dir,28f,26f,62f,92f);
            Vector2f dust=WolfGrip.rotate(28f,0f,dir);
            Vector2f.add(dust,target.getVelocity(),dust);
            engine.addNebulaSmokeParticle(lip,dust,12f+9f*load,2.5f,.07f,.38f,.33f+.17f*load,
                    new Color(147,145,143,135));
        }
    }

    static void scrapeArmor(CombatEngineAPI engine,ShipAPI ship,Vector2f point,Vector2f normal,float tangent,float load){
        // Material leaves the moving lip on the trailing side of the hammer face.
        float side=Math.signum(tangent);
        Vector2f drift=new Vector2f(-35f*normal.x+side*73f*normal.y,-35f*normal.y-side*73f*normal.x);
        Vector2f grit=WolfGrip.rotate(drift.x,drift.y,(Misc.random.nextFloat()-.5f)*37f);
        Vector2f.add(grit,ship.getVelocity(),grit);
        engine.addSmoothParticle(point,grit,1.8f+2.1f*load,.82f,.12f,new Color(255,194,120));
        drift.scale(.30f);Vector2f.add(drift,ship.getVelocity(),drift);
        engine.addNebulaSmokeParticle(point,drift,4f+6f*load,1.95f,.12f,.52f,.29f,new Color(143,139,132,124));
    }

    static final class ImpactRing {
        static void spawn(Vector2f point,float strength){
            if(!BoxConfigs.isShaderEnable() || !BoxConfigs.isDistortionEnable())return;
            // At peak distortion a normal belly hit spans roughly half the head length at the crest.
            float radius=1.25f*(12f+46f*strength);
            DistortionEntity ring=new DistortionEntity();
            ring.setLocation(new Vector2f(point));
            ring.setGlobalTimer(.035f,0f,.18f);
            ring.setSizeIn(2f,2f);
            ring.setSizeFull(.42f*radius,.42f*radius);
            ring.setSizeOut(radius,radius);
            ring.setInnerIn(.7f,.7f);
            ring.setInnerFull(.78f,.78f);
            ring.setInnerOut(.9f,.9f);
            ring.setRingHardness(.55f);
            ring.setInnerHardness(.6f);
            ring.setPowerIn(0f);
            ring.setPowerFull(.65f*strength);
            ring.setPowerOut(0f);
            CombatRenderingManager.addEntity(ring);
        }
    }

    public static void hit(ShipAPI target, Vector2f point, Vector2f direction, float power) {
        queue(target, point, direction, power, .19f, -1f,0f,false);
    }

    static void shellHit(ShipAPI target, Vector2f point, Vector2f direction, float power) {
        queue(target,point,direction,power,.68f,-1f,0f,true);
    }

    static void cable(ShipAPI target, Vector2f point, Vector2f direction, float power, float seconds, float travel, boolean extracting) {
        queue(target, point, direction, power, seconds, travel,extracting?60f:18f,false);
    }

    private static void queue(ShipAPI target, Vector2f point, Vector2f direction, float power, float seconds, float travel,float cableLimit,boolean shell) {
        float length = direction.length();
        if (length < .0001f || power <= 0 || !target.isAlive() || target.isStation() || target.isStationModule()) return;
        float x = direction.x / length, y = direction.y / length;
        float radius = Math.max(10f, target.getCollisionRadius());
        float lever = (point.x-target.getLocation().x)*y - (point.y-target.getLocation().y)*x;
        float speed = 140f * power / Math.max(1f, target.getMass());
        float degrees = (float)Math.toDegrees(speed * .45f * lever / (radius*radius));
        degrees=18f*(float)Math.tanh(degrees/18f);
        if(cableLimit>0){
            float side=Math.min(1f,Math.abs(lever)/(.42f*radius));
            side=side*side*(3f-2f*side);
            float size=Math.min(1f,72.5f/radius);
            float mass=Math.min(1f,1000f/Math.max(1f,target.getMass()));
            degrees=Math.copySign(cableLimit*side*size*size*size*mass,lever);
        }
        float magnitude = travel >= 0 ? travel : 24f*(float)Math.tanh(speed/24f);
        if(shell){
            float recoil=950f*power/Math.max(1f,target.getMass());
            magnitude=22f*(float)Math.tanh(recoil/60f);
            degrees=30f*(float)Math.tanh(Math.toDegrees(recoil*lever*1.25f/(radius*radius))/30f);
        }
        addPulse(target,new Pulse(x*magnitude, y*magnitude, degrees, seconds, travel>=0,shell));
    }

    private static void addPulse(ShipAPI target,Pulse pulse) {
        responseFor(target).contacts.add(new Contact(pulse));
    }

    private static WolfImpactResponse responseFor(ShipAPI target){
        var listeners = target.getListeners(WolfImpactResponse.class);
        WolfImpactResponse response;
        if (listeners.isEmpty()) {
            response = new WolfImpactResponse(target);
            target.addListener(response);
        } else response = listeners.get(0);
        return response;
    }

    // Integral of a velocity pulse with a soft onset, an early peak and a longer settling tail.
    private static float travel(float u) {
        float rest = 1f-u;
        return 1f-rest*rest*rest*rest*(1f+4f*u);
    }
    private static float cableTravel(float u){
        float rest=1f-u;
        return 1f-rest*rest*rest*rest*rest*(1f+5f*u+15f*u*u);
    }

    // Normalized angular velocity. Tension builds quickly; most rotation follows the release.
    private static float spinRate(float t,float duration,float peakAt) {
        if(t>=duration)return 0;
        float rise=duration*peakAt;
        if(t<rise){
            float u=t/rise;
            return u*u*(3-2*u)/(rise*.5f+(duration-rise)*(13f/35f));
        }
        float u=(t-rise)/(duration-rise);
        float coast=1-u*u*(3-2*u);
        return coast*coast/(rise*.5f+(duration-rise)*(13f/35f));
    }

    // The ship's own damping can already have removed some of our contribution.
    // Subtract only the surviving share; otherwise the settling tail reverses the hull.
    private static float retained(float own,float total,float current){
        if(own*total<=0 || Math.abs(total)<.0001f)return own;
        float lost=Math.max(0f,Math.min(1f,1f-current/total));
        return own-Math.copySign(Math.min(Math.abs(own),Math.abs(total))*lost,own);
    }

    @Override public void advance(float dt) {
        if(dt<=0)return;
        float dx=0,dy=0,spin=0,meleeTurn=0,shellX=0,shellY=0;
        for(var it=contacts.iterator();it.hasNext();){
            Contact c=it.next();
            Pulse p=c.pulse;
            float duration=p.travel?p.seconds*2.8f:p.seconds;
            float before=Math.min(1f,c.age/p.seconds);
            c.age=Math.min(duration,c.age+dt);
            float after=Math.min(1f,c.age/p.seconds);
            float weight=p.travel?cableTravel(after)-cableTravel(before):travel(after)-travel(before);
            if(p.shell || p.travel){
                spin+=p.degrees*spinRate(c.age,duration,p.travel?.16f:.10f);
                if(p.shell){
                    // Front-loaded recoil impulse, with a dissipating wake. Apply the change
                    // to the game's velocity so a moving ship retains its own momentum.
                    float rate=spinRate(c.age,duration,.09f);
                    shellX+=p.x*rate;
                    shellY+=p.y*rate;
                }else{
                    dx+=p.x*weight;
                    dy+=p.y*weight;
                }
            }else{
                meleeTurn+=p.degrees*weight;
                float magnitude=(float)Math.hypot(p.x,p.y);
                if(magnitude>0){
                    Vector2f velocity=target.getVelocity();
                    float drift=Math.max(0,(velocity.x*p.x+velocity.y*p.y)/magnitude);
                    float resistance=1f+drift/16f;
                    velocity.translate(p.x*weight/(resistance*resistance),p.y*weight/(resistance*resistance));
                }
            }
            if(c.age>=duration)it.remove();
        }
        for(var it=pressures.iterator();it.hasNext();){
            HammerPressure pressure=it.next();
            pressure.advance(dt);
            if(pressure.x.remaining()+pressure.y.remaining()+pressure.turn.remaining()<.05f){
                pressure.registered=false;it.remove();
                continue;
            }
            shellX+=pressure.x.velocity;shellY+=pressure.y.velocity;spin+=pressure.turn.velocity;
        }
        target.getLocation().translate(dx,dy);
        if(meleeTurn!=0)target.setFacing(target.getFacing()+meleeTurn);
        float omega=target.getAngularVelocity();
        if(spin!=0 || lastSpin!=0){
            lastTotalSpin=omega+spin-retained(lastSpin,lastTotalSpin,omega);
            target.setAngularVelocity(lastTotalSpin);
        }
        Vector2f velocity=target.getVelocity();
        velocity.translate(shellX-retained(shellVelocity.x,lastTotalVelocity.x,velocity.x),
                shellY-retained(shellVelocity.y,lastTotalVelocity.y,velocity.y));
        lastTotalVelocity.set(velocity);
        shellVelocity.set(shellX,shellY);
        lastSpin=spin;
        if(contacts.isEmpty() && pressures.isEmpty())target.removeListener(this);
    }
}
