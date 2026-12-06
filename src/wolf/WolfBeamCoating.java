package wolf;

import data.scripts.combat.optics.Moci_OpticalProjectiles;
import data.scripts.combat.optics.Moci_BeamDeflection;
import data.scripts.combat.optics.Moci_ArmorBeamReflection;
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
            if (!(entity instanceof ShipAPI ship) || shieldHit || !ship.isAlive()) return null;
            DamagingProjectileAPI bolt = source instanceof DamagingProjectileAPI p && Moci_OpticalProjectiles.qualifies(p) ? p : null;
            if (!(source instanceof BeamAPI) && bolt == null) return null;
            if (bolt != null && Moci_OpticalProjectiles.spent(bolt)) return null;
            CombatEngineAPI engine = Global.getCombatEngine();
            float heat = (bolt == null ? damage.computeDamageDealt(engine.getElapsedInLastFrame()) : damage.getDamage()) * ABSORPTION;
            FluxTrackerAPI flux = ship.getFluxTracker();
            // Absorbed beam heat may fill the flux bar up to the overload threshold.
            heat = Math.min(heat, flux.getMaxFlux() - flux.getCurrFlux() - 1f);
            if (heat > 0) flux.increaseFlux(heat, false);
            if (bolt != null) {
                // Discrete shots bypass the native beam multiplier. Transmit the same fraction to armor once.
                if (point != null) Moci_BeamDeflection.forSurface(ship).contactBolt(bolt,point,Float.NaN,damage.getDamage());
                damage.getModifier().modifyMult("moci_wolf_optical_bolt", TRANSMISSION);
                return "moci_wolf_optical_bolt";
            }
            if (!rendering) {
                rendering = true;
                engine.addLayeredRenderingPlugin(new Moci_ArmorBeamReflection(ship)).getLocation().set(ship.getLocation());
            }
            return null;
        }
    }
}
