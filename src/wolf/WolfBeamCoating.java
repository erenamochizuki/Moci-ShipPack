package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.Moci_HullmodTooltip;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;

/** Passive optical armor on the Lupus Rex. The native armor grid resolves the transmitted damage. */
public final class WolfBeamCoating extends BaseHullMod {
    static final float TRANSMISSION = .05f;
    static final float ABSORPTION = .015f;

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        stats.getEmpDamageTakenMult().modifyMult(id,0f);
        stats.getBeamDamageTakenMult().modifyMult(id, TRANSMISSION);
        stats.getDynamic().getStat(Stats.CORONA_EFFECT_MULT).modifyMult(id, 0f);
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        if (!ship.hasListenerOfClass(BeamHeat.class)) ship.addListener(new BeamHeat());
    }

    @Override public void advanceInCombat(ShipAPI ship,float amount){
        if(ship.isAlive() && "Moci_ASW_G_08".equals(ship.getHullSpec().getBaseHullId())
                && !ship.isDoNotRenderSprite() && !ship.getCustomData().containsKey(WolfControls.CONTROLLER))
            WolfArmorOutline.resting(ship);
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

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t01", "覆于装甲表层的被动光学纳米层压涂层，专精偏折光束与电磁冲击。"), pad);
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t02", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t03", "%s 光束照射装甲时， %s 能量沿甲面偏折，仅余 %s 由装甲与结构承受。"),
                pad, new Color[]{hl, good, hl},  "#",  "93.5%",  "5%");
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t04", "%s 另有 %s 光束能量被吸收并转化为 %s (不会直接触发过载)。"),
                pad, new Color[]{hl, hl, hl},  "#",  "1.5%", Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t05", "软幅能"));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t06", "%s %s %s 伤害与 %s 环境影响，且在 %s 期间涂层持续生效。"),
                pad, new Color[]{hl, good, hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t07", "免疫"),  "EMP", Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t08", "日冕"), Moci_HullmodTooltip.text("Moci_wolf_beam_coating", "tooltip.t09", "过载"));
    }

    private static final class BeamHeat implements DamageTakenModifier {
        private boolean rendering;

        @Override
        public String modifyDamageTaken(Object source, CombatEntityAPI entity, DamageAPI damage,
                                        Vector2f point, boolean shieldHit) {
            if (!(source instanceof BeamAPI) || !(entity instanceof ShipAPI ship) || shieldHit || !ship.isAlive()) return null;
            CombatEngineAPI engine = Global.getCombatEngine();
            float heat = damage.computeDamageDealt(engine.getElapsedInLastFrame()) * ABSORPTION;
            FluxTrackerAPI flux = ship.getFluxTracker();
            // Absorbed beam heat may fill the flux bar up to the overload threshold.
            heat = Math.min(heat, flux.getMaxFlux() - flux.getCurrFlux() - 1f);
            if (heat > 0) flux.increaseFlux(heat, false);
            if (!rendering) {
                rendering = true;
                engine.addLayeredRenderingPlugin(new WolfBeamReflection(ship)).getLocation().set(ship.getLocation());
            }
            return null;
        }
    }
}
