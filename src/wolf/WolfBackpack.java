package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.EngineSlotAPI;
import org.lwjgl.util.vector.Vector2f;

/** Drives both engine slots and their exhaust on the animated backpack. */
public final class WolfBackpack extends BaseHullMod {
    static final String BOOST="moci.wolf.shiftThrust";
    private static final String KEY="moci.wolf.backpack";

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        stats.getEngineDamageTakenMult().modifyMult(id, 0f);
        stats.getZeroFluxSpeedBoost().modifyMult(id, 0f);
        stats.getEngineMalfunctionChance().modifyMult(id, 0f);
    }

    private static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    private static final class Jet {
        final ShipEngineControllerAPI.ShipEngineAPI engine;
        final WolfNozzle slot;
        final Vector2f local;
        float level=.23f;
        Jet(ShipEngineControllerAPI.ShipEngineAPI engine) {
            this.engine=engine;
            EngineSlotAPI mount=engine.getEngineSlot();
            local=mount.computePosition(new Vector2f(),0);
            // Each nozzle has a visual mount of its own. The hull spec may be shared by two wolves.
            slot=new WolfNozzle(local,mount.getAngle());
        }
    }

    private static final class Drive {
        final Jet[] jets;
        final WolfExhaust exhaust;
        final com.fs.starfarer.api.combat.CombatEntityAPI emitter;
        final Vector2f lastPos,lastVelocity;
        float lastHeading, packAngle, steer, boost, power=.24f;
        Drive(ShipAPI ship) {
            var entries=ship.getEngineController().getShipEngines();
            // Hull coordinates use +Y to port. Resolve sides by their mounts.
            boolean firstIsPort=entries.get(0).getEngineSlot().computePosition(new Vector2f(),0).y
                    >entries.get(1).getEngineSlot().computePosition(new Vector2f(),0).y;
            jets=new Jet[]{new Jet(entries.get(firstIsPort?0:1)),new Jet(entries.get(firstIsPort?1:0))};
            exhaust=new WolfExhaust(ship,jets[0].slot,jets[1].slot);
            emitter=Global.getCombatEngine().addLayeredRenderingPlugin(exhaust);
            emitter.getLocation().set(ship.getLocation());
            lastPos=new Vector2f(ship.getLocation());
            lastVelocity=new Vector2f(ship.getVelocity());
            lastHeading=ship.getFacing();
        }
    }

    private static Drive drive(ShipAPI ship) {
        Drive d=(Drive)ship.getCustomData().get(KEY);
        if(d==null && ship.getEngineController().getShipEngines().size()==2){
            d=new Drive(ship);
            ship.setCustomData(KEY,d);
        }
        return d;
    }

    static void finishPose(ShipAPI ship) {
        pose(ship,0,-23.5f,0,0);
        Drive d=(Drive)ship.getCustomData().get(KEY);
        if(d!=null)d.exhaust.setPoseDrawsRoots(false);
    }

    static void renderOverStowedWeapon(ShipAPI ship) {
        Drive d=(Drive)ship.getCustomData().get(KEY);
        if(d!=null)d.exhaust.renderOverStowedWeapon();
    }

    static void pose(ShipAPI ship,float x,float y,float angle,float bodyOffset) {
        Drive drive=(Drive)ship.getCustomData().get(KEY);
        if(drive==null)return;
        drive.exhaust.setPoseDrawsRoots(true);
        drive.packAngle=angle+bodyOffset;
        Vector2f center=WolfGrip.rotate(x,y,bodyOffset-90);
        // 新背包贴图共用双喷口，中心相对背包为 (±11, -7)。
        for(int i=0;i<2;i++){
            Vector2f offset=WolfGrip.rotate(i==0?-11f:11f,-7f,drive.packAngle-90);
            drive.jets[i].local.set(center.x+offset.x,center.y+offset.y);
            drive.jets[i].slot.setAngle(180+drive.packAngle+drive.steer);
        }
    }

    @Override public void advanceInCombat(ShipAPI ship,float dt) {
        if(dt<=0 || !ship.isAlive())return;
        WolfLimitEyes.attach(ship);
        if(!ship.hasListenerOfClass(WolfImpactResponse.MountedArmGuns.class))
            ship.addListener(new WolfImpactResponse.MountedArmGuns());
        Drive d=drive(ship);
        if(d==null)return;
        var controls=ship.getEngineController();
        float heading=ship.getFacing()+d.packAngle;
        double a=Math.toRadians(heading);
        float c=(float)Math.cos(a),s=(float)Math.sin(a);
        Vector2f pos=ship.getLocation(),vel=ship.getVelocity();
        float dx=(pos.x-d.lastPos.x)/dt,dy=(pos.y-d.lastPos.y)/dt;
        float speed=(float)Math.hypot(dx,dy);
        float ax=(vel.x-d.lastVelocity.x)/dt,ay=(vel.y-d.lastVelocity.y)/dt;
        float lateral=clamp((-ax*s+ay*c)/Math.max(1,ship.getAcceleration()),-1,1);
        float yaw=clamp(((heading-d.lastHeading+900)%360-180)/(dt*Math.max(1,ship.getMaxTurnRate())),-1,1);
        float command=(controls.isTurningLeft()?1:0)-(controls.isTurningRight()?1:0);
        float strafe=(controls.isStrafingLeft()?1:0)-(controls.isStrafingRight()?1:0);
        float side=clamp(.65f*lateral+.65f*strafe,-1,1);
        // The old plume remains in space; only the current nozzle flame should change sides.
        // Use the observed rotation during countersteering. Blend in translation near zero yaw.
        float turning=clamp(Math.abs(yaw)/.065f,0,1);
        float differential=clamp(yaw*2.6f,-1,1);
        float maneuver=.28f*command+.6f*side;
        if(Math.abs(yaw)<.001f) differential=clamp(maneuver,-1,1);
        else differential+=Math.copySign((1-turning)*Math.max(0,Math.signum(yaw)*maneuver),yaw);
        differential=clamp(differential,-1,1);
        float throttle=clamp((ax*c+ay*s)/Math.max(1,ship.getAcceleration()),0,1);
        // A pose-driven lunge displaces the hull directly. Include its measured forward speed.
        float lunge=clamp(((dx-vel.x)*c+(dy-vel.y)*s)/Math.max(1,ship.getMaxSpeed()),0,1);
        float base=.24f+.66f*Math.max(controls.isAccelerating()?1f:throttle,lunge);
        base=Math.max(base,.24f+.39f*Math.max(Math.abs(side),Math.abs(differential)));
        boolean cableBurn=Boolean.TRUE.equals(ship.getCustomData().get(WolfCableRush.BOOST));
        var drive=(WolfHammerDrive)ship.getCustomData().get(WolfHammerDrive.KEY);
        boolean approachBurn=Boolean.TRUE.equals(ship.getCustomData().get(WolfLimitApproach.BURN))
                || drive!=null && drive.releaseAssist();
        float demand=approachBurn?2.75f:cableBurn?2.35f:Boolean.TRUE.equals(ship.getCustomData().get(BOOST))?1f:0f;
        d.boost+=(demand-d.boost)*(1f-(float)Math.exp(-dt/(demand>d.boost?.027f:.10f)));
        base=Math.max(base,d.boost);
        float blend=1f-(float)Math.exp(-dt/.075f);
        d.steer+=(13f*side-d.steer)*blend;
        d.power+=(base-d.power)*blend;
        d.emitter.getLocation().set(pos);
        float motion=clamp(Math.max((speed-4f)/68f,Math.abs(yaw)*.88f),0,1);
        for(int i=0;i<2;i++) {
            Jet jet=d.jets[i];
            jet.level=clamp(d.power+(i==0?-1f:1f)*.49f*differential,.12f,1f);
            if(jet.engine.isDisabled() || jet.engine.isPermanentlyDisabled() || controls.isFlamedOut())jet.level=0;
            jet.slot.setAngle(180+d.packAngle+d.steer);
            controls.setFlameLevel(jet.engine.getEngineSlot(),0f);
            d.exhaust.sample(i,dt,jet.level,motion,d.boost);
        }
        d.lastHeading=heading; d.lastPos.set(pos); d.lastVelocity.set(vel);
    }
}
