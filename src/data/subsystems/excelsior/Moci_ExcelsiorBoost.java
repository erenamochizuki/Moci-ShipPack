package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;
import data.shipsystems.scripts.phase.Moci_ExcelsiorPhaseStats;

import java.util.ArrayList;
import java.util.List;

/** Shared clock guard for maneuvers and cloak. Only the player ship changes world time. */
public final class Moci_ExcelsiorBoost implements Moci_CombatSink {
    static final int AGILITY_BONUS = 30;
    static final float SHIP_TIME = 1.25f, WORLD_TIME = .75f;
    private static final float AGILITY = 1f + AGILITY_BONUS * .01f;
    private static final String KEY = "moci.excelsior.boost";
    private final CombatEngineAPI engine;
    private final List<ShipAPI> active = new ArrayList<>(2);
    private ShipAPI phaseOwner;
    private String phaseKey;
    private boolean slowed;

    private Moci_ExcelsiorBoost(CombatEngineAPI engine) {
        this.engine = engine;
    }

    private static Moci_ExcelsiorBoost get(CombatEngineAPI engine) {
        Moci_ExcelsiorBoost boost = (Moci_ExcelsiorBoost) engine.getCustomData().get(KEY);
        if (boost == null) {
            boost = new Moci_ExcelsiorBoost(engine);
            engine.getCustomData().put(KEY, boost);
            Moci_CombatBus.register(boost);
        }
        return boost;
    }

    public static void phaseClock(CombatEngineAPI engine, ShipAPI ship, String id, float factor) {
        if (!Moci_CombatBus.owns(engine)) return;
        Moci_ExcelsiorBoost boost = get(engine);
        if (boost.phaseOwner != null && boost.phaseOwner != ship) boost.releasePhase();
        boost.phaseOwner = ship;
        boost.phaseKey = id;
        engine.getTimeMult().modifyMult(id, factor);
    }

    private void releasePhase() {
        if (phaseOwner == null) return;
        engine.getTimeMult().unmodify(phaseKey);
        // A scripted withdrawal bypasses the normal unapply callback. A flagship transfer,
        // on the other hand, must leave the former flagship's local cloak running.
        if (Global.getCombatEngine() == engine && (!phaseOwner.isAlive() || !engine.isEntityInPlay(phaseOwner))
                && phaseOwner.getPhaseCloak() != null
                && phaseOwner.getPhaseCloak().getScript() instanceof Moci_ExcelsiorPhaseStats phase) {
            phase.unapply(phaseOwner.getMutableStats(), phaseKey);
        }
        phaseOwner = null;
        phaseKey = null;
    }

    static Moci_ExcelsiorBoost begin(CombatEngineAPI engine, ShipAPI ship) {
        if (!Moci_CombatBus.owns(engine)) return null;
        Moci_ExcelsiorBoost boost = get(engine);
        if (!boost.active.contains(ship)) {
            boost.active.add(ship);
            apply(ship.getMutableStats());
        }
        boost.syncClock();
        return boost;
    }

    static void apply(MutableShipStatsAPI stats) {
        stats.getMaxSpeed().modifyMult(KEY, AGILITY);
        stats.getAcceleration().modifyMult(KEY, AGILITY);
        stats.getDeceleration().modifyMult(KEY, AGILITY);
        stats.getMaxTurnRate().modifyMult(KEY, AGILITY);
        stats.getTurnAcceleration().modifyMult(KEY, AGILITY);
        stats.getTimeMult().modifyMult(KEY, SHIP_TIME);
    }

    static void clear(MutableShipStatsAPI stats) {
        stats.getMaxSpeed().unmodify(KEY);
        stats.getAcceleration().unmodify(KEY);
        stats.getDeceleration().unmodify(KEY);
        stats.getMaxTurnRate().unmodify(KEY);
        stats.getTurnAcceleration().unmodify(KEY);
        stats.getTimeMult().unmodify(KEY);
    }

    void finish(ShipAPI ship) {
        if (active.remove(ship)) clear(ship.getMutableStats());
        syncClock();
    }

    private void syncClock() {
        boolean slow = !active.isEmpty() && active.contains(engine.getPlayerShip());
        if (slowed == slow) return;
        if (slow) engine.getTimeMult().modifyMult(KEY, WORLD_TIME);
        else engine.getTimeMult().unmodify(KEY);
        slowed = slow;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (phaseOwner != null && (phaseOwner != engine.getPlayerShip() || !phaseOwner.isAlive()
                || !engine.isEntityInPlay(phaseOwner) || phaseOwner.getPhaseCloak() == null
                || !phaseOwner.getPhaseCloak().isActive())) releasePhase();
        if (active.isEmpty()) return;
        // A transferred or withdrawn flagship may no longer get hullmod or subsystem ticks.
        for (int i = active.size() - 1; i >= 0; i--) {
            ShipAPI ship = active.get(i);
            if (!ship.isAlive() || !engine.isEntityInPlay(ship) || ship.isPhased()
                    || !Moci_ExcelsiorManeuvers.maneuvering(ship)) {
                clear(ship.getMutableStats());
                active.remove(i);
            }
        }
        syncClock();
    }

    @Override public boolean owns(CombatEngineAPI engine) { return engine == this.engine; }

    @Override public void close() {
        releasePhase();
        for (ShipAPI ship : active) clear(ship.getMutableStats());
        active.clear();
        syncClock();
        engine.getCustomData().remove(KEY, this);
    }
}
