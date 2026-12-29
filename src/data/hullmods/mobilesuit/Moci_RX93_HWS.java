package data.hullmods.mobilesuit;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;

import java.awt.Color;

/**
 * RX-93v-2高水准规格强化系统
 * 降低武器和EMP受到的伤害50%
 * 降低舰船最高速度20%和机动性20%
 * 提高舰船20%的幅能上限
 * 降低10%护盾受到的伤害
 * 武器和引擎维修所需要的时间延长至1.35倍
 * 提高舰船35%的部署成本
 */
public class Moci_RX93_HWS extends BaseHullMod {

	public static float WEAPON_DAMAGE_MULT = 0.5f;
	public static float EMP_DAMAGE_MULT = 0.5f;

	// 新增属性常量
	public static float MAX_SPEED_MULT = 0.8f;       // 速度降低20%
	public static float MANEUVER_MULT = 0.8f;        // 机动性降低20%
	public static float FLUX_CAPACITY_MULT = 1.2f;   // 幅能上限增加20%
	public static float SHIELD_DAMAGE_MULT = 0.9f;   // 护盾伤害降低10%
	public static float REPAIR_TIME_MULT = 1.35f;     // 维修时间增加35%
	public static float DEPLOYMENT_COST_MULT = 1.35f; // 部署成本增加35%

	@Override
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		// 原有效果
		stats.getWeaponDamageTakenMult().modifyMult(id, WEAPON_DAMAGE_MULT);
		stats.getEmpDamageTakenMult().modifyMult(id, EMP_DAMAGE_MULT);

		// 新增效果
		stats.getMaxSpeed().modifyMult(id, MAX_SPEED_MULT);
		stats.getAcceleration().modifyMult(id, MANEUVER_MULT);
		stats.getDeceleration().modifyMult(id, MANEUVER_MULT);
		stats.getTurnAcceleration().modifyMult(id, MANEUVER_MULT);
		stats.getMaxTurnRate().modifyMult(id, MANEUVER_MULT);

		stats.getFluxCapacity().modifyMult(id, FLUX_CAPACITY_MULT);
		stats.getShieldDamageTakenMult().modifyMult(id, SHIELD_DAMAGE_MULT);

		stats.getCombatWeaponRepairTimeMult().modifyMult(id, REPAIR_TIME_MULT);
		stats.getCombatEngineRepairTimeMult().modifyMult(id, REPAIR_TIME_MULT);

		// 部署成本增加
		stats.getDynamic().getMod(Stats.DEPLOYMENT_POINTS_MOD).modifyMult(id, DEPLOYMENT_COST_MULT);
	}

	@Override
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int) Math.round((1f - WEAPON_DAMAGE_MULT) * 100f) + "%";
		if (index == 1) return "" + (int) Math.round((1f - EMP_DAMAGE_MULT) * 100f) + "%";
		if (index == 2) return "" + (int) Math.round((1f - MAX_SPEED_MULT) * 100f) + "%";
		if (index == 3) return "" + (int) Math.round((1f - MANEUVER_MULT) * 100f) + "%";
		if (index == 4) return "" + (int) Math.round((FLUX_CAPACITY_MULT - 1f) * 100f) + "%";
		if (index == 5) return "" + (int) Math.round((1f - SHIELD_DAMAGE_MULT) * 100f) + "%";
		if (index == 6) return "" + (int) Math.round((REPAIR_TIME_MULT - 1f) * 100f) + "%";
		if (index == 7) return "" + (int) Math.round((DEPLOYMENT_COST_MULT - 1f) * 100f) + "%";
		if (index == 8) return "" + (int) Math.round((REPAIR_TIME_MULT - 1f) * 100f) + "%";
		return null;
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
		Color hl = Misc.getHighlightColor();
		Color good = Misc.getPositiveHighlightColor();
		Color bad = Misc.getNegativeHighlightColor();

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RX93v2HWS", "tooltip.t01", "为 %s 加装额外的重装甲与武装模块，大幅提高机体的正面作战能力。"), pad, hl,  "RX-93-v2");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RX93v2HWS", "tooltip.t02", "幅能上限提高 %s ，护盾受到的伤害降低 %s 。"),
				opad, new Color[]{good, good},
				Math.round((FLUX_CAPACITY_MULT - 1f) * 100f) + "%",
				Math.round((1f - SHIELD_DAMAGE_MULT) * 100f) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RX93v2HWS", "tooltip.t03", "武器受损降低 %s ，受到的 %s 伤害降低 %s 。"),
				pad, new Color[]{good, hl, good},
				Math.round((1f - WEAPON_DAMAGE_MULT) * 100f) + "%",
				"EMP",
				Math.round((1f - EMP_DAMAGE_MULT) * 100f) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RX93v2HWS", "tooltip.t04", "最高航速与机动性降低 %s 。"),
				pad, bad, Math.round((1f - MAX_SPEED_MULT) * 100f) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RX93v2HWS", "tooltip.t05", "战斗中武器与引擎维修时间延长 %s ，部署点消耗增加 %s 。"),
				pad, new Color[]{bad, bad},
				Math.round((REPAIR_TIME_MULT - 1f) * 100f) + "%",
				Math.round((DEPLOYMENT_COST_MULT - 1f) * 100f) + "%");

		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_RX93v2HWS", "tooltip.t06", "特殊效果"), Alignment.MID, opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RX93v2HWS", "tooltip.t07", "%s 胸部装甲完好时，内置小型导弹工厂持续为胸部导弹补充 %s 。"),
				pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.text("Moci_RX93v2HWS", "tooltip.t08", "备弹"));
	}
}
