package wolf;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;

/** Long melee entry. Flight commands move the ship, the normal attack resolves contact. */
final class WolfLimitApproach {
    static final String BURN="moci.wolf.releaseApproach";
    static final float RANGE=850f;
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    ShipAPI target;
    private float age, burnTime, seat;
    private boolean burning;
    private static final float IGNITION_ANGLE=10f, BREAK_ANGLE=26f;

    // Account for angular momentum: crossing the target bearing at full turn rate
    // is not an opportunity to ignite. Recover inherited sideways or backward drift first.
    static boolean readyToBurn(ShipAPI ship,float error,boolean alreadyBurning){
        if(Math.abs(error)>(alreadyBurning?BREAK_ANGLE:IGNITION_ANGLE))return false;
        if(alreadyBurning)return true;
        float omega=ship.getAngularVelocity();
        float stopAngle=omega*Math.abs(omega)/(2f*Math.max(1f,ship.getEngineController().getTurnDeceleration()));
        if(Math.abs(error-stopAngle)>IGNITION_ANGLE)return false;
        Vector2f v=ship.getVelocity();
        if(v.lengthSquared()<45f*45f)return true;
        double yaw=Math.toRadians(ship.getFacing());
        return v.x*Math.cos(yaw)+v.y*Math.sin(yaw)>=.87f*v.length();
    }

    WolfLimitApproach(CombatEngineAPI engine, ShipAPI ship){this.engine=engine;this.ship=ship;}

    private boolean usable(ShipAPI other) {
        if(!WolfAim.attackable(engine,ship,other)) return false;
        var fog=engine.getFogOfWar(ship.getOwner());
        return fog==null || fog.isVisible(other);
    }
    private Vector2f separation(ShipAPI other) {
        var origin=ship.getLocation();
        var surface=WolfClawSurface.hullOrShield(other,origin,other.getLocation());
        return Vector2f.sub(surface==null?other.getLocation():surface,origin,null);
    }
    void begin(boolean hammer) {
        if(target!=null || WolfLimitRelease.level(ship)<=0f || ship.getEngineController().isFlamedOut()
                || ship.getEngineController().isDisabled() || ship.controlsLocked())return;
        ShipAPI candidate=WolfAim.resolve(engine,ship,0f).target;
        if(candidate==null){
            Vector2f axis=WolfGrip.rotate(1f,0f,ship.getFacing());
            float best=Float.POSITIVE_INFINITY;
            for(ShipAPI other:engine.getShips()){
                if(!usable(other) || Vector2f.sub(other.getLocation(),ship.getLocation(),null).length()>RANGE+other.getCollisionRadius()+200f)continue;
                var delta=separation(other);
                float range=delta.length(),alignment=Vector2f.dot(delta,axis)/Math.max(1f,range);
                float score=range+100f*(1f-alignment);
                if(range<=RANGE && alignment>=.5f && score<best){candidate=other;best=score;}
            }
        }
        if(!usable(candidate))return;
        float gap=separation(candidate).length();
        if(gap<=150f || gap>RANGE)return;
        seat=hammer?108f:68f;
        age=burnTime=0f;target=candidate;
    }
    boolean canContinue(){
        return age<5f && burnTime<3f && usable(target) && WolfLimitRelease.level(ship)>0f && !ship.controlsLocked()
                && !ship.getEngineController().isFlamedOut() && !ship.getEngineController().isDisabled();
    }
    boolean advance(float dt){
        age+=dt;
        Vector2f delta=separation(target);
        float gap=delta.length();
        Vector2f rel=Vector2f.sub(ship.getVelocity(),target.getVelocity(),null);
        float heading=gap>1f?(float)Math.toDegrees(Math.atan2(delta.y,delta.x)):WolfAim.bearingTo(ship,target);
        float error=(float)Math.IEEEremainder(heading-ship.getFacing(),360.);
        // Turning jets and brakes work in both phases. The drive and its plume start together.
        var stats=ship.getMutableStats();
        stats.getTurnAcceleration().modifyMult(BURN,1.8f);
        stats.getMaxTurnRate().modifyMult(BURN,1.45f);
        float brakingTurn=Math.max(1f,ship.getEngineController().getTurnDeceleration());
        float rate=Math.min(ship.getMaxTurnRate(),Math.min(6f*Math.abs(error),(float)Math.sqrt(1.5f*brakingTurn*Math.abs(error))));
        WolfHammerSwing.flightAxis(ship,Math.copySign(rate,error)-ship.getAngularVelocity(),2f,ShipCommand.TURN_LEFT,ShipCommand.TURN_RIGHT);
        if(!readyToBurn(ship,error,burning)){
            setBurn(false);
            WolfHammerSwing.flightAxis(ship,0,0,ShipCommand.ACCELERATE,ShipCommand.ACCELERATE_BACKWARDS);
            WolfHammerSwing.flightAxis(ship,0,0,ShipCommand.STRAFE_LEFT,ShipCommand.STRAFE_RIGHT);
            ship.giveCommand(ShipCommand.DECELERATE,null,0);
            return true;
        }
        if(gap<seat+22f && (rel.length()<190f || gap<seat*.7f))return false;
        setBurn(true);
        burnTime+=dt;
        float braking=Math.min(ship.getDeceleration(),ship.getAcceleration())*.50f;
        float closing=Math.min(ship.getMaxSpeed(),(float)Math.sqrt(2f*braking*Math.max(0f,gap-seat)));
        float scale=closing/Math.max(1f,gap);
        float dx=delta.x*scale-rel.x,dy=delta.y*scale-rel.y;
        double yaw=Math.toRadians(ship.getFacing());
        float c=(float)Math.cos(yaw),s=(float)Math.sin(yaw);
        float dead=Math.max(3f,ship.getAcceleration()*dt*.55f);
        float forwardSpeed=c*ship.getVelocity().x+s*ship.getVelocity().y;
        float forwardError=Math.max(-forwardSpeed,c*dx+s*dy);
        WolfHammerSwing.flightAxis(ship,forwardError,dead,ShipCommand.ACCELERATE,ShipCommand.ACCELERATE_BACKWARDS);
        WolfHammerSwing.flightAxis(ship,-s*dx+c*dy,dead,ShipCommand.STRAFE_LEFT,ShipCommand.STRAFE_RIGHT);
        return true;
    }
    private void setBurn(boolean on){
        if(burning==on)return;
        burning=on;
        var stats=ship.getMutableStats();
        if(on){
            WolfSound.BOOST.play(ship);
            stats.getMaxSpeed().modifyFlat(BURN,680f);
            stats.getAcceleration().modifyMult(BURN,7f);
            stats.getDeceleration().modifyMult(BURN,6f);
            ship.setCustomData(BURN,Boolean.TRUE);
        }else{
            stats.getMaxSpeed().unmodify(BURN);stats.getAcceleration().unmodify(BURN);
            stats.getDeceleration().unmodify(BURN);ship.removeCustomData(BURN);
        }
    }
    void stop(){
        if(target==null)return;
        var stats=ship.getMutableStats();
        setBurn(false);
        stats.getTurnAcceleration().unmodify(BURN);stats.getMaxTurnRate().unmodify(BURN);
        target=null;
    }
}
