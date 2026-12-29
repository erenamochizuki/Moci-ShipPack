package data.hullmods.gn;

import java.awt.Color;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.impl.campaign.ids.HullMods;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;

import data.scripts.weapons.render.Moci_GNShieldRendering_Shader;
import static data.scripts.weapons.render.Moci_GNShieldRendering_Shader.RENDER_KEY;

/**
 * GN力场防御系统 - 高级版本
 * 结合光环src的护盾管理逻辑和GN护盾的视觉效果
 * 
 * 特性：
 * - 独立护盾值系统（不依赖幅能）
 * - 自动回复机制
 * - 受损后冷却时间
 * - 护盾装甲值
 * - 过载时可选保护
 * - 护盾重启机制
 * 
 * 负面效果：
 * - 峰值时间减少至一半
 */
public class Moci_GNFieldDefense extends BaseHullMod implements org.moci.filmshield.api.FilmShieldProvider {
    private static final String TEXT_ID = "Moci_GNFieldDefenseSystem";

    // 峰值时间倍率（减少至一半）
    private static final float PEAK_MULT = 0.5f;

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 峰值时间减少至一半
        //stats.getPeakCRDuration().modifyMult(id, PEAK_MULT);
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        // 添加GN力场防御脚本监听器
        Moci_GNFieldDefense_Script.getInstance(ship);
        data.scripts.gn.Moci_GNShieldDiagnostics.recordCreation(ship);
    }

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        if (!Moci_GNFieldDefense_Script.hasShield(ship)) return;
        // 确保高性能渲染器已初始化
        if (!Global.getCombatEngine().getCustomData().containsKey(RENDER_KEY)) {
            Moci_GNShieldRendering_Shader renderer = Moci_GNShieldRendering_Shader.getInstance();

            // Shared renderer allocates shaders later, inside its render callback.

        }

        // 注册UI渲染器（只需注册一次）
        data.scripts.gn.Moci_GNFieldDefenseUI.register();

        // 处理模块护盾
        if (ship.isShipWithModules()) {
            for (ShipAPI module : ship.getChildModulesCopy()) {
                if (module.isAlive() && !module.isHulk()
                        && org.moci.filmshield.api.FilmShield.getLocalSelectedHullmodId(module)==null)
                    Moci_GNFieldDefense_Script.getInstance(module);
            }
        }
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return true;
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        if (index == 0)
            return String.format("%.0f", Moci_GNFieldDefense_Config.SHIELD_CAP.get(hullSize) * 100) + "%";
        if (index == 1)
            return String.format("%.0f", Moci_GNFieldDefense_Config.REGEN_MAX_SPEED.get(hullSize) * 100) + "%";
        if (index == 2)
            return String.format("%.1f", Moci_GNFieldDefense_Config.ARMOR_FRAC * 100) + "%";
        if (index == 3)
            return String.format("%.0f", Moci_GNFieldDefense_Config.SHIELD_ARMOR_MAX);
        // if (index == 4)
        //     return String.format("%.0f", (1f - PEAK_MULT) * 100) + "%";
        return null;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
            ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();

        ShipAPI.HullSize size = ship != null ? ship.getHullSize()
                : (hullSize != null ? hullSize : ShipAPI.HullSize.DEFAULT);
        float capMult = Moci_GNFieldDefense_Config.SHIELD_CAP.getOrDefault(size, 1.0f);
        float regenMult = Moci_GNFieldDefense_Config.REGEN_MAX_SPEED.getOrDefault(size, 1.0f);
        float regenCdCfg = Moci_GNFieldDefense_Config.REGEN_CD.getOrDefault(size, 3.0f);
        float restartCfg = Moci_GNFieldDefense_Config.SHIELD_RESTART_TIME.getOrDefault(size, 5.0f);

        String capRule = String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t01", "最大幅能的 %.0f%%"), capMult * 100f);
        String armorRule = String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t02", "最大幅能的 %.0f%% (上限%.0f)"),
                Moci_GNFieldDefense_Config.ARMOR_FRAC * 100f,
                Moci_GNFieldDefense_Config.SHIELD_ARMOR_MAX);

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t03", "由太阳炉释放的 GN 粒子构成的保护性力场，提供独立于幅能系统的全向贴体护盾防护。"), pad);

        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t04", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t05", "%s 力场承伤与自动回复均不消耗幅能，激活期间 %s %s 伤害。"),
                pad, new Color[]{hl, good, hl},  "#", Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t06", "免疫"),  "EMP");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t07", "%s 力场被击破后需经历一段重启延迟，并充能至 %s 方可重新展开。"),
                pad, new Color[]{hl, hl},  "#",
                String.format("%.0f%%", Moci_GNFieldDefense_Config.SHIELD_RESTART_THRESHOLD * 100f));

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t08", "%s 过载或主动排散时，力场回复速度降低 %s 。"),
                pad, new Color[]{hl, Misc.getNegativeHighlightColor()},  "#",
                Math.round(Moci_GNFieldDefense_Config.VENTING_REGEN_LOSS * 100f) + "%");
        boolean so = ship != null && ship.getVariant() != null && ship.getVariant().hasHullMod(HullMods.SAFETYOVERRIDES);
        if (so) {
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t09", "%s %s 使回复速度 %s ，下表已计入。"),
                    pad, new Color[]{hl, hl, Misc.getNegativeHighlightColor()},  "#",
                    Moci_HullmodTooltip.getModName(HullMods.SAFETYOVERRIDES, "安全协议超驰"), Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t10", "减半"));
        }

        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t11", "力场参数"), Alignment.MID, opad);
        if (ship != null) {
            float capVal;
            float syncMult;
            float regenDelayVal;
            float armorVal;
            Moci_GNFieldDefense_Script script = ship.hasListenerOfClass(Moci_GNFieldDefense_Script.class)
                    ? Moci_GNFieldDefense_Script.getInstance(ship)
                    : null;
            if (script != null && script.getShield() != null && script.getStats() != null) {
                capVal = script.getShield().getShieldCap();
                regenMult = script.getStats().getShieldRegen().getModifiedValue()
                        * script.getStats().getShieldRecoveryRate().getModifiedValue();
                syncMult = script.getShield().getShipStatsShieldRegenSync();
                regenDelayVal = script.getShield().getShieldRegenTime();
                armorVal = script.getStats().getShieldArmorValue().computeEffective(0f);
            } else {
                float maxFlux = ship.getMaxFlux();
                if (so) regenMult *= 0.5f;
                syncMult = Math.max(0f, ship.getMutableStats().getHardFluxDissipationFraction().getModifiedValue() * 0.4f);
                capVal = capMult * maxFlux;
                regenDelayVal = regenCdCfg;
                armorVal = Math.min(maxFlux * Moci_GNFieldDefense_Config.ARMOR_FRAC,
                        Moci_GNFieldDefense_Config.SHIELD_ARMOR_MAX);
            }

            // 常规回复有受击延迟，硬幅能耗散带来的额外回复独立结算。
            float regenVal = regenMult * ship.getMutableStats().getFluxDissipation().getModifiedValue();
            Moci_HullmodTooltip.beginTable(tooltip, width,
                    "力场属性", 0.28f,
                    "换算规则", 0.44f,
                    "当前数值", 0.28f);
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t12", "力场容量"),
                    Alignment.MID, hl, capRule,
                    Alignment.MID, good, String.format("%.0f", capVal));
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t13", "常规回复"),
                    Alignment.MID, hl, String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t14", "幅能耗散的 %.0f%%"), regenMult * 100f),
                    Alignment.MID, good, String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t15", "%.0f/秒"), regenVal));
            if (syncMult > 0f) {
                tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t16", "硬幅耗散加成"),
                        Alignment.MID, hl, String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t17", "常规回复的 %.0f%%"), syncMult * 100f),
                        Alignment.MID, good, String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t18", "+%.0f/秒"), regenVal * syncMult));
            }
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t19", "力场装甲"),
                    Alignment.MID, hl, armorRule,
                    Alignment.MID, good, String.format("%.0f", armorVal));
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t20", "回复延迟"),
                    Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t21", "停止受击后开始回复"),
                    Alignment.MID, hl, String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t22", "%.1f秒"), regenDelayVal));
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t23", "重启延迟"),
                    Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t24", "击破后等待充能"),
                    Alignment.MID, hl, String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t22", "%.1f秒"), restartCfg));
            tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
        } else {
            Moci_HullmodTooltip.beginTable(tooltip, width,
                    "力场属性", 0.34f,
                    "当前舰级标准", 0.66f);
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t12", "力场容量"), Alignment.MID, good, capRule);
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t13", "常规回复"), Alignment.MID, good,
                    String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t14", "幅能耗散的 %.0f%%"), regenMult * 100f));
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t19", "力场装甲"), Alignment.MID, good, armorRule);
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t20", "回复延迟"), Alignment.MID, hl, String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t22", "%.1f秒"), regenCdCfg));
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t23", "重启延迟"), Alignment.MID, hl, String.format(Moci_HullmodTooltip.text("Moci_GNFieldDefenseSystem", "tooltip.t22", "%.1f秒"), restartCfg));
            tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
        }
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }
}
