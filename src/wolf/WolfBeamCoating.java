package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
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
