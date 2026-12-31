package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.WeaponRangeModifier;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import com.fs.starfarer.api.loading.BeamWeaponSpecAPI;
import com.fs.starfarer.api.util.Misc;
import data.shipsystems.scripts.Moci_NZ666Psycommu;
import org.lazywizard.lazylib.CollisionUtils;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * One native beam weapon with four physical apertures. On the NZ-666 they follow the displayed BODY frame;
 * the Xi and Penelope arsenal hulls give them as fixed points on the hull.
 */
public final class KshatriyaChestCannon implements EveryFrameWeaponEffectPlugin, WeaponRangeModifier, DamageDealtModifier {
    private static final String KEY="moci.nz666.chestMega";
    // WP476's 103-frame opening follows the weapon's charge progress, including rate-of-fire modifiers.
    private record ChargeCue(int frame, String sound, float pitch) {}
    private static final String PULSE_SOUND = "moci_wpn_nz666_chest_pulse";
    private static final ChargeCue[] CHARGE_CUES = {
            new ChargeCue(20, "moci_wpn_nz666_chest_activate", 1f),
            new ChargeCue(40, "moci_wpn_nz666_chest_charge", 1.587401f), // +8 semitones
            new ChargeCue(57, PULSE_SOUND, 1f),
            new ChargeCue(59, PULSE_SOUND, 1.122462f), // +2 semitones
            new ChargeCue(65, PULSE_SOUND, .890899f),  // -2 semitones
            new ChargeCue(70, PULSE_SOUND, 1f)
    };
    private int nextChargeCue;
    private float lastFireAudioTime;
    private static final float[][] PORT_Y={{99.5f,105.5f},{105.3f,107.2f},{104.8f,107.3f},{108.4f,109.6f}};
    private static final float[] PORT_X={154f,154f,186f,186f};
    static final int CHARGED_COUNT=4, PER_PORT=6, SCATTER_COUNT=CHARGED_COUNT*PER_PORT;
    static final float SCATTER_TOTAL_MULT = 2f;
    private static final int WAVES=4, PER_WAVE=SCATTER_COUNT/WAVES;
    private static final float WAVE_INTERVAL=.12f, WAVE_HOLD=.56f, WAVE_FADE=.28f;
    private static final float WAVE_END = WAVE_HOLD + WAVE_FADE;
    // Integral of a full-strength hold followed by a smoothstep fade.
    private static final float WAVE_EXPOSURE = WAVE_HOLD + .5f * WAVE_FADE;
    private static final float SCATTER_TRAVEL = .44f;
    // The native 0.1s damage interval and the weapon clock can be up to two
    // 60 Hz steps apart at the end of a burst.
    private static final float LAST_TICK_WINDOW = .1f + 2f / 60f;
    // The listed range is the scatter range. The held long-range volley reaches LONG_RANGE times as far.
    // HOLD matches the funnel long press.
    private static final float LONG_RANGE=3f, HOLD=.34f;
    // Hulls without the NZ-666 body table give their four apertures as fixed ship-local (forward, left)
    // points, left pair first. Each of their two muzzles carries two apertures.
    private static final float[][] XI_PORTS={{16.5f,19f},{16.5f,16f},{16.5f,-16f},{16.5f,-19f}};
    private static final float[][] PENELOPE_PORTS={{22f,54.5f},{22f,51.5f},{22f,-51.5f},{22f,-54.5f}};
    // Row-major colour matrices. Every row sums to one, so white stays white.
    // The Penelope keeps the violet of its former mega particle beam.
    private static final float[] VIOLET={.35f,.65f,0f, .45f,.39f,.16f, 0f,1f,0f};
    private float[][] fixedPorts;
    // Arm brace in degrees: folded inward while charging, thrown open on release.
    private float foldYaw=52f, openYaw=37f;
    float[] tint;
    // Forward distances at which to compare the actual curved ribbons across both banks.
    private static final float[] COVERAGE_DEPTHS={.22f,.45f,.65f,.78f};
    private final Random random=new Random();
    private boolean patternReady;
    private float rangeMult=1f;
    static final int BEND_STEPS=48;
    static final float ORB_START=.45f, ORB_READY=.69f, OPEN_START=.74f;
    final Ray[] rays=new Ray[SCATTER_COUNT];
    final Vector2f[] ports={new Vector2f(),new Vector2f(),new Vector2f(),new Vector2f()};
    private final List<CombatEntityAPI> obstacles=new ArrayList<>();
    WeaponAPI gun;
    KshatriyaChestEndpoint endpoints;
    private WeaponAPI body;
    private boolean latched, cooling;
    boolean scatter;
    int count;
    float time,charge,dischargeTime,bendLength;
    private float waveSpeed, inverseWaveSpeed;
    private float chargeHold, chargeFade;
    boolean emitted;
    private float relax;
    private float held;
    private boolean tapped;

    static final class Ray {
        final Vector2f[] path=new Vector2f[BEND_STEPS+1];
        final Vector2f[] local=new Vector2f[BEND_STEPS+1];
        final float[] depth=new float[BEND_STEPS+1];
        final float[] lateral=new float[COVERAGE_DEPTHS.length];
        int exit;
        float angle,radius,outgoing,delay;
        float settledUntil, delivered;
        Ray(){for(int i=0;i<path.length;i++){path[i]=new Vector2f();local[i]=new Vector2f();}}
    }

    public static KshatriyaChestCannon current(ShipAPI ship) {
        return (KshatriyaChestCannon)ship.getCustomData().get(KEY);
    }
    public boolean posesArms() { return charge>.001f || relax>.005f; }
    public boolean ownsArms() { return posesArms() && MechActions.allowed(gun.getShip(),MechActions.CHEST); }
    /** 原生武器可能已经开始蓄力，而双臂姿态要到本次武器回调才建立。冷却期的残余 charge 不占用双臂。 */
    static boolean usingArms(ShipAPI ship) {
        KshatriyaChestCannon cannon = current(ship);
        return cannon != null && cannon.fixedPorts != null && (cannon.posesArms()
                || cannon.gun.isFiring() && !cannon.cooling && cannon.gun.getChargeLevel() > 0f);
    }
    // 排幅/过载会先清掉 emitted，结束后原生 charge 仍可能从接近 1 开始倒数。
    // 冷却时武器不在开火，不能再播放一遍蓄力动作或锁住双臂。
    static boolean coolingDown(boolean emitted, boolean bright, boolean firing, float raw) {
        return !bright && raw > .001f && (!firing || emitted && raw < .999f);
    }
    public float braceYaw(boolean left,float previous,float dt) {
        float weight=Math.max(charge,relax);
        float fold=smooth(charge/.53f), open=emitted?1f:smooth((charge-OPEN_START)/(1f-OPEN_START));
        float shake=(float)(1.15*Math.sin(time*53+(left?0:1.7))+.4*Math.sin(time*83));
        float yaw=(-foldYaw*fold*(1f-open)+openYaw*open+shake*weight)*(left?1f:-1f);
        return previous+(yaw-previous)*(float)-Math.expm1(-dt/(charge>0f?.05f:.12f));
    }
    static float smooth(float t) { t=Math.max(0f,Math.min(1f,t));return t*t*(3f-2f*t); }

    @Override public void advance(float dt,CombatEngineAPI engine,WeaponAPI weapon) {
        if (engine == null || weapon.getSlot() == null) return;
        ShipAPI ship=weapon.getShip();
        if(ship == null || !ship.isAlive() || !engine.isEntityInPlay(ship))return;
        if(gun==null){
            // Bind only in the slot a supported hull dedicates to this cannon. Any other mount,
            // including the fake slot of a preview weapon, leaves this instance idle.
            String slot=weapon.getSlot().getId();
            if("CHEST_MEGA".equals(slot)){
                body=ZetaRifleMount.slot(ship,"BODY");
                if(body==null)return;
            } else if("WS0002".equals(slot) && isHull(ship,"Moci_RX_105")){
                fixedPorts=XI_PORTS;
            } else if("WS0005".equals(slot) && isHull(ship,"Moci_RX_104FF")){
                // These muzzles sit on the forearms, so the arms only level out towards the nose.
                fixedPorts=PENELOPE_PORTS;tint=VIOLET;foldYaw=0f;openYaw=0f;
            } else return;
            gun=weapon;
            if (fixedPorts != PENELOPE_PORTS) endpoints = new KshatriyaChestEndpoint(this);
            ZetaRifleMount.detach(gun);
            ship.addListener(this);
            for(int i=0;i<rays.length;i++)rays[i]=new Ray();
            ship.setCustomData(KEY,this);
            engine.addLayeredRenderingPlugin(new KshatriyaChestLight(this)).getLocation().set(ship.getLocation());
        }
        if(engine.isPaused() || dt<=0)return;
        if (endpoints != null && !engine.isInFastTimeAdvance()) endpoints.advance(engine);
        time+=dt;
        boolean managed = MechActions.managed(ship);
        boolean blocked=ship.isPhased() || ship.controlsLocked() || ship.getFluxTracker().isOverloadedOrVenting()
                || gun.isDisabled() || !MechActions.allowed(ship,MechActions.CHEST);
        if(blocked){
            if(!managed)gun.setForceNoFireOneFrame(true);
            if(gun.isFiring())gun.stopFiring();
        }
        float raw=gun.getChargeLevel();
        // 步枪首亮和导弹齐射只能推迟尚未开始的米加炮。原生蓄力一旦开始，双臂归米加炮。
        if (!managed && fixedPorts != null && ship.getShipAI() != null && raw <= 0f
                && (BeamRifleModes.aiBeamActive(ship) || FullSalvoPose.ownsArms(ship))) {
            gun.setForceNoFireOneFrame(true);
        }
        boolean bright=false;
        for(BeamAPI beam:gun.getBeams())if(beam.getBrightness()>.005f){bright=true;break;}
        if (fixedPorts != null) {
            cooling = coolingDown(emitted, bright, gun.isFiring(), raw);
        } else {
            if(emitted && raw<.999f && !bright)cooling=true;
            if(raw<=.001f && !bright)cooling=false;
        }
        if(cooling || blocked || raw<=.001f && !bright){latched=false;emitted=false;}
        charge=blocked || cooling ? 0f : raw;
        if (endpoints != null && !engine.isInFastTimeAdvance()) advanceChargeAudio(raw, blocked);
        gun.setCurrAngle(ship.getFacing());
        if(fixedPorts==null){
            int frame=body.getAnimation().getFrame();
            for(int i=0;i<ports.length;i++)
                ports[i].set(ZetaRifleMount.imageMuzzle(body,body.getSprite(),340,244,PORT_X[i],PORT_Y[frame][i%2]));
        } else {
            double heading=Math.toRadians(ship.getFacing());
            float hc=(float)Math.cos(heading),hs=(float)Math.sin(heading);
            Vector2f at=ship.getLocation();
            for(int i=0;i<ports.length;i++)
                ports[i].set(at.x+hc*fixedPorts[i][0]-hs*fixedPorts[i][1],at.y+hs*fixedPorts[i][0]+hc*fixedPorts[i][1]);
        }
        if(charge<=.001f)patternReady=false;
        if(!latched){
            boolean next=wantsScatter(engine,ship,dt);
            if(count==0 || scatter!=next)configure(next);
            if(scatter && charge>0f && !patternReady){
                rollSpread();
                patternReady=true;
            }
            if (charge >= .999f) {
                latched = true;
                for (int i = 0; i < count; i++) rays[i].settledUntil = rays[i].delivered = 0f;
            }
        }
        if(charge>=.999f)emitted=true;
        dischargeTime=emitted?dischargeTime+dt:0f;
        relax=charge>0f ? charge : Math.max(0f,relax-dt/.48f);
        if(fixedPorts!=null)ChestCannonBrace.advance(ship,this,dt);
        obstacles.clear();
        if(scatter && (charge>0f || gun.isFiring())){
            float diameter=2f*(bendLength+ship.getCollisionRadius());
            var grid=engine.getAllObjectGrid().getCheckIterator(ship.getLocation(),diameter,diameter);
            while(grid.hasNext()){
                Object obj=grid.next();
                if(!(obj instanceof CombatEntityAPI e) || e==ship || e.getCollisionClass()==CollisionClass.NONE)continue;
                if((e instanceof ShipAPI s && !s.isPhased() && s.getParentStation()!=ship) || e instanceof CombatAsteroidAPI
                        || e instanceof MissileAPI m && Moci_NZ666Psycommu.level(ship)>0f
                            && m.getOwner()==1-ship.getOwner() && !m.isFading() && !m.isFizzling() && !m.isFlare())
                    obstacles.add(e);
            }
        }
        for(int i=0;i<count;i++)align(i,ship);
        if (endpoints != null) {
            if (!emitted) lastFireAudioTime = 0f;
            else if (!engine.isInFastTimeAdvance()) advanceFireAudio(ship);
        }
        gun.updateBeamFromPoints();
    }

    private void advanceFireAudio(ShipAPI ship) {
        float lastLaunch = scatter ? (WAVES - 1) * WAVE_INTERVAL : 0f;
        if (lastFireAudioTime > lastLaunch) return;
        var player = Global.getSoundPlayer();
        if (player != null) {
            for (int i = 0; i < count; i++) {
                Ray ray = rays[i];
                float launchTime = scatter ? ray.delay : 0f;
                if (lastFireAudioTime <= launchTime && launchTime < dischargeTime) {
                    player.playSound("moci_wpn_nz666_chest_fire", 1f, 1f, ray.path[0], ship.getVelocity());
                }
            }
        }
        lastFireAudioTime = dischargeTime;
    }

    private void advanceChargeAudio(float raw, boolean blocked) {
        if (raw <= .001f) {
            nextChargeCue = 0;
            return;
        }
        if (blocked || cooling) {
            nextChargeCue = CHARGE_CUES.length;
            return;
        }
        float frame = raw * 103f;
        while (nextChargeCue < CHARGE_CUES.length && CHARGE_CUES[nextChargeCue].frame() <= frame) {
            ChargeCue cue = CHARGE_CUES[nextChargeCue++];
            if (Global.getSoundPlayer() != null) {
                Global.getSoundPlayer().playSound(cue.sound(), cue.pitch(), 1f, gun.getLocation(), gun.getShip().getVelocity());
            }
        }
    }

    // Scatter is the default and the only mode under AI or autofire, so the listed range is its range.
    // Manual fire: keeping the trigger down past HOLD turns this shot into the long-range volley.
    private boolean wantsScatter(CombatEngineAPI engine,ShipAPI ship,float dt){
        CombatUIAPI ui=engine.getCombatUI();
        boolean manual=engine.getPlayerShip()==ship && ui!=null && !ui.isAutopilotOn()
                && ship.getWeaponGroupFor(gun)==ship.getSelectedGroupAPI();
        if(!manual || charge<=.001f){held=0f;tapped=false;return true;}
        if(!tapped && held<HOLD){
            if(Display.isActive() && Mouse.isButtonDown(0))held+=dt;
            else tapped=true;
        }
        return tapped || held<HOLD;
    }
    private static boolean isHull(ShipAPI ship,String id){
        ShipHullSpecAPI spec=ship.getHullSpec();
        return id.equals(spec.getHullId()) || id.equals(spec.getBaseHullId()) || id.equals(spec.getDParentHullId());
    }

    // RC8 divides the listed DPS over all barrels. Full-charge-only rays still deal
    // brightness squared during native ramp-down, whose integral is one third of its time.
    static float scatterDps(float dps, float duration, float rampDown) {
        return dps * SCATTER_TOTAL_MULT * (duration + rampDown * (1f / 3f)) * (1f / WAVE_EXPOSURE);
    }

    private void configure(boolean refracted){
        // Read the full effective range before applying our own multiplier, including hull bonuses.
        rangeMult=1f;
        float fullRange=gun.getRange();
        scatter=refracted;
        patternReady=false;
        rangeMult=scatter?1f:LONG_RANGE;
        count=scatter?SCATTER_COUNT:CHARGED_COUNT;
        BeamWeaponSpecAPI spec=(BeamWeaponSpecAPI)gun.getSpec();
        BeamWeaponSpecAPI original=(BeamWeaponSpecAPI)gun.getOriginalSpec();
        chargeHold = original.getBurstDuration();
        chargeFade = original.getChargedownTime();
        float dps = original.getDamagePerSecond();
        spec.setDamagePerSecond(scatter ? scatterDps(dps, chargeHold, chargeFade) : dps);
        float range=Math.max(1f,fullRange*rangeMult);
        bendLength=scatter?.96f*range:0f;
        waveSpeed = range * (scatter ? 1f / SCATTER_TRAVEL : 1f / .41f);
        inverseWaveSpeed = 1f / waveSpeed;
        spec.setBeamSpeed(waveSpeed);
        // Keep native probes alive through the last wave's fade, including its final damage ticks.
        spec.setBurstDuration(scatter?(WAVES-1)*WAVE_INTERVAL+WAVE_END:original.getBurstDuration());
        spec.setGlowColor(scatter?new java.awt.Color(0,0,0,0):original.getGlowColor());
        spec.setHitGlowRadius(scatter || endpoints!=null ? 0f : original.getHitGlowRadius());
        resize(spec.getTurretFireOffsets(),spec.getTurretAngleOffsets());
        resize(spec.getHardpointFireOffsets(),spec.getHardpointAngleOffsets());
        if(!spec.getHiddenFireOffsets().isEmpty())resize(spec.getHiddenFireOffsets(),spec.getHiddenAngleOffsets());
    }
    @Override public float getWeaponRangeMultMod(ShipAPI ship,WeaponAPI w){return w==gun?rangeMult:1f;}
    @Override public float getWeaponRangeFlatMod(ShipAPI ship,WeaponAPI w){return 0f;}
    @Override public float getWeaponRangePercentMod(ShipAPI ship,WeaponAPI w){return 0f;}

    private void rollSpread(){
        Ray[] placed=new Ray[SCATTER_COUNT];
        int[] usedLanes=new int[PER_WAVE];
        int[] bandShift={random.nextInt(3),random.nextInt(3)};
        Ray trial=new Ray();
        double facing=Math.toRadians(gun.getCurrAngle());
        float c=(float)Math.cos(facing),s=(float)Math.sin(facing);
        for(int wave=0;wave<WAVES;wave++){
            int widthShift=random.nextInt(3);
            for(int slot=0;slot<PER_WAVE;slot++){
                int side=(slot+wave)%2, bankSlot=slot/2, band=(bankSlot+bandShift[side])%3;
                int group=side*3+band;
                int index=side*SCATTER_COUNT/2+bankSlot*WAVES+(wave+2*side)%WAVES;
                Vector2f port=ports[index/PER_PORT];
                float dx=port.x-ports[0].x,dy=port.y-ports[0].y;
                float radius=switch((bankSlot+side+widthShift)%3){case 0->2f;case 1->3.8f;default->6.6f;};
                radius*=.88f+.24f*random.nextFloat();
                int available=wave==0?1<<random.nextInt(WAVES):~usedLanes[group];
                int bestLane=-1;
                float bestScore=-1f;
                // Try different bends even on the final remaining launch lane.
                for(int lane=0;lane<WAVES;lane++){
                    if((available & (1<<lane))==0)continue;
                    for(int variant=0;variant<(wave==0?1:3);variant++){
                        float position=(band*WAVES+lane+.1f+.8f*random.nextFloat())/(SCATTER_COUNT/2);
                        trial.radius=radius;
                        rollBend(trial,side,position);
                        sampleCoverage(trial,c*dx+s*dy,c*dy-s*dx);
                        float score=wave==0?0f:clearance(trial,placed,wave,slot);
                        if(score>bestScore){
                            bestScore=score;bestLane=lane;
                            Ray previous=rays[index];rays[index]=trial;trial=previous;
                        }
                    }
                }
                usedLanes[group]|=1<<bestLane;
                rays[index].delay=wave*WAVE_INTERVAL;
                placed[wave*PER_WAVE+slot]=rays[index];
            }
        }
    }
    private void rollBend(Ray ray,int side,float lane){
        float sign=side==0?1f:-1f;
        float angleScale=1f-.18f*smooth((lane-.49f)/.51f);
        float launch=sign*angleScale*(2f+65f*lane);
        ray.outgoing=-sign*angleScale*(3.5f+lane*(15f+21f*random.nextFloat()));
        shapeBend(ray,launch,lane);
    }
    private void sampleCoverage(Ray ray,float forward,float lateral){
        int j=1;
        for(int k=0;k<COVERAGE_DEPTHS.length;k++){
            float x=bendLength*COVERAGE_DEPTHS[k]-forward;
            while(j<BEND_STEPS && ray.local[j].x<x)j++;
            Vector2f a=ray.local[j-1],b=ray.local[j];
            float t=(x-a.x)/(b.x-a.x);
            ray.lateral[k]=lateral+a.y+(b.y-a.y)*t;
        }
    }
    private static float clearance(Ray trial,Ray[] placed,int wave,int slot){
        float score=0f;
        for(int k=0;k<COVERAGE_DEPTHS.length;k++){
            float all=Float.MAX_VALUE,previous=Float.MAX_VALUE;
            for(int j=0;j<wave*PER_WAVE+slot;j++){
                Ray other=placed[j];
                float gap=Math.max(0f,Math.abs(trial.lateral[k]-other.lateral[k])-trial.radius-other.radius);
                all=Math.min(all,gap);
                if(j/PER_WAVE==wave-1)previous=Math.min(previous,gap);
            }
            score+=(all+.45f*previous)/COVERAGE_DEPTHS[k];
        }
        return score;
    }
    private void shapeBend(Ray ray,float launch,float lane){
        float bias=(random.nextFloat()-.5f)*.70f;
        float central=1f-smooth(lane/.49f);
        for(int j=1;j<=BEND_STEPS;j++){
            float u=(j-.5f)/BEND_STEPS;
            float late=smooth(u+bias*u*(1f-u));
            float early=1f-(float)Math.pow(1f-u,12);
            float turn=late+central*.94f*(early-late);
            // Inner arcs cross the centre line at different distances, then ease towards the nose direction.
            float inward=central*early*(float)Math.pow(1f-u,5)*Math.copySign(15f,launch);
            double a=Math.toRadians(launch+(ray.outgoing-launch)*turn-inward);
            Vector2f prev=ray.local[j-1];
            ray.local[j].set(prev.x+bendLength/BEND_STEPS*(float)Math.cos(a),
                    prev.y+bendLength/BEND_STEPS*(float)Math.sin(a));
            ray.depth[j]=(1f-turn)*bias;
        }
        ray.depth[0]=ray.depth[1];
    }
    private void resize(List<Vector2f> offsets,List<Float> angles) {
        while(offsets.size()<count)offsets.add(new Vector2f());
        while(angles.size()<count)angles.add(0f);
        while(offsets.size()>count)offsets.remove(offsets.size()-1);
        while(angles.size()>count)angles.remove(angles.size()-1);
    }

    private void align(int i,ShipAPI ship){
        Ray ray=rays[i];
        ray.path[0].set(ports[scatter?i/PER_PORT:i]);
        float relative=scatter?ray.outgoing:0f;
        ray.exit=0;
        ray.angle=ship.getFacing()+relative;
        double facing=Math.toRadians(gun.getCurrAngle());
        float c=(float)Math.cos(facing),s=(float)Math.sin(facing);
        if(scatter && patternReady){
            Vector2f port=ray.path[0];
            for(int j=1;j<=BEND_STEPS;j++){
                Vector2f local=ray.local[j];
                Vector2f prev=ray.path[j-1],next=ray.path[j];
                next.set(port.x+c*local.x-s*local.y,port.y+s*local.x+c*local.y);
                if(!obstacles.isEmpty() && blocksBend(prev,next)){
                    ray.angle=(float)Math.toDegrees(Math.atan2(next.y-prev.y,next.x-prev.x));
                    break;
                }
                ray.exit=j;
            }
        }
        float angle=(float)Math.IEEEremainder(ray.angle-gun.getCurrAngle(),360);
        Vector2f origin=ray.path[ray.exit];
        float dx=origin.x-gun.getLocation().x,dy=origin.y-gun.getLocation().y;
        float x=c*dx+s*dy,y=c*dy-s*dx;
        var spec=gun.getSpec();
        write(spec.getTurretFireOffsets(),spec.getTurretAngleOffsets(),i,x,y,angle);
        write(spec.getHardpointFireOffsets(),spec.getHardpointAngleOffsets(),i,x,y,angle);
        if(!spec.getHiddenFireOffsets().isEmpty())write(spec.getHiddenFireOffsets(),spec.getHiddenAngleOffsets(),i,x,y,angle);
    }
    private static void write(List<Vector2f> offsets,List<Float> angles,int i,float x,float y,float angle){
        offsets.get(i).set(x,y);
        if(angles.get(i)!=angle)angles.set(i,angle);
    }
    private boolean blocksBend(Vector2f from,Vector2f to){
        for(CombatEntityAPI e:obstacles){
            ShieldAPI sh=e.getShield();
            if(sh!=null && sh.isOn()){
                Vector2f p=Misc.intersectSegmentAndCircle(from,to,sh.getLocation(),sh.getRadius());
                if(p!=null && sh.isWithinArc(p))return true;
            }
            if(e instanceof MissileAPI && Misc.intersectSegmentAndCircle(from,to,e.getLocation(),e.getCollisionRadius())!=null)
                return true;
            if(CollisionUtils.getCollides(from,to,e.getLocation(),e.getCollisionRadius())
                    && CollisionUtils.getCollisionPoint(from,to,e)!=null)return true;
        }
        return false;
    }

    float waveReach(Ray ray){
        float age=dischargeTime-ray.delay;
        return !emitted || age<=0f || age>=WAVE_END?0f:Math.min(gun.getRange(),age*waveSpeed);
    }
    float waveLight(Ray ray){
        float age=dischargeTime-ray.delay;
        return !emitted || age<=0f?0f:1f-smooth((age-WAVE_HOLD)/WAVE_FADE);
    }
    float curvedDistance(Ray ray){return ray.exit*bendLength/BEND_STEPS;}

    // The native beam list is in offset order. A zero-length probe has no heading
    // and can share its origin with up to five other waves from this same port.
    int rayIndex(BeamAPI beam, boolean[] used) {
        int index = gun.getBeams().indexOf(beam);
        if (index >= 0 && index < count && (used == null || !used[index])) return index;
        Vector2f p=beam.getFrom(),q=beam.getTo();
        float vx=q.x-p.x,vy=q.y-p.y;
        boolean oriented=vx*vx+vy*vy>.0001f;
        float heading=(float)Math.toDegrees(Math.atan2(vy,vx));
        int choice=-1;float best=Float.POSITIVE_INFINITY;
        for(int i=0;i<count;i++){
            if(used!=null && used[i])continue;
            Ray ray=rays[i];Vector2f start=ray.path[ray.exit];
            float dx=start.x-p.x,dy=start.y-p.y;
            float delta=oriented?(float)Math.IEEEremainder(ray.angle-heading,360):0f;
            float score=dx*dx+dy*dy+.05f*delta*delta;
            if(score<best){best=score;choice=i;}
        }
        return choice;
    }

    // Accumulated light up to t, in equivalent seconds at full intensity.
    static float exposure(float t, boolean scatter, float hold, float fade) {
        if (!scatter) {
            if (t <= hold) return Math.max(0f, t);
            if (t >= hold + fade) return hold + fade * (1f / 3f);
            float left = (hold + fade - t) / fade;
            return hold + fade * (1f - left*left*left) * (1f / 3f);
        }
        if (t <= WAVE_HOLD) return Math.max(0f, t);
        if (t >= WAVE_END) return WAVE_EXPOSURE;
        float u = (t - WAVE_HOLD) * (1f / WAVE_FADE);
        return WAVE_HOLD + WAVE_FADE * (u - u*u*u*(1f - .5f*u));
    }

    // Integrate each native tick instead of sampling instantaneous brightness.
    // Flight time shortens the available interval. A ray that stays in contact for
    // that entire interval gets one share. Misses never feed later rays or targets.
    static float tickScale(Ray ray, boolean scatter, float hold, float fade, float age,
                           float arrival, float duration, float brightness) {
        float end = scatter ? WAVE_END : hold + fade;
        if (age < arrival || age >= end || duration <= 0f || brightness <= 0f) return 0f;
        float total = scatter ? WAVE_EXPOSURE : hold + fade * (1f / 3f);
        if (arrival >= total) return 0f;
        float from = Math.max(arrival, Math.max(ray.settledUntil, age - duration));
        // The native probe disappears after the fade. Include its sub-tick tail
        // in the last sample, without re-paying it if a shorter tick follows.
        float until = age + LAST_TICK_WINDOW >= end ? end : age;
        if (until <= from) return 0f;
        float seconds = exposure(until, scatter, hold, fade) - exposure(from, scatter, hold, fade);
        float share = Math.min(seconds / (total - arrival), 1f - ray.delivered);
        ray.settledUntil = until;
        ray.delivered += share;
        return share * total / (duration * brightness);
    }

    @Override public String modifyDamageDealt(Object source,CombatEntityAPI target,DamageAPI damage,Vector2f point,boolean shieldHit){
        if (!(source instanceof BeamAPI beam) || beam.getWeapon() != gun) return null;
        damage.getModifier().unmodify(KEY);
        Ray ray = rays[rayIndex(beam, null)];
        float distance = Misc.getDistance(beam.getFrom(), point) + (scatter ? curvedDistance(ray) : 0f);
        boolean reached = emitted && (!scatter || waveReach(ray) + .01f >= distance);
        if (endpoints != null && reached && (!scatter || waveLight(ray) > .08f))
            endpoints.rememberContact(beam, target, point);
        float age = dischargeTime - (scatter ? ray.delay : 0f);
        float scale = reached ? tickScale(ray, scatter, chargeHold, chargeFade, age,
                distance * inverseWaveSpeed, damage.getDpsDuration(), damage.getMultiplier()) : 0f;
        damage.getModifier().modifyMult(KEY, scale);
        return KEY;
    }

    /** Native ray probes can extend past their contact. Use the first struck surface for the light. */
    static Vector2f visibleEnd(BeamAPI beam) {
        Vector2f from=beam.getFrom(),to=beam.getTo();
        CombatEntityAPI target=beam.getDamageTarget();
        if(target==null)return to;
        Vector2f hull=CollisionUtils.getCollisionPoint(from,to,target);
        ShieldAPI shield=target.getShield();
        if(shield!=null && shield.isOn()){
            Vector2f p=Misc.intersectSegmentAndCircle(from,to,shield.getLocation(),shield.getRadius());
            if(p!=null && shield.isWithinArc(p) && (hull==null || Misc.getDistance(from,p)<Misc.getDistance(from,hull)))return p;
        }
        return hull==null?to:hull;
    }

    // Let native beam ticks carry source, armor/shield resolution and other ships' beam defenses.
    public static final class RayEffect implements BeamEffectPlugin {
        @Override public void advance(float dt,CombatEngineAPI engine,BeamAPI beam){
            KshatriyaChestCannon cannon=current(beam.getSource());
            if(cannon==null)return;
            // Native multi-barrel beams divide the mounted DPS equally among the active offsets.
            if(!cannon.scatter){beam.setWidth(16f);return;}
            Ray ray=cannon.rays[cannon.rayIndex(beam,null)];
            float allowed=Math.max(0f,cannon.waveReach(ray)-cannon.curvedDistance(ray));
            Vector2f p=beam.getFrom(),end=beam.getTo();
            float dx=end.x-p.x,dy=end.y-p.y,length=(float)Math.hypot(dx,dy);
            if(length>allowed)end.set(p.x+dx*allowed/length,p.y+dy*allowed/length);
            beam.setWidth(allowed>0f?5f*cannon.waveLight(ray):0f);
        }
    }
}
