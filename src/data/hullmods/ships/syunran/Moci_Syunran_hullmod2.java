package data.hullmods.ships.syunran;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.impl.campaign.ids.HullMods;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import org.magiclib.util.MagicIncompatibleHullmods;

import data.scripts.util.Moci_TextLoader;

import java.awt.Color;

/**
 * 春兰号船插2 - 强化结构系统
 */
public class Moci_Syunran_hullmod2 extends BaseHullMod {
    private static final String TEXT_ID = "Moci_Syunran_hullmod2";
    
    // ReinforcedBulkheads效果
    public static final float REINFORCED_HULL_BONUS = 60f;
    
    // BlastDoors效果
    public static final float CASUALTY_REDUCTION = 80f;

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        ShipVariantAPI variant = stats.getVariant();
        
        // 检查并移除冲突的船插
        if (variant.hasHullMod(HullMods.REINFORCEDHULL)) {
            MagicIncompatibleHullmods.removeHullmodWithWarning(variant, HullMods.REINFORCEDHULL, spec.getId());
        }
        if (variant.hasHullMod(HullMods.BLAST_DOORS)) {
            MagicIncompatibleHullmods.removeHullmodWithWarning(variant, HullMods.BLAST_DOORS, spec.getId());
        }
        
        stats.getHullBonus().modifyPercent(id, REINFORCED_HULL_BONUS);
        stats.getDynamic().getMod(Stats.INDIVIDUAL_SHIP_RECOVERY_MOD).modifyFlat(id, 1000f);
        stats.getBreakProb().modifyMult(id, 0f);
        stats.getCrewLossMult().modifyMult(id, 1f - CASUALTY_REDUCTION * 0.01f);
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        // 参数0：船体值加成
        if (index == 0) return "" + (int)REINFORCED_HULL_BONUS  + "%";
        // 参数1：船员伤亡减少
        if (index == 1) return "" + (int)CASUALTY_REDUCTION + "%";

        if (index == 2) return Moci_TextLoader.getText(TEXT_ID, "description.param_reinforced_bulkheads");
        if (index == 3) return Moci_TextLoader.getText(TEXT_ID, "description.param_blast_doors");
        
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

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.t01", "脱离时间裂隙时的超负荷波动跃迁重塑了主龙骨分子结构，令舰体异常坚韧。"), pad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.t02", "船体结构值提高 %s ，结构受损造成的船员伤亡降低 %s 。"),
                opad, new Color[]{good, good}, (int) REINFORCED_HULL_BONUS + "%", (int) CASUALTY_REDUCTION + "%");
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.t03", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.t04", "%s 战损后不会解体且 %s 可打捞。"),
                pad, new Color[]{hl, good},  "#", Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.t05", "必定"));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.t06", "%s %s %s 和 %s 。"),
                pad, new Color[]{hl, bad, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.t07", "不兼容"),
                Moci_HullmodTooltip.getModName(HullMods.REINFORCEDHULL, "强化舱壁"),
                Moci_HullmodTooltip.getModName(HullMods.BLAST_DOORS, "防爆气密门"));
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        // 可以应用到所有舰船
        return true;
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        // 检查是否与冲突的船插同时存在
        if (ship != null && ship.getVariant() != null) {
            if (ship.getVariant().hasHullMod(HullMods.REINFORCEDHULL)) {
                return String.format(Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName(HullMods.REINFORCEDHULL, "强化舱壁"));
            }
            if (ship.getVariant().hasHullMod(HullMods.BLAST_DOORS)) {
                return String.format(Moci_HullmodTooltip.text("Moci_Syunran_hullmod2", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName(HullMods.BLAST_DOORS, "防爆气密门"));
            }
        }
        return null;
    }
}
