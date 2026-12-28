package xi.arsenal;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import org.moci.mechlib.api.CombatPresence;

/** Event-fed, battle-local presence count: either side and repeated RX-0 models qualify. */
public final class UnicornNtdResonance {
    private static final CombatPresence RX0 = CombatPresence.of(
            "moci.ntd.rx0.presence", ship -> !ship.wasRemoved() && UnicornNtdStats.supports(ship));

    private UnicornNtdResonance(){ }
    public static void register(ShipAPI ship) {
        if (ship != null && !RX0.contains(ship) && UnicornNtdStats.supports(ship)) RX0.register(ship);
    }
    public static void unregister(ShipAPI ship) {
        if (ship != null) RX0.unregister(ship);
    }
    public static int count(CombatEngineAPI engine){
        return engine == null ? 0 : RX0.count(engine);
    }
}
