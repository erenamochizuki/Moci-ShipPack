package data.hullmods.gn;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import java.awt.Color;
/** Moci content restriction remains local; the standalone API has no faction/tag restriction. */
public class Moci_GNShield extends BaseHullMod implements org.moci.filmshield.api.FilmShieldProvider {
    @Override public void applyEffectsAfterShipCreation(ShipAPI ship,String id) {
        Moci_GNShield_Script.getInstance(ship);
        data.scripts.gn.Moci_GNShieldDiagnostics.recordCreation(ship);
    }
    @Override public boolean isApplicableToShip(ShipAPI ship) {
        return ship!=null&&ship.getShield()!=null&&ship.getHullSpec().hasTag("moci_ms");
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

        tooltip.addPara("以英仙座技术复现的贴体防护力场，将传统护盾重构为紧贴机体的能量镀层。", pad);
        tooltip.addSectionHeading("防护特性", Alignment.MID, opad);
        tooltip.addPara("- 护盾转为贴合机体轮廓的 %s ，提供全向贴体防护。", pad, good, "表面镀层");
        tooltip.addPara("- 承伤机制沿用常规护盾体系，受击时仍会产生 %s 。", pad, bad, "幅能压力");
        tooltip.addPara("- 仅适用于具备护盾的 %s 舰体。", pad, hl, "机动兵器");
    }
}
