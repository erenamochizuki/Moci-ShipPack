package data.hullmods.mobilesuit;

import java.awt.Color;
import java.util.HashSet;
import java.util.Set;

import org.magiclib.util.MagicIncompatibleHullmods;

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
 * 红色彗星 - Red Comet
 * 舰船的最大速度、机动性提高20%，并且总是获得0幅能加速
 */
public class Moci_RedComet extends BaseHullMod {
    private static final String TEXT_ID = "Moci_RedComet";

	public static float SPEED_BONUS = 20f; // 速度加成
	public static float MANEUVER_BONUS = 20f; // 机动性加成
	
	// 不兼容的船插列表
	private static final Set<String> UNAPPLICABLE = new HashSet<>();
	static {
		UNAPPLICABLE.add("safetyoverrides"); // 安全协议超驰
	}
	
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int)Math.round(SPEED_BONUS) + "%";
		if (index == 1) return "" + (int)Math.round(MANEUVER_BONUS) + "%";
		return null;
	}

	@Override
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		// 最大速度提升20%
		stats.getMaxSpeed().modifyPercent(id, SPEED_BONUS);
		
		// 机动性提升20%
		stats.getAcceleration().modifyPercent(id, MANEUVER_BONUS);
		stats.getDeceleration().modifyPercent(id, MANEUVER_BONUS);
		stats.getTurnAcceleration().modifyPercent(id, MANEUVER_BONUS);
		stats.getMaxTurnRate().modifyPercent(id, MANEUVER_BONUS);
		
		// 0幅能加速 - 参考SafetyOverrides的正确实现
		stats.getZeroFluxMinimumFluxLevel().modifyFlat(id, 2f); // set to two, meaning boost is always on
		
		// 检查并移除不兼容的船插
		for (String hullMod : UNAPPLICABLE) {
			if (stats.getVariant().hasHullMod(hullMod)) {
				MagicIncompatibleHullmods.removeHullmodWithWarning(stats.getVariant(), hullMod, spec.getId());
			}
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
		Color bad = Misc.getNegativeHighlightColor();

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t01", "高超的驾驶技术允许驾驶员解锁引擎的最大限制，始终保持在最高战速。"), pad);
		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t02", "王牌特化"), Alignment.MID, opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t03", "%s 最高航速提高 %s ，机动性提高 %s 。"),
				pad, new Color[]{hl, good, good},  "#",
				(int) Math.round(SPEED_BONUS) + "%",
				(int) Math.round(MANEUVER_BONUS) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t04", "%s 任意幅能水平下始终触发 %s 。"), pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t05", "零幅能加速"));
		tooltip.addPara("%s %s %s 。", pad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t06", "不兼容"),
				Moci_HullmodTooltip.getModName("safetyoverrides", "安全协议超驰"));

		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t07", "赤色彗星的传说"), Alignment.MID, opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t08", "那个红色的家伙，速度比我们快 %s ！"), pad, hl, Moci_HullmodTooltip.text("Moci_RedComet", "tooltip.t09", "三倍"));
	}
} 
