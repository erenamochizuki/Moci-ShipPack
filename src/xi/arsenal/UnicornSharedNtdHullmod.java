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
        try { UnicornNtdEnhancement.ensure(engine); }
        catch (RuntimeException | LinkageError failure) {
            // 战斗中的装备不会变，装不上就不会自己好：只试一次，这一场不再重试。
            engine.getCustomData().put(UNAVAILABLE, Boolean.TRUE);
            Global.getLogger(UnicornSharedNtdHullmod.class).warn("[MOCI-NTD] NTD 叠加层安装失败，本场战斗不再重试", failure);
        }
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

        tooltip.addPara("三机共享常驻 %s 系统，随时可主动展开并进入毁灭模式。", pad, hl, "NTD");
        tooltip.addSectionHeading("系统机制", Alignment.MID, opad);
        tooltip.addPara("- 启动消耗 %s 软幅能，维持期间每秒消耗 %s 软幅能(按本机时间计)。",
                pad, new Color[]{hl, hl}, "500点", "20点");
        tooltip.addPara("- 主动关闭时按累计开启时长扣除 %s ，并触发短暂 %s 与 %s 。",
                pad, new Color[]{bad, bad, bad}, "结构值", "过载", "武器停摆");
        tooltip.addPara("- 多机触发 %s 时自动展开并锁定关闭状态， %s 时优先强制解除。",
                pad, new Color[]{good, bad}, "精神共振", "过载");
    }
}
