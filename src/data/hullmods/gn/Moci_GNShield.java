package data.hullmods.gn;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import data.hullmods.Moci_HullmodTooltip;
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
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GNShield", "tooltip.t01", "通过英仙座技术重现了原本需要特殊反应堆才能实现的防御效果，将护盾替换为覆盖于机体表面的镀层。"), Moci_HullmodTooltip.PAD);
    }
}
