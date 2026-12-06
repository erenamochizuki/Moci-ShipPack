package xi.arsenal;

import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatUIAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.util.ValueShifterAPI;
import java.util.List;
import org.lwjgl.input.Keyboard;
import org.lwjgl.util.vector.Vector2f;

public final class GundamFlightControls extends BaseEveryFrameCombatPlugin {
    static final String ID = "moci.gundam.flightControls";
    private static final String ACTIVE_BOOST = ID + ".boostingShip";
    private static final String MOUSE_AIM = ID + ".mouseAim";
    private static final String XI = "Moci_RX_105_framework_arsenal";
    private static final float TAP_WINDOW = .26f;
    private static final float DODGE_TIME = .17f;
    private static final float DODGE_COOLDOWN = .8f;
    private static final float CRUISE_SPEED = .72f;
    private static final float CRUISE_ACCELERATION = .78f;
    private static final float CRUISE_TURN = .70f;
    private static final float BOOST_FLUX_FRACTION_PER_SECOND = .04f;

    private CombatEngineAPI engine;
    private ShipAPI pilot;
    private Direction firstTap;
    private Direction pendingDodge;
    private float tapRemaining;
    private float dodgeRemaining;
    private float cooldown;
    private boolean boostLocked;
    private final Object flameKey = new Object();

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
    }

    @Override
    public void processInputPreCoreControls(float amount, List<InputEventAPI> events) {
        updatePilot();
        if (!canPilot() || shiftDown()) {
            clearTaps();
            return;
        }
        if (events == null) return;
        for (InputEventAPI event : events) {
            if (event.isConsumed() || !event.isKeyDownEvent() || event.isRepeat()
                    || !event.isUnmodified()) continue;
            Direction next = Direction.fromKey(event.getEventValue());
            if (next == null) continue;
            if (next == firstTap && tapRemaining > 0f && cooldown <= 0f) {
                clearTaps();
                pendingDodge = next;
                break;
            }
            firstTap = next;
            tapRemaining = TAP_WINDOW;
        }
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (engine == null || engine.isCombatOver()) return;
        updatePilot();
        if (engine.isPaused()) return;
        tapRemaining = Math.max(0f, tapRemaining - amount);
        cooldown = Math.max(0f, cooldown - amount);
        dodgeRemaining = Math.max(0f, dodgeRemaining - amount);

        boolean forward = keyDown(Keyboard.KEY_W);
        boolean reverse = keyDown(Keyboard.KEY_S);
        boolean left = keyDown(Keyboard.KEY_A);
        boolean right = keyDown(Keyboard.KEY_D);
        boolean boostRequested = canPilot() && shiftDown()
                && (forward != reverse || left != right && mouseAim());
        boolean boosting = boostRequested && dodgeRemaining <= 0f && chargeBoost(amount);
        if (boosting) engine.getCustomData().put(ACTIVE_BOOST, pilot);
        else engine.getCustomData().remove(ACTIVE_BOOST);
        if (!boostRequested) boostLocked = false;
        if (!canPilot() || boostRequested) clearTaps();

        for (ShipAPI ship : engine.getShips()) {
            if (!live(ship) || !supports(ship)) continue;
            boolean releaseCruiseLimit = ship == pilot && (boosting || dodgeRemaining > 0f || pendingDodge != null);
            applyCruise(ship.getMutableStats(), releaseCruiseLimit);
        }
        if (pilot == null) return;
        if (pendingDodge != null) {
            dodge(pendingDodge);
            pendingDodge = null;
        }
        updateFlame(boosting);
    }

    private void updatePilot() {
        if (engine == null) return;
        ShipAPI current = engine.getPlayerShip();
        if (!live(current) || !supports(current)) current = null;
        if (current == pilot) return;
        if (pilot != null) {
            applyCruise(pilot.getMutableStats(), false);
            resetFlame(pilot.getEngineController());
        }
        pilot = current;
        clearTaps();
        cooldown = 0f;
        dodgeRemaining = 0f;
        boostLocked = false;
    }

    private boolean canPilot() {
        if (pilot == null || engine.isPaused() || engine.isUIShowingDialog() || pilot.controlsLocked()
                || pilot.getFluxTracker().isOverloadedOrVenting()) return false;
        CombatUIAPI ui = engine.getCombatUI();
        ShipEngineControllerAPI engines = pilot.getEngineController();
        return (ui == null || !ui.isShowingCommandUI() && !ui.isShowingDeploymentDialog() && !ui.isAutopilotOn())
                && engines != null && !engines.isDisabled() && !engines.isFlamedOut();
    }

    private boolean mouseAim() {
        Object active = pilot.getCustomData().get(MOUSE_AIM);
        if (active instanceof Boolean enabled) return enabled;
        CombatUIAPI ui = engine.getCombatUI();
        return Global.getSettings().isStrafeKeyAToggle()
                ? ui != null && ui.isStrafeToggledOn()
                : Global.getSettings().isAutoTurnMode();
    }

    private static boolean live(ShipAPI ship) {
        return ship != null && ship.isAlive() && !ship.isHulk() && !ship.wasRemoved()
                && !ship.isStationModule() && ship.getParentStation() == null;
    }

    static boolean isBoosting(CombatEngineAPI engine, ShipAPI ship) {
        return !engine.isCombatOver() && engine.getPlayerShip() == ship && engine.getCustomData().get(ACTIVE_BOOST) == ship;
    }

    static boolean supports(ShipAPI ship) {
        if (ship.getHullSpec() == null) return false;
        var hull = ship.getHullSpec();
        return XI.equals(hull.getHullId()) || XI.equals(hull.getBaseHullId())
                || XI.equals(hull.getDParentHullId());
    }

    private static void applyCruise(MutableShipStatsAPI stats, boolean unrestricted) {
        stats.getMaxSpeed().modifyMult(ID, unrestricted ? 1f : CRUISE_SPEED);
        stats.getAcceleration().modifyMult(ID, unrestricted ? 1f : CRUISE_ACCELERATION);
        stats.getMaxTurnRate().modifyMult(ID, unrestricted ? 1f : CRUISE_TURN);
        stats.getTurnAcceleration().modifyMult(ID, unrestricted ? 1f : CRUISE_TURN);
        stats.getZeroFluxSpeedBoost().modifyMult(ID, unrestricted ? 1f : CRUISE_SPEED);
    }

    private void clearTaps() {
        firstTap = null;
        pendingDodge = null;
        tapRemaining = 0f;
    }

    private boolean chargeBoost(float amount) {
        var flux = pilot.getFluxTracker();
        if (flux.getFluxLevel() >= .95f) boostLocked = true;
        if (boostLocked) return false;
        float dissipation = Math.max(0f, pilot.getMutableStats().getFluxDissipation().getModifiedValue());
        float limit = flux.getMaxFlux() * .95f - flux.getCurrFlux();
        float heat = (dissipation + flux.getMaxFlux() * BOOST_FLUX_FRACTION_PER_SECOND) * amount;
        if (heat > 0f && limit > 0f) flux.increaseFlux(Math.min(limit, heat), false);
        return true;
    }

    private void dodge(Direction direction) {
        float axis = pilot.getFacing() + direction.angle;
        double angle = Math.toRadians(axis);
        float x = (float) Math.cos(angle);
        float y = (float) Math.sin(angle);
        Vector2f velocity = pilot.getVelocity();
        float speed = pilot.getMutableStats().getMaxSpeed().getModifiedValue();
        float along = velocity.x * x + velocity.y * y;
        float thrust = Math.max(0f, speed * 1.16f - along);
        velocity.translate(x * thrust, y * thrust);
        dodgeRemaining = DODGE_TIME;
        cooldown = DODGE_COOLDOWN;
    }

    private void updateFlame(boolean boosting) {
        ShipEngineControllerAPI engines = pilot.getEngineController();
        if (engines == null || !boosting) return;
        shiftFlame(engines.getExtendLengthFraction(), .80f);
        shiftFlame(engines.getExtendWidthFraction(), .38f);
        shiftFlame(engines.getExtendGlowFraction(), .32f);
    }

    private void shiftFlame(ValueShifterAPI shifter, float amount) {
        if (shifter != null) shifter.shift(flameKey, shifter.getBase() + amount, .08f, .14f, 1f);
    }

    private void resetFlame(ShipEngineControllerAPI engines) {
        if (engines == null) return;
        for (ValueShifterAPI shifter : new ValueShifterAPI[]{engines.getExtendLengthFraction(),
                engines.getExtendWidthFraction(), engines.getExtendGlowFraction()}) {
            if (shifter != null) shifter.shift(flameKey, shifter.getBase(), 0f, 0f, 0f);
        }
    }

    private static boolean keyDown(int key) {
        return Keyboard.isCreated() && Keyboard.isKeyDown(key);
    }

    private static boolean shiftDown() {
        return keyDown(Keyboard.KEY_LSHIFT) || keyDown(Keyboard.KEY_RSHIFT);
    }

    enum Direction {
        FORWARD(Keyboard.KEY_W, 0f), BACKWARD(Keyboard.KEY_S, 180f),
        LEFT(Keyboard.KEY_A, 90f), RIGHT(Keyboard.KEY_D, -90f);

        final int key;
        final float angle;

        Direction(int key, float angle) {
            this.key = key;
            this.angle = angle;
        }

        static Direction fromKey(int key) {
            for (Direction direction : values()) {
                if (key == direction.key) return direction;
            }
            return null;
        }
    }
}
