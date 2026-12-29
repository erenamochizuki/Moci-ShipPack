package data.hullmods;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.impl.hullmods.BaseLogisticsHullMod;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

public class Moci_AntiBeamCoating extends BaseLogisticsHullMod {

	public static float CORONA_EFFECT_MULT = 0f; // 日冕效应乘数
	public static float BEAM_DAMAGE_MULT = 0.5f; // 光束伤害降低
	/**
	 * 在飞船创建前应用效果
	 * @param hullSize 船体尺寸
	 * @param stats 可变的飞船状态
	 * @param id 插件ID
	 */
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {

		boolean sMod = isSMod(stats);

		stats.getBeamDamageTakenMult().modifyMult(id, 1-BEAM_DAMAGE_MULT);

		stats.getDynamic().getStat(Stats.CORONA_EFFECT_MULT).modifyMult(id, CORONA_EFFECT_MULT);

		// 内插增益
		if (sMod) {
		}
	}

	/**
	 * 获取S模式描述参数
	 * @param index 参数索引
	 * @param hullSize 船体尺寸
	 * @return 格式化后的参数值
	 */
	public String getSModDescriptionParam(int index, HullSize hullSize) {

		return null;
	}

	/**
	 * 获取普通模式描述参数
	 * @param index 参数索引
	 * @param hullSize 船体尺寸
	 * @return 格式化后的参数值
	 */
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + Math.round(BEAM_DAMAGE_MULT * 100f) + "%"; // 光束抵抗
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

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_antibeamcoating", "tooltip.t01", "在舰船表面涂覆特殊抗光束涂层，使低功率光束难以造成有效伤害，并抵御恒星环境辐射。"), pad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_antibeamcoating", "tooltip.t02", "舰船受到的光束武器伤害降低 %s 。"),
				opad, good, Math.round(BEAM_DAMAGE_MULT * 100f) + "%");
		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_antibeamcoating", "tooltip.t03", "特殊效果"), Alignment.MID, opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_antibeamcoating", "tooltip.t04", "%s %s %s 与太阳风暴等恒星环境伤害。"),
				pad, new Color[]{hl, good, hl},  "#", Moci_HullmodTooltip.text("Moci_antibeamcoating", "tooltip.t05", "完全免疫"), Moci_HullmodTooltip.text("Moci_antibeamcoating", "tooltip.t06", "日冕"));
	}
}