package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

/**
 * 超级弹夹船插
 * 基础效果：弹夹容量 +100%，装弹速度 -50%
 * S-Mod效果：额外 +50% 弹夹容量（总共 +150%）
 */
public class Moci_SuperLongMagazines extends BaseHullMod {

	// 基础弹夹容量加成
	public static float AMMO_BONUS = 100f;
	
	// S-Mod额外弹夹容量加成
	public static float SMOD_AMMO_BONUS = 50f;
	
	// 装弹速度惩罚（负值表示降低）
	public static float RELOAD_SPEED_PENALTY = -50f;
	
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		boolean sMod = isSMod(stats);
		
		// 基础弹夹容量加成
		float totalAmmoBonus = AMMO_BONUS;
		if (sMod) {
			totalAmmoBonus += SMOD_AMMO_BONUS;
		}
		
		stats.getBallisticAmmoBonus().modifyPercent(id, totalAmmoBonus);
		stats.getEnergyAmmoBonus().modifyPercent(id, totalAmmoBonus);
		
		// 装弹速度惩罚（对所有情况都生效）
		// 使用 modifyMult 降低装弹速度（弹药回复速度）
		stats.getBallisticAmmoRegenMult().modifyMult(id, 1f + RELOAD_SPEED_PENALTY / 100f);
		stats.getEnergyAmmoRegenMult().modifyMult(id, 1f + RELOAD_SPEED_PENALTY / 100f);
	}
	
	public String getSModDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int) SMOD_AMMO_BONUS + "%";
		return null;
	}
	
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int) AMMO_BONUS + "%";
		if (index == 1) return "" + (int) Math.abs(RELOAD_SPEED_PENALTY) + "%";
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
		boolean sMod = ship != null && isSMod(ship);
		int totalAmmo = (int) (AMMO_BONUS + (sMod ? SMOD_AMMO_BONUS : 0f));

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_SuperLongMagazines", "tooltip.t01", "通过换装巨大的弹仓大幅提高武器备弹量，但装填回复速度也会相应变慢。"), pad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_SuperLongMagazines", "tooltip.t02", "实弹武器与能量武器最大备弹量提高 %s ，备弹回复速度降低 %s 。"),
				opad, new Color[]{good, bad}, totalAmmo + "%", (int) Math.abs(RELOAD_SPEED_PENALTY) + "%");
	}
}
