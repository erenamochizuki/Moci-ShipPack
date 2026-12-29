package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;
import java.util.HashSet;
import java.util.Set;
import org.magiclib.util.MagicIncompatibleHullmods;

public class Moci_PhaseDrive extends BaseHullMod {
    private static final String CLOSE_ID = "Moci_phasedrive_close";
    private static final int CLOSE_RANGE = 400;
    private static final int MAX_BONUS = 50;

    public static float PHASE_COOLDOWN_REDUCTION = 25f;

    private static final Set<String> BLOCKED_HULLMODS = new HashSet<>(1);

    static {
        BLOCKED_HULLMODS.add("adaptive_coils");
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getPhaseCloakCooldownBonus().modifyMult(id, 1f - (PHASE_COOLDOWN_REDUCTION / 100f));
        if (stats.getVariant() == null) {
            return;
        }

        for (String tmp : BLOCKED_HULLMODS) {
            if (stats.getVariant().getNonBuiltInHullmods().contains(tmp) && !stats.getVariant().getSMods().contains(tmp)) {
                MagicIncompatibleHullmods.removeHullmodWithWarning(stats.getVariant(), tmp, spec.getId());
            }
        }
    }

    // Only the closest live enemy ship counts. Measure edge-to-edge distance using both
    // collision radii so touching or overlapping hulls reach the full bonus; compare squared
    // center distance first so out-of-range hulls avoid square roots.
    private static float closeBonus(CombatEngineAPI engine, ShipAPI ship) {
        var center = ship.getLocation();
        float selfRadius = ship.getCollisionRadius();
        float nearestGap = CLOSE_RANGE;
        float querySpan = (CLOSE_RANGE + selfRadius) * 2f;
        var nearby = engine.getShipGrid().getCheckIterator(center, querySpan, querySpan);
        while (nearby.hasNext()) {
            if (!(nearby.next() instanceof ShipAPI other) || other == ship
                    || other.getOwner() == ship.getOwner() || other.getOwner() == 100
                    || other.isFighter() || other.isShuttlePod() || !other.isAlive()
                    || other.isHulk() || other.isExpired() || !engine.isEntityInPlay(other)) continue;
            float dx = other.getLocation().x - center.x, dy = other.getLocation().y - center.y;
            float radii = selfRadius + other.getCollisionRadius();
            float limit = nearestGap + radii;
            float d2 = dx * dx + dy * dy;
            if (d2 >= limit * limit) continue;
            nearestGap = Math.max(0f, (float) Math.sqrt(d2) - radii);
            if (nearestGap <= 0f) break;
        }
        if (nearestGap >= CLOSE_RANGE) return 0f;
        return (MAX_BONUS / 100f) * (1f - nearestGap / CLOSE_RANGE);
    }

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused()) return;
        MutableShipStatsAPI stats = ship.getMutableStats();
        float bonus = ship.isPhased() && ship.isAlive() && engine.isEntityInPlay(ship)
                ? closeBonus(engine, ship) : 0f;
        if (bonus <= 0f) {
            clearCloseBonus(stats);
            return;
        }
        // Native negative phase upkeep consumes fuel. Do not refund it as soft flux.
        stats.getPhaseCloakUpkeepCostBonus().modifyMult(CLOSE_ID, 1f - bonus);
        stats.getMaxSpeed().modifyMult(CLOSE_ID, 1f + bonus);
    }

    /** The cloak can unphase after this frame's hullmod callback. Release both modifiers immediately. */
    public static void clearCloseBonus(MutableShipStatsAPI stats) {
        if (stats.getPhaseCloakUpkeepCostBonus().getMultBonus(CLOSE_ID) == null
                && stats.getMaxSpeed().getMultStatMod(CLOSE_ID) == null) return;
        stats.getPhaseCloakUpkeepCostBonus().unmodifyMult(CLOSE_ID);
        stats.getMaxSpeed().unmodifyMult(CLOSE_ID);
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
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_phasedrive", "tooltip.t01", "相位冷却时间缩短 %s 。"),
                pad, good,
                (int) Math.round(PHASE_COOLDOWN_REDUCTION) + "%");

        Moci_HullmodTooltip.addPhaseSectionHeading(tooltip, Moci_HullmodTooltip.text("Moci_phasedrive", "tooltip.t02", "特殊效果"), opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_phasedrive", "tooltip.t03", "%s 处于敌舰 %s 范围内时，根据与敌舰的距离，相位维持消耗最高降低 %s ，航速最高提高 %s 。"),
                pad, new Color[]{hl, hl, good, good},
                "#", String.valueOf(CLOSE_RANGE), MAX_BONUS + "%", MAX_BONUS + "%");

        tooltip.addPara("%s %s %s 。",
                opad, new Color[]{hl, bad, hl},
                "#", Moci_HullmodTooltip.text("Moci_phasedrive", "tooltip.t04", "不兼容"), Moci_HullmodTooltip.getModName("adaptive_coils", "自适应相位线圈"));
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if ((ship != null) && ship.getVariant().hasHullMod("adaptive_coils")) {
            return String.format(Moci_HullmodTooltip.text("Moci_phasedrive", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName("adaptive_coils", "自适应相位线圈"));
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

