package wolf;

import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;

public final class WolfLimitRelease extends BaseShipSystemScript {
    public static final String ID = "Moci_WolfLimitRelease";

    @Override public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        stats.getMaxSpeed().modifyPercent(id, 25f * effectLevel);
        stats.getAcceleration().modifyPercent(id, 30f * effectLevel);
        stats.getDeceleration().modifyPercent(id, 30f * effectLevel);
        stats.getTurnAcceleration().modifyPercent(id, 20f * effectLevel);
        stats.getMaxTurnRate().modifyPercent(id, 20f * effectLevel);
    }

    @Override public void unapply(MutableShipStatsAPI stats, String id) {
        stats.getMaxSpeed().unmodify(id);
        stats.getAcceleration().unmodify(id);
        stats.getDeceleration().unmodify(id);
        stats.getTurnAcceleration().unmodify(id);
        stats.getMaxTurnRate().unmodify(id);
    }
}
