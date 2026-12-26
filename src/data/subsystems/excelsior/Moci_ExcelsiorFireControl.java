package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import data.scripts.weapons.misc.Moci_FluxShuntOnFireEffect;
import data.shipsystems.scripts.phase.Moci_ExcelsiorPhaseStats;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;
import org.lazywizard.lazylib.CollisionUtils;
import org.lwjgl.util.vector.Vector2f;

/** One trigger budget shared by the automatic rotary and the pilot. Never forces either weapon to fire. */
final class Moci_ExcelsiorFireControl {
    private WeaponAPI cannon, rotary;
    private float waitSince = -1f, releaseUntil;
    private int cachedTier = -1, cachedShot = -1;
    private float rotaryShieldDamage, shotCost, railCost, conserveUntil, inspectAfter;
    private ShipAPI inspected;
    private boolean armored;
    private ShipAPI waitingFor;

    void clear() {
        waitSince = -1f;
        releaseUntil = 0f;
        conserveUntil = inspectAfter = 0f;
        inspected = null;
        waitingFor = null;
    }

    private void bind(ShipAPI ship) {
        for (WeaponAPI w : ship.getAllWeapons()) {
            if (Moci_FluxShuntOnFireEffect.RAIL.equals(w.getId())) cannon = w;
            if (Moci_FluxShuntOnFireEffect.ROTARY.equals(w.getId())) rotary = w;
        }
    }

    /** A launcher can legally fire before the pending pulse pays for its targets.
     * Budget all native positive-cost shots together on the AI command frame only. */
    static void reserveShunt(ShipAPI ship, float room) {
        for (WeaponAPI w : ship.getAllWeapons()) {
            if (w.isDecorative() || w.isDisabled() || w.isForceDisabled() || w.isForceNoFireOneFrame()
                    || w.usesAmmo() && w.getAmmo() <= 0) continue;
            float cost = w.getFluxCostToFire();
            if (cost <= 0f) continue;
            if (!Moci_PhaseShuntDriveStats.fitsAutoShunt(room, cost)) w.setForceNoFireOneFrame(true);
            else if (w.getCooldownRemaining() <= .05f || w.isFiring() || w.isInBurst()) room -= cost;
        }
    }

    private void updateBand(ShipAPI ship, float flux) {
        int tier = Moci_FluxShuntOnFireEffect.tier(flux);
        int shot = Moci_ExcelsiorMomentum.firingTier(ship, tier);
        int costTier = Moci_ExcelsiorMomentum.costTier(ship, tier);
        if (costTier != cachedTier || shot != cachedShot) {
            cachedShot = shot;
            cachedTier = costTier;
            var cost = Moci_ExcelsiorBand.at(costTier);
            shotCost = cost.cost(true);
            railCost = cost.cost(false);
            var band = Moci_ExcelsiorBand.at(shot);
            rotaryShieldDamage = band.spec(true).getDerivedStats().getDamagePerShot() + band.shieldBonus();
        }
    }

    static boolean covered(ShipAPI target, Vector2f from) {
        var shield = target.getShield();
        if (shield == null || !shield.isOn() || !shield.isWithinArc(from)) return false;
        float dx = from.x - shield.getLocation().x, dy = from.y - shield.getLocation().y;
        return dx * dx + dy * dy > shield.getRadius() * shield.getRadius();
    }

    private boolean closeToBreak(ShipAPI target) {
        return target.getFluxLevel() > .68f && target.getMaxFlux() - target.getCurrFlux()
                < rotaryShieldDamage * target.getShield().getFluxPerPointOfDamage() * 3f;
    }

    // Inspect the facing plates, not overall hull health. Recheck after about one rotary round.
    private boolean intact(ShipAPI target, Vector2f from, float now) {
        if (target == inspected && now < inspectAfter) return armored;
        inspected = target;
        inspectAfter = now + .08f;
        var grid = target.getArmorGrid();
        if (grid == null || grid.getArmorRating() < 120f || target.getExactBounds() == null) return armored = false;
        Vector2f hit = CollisionUtils.getCollisionPoint(from, target.getLocation(), target);
        int[] cell = hit == null ? null : grid.getCellAtLocation(hit);
        if (cell == null) return armored = false;
        float[][] plates = grid.getGrid();
        float sum = 0f;
        int count = 0;
        for (int x = Math.max(0, cell[0] - 1); x <= cell[0] + 1 && x < plates.length; x++) {
            for (int y = Math.max(0, cell[1] - 1); y <= cell[1] + 1 && y < plates[x].length; y++) {
                sum += plates[x][y];
                count++;
            }
        }
        return armored = count > 0 && sum > .57f * count * grid.getMaxArmorInCell();
    }

    static boolean spend(float flux, float cost, float seconds, boolean pressure, boolean railSoon,
                         boolean shielded, boolean breakthrough, boolean armor, boolean finish) {
        if (cost <= 0f || finish || breakthrough) return true;
        if (pressure && seconds < (shielded ? .75f : 1.20f)) return false;
        if (railSoon && Moci_FluxShuntOnFireEffect.tier(flux - cost) < Moci_FluxShuntOnFireEffect.tier(flux)) return false;
        return shielded || !armor || !railSoon;
    }

    boolean permit(ShipAPI ship, ShipAPI target, Vector2f from, float now) {
        if (target.isFighter()) return true;
        float flux = ship.getCurrFlux();
        updateBand(ship, flux);
        if (shotCost <= 0f) return true;
        if (cannon == null) bind(ship);
        boolean rail = cannon != null && !cannon.isDisabled() && !cannon.isForceDisabled()
                && cannon.distanceFromArc(target.getLocation()) < 8f;
        boolean shielded = covered(target, from);
        boolean pressure = now < conserveUntil && !Moci_ExcelsiorManeuvers.maneuvering(ship);
        return spend(flux, shotCost, pressure ? Moci_ExcelsiorPhaseStats.remaining(ship) : Float.MAX_VALUE,
                pressure, rail && cannon.getCooldownRemaining() < .24f, shielded,
                shielded && closeToBreak(target), !shielded && rail && intact(target, from, now),
                !shielded && (target.getHullLevel() < .22f || target.getHitpoints() < 280f));
    }

    void advance(ShipAPI ship, ShipAPI target, float now, boolean escaping, boolean pressure, boolean retreat) {
        if (escaping || pressure) conserveUntil = now + .28f;
        if (target != waitingFor || ship.isPhased() || ship.isHoldFire() || retreat) {
            waitSince = -1f;
            releaseUntil = 0f;
            waitingFor = target;
        }
        if (target == null || ship.isPhased() || ship.isHoldFire() || retreat) return;
        if (cannon == null || rotary == null) bind(ship);
        if (cannon == null || rotary == null) return;
        float flux = ship.getCurrFlux();
        updateBand(ship, flux);
        var group = ship.getWeaponGroupFor(rotary);
        // The host pilot sometimes selects the rotary group directly, bypassing AutofireAIPlugin.
        // This path is entered by ship AI only. Never veto a human's selected group.
        if (group != null && group == ship.getSelectedGroupAPI() && !group.isAutofiring()
                && !permit(ship, target, rotary.getFirePoint(0), now)) rotary.setForceNoFireOneFrame(true);
        boolean shielded = covered(target, cannon.getFirePoint(0));
        boolean hold = false;
        if (shielded && railCost > 0f && cannon.getCooldownRemaining() <= .05f && !cannon.isDisabled() && now >= releaseUntil) {
            var ai = group != null && group.isAutofiring() ? group.getAutofirePlugin(rotary) : null;
            boolean burstReady = ai != null && ai.getTargetShip() == target && ai.shouldFire()
                    && !rotary.isDisabled() && !rotary.isForceDisabled() && !rotary.isForceNoFireOneFrame()
                    && rotary.getCooldownRemaining() < .12f && !target.getFluxTracker().isOverloadedOrVenting();
            hold = Moci_ExcelsiorDoctrine.holdCannon(true, burstReady, target.getFluxLevel(), closeToBreak(target),
                    flux, railCost, escaping);
        }
        if (hold) {
            if (waitSince < 0f) waitSince = now;
            // The shield may be dissipating, the rotary may switch to PD or a friendly could cross the line.
            if (now - waitSince < .19f) cannon.setForceNoFireOneFrame(true);
            else {
                waitSince = -1f;
                releaseUntil = now + .52f;
            }
        } else {
            waitSince = -1f;
        }
    }
}
