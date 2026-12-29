package data.hullmods.ships.limarch;

import java.awt.Color;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShieldAPI.ShieldType;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import data.hullmods.Moci_HullmodTooltip;
import data.scripts.campaign.missionplugin.Moci_HuntTheLionMissionPlugin;

/**
 * 狮心王座：猎杀雄狮事件链首都决战线专属内置船插。
 * 保留 0.98 经典硬幅能极化装甲等效护甲与 EMP 减伤机制，并提供双幅能与主动排幅增益。
 */
public class Moci_LionThrone extends BaseHullMod {
    public static final String HULLMOD_ID = "Moci_lion_throne";

    public static final float FLUX_CAPACITY_BONUS = 20f;
    public static final float FLUX_DISSIPATION_BONUS = 20f;
    public static final float VENT_RATE_BONUS = 20f;

    public static final float EFFECTIVE_ARMOR_MAX_BONUS = 50f;
    public static final float EMP_REDUCTION_MAX_PERCENT = 50f;
    public static final float MIN_SHIELDLESS_FLUX_LEVEL = 0.50f;

    private static final Color THRONE_POLARIZED_JITTER = new Color(195, 145, 255, 115);

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 电容与排散器是固定加值，modifyPercent 只会放大裸船数值。
        stats.getFluxCapacity().modifyMult(id, 1f + FLUX_CAPACITY_BONUS * 0.01f);
        stats.getFluxDissipation().modifyMult(id, 1f + FLUX_DISSIPATION_BONUS * 0.01f);
        stats.getVentRateMult().modifyMult(id, 1f + VENT_RATE_BONUS * 0.01f);
    }

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        if (ship == null || !ship.isAlive() || ship.getFluxTracker() == null) {
            return;
        }
        float fluxLevel = Math.max(0f, Math.min(1f, ship.getHardFluxLevel()));
        if (fluxLevel < MIN_SHIELDLESS_FLUX_LEVEL) {
            // 雷达阵列也占用 PHASE 防御槽，按实际盾型和相位舰标记判断。
            ShieldType shieldType = ship.getShield() == null ? ShieldType.NONE : ship.getShield().getType();
            if (shieldType != ShieldType.FRONT && shieldType != ShieldType.OMNI && !ship.getHullSpec().isPhase()) {
                fluxLevel = MIN_SHIELDLESS_FLUX_LEVEL;
            }
        }
        MutableShipStatsAPI stats = ship.getMutableStats();
        stats.getEffectiveArmorBonus().modifyPercent(HULLMOD_ID, EFFECTIVE_ARMOR_MAX_BONUS * fluxLevel);
        stats.getEmpDamageTakenMult().modifyMult(HULLMOD_ID, 1f - EMP_REDUCTION_MAX_PERCENT * 0.01f * fluxLevel);
        if (fluxLevel > 0.75f) {
            float intensity = (fluxLevel - 0.75f) * 4f;
            ship.setJitter(this, THRONE_POLARIZED_JITTER, fluxLevel * intensity, 1, 0f);
        }
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color good = Misc.getPositiveHighlightColor();
        Color hl = Misc.getHighlightColor();

        // 接战和打捞预览也能查看船插，撤离后才会切开封舱。
        if (Global.getSector() != null && Global.getSector().getMemoryWithoutUpdate()
                .getBoolean(Moci_HuntTheLionMissionPlugin.KEY_COMPLETED_CAPITAL)) {
            tooltip.addPara(
                    "该舰舰桥后方的三层核心舱段曾被整体打通，以容纳一套规模远超常规舰载医疗标准的独立维生舱室及其专用供能系统。",
                    pad);
            tooltip.addPara(
                    "为保障这套高负荷设施在海战中持续运转，船坞重铺了全舰的主干散热管路，"
                            + "并在主装甲带内层加装了与硬幅能回路联动的电磁极化衬层。"
                            + "如今原有的封闭维生舱虽已被拆除，这套奢侈的供电冗余与装甲极化系统仍被完整保留了下来。",
                    opad);
        }

        boolean hasFlavor = Global.getSector() != null && Global.getSector().getMemoryWithoutUpdate()
                .getBoolean(Moci_HuntTheLionMissionPlugin.KEY_COMPLETED_CAPITAL);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_lion_throne", "tooltip.t01", "幅能容量提高 %s ，幅能耗散速率提高 %s ，主动排幅速率提高 %s 。"),
                hasFlavor ? opad : pad, new Color[]{good, good, good},
                (int) FLUX_CAPACITY_BONUS + "%",
                (int) FLUX_DISSIPATION_BONUS + "%",
                (int) VENT_RATE_BONUS + "%");

        Moci_HullmodTooltip.addPlayerSectionHeading(tooltip, Moci_HullmodTooltip.text("Moci_lion_throne", "tooltip.t02", "特殊效果"), opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_lion_throne", "tooltip.t03", "%s 基于当前硬幅能水平，仅用于减伤计算的等效装甲最高提高 %s ，所受 EMP 伤害最高降低 %s 。"),
                pad, new Color[]{hl, good, good},  "#",
                (int) EFFECTIVE_ARMOR_MAX_BONUS + "%",
                (int) EMP_REDUCTION_MAX_PERCENT + "%");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_lion_throne", "tooltip.t04", "%s 无护盾与相位系统的舰船保底按 %s 硬幅能计算。"),
                pad, new Color[]{hl, hl},  "#",
                (int) (MIN_SHIELDLESS_FLUX_LEVEL * 100f) + "%");
    }
}
