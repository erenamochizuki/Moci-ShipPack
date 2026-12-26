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

import java.awt.Color;

public class Moci_Yamato_hullmod3 extends BaseHullMod {
    private static final int EMP_DECREASE = 80;
    private static final int REPAIR = 80;

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        ShipVariantAPI variant = stats.getVariant();
        if(variant.hasHullMod(HullMods.FLUXBREAKERS)){
            MagicIncompatibleHullmods.removeHullmodWithWarning(variant, HullMods.FLUXBREAKERS, spec.getId());
        }if(variant.hasHullMod(HullMods.AUTOREPAIR)){
            MagicIncompatibleHullmods.removeHullmodWithWarning(variant, HullMods.AUTOREPAIR, spec.getId());
        }

        stats.getEmpDamageTakenMult().modifyMult(id, (100 - EMP_DECREASE) * 0.01f);
        stats.getCombatWeaponRepairTimeMult().modifyMult(id, (100 - REPAIR) * 0.01f);
        stats.getCombatEngineRepairTimeMult().modifyMult(id, (100 - REPAIR) * 0.01f);
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize, ShipAPI ship) {
        if(index==0){
            return EMP_DECREASE+"%";
        }
        if(index==1){
            return REPAIR+"%";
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

        tooltip.addPara("以波动引擎能量直连自动损管回路，大幅增强抗电磁与战损抢修能力。", pad);
        tooltip.addSectionHeading("船插效果", Alignment.MID, opad);
        tooltip.addPara("- 受到的 %s 伤害降低 %s 。", pad, new Color[]{hl, good}, "EMP", EMP_DECREASE + "%");
        tooltip.addPara("- 战斗中武器与引擎修复时间缩短 %s 。", pad, good, REPAIR + "%");
        tooltip.addPara("- 无法与 %s 、 %s 同时安装。", pad, new Color[]{bad, bad},
                Moci_HullmodTooltip.getModName(HullMods.FLUXBREAKERS, "幅散管道扩容"),
                Moci_HullmodTooltip.getModName(HullMods.AUTOREPAIR, "自动修复单元"));
    }

}
