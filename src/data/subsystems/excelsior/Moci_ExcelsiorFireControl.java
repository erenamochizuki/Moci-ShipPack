package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import data.scripts.weapons.misc.Moci_FluxShuntOnFireEffect;

/** Leave lead, line-of-fire, PD and missile selection to the actual weapon groups. */
final class Moci_ExcelsiorFireControl {
    private WeaponAPI cannon, rotary;
    private float waitSince = -1f, releaseUntil;
    private int cachedTier = -1;
    private float rotaryShieldDamage;
    private ShipAPI waitingFor;

    void clear() {
        waitSince = -1f;
        releaseUntil = 0f;
        waitingFor = null;
    }

    private void bind(ShipAPI ship) {
        for (WeaponAPI w : ship.getAllWeapons()) {
            if (Moci_FluxShuntOnFireEffect.RAIL.equals(w.getId())) cannon = w;
            if (Moci_FluxShuntOnFireEffect.ROTARY.equals(w.getId())) rotary = w;
        }
    }

    void advance(ShipAPI ship, ShipAPI target, float now, boolean escaping) {
        if (target == null || ship.isPhased() || ship.isHoldFire()) {
            clear();
            return;
        }
        if (cannon == null || rotary == null) bind(ship);
        if (cannon == null || rotary == null) return;
        if (waitingFor != target) {
            clear();
            waitingFor = target;
        }
        float flux = ship.getCurrFlux();
        int tier = Moci_FluxShuntOnFireEffect.tier(flux);
        if (tier != cachedTier) {
            cachedTier = tier;
            rotaryShieldDamage = Moci_FluxShuntOnFireEffect.damage(true, tier) + Moci_ExcelsiorBand.at(tier).shieldBonus();
        }
        var shield = target.getShield();
        boolean shielded = shield != null && shield.isOn() && shield.isWithinArc(ship.getLocation());
        var tracker = target.getFluxTracker();
        float room = target.getMaxFlux() - target.getCurrFlux();
        float dx = target.getLocation().x - ship.getLocation().x;
        float dy = target.getLocation().y - ship.getLocation().y;
        float reach = rotary.getRange() + target.getCollisionRadius();
        boolean burstReady = shielded && !rotary.isDisabled() && !rotary.isForceDisabled()
                && rotary.getCooldownRemaining() < .12f && dx * dx + dy * dy < reach * reach
                && rotary.distanceFromArc(target.getLocation()) < 8f && !tracker.isOverloadedOrVenting();
        if (burstReady) {
            var group = ship.getWeaponGroupFor(rotary);
            var gunner = group != null && group.isAutofiring() ? group.getAutofirePlugin(rotary) : null;
            if (gunner != null && (gunner.getTargetMissile() != null || gunner.getTargetShip() != null
                    && gunner.getTargetShip() != target)) burstReady = false;
        }
        boolean hold = false;
        if (shielded && tier > 0 && cannon.getCooldownRemaining() <= .05f && !cannon.isDisabled() && now >= releaseUntil) {
            float shieldHit = rotaryShieldDamage * shield.getFluxPerPointOfDamage();
            hold = Moci_ExcelsiorDoctrine.holdCannon(true, burstReady, target.getFluxLevel(),
                    room < shieldHit * 3f, flux, tier, escaping);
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
