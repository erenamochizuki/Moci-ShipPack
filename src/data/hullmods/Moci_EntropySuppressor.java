package data.hullmods;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

import java.awt.*;

public class Moci_EntropySuppressor extends BaseHullMod {
    private static final String TEXT_ID = "Moci_entropy_suppressor";
    
    private static final float WEAPON_RECOVERY_BONUS = 0.99f; // 武器恢复速度提高
    private static final float ENGINE_RECOVERY_BONUS = 0.99f; // 引擎恢复速度提高
    private static final float ARMOR_MULT = 0.8f; // 护甲降低30%
    private static final float FLUX_CAPACITY_MULT = 0.8f; // 辐能上限降低30%

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 提高武器和引擎恢复速度
        stats.getCombatWeaponRepairTimeMult().modifyMult(id, 1f - WEAPON_RECOVERY_BONUS);
        stats.getCombatEngineRepairTimeMult().modifyMult(id, 1f - ENGINE_RECOVERY_BONUS);
        
        // 降低护甲和辐能上限
        stats.getArmorBonus().modifyMult(id, ARMOR_MULT);
        stats.getFluxCapacity().modifyMult(id, FLUX_CAPACITY_MULT);
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize, ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara("逆向工程自不明舰船的小型熵抑制器，大幅抑制战损停机但挤占了原有装甲与电容空间。", pad);
        tooltip.addSectionHeading("船插效果", Alignment.MID, opad);
        tooltip.addPara("- 战斗中武器与引擎修复时间缩短 %s 。",
                pad, good, Math.round(WEAPON_RECOVERY_BONUS * 100f) + "%");
        tooltip.addPara("- 舰体装甲值降低 %s ，幅能容量上限降低 %s 。",
                pad, new Color[]{bad, bad},
                Math.round((1f - ARMOR_MULT) * 100f) + "%",
                Math.round((1f - FLUX_CAPACITY_MULT) * 100f) + "%");
    }
}
