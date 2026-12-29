package data.hullmods.mobilesuit;

import java.awt.Color;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import data.scripts.util.Moci_TextLoader;

/**
 * BTS - Big Target Slayer
 * 对舰船级别高于自身的舰船造成额外20%伤害
 */
public class Moci_BTS extends BaseHullMod {
    private static final String TEXT_ID = "Moci_BTS";

	public static float DAMAGE_BONUS = 20f; // 对高级目标的伤害加成

	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int)Math.round(DAMAGE_BONUS) + "%";
		return null;
	}

	@Override
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		// 根据舰船级别提供对应的伤害加成
		HullSize currentSize = stats.getVariant().getHullSize();
		
		// 对更高级舰船的伤害加成
		switch (currentSize) {
			case FRIGATE:
				// 护卫舰对驱逐舰、巡洋舰、主力舰的伤害+20%
				stats.getDamageToDestroyers().modifyPercent(id, DAMAGE_BONUS);
				stats.getDamageToCruisers().modifyPercent(id, DAMAGE_BONUS);
				stats.getDamageToCapital().modifyPercent(id, DAMAGE_BONUS);
				break;
			case DESTROYER:
				// 驱逐舰对巡洋舰、主力舰的伤害+20%
				stats.getDamageToCruisers().modifyPercent(id, DAMAGE_BONUS);
				stats.getDamageToCapital().modifyPercent(id, DAMAGE_BONUS);
				break;
			case CRUISER:
				// 巡洋舰对主力舰的伤害+20%
				stats.getDamageToCapital().modifyPercent(id, DAMAGE_BONUS);
				break;
			case CAPITAL_SHIP:
				// 主力舰没有更高级的目标
				break;
		}
	}

    @Override
    public int getDisplaySortOrder() {
        return 200;
    }
	
	
	@Override
	public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
		return false;
	}

	@Override
	public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize, ShipAPI ship, float width, boolean isForModSpec) {
		float pad = Moci_HullmodTooltip.PAD;
		float opad = Moci_HullmodTooltip.OPAD;
		Color hl = Misc.getHighlightColor();
		Color good = Misc.getPositiveHighlightColor();
		Color gray = Misc.getGrayColor();
		String dmg = "+" + (int) Math.round(DAMAGE_BONUS) + "%";

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t01", "经由王牌驾驶员之间的协同作战，机体擅长找到更大机体的弱点并一击毙命。"), pad);
		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t02", "越级伤害加成"), Alignment.MID, opad);
		Moci_HullmodTooltip.beginTable(tooltip, width,
				"自身舰级", 0.30f,
				"生效目标", 0.45f,
				"伤害加成", 0.25f);
		tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t03", "护卫舰"), Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t04", "驱逐 / 巡洋 / 主力"), Alignment.MID, good, dmg);
		tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t05", "驱逐舰"), Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t06", "巡洋 / 主力"), Alignment.MID, good, dmg);
		tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t07", "巡洋舰"), Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t08", "主力舰"), Alignment.MID, good, dmg);
		tooltip.addRow(Alignment.MID, gray, Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t08", "主力舰"), Alignment.MID, gray, Moci_HullmodTooltip.text("Moci_BTS", "tooltip.t09", "无更高级目标"), Alignment.MID, gray,  "0%");
		tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
	}
} 
