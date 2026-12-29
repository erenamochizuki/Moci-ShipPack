package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ShieldAPI.ShieldType;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.StatBonus;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;

public class Moci_radical_modification
	
 extends BaseHullMod {
	 
	private static final float SHIELD_BONUS = 30f;
	private static final float FLUX_BONUS = 30f;
	private static final float SPEED_BONUS = 10f;
	 
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		stats.getArmorBonus().modifyPercent(id, -1*(Float) SHIELD_BONUS); 			//装甲值
		stats.getHullBonus().modifyPercent(id, -1*(Float) SHIELD_BONUS);			//耐久,结构
		stats.getShieldDamageTakenMult().modifyPercent(id, SHIELD_BONUS);			//护盾承受伤害系数		
		stats.getFluxCapacity().modifyPercent(id, FLUX_BONUS);					    //Flux总量
		stats.getFluxDissipation().modifyPercent(id, FLUX_BONUS);					//Flux消退速率	
		stats.getMaxSpeed().modifyPercent(id, 1*(Float) SPEED_BONUS);				//最大速度
		stats.getAcceleration().modifyPercent(id, 3*(Float) SPEED_BONUS);			//加速度
		stats.getDeceleration().modifyPercent(id, 3*(Float) SPEED_BONUS);			//减速
		stats.getTurnAcceleration().modifyPercent(id, 3*(Float) SPEED_BONUS);		//转向加速度
		stats.getMaxTurnRate().modifyPercent(id, 3*(Float) SPEED_BONUS);			//最大转向速率		
	}

	
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int)Math.round(SHIELD_BONUS) + "%";
		if (index == 1) return "" + (int)Math.round(SHIELD_BONUS)+ "%";
		if (index == 2) return "" + (int)Math.round(FLUX_BONUS)+ "%";
		if (index == 3) return "" + 3*(int)Math.round(SPEED_BONUS)+ "%";
		if (index == 4) return "" + (int)Math.round(SPEED_BONUS)+ "%";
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

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_radical_modification", "tooltip.t01", "拆除大量装甲与保护结构以增设能源管线并减重，换取更高的幅能与机动。"), pad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_radical_modification", "tooltip.t02", "幅能容量与幅能耗散提高 %s 。"), opad, good, Math.round(FLUX_BONUS) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_radical_modification", "tooltip.t03", "最高航速提高 %s ，加减速与转向机动性提高 %s 。"),
				pad, new Color[]{good, good},
				Math.round(SPEED_BONUS) + "%",
				Math.round(3f * SPEED_BONUS) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_radical_modification", "tooltip.t04", "船体结构与装甲值降低 %s ，护盾受到的伤害增加 %s 。"),
				pad, new Color[]{bad, bad},
				Math.round(SHIELD_BONUS) + "%",
				Math.round(SHIELD_BONUS) + "%");
	}
	

}








