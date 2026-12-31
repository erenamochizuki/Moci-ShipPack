package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;
import org.moci.mechlib.api.MechActionAPI;
import org.moci.mechlib.api.MechActionAPI.Action;

/** The two rigs expose intent here. Native hand guns and chest cannons are selected by MechLib. */
public final class MechActions implements MechActionAPI.Driver {
    static final String XI_SABER = "XI_SABER", RIFLE = "XI_RIFLE", MISSILES = "XI_MISSILE",
            NZ_SABER = "NZ_SABER", CHEST = "CHEST", GUARD = "GUARD";
    private static final String KEY = "xi.arsenal.mechActions";
    private final MechActionAPI api;
    private final boolean xi;
    private final Action saber, rifle, missiles, guard;

    public static void install(ShipAPI ship) {
        if (ship == null || ship.getHullSpec() == null || managed(ship)) return;
        var hull = ship.getHullSpec();
        boolean xi = XiRifleIdentity.isXi(ship);
        if (!xi && !"Moci_NZ_666".equals(hull.isDHull() ? hull.getDParentHullId() : hull.getHullId())) return;
        MechActions rig = new MechActions(MechActionAPI.install(ship), xi);
        ship.setCustomData(KEY, rig);
        rig.api.addDriver(rig);
    }

    private MechActions(MechActionAPI api, boolean xi) {
        this.api = api;
        this.xi = xi;
        saber = xi ? api.register(XI_SABER,"ARM_L") : api.register(NZ_SABER);
        rifle = xi ? api.register(RIFLE, "ARM_R") : null;
        missiles = xi ? api.register(MISSILES, "ARM_L","ARM_R","BODY") : null;
        guard = xi ? api.register(GUARD, "ARM_L") : null;
    }

    static boolean managed(ShipAPI ship) {
        return ship != null && ship.getCustomData().get(KEY) instanceof MechActions;
    }
    static boolean allowed(ShipAPI ship, String id) {
        return ship == null || !(ship.getCustomData().get(KEY) instanceof MechActions rig) || rig.api.isGranted(id);
    }
    static boolean owns(ShipAPI ship, String id, String group) {
        return ship != null && ship.getCustomData().get(KEY) instanceof MechActions rig && id.equals(rig.api.owner(group));
    }
    static boolean free(ShipAPI ship, String group) {
        return ship == null || !(ship.getCustomData().get(KEY) instanceof MechActions rig) || rig.api.owner(group) == null;
    }

    @Override public void collect(ShipAPI ship, float dt) {
        Action chest = api.find(CHEST);
        KshatriyaChestCannon cannon = KshatriyaChestCannon.current(ship);
        if (chest != null && cannon != null && cannon.posesArms()) chest.commit();
        if (xi) {
            BeamRifleModes.collect(ship, rifle, dt);
            XiSaber.collect(ship, saber, dt);
            PsychoSalvoCoordinator.collect(ship, missiles);
            // Fallback permission only. Threat selection and shield movement remain on ARM_L.advanceAfter.
            guard.request(0);
        } else KshatriyaSaberCombo.collect(ship, saber, dt);
    }

    @Override public void afterDecision(ShipAPI ship, float dt) {
        if (xi) {
            BeamRifleModes.afterDecision(ship, dt);
            XiSaber.afterDecision(ship, dt);
            PsychoSalvoCoordinator.afterDecision(ship, missiles, dt);
        } else KshatriyaSaberCombo.afterDecision(ship, dt);
    }
}
