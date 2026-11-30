package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;

/** Ordinary Xi stances. The DSK skin owns its separate pose and AI paths. */
public final class XiRifleIdentity {
    private XiRifleIdentity() {}

    public static boolean isXi(ShipAPI ship) {
        if (ship == null || ship.getHullSpec() == null) return false;
        String hull = ship.getHullSpec().getHullId();
        return "Moci_RX_105".equals(hull) || "Moci_RX_105_framework_arsenal".equals(hull);
    }
}
