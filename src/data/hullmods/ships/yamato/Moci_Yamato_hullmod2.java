/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package data.hullmods.ships.yamato;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.impl.campaign.ids.HullMods;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import org.magiclib.util.MagicIncompatibleHullmods;

import data.scripts.util.Moci_TextLoader;

import java.awt.Color;

/**
 * 波动引擎
 */
public class Moci_Yamato_hullmod2 extends BaseHullMod {
    private static final String TEXT_ID = "Moci_Yamato_hullmod2";

    private static final int MANEUVER_INCREASE = 80;
    private static final int WEAPON_DAMAGE_INCREASE = 30;
    private static final int WEAPON_DAMAGE_INCREASE_S = 50;
    private static final int SUPPLY_PM = 20;
    
    // 允许安装的舰船ID
    private static final String ALLOWED_HULL_ID = "Moci_Yamato";

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getZeroFluxMinimumFluxLevel().modifyFlat(id, -10);

        stats.getAcceleration().modifyPercent(id, MANEUVER_INCREASE);
        stats.getDeceleration().modifyPercent(id, MANEUVER_INCREASE);
        //    stats.getMaxTurnRate().modifyPercent(id, MANEUVER_INCREASE);
        stats.getTurnAcceleration().modifyPercent(id, MANEUVER_INCREASE);
        stats.getMaxSpeed().modifyPercent(id, MANEUVER_INCREASE);
        
        if (!isSMod(stats)) {
            stats.getSuppliesPerMonth().modifyPercent(id, SUPPLY_PM);
            stats.getBallisticWeaponDamageMult().modifyPercent(id, WEAPON_DAMAGE_INCREASE);
            stats.getEnergyWeaponDamageMult().modifyPercent(id, WEAPON_DAMAGE_INCREASE);
            //    stats.getMissileWeaponDamageMult().modifyPercent(id, WEAPON_DAMAGE_INCREASE);
        } else {
            stats.getBallisticWeaponDamageMult().modifyPercent(id, WEAPON_DAMAGE_INCREASE_S);
            stats.getEnergyWeaponDamageMult().modifyPercent(id, WEAPON_DAMAGE_INCREASE_S);
            //    stats.getMissileWeaponDamageMult().modifyPercent(id, WEAPON_DAMAGE_INCREASE_S);
        }
        ShipVariantAPI variant = stats.getVariant();
        if (variant.hasHullMod(HullMods.AUXILIARY_THRUSTERS)) {
            MagicIncompatibleHullmods.removeHullmodWithWarning(stats.getVariant(), HullMods.AUXILIARY_THRUSTERS, spec.getId());
        }
    }

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        if (amount <= 0f || !ship.isAlive()) return;

        // 碰撞后只衰减异常自旋，按本帧实际转速上限判断，保留旋转方向。
        float spin = ship.getAngularVelocity();
        if (Float.isFinite(spin) && Math.abs(spin) > 2f * ship.getMaxTurnRate()) {
            ship.setAngularVelocity(spin * 0.75f);
        }
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        if (index == 0) {
            return MANEUVER_INCREASE + "%";
        }
        if (index == 1) {
            return WEAPON_DAMAGE_INCREASE + "%";
        }
        if (index == 2) {
            return SUPPLY_PM + "%";
        }
        return null;
    }

    @Override
    public String getSModDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        if (index == 0) {
            return WEAPON_DAMAGE_INCREASE_S + "%";
        }
        return null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();
        boolean sMod = ship != null && isSMod(ship);
        int dmg = sMod ? WEAPON_DAMAGE_INCREASE_S : WEAPON_DAMAGE_INCREASE;

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_Yamato_hullmod2", "tooltip.t01", "通过展开卷曲的高维流形释放超光速粒子流，直接向推进器与舰载武器输送高能动力。"), pad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_Yamato_hullmod2", "tooltip.t02", "最高航速、加减速与转向加速度提高 %s ，实弹与能量武器伤害提高 %s 。"),
                opad, new Color[]{good, good}, MANEUVER_INCREASE + "%", dmg + "%");
        if (!sMod) {
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_Yamato_hullmod2", "tooltip.t03", "每月维护补给消耗增加 %s 。"), pad, bad, SUPPLY_PM + "%");
        }
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_Yamato_hullmod2", "tooltip.t04", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara("%s %s %s 。", pad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_Yamato_hullmod2", "tooltip.t05", "禁用"), Moci_HullmodTooltip.text("Moci_Yamato_hullmod2", "tooltip.t06", "零幅能加速"));
        tooltip.addPara("%s %s %s 。", pad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_Yamato_hullmod2", "tooltip.t07", "不兼容"),
                Moci_HullmodTooltip.getModName(HullMods.AUXILIARY_THRUSTERS, "辅助推进器"));
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        if (ship == null) {
            return false;
        }
        
        // 修复D-hull问题：获取基础船体ID
        String hullId = ship.getHullSpec().getDParentHullId();
        if (hullId == null) {
            hullId = ship.getHullSpec().getHullId();
        }
        
        // 检查是否为允许的舰船ID
        return ALLOWED_HULL_ID.equals(hullId);
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if (ship == null) {
            return null;
        }
        
        // 修复D-hull问题：获取基础船体ID
        String hullId = ship.getHullSpec().getDParentHullId();
        if (hullId == null) {
            hullId = ship.getHullSpec().getHullId();
        }
        
        if (!ALLOWED_HULL_ID.equals(hullId)) {
            return Moci_TextLoader.getText(TEXT_ID, "description.unapplicable_yamato_only");
        }
        
        return null;
    }

}
