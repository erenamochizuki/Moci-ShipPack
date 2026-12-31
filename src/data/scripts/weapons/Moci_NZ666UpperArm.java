package data.scripts.weapons;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import data.scripts.util.Moci_VariableFrameWeaponModeUtil;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_noHide;
import org.lwjgl.util.vector.Vector2f;
import xi.arsenal.KshatriyaSaberCombo;
import xi.arsenal.KshatriyaChestCannon;

/** Shoulder-to-elbow connector, using WolfClawStrike's procedural upper-arm solver. */
public class Moci_NZ666UpperArm extends Moci_MechProjDecoWeaponEffect_noHide {
    private WeaponAPI upper, shoulder, wrist;
    private WeaponSlotAPI wristSlot;
    private float restAngle, restAlpha, posedYaw, wristExtension;
    private boolean left, usingGun;
    private int renderedCut = -1;
    private float renderedTime;
    public int renderedCut() { return renderedCut; }
    public float renderedTime() { return renderedTime; }
    private static final float MAX_INSPECTION_RATE = 100f;
    private static final float MAX_WRIST_TURN = 30f;
    private static final float WRIST_TURN_SECONDS = .4f;
    // The arm whose gun group is selected straightens within a quarter second: the shoulder lifts and the
    // upper arm swings forward by STRAIGHT_LIFT degrees from its painted pose, in line with the forearm.
    private static final float STRAIGHT_LIFT = 69f, GUN_REACH_RATE = 4f;
    // Palm centre on the 74 x 106 hand PNG. The arm gun fires from here in every pose.
    private static final float PALM_X_LEFT = 17.5f, PALM_X_RIGHT = 56.5f, PALM_Y = 7f;
    private float gunReach;
    private java.util.List<Vector2f> turretMuzzle, hardpointMuzzle, hiddenMuzzle;

    private void poseWrist(WeaponAPI arm, float outwardYaw, boolean saberSelected, KshatriyaSaberCombo combo, float dt) {
        float limit = wristSlot.getArc() * .5f + (left ? 1f : -1f) * wristSlot.getAngle();
        float target = saberSelected && limit > 0f ? Math.max(0f, Math.min(1f, outwardYaw / limit)) : 0f;
        float step = dt / WRIST_TURN_SECONDS;
        if (combo != null && combo.drivingWrist()) wristExtension = combo.wristProgress(left);
        else wristExtension += Math.max(-step, Math.min(step, target - wristExtension));
        float turn = wristTurn(left,wristExtension);

        // Both slots share one mount. Keep the PSD wrist pin fixed in the cuff as the hand turns.
        float pinX = left ? 15.5f : 58.5f, pinY = 94.5f;
        SpriteAPI forearm = arm.getSprite();
        Vector2f pin = rotate(pinX - forearm.getCenterX(), pinY - forearm.getCenterY(), -turn);
        wrist.setCurrAngle(arm.getCurrAngle() + turn);
        wrist.getSprite().setCenter(pinX - pin.x, pinY - pin.y);
    }

    @Override protected boolean shouldApplyRecoil(WeaponAPI weapon) {
        return usingGun && super.shouldApplyRecoil(weapon);
    }

    @Override protected boolean shouldApplySourceRecoil() {
        return usingGun && super.shouldApplySourceRecoil();
    }

    private float yawForPose(WeaponAPI arm, float nativeYaw, float dt, boolean inspecting) {
        ShipAPI ship = arm.getShip();
        float goal = nativeYaw;
        if (inspecting) {
            Vector2f cursor = ship.getMouseTarget();
            if (cursor != null) {
                float x = cursor.x - arm.getLocation().x, y = cursor.y - arm.getLocation().y;
                if (x*x + y*y > 1f) {
                    float bearing = (float)Math.toDegrees(Math.atan2(y,x));
                    float yaw = (float)Math.IEEEremainder(bearing - ship.getFacing(),360);
                    float center = wristSlot.getAngle(), half = wristSlot.getArc() * .5f;
                    goal = Math.max(center-half, Math.min(center+half,yaw));
                }
            }
        }
        float difference = (float)Math.IEEEremainder(goal-posedYaw,360);
        posedYaw += Math.copySign(Math.min(Math.abs(difference), MAX_INSPECTION_RATE*dt),difference);
        return posedYaw;
    }

    // The ball rotates in the shoulder socket. The elbow is one painted point shared by both PNGs.
    private void liftAtShoulder(WeaponAPI arm, float yaw, float inward, Vector2f recoil) {
        float center = wristSlot.getAngle();
        float limit = wristSlot.getArc()*.5f + (left ? -center : center);
        float reach = shoulderReach(inward,limit);
        float reveal = Math.min(1f, inward/18f);
        poseLifted(arm,yaw,reach,shoulderLift(yaw,reach),reveal*reveal*(3-2*reveal),recoil);
    }

    // Shoulder-lifted pose from explicit joint values. reveal fades the upper arm in from its rest opacity.
    private void poseLifted(WeaponAPI arm, float yaw, float reach, float lift, float reveal, Vector2f recoil) {
        float socketX = left ? 35.5f : 38.5f, socketY = 53f;
        float elbowX = left ? 22.5f : 51.5f, elbowY = 58f;
        Vector2f socket = liftedSocket(left,reach);
        float socketOffsetX = socket.x + recoil.x, socketOffsetY = socket.y + recoil.y;
        Vector2f link = liftedLink(left,lift);
        Vector2f upperCenter = rotate(socketOffsetX,socketOffsetY,-lift);
        upper.setCurrAngle(arm.getShip().getFacing()+lift);
        upper.getSprite().setCenter(socketX-upperCenter.x,socketY-upperCenter.y);
        upper.getSprite().setAlphaMult(restAlpha + (1f-restAlpha)*reveal);
        Vector2f elbow = rotate(socketOffsetX+link.x,socketOffsetY+link.y,-yaw);
        arm.getSprite().setCenter(elbowX-elbow.x,elbowY-elbow.y);
    }
    public static float wristTurn(boolean left,float extension) {
        return (left ? MAX_WRIST_TURN : -MAX_WRIST_TURN) * extension*extension*(3f-2f*extension);
    }

    private static float shoulderReach(float inward,float limit) {
        float t = Math.min(1f,inward/limit);
        return t*t*(3f-2f*t);
    }
    private static float shoulderLift(float yaw,float reach) { return yaw*(.42f+.38f*reach); }
    private static Vector2f liftedSocket(boolean left,float reach) {
        return new Vector2f((left ? -1.5f : 1.5f) + (left ? 5.5f : -5.5f)*reach,10.8f*reach);
    }
    private static Vector2f liftedLink(boolean left,float lift) {
        return rotate(left ? -13f : 13f,5f,lift);
    }

    /** Socket, cuff pin and emitter in the same upright mount coordinates as the painted parts. */
    public static Vector2f saberEmitter(boolean left, float yaw, float turn, float inwardLimit) {
        return saberEmitter(left, yaw, turn, inwardLimit, 0f);
    }

    public static Vector2f saberEmitter(boolean left, float yaw, float turn, float inwardLimit, float straight) {
        float sign = left ? 1f : -1f;
        float inward = -sign * yaw;
        Vector2f pin;
        if (straight > 0f) {
            float baseReach = inward > 0f ? shoulderReach(inward, inwardLimit) : 0f;
            float baseLift = inward > 0f ? shoulderLift(yaw, baseReach) : 0f;
            float straightLift = yaw + (left ? -STRAIGHT_LIFT : STRAIGHT_LIFT);
            float reach = baseReach + (1f - baseReach) * straight;
            float lift = baseLift + (straightLift - baseLift) * straight;
            pin = liftedSocket(left, reach);
            Vector2f.add(pin, liftedLink(left, lift), pin);
            Vector2f.add(pin, rotate(-7f * sign, 36.5f, yaw), pin);
        } else if (inward > 0f) {
            float reach = shoulderReach(inward, inwardLimit);
            pin = liftedSocket(left, reach);
            Vector2f.add(pin, liftedLink(left, shoulderLift(yaw, reach)), pin);
            Vector2f.add(pin, rotate(-7f * sign, 36.5f, yaw), pin);
        } else {
            pin = rotate(-21.5f * sign, 41.5f, yaw);
        }
        return Vector2f.add(pin, rotate(10f * sign, 5.5f, yaw + turn), pin);
    }
    private static Vector2f rotate(float x, float y, float angle) {
        double a = Math.toRadians(angle);
        return new Vector2f((float)(x*Math.cos(a)-y*Math.sin(a)), (float)(x*Math.sin(a)+y*Math.cos(a)));
    }
    private float[] solve(Vector2f socketOrigin, float shoulderAngle, float armAngle, Vector2f recoil) {
        int sign = left ? -1 : 1;
        Vector2f socket = rotate(left ? 2 : -4, 5.5f, shoulderAngle);
        Vector2f elbow = rotate(-6f*sign, -10.5f, armAngle);
        elbow.translate(recoil.x,recoil.y);
        float dx = elbow.x-socketOrigin.x-socket.x, dy = elbow.y-socketOrigin.y-socket.y;
        float angle = (float)Math.toDegrees(Math.atan2(dy,dx)-Math.atan2(9,sign*3));

        float phase = Math.max(0f,Math.min(1f,((float)Math.hypot(dx,dy)-4.5f)/4f));
        return new float[]{angle,phase*phase*(3-2*phase)};
    }
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI arm) {
        if (engine == null) return;
        if (arm.getShip() == null || arm.getSlot() == null) return;
        String slot = arm.getSlot().getId();
        if (!"ARM_L".equals(slot) && !"ARM_R".equals(slot)) return;
        ShipAPI ship = arm.getShip();
        float basis = ship.getFacing()-90;
        if (upper == null || shoulder == null || wristSlot == null || wrist == null) {
            left = arm.getSlot().getId().endsWith("_L");
            String side = left ? "_L" : "_R";
            wristSlot = ship.getHullSpec().getWeaponSlotAPI(slot + "_SOURCE");
            for (WeaponAPI w : ship.getAllWeapons()) {
                if (("UPPER"+side).equals(w.getSlot().getId())) upper=w;
                if (("WRIST"+side).equals(w.getSlot().getId())) wrist=w;
                if (("SHOULDER"+side).equals(w.getSlot().getId())) shoulder=w;
                if ((slot+"_SOURCE").equals(w.getSlot().getId())) source=w;
            }
            if (upper==null || shoulder==null || wristSlot==null || wrist==null) return;
            Vector2f neutralSocket = socketOffset(arm,basis);
            float[] neutral = solve(neutralSocket,0,0,new Vector2f());
            restAngle=neutral[0];
            restAlpha=neutral[1];
            posedYaw=(float)Math.IEEEremainder(arm.getCurrAngle()-ship.getFacing(),360);
        }
        if (source != null) {
            Moci_VariableFrameWeaponModeUtil.hideWeaponVisuals(source);
            if (source.getAnimation() != null) source.getAnimation().setAlphaMult(0f);
        }
        if (engine.isPaused() || amount <= 0f) return;
        KshatriyaSaberCombo combo = KshatriyaSaberCombo.current(ship);
        boolean attacking = combo != null && combo.usesHand(left);
        boolean inspecting = combo != null && combo.inspecting(left);
        KshatriyaChestCannon chest = KshatriyaChestCannon.current(ship);
        boolean braced = chest != null && chest.ownsArms();
        // The other hand of a single cut still follows its own mount, including recoil.
        usingGun = !attacking && !inspecting && !braced;
        super.advance(amount,engine,arm);
        float nativeYaw = source == null ? 0f : (float)Math.IEEEremainder(source.getCurrAngle()-ship.getFacing(),360);
        renderedCut = attacking ? combo.cutIndex() : -1;
        renderedTime = attacking ? combo.poseTime() : 0f;
        if (attacking) posedYaw = combo.armYaw(left, wristSlot);
        else if (braced) posedYaw = chest.braceYaw(left,posedYaw,amount);
        else posedYaw = yawForPose(arm, nativeYaw, amount, inspecting);
        float armAngle = posedYaw;
        arm.setCurrAngle(ship.getFacing()+armAngle);
        SpriteAPI lower=arm.getSprite();
        WeaponGroupAPI gunGroup = source == null ? null : ship.getWeaponGroupFor(source);
        boolean gunSelected = usingGun && ship == engine.getPlayerShip() && ship.getShipAI() == null
                && gunGroup != null && gunGroup == ship.getSelectedGroupAPI()
                && engine.getCombatUI() != null && !engine.getCombatUI().isAutopilotOn();
        boolean gunFiring = usingGun && source != null && (source.isFiring() || source.isInBurst());
        float reachStep = amount * GUN_REACH_RATE;
        gunReach += Math.max(-reachStep, Math.min(reachStep, (gunSelected || gunFiring ? 1f : 0f) - gunReach));
        float straight = gunReach*gunReach*(3f-2f*gunReach);
        if (attacking) {
            straight = Math.max(straight, combo.armStraight(left));
        }
        Vector2f recoil=rotate(37-lower.getCenterX(),53-lower.getCenterY(),armAngle);
        float inward=left ? -armAngle : armAngle;
        if (straight>0f) {
            // Blend from the ordinary pose to a straight arm: full shoulder reach, the upper arm on the forearm's line.
            float center = wristSlot.getAngle();
            float limit = wristSlot.getArc()*.5f + (left ? -center : center);
            float reach = inward>0 ? shoulderReach(inward,limit) : 0f;
            float lift = inward>0 ? shoulderLift(armAngle,reach) : 0f;
            float reveal = inward>0 ? Math.min(1f, inward/18f) : 0f;
            reveal = reveal*reveal*(3-2*reveal);
            float straightLift = armAngle + (left ? -STRAIGHT_LIFT : STRAIGHT_LIFT);
            poseLifted(arm,armAngle,reach+(1f-reach)*straight,lift+(straightLift-lift)*straight,
                    reveal+(1f-reveal)*straight,recoil);
        } else if (inward>0) {
            liftAtShoulder(arm,armAngle,inward,recoil);
        } else {
            placeOutwardUpperArm(arm, basis, armAngle, lower, recoil);
        }
        poseWrist(arm, -inward, attacking || inspecting, attacking ? combo : null, amount);
        if (source != null) placeMuzzle();
    }

    // Move the arm gun's fire point onto the palm of the posed hand.
    private void placeMuzzle() {
        if (turretMuzzle == null) {
            // Each arm gets its own spec so several NZ-666 in one battle do not share fire points.
            source.ensureClonedSpec();
            var spec = source.getSpec();
            turretMuzzle = detach(spec.getTurretFireOffsets());
            hardpointMuzzle = detach(spec.getHardpointFireOffsets());
            hiddenMuzzle = detach(spec.getHiddenFireOffsets());
        }
        SpriteAPI hand = wrist.getSprite();
        // Image pixel to weapon-local (forward, left), the same mapping as xi.arsenal.ZetaRifleMount.
        float forward = (106f - PALM_Y) * hand.getHeight() * (1f/106f) - hand.getCenterY();
        float leftward = hand.getCenterX() - (left ? PALM_X_LEFT : PALM_X_RIGHT) * hand.getWidth() * (1f/74f);
        Vector2f palm = rotate(forward, leftward, wrist.getCurrAngle());
        Vector2f local = rotate(palm.x + wrist.getLocation().x - source.getLocation().x,
                palm.y + wrist.getLocation().y - source.getLocation().y, -source.getCurrAngle());
        place(turretMuzzle, local);
        place(hardpointMuzzle, local);
        place(hiddenMuzzle, local);
        if (source.isBeam()) source.updateBeamFromPoints();
    }
    private static java.util.List<Vector2f> detach(java.util.List<Vector2f> offsets) {
        for (int i = 0; i < offsets.size(); i++) offsets.set(i, new Vector2f(offsets.get(i)));
        return offsets;
    }
    private static void place(java.util.List<Vector2f> offsets, Vector2f local) {
        for (int i = 0; i < offsets.size(); i++) offsets.get(i).set(local);
    }

    private void placeOutwardUpperArm(WeaponAPI arm, float basis, float armAngle, SpriteAPI lower, Vector2f recoil) {
        ShipAPI ship = arm.getShip();
        float[] pose=solve(socketOffset(arm,basis),shoulder.getCurrAngle()-ship.getFacing(),armAngle,recoil);
        // PSD upper arms are painted in the neutral pose on the original 74 x 106 canvas.
        float delta=pose[0]-restAngle;
        // Centers of overlapping opaque pixels in the PSD, in sprite coordinates.
        float pivotX=left ? 22.5f : 51.5f;
        float pivotY=58f;
        Vector2f joint=rotate(pivotX-lower.getCenterX(),pivotY-lower.getCenterY(),armAngle);
        Vector2f local=rotate(joint.x,joint.y,-delta);
        upper.setCurrAngle(ship.getFacing()+delta);
        upper.getSprite().setCenter(pivotX-local.x,pivotY-local.y);
        upper.getSprite().setAlphaMult(pose[1]);
    }
    private Vector2f socketOffset(WeaponAPI arm,float basis) {
        Vector2f offset=Vector2f.sub(shoulder.getLocation(),arm.getLocation(),null);
        return rotate(offset.x,offset.y,-basis);
    }
}
