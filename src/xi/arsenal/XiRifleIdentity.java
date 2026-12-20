package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;

/** Only the RX-105 owns the Xi rifle controls, scan and execution sequence. */
public final class XiRifleIdentity {
    private XiRifleIdentity() {}

    public static boolean isXi(ShipAPI ship) {
        if (ship == null || ship.getHullSpec() == null) return false;
        var spec = ship.getHullSpec();
        String hull = spec.isDHull() ? spec.getDParentHullId() : spec.getHullId();
        return "Moci_RX_105".equals(hull);
    }
}
