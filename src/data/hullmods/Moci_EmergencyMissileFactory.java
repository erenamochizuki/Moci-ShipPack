package data.hullmods;

import java.awt.Color;
import java.util.HashSet;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import org.magiclib.util.MagicIncompatibleHullmods;
import data.scripts.util.Moci_TextLoader;

public class Moci_EmergencyMissileFactory extends BaseHullMod {
    private static final String TEXT_ID = "Moci_emergency_missile_factory";
    public static String DATA_KEY = "emergency_missile_factory_data";
    
    // 不同尺寸导弹的补充周期
    private static final float SMALL_RELOAD_INTERVAL = 10f; // 小型导弹补充周期
    private static final float MEDIUM_RELOAD_INTERVAL = 15f; // 中型导弹补充周期
    private static final float LARGE_RELOAD_INTERVAL = 20f; // 大型导弹补充周期
    
    private static final float MISSILE_AMMO_REDUCTION = 0.4f; // 导弹备弹量减少
    
    // 冲突的船插ID
    public static final Set<String> CONFLICTING_HULLMODS = new HashSet<>();
    static {
        CONFLICTING_HULLMODS.add("missleracks");
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 减少所有导弹武器30%的备弹量
        stats.getMissileAmmoBonus().modifyMult(id, 1f - MISSILE_AMMO_REDUCTION);
        for (String hullmMod : CONFLICTING_HULLMODS) {
            if (stats.getVariant().hasHullMod(hullmMod)) {
                MagicIncompatibleHullmods.removeHullmodWithWarning(stats.getVariant(), hullmMod, spec.getId());
            }
        }
    }
    
    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        if (!ship.isAlive()) return;

        CombatEngineAPI engine = Global.getCombatEngine();
        String key = DATA_KEY + "_" + ship.getId();
        EmergencyMissileFactoryData data = (EmergencyMissileFactoryData)engine.getCustomData().get(key);
        
        if (data == null) {
            data = new EmergencyMissileFactoryData();
            engine.getCustomData().put(key, data);
        }

        // 更新所有间隔计时器
        data.smallInterval.advance(amount);
        data.mediumInterval.advance(amount);
        data.largeInterval.advance(amount);
        
        // 检查小型导弹补充
        if (data.smallInterval.intervalElapsed()) {
            for (WeaponAPI w : ship.getAllWeapons()) {
                if (w.getType() == WeaponAPI.WeaponType.MISSILE && w.usesAmmo() && w.getAmmo() < w.getMaxAmmo() 
                        && isSmallWeapon(w)) {
                    w.setAmmo(w.getAmmo() + 1);
                }
            }
        }
        
        // 检查中型导弹补充
        if (data.mediumInterval.intervalElapsed()) {
            for (WeaponAPI w : ship.getAllWeapons()) {
                if (w.getType() == WeaponAPI.WeaponType.MISSILE && w.usesAmmo() && w.getAmmo() < w.getMaxAmmo() 
                        && isMediumWeapon(w)) {
                    w.setAmmo(w.getAmmo() + 1);
                }
            }
        }
        
        // 检查大型导弹补充
        if (data.largeInterval.intervalElapsed()) {
            for (WeaponAPI w : ship.getAllWeapons()) {
                if (w.getType() == WeaponAPI.WeaponType.MISSILE && w.usesAmmo() && w.getAmmo() < w.getMaxAmmo() 
                        && isLargeWeapon(w)) {
                    w.setAmmo(w.getAmmo() + 1);
                }
            }
        }
    }
    
    // 判断武器尺寸的辅助方法
    private boolean isSmallWeapon(WeaponAPI weapon) {
        return weapon.getSize() == WeaponAPI.WeaponSize.SMALL;
    }
    
    private boolean isMediumWeapon(WeaponAPI weapon) {
        return weapon.getSize() == WeaponAPI.WeaponSize.MEDIUM;
    }
    
    private boolean isLargeWeapon(WeaponAPI weapon) {
        return weapon.getSize() == WeaponAPI.WeaponSize.LARGE;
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

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t01", "腾出部分弹药库空间加装自动化生产线，提供战场上的持续导弹补给。"), pad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t02", "所有导弹武器最大备弹量降低 %s 。"),
                opad, bad, Math.round(MISSILE_AMMO_REDUCTION * 100f) + "%");

        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t03", "导弹自动补弹周期"), Alignment.MID, opad);
        Moci_HullmodTooltip.beginTable(tooltip, width,
                "导弹槽位", 0.35f,
                "补弹周期", 0.35f,
                "单次回复", 0.30f);
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t04", "小型导弹"), Alignment.MID, good, (int) SMALL_RELOAD_INTERVAL + "秒", Alignment.MID, good, Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t05", "+1发"));
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t06", "中型导弹"), Alignment.MID, good, (int) MEDIUM_RELOAD_INTERVAL + "秒", Alignment.MID, good, Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t05", "+1发"));
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t07", "大型导弹"), Alignment.MID, good, (int) LARGE_RELOAD_INTERVAL + "秒", Alignment.MID, good, Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t05", "+1发"));
        tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);

        tooltip.addPara("%s %s %s 。",
                opad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.t08", "不兼容"), Moci_HullmodTooltip.getModName("missleracks", "扩展发射架"));
    }
    
    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if (ship == null) return null;

        if (ship.getVariant().hasHullMod("missleracks"))
                return String.format(Moci_HullmodTooltip.text("Moci_emergency_missile_factory", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName("missleracks", "扩展发射架"));
        return null;
    }
    
    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        if (ship == null) return false;
        
        for (String hullmodId : CONFLICTING_HULLMODS) {
            if (ship.getVariant().getHullMods().contains(hullmodId)) {
                return false;
            }
        }
        return true;
    }

    public static class EmergencyMissileFactoryData {
        IntervalUtil smallInterval = new IntervalUtil(SMALL_RELOAD_INTERVAL, SMALL_RELOAD_INTERVAL);
        IntervalUtil mediumInterval = new IntervalUtil(MEDIUM_RELOAD_INTERVAL, MEDIUM_RELOAD_INTERVAL);
        IntervalUtil largeInterval = new IntervalUtil(LARGE_RELOAD_INTERVAL, LARGE_RELOAD_INTERVAL);
    }
}
