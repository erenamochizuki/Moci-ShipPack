package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAIConfig;
import com.fs.starfarer.api.combat.ShipAIPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;

/**
 * A short, exclusive steering handoff while crossing an enemy hull. BasicShipAI normally
 * tries to avoid the very ship we are going through. Hold its original instance, never
 * create a new captain or a new weapon AI, and yield immediately on manual takeover.
 */
final class Moci_ExcelsiorTransit implements ShipAIPlugin {
    private final ShipAPI ship;
    private final Moci_ExcelsiorTactics pilot;
    private ShipAIPlugin original, installed;
    private ShipAIPlugin suspended;

    Moci_ExcelsiorTransit(ShipAPI ship, Moci_ExcelsiorTactics pilot) {
        this.ship = ship;
        this.pilot = pilot;
    }

    void update() {
        ShipAIPlugin current = ship.getShipAI();
        // A flagship swap can save and later restore this wrapper instead of the host AI.
        if (current != null && current == suspended) {
            suspended = null;
            ship.setShipAI(original);
            original.forceCircumstanceEvaluation();
            return;
        }
        if (installed != null) {
            if (current != installed) {
                // The owner changed AI or took manual control. Never undo that change.
                suspended = installed;
                installed = null;
                pilot.release();
            } else if (!pilot.needsTransitPilot()) {
                ship.setShipAI(original);
                installed = null;
                original.forceCircumstanceEvaluation();
            }
        } else if (current != null && pilot.needsTransitPilot()) {
            original = current;
            ship.setShipAI(this);
            installed = ship.getShipAI();
        }
    }

    @Override
    public void advance(float amount) {
        // A suspended BasicShipAI is not allowed to tick. The hullmod restores it, and
        // the engine alone resumes its advance() on the next frame.
        if (!pilot.needsTransitPilot()) return;
        pilot.advance(Global.getCombatEngine(), original.getAIFlags(), ship.getShipTarget(), false, false);
    }

    @Override public void setDoNotFireDelay(float amount) { original.setDoNotFireDelay(amount); }
    @Override public void forceCircumstanceEvaluation() { original.forceCircumstanceEvaluation(); }
    @Override public boolean needsRefit() { return original.needsRefit(); }
    @Override public ShipwideAIFlags getAIFlags() { return original.getAIFlags(); }
    @Override public void cancelCurrentManeuver() { original.cancelCurrentManeuver(); }
    @Override public ShipAIConfig getConfig() { return original.getConfig(); }
    @Override public void setTargetOverride(ShipAPI target) { original.setTargetOverride(target); }
}
