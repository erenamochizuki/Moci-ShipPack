package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import org.json.JSONException;
import org.magiclib.subsystems.MagicSubsystem;
import org.magiclib.subsystems.MagicSubsystemsManager;

import java.io.IOException;

import static data.subsystems.excelsior.Moci_ExcelsiorPose.Clip;

/** Dual controls share one per-ship pose. No mutable state is stored on the hullmod prototype. */
public final class Moci_ExcelsiorManeuvers extends BaseHullMod {
    private static final String KEY = "moci.excelsior.flight";
    private static final String ROLL_NAME = "桶滚";
    private static final String TURN_NAME = "响尾蛇机动";
    private static final int ROLL_SECONDS = 1, ROLL_COOLDOWN = 6, TURN_COOLDOWN = 5;
    private static final float TURN_SECONDS = 1.25f;
    // Refit formats the CSV with String.format. Percent signs belong in the arguments.
    private static final String[] HIGHLIGHTS = {
            ROLL_NAME, ROLL_SECONDS + " 秒", ROLL_COOLDOWN + " 秒",
            TURN_NAME, TURN_SECONDS + " 秒", TURN_COOLDOWN + " 秒",
            Moci_ExcelsiorBoost.AGILITY_BONUS + "%", Moci_ExcelsiorBoost.SHIP_TIME + " 倍",
            Moci_ExcelsiorBoost.WORLD_TIME + " 倍"
    };

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        return index >= 0 && index < HIGHLIGHTS.length ? HIGHLIGHTS[index] : null;
    }

    public static void load() throws IOException, JSONException {
        Moci_ExcelsiorPose.load();
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        if (ship.getCustomData().get(KEY) instanceof Flight) return;
        Flight flight = new Flight(ship);
        ship.setCustomData(KEY, flight);
        MagicSubsystemsManager.addSubsystemToShip(ship, flight.roll);
        MagicSubsystemsManager.addSubsystemToShip(ship, flight.turn);
    }

    public static void advanceAI(ShipAPI ship, CombatEngineAPI engine, ShipwideAIFlags flags, ShipAPI target) {
        if (ship.getCustomData().get(KEY) instanceof Flight f) {
            f.pilot.advance(engine, flags, target, f.roll.ready(), f.turn.ready());
        }
    }

    public static boolean maneuvering(ShipAPI ship) {
        return ship.getCustomData().get(KEY) instanceof Flight f && f.active != null;
    }

    public static boolean turning(ShipAPI ship) {
        return ship.getCustomData().get(KEY) instanceof Flight f && f.active == Clip.COBRA;
    }

    static Moci_ExcelsiorFireControl weapons(ShipAPI ship) {
        return ship.getCustomData().get(KEY) instanceof Flight f ? f.pilot.weapons : null;
    }

    public static void railFired(ShipAPI ship, CombatEngineAPI engine, Moci_ExcelsiorBand band) {
        if (ship.getCustomData().get(KEY) instanceof Flight f && ship.isAlive() && !ship.isPhased()) {
            f.lights(engine).fire(band);
        }
    }

    static float rollCooldown(ShipAPI ship) {
        if (!(ship.getCustomData().get(KEY) instanceof Flight f)) return Float.MAX_VALUE;
        return f.roll.isCooldown() ? f.roll.getCooldownDuration() * (1f - f.roll.getStateCompleteRatio()) : 0f;
    }

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        if (!(ship.getCustomData().get(KEY) instanceof Flight f)) return;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused() || amount <= 0f) return;
        if (!ship.isAlive() || ship.isHulk() || !engine.isEntityInPlay(ship)) {
            f.pilot.release();
            f.finish(false);
            return;
        }
        f.lights(engine);
        if (ship.getShipAI() == null) f.pilot.release();
        f.transit.update();
        if (f.active != null) f.enforce();
        else f.pose.cruise(amount);
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) { return false; }

    private static final class Flight {
        final ShipAPI ship;
        final Moci_ExcelsiorPose pose;
        final Moci_ExcelsiorTactics pilot;
        final Moci_ExcelsiorTransit transit;
        final Moci_BarrelRoll roll;
        final Moci_Sidewinder turn;
        Moci_ExcelsiorLights lights;
        Moci_ExcelsiorBoost boost;
        Clip active;
        CollisionClass collision;
        boolean engines;
        float initial, heading;

        Flight(ShipAPI ship) {
            this.ship = ship;
            pose = new Moci_ExcelsiorPose(ship);
            pilot = new Moci_ExcelsiorTactics(ship);
            transit = new Moci_ExcelsiorTransit(ship, pilot);
            roll = new Moci_BarrelRoll(ship, this);
            turn = new Moci_Sidewinder(ship, this);
        }

        Moci_ExcelsiorLights lights(CombatEngineAPI engine) {
            if (lights == null) {
                lights = new Moci_ExcelsiorLights(ship, pose);
                engine.addLayeredRenderingPlugin(lights).getLocation().set(ship.getLocation());
            }
            return lights;
        }

        boolean available() {
            return active == null && ship.isAlive() && !ship.isHulk() && !ship.isPiece()
                    && !ship.isPhased() && !ship.controlsLocked() && !ship.isLanding()
                    && !ship.getFluxTracker().isOverloadedOrVenting()
                    && ship.getCollisionClass() != CollisionClass.NONE
                    && (ship.getPhaseCloak() == null || !ship.getPhaseCloak().isActive())
                    && (ship.getTravelDrive() == null || !ship.getTravelDrive().isActive());
        }

        void start(Clip clip) {
            active = clip;
            initial = heading = ship.getFacing();
            engines = ship.isRenderEngines();
            collision = ship.getCollisionClass();
            pose.begin(clip);
            boost = Moci_ExcelsiorBoost.begin(Global.getCombatEngine(), ship);
            enforce();
            Global.getSoundPlayer().playSound(clip == Clip.ROLL ? "moci_sys_excelsior_roll" : "moci_sys_excelsior_turn",
                    1f, .85f, ship.getLocation(), ship.getVelocity());
        }

        void step(float fraction) {
            if (active == Clip.COBRA) {
                // Lift first, yaw across the high-alpha section, then settle with no change in linear momentum.
                float t = Math.min(1f, Math.max(0f, (fraction - .16f) * (1f / .52f)));
                heading = (initial + 180f * (t * t * (3f - 2f * t))) % 360f;
            }
            enforce();
            pose.apply(active.at(fraction));
        }

        void enforce() {
            ship.blockCommandForOneFrame(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK);
            ship.setRenderEngines(false);
            if (active == Clip.ROLL) {
                ship.setCollisionClass(CollisionClass.NONE);
                return;
            }
            ship.blockCommandForOneFrame(ShipCommand.TURN_LEFT);
            ship.blockCommandForOneFrame(ShipCommand.TURN_RIGHT);
            ship.setAngularVelocity(0f);
            ship.setFacing(heading);
            ship.blockCommandForOneFrame(ShipCommand.FIRE);
            ship.setHoldFireOneFrame(true);
            for (WeaponAPI weapon : ship.getAllWeapons()) {
                if (weapon.isDecorative()) continue;
                weapon.setForceNoFireOneFrame(true);
                if (weapon.isInBurst() || weapon.isFiring()) weapon.stopFiring();
            }
        }

        void finish(boolean complete) {
            if (active == null) {
                pose.restore(); // Death or removal during a passive bank.
                return;
            }
            if (boost != null) boost.finish(ship);
            boost = null;
            if (active == Clip.ROLL && ship.getCollisionClass() == CollisionClass.NONE) {
                ship.setCollisionClass(collision);
            } else if (active == Clip.COBRA && complete && ship.isAlive()) {
                ship.setFacing((initial + 180f) % 360f);
                ship.setAngularVelocity(0f);
            }
            ship.setRenderEngines(engines);
            pose.restore();
            active = null;
        }
    }

    private abstract static class Maneuver extends MagicSubsystem {
        final Flight flight;
        final Clip clip;

        Maneuver(ShipAPI ship, Flight flight, Clip clip) {
            super(ship);
            this.flight = flight;
            this.clip = clip;
        }

        // Reserve the final sim tick for OUT. MagicLib computes effect from elapsed / duration in that state.
        @Override public float getBaseOutDuration() { return 1f / 60f; }
        @Override public float getBaseActiveDuration() { return (clip == Clip.ROLL ? ROLL_SECONDS : TURN_SECONDS) - getBaseOutDuration(); }
        @Override public boolean canActivate() { return flight.available(); }

        @Override public String getExtraInfoText() { return null; }

        @Override public void onActivate() { flight.start(clip); }

        @Override
        public void advance(float amount, boolean paused) {
            if (paused || flight.active != clip) return;
            if (ship.isPhased() || !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship)) {
                flight.finish(false);
                setState(State.COOLDOWN);
                return;
            }
            flight.step(isActive() ? stateInterval.getElapsed() * (clip == Clip.ROLL ? 1f / ROLL_SECONDS : 1f / TURN_SECONDS) : 1f);
        }

        @Override public void onFinished() {
            if (flight.active == clip) flight.finish(true);
        }

        @Override public void onShipDeath() {
            if (flight.active == clip || flight.active == null) flight.finish(false);
        }

        final boolean ready() { return getState() == State.READY && canActivate(); }

        @Override
        public boolean shouldActivateAI(float amount) {
            return ready() && flight.pilot.activate(Global.getCombatEngine(), clip == Clip.ROLL);
        }
    }

    public static final class Moci_BarrelRoll extends Maneuver {
        private Moci_BarrelRoll(ShipAPI ship, Flight flight) { super(ship, flight, Clip.ROLL); }
        @Override public String getDisplayText() { return ROLL_NAME; }
        @Override public int getOrder() { return ORDER_SHIP_UNIQUE + 1; }
        @Override public float getBaseCooldownDuration() { return ROLL_COOLDOWN; }
    }

    public static final class Moci_Sidewinder extends Maneuver {
        private Moci_Sidewinder(ShipAPI ship, Flight flight) { super(ship, flight, Clip.COBRA); }
        @Override public String getDisplayText() { return TURN_NAME; }
        @Override public int getOrder() { return ORDER_SHIP_UNIQUE; }
        @Override public float getBaseCooldownDuration() { return TURN_COOLDOWN; }
    }
}
