package data.hullmods;

import java.awt.Color;

import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAIConfig;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.impl.campaign.ids.Personalities;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

public class Moci_AdaptiveWeaponSystem extends BaseHullMod {
    private static final String TEXT_ID = "Moci_adaptive_weapon_system";
    
    // 配置参数
    public static float SAFETY_OVERRIDES_RANGE_BOOST = 150f; // 安全协议超驰时的射程阈值提升
    public static float CR_DEGRADATION_PENALTY = 50f; // 超过峰值时间后CR衰减速率增加百分比
    public static float LARGE_ENERGY_OP_REDUCTION = 10f; // 大型能量武器OP减少值

    // 存储原始AI性格的数据键
    private static final String ORIGINAL_PERSONALITY_KEY = "moci_adaptive_original_personality";

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 大型能量武器OP减少（无条件生效）
        stats.getDynamic().getMod(Stats.LARGE_ENERGY_MOD).modifyFlat(id, -LARGE_ENERGY_OP_REDUCTION);
        
        // 检查是否装备了安全协议超驰
        if (stats.getVariant().hasHullMod("safetyoverrides")) {
            // 提升武器射程阈值
            stats.getWeaponRangeThreshold().modifyFlat(id, SAFETY_OVERRIDES_RANGE_BOOST);
            
            // 增加超过峰值时间后的CR衰减速率
            stats.getCRLossPerSecondPercent().modifyMult(id, 1f + CR_DEGRADATION_PENALTY * 0.01f);
        }
    }

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        if (ship == null || !ship.isAlive()) return;

        // 检查是否同时装备当前船插和"安全协议超驰"
        boolean hasSafetyOverrides = ship.getVariant().hasHullMod("safetyoverrides");

        if (hasSafetyOverrides) {
            // 设置鲁莽性格，并保存原始性格
            ShipAIConfig config = ship.getShipAI() != null ? ship.getShipAI().getConfig() : null;
            if (config != null) {
                // 检查是否已保存原始性格
                if (!ship.getCustomData().containsKey(ORIGINAL_PERSONALITY_KEY)) {
                    ship.setCustomData(ORIGINAL_PERSONALITY_KEY, config.personalityOverride); // 保存原始性格
                }
                config.personalityOverride = Personalities.RECKLESS; // 设置鲁莽
            }
        } else {
            // 未满足条件时恢复原始性格
            if (ship.getCustomData().containsKey(ORIGINAL_PERSONALITY_KEY)) {
                ShipAIConfig config = ship.getShipAI() != null ? ship.getShipAI().getConfig() : null;
                if (config != null) {
                    String originalPersonality = (String) ship.getCustomData().get(ORIGINAL_PERSONALITY_KEY);
                    config.personalityOverride = originalPersonality; // 恢复原始性格
                }
                ship.removeCustomData(ORIGINAL_PERSONALITY_KEY); // 清理数据
            }
        }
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
        String soName = Moci_HullmodTooltip.getModName("safetyoverrides", "安全协议超驰");

        tooltip.addPara("智能火控针对超频工况进行了专项调校，即使解除安全协议也能维持远程火力压制。", pad);
        tooltip.addSectionHeading("火控效果", Alignment.MID, opad);
        tooltip.addPara("- 所有大型能量武器的装配点需求降低 %s 。",
                pad, good, (int) LARGE_ENERGY_OP_REDUCTION + "点");
        tooltip.addPara("- 同时装备 %s 时，武器射程衰减阈值提高至 %s 。",
                pad, new Color[]{hl, good}, soName, (int) (450f + SAFETY_OVERRIDES_RANGE_BOOST) + "su");
        tooltip.addPara("- 装备 %s 期间，超时后的战备(CR)衰减速率增加 %s ，AI性格强制转为 %s 。",
                pad, new Color[]{hl, bad, hl}, soName, (int) CR_DEGRADATION_PENALTY + "%", "鲁莽");
    }

    @Override
    public boolean affectsOPCosts() {
        return true;
    }
} 
