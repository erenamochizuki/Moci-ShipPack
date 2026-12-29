package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

public class Moci_legion_VIII extends BaseHullMod {

	// 第八战斗群 - 能量武器与护盾专精型改装
	private static final float ENERGY_RANGE_BONUS = 10f;  // 能量武器射程加成
	private static final float ARMOR_PENALTY = -200f;  // 装甲减少
	private static final float SHIELD_DAMAGE_REDUCTION = 0.2f;  // 护盾伤害减免
	private static final float CAPACITY_MULT = 1.10f;  // 幅能容量
	
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		// 能量武器射程提升
		stats.getEnergyWeaponRangeBonus().modifyPercent(id, ENERGY_RANGE_BONUS);
		
		// 装甲降低
		stats.getArmorBonus().modifyFlat(id, ARMOR_PENALTY);
		
		// 护盾伤害减免
		stats.getShieldDamageTakenMult().modifyMult(id, 1f - SHIELD_DAMAGE_REDUCTION);
		
		// 幅能系统提升
		stats.getFluxCapacity().modifyMult(id, CAPACITY_MULT);
		stats.getFluxDissipation().modifyMult(id, CAPACITY_MULT);
	}
	
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int) Math.round(ENERGY_RANGE_BONUS) + "%";
		if (index == 1) return "" + (int) Math.round((CAPACITY_MULT - 1f) * 100f) + "%";
		if (index == 2) return "" + (int) Math.round(SHIELD_DAMAGE_REDUCTION * 100f) + "%";
		if (index == 3) return "" + (int) Math.round(-ARMOR_PENALTY);
		return null;
	}

	@Override
	public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
		return false;
	}

	@Override
	public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize,
										  ShipAPI ship, float width, boolean isForModSpec) {
		float pad = 3f;
		float opad = 10f;
		Color hl = Misc.getHighlightColor();
		Color good = Misc.getPositiveHighlightColor();
		Color bad = Misc.getNegativeHighlightColor();

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_legion_VIII", "tooltip.t01", "第八战斗群高能反应堆改装规格，专精能量投射与护盾防线。"), pad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_legion_VIII", "tooltip.t02", "能量武器射程提高 %s ，幅能容量与幅能耗散提高 %s 。"),
				opad, new Color[]{good, good},
				(int) Math.round(ENERGY_RANGE_BONUS) + "%",
				(int) Math.round((CAPACITY_MULT - 1f) * 100f) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_legion_VIII", "tooltip.t03", "护盾受到的所有伤害降低 %s ，舰体基础装甲值降低 %s 点。"),
				pad, new Color[]{good, bad},
				(int) Math.round(SHIELD_DAMAGE_REDUCTION * 100f) + "%",
				String.valueOf((int) Math.round(-ARMOR_PENALTY)));
	}
}