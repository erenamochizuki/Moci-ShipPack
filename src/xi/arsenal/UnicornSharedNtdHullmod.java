package xi.arsenal;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import data.subsystems.Moci_HotkeySubsystem;
import data.subsystems.Moci_NTDSubsystem;
import java.awt.Color;
import java.util.List;
import org.magiclib.subsystems.MagicSubsystem;
import org.moci.mechlib.api.AuraManager;
import org.magiclib.subsystems.MagicSubsystemsManager;

/** Exact replacement registration point; original Moci remains the animation/effect superclass. */
public final class UnicornSharedNtdHullmod extends BaseHullMod {
    private static final String UNAVAILABLE = "xi.arsenal.unicorn.ntd.unavailable";

    /** NTD 叠加层的宿主：只要装了共享 NTD 的舰船在场就惰性安装，随战斗结束关闭。 */
    @Override public void advanceInCombat(ShipAPI ship, float amount) {
        if (ship == null || !ship.isAlive() || ship.isHulk()) return;
        com.fs.starfarer.api.combat.CombatEngineAPI engine = com.fs.starfarer.api.Global.getCombatEngine();
        if (engine == null || engine.isPaused() || engine.isCombatOver()) return;
        if (engine.getCustomData().containsKey(UNAVAILABLE)) return;
        try {
            UnicornNtdEnhancement.ensure(engine);
        }
        catch (RuntimeException | LinkageError failure) {
            // 战斗中的装备不会变，装不上就不会自己好：只试一次，这一场不再重试。
            engine.getCustomData().put(UNAVAILABLE, Boolean.TRUE);
            Global.getLogger(UnicornSharedNtdHullmod.class).warn("[MOCI-NTD] NTD 叠加层安装失败，本场战斗不再重试", failure);
            return;
        }
        AuraManager.register(ship, UnicornNtdEnhancement.RX0);
    }
    @Override public void applyEffectsAfterShipCreation(ShipAPI ship,String id){
        // NTD 电子战的按键：MagicLib 子系统热键，LunaLib「NTD 电子战键（独角兽）」可改。只在战斗里挂，整备界面不用。
        if(Global.getCurrentState()==GameState.COMBAT&&UnicornNtdStats.supports(ship))
            Moci_HotkeySubsystem.attach(ship,UnicornNtdOverloadSkill.Hotkey.class,UnicornNtdOverloadSkill.Hotkey::new);
        List<MagicSubsystem> existing=MagicSubsystemsManager.getSubsystemsForShipCopy(ship);
        if(existing!=null&&existing.stream().anyMatch(s->s instanceof Moci_NTDSubsystem))return;
        Moci_NTDSubsystem subsystem=UnicornNtdStats.supports(ship)?new UnicornToggleNtdSubsystem(ship):new Moci_NTDSubsystem(ship);
        subsystem.setStartWithNoCharges(false);
        MagicSubsystemsManager.addSubsystemToShip(ship,subsystem);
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

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t01", "搭载针对新人类特化的精神感应框架与 %s 系统，激活后机体将展开毁灭模式。"), pad, hl,  "NT-D");
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t02", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t03", "%s 提供常驻开关子系统 %s ：启动消耗 %s 软幅能，维持每秒消耗 %s 软幅能。"),
                pad, new Color[]{hl, hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t04", "NTD模式"),  "500",  "20");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t05", "%s 展开期间获得 %s 时流，机动性提高 %s ，开启护盾时仍可以 %s 速率排散硬幅能。"),
                pad, new Color[]{hl, good, good, good},  "#", Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t06", "2倍"),  "15%",  "50%");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t07", "%s 自动干扰近处来袭导弹使其失锁，并周期性压制周围敌方浮游炮、无人机与自动化舰船。"),
                pad, hl,  "#");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t08", "%s 展开期间可主动发动 %s (消耗 %s 软幅能)，令锁定敌舰过载，或短暂夺取敌方无人与自动化单位控制权。"),
                pad, new Color[]{hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t09", "NTD电子战"),  "750");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t10", "%s 场上存在多台独角兽系机体时触发 %s ，自动展开且无法手动关闭( %s 时强制解除)。"),
                pad, new Color[]{hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t11", "精神共振"), Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t12", "过载"));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t13", "%s 解除系统时按累计开启时长扣除 %s (最高 %s )，并陷入短暂 %s 与 %s 。"),
                pad, new Color[]{hl, bad, bad, bad, bad},  "#", Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t14", "结构值"),  "25%", Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t12", "过载"), Moci_HullmodTooltip.text("Moci_NTDSubsystemHullmod", "tooltip.t15", "武器停摆"));
    }
}
