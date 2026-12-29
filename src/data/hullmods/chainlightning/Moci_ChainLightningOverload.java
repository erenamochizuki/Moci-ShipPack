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
            return String.format(Moci_HullmodTooltip.text("Moci_chain_lightning_overload", "tooltip.unapplicable_require", "需要先安装 %s"), Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.ID, "连锁雷暴电容器"));
        }
        if (ship.getVariant().hasHullMod(Moci_ChainLightningCapacitor.BRANCHING_ID)) {
            return String.format(Moci_HullmodTooltip.text("Moci_chain_lightning_overload", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName(Moci_ChainLightningCapacitor.BRANCHING_ID, "稳定雷暴调谐"));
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

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_chain_lightning_overload", "tooltip.t01", "%s 的调谐插件，减少弹跳次数以提高自然充能速度与闪电链伤害。"), pad, hl, capName);
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_chain_lightning_overload", "tooltip.t02", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_chain_lightning_overload", "tooltip.t03", "%s 自然充能速度提高 %s ，闪电链伤害提高 %s 。"),
                pad, new Color[]{hl, good, good},  "#", chargePct + "%", dmgPct + "%");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_chain_lightning_overload", "tooltip.t04", "%s 弹跳次数减少 %s ，每点伤害充能所需实际伤害提高 %s 。"),
                pad, new Color[]{hl, bad, bad},  "#", bouncePen + "次", threshBonus + "点");
        tooltip.addPara("%s %s %s 。", pad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_chain_lightning_overload", "tooltip.t05", "不兼容"), branchName);
    }
}
