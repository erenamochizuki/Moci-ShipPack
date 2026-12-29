package data.hullmods;

import java.util.HashSet;
import java.util.Set;

import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicIncompatibleHullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

import java.awt.Color;

public class Moci_HighScatterAmp extends BaseHullMod {

	private static final String TEXT_ID = "Moci_HighScatterAmp";
	public static float VENT_BONUS = 25f;
	public static float BEAM_TURN_PENALTY = 25f;
	private static final Set<String> UNAPPLICABLE = new HashSet<>();
	static {
		UNAPPLICABLE.add("advancedoptics");
		UNAPPLICABLE.add("high_scatter_amp");
	}

	@Override
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		stats.getVentRateMult().modifyPercent(id, VENT_BONUS);  //V排效率
		stats.getBeamWeaponTurnRateBonus().modifyMult(id, 1f - BEAM_TURN_PENALTY * 0.01f); //炮塔转速
		for (String hullmMod : UNAPPLICABLE) {
			if (stats.getVariant().hasHullMod(hullmMod)) {
				MagicIncompatibleHullmods.removeHullmodWithWarning(stats.getVariant(), hullmMod, spec.getId());
			}
		}
	}

	@Override
	public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
		if (!ship.hasListenerOfClass(HighScatterAmpDamageDealtMod.class)) {
			ship.addListener(new HighScatterAmpDamageDealtMod(ship));
		}
	}

	public static class HighScatterAmpDamageDealtMod implements DamageDealtModifier {
		protected ShipAPI ship;
		public HighScatterAmpDamageDealtMod(ShipAPI ship) {
			this.ship = ship;
		}

		@Override
		public String modifyDamageDealt(Object param,
								   		CombatEntityAPI target, DamageAPI damage,
								   		Vector2f point, boolean shieldHit) {

			if (!(param instanceof DamagingProjectileAPI) && param instanceof BeamAPI) {
				damage.setForceHardFlux(true);
			}
			return null;
		}
	}

	@Override
	public String getUnapplicableReason(ShipAPI ship) {
		if (ship.getVariant().hasHullMod("advancedoptics"))
			return String.format(Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName("advancedoptics", "先进光学器件"));
		if (ship.getVariant().hasHullMod("high_scatter_amp"))
			return String.format(Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName("high_scatter_amp", "高散射增幅器"));
		return Moci_TextLoader.getText(TEXT_ID, "description.unapplicable_unknown");
	}

	@Override
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int)Math.round(VENT_BONUS) + "%";
		if (index == 1) return "" + (int)Math.round(BEAM_TURN_PENALTY) + "%";
		if (index == 2) return Moci_TextLoader.getText(TEXT_ID, "description.param_hard_flux");
		if (index == 3) return Moci_TextLoader.getText(TEXT_ID, "description.param_advanced_optics");
		if (index == 4) return Moci_TextLoader.getText(TEXT_ID, "description.param_high_scatter_amp");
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

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.t01", "辛达强权围绕重型光束阵列开发的特种供能回路，大幅强化排散效率并将光束冲击完全转化为硬幅能压制。"), pad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.t02", "主动排散速度提高 %s ，光束武器转向速度降低 %s 。"),
				opad, new Color[]{good, bad}, Math.round(VENT_BONUS) + "%", Math.round(BEAM_TURN_PENALTY) + "%");
		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.t03", "特殊效果"), Alignment.MID, opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.t04", "%s 光束武器对护盾造成 %s 的 %s 。"),
				pad, new Color[]{hl, good, hl},  "#",  "100%", Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.t05", "硬幅能"));
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.t06", "%s %s %s 和 %s 。"),
				pad, new Color[]{hl, bad, hl, hl},
				"#", Moci_HullmodTooltip.text("Moci_HighScatterAmp", "tooltip.t07", "不兼容"),
				Moci_HullmodTooltip.getModName("advancedoptics", "先进光学器件"),
				Moci_HullmodTooltip.getModName("high_scatter_amp", "高散射增幅器"));
	}
}







