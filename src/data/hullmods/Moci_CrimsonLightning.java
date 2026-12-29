package data.hullmods;

import java.awt.Color;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

/**
 * 深红闪电 - Crimson Lightning
 * 舰船的战术系统最大充能、充能速度和冷却时间降低20%
 * 使用战术系统时，舰船装填导弹武器最大弹药量20%的备弹（最少1发）
 */
public class Moci_CrimsonLightning extends BaseHullMod {
    private static final String TEXT_ID = "Moci_CrimsonLightning";

	public static float SYSTEM_BONUS = 20f; // 系统性能加成
	public static float AMMO_RELOAD_PERCENT = 20f; // 弹药装填百分比
	public static float WEAPON_TURN_RATE_BONUS = 10f; // 武器转速加成
	public static float DAMAGE_TAKEN_MULT = 1.2f; // 受伤倍数
	
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) return "" + (int)Math.round(SYSTEM_BONUS) + "%";
		if (index == 1) return "" + (int)Math.round(AMMO_RELOAD_PERCENT) + "%";
		if (index == 2) return "" + (int)Math.round(WEAPON_TURN_RATE_BONUS);
		if (index == 3) return "" + (int)Math.round((DAMAGE_TAKEN_MULT - 1f) * 100f) + "%";
		return null;
	}

	@Override
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		// 战术系统性能提升
		stats.getSystemUsesBonus().modifyPercent(id, SYSTEM_BONUS); // 最大充能提升
		stats.getSystemRegenBonus().modifyPercent(id, SYSTEM_BONUS); // 充能速度提升
		stats.getSystemCooldownBonus().modifyPercent(id, SYSTEM_BONUS); // 冷却时间减少
		
		// 武器转速加成
		stats.getWeaponTurnRateBonus().modifyFlat(id, WEAPON_TURN_RATE_BONUS);
		
		// 受伤倍数增加
		stats.getShieldDamageTakenMult().modifyMult(id, DAMAGE_TAKEN_MULT);
		stats.getArmorDamageTakenMult().modifyMult(id, DAMAGE_TAKEN_MULT);
		stats.getHullDamageTakenMult().modifyMult(id, DAMAGE_TAKEN_MULT);
	}

	@Override
	public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
		ship.addListener(new CrimsonLightningListener(ship));
	}

	public static class CrimsonLightningListener implements AdvanceableListener {
		private final ShipAPI ship;
		private boolean wasSystemActive = false;
		
		public CrimsonLightningListener(ShipAPI ship) {
			this.ship = ship;
		}
		
		@Override
		public void advance(float amount) {
			if (!ship.isAlive() || ship.isHulk() || ship.getSystem() == null) {
				return;
			}
			
			boolean isSystemActive = ship.getSystem().isActive();
			
			// 检测系统激活瞬间
			if (isSystemActive && !wasSystemActive) {
				reloadMissileWeapons();
			}
			
			wasSystemActive = isSystemActive;
		}
		
		/**
		 * 重新装填弹夹武器弹药
		 */
		private void reloadMissileWeapons() {
			// 检查主舰体武器
			reloadAmmoWeaponsForShip(ship);
			
			// 检查子模块武器
			for (ShipAPI module : ship.getChildModulesCopy()) {
				reloadAmmoWeaponsForShip(module);
			}
		}
		
		/**
		 * 为指定舰船重新装填所有弹夹武器（包括内置武器）
		 */
		private void reloadAmmoWeaponsForShip(ShipAPI targetShip) {
			for (WeaponAPI weapon : targetShip.getAllWeapons()) {
				if (weapon.isDecorative()) continue;
				if (!weapon.usesAmmo()) continue; // 只处理使用弹夹的武器
				
				// 计算装填数量：最大弹药量的20%，最少1发
				int maxAmmo = weapon.getMaxAmmo();
				int reloadAmount = Math.max(1, (int)(maxAmmo * AMMO_RELOAD_PERCENT / 100f));
				
				// 装填弹药，不超过最大容量
				int currentAmmo = weapon.getAmmo();
				int newAmmo = Math.min(maxAmmo, currentAmmo + reloadAmount);
				weapon.setAmmo(newAmmo);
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

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_CrimsonLightning", "tooltip.t01", "经由王牌驾驶员的改装，抛弃了多余的防御，全部配置都用来提供更猛烈的火力。"), pad);
		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_CrimsonLightning", "tooltip.t02", "王牌特化"), Alignment.MID, opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_CrimsonLightning", "tooltip.t03", "%s 战术系统最大充能、充能速率提高 %s ，冷却时间缩短 %s 。"),
				pad, new Color[]{hl, good, good},
				"#",
				(int) Math.round(SYSTEM_BONUS) + "%",
				(int) Math.round(SYSTEM_BONUS) + "%");
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_CrimsonLightning", "tooltip.t04", "%s 所有武器转向速度提高 %s 度/秒。"),
				pad, new Color[]{hl, good},  "#", String.valueOf((int) Math.round(WEAPON_TURN_RATE_BONUS)));
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_CrimsonLightning", "tooltip.t05", "%s 护盾、装甲与结构承受的伤害增加 %s 。"),
				pad, new Color[]{hl, bad},  "#", (int) Math.round((DAMAGE_TAKEN_MULT - 1f) * 100f) + "%");

		Moci_HullmodTooltip.addSystemSectionHeading(tooltip, Moci_HullmodTooltip.text("Moci_CrimsonLightning", "tooltip.t06", "战术系统启动时生效"), opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_CrimsonLightning", "tooltip.t07", "%s 为全部有弹药武器回复 %s 最大备弹。"),
				pad, new Color[]{hl, good},
				"#", (int) Math.round(AMMO_RELOAD_PERCENT) + "%");
	}
} 
