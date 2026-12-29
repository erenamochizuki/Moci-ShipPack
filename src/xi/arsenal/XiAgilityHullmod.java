package xi.arsenal;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;

import java.awt.Color;

/** Xi high-mobility baseline. Native thrust, braking, turning and original Mod callbacks remain authoritative. */
public final class XiAgilityHullmod extends BaseHullMod {
    public static final float SPEED=220f, ACCELERATION=260f, DECELERATION=360f,
            TURN_RATE=80f, TURN_ACCELERATION=240f;
    private static final String MODIFIER="xi_arsenal_high_mobility";

    @Override public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        baseline(stats.getMaxSpeed(),SPEED);
        baseline(stats.getAcceleration(),ACCELERATION);
        baseline(stats.getDeceleration(),DECELERATION);
        baseline(stats.getMaxTurnRate(),TURN_RATE);
        baseline(stats.getTurnAcceleration(),TURN_ACCELERATION);
        // Public per-ship framework refit bonuses; never modify the shared captain's skill limits.
        stats.getDynamic().getMod("host.refit.maxVents").modifyFlat(MODIFIER, 20f);
        stats.getDynamic().getMod("host.refit.maxCapacitors").modifyFlat(MODIFIER, 20f);
    }
    private static void baseline(MutableStat stat,float target) {
        // Add the explicit change over its inherited base. Never clear another hullmod or skill modifier.
        stat.modifyFlat(MODIFIER,Math.max(0f,target-stat.getBaseValue()));
    }
    @Override public boolean isApplicableToShip(ShipAPI ship) { return false; }
    @Override public String getUnapplicableReason(ShipAPI ship) {
        return Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.unapplicable", "仅为柯西精神力武装型的固定内置机动底盘");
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

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t01", "柯西精神力武装型专属高机动底盘，兼容其余船插与军官技能加成。"), pad);
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t02", "机动与装配特性"), Alignment.MID, opad);
        Moci_HullmodTooltip.beginTable(tooltip, width,
                "机动参数", 0.34f,
                "常规基准", 0.32f,
                "米氏飞行激活", 0.34f);
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t03", "最高航速"), Alignment.MID, hl,  "220", Alignment.MID, good,  "+220(440)");
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t04", "加速 / 减速"), Alignment.MID, hl,  "260 / 360", Alignment.MID, good, Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t05", "3.2倍 / 3.6倍"));
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t06", "转速 / 转向"), Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t07", "80°/秒 / 240"), Alignment.MID, good, Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t08", "+95 / 3.6倍"));
        tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_RX_105_high_mobility", "tooltip.t09", "%s 机体基础装配点容量为 %s ，幅能耗散通道与幅能电容上限各增加 %s (上限 %s )。"),
                opad, new Color[]{hl, hl, good, good},  "#",  "120",  "20",  "40");
    }
}
