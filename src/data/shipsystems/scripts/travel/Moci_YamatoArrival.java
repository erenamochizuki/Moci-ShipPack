package data.shipsystems.scripts.travel;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;

/** The native deployment drive starts one arrival per ship. Retreat still uses its mass drive. */
public final class Moci_YamatoArrival extends Moci_MassDrive {
    private static final String USED = "moci.yamato.arrival.used";
    static final String CURRENT = "moci.yamato.arrival.current";

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        if (!(stats.getEntity() instanceof ShipAPI ship)) return;
        if (ship.isRetreating() || !isYamato(ship)) {
            if (ship.getCustomData().get(CURRENT) instanceof Moci_YamatoArrivalPass arrival) arrival.cancel();
            super.apply(stats, id, state, effectLevel);
            return;
        }
        if (state != State.IN && state != State.ACTIVE || !ship.isAlive() || ship.getParentStation() != null) return;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused() || ship.getCustomData().containsKey(USED)) return;
        ship.setCustomData(USED, true);
        Moci_YamatoArrivalPass arrival = new Moci_YamatoArrivalPass(ship, engine);
        ship.setCustomData(CURRENT, arrival);
        engine.addLayeredRenderingPlugin(arrival).getLocation().set(ship.getLocation());
    }

    private static boolean isYamato(ShipAPI ship) {
        return "Moci_Yamato".equals(ship.getHullSpec().getHullId())
                || "Moci_Yamato".equals(ship.getHullSpec().getBaseHullId());
    }
}
