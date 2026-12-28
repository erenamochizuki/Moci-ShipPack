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
			return "无法与" + Moci_HullmodTooltip.getModName("advancedoptics", "先进光学器件") + "同时安装";
		if (ship.getVariant().hasHullMod("high_scatter_amp"))
			return "无法与" + Moci_HullmodTooltip.getModName("high_scatter_amp", "高散射增幅器") + "同时安装";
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

		tooltip.addPara("辛达强权的最新科技成果，对全舰幅能系统进行彻底改造使其完全服务于光束武器，其昂贵造价足以武装一整支舰队。该改装曾用于辛达瑞亚之狮的座舰，以象征其威严的光束向这片星域耀武扬威。", pad);
		tooltip.addPara("主动排散速度提高 %s ，光束武器转向速度降低 %s 。",
				opad, new Color[]{good, bad}, Math.round(VENT_BONUS) + "%", Math.round(BEAM_TURN_PENALTY) + "%");
		tooltip.addSectionHeading("特殊效果", Alignment.MID, opad);
		tooltip.addPara("%s 光束武器对护盾造成 %s 的 %s 。",
				pad, new Color[]{hl, good, hl}, "#", "100%", "硬幅能");
		tooltip.addPara("%s %s %s 和 %s 。",
				pad, new Color[]{hl, bad, hl, hl},
				"#", "不兼容",
				Moci_HullmodTooltip.getModName("advancedoptics", "先进光学器件"),
				Moci_HullmodTooltip.getModName("high_scatter_amp", "高散射增幅器"));
	}
}







