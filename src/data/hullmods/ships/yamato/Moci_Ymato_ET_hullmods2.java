package data.hullmods.ships.yamato;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;

import java.awt.Color;

/**
 * 大和能量转换系统 II（余烬王冠）
 * - 提高舰船20%的幅能容量
 * - 提高舰船20%的幅能耗散
 */
public class Moci_Ymato_ET_hullmods2 extends BaseHullMod {

	// 幅能容量加成
	public static float FLUX_CAPACITY_BONUS = 20f;
	
	// 幅能耗散加成
	public static float FLUX_DISSIPATION_BONUS = 20f;
	
	@Override
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		// 提高幅能容量（乘法计算）
		stats.getFluxCapacity().modifyMult(id, 1f + FLUX_CAPACITY_BONUS * 0.01f);
		
		// 提高幅能耗散（乘法计算）
		stats.getFluxDissipation().modifyMult(id, 1f + FLUX_DISSIPATION_BONUS * 0.01f);
	}

	@Override
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (1f + FLUX_CAPACITY_BONUS * 0.01f);
		if (index == 1) return "" + (1f + FLUX_DISSIPATION_BONUS * 0.01f);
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
		Color good = Misc.getPositiveHighlightColor();

		tooltip.addPara("黑暗宇宙中鲜红的传奇；船坞内突发的波动跃迁使波动引擎与舰体契合度大幅攀升。", pad);
		tooltip.addSectionHeading("船插效果", Alignment.MID, opad);
		tooltip.addPara("- 舰船总幅能容量提高 %s (乘法叠加)。", pad, good, (int) FLUX_CAPACITY_BONUS + "%");
		tooltip.addPara("- 舰船总幅能耗散提高 %s (乘法叠加)。", pad, good, (int) FLUX_DISSIPATION_BONUS + "%");
	}
}
