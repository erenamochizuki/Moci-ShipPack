package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

public class Moci_SuperLongMagazines extends BaseHullMod {

	public static float AMMO_BONUS = 50f;
	
	//public static float SMOD_AMMO_BONUS = 50f;
	public static float SMOD_REGEN_BONUS = 50f;
	
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		
		stats.getBallisticAmmoBonus().modifyPercent(id, AMMO_BONUS);
		stats.getEnergyAmmoBonus().modifyPercent(id, AMMO_BONUS);
//		stats.getBallisticAmmoBonus().modifyPercent(id, AMMO_BONUS + (sMod ? SMOD_AMMO_BONUS : 0));
//		stats.getEnergyAmmoBonus().modifyPercent(id, AMMO_BONUS + (sMod ? SMOD_AMMO_BONUS : 0));
		
		boolean sMod = isSMod(stats);
		if (sMod) {
			stats.getBallisticAmmoRegenMult().modifyPercent(id, SMOD_REGEN_BONUS);
			stats.getEnergyAmmoRegenMult().modifyPercent(id, SMOD_REGEN_BONUS);
		}
		
	}
	
	public String getSModDescriptionParam(int index, HullSize hullSize) {
		//if (index == 0) return "" + (int) SMOD_AMMO_BONUS + "%";
		if (index == 0) return "" + (int) SMOD_REGEN_BONUS + "%";
		return null;
	}
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int) AMMO_BONUS + "%";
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
		Color good = Misc.getPositiveHighlightColor();

		tooltip.addPara("换装大容量供弹弹仓，大幅拓展有弹药限制的实弹与能量武器续航。", pad);
		tooltip.addSectionHeading("船插效果", Alignment.MID, opad);
		tooltip.addPara("- 实弹武器与能量武器最大备弹量提高 %s 。", pad, good, (int) AMMO_BONUS + "%");
		if (ship != null && isSMod(ship)) {
			tooltip.addPara("- 实弹武器与能量武器备弹回复速度提高 %s 。", pad, good, (int) SMOD_REGEN_BONUS + "%");
		}
	}
}
