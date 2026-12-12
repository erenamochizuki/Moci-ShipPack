package data.hullmods.combatsquad;

import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import java.util.ArrayList;
import java.util.List;

/** 被指派为僚机时，原舰暂存于星区，不在玩家舰队或货舱里。 */
public final class Moci_StoredWingmen {
    public static final String PREFIX = "moci_combatSquad_removedShip_";

    private Moci_StoredWingmen() {}

    public static List<FleetMemberAPI> snapshot(SectorAPI sector) {
        List<FleetMemberAPI> result = new ArrayList<>();
        for (java.util.Map.Entry<?, ?> entry : sector.getPersistentData().entrySet()) {
            if (entry.getKey() instanceof String key && key.startsWith(PREFIX)
                    && entry.getValue() instanceof FleetMemberAPI member) result.add(member);
        }
        return List.copyOf(result);
    }
}
