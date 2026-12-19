package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;

/** A deliberate overload is a last resort outside enemy gun range, not a way to refill. */
final class Moci_ExcelsiorPurge {
    private Moci_ExcelsiorPurge() {}

    // On 0.98a a stock 50 dissipation, 0.5 overload multiplier reactor measured 2.6 s for
    // +30, 4.0 s for +100, and 7.5 s for +300. Estimate conservatively, not a damage guarantee.
    static float estimate(float excess, float dissipation, float durationMultiplier) {
        if (excess <= 0f) return 0f;
        float rate = Math.max(1f, Math.min(50f, dissipation));
        return Math.max(0f, durationMultiplier) * (4f + 2f * excess / rate);
    }

    static boolean candidate(Moci_ExcelsiorThreats f, float room, boolean evasionAvailable) {
        if (f.friendlyFire || f.crowded || f.beams > 0f || f.residual > 0f || f.entering > 0f
                || f.emitter != null || f.gain <= 0f || room <= f.pulseCost) return false;
        // A roll beats a single straight shot. A pack of seekers can turn around and hit us again.
        return f.guided >= 1050f && f.seekers >= 2 || !evasionAvailable
                && f.interceptable >= 820f && f.imminent >= 480f;
    }

    static boolean survivable(float seconds, float hp, float armorFraction, float hullDamage) {
        if (seconds == 0f) return true;
        // A ~0.1 s roll of the reactor dice has a 20% chance to arc for 125. Budget
        // several hits beyond the mean and leave enough HP even after armor loss.
        float expected = seconds * 2f;
        float reserve = 95f + (expected + 2.1f * (float) Math.sqrt(.8f * expected)) * 65f * hullDamage;
        return seconds <= 2.7f && armorFraction >= .91f && hp > reserve;
    }

    static boolean accept(ShipAPI ship, CombatEngineAPI engine, Moci_ExcelsiorThreats f, boolean evasionAvailable) {
        float room = ship.getMaxFlux() - ship.getCurrFlux();
        if (!candidate(f, room, evasionAvailable)) return false;
        // Even when the excess is zero the ordinary decision keeps a reserve. A dangerous
        // missile pack can spend that reserve without accepting an overload.
        float excess = f.gain + f.pulseCost - room;
        if (excess <= 0f) return true;
        if (ship.getHullLevel() < .90f || ship.getEngineController().isFlamedOut()) return false;
        var stats = ship.getMutableStats();
        var duration = stats.getOverloadTimeMod();
        // Use the actual effective duration, including equipment, damage and temporary bonuses.
        if (duration.computeEffective(4f) >= 4f) return false;
        float seconds = duration.computeEffective(estimate(excess, stats.getFluxDissipation().getModifiedValue(), 1f));
        if (seconds > 2.7f) return false;
        var armor = ship.getArmorGrid();
        float total = 0f, max = 0f;
        float minimum = armor.getMaxArmorInCell() * .33f;
        for (float[] row : armor.getGrid()) {
            max += row.length * armor.getMaxArmorInCell();
            for (float cell : row) {
                // A small breach can be lethal even when the average still looks pristine.
                if (cell < minimum) return false;
                total += cell;
            }
        }
        if (!survivable(seconds, ship.getHitpoints(), total / Math.max(1f, max),
                stats.getHullDamageTakenMult().getModifiedValue())) return false;
        // The short-range tactical grid does not see fast weapons fired from farther out.
        // Only pay for this extra check when an actual overload is being considered.
        float range = Moci_PhaseShuntDriveStats.range(ship);
        for (var missile : engine.getMissiles()) {
            if (missile.getOwner() == ship.getOwner() || missile.isExpired() || missile.isFizzling()
                    || missile.isFlare() || missile.didDamage() || !missile.isGuided()) continue;
            float x = missile.getLocation().x - ship.getLocation().x, y = missile.getLocation().y - ship.getLocation().y;
            float distanceSquared = x * x + y * y;
            float reach = 120f + (missile.getMaxSpeed() + ship.getMaxSpeed()) * seconds;
            if (distanceSquared <= range * range || distanceSquared > reach * reach) continue;
            if (Moci_ExcelsiorThreats.tracking(ship, missile, distanceSquared)) return false;
        }
        var fog = engine.getFogOfWar(ship.getOwner());
        for (ShipAPI unit : engine.getShips()) {
            if (!unit.isAlive() || unit.getOwner() == ship.getOwner() || unit.getOwner() == 100
                    || unit.isShuttlePod() || fog != null && !fog.isVisible(unit)) continue;
            float dx = unit.getLocation().x - ship.getLocation().x, dy = unit.getLocation().y - ship.getLocation().y;
            float distance = (float) Math.sqrt(dx * dx + dy * dy);
            float closing = ((ship.getVelocity().x - unit.getVelocity().x) * dx
                    + (ship.getVelocity().y - unit.getVelocity().y) * dy) / Math.max(distance, 1f);
            float clearance = distance - unit.getCollisionRadius() - Math.max(0f, closing + 100f) * seconds;
            if (clearance <= 1250f) return false;
            for (var gun : unit.getAllWeapons()) {
                if (!gun.isDecorative() && !gun.isDisabled() && (!gun.usesAmmo() || gun.getAmmo() > 0)
                        && gun.getRange() + 190f > clearance) return false;
            }
        }
        return true;
    }
}
