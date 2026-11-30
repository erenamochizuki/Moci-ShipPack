package wolf;

import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;

/** The emergency thruster envelope on the hammer's normal flight controls. */
final class WolfHammerDrive {
    static final String KEY="moci.wolf.hammerDrive";
    private final ShipAPI pilot;
    private float age=-1f, cooldown, approachBrake;
    private Vector2f manualAxis;
    boolean sideAttack,abortSide;
    private static final String SIDE_POWER=KEY+".side";

    void sidePower(float thrust,float turn){
        var stats=pilot.getMutableStats();
        stats.getMaxSpeed().modifyMult(SIDE_POWER,1f+1.6f*thrust);
        stats.getAcceleration().modifyMult(SIDE_POWER,1f+7f*thrust);
        stats.getDeceleration().modifyMult(SIDE_POWER,1f+4f*Math.max(thrust,turn));
        stats.getTurnAcceleration().modifyMult(SIDE_POWER,1f+4f*turn);
        stats.getMaxTurnRate().modifyMult(SIDE_POWER,1f+1.7f*turn);
        if(thrust>.28f)pilot.setCustomData(WolfBackpack.BOOST,Boolean.TRUE);
        else if(!active())pilot.removeCustomData(WolfBackpack.BOOST);
    }

    void endSide(){
        if(!sideAttack)return;
        sideAttack=abortSide=false;
        var stats=pilot.getMutableStats();
        stats.getMaxSpeed().unmodify(SIDE_POWER);
        stats.getAcceleration().unmodify(SIDE_POWER);
        stats.getDeceleration().unmodify(SIDE_POWER);
        stats.getTurnAcceleration().unmodify(SIDE_POWER);
        stats.getMaxTurnRate().unmodify(SIDE_POWER);
        pilot.removeCustomData(WolfBackpack.BOOST);
    }

    WolfHammerDrive(ShipAPI pilot){this.pilot=pilot;}

    boolean active(){return age>=0f;}

    private boolean ready(){
        return !active() && cooldown<=0f && pilot.getMaxSpeed()>1f && pilot.getAcceleration()>1f
                && !pilot.controlsLocked() && !pilot.getEngineController().isDisabled()
                && !pilot.getEngineController().isFlamedOut();
    }

    private void ignite(){
        // Plan the stop with the braking force available after the pulse has expired.
        approachBrake=Math.min(pilot.getDeceleration(),pilot.getAcceleration());
        age=0f;
        cooldown=WolfControls.EMERGENCY_COOLDOWN;
        pilot.setCustomData(WolfBackpack.BOOST,Boolean.TRUE);
    }

    float brakingAcceleration(){return active()?approachBrake:pilot.getDeceleration();}

    void manual(WolfCombat.Direction direction){
        if(!ready())return;
        manualAxis=WolfGrip.rotate(direction.forward,direction.left,pilot.getFacing());
        ignite();
    }

    void freeFlight(Vector2f desired){
        if(active() && manualAxis!=null)
            desired.set(manualAxis.x*pilot.getMaxSpeed(),manualAxis.y*pilot.getMaxSpeed());
    }

    boolean assist(ShipAPI target,Vector2f error,float seconds,float yawError){
        if(!ready() || seconds<=0f || seconds>.85f || error.lengthSquared()<12f*12f)return false;
        // Compare the predicted miss at the authored beat to the displacement that
        // ordinary thrust can still supply. Include both ships' current velocity.
        float dx=error.x+(target.getVelocity().x-pilot.getVelocity().x)*seconds;
        float dy=error.y+(target.getVelocity().y-pilot.getVelocity().y)*seconds;
        float reach=16f+.5f*pilot.getAcceleration()*seconds*seconds;
        if(dx*dx+dy*dy<=reach*reach && Math.abs(yawError)<12f+pilot.getMaxTurnRate()*seconds)return false;
        manualAxis=null;
        ignite();
        return true;
    }

    void advance(float dt){
        if(dt<=0f)return;
        cooldown=Math.max(0f,cooldown-dt);
        if(!active())return;
        float end=Math.min(WolfControls.EVADE_DURATION,age+dt);
        if(end<=age){stop();return;}
        float level=(WolfControls.evadeTravel(end)-WolfControls.evadeTravel(age))
                /(WolfControls.EVADE_PEAK_SPEED*dt);
        age=end;
        var stats=pilot.getMutableStats();
        stats.getMaxSpeed().modifyMult(KEY,1f+1.5f*level);
        stats.getAcceleration().modifyMult(KEY,1f+8f*level);
        stats.getDeceleration().modifyMult(KEY,1f+6f*level);
        stats.getTurnAcceleration().modifyMult(KEY,1f+2.4f*level);
        stats.getMaxTurnRate().modifyMult(KEY,1f+.8f*level);
    }

    void stop(){
        if(!active())return;
        var stats=pilot.getMutableStats();
        stats.getMaxSpeed().unmodify(KEY);
        stats.getAcceleration().unmodify(KEY);
        stats.getDeceleration().unmodify(KEY);
        stats.getTurnAcceleration().unmodify(KEY);
        stats.getMaxTurnRate().unmodify(KEY);
        pilot.removeCustomData(WolfBackpack.BOOST);
        age=-1f;
        manualAxis=null;
    }
}
