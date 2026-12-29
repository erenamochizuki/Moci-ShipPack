package data.hullmods;

import java.awt.Color;

import org.lwjgl.util.vector.Vector2f;
import org.magiclib.util.MagicIncompatibleHullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MissileRenderDataAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.impl.hullmods.BaseLogisticsHullMod;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;
import data.shipsystems.scripts.deepdive.Moci_DeepDive;

public class Moci_Electro_Magnetic_Fluid_Control extends BaseLogisticsHullMod {
    private static final String TEXT_ID = "Moci_ElectroMagneticFluidControl";

	// 效果常量
	public static final float SENSOR_PROFILE_MULT = 0f; // 传感器信号乘数
	public static final float CORONA_EFFECT = 0f;
    private static final float PHASE_MOBILITY_MIN_PERCENT = 100f;
    private static final float PHASE_MOBILITY_MAX_PERCENT = 200f;

	// 免疫开关
	public static final boolean ENABLE_COLLISION_IMMUNITY = true; // 碰撞伤害免疫开关
	public static final boolean ENABLE_EXPLOSION_IMMUNITY = true; // 殉爆伤害免疫开关

	// 船插ID，用于监听器检查
	private static final String HULLMOD_ID = "Moci_ElectroMagneticFluidControl";
    private static final String INCOMPATIBLE_HULLMOD_ID = "adaptive_coils";

	@Override
	public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
		if (stats.getVariant() != null && stats.getVariant().hasHullMod(INCOMPATIBLE_HULLMOD_ID)) {
			MagicIncompatibleHullmods.removeHullmodWithWarning(stats.getVariant(), INCOMPATIBLE_HULLMOD_ID, HULLMOD_ID);
		}
		stats.getSensorProfile().modifyMult(id, SENSOR_PROFILE_MULT);
		stats.getDynamic().getStat(Stats.CORONA_EFFECT_MULT).modifyMult(id, CORONA_EFFECT);
		stats.getDynamic().getMod("individual_ship_recovery_mod").modifyFlat(id, 1000.0F); //打捞恢复概率
	}

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        if (ship != null && ship.getVariant() != null
                && ship.getVariant().hasHullMod(INCOMPATIBLE_HULLMOD_ID)) {
            return false;
        }
        return super.isApplicableToShip(ship);
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if (ship != null && ship.getVariant() != null
                && ship.getVariant().hasHullMod(INCOMPATIBLE_HULLMOD_ID)) {
            return String.format(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName(INCOMPATIBLE_HULLMOD_ID, "自适应相位线圈"));
        }
        return super.getUnapplicableReason(ship);
    }

	@Override
	public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
		if (!ship.hasListenerOfClass(CollisionDamageListener.class)) {
			ship.addListener(new CollisionDamageListener());
		}
	}

	@Override
	public void advanceInCombat(ShipAPI ship, float amount) {
		if (ship == null) return;
		
        updatePhaseMobility(ship);
		hideWeaponCovers(ship);
		hideMissileSprites(ship);
		// 同步武器贴图与装甲损伤
		ship.syncWeaponDecalsWithArmorDamage();
	}

    /** 硬幅能占总容量的比例为 0..1；相位期间提供额外正向机动加成。 */
    private void updatePhaseMobility(ShipAPI ship) {
        MutableShipStatsAPI stats = ship.getMutableStats();
        String id = HULLMOD_ID + "_phase_mobility";
        if (!ship.isAlive() || ship.isHulk()
                || !(ship.isPhased() || Moci_DeepDive.isDeepDiveActive(ship))) {
            stats.getMaxSpeed().unmodify(id);
            stats.getAcceleration().unmodify(id);
            stats.getDeceleration().unmodify(id);
            stats.getMaxTurnRate().unmodify(id);
            stats.getTurnAcceleration().unmodify(id);
            return;
        }
        float hardFlux = Math.max(0f, Math.min(1f, ship.getHardFluxLevel()));
        float speedBonus = PHASE_MOBILITY_MIN_PERCENT
                + (PHASE_MOBILITY_MAX_PERCENT - PHASE_MOBILITY_MIN_PERCENT) * hardFlux;
        float mobilityBonus = speedBonus;
        stats.getMaxSpeed().modifyMult(id, 1f + speedBonus / 100f);
        stats.getAcceleration().modifyMult(id, 1f + mobilityBonus / 100f);
        stats.getDeceleration().modifyMult(id, 1f + mobilityBonus / 100f);
        stats.getMaxTurnRate().modifyMult(id, 1f + mobilityBonus / 100f);
        stats.getTurnAcceleration().modifyMult(id, 1f + mobilityBonus / 100f);
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine != null && ship == engine.getPlayerShip()) {
            engine.maintainStatusForPlayerShip(id, "graphics/icons/hullsys/phase_cloak.png",
                    Moci_TextLoader.getText("code_Moci_Electro_Magnetic_Fluid_Control", "t002", "磁流体控制系统"), String.format(Moci_TextLoader.getText("code_Moci_Electro_Magnetic_Fluid_Control", "t003", "最大航速+%.0f%%，机动性+%.0f%%"), speedBonus, mobilityBonus), false);
        }
    }

	/**
	 * 碰撞和殉爆伤害监听器
	 */
	public static class CollisionDamageListener implements DamageTakenModifier {
		@Override
		public String modifyDamageTaken(Object param, CombatEntityAPI target, DamageAPI damage, Vector2f point,
				boolean shieldHit) {

			// 处理殉爆伤害
			if (ENABLE_EXPLOSION_IMMUNITY && param instanceof DamagingProjectileAPI) {
				DamagingProjectileAPI projectile = (DamagingProjectileAPI) param;
				ShipAPI source = projectile.getSource();
				if (source != null) {
					float explosionRadius = DamagingExplosionSpec.getShipExplosionRadius(source);
					if ((projectile.getCollisionRadius() - explosionRadius) == 0) {
						// 殉爆伤害减免
						damage.getModifier().modifyMult(this.getClass().getName() + "_explosion", 0f);
						return Moci_TextLoader.getText(TEXT_ID, "combat.explosion_immunity");
					}
				}
			}

			// 处理碰撞伤害 - 动能伤害且param为null才是碰撞伤害
			if (ENABLE_COLLISION_IMMUNITY && param == null && damage.getType() == DamageType.KINETIC) {
				// 碰撞伤害减免
				damage.getModifier().modifyMult(this.getClass().getName() + "_collision", 0f);
				return Moci_TextLoader.getText(TEXT_ID, "combat.collision_immunity");
			}

			return null;
		}
	}

	private void hideWeaponCovers(ShipAPI ship) {
		if (ship.getLargeHardpointCover() != null) {
			ship.getLargeHardpointCover().setSize(0.0f, 0.0f);
		}
		if (ship.getMediumHardpointCover() != null) {
			ship.getMediumHardpointCover().setSize(0.0f, 0.0f);
		}
		if (ship.getSmallHardpointCover() != null) {
			ship.getSmallHardpointCover().setSize(0.0f, 0.0f);
		}
		if (ship.getLargeTurretCover() != null) {
			ship.getLargeTurretCover().setSize(0.0f, 0.0f);
		}
		if (ship.getMediumTurretCover() != null) {
			ship.getMediumTurretCover().setSize(0.0f, 0.0f);
		}
		if (ship.getSmallTurretCover() != null) {
			ship.getSmallTurretCover().setSize(0.0f, 0.0f);
		}
		
		for (WeaponAPI weapon : ship.getAllWeapons()) {
			if (weapon != null && (weapon.getSlot().isTurret() || weapon.getSlot().isHardpoint())) {
				weapon.ensureClonedSpec();
			}
		}
	}

	private void hideMissileSprites(ShipAPI ship) {
		for (WeaponAPI weapon : ship.getAllWeapons()) {
			if (weapon != null && weapon.getMissileRenderData() != null) {
				for (MissileRenderDataAPI render : weapon.getMissileRenderData()) {
					if (render != null && render.getSprite() != null) {
						render.getSprite().setWidth(0);
						render.getSprite().setHeight(0);
					}
				}
			}
		}
	}

	/**
	 * 是否应该添加描述到工具提示
	 */
	@Override
	public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
		return false;
	}

	/**
	 * 添加描述部分
	 */
	@Override
	public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize, ShipAPI ship, float width,
			boolean isForModSpec) {
		float pad = Moci_HullmodTooltip.PAD;
		float opad = Moci_HullmodTooltip.OPAD;
		Color hl = Misc.getHighlightColor();
		Color good = Misc.getPositiveHighlightColor();
		Color bad = Misc.getNegativeHighlightColor();

		tooltip.addPara(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t01", "利用精密的磁流体控制技术压低舰船的传感器信号特征，并在极端星域环境下提供额外保护。"), pad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t02", "舰船传感器特征降低 %s 。"),
				opad, good, Math.round((1f - SENSOR_PROFILE_MULT) * 100f) + "%");
		tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t03", "特殊效果"), Alignment.MID, opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t04", "%s %s %s 等恒星环境伤害。"),
				pad, new Color[]{hl, good, hl},  "#", Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t05", "完全免疫"), Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t06", "日冕"));
		if (ENABLE_COLLISION_IMMUNITY && ENABLE_EXPLOSION_IMMUNITY) {
			tooltip.addPara(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t07", "%s %s %s 与舰船 %s 伤害，战损后 %s 可打捞。"),
					pad, new Color[]{hl, good, hl, hl, good},  "#", Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t05", "完全免疫"), Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t08", "碰撞"), Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t09", "殉爆"), Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t10", "必定"));
		} else if (ENABLE_COLLISION_IMMUNITY) {
			tooltip.addPara(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t11", "%s %s %s 伤害，战损后 %s 可打捞。"),
					pad, new Color[]{hl, good, hl, good},  "#", Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t05", "完全免疫"), Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t08", "碰撞"), Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t10", "必定"));
		} else if (ENABLE_EXPLOSION_IMMUNITY) {
			tooltip.addPara(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t12", "%s %s 舰船 %s 伤害，战损后 %s 可打捞。"),
					pad, new Color[]{hl, good, hl, good},  "#", Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t05", "完全免疫"), Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t09", "殉爆"), Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t10", "必定"));
		}
		Moci_HullmodTooltip.addPhaseSectionHeading(tooltip, Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t03", "特殊效果"), opad);
		tooltip.addPara(Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t13", "%s 相位或深潜期间，最大航速与机动性额外提高 %s 至 %s (随硬幅能占比线性增长)。"),
				pad, new Color[]{hl, good, good},
				"#",
				Math.round(PHASE_MOBILITY_MIN_PERCENT) + "%",
				Math.round(PHASE_MOBILITY_MAX_PERCENT) + "%");
		tooltip.addPara("%s %s %s 。", opad, new Color[]{hl, bad, hl},
				"#", Moci_HullmodTooltip.text("Moci_ElectroMagneticFluidControl", "tooltip.t14", "不兼容"), Moci_HullmodTooltip.getModName(INCOMPATIBLE_HULLMOD_ID, "自适应相位线圈"));
	}

	/**
	 * 获取S模式描述参数
	 * 
	 * @param index    参数索引
	 * @param hullSize 船体尺寸
	 * @return 格式化后的参数值
	 */
	@Override
	public String getSModDescriptionParam(int index, HullSize hullSize) {
		return null;
	}

	/**
	 * 获取普通模式描述参数
	 * 
	 * @param index    参数索引
	 * @param hullSize 船体尺寸
	 * @return 格式化后的参数值
	 */
	@Override
	public String getDescriptionParam(int index, HullSize hullSize) {
		if (index == 0) {
			// 传感器信号降低百分比
			return Math.round((1f - SENSOR_PROFILE_MULT) * 100f) + "%";
		}
		return null;
	}
}
