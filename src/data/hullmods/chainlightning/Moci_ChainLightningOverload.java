package data.hullmods.chainlightning;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;

import java.awt.Color;

public class Moci_ChainLightningOverload extends BaseHullMod {

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        if (ship == null || ship.getVariant() == null) {
            return false;
        }
        return ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.ID) &&
                !ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.BRANCHING_ID);
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        if (ship == null || ship.getVariant() == null ||
                !ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.ID)) {
            return "需要先安装" + Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.ID, "连锁雷暴电容器");
        }
        if (ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.BRANCHING_ID)) {
            return "无法与" + Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.BRANCHING_ID, "稳定雷暴调谐") + "同时安装";
        }
        return null;
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        if (index == 0) {
            return "" + (int) ((Moci_ChainLightningCapacitor.OVERLOAD_CHARGE_PER_SECOND_MULT - 1f) * 100f) + "%";
        }
        if (index == 1) {
            return "" + (int) ((Moci_ChainLightningCapacitor.OVERLOAD_DAMAGE_MULT - 1f) * 100f) + "%";
        }
        if (index == 2) {
            return "" + Moci_ChainLightningCapacitor.OVERLOAD_BOUNCE_PENALTY;
        }
        if (index == 3) {
            return "" + (int) Moci_ChainLightningCapacitor.OVERLOAD_DAMAGE_THRESHOLD_BONUS;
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
        String branchName = Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.BRANCHING_ID, "稳定雷暴调谐");
        int chargePct = Math.round((Moci_ChainLightningCapacitor.OVERLOAD_CHARGE_PER_SECOND_MULT - 1f) * 100f);
        int dmgPct = Math.round((Moci_ChainLightningCapacitor.OVERLOAD_DAMAGE_MULT - 1f) * 100f);
        int bouncePen = Moci_ChainLightningCapacitor.OVERLOAD_BOUNCE_PENALTY;
        int threshBonus = (int) Moci_ChainLightningCapacitor.OVERLOAD_DAMAGE_THRESHOLD_BONUS;

        tooltip.addPara("%s 的高能调谐模块，压缩弹跳链条换取更快充能与更高爆发。", pad, hl, capName);
        tooltip.addSectionHeading("调谐效果", Alignment.MID, opad);
        tooltip.addPara("- 自然充能速度提高 %s ，闪电链伤害提高 %s 。",
                pad, new Color[]{good, good}, chargePct + "%", dmgPct + "%");
        tooltip.addPara("- 弹跳次数减少 %s ，每点伤害充能所需实际伤害提高 %s 。",
                pad, new Color[]{bad, bad}, bouncePen + "次", threshBonus + "点");
        tooltip.addPara("- 无法与 %s 同时安装。", pad, bad, branchName);
    }
}
