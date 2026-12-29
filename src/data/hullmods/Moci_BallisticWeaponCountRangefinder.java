package data.hullmods;

import java.awt.Color;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.WeaponAPI.AIHints;
import com.fs.starfarer.api.combat.WeaponAPI.WeaponSize;
import com.fs.starfarer.api.combat.WeaponAPI.WeaponType;
import com.fs.starfarer.api.combat.listeners.WeaponBaseRangeModifier;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

/**
 * 实弹武器数量射程加成系统
 * 根据实弹武器的数量和尺寸提供射程加成，优化武器配置平衡
 */
public class Moci_BallisticWeaponCountRangefinder extends BaseHullMod {
    private static final String TEXT_ID = "Moci_ballisticweaponcountrangefinder";

	// 大型武器效果：为中小型武器提供射程加成
	public static float LARGE_TO_MEDIUM_BASE = 150f;    // 大型武器对中型武器基础加成
	public static float LARGE_TO_SMALL_BASE = 150f;     // 大型武器对小型武器基础加成
	public static float LARGE_DIMINISH_RATE = 50f;      // 每额外大型武器的衰减值
	
	// 中型武器效果：为大小型武器提供射程加成
	public static float MEDIUM_TO_LARGE_BASE = 50f;     // 中型武器对大型武器基础加成
	public static float MEDIUM_TO_SMALL_BASE = 250f;    // 中型武器对小型武器基础加成
	public static float MEDIUM_DIMINISH_RATE = 50f;     // 每额外中型武器的衰减值
	
	// 小型武器效果：为中大型武器提供射程加成
	public static float SMALL_TO_MEDIUM_BASE = 50f;     // 小型武器对中型武器基础加成
	public static float SMALL_TO_LARGE_BASE = 50f;      // 小型武器对大型武器基础加成
	public static float SMALL_DIMINISH_RATE = 10f;      // 每额外小型武器的衰减值

	/**
	 * 船只创建前的效果应用 - 此模块在此阶段不执行任何操作
	 */
	@Override
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
	}

	/**
	 * 统计指定类型的实弹武器数量
	 * @param ship 目标船只
	 * @return [大型武器数量, 中型武器数量, 小型武器数量]
	 */
	public static int[] countBallisticWeapons(ShipAPI ship) {
		if (ship == null) return new int[]{0, 0, 0};
		
		int largeCount = 0;
		int mediumCount = 0;
		int smallCount = 0;
		
		// 遍历所有武器
		for (WeaponAPI weapon : ship.getAllWeapons()) {
			// 跳过不符合条件的武器
			if (!isValidWeapon(weapon)) continue;
			
			// 统计各尺寸武器数量
			switch (weapon.getSize()) {
			case LARGE:
				largeCount++;
				break;
			case MEDIUM:
				mediumCount++;
				break;
			case SMALL:
				smallCount++;
				break;
			}
		}
		
		return new int[]{largeCount, mediumCount, smallCount};
	}
	
	/**
	 * 检查武器是否符合加成条件
	 * @param weapon 要检查的武器
	 * @return 是否符合条件
	 */
	public static boolean isValidWeapon(WeaponAPI weapon) {
		if (weapon == null || weapon.getSpec() == null) return false;
		
		// 跳过内置武器槽位上的武器
		if (weapon.getSlot() != null && weapon.getSlot().isBuiltIn()) return false;
		
		// 只处理实弹武器，排除导弹、复合、混合武器
		WeaponType mountType = weapon.getSpec().getMountType();
		if (mountType != WeaponType.BALLISTIC) return false;
		
		// 跳过点防武器
		if (weapon.hasAIHint(AIHints.PD)) return false;
		
		return true;
	}

	/**
	 * 船只创建后的效果应用 - 添加射程修改监听器
	 */
	@Override
	public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
		int[] weaponCounts = countBallisticWeapons(ship);
		
		// 如果没有符合条件的武器则不生效
		if (weaponCounts[0] + weaponCounts[1] + weaponCounts[2] == 0) return;
		
		// 为船只添加射程修改监听器
		ship.addListener(new BallisticWeaponCountRangeModifier(weaponCounts[0], weaponCounts[1], weaponCounts[2]));
	}

	/**
	 * 实弹武器数量射程修改器 - 实现武器基础射程修改接口
	 */
	public static class BallisticWeaponCountRangeModifier implements WeaponBaseRangeModifier {
		private final int largeCount, mediumCount, smallCount;
		
		public BallisticWeaponCountRangeModifier(int largeCount, int mediumCount, int smallCount) {
			this.largeCount = largeCount;
			this.mediumCount = mediumCount;
			this.smallCount = smallCount;
		}
		
		/**
		 * 武器基础射程百分比修改 - 此模块不使用百分比修改
		 */
		@Override
		public float getWeaponBaseRangePercentMod(ShipAPI ship, WeaponAPI weapon) {
			return 0;
		}
		
		/**
		 * 武器基础射程倍数修改 - 此模块不使用倍数修改
		 */
		@Override
		public float getWeaponBaseRangeMultMod(ShipAPI ship, WeaponAPI weapon) {
			return 1f;
		}
		
		/**
		 * 武器基础射程固定加成修改 - 核心逻辑实现
		 */
		@Override
		public float getWeaponBaseRangeFlatMod(ShipAPI ship, WeaponAPI weapon) {
			// 只对符合条件的武器生效
			if (!isValidWeapon(weapon)) return 0f;
			
			float bonus = 0f;
			WeaponSize weaponSize = weapon.getSize();
			
			// 根据武器尺寸计算来自其他尺寸武器的加成
			switch (weaponSize) {
			case LARGE:
				// 大型武器受中型和小型武器加成影响
				if (mediumCount > 0) {
					bonus += Math.max(0, MEDIUM_TO_LARGE_BASE - (mediumCount - 1) * MEDIUM_DIMINISH_RATE);
				}
				if (smallCount > 0) {
					bonus += Math.max(0, SMALL_TO_LARGE_BASE - (smallCount - 1) * SMALL_DIMINISH_RATE);
				}
				break;
				
			case MEDIUM:
				// 中型武器受大型和小型武器加成影响
				if (largeCount > 0) {
					bonus += Math.max(0, LARGE_TO_MEDIUM_BASE - (largeCount - 1) * LARGE_DIMINISH_RATE);
				}
				if (smallCount > 0) {
					bonus += Math.max(0, SMALL_TO_MEDIUM_BASE - (smallCount - 1) * SMALL_DIMINISH_RATE);
				}
				break;
				
			case SMALL:
				// 小型武器受大型和中型武器加成影响
				if (largeCount > 0) {
					bonus += Math.max(0, LARGE_TO_SMALL_BASE - (largeCount - 1) * LARGE_DIMINISH_RATE);
				}
				if (mediumCount > 0) {
					bonus += Math.max(0, MEDIUM_TO_SMALL_BASE - (mediumCount - 1) * MEDIUM_DIMINISH_RATE);
				}
				break;
			}
			
			return bonus;
		}
	}

	@Override
	public String getDescriptionParam(int index, HullSize hullSize) {
		return null;
	}
	
	/**
	 * 是否应该将描述添加到工具提示 - 此模块使用自定义描述
	 */
	@Override
	public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
		return false;
	}

	/**
	 * 添加后置描述部分 - 生成详细的工具提示说明
	 */
	@Override
	public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize, ShipAPI ship, float width, boolean isForModSpec) {
		float pad = Moci_HullmodTooltip.PAD;
		float opad = Moci_HullmodTooltip.OPAD;
		Color hl = Misc.getHighlightColor();
		Color good = Misc.getPositiveHighlightColor();
		Color bad = Misc.getNegativeHighlightColor();
		Color gray = Misc.getGrayColor();

		int[] weaponCounts = countBallisticWeapons(ship);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t01", "联动校准不同尺寸 %s 的测距仪以提高基础射程，但武器过多时协同效果会变差(不含点防武器)。"), pad, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t02", "实弹武器"));

		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t03", "跨尺寸射程协同"), Alignment.MID, opad);
		Moci_HullmodTooltip.beginTable(tooltip, width,
				"协同来源", 0.22f,
				"受加成目标", 0.30f,
				"基础射程", 0.24f,
				"超额递减", 0.24f);
		tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t04", "大型实弹"), Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t05", "中/小型"),
				Alignment.MID, good, "+" + (int) LARGE_TO_MEDIUM_BASE,
				Alignment.MID, bad, "-" + (int) LARGE_DIMINISH_RATE + "/门");
		tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t06", "中型实弹"), Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t07", "大型 / 小型"),
				Alignment.MID, good, "+" + (int) MEDIUM_TO_LARGE_BASE + "/+" + (int) MEDIUM_TO_SMALL_BASE,
				Alignment.MID, bad, "-" + (int) MEDIUM_DIMINISH_RATE + "/门");
		tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t08", "小型实弹"), Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t09", "大/中型"),
				Alignment.MID, good, "+" + (int) SMALL_TO_LARGE_BASE,
				Alignment.MID, bad, "-" + (int) SMALL_DIMINISH_RATE + "/门");
		tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t10", "%s 每种尺寸首门提供满额基础加成，同尺寸每多装 1 门按上表递减(最低为 0 )。"),
				opad, new Color[]{hl},  "#");

		if (ship != null) {
			tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t11", "当前装配实测"), Alignment.MID, opad);
			if (weaponCounts[0] + weaponCounts[1] + weaponCounts[2] > 0) {
				int largeBonus = 0;
				int mediumBonus = 0;
				int smallBonus = 0;
				if (weaponCounts[1] > 0) largeBonus += Math.max(0, (int) (MEDIUM_TO_LARGE_BASE - (weaponCounts[1] - 1) * MEDIUM_DIMINISH_RATE));
				if (weaponCounts[2] > 0) largeBonus += Math.max(0, (int) (SMALL_TO_LARGE_BASE - (weaponCounts[2] - 1) * SMALL_DIMINISH_RATE));
				if (weaponCounts[0] > 0) mediumBonus += Math.max(0, (int) (LARGE_TO_MEDIUM_BASE - (weaponCounts[0] - 1) * LARGE_DIMINISH_RATE));
				if (weaponCounts[2] > 0) mediumBonus += Math.max(0, (int) (SMALL_TO_MEDIUM_BASE - (weaponCounts[2] - 1) * SMALL_DIMINISH_RATE));
				if (weaponCounts[0] > 0) smallBonus += Math.max(0, (int) (LARGE_TO_SMALL_BASE - (weaponCounts[0] - 1) * LARGE_DIMINISH_RATE));
				if (weaponCounts[1] > 0) smallBonus += Math.max(0, (int) (MEDIUM_TO_SMALL_BASE - (weaponCounts[1] - 1) * MEDIUM_DIMINISH_RATE));

				Moci_HullmodTooltip.beginTable(tooltip, width,
						"武器尺寸", 0.34f,
						"有效数量", 0.33f,
						"基础射程加成", 0.33f);
				tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t04", "大型实弹"), Alignment.MID, hl, weaponCounts[0] + "门",
						Alignment.MID, largeBonus > 0 ? good : gray, "+" + largeBonus);
				tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t06", "中型实弹"), Alignment.MID, hl, weaponCounts[1] + "门",
						Alignment.MID, mediumBonus > 0 ? good : gray, "+" + mediumBonus);
				tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t08", "小型实弹"), Alignment.MID, hl, weaponCounts[2] + "门",
						Alignment.MID, smallBonus > 0 ? good : gray, "+" + smallBonus);
				tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
			} else {
				tooltip.addPara(Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t12", "%s 当前未装配可参与协同的非点防实弹武器。"), pad, new Color[]{hl},  "#");
			}
		}

		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t13", "适用限制"), Alignment.MID, opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t14", "%s 无法安装于 %s 。"),
				pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t15", "主力舰"));
		tooltip.addPara("%s %s %s 。", pad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.t16", "不兼容"),
				Moci_HullmodTooltip.getModName("Moci_energyweaponcountrangefinder", "能量武器协调系统"));
	}
	
	/**
	 * 获取工具提示宽度
	 */
	@Override
	public float getTooltipWidth() {
		return 420f;
	}
	
	/**
	 * 检查此改装是否适用于指定船只
	 */
	@Override
	public boolean isApplicableToShip(ShipAPI ship) {
		return getUnapplicableReason(ship) == null;
	}
	
	/**
	 * 获取不适用的原因
	 * @param ship 目标船只
	 * @return 不适用原因字符串，如果适用则返回null
	 */
	@Override
	public String getUnapplicableReason(ShipAPI ship) {
		// 检查是否已安装能量版本
		if (ship != null && ship.getVariant().hasHullMod("Moci_energyweaponcountrangefinder")) {
			return String.format(Moci_HullmodTooltip.text("Moci_ballisticweaponcountrangefinder", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName("Moci_energyweaponcountrangefinder", "能量武器协调系统"));
		}
		
		if (ship != null && 
				ship.getHullSize() == HullSize.CAPITAL_SHIP) {
			return Moci_TextLoader.getText(TEXT_ID, "description.unapplicable_capital");
		}
		return null;
	}
}
