package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import java.awt.Color;
import java.util.*;

/** Penelope: heavy firepower and beam protection, less agility than Xi. */
public final class PenelopeAgilityHullmod extends BaseHullMod {
    public static final float SPEED = 220f, ACCELERATION = 200f, DECELERATION = 110f,
            TURN_RATE = 40f, TURN_ACCELERATION = 100f;
    public static final String MODIFIER = "penelope_arsenal_high_mobility";
    @Override public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        baseline(stats.getMaxSpeed(), SPEED); baseline(stats.getAcceleration(), ACCELERATION);
        baseline(stats.getDeceleration(), DECELERATION); baseline(stats.getMaxTurnRate(), TURN_RATE);
        baseline(stats.getTurnAcceleration(), TURN_ACCELERATION);
        // Native sustained beams have separate hull/armor and shield damage stats.
        // These do not include discrete BALLISTIC_AS_BEAM rifle bolts.
        stats.getBeamDamageTakenMult().modifyMult(PenelopeBeamResistance.MODIFIER, PenelopeBeamResistance.DAMAGE_MULTIPLIER);
        stats.getBeamShieldDamageTakenMult().modifyMult(PenelopeBeamResistance.MODIFIER, PenelopeBeamResistance.DAMAGE_MULTIPLIER);
    }
    @Override public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        PenelopeBeamResistance.attach(ship);
    }
    @Override public void applyEffectsAfterShipAddedToCombatEngine(ShipAPI ship, String id) {
        PenelopeBeamResistance.ensureGlobalRouter(Global.getCombatEngine());
    }
    private static void baseline(MutableStat stat, float target) {
        // The owned target may be below the inherited hull base (notably turn rate).
        // Preserve every other hullmod/skill modifier rather than clamping away a nerf.
        stat.modifyFlat(MODIFIER, target - stat.getBaseValue());
    }
    @Override public boolean isApplicableToShip(ShipAPI ship) { return false; }
    @Override public String getUnapplicableReason(ShipAPI ship) { return "佩涅罗佩精神力武装型的固定机动与光束防护组件"; }
    @Override public String getDescriptionParam(int index, ShipAPI.HullSize size) {
        return index == 0 ? "35%" : null;
    }
    @Override public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize size, ShipAPI ship, boolean forSpec) {
        return false;
    }
    @Override public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize size,
                                                    ShipAPI ship, float width, boolean forSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara("佩涅罗佩专属重装机动与光束防护底盘，侧重持续火力压制，兼容其余船插与技能。", pad);
        tooltip.addSectionHeading("底盘与米飞机动", Alignment.MID, opad);
        Moci_HullmodTooltip.beginTable(tooltip, width,
                "机动参数", 0.34f,
                "基础基准", 0.32f,
                "米飞开启", 0.34f);
        tooltip.addRow(Alignment.MID, hl, "最高航速", Alignment.MID, hl, "220", Alignment.MID, good, "+170(390)");
        tooltip.addRow(Alignment.MID, hl, "加速 / 减速", Alignment.MID, hl, "200 / 110", Alignment.MID, good, "1.5倍 / 1.08倍");
        tooltip.addRow(Alignment.MID, hl, "转速 / 转向", Alignment.MID, hl, "40°/秒 / 100", Alignment.MID, good, "+15 / 1.2倍");
        tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
        tooltip.addPara("%s 原生照射光束与离散光束弹伤害额外降低 %s 。", opad, new Color[]{hl, good}, "#", "35%");
        tooltip.addPara("%s 双臂米加粒子炮与 %s 枚导弹三波齐射侧重持续火力，回转与急停 %s 柯西。",
                pad, new Color[]{hl, hl, bad}, "#", "64", "弱于");
    }
    public static boolean isPenelope(ShipHullSpecAPI spec) {
        if (spec == null) return false;
        Set<ShipHullSpecAPI> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<ShipHullSpecAPI> queue = new ArrayDeque<>(); queue.add(spec);
        for (int count = 0; count < 8 && !queue.isEmpty(); count++) {
            ShipHullSpecAPI current = queue.removeFirst(); if (!seen.add(current)) continue;
            if (id(current.getHullId()) || id(current.getBaseHullId()) || id(current.getDParentHullId())) return true;
            ShipHullSpecAPI base = current.getBaseHull(), parent = current.getDParentHull();
            if (base != null && !seen.contains(base)) queue.addLast(base);
            if (parent != null && !seen.contains(parent)) queue.addLast(parent);
        }
        return false;
    }
    private static boolean id(String id) { return "Moci_RX_104FF".equals(id); }
}
