package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.SpecialItemData;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import org.magiclib.util.MagicIncompatibleHullmods;
import data.scripts.util.Moci_TextLoader;

import java.awt.Color;

/**
 * 装甲转结构系统
 * 将舰船的装甲值降低为0，并按舰级将装甲转换为结构值。
 */
public class Moci_ArmorToHull extends BaseHullMod {
    private static final String TEXT_ID = "Moci_armor_to_hull";
    
    // 不同舰级的装甲转结构比例
    private static final float CAPITAL_ARMOR_TO_HULL_RATIO = 25f;
    private static final float CRUISER_ARMOR_TO_HULL_RATIO = 20f;
    private static final float DESTROYER_ARMOR_TO_HULL_RATIO = 15f;
    private static final float FRIGATE_ARMOR_TO_HULL_RATIO = 10f;

    // 受损装甲时的转换比例
    private static final float CAPITAL_ARMOR_TO_HULL_RATIO_DAMAGED = 20f;
    private static final float CRUISER_ARMOR_TO_HULL_RATIO_DAMAGED = 16f;
    private static final float DESTROYER_ARMOR_TO_HULL_RATIO_DAMAGED = 12f;
    private static final float FRIGATE_ARMOR_TO_HULL_RATIO_DAMAGED = 8f;
    
    // 装甲削减倍率（直接设为0）
    private static final float ARMOR_MULT = 0f;

    private float getArmorToHullRatio(HullSize hullSize, boolean hasDamagedArmor) {
        switch (hullSize) {
            case CAPITAL_SHIP:
                return hasDamagedArmor ? CAPITAL_ARMOR_TO_HULL_RATIO_DAMAGED : CAPITAL_ARMOR_TO_HULL_RATIO;
            case CRUISER:
                return hasDamagedArmor ? CRUISER_ARMOR_TO_HULL_RATIO_DAMAGED : CRUISER_ARMOR_TO_HULL_RATIO;
            case DESTROYER:
                return hasDamagedArmor ? DESTROYER_ARMOR_TO_HULL_RATIO_DAMAGED : DESTROYER_ARMOR_TO_HULL_RATIO;
            case FRIGATE:
            case FIGHTER:
            default:
                return hasDamagedArmor ? FRIGATE_ARMOR_TO_HULL_RATIO_DAMAGED : FRIGATE_ARMOR_TO_HULL_RATIO;
        }
    }

    private String getArmorToHullRatioSummary(boolean hasDamagedArmor) {
        float frigateRatio = getArmorToHullRatio(HullSize.FRIGATE, hasDamagedArmor);
        float destroyerRatio = getArmorToHullRatio(HullSize.DESTROYER, hasDamagedArmor);
        float cruiserRatio = getArmorToHullRatio(HullSize.CRUISER, hasDamagedArmor);
        float capitalRatio = getArmorToHullRatio(HullSize.CAPITAL_SHIP, hasDamagedArmor);
        return String.format("%.0f/%.0f/%.0f/%.0f", frigateRatio, destroyerRatio, cruiserRatio, capitalRatio);
    }
    
    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        ShipVariantAPI variant = stats.getVariant();
        
        // 检查并移除冲突的船插（使用MagicLib自动移除）
        if (variant.hasHullMod("armoredweapons")) {
            MagicIncompatibleHullmods.removeHullmodWithWarning(variant, "armoredweapons", spec.getId());
        }
        if (variant.hasHullMod("heavyarmor")) {
            MagicIncompatibleHullmods.removeHullmodWithWarning(variant, "heavyarmor", spec.getId());
        }
        
        // 获取舰船规格中的基础装甲值
        float baseArmor = variant.getHullSpec().getArmorRating();
        
        // 检查是否有受损装甲，决定转换比例
        boolean hasDamagedArmor = variant.hasHullMod("comp_armor");
        float ratio = getArmorToHullRatio(hullSize, hasDamagedArmor);
        
        // 计算转换后的结构加成
        float hullBonus = baseArmor * ratio;
        
        // 将装甲值降低为0
        stats.getArmorBonus().modifyMult(id, ARMOR_MULT);
        
        // 增加结构值
        stats.getHullBonus().modifyFlat(id, hullBonus);
    }
    
    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return !ship.getVariant().hasHullMod("ablative_armor") &&
               !ship.getVariant().hasHullMod("armoredweapons") &&
               !ship.getVariant().hasHullMod("heavyarmor") &&
               !ship.getVariant().hasHullMod("Moci_LivingShip");
    }

    @Override
    public CargoStackAPI getRequiredItem() {
        return Global.getSettings().createCargoStack(CargoAPI.CargoItemType.SPECIAL,
                new SpecialItemData("Moci_vortexcore_Inactivation", null), null);
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if (ship.getVariant().hasHullMod("ablative_armor")) {
            return String.format(Moci_HullmodTooltip.text(TEXT_ID, "tooltip.unapplicable_equipped", "无法安装在配备 %s 的舰船上"),
                    Moci_HullmodTooltip.getModName("ablative_armor", "烧蚀装甲"));
        }
        if (ship.getVariant().hasHullMod("Moci_LivingShip")) {
            return Moci_HullmodTooltip.text(TEXT_ID, "description.unapplicable_living", "无法安装在活体舰船上");
        }
        if (ship.getVariant().hasHullMod("heavyarmor")) {
            return String.format(Moci_HullmodTooltip.text(TEXT_ID, "tooltip.unapplicable_conflict", "无法与 %s 同时安装"),
                    Moci_HullmodTooltip.getModName("heavyarmor", "重型装甲"));
        }
        if (ship.getVariant().hasHullMod("armoredweapons")) {
            return String.format(Moci_HullmodTooltip.text(TEXT_ID, "tooltip.unapplicable_conflict", "无法与 %s 同时安装"),
                    Moci_HullmodTooltip.getModName("armoredweapons", "炮塔装甲"));
        }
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

        tooltip.addPara(Moci_HullmodTooltip.text(TEXT_ID,  "tooltip.intro",
                "借鉴虚空生物钙质甲壳的再生机理，拆除常规外层装甲并填充高韧性多孔骨骼结构以大幅提高船体承受上限。"), pad);

        Moci_HullmodTooltip.addWarningHeading(tooltip,
                Moci_HullmodTooltip.text(TEXT_ID, "tooltip.heading_warning", "注意"), opad);
        tooltip.addPara(Moci_HullmodTooltip.text(TEXT_ID,  "tooltip.warning_remove_armor",
                "%s 舰船有效装甲值降至 %s ，按基础装甲与舰级转化为额外船体结构值。"),
                pad, new Color[]{hl, bad},  "#",  "0");

        tooltip.addSectionHeading(Moci_HullmodTooltip.text(TEXT_ID, "tooltip.heading_table", "装甲转结构倍率"),
                com.fs.starfarer.api.ui.Alignment.MID, opad);
        Moci_HullmodTooltip.beginTable(tooltip, width,
                Moci_HullmodTooltip.text(TEXT_ID, "tooltip.col_size", "舰船级别"), 0.30f,
                Moci_HullmodTooltip.text(TEXT_ID, "tooltip.col_normal", "完好甲板转换"), 0.35f,
                Moci_HullmodTooltip.text(TEXT_ID, "tooltip.col_damaged", "受损装甲转换"), 0.35f);
        tooltip.addRow(com.fs.starfarer.api.ui.Alignment.MID, hl, Moci_HullmodTooltip.text(TEXT_ID, "tooltip.row_frigate", "护卫舰"),
                com.fs.starfarer.api.ui.Alignment.MID, good, "1 : " + (int) FRIGATE_ARMOR_TO_HULL_RATIO,
                com.fs.starfarer.api.ui.Alignment.MID, hl, "1 : " + (int) FRIGATE_ARMOR_TO_HULL_RATIO_DAMAGED);
        tooltip.addRow(com.fs.starfarer.api.ui.Alignment.MID, hl, Moci_HullmodTooltip.text(TEXT_ID, "tooltip.row_destroyer", "驱逐舰"),
                com.fs.starfarer.api.ui.Alignment.MID, good, "1 : " + (int) DESTROYER_ARMOR_TO_HULL_RATIO,
                com.fs.starfarer.api.ui.Alignment.MID, hl, "1 : " + (int) DESTROYER_ARMOR_TO_HULL_RATIO_DAMAGED);
        tooltip.addRow(com.fs.starfarer.api.ui.Alignment.MID, hl, Moci_HullmodTooltip.text(TEXT_ID, "tooltip.row_cruiser", "巡洋舰"),
                com.fs.starfarer.api.ui.Alignment.MID, good, "1 : " + (int) CRUISER_ARMOR_TO_HULL_RATIO,
                com.fs.starfarer.api.ui.Alignment.MID, hl, "1 : " + (int) CRUISER_ARMOR_TO_HULL_RATIO_DAMAGED);
        tooltip.addRow(com.fs.starfarer.api.ui.Alignment.MID, hl, Moci_HullmodTooltip.text(TEXT_ID, "tooltip.row_capital", "主力舰"),
                com.fs.starfarer.api.ui.Alignment.MID, good, "1 : " + (int) CAPITAL_ARMOR_TO_HULL_RATIO,
                com.fs.starfarer.api.ui.Alignment.MID, hl, "1 : " + (int) CAPITAL_ARMOR_TO_HULL_RATIO_DAMAGED);
        tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);

        if (ship != null && ship.getVariant() != null) {
            float baseArmor = ship.getHullSpec().getArmorRating();
            boolean hasDamagedArmor = ship.getVariant().hasHullMod("comp_armor");
            float ratio = getArmorToHullRatio(ship.getHullSize(), hasDamagedArmor);
            float convertedHull = baseArmor * ratio;
            tooltip.addPara(Moci_HullmodTooltip.text(TEXT_ID,  "tooltip.current_converted",
                    "%s 当前舰船转化获得 %s 点船体结构值。"),
                    opad, new Color[]{hl, good},  "#", "+" + String.format("%.0f", convertedHull));
            tooltip.addPara(Moci_HullmodTooltip.text(TEXT_ID,  "tooltip.incompatible",
                    "%s %s %s 、 %s 和 %s 。"),
                    pad, new Color[]{hl, bad, hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_armor_to_hull", "tooltip.t01", "不兼容"),
                    Moci_HullmodTooltip.getModName("ablative_armor", "烧蚀装甲"),
                    Moci_HullmodTooltip.getModName("heavyarmor", "重型装甲"),
                    Moci_HullmodTooltip.getModName("armoredweapons", "炮塔装甲"));
        } else {
            tooltip.addPara(Moci_HullmodTooltip.text(TEXT_ID,  "tooltip.incompatible",
                    "%s %s %s 、 %s 和 %s 。"),
                    opad, new Color[]{hl, bad, hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_armor_to_hull", "tooltip.t01", "不兼容"),
                    Moci_HullmodTooltip.getModName("ablative_armor", "烧蚀装甲"),
                    Moci_HullmodTooltip.getModName("heavyarmor", "重型装甲"),
                    Moci_HullmodTooltip.getModName("armoredweapons", "炮塔装甲"));
        }
    }
    
    @Override
    public String getDescriptionParam(int index, HullSize hullSize) {
        if (index == 0) return Moci_TextLoader.getText(TEXT_ID, "description.param_source");
        if (index == 1) return Moci_TextLoader.getText(TEXT_ID, "description.param_purpose");
        return null;
    }
}
