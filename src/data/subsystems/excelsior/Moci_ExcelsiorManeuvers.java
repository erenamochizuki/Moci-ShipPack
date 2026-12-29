package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import org.json.JSONException;
import org.magiclib.subsystems.MagicSubsystem;
import org.magiclib.subsystems.MagicSubsystemsManager;

import java.awt.Color;
import java.io.IOException;

import static data.subsystems.excelsior.Moci_ExcelsiorPose.Clip;

/** Dual controls share one per-ship pose. No mutable state is stored on the hullmod prototype. */
public final class Moci_ExcelsiorManeuvers extends BaseHullMod {
    private static final String KEY = "moci.excelsior.flight";
    private static final int SIGHT_BONUS = 2000;
    private static final String ROLL_NAME = Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.roll_name", "桶滚");
    private static final String TURN_NAME = Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.turn_name", "响尾蛇机动");
    private static final int ROLL_SECONDS = 1, ROLL_COOLDOWN = 6, TURN_COOLDOWN = 5;
    private static final float TURN_SECONDS = 1.25f;
    // Refit formats the CSV with String.format. Percent signs belong in the arguments.
    private static final String[] HIGHLIGHTS = {
            Moci_ExcelsiorBoost.AGILITY_BONUS + "%",
            Moci_ExcelsiorBoost.SHIP_TIME + "倍",
            Moci_ExcelsiorBoost.WORLD_TIME + "倍"
    };

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        stats.getSightRadiusMod().modifyFlat(id, SIGHT_BONUS);
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        return index >= 0 && index < HIGHLIGHTS.length ? HIGHLIGHTS[index] : null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.t01", "战场视野半径增加 %s 点。"), pad, good, String.valueOf(SIGHT_BONUS));

        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.t02", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.t03", "%s 提供 %s 个特殊的 %s 。"), 5f, new Color[]{hl, hl, hl},  "#",  "2", Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.t04", "子系统"));
        Moci_HullmodTooltip.beginTable(tooltip, width,
                "机动", 0.28f,
                "持续", 0.17f,
                "冷却", 0.15f,
                "特性", 0.40f);
        tooltip.addRow(Alignment.MID, hl, ROLL_NAME,
                Alignment.MID, hl, ROLL_SECONDS + "秒",
                Alignment.MID, hl, ROLL_COOLDOWN + "秒",
                Alignment.MID, good, Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.t05", "无视碰撞体积"));
        tooltip.addRow(Alignment.MID, hl, TURN_NAME,
                Alignment.MID, hl, TURN_SECONDS + "秒",
                Alignment.MID, hl, TURN_COOLDOWN + "秒",
                Alignment.MID, good, Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.t06", "快速掉头180°"));
        tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.t07", "%s %s 期间 %s 。"), opad, new Color[]{hl, hl, bad},  "#", TURN_NAME, Moci_HullmodTooltip.text("Moci_excelsior_maneuvers", "tooltip.t08", "无法开火"));
    }

    public static void load() throws IOException, JSONException {
        Moci_ExcelsiorPose.load();
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        if (ship.getCustomData().get(KEY) instanceof Flight) return;
        Flight flight = new Flight(ship);
        ship.setCustomData(KEY, flight);
        ship.addListener(flight.pilot);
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

    static boolean canAimDuringTurn(ShipAPI ship) {
        return ship.getCustomData().get(KEY) instanceof Flight f && f.active == Clip.COBRA && f.yawReleased;
    }

    static Moci_ExcelsiorFireControl weapons(ShipAPI ship) {
        return ship.getCustomData().get(KEY) instanceof Flight f ? f.pilot.weapons : null;
    }

    public static void beamContact(ShipAPI ship, BeamAPI beam, float x, float y, float dx, float dy) {
        if (ship.getCustomData().get(KEY) instanceof Flight f) {
            f.lights(Global.getCombatEngine()).absorb(beam, x, y, dx, dy);
        }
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
        boolean engines, yawReleased, flip;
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
            // Pick once per Sidewinder. Both paths keep the same controls, cooldown and collision rules.
            flip = clip == Clip.COBRA && Math.random() < .5;
            yawReleased = false;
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
            var frame = flip ? Moci_ExcelsiorPose.flipAt(fraction) : active.at(fraction);
            boolean handoff = false;
            if (active == Clip.COBRA && !yawReleased) {
                boolean complete = fraction >= Moci_ExcelsiorPose.TURN_COMPLETE;
                if (flip) {
                    // The horizontal nose projection changes sign on the first frame past vertical.
                    heading = frame.clip == Clip.COBRA ? initial : (initial + 180f) % 360f;
                } else {
                    float t = Math.max(0f, (fraction - .16f) * (1f / .52f));
                    heading = (initial + 180f * (complete ? 1f : t * t * (3f - 2f * t))) % 360f;
                }
                handoff = complete && ship.getShipAI() != null;
            }
            enforce();
            // Apply the last scripted heading once. Keep the firing lock through the rest of the pose.
            if (handoff) yawReleased = true;
            pose.apply(frame);
        }

        void enforce() {
            ship.blockCommandForOneFrame(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK);
            ship.setRenderEngines(false);
            if (active == Clip.ROLL) {
                ship.setCollisionClass(CollisionClass.NONE);
                return;
            }
            if (!yawReleased) {
                ship.blockCommandForOneFrame(ShipCommand.TURN_LEFT);
                ship.blockCommandForOneFrame(ShipCommand.TURN_RIGHT);
                ship.setAngularVelocity(0f);
                ship.setFacing(heading);
            }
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
            } else if (active == Clip.COBRA && !yawReleased && complete && ship.isAlive()) {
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
