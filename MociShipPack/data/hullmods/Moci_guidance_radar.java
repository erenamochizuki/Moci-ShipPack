package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

public class Moci_guidance_radar extends BaseHullMod {
	
	private static final float RANGE_BONUS = 10f;
	private static final float SPEED_BONUS = 10f;
	private static final float DAMAGE_BONUS = 10f;
	
	
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {

		stats.getSensorStrength().modifyFlat(id, 10*(Float) RANGE_BONUS);			//提高雷达范围
		stats.getSightRadiusMod().modifyFlat(id, 10*(Float) RANGE_BONUS);            //战场视野范围
		stats.getMissileWeaponRangeBonus().modifyPercent(id, RANGE_BONUS);	//导弹武器射程		
		stats.getMissileMaxSpeedBonus().modifyPercent(id, SPEED_BONUS);		//导弹最大速度加成
		stats.getMissileAccelerationBonus().modifyPercent(id, SPEED_BONUS);	//导弹加速度
		stats.getMissileMaxTurnRateBonus().modifyPercent(id, SPEED_BONUS);	//导弹最大转向速度
		stats.getMissileTurnAccelerationBonus().modifyPercent(id, SPEED_BONUS);	//导弹转向加速度	
		stats.getMissileWeaponDamageMult().modifyPercent(id, DAMAGE_BONUS);		//导弹类武器伤害
	}
		
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + 10*(int)Math.round(RANGE_BONUS);
		if (index == 1) return "" + 10*(int)Math.round(RANGE_BONUS);
		if (index == 2) return "" + (int)Math.round(SPEED_BONUS)+ "%";
		if (index == 3) return "" + (int)Math.round(DAMAGE_BONUS)+ "%";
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

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_guidance_radar", "tooltip.t01", "大型高精度导弹制导雷达阵列，同步拓展战场侦察能力与导弹引导精度。"), pad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_guidance_radar", "tooltip.t02", "探测强度提高 %s ，战场视野范围扩大 %s 。"),
				opad, new Color[]{good, good},
				String.valueOf(10 * Math.round(RANGE_BONUS)),
				String.valueOf(10 * Math.round(RANGE_BONUS)));
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_guidance_radar", "tooltip.t03", "导弹射程与机动性提高 %s ，导弹伤害提高 %s 。"),
				pad, new Color[]{good, good},
				Math.round(SPEED_BONUS) + "%",
				Math.round(DAMAGE_BONUS) + "%");
	}
}

