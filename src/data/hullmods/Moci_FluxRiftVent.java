package data.hullmods;

import data.scripts.util.Moci_TextLoader;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;

import data.scripts.util.Moci_FluxRiftLightningUtil;

public class Moci_FluxRiftVent extends BaseHullMod {

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return Moci_ShroudedLaboratory.hasLaboratory(ship);
    }

    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        return isApplicableToShip(ship) ? null : String.format(Moci_HullmodTooltip.text("Moci_flux_rift_vent", "tooltip.unapplicable_require", "需要安装 %s"), Moci_HullmodTooltip.getModName(Moci_ShroudedLaboratory.ID, "第八战斗群-隐匿实验室"));
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        if (!isApplicableToShip(ship) || ship.isFighter() || ship.isStationModule()) {
            return;
        }
        if (!ship.hasListenerOfClass(FluxRiftVentListener.class)) {
            ship.addListener(new FluxRiftVentListener(ship));
        }
    }

    @Override
    public String getDescriptionParam(int index, HullSize hullSize) {
        if (index == 0) {
            return "" + (int) Moci_FluxRiftLightningUtil.FLUX_PER_ARC;
        }
        if (index == 1) {
            return "" + (int) Moci_FluxRiftLightningUtil.TARGET_RANGE;
        }
        if (index == 2) {
            return "" + (int) Moci_FluxRiftLightningUtil.DAMAGE;
        }
        if (index == 3) {
            return "" + (int) Moci_FluxRiftLightningUtil.EMP_DAMAGE;
        }
        return null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_flux_rift_vent", "tooltip.t01", "将主动排幅释放的高能废热导入裂隙发射器，在排散期间持续反击近身目标。"), pad);
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_flux_rift_vent", "tooltip.t02", "排幅反击"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_flux_rift_vent", "tooltip.t03", "%s 主动排幅时，每排出 %s 点幅能自动释放一道 %s 。"),
                pad, new Color[]{hl, hl, hl},  "#", "" + (int) Moci_FluxRiftLightningUtil.FLUX_PER_ARC, Moci_HullmodTooltip.text("Moci_flux_rift_vent", "tooltip.t04", "裂隙电弧"));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_flux_rift_vent", "tooltip.t05", "%s 优先锁定 %s 范围内最近的敌方舰船、战机或导弹。"),
                pad, new Color[]{hl, hl},  "#", String.valueOf((int) Moci_FluxRiftLightningUtil.TARGET_RANGE));
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_flux_rift_vent", "tooltip.t06", "%s 每道电弧造成 %s 能量伤害与 %s EMP伤害。"),
                pad, new Color[]{hl, good, good},
                "#",
                "" + (int) Moci_FluxRiftLightningUtil.DAMAGE,
                "" + (int) Moci_FluxRiftLightningUtil.EMP_DAMAGE);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_flux_rift_vent", "tooltip.t07", "%s 仅限配备 %s 的舰船安装。"),
                pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.getModName(Moci_ShroudedLaboratory.ID, "第八战斗群-隐匿实验室"));
    }

    public static class FluxRiftVentListener implements AdvanceableListener {
        private final ShipAPI ship;
        private final Moci_FluxRiftLightningUtil.StateData arcData = new Moci_FluxRiftLightningUtil.StateData();
        private boolean wasVenting = false;
        private float previousFlux = 0f;
        private float ventedFluxAccumulator = 0f;

        public FluxRiftVentListener(ShipAPI ship) {
            this.ship = ship;
            if (ship != null) {
                previousFlux = ship.getFluxTracker().getCurrFlux();
            }
        }

        @Override
        public void advance(float amount) {
            if (ship == null || !ship.isAlive() || ship.isHulk()) {
                return;
            }

            CombatEngineAPI engine = Global.getCombatEngine();
            if (engine == null || engine.isPaused()) {
                return;
            }

            float currentFlux = ship.getFluxTracker().getCurrFlux();
            boolean isVenting = ship.getFluxTracker().isVenting();

            if (!isVenting) {
                wasVenting = false;
                ventedFluxAccumulator = 0f;
                previousFlux = currentFlux;
                return;
            }

            float fluxDropped = Math.max(0f, previousFlux - currentFlux);
            previousFlux = currentFlux;

            if (!wasVenting) {
                wasVenting = true;
            }

            ventedFluxAccumulator += fluxDropped;
            while (ventedFluxAccumulator >= Moci_FluxRiftLightningUtil.FLUX_PER_ARC) {
                ventedFluxAccumulator -= Moci_FluxRiftLightningUtil.FLUX_PER_ARC;
                Moci_FluxRiftLightningUtil.fireOnce(engine, ship, arcData);
            }
        }
    }
}
