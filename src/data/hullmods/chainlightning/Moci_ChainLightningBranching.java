package data.hullmods.chainlightning;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;

import java.awt.Color;

public class Moci_ChainLightningBranching extends BaseHullMod {

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        if (ship == null || ship.getVariant() == null) {
            return false;
        }
        return ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.ID) &&
                !ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.OVERLOAD_ID);
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if (ship == null || ship.getVariant() == null ||
                !ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.ID)) {
            return "需要先安装" + Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.ID, "连锁雷暴电容器");
        }
        if (ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.OVERLOAD_ID)) {
            return "无法与" + Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.OVERLOAD_ID, "超载雷暴调谐") + "同时安装";
        }
        return null;
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        if (index == 0) {
            return "" + Moci_ChainLightningCapacitor.BRANCHING_BOUNCE_BONUS;
        }
        if (index == 1) {
            return "" + (int) (Moci_ChainLightningCapacitor.BRANCHING_DAMAGE_DECAY * 100f) + "%";
        }
        if (index == 2) {
            return "" + (int) Moci_ChainLightningCapacitor.BRANCHING_DAMAGE_THRESHOLD_BONUS;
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

        String capName = Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.ID, "连锁雷暴电容器");
        String overloadName = Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.OVERLOAD_ID, "超载雷暴调谐");
        int bounceBonus = Moci_ChainLightningCapacitor.BRANCHING_BOUNCE_BONUS;
        int decayPct = Math.round(Moci_ChainLightningCapacitor.BRANCHING_DAMAGE_DECAY * 100f);
        int threshBonus = (int) Moci_ChainLightningCapacitor.BRANCHING_DAMAGE_THRESHOLD_BONUS;

        tooltip.addPara("%s 的多目标调谐模块，显著强化连锁弹跳规模与末端伤害维持。", pad, hl, capName);
        tooltip.addSectionHeading("调谐效果", Alignment.MID, opad);
        tooltip.addPara("- 弹跳次数增加 %s ，单次弹跳伤害衰减降低至 %s 。",
                pad, new Color[]{good, good}, bounceBonus + "次", decayPct + "%");
        tooltip.addPara("- 每点伤害充能所需实际伤害提高 %s 。",
                pad, bad, threshBonus + "点");
        tooltip.addPara("- 无法与 %s 同时安装。", pad, bad, overloadName);
    }
}
