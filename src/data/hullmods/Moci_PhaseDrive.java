package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import java.util.HashSet;
import java.util.Set;
import data.scripts.util.Moci_TextLoader;
import org.magiclib.util.MagicIncompatibleHullmods;

public class Moci_PhaseDrive extends BaseHullMod {
    private static final String TEXT_ID = "Moci_PhaseDrive";

    public static float PHASE_COOLDOWN_REDUCTION = 25f;

    private static final Set<String> BLOCKED_HULLMODS = new HashSet<>(1);

    static {
        BLOCKED_HULLMODS.add("adaptive_coils");
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getPhaseCloakCooldownBonus().modifyMult(id, 1f - (PHASE_COOLDOWN_REDUCTION / 100f));
        if (stats == null || stats.getVariant() == null) {
            return;
        }

        for (String tmp : BLOCKED_HULLMODS) {
            if (stats.getVariant().getNonBuiltInHullmods().contains(tmp) && !stats.getVariant().getSMods().contains(tmp)) {
                MagicIncompatibleHullmods.removeHullmodWithWarning(stats.getVariant(), tmp, spec.getId());
            }
        }
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        if (index == 0) {
            return "" + (int) Math.round(PHASE_COOLDOWN_REDUCTION) + "%";
        }
        return null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = 3f;
        tooltip.addPara("相位冷却时间缩短 %s 。",
                pad, Misc.getPositiveHighlightColor(),
                (int) Math.round(PHASE_COOLDOWN_REDUCTION) + "%");
        tooltip.addPara("无法与 %s 同时安装。",
                pad, Misc.getNegativeHighlightColor(),
                Moci_HullmodTooltip.getModName("adaptive_coils", "自适应相位线圈"));
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if ((ship != null) && ship.getVariant().hasHullMod("adaptive_coils")) {
            return "无法与" + Moci_HullmodTooltip.getModName("adaptive_coils", "自适应相位线圈") + "同时安装";
        }
        return super.getUnapplicableReason(ship);
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        if ((ship != null) && ship.getVariant().hasHullMod("adaptive_coils")) {
            return false;
        }
        return super.isApplicableToShip(ship);
    }
}

