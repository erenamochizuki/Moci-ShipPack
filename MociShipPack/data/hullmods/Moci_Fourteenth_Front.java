package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;

public class Moci_Fourteenth_Front extends BaseHullMod {

	/* A Ship of the 14th Domain Battlegroup
	 * well-maintained survivor of the original battlegroup which founded the Hegemony
	 * Sterling example of the Domain Navy's traditional "decisive battle" doctrine
	 * focus on superior armour and firepower on ships of the line to destroy the enemy
	 * - slightly better flux handling
	 * - slightly better armour
	 * - slightly worse speed/maneuver
	 * - 
	 */
	
	//private static final float ARMOR_BONUS_MULT = 1.1f;
	private static final float RANGE_BONUS = 15f;
	private static final float MinARMOR_BONUS = 150f;
	private static final float VENT_BONUS = 25f;
	private static final float CAPACITY_MULT = 1.10f;
	private static final float DISSIPATION_MULT = 1.10f;
	private static final float HANDLING_MULT = 0.90f;
	
	/*private static Map mag = new HashMap();
	static {
		mag.put(HullSize.FIGHTER, 0.0f);
		mag.put(HullSize.FRIGATE, 0.25f);
		mag.put(HullSize.DESTROYER, 0.15f);
		mag.put(HullSize.CRUISER, 0.10f);
		mag.put(HullSize.CAPITAL_SHIP, 0.05f);
	}*/	
	
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		
		stats.getBallisticWeaponRangeBonus().modifyPercent(id, RANGE_BONUS);  //实弹武器射程
		stats.getEnergyWeaponRangeBonus().modifyPercent(id, RANGE_BONUS);  //能量武器射程
		
		stats.getMinArmorFraction().modifyFlat(id, MinARMOR_BONUS);  //最小装甲
		//stats.getMinArmorFraction().modifyMult(id, minArmorMulti);
		
        stats.getVentRateMult().modifyPercent(id, VENT_BONUS);  //V排效率
		
		// 5% better flux stats
		stats.getFluxCapacity().modifyMult(id, CAPACITY_MULT);
		stats.getFluxDissipation().modifyMult(id, DISSIPATION_MULT);
		
		// 8% worse handling
		stats.getMaxSpeed().modifyMult(id, HANDLING_MULT);
		stats.getAcceleration().modifyMult(id, HANDLING_MULT);
		stats.getDeceleration().modifyMult(id, HANDLING_MULT);
		stats.getMaxTurnRate().modifyMult(id, HANDLING_MULT);
		stats.getTurnAcceleration().modifyMult(id, HANDLING_MULT);
	}
	
	public String getDescriptionParam(int index, HullSize hullSize) {
//		if (index == 0) return "" + (int) ((Float) mag.get(HullSize.FRIGATE) * 100f);
//		if (index == 1) return "" + (int) ((Float) mag.get(HullSize.DESTROYER) * 100f);
//		if (index == 2) return "" + (int) ((Float) mag.get(HullSize.CRUISER) * 100f);
//		if (index == 3) return "" + (int) ((Float) mag.get(HullSize.CAPITAL_SHIP) * 100f);
		//if (index == 0) return Misc.getRoundedValue((Float) mag.get(HullSize.FRIGATE) + 1f);
		//if (index == 1) return Misc.getRoundedValue((Float) mag.get(HullSize.DESTROYER) + 1f);
		//if (index == 2) return Misc.getRoundedValue((Float) mag.get(HullSize.CRUISER) + 1f);
		//if (index == 3) return Misc.getRoundedValue((Float) mag.get(HullSize.CAPITAL_SHIP) + 1f);
		if (index == 0) return "" + (int)Math.round(RANGE_BONUS) + "%";
		if (index == 1) return "" + Misc.getRoundedValue(MinARMOR_BONUS);
        if (index == 2) return "" + Math.round(VENT_BONUS) + "%";
		if (index == 3) return "" + (int) Math.round((1f - HANDLING_MULT) * 100f) + "%"; // + Strings.X;
		if (index == 4) return "" + (int) Math.round((CAPACITY_MULT - 1f) * 100f) + "%"; 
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

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_fourteenth_front", "tooltip.t01", "侧重高压持久阵地战的第十四战斗群前线改装，同步升级校射雷达与能源系统。"), pad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_fourteenth_front", "tooltip.t02", "实弹与能量武器射程提高 %s ，主动排散速度提高 %s 。"),
				opad, new Color[]{good, good},
				Math.round(RANGE_BONUS) + "%",
				Math.round(VENT_BONUS) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_fourteenth_front", "tooltip.t03", "幅能容量与幅能耗散提高 %s ，最低有效装甲提高 %s 。"),
				pad, new Color[]{good, good},
				Math.round((CAPACITY_MULT - 1f) * 100f) + "%",
				Misc.getRoundedValue(MinARMOR_BONUS));
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_fourteenth_front", "tooltip.t04", "最高航速与机动性降低 %s 。"),
				pad, bad, Math.round((1f - HANDLING_MULT) * 100f) + "%");
	}

	/*public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + ((Float) mag.get(HullSize.FRIGATE)).intValue();
		if (index == 1) return "" + ((Float) mag.get(Hullize.DESTROYER)).intValue();
		if (index == 2) return "" + ((Float) mag.get(HullSize.CRUISER)).intValue();
		if (index == 3) return "" + ((Float) mag.get(HullSize.CAPITAL_SHIP)).intValue();
		if (index == 4) return "" + (int) ACCELERATION_BONUS;
		//if (index == 5) return "four times";
		if (index == 5) return "4" + Strings.X;
		if (index == 6) return "" + BURN_LEVEL_BONUS;
		return null;
	}*/

}