package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.input.InputEventAPI;

import java.util.ArrayList;
import java.util.List;

/** One world clock per battle. The local stat key is private to each ship's own stat block. */
final class Moci_ExcelsiorBoost extends BaseEveryFrameCombatPlugin {
    private static final String KEY = "moci.excelsior.boost";
    private final CombatEngineAPI engine;
    private final List<ShipAPI> active = new ArrayList<>(2);
    private boolean slowed;

    private Moci_ExcelsiorBoost(CombatEngineAPI engine) {
        this.engine = engine;
    }

    static Moci_ExcelsiorBoost begin(CombatEngineAPI engine, ShipAPI ship) {
        Moci_ExcelsiorBoost boost = (Moci_ExcelsiorBoost) engine.getCustomData().get(KEY);
        if (boost == null) {
            boost = new Moci_ExcelsiorBoost(engine);
            engine.getCustomData().put(KEY, boost);
            engine.addPlugin(boost);
        }
        if (!boost.active.contains(ship)) {
            boost.active.add(ship);
            apply(ship.getMutableStats());
        }
        boost.syncClock();
        return boost;
    }

    static void apply(MutableShipStatsAPI stats) {
        stats.getMaxSpeed().modifyMult(KEY, 1.30f);
        stats.getAcceleration().modifyMult(KEY, 1.30f);
        stats.getDeceleration().modifyMult(KEY, 1.30f);
        stats.getMaxTurnRate().modifyMult(KEY, 1.30f);
        stats.getTurnAcceleration().modifyMult(KEY, 1.30f);
        stats.getTimeMult().modifyMult(KEY, 1.25f);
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
        if (slow) engine.getTimeMult().modifyMult(KEY, .75f);
        else engine.getTimeMult().unmodify(KEY);
        slowed = slow;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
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
}
