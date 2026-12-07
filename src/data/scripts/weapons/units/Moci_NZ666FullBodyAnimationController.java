package data.scripts.weapons.units;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;
import java.util.List;
import data.hullmods.mobilesuit.Moci_PsycommuControl;
import xi.arsenal.KshatriyaSaberCombo;
import static data.scripts.weapons.units.Moci_NZ666PoseDrive.Mode;

/** The leg animates the four binders from native engine commands and applies saber-specific impulses. */
public class Moci_NZ666FullBodyAnimationController implements EveryFrameWeaponEffectPlugin {
    static final int NEUTRAL_MOVEMENT_FRAME=4;
    private static final String DRIVE="moci.nz666.poseDrive";
    private static final String WINGLESS="moci.nz666.wingless";
    private static final float WINGLESS_SPEED=80f, WINGLESS_TURN_RATE=8f;
    private final Moci_NZ666PoseDrive frontPose=new Moci_NZ666PoseDrive();
    private final Moci_NZ666PoseDrive rearPose=new Moci_NZ666PoseDrive();
    private final Moci_NZ666HullPose hullPose = Moci_NZ666HullPose.forBody();
    private Moci_NZ666Plumes plumes;
    private final Moci_NZ666ThrustBurst burst = new Moci_NZ666ThrustBurst();
    // Calibrated angular acceleration of one wing's main and auxiliary jets together.
    private static final float WING_TURN_ACCEL = 1120f, SABER_POSE_FPS = 24f;
    // During a saber attack the legs and torso reach their full lean at this speed along the facing.
    private static final float SABER_LEAN_SPEED = 220f;
    // Steering toward the cursor can drop and reissue its turn command from frame to frame.
    // The last turn is held this long so the wings, plumes and ignition flash see one continuous burn.
    private static final float TURN_HOLD = .12f;
    private static final float FRONT_TURN_DELAY = .15f, REAR_TURN_DELAY = .25f;
    private static final float BANK_START_SPEED = 22f, BANK_STOP_SPEED = 14f; // degrees per second
    private float saberSpin, aimSpin, previousYaw;
    private float bodyPose = NEUTRAL_MOVEMENT_FRAME;
    private int heldTurn;
    private boolean heldStrafe;
    private int bankDirection;
    private float turnHold;
    private final Vector2f assistJet = new Vector2f();
    private static final ShipCommand[] MOTOR_COMMANDS = {ShipCommand.ACCELERATE, ShipCommand.ACCELERATE_BACKWARDS,
            ShipCommand.DECELERATE, ShipCommand.STRAFE_LEFT, ShipCommand.STRAFE_RIGHT, ShipCommand.TURN_LEFT, ShipCommand.TURN_RIGHT};
    private Mode lastBurn=Mode.IDLE;

    private static boolean supports(ShipAPI ship) {
        if (ship==null || ship.isStationModule()) return false;
        ShipHullSpecAPI spec=ship.getHullSpec();
        return spec!=null && ("Moci_NZ_666".equals(spec.getHullId())
                || "Moci_NZ_666".equals(spec.getBaseHullId()) || "Moci_NZ_666".equals(spec.getDParentHullId()));
    }

    @Override public void advance(float dt,CombatEngineAPI engine,WeaponAPI legs) {
        if(engine==null || engine.isPaused() || dt<=0 || legs==null || legs.getAnimation()==null)return;
        ShipAPI ship=legs.getShip();
        if(!supports(ship))return;
        MutableShipStatsAPI stats=ship.getMutableStats();
        clearSaberModifiers(stats);
        stats.getMaxSpeed().unmodify(WINGLESS);
        stats.getMaxTurnRate().unmodify(WINGLESS);
        stats.getZeroFluxSpeedBoost().unmodify(WINGLESS);
        if(!ship.isAlive() || ship.isHulk() || !engine.isEntityInPlay(ship)){
            burst.advance(ship,dt,0,0,false,0f);
            return;
        }
        ShipEngineControllerAPI controls=ship.getEngineController();
        ship.setRenderEngines(false);
        for (ShipEngineControllerAPI.ShipEngineAPI nativeJet:controls.getShipEngines())
            controls.setFlameLevel(nativeJet.getEngineSlot(),0f);
        boolean enabled=!ship.controlsLocked() && !ship.isPhased() && !controls.isFlamedOut()
                && !controls.isDisabled() && !ship.getFluxTracker().isOverloadedOrVenting();
        int longitudinal=0, strafe=0, turn=0;
        boolean turnCommand=false;
        if(enabled){
            longitudinal=(controls.isAccelerating()?1:0)-(controls.isAcceleratingBackwards()?1:0);
            strafe=(controls.isStrafingLeft()?1:0)-(controls.isStrafingRight()?1:0);
            turn=strafe!=0 ? strafe : (controls.isTurningLeft()?1:0)-(controls.isTurningRight()?1:0);
            turnCommand = turn != 0 && strafe == 0;
            if(turn!=0){heldTurn=turn;heldStrafe=strafe!=0;turnHold=TURN_HOLD;}
            else if(turnHold>0f){turnHold-=dt;turn=heldTurn;}
        } else turnHold=0f;
        KshatriyaSaberCombo combo = KshatriyaSaberCombo.current(ship);
        // The combat engine dissipates a little spin between ticks. Charge that loss to
        // the maneuver while leaving external angular impulses with the ship.
        float freeStep = ship.getAngularVelocity() - previousYaw;
        if (freeStep*saberSpin < 0f && Math.abs(freeStep) <= 1.5f*dt)
            saberSpin = moveToward(saberSpin,0f,Math.abs(freeStep));
        int saberTurn = combo == null ? 0 : combo.wingTurnDirection();
        float requestedRate = combo == null ? 0f : combo.requestedWingRate();
        boolean finisher = combo != null && combo.steeringFinisher();
        if (finisher) {
            // The spin and sight alignment control absolute hull yaw, including prior momentum.
            saberSpin = ship.getAngularVelocity();
            aimSpin = 0f;
            requestedRate += combo.requestedAimRate();
            float correction = requestedRate - saberSpin;
            if (Math.abs(correction) > 1f) saberTurn = (int)Math.signum(correction);
        }
        // A cut can be interrupted between the last powered frame and its braking pulse.
        if (saberTurn == 0 && Math.abs(saberSpin) > .001f && requestedRate == 0f)
            saberTurn = (int)-Math.signum(saberSpin);
        boolean saberOwnsWings = saberTurn != 0 || combo != null && combo.active() || Math.abs(aimSpin)>.01f;
        Mode mode = saberOwnsWings ? Mode.fromAxes(0,saberTurn) : Mode.fromAxes(longitudinal,turn);
        boolean spinning = combo!=null && combo.spinning();
        int bank = spinning ? combo.spinWingBank() : -saberTurn;
        int goalLeft = saberOwnsWings ? NEUTRAL_MOVEMENT_FRAME + bank : mode.left;
        int goalRight = saberOwnsWings ? NEUTRAL_MOVEMENT_FRAME - bank : mode.right;
        float response=stats.getDynamic().getMod(Moci_PsycommuControl.RESPONSE).computeEffective(1f);
        float poseFPS = spinning || saberTurn != 0 ? SABER_POSE_FPS : legs.getAnimation().getFrameRate();
        boolean steering = enabled && !saberOwnsWings && longitudinal == 0
                && (turn != 0 ? !heldStrafe : frontPose.steering || rearPose.steering);
        if (steering) {
            float threshold = turn == bankDirection ? BANK_STOP_SPEED : BANK_START_SPEED;
            bankDirection = turn * ship.getAngularVelocity() >= threshold ? turn : 0;
            Mode bankMode = Mode.fromAxes(0, bankDirection);
            boolean movingWings = bankDirection != 0 && turnCommand;
            frontPose.steer(bankMode, movingWings, dt, response, FRONT_TURN_DELAY);
            rearPose.steer(bankMode, movingWings, dt, response, REAR_TURN_DELAY);
        } else {
            bankDirection = 0;
            frontPose.step(mode,dt,Math.max(1,poseFPS*response),goalLeft,goalRight);
            rearPose.step(mode,dt,Math.max(1,(spinning ? 14f : poseFPS)*response),goalLeft,goalRight);
        }
        // Legs and torso run on their own drive, independent of the wings:
        // forward thrust leans them in, braking or reversing leans them back.
        float bodyGoal = NEUTRAL_MOVEMENT_FRAME;
        float bodyFPS = legs.getAnimation().getFrameRate();
        if (combo != null && combo.active()) {
            // A saber attack moves the hull without engine commands, so read its motion along the facing.
            double heading = Math.toRadians(ship.getFacing());
            float along = ship.getVelocity().x*(float)Math.cos(heading)+ship.getVelocity().y*(float)Math.sin(heading);
            bodyGoal += 4f*Math.max(-1f,Math.min(1f,along*(1f/SABER_LEAN_SPEED)));
            bodyFPS = SABER_POSE_FPS;
        } else if (enabled) {
            if (controls.isAccelerating()) bodyGoal = 8f;
            else if (controls.isAcceleratingBackwards() || controls.isDecelerating()) bodyGoal = 0f;
        }
        bodyPose = moveToward(bodyPose,bodyGoal,Math.max(1f,bodyFPS*response)*dt);
        applyPose(ship,legs,Math.round(bodyPose));
        int attached=0,live=0,aimed=0;
        for(WeaponAPI w:ship.getAllWeapons()){
            String slot=w.getSlot().getId();
            if(!slot.startsWith("WING_") || !slot.endsWith("_COVER"))continue;
            int frame=w.getAnimation().getFrame();
            if(frame==w.getAnimation().getNumFrames()-1)continue;
            attached++;
            if(!Moci_NZ666FunnelBay.powered(w))continue;
            live++;
            if(frame==(slot.startsWith("WING_L")?goalLeft:goalRight))aimed++;
        }
        boolean wingless = attached == 0;
        float power = wingless ? .45f : live * .25f;
        String motors = "moci.nz666.wingMotors";
        stats.getAcceleration().modifyMult(motors,power);
        stats.getDeceleration().modifyMult(motors,power);
        stats.getTurnAcceleration().modifyMult(motors,wingless ? .20f : power);
        if (live == 0 && (!wingless || !enabled)) {
            for (ShipCommand command : MOTOR_COMMANDS) ship.blockCommandForOneFrame(command);
        }
        boolean powered=frontPose.powered && live>0 && live==aimed;
        burst.advance(ship, dt, longitudinal, strafe, controls.isDecelerating(),
                enabled && !saberOwnsWings ? live * .25f : 0f);
        if (wingless) {
            // Native steering and braking keep any existing momentum through the loss of the last wing.
            stats.getZeroFluxSpeedBoost().modifyMult(WINGLESS,0f);
            limitWinglessStat(stats.getMaxSpeed(),WINGLESS_SPEED);
            limitWinglessStat(stats.getMaxTurnRate(),WINGLESS_TURN_RATE);
        }
        boolean pulse = burst.active() || burst.ignited;
        boolean ignition = burst.ignited || (!saberOwnsWings && powered && mode != lastBurn);
        lastBurn = mode;
        float throttle = powered || pulse || (enabled && live > 0 && longitudinal != 0) ? 1f : 0f;
        // Small differential corrections use the gimballed wing nozzles, without reversing the wing pose.
        float targetAim = combo == null || finisher ? 0f : combo.requestedAimRate() * live*.25f;
        float maxCorrection = 180f * aimed * dt;
        float aimImpulse = enabled ? moveToward(aimSpin,targetAim,maxCorrection)-aimSpin : 0f;
        float aimBurn = maxCorrection>0f ? aimImpulse/maxCorrection : 0f;
        aimSpin += aimImpulse;
        if (live == 0) {
            // Detached wings leave their existing angular momentum with the hull.
            saberSpin = aimSpin = 0f;
            throttle = 0f;
        } else if (saberOwnsWings) {
            float availableStep = WING_TURN_ACCEL * live * dt;
            float error = requestedRate * (live*.25f) - saberSpin;
            throttle = enabled ? Math.max(0f, Math.min(1f, saberTurn * error / availableStep)) : 0f;
            float impulse = saberTurn * throttle * WING_TURN_ACCEL * aimed * dt;
            saberSpin += impulse;
            wingImpulse(ship,impulse+aimImpulse);
        }
        assistJet.set(0f,0f);
        if (enabled && live>0 && aimed==live && combo!=null && combo.assistedVelocity(assistJet)) {
            // Drive the relative velocity toward the surface lock with the surviving wings.
            Vector2f velocity=ship.getVelocity();
            Vector2f.sub(assistJet,velocity,assistJet);
            float limit=1100f*(live*.25f)*dt;
            assistJet.scale(Math.min((float)-Math.expm1(-dt/.085f),limit/Math.max(.001f,assistJet.length())));
            Vector2f.add(velocity,assistJet,velocity);
            float cap=stats.getMaxSpeed().getModifiedValue();
            if (velocity.length()>cap) stats.getMaxSpeed().modifyFlat(DRIVE,Math.max(0f,velocity.length()-stats.getMaxSpeed().getBaseValue()));
            assistJet.scale(-1f/limit);
        }
        previousYaw = ship.getAngularVelocity();
        if(plumes==null){
            plumes=new Moci_NZ666Plumes(ship);
            engine.addLayeredRenderingPlugin(plumes).getLocation().set(ship.getLocation());
        }
        float steeringJet = steering && turnCommand ? .25f : 0f;
        plumes.sample(dt,mode,turn,enabled,throttle,ignition,saberOwnsWings,goalLeft,goalRight,assistJet,aimBurn,pulse ? burst.exhaustAngle() : Float.NaN,steeringJet);
    }

    public static boolean isWingless(MutableShipStatsAPI stats) {
        return stats.getZeroFluxSpeedBoost().getMultStatMod(WINGLESS)!=null;
    }

    private static void limitWinglessStat(MutableStat stat,float limit) {
        stat.modifyFlat(WINGLESS,limit-stat.getBaseValue());
        float available=stat.getModifiedValue();
        if (available>limit) stat.modifyMult(WINGLESS,limit/available);
    }

    private static void wingImpulse(ShipAPI ship,float impulse) {
        MutableShipStatsAPI stats=ship.getMutableStats();
        float yaw=ship.getAngularVelocity()+impulse;
        float cap=stats.getMaxTurnRate().getModifiedValue();
        if (Math.abs(yaw)>cap) stats.getMaxTurnRate().modifyFlat(DRIVE,Math.abs(yaw)-cap);
        stats.getTurnAcceleration().modifyMult(DRIVE,0);
        if (impulse != 0f) ship.setAngularVelocity(yaw);
    }
    static float moveToward(float current,float target,float step){
        return current+Math.copySign(Math.min(step,Math.abs(target-current)),target-current);
    }
    private static void clearSaberModifiers(MutableShipStatsAPI stats){
        stats.getMaxSpeed().unmodify(DRIVE);
        stats.getMaxTurnRate().unmodify(DRIVE);
        stats.getTurnAcceleration().unmodify(DRIVE);
    }
    private int wingFrame(String slot) {
        Moci_NZ666PoseDrive pair = slot.endsWith("B_COVER") ? rearPose : frontPose;
        return slot.startsWith("WING_L") ? pair.left : pair.right;
    }
    private void applyPose(ShipAPI ship,WeaponAPI legs,int center){
        frame(legs,center);
        List<ShipAPI> children=ship.getChildModulesCopy();
        for(WeaponAPI w:ship.getAllWeapons()){
            String slot=w.getSlot().getId();
            switch(slot){
                case "BODY" -> {
                    int bodyFrame = center == NEUTRAL_MOVEMENT_FRAME ? 1 : Math.min(3, center / 2);
                    frame(w, hullPose.apply(ship, bodyFrame));
                }
                case "CROTCH" -> frame(w,Math.min(2,center/3));
                case "WING_LF_COVER","WING_LB_COVER","WING_RF_COVER","WING_RB_COVER" -> {
                    if(w.getEffectPlugin() instanceof Moci_NZ666WingCoverEffect cover)
                        cover.setMovementFrame(w,children,wingFrame(slot));
                }
            }
        }
    }
    private static void frame(WeaponAPI w,int index){
        if(w.getAnimation()==null)return;
        w.getAnimation().pause();
        w.getAnimation().setFrame(Math.min(index,w.getAnimation().getNumFrames()-1));
    }
}
