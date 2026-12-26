package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.CombatAssignmentType;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import com.fs.starfarer.api.combat.ShipwideAIFlags.AIFlags;
import data.shipsystems.scripts.phase.Moci_ExcelsiorPhaseStats;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

import static data.subsystems.excelsior.Moci_ExcelsiorDoctrine.Approach;
import static data.subsystems.excelsior.Moci_ExcelsiorDoctrine.Response;

/** Per-flight tactical layer. The host AI still owns orders, aiming, paths and collision avoidance. */
final class Moci_ExcelsiorTactics implements DamageTakenModifier, DamageListener {
    private final ShipAPI ship;
    private final Moci_ExcelsiorThreats field = new Moci_ExcelsiorThreats();
    private final Moci_ExcelsiorAttackRun run = new Moci_ExcelsiorAttackRun();
    private final Moci_ExcelsiorFlank flank = new Moci_ExcelsiorFlank();
    private final Moci_ExcelsiorPhaseRoute route = new Moci_ExcelsiorPhaseRoute();
    final Moci_ExcelsiorFireControl weapons = new Moci_ExcelsiorFireControl();
    private Approach mode = Approach.PROBE;
    private Response response = Response.NONE;
    private boolean reverse, controlled;
    private float nextScan, lastPulse = -1f, lastOrder = -1f, lastUpdate = -1f;
    private float previousHull, recentLoss, recentDirectLoss, explosionDamage;
    private boolean explosionHit;
    private float phaseStart = -1f, collectUntil, nextArmorCheck;
    private boolean servicing, crossing, commit, awaitingCloak;
    private ShipAPI target;
    private ShipAPI pursuit, contact;
    private float nextContactCheck;
    private float pursueUntil;
    private float lastContact = -10f, nextOrderCheck;
    private boolean freeToPursue, freeToSwitch;
    private float holdTargetUntil, crossfireUntil;
    private boolean inGap;

    Moci_ExcelsiorTactics(ShipAPI ship) {
        this.ship = ship;
    }

    @Override
    public String modifyDamageTaken(Object param, CombatEntityAPI target, DamageAPI damage,
                                    Vector2f point, boolean shieldHit) {
        // Only the modifier sees the actual projectile. The damage report names its firing ship.
        explosionHit = controlled && target == ship && !shieldHit && param instanceof DamagingProjectileAPI p
                && (p.getExplosionSpecIfExplosion() != null || Moci_ExcelsiorThreats.proximityRound(p));
        return null;
    }

    @Override
    public void reportDamageApplied(Object source, CombatEntityAPI target, ApplyDamageResultAPI result) {
        if (target != ship) return;
        if (explosionHit && result != null) explosionDamage += Math.max(0f, result.getDamageToHull());
        explosionHit = false;
    }

    void release() {
        if (!controlled) return;
        controlled = false;
        nextContactCheck = 0f;
        contact = pursuit = target = field.nearest = field.second = field.emitter = field.opening = null;
        run.clear();
        flank.clear();
        nextScan = collectUntil = recentLoss = recentDirectLoss = explosionDamage = nextArmorCheck = 0f;
        field.breached = false;
        servicing = crossing = commit = awaitingCloak = false;
        route.reset();
        lastPulse = -1f;
        lastContact = -10f;
        nextOrderCheck = 0f;
        holdTargetUntil = crossfireUntil = 0f;
        freeToPursue = freeToSwitch = false;
        lastUpdate = lastOrder = phaseStart = -1f;
        mode = Approach.PROBE;
        response = Response.NONE;
        reverse = false;
        weapons.clear();
    }

    boolean activate(CombatEngineAPI engine, boolean roll) {
        if (!controlled || ship.getShipAI() == null || engine.getTotalElapsedTime(false) - lastUpdate > .12f) return false;
        return roll ? response == Response.ROLL : reverse;
    }

    boolean needsTransitPilot() {
        return controlled && flank.active() && ship.getPhaseCloak() != null && ship.getPhaseCloak().isActive()
                && !ship.isRetreating() && !ship.isDirectRetreat() && ship.isAlive();
    }

    void advance(CombatEngineAPI engine, ShipwideAIFlags flags, ShipAPI assigned, boolean rollReady, boolean turnReady) {
        if (engine == null || engine.isPaused() || !ship.isAlive() || flags == null || ship.getShipAI() == null) {
            release();
            return;
        }
        float now = engine.getTotalElapsedTime(false);
        if (lastUpdate == now) return;
        float hull = ship.getHullLevel();
        if (controlled) {
            float elapsed = now - lastUpdate;
            float lost = Math.max(0f, previousHull - hull);
            // Keep the retreat/phase response to actual hull loss. An explosion that already
            // hit bare hull must not reappear as a reason to roll on the following frame.
            float blast = explosionDamage > 0f ? explosionDamage / Math.max(1f, ship.getMaxHitpoints()) : 0f;
            recentLoss = Math.max(0f, recentLoss - elapsed * .23f) + lost;
            recentDirectLoss = Math.max(0f, recentDirectLoss - elapsed * .23f) + Math.max(0f, lost - blast);
        }
        explosionDamage = 0f;
        explosionHit = false;
        previousHull = hull;
        lastUpdate = now;
        controlled = true;
        response = Response.NONE;
        reverse = false;
        ShipSystemAPI system = ship.getSystem(), cloak = ship.getPhaseCloak();
        if (system == null || cloak == null || ship.isLanding() || ship.controlsLocked()
                || ship.getTravelDrive() != null && ship.getTravelDrive().isActive()) {
            if (flank.active()) flank.cancel();
            return;
        }
        flags.setFlag(AIFlags.DO_NOT_VENT, .18f);
        if (now >= nextArmorCheck || ship.isPhased() && field.breached) {
            field.breached = depletedArmor(ship);
            nextArmorCheck = now + .24f;
        }
        if (now >= nextScan || field.incoming > 0f || field.gain > 0f || system.isChargeup()) {
            boolean unprotected = !ship.isPhased() && !rollReady && !Moci_ExcelsiorManeuvers.maneuvering(ship)
                    && (system.isOutOfAmmo() || system.getCooldownRemaining() > .24f)
                    && (ship.getCurrFlux() < 460f || cloak.getCooldownRemaining() > .24f);
            inGap = unprotected;
            field.scan(engine, ship, unprotected);
            // Don't commit to a firing lock just because a nearby opponent disappeared for a dash.
            if (field.closeHostiles >= 2) crossfireUntil = now + .48f;
            ShipAPI selected = chooseTarget(engine, flags, assigned);
            if (selected != target) lastContact = -10f;
            target = selected;
            nextScan = now + .031f;
        }
        boolean maneuver = Moci_ExcelsiorManeuvers.maneuvering(ship);
        boolean fragile = ship.getHullLevel() < .50f;
        boolean overloaded = ship.getFluxTracker().isOverloadedOrVenting();
        boolean retreat = ship.isRetreating() || ship.isDirectRetreat();
        if (now >= nextOrderCheck) {
            var fleet = engine.getFleetManager(ship.getOwner());
            var tasks = fleet == null ? null : fleet.getTaskManager(ship.isAlly());
            var order = tasks == null ? null : tasks.getAssignmentFor(ship);
            freeToPursue = tasks != null && !tasks.isInFullRetreat()
                    && Moci_ExcelsiorDoctrine.allowsPursuit(order == null ? null : order.getType());
            freeToSwitch = freeToPursue && (order == null
                    || order.getType() == CombatAssignmentType.SEARCH_AND_DESTROY);
            nextOrderCheck = now + .20f;
        }
        boolean arcThreat = field.emitter != null && field.empEdge >= -30f && field.emitter.getSystem().isActive();
        if (flank.active() && (!freeToPursue || retreat || overloaded || flank.target() != target
                || field.obstacle || flags.hasFlag(AIFlags.AVOIDING_BORDER) || flags.hasFlag(AIFlags.ESCORT_OTHER_SHIP))) {
            flank.cancel();
        }
        boolean critical = flags.hasFlag(AIFlags.IN_CRITICAL_DPS_DANGER) || arcThreat;
        float flux = ship.getCurrFlux();
        boolean takingHits = arcThreat || Moci_ExcelsiorDoctrine.breakContact(hull, recentLoss, critical);
        field.blastPressure = takingHits && !arcThreat
                && !Moci_ExcelsiorDoctrine.breakContact(hull, recentDirectLoss, critical);
        boolean ready = !overloaded && !ship.isPhased() && now - lastPulse >= .12f
                && system.getState() == ShipSystemAPI.SystemState.IDLE && !system.isOutOfAmmo()
                && AIUtils.canUseSystemThisFrame(ship);

        // The drive consumes its targets in the IN callback. A cached projectile is no longer a threat.
        boolean pulsePending = system.isChargeup() || now - lastPulse < .045f;
        if (!overloaded && !maneuver && !ship.isPhased() && !pulsePending) {
            response = Moci_ExcelsiorDoctrine.defend(field, flux, ship.getMaxFlux() - flux, system.getAmmo(),
                    ready, rollReady, cloak.getState() == ShipSystemAPI.SystemState.IDLE, fragile, critical, takingHits);
            if (ready && response != Response.SHUNT && !takingHits && !critical
                    && Moci_ExcelsiorPurge.candidate(field, ship.getMaxFlux() - flux,
                    rollReady || cloak.getState() == ShipSystemAPI.SystemState.IDLE && flux > 460f)) {
                response = Response.SHUNT;
            }
        }

        commit = false;
        if (Moci_ExcelsiorManeuvers.turning(ship)) {
            mode = Approach.BREAK;
            if (overloaded) return;
            if (flank.active()) Moci_ExcelsiorFlank.brake(ship);
            // Align for the first legal shot without starting a new attack run during recovery.
            if (Moci_ExcelsiorManeuvers.canAimDuringTurn(ship) && !retreat && freeToPursue
                    && !flags.hasFlag(AIFlags.AVOIDING_BORDER) && !flags.hasFlag(AIFlags.ESCORT_OTHER_SHIP)
                    && !field.obstacle && Moci_ExcelsiorThreats.valid(ship, target, engine.getFogOfWar(ship.getOwner()))) {
                run.lock(ship, target);
                run.face(ship);
            }
            return;
        }
        if (!retreat) steer(flags, maneuver, overloaded, flux);
        else mode = Approach.BREAK;
        if (overloaded) return;
        weapons.advance(ship, target, now, mode == Approach.BREAK,
                field.closeHostiles >= 2 || takingHits || fragile || critical, retreat);
        // A native ship explosion misses a rolling ship, but a cloak can outlast a delayed kill.
        boolean nearBlast = !retreat && target != null && !ship.isPhased()
                && Moci_ExcelsiorDoctrine.avoidBlast(target.getHullLevel(), run.distance, run.closing,
                target.getShipExplosionRadius());
        if (!maneuver && !pulsePending && nearBlast) {
            if (cloak.getState() == ShipSystemAPI.SystemState.IDLE && cloak.canBeActivated()
                    && Moci_ExcelsiorPhaseStats.hasStartFuel(cloak, flux)) {
                response = Response.PHASE;
            } else if (rollReady) response = Response.ROLL;
        }

        if (maneuver) {
            // The roll prevents collisions, but it need not waste an entire salvo passing overhead.
            if (ready && !nearBlast && Moci_ExcelsiorDoctrine.collectDuringRoll(field.gain, field.trailing, field.guided,
                    flux, system.getAmmo() == 1 && field.reloadDelay > 1.1f)
                    && Moci_ExcelsiorDoctrine.canCollect(field, ship.getMaxFlux() - flux, true)) pulse(now);
            recentLoss = recentDirectLoss = 0f;
            return;
        }
        if (pulsePending) {
            ship.blockCommandForOneFrame(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK);
            return;
        }
        if (response == Response.SHUNT || response == Response.NONE && now < collectUntil
                && field.gain >= (flux > 3300f ? 410f : 130f)
                && !Moci_ExcelsiorDoctrine.reservePulse(field, system.getAmmo(), fragile, takingHits)
                && Moci_ExcelsiorDoctrine.canCollect(field, ship.getMaxFlux() - flux, ready)) {
            response = Response.SHUNT;
            pulse(now);
            return;
        }
        if (flank.active() && !ship.isPhased() && !cloak.isActive()) {
            if (response == Response.NONE && turnReady && !field.overlap && field.imminent < 60f && !critical) {
                reverse = flank.reverse(ship, now);
                if (reverse) return;
            } else flank.cancel();
        }
        if (response == Response.NONE && !retreat && !critical && !ship.isPhased()
                && !flags.hasFlag(AIFlags.RUN_QUICKLY) && !field.overlap && field.incoming < 60f
                && field.beams < 100f && !system.isChargeup()) {
            reverse = turnReady && mode != Approach.BREAK && now >= crossfireUntil && !flags.hasFlag(AIFlags.AVOIDING_BORDER)
                    && shouldReverse(ship, target);
            if (!reverse && !nearBlast && commit && rollReady && field.closeHostiles <= 1 && !field.crowded && field.emitter == null
                    && Moci_ExcelsiorAttackRun.boostIntercept(run.gap, run.closing, run.alignment, flux,
                    cloak.getState() == ShipSystemAPI.SystemState.IDLE, hull)) {
                response = Response.ROLL;
            }
        }
        manageCloak(engine, cloak, now, flux, retreat, turnReady);
    }

    private void pulse(float now) {
        float room = ship.getMaxFlux() - ship.getCurrFlux() - field.pulseCost;
        Moci_ExcelsiorFireControl.reserveShunt(ship, room - field.gain - field.entering);
        ship.useSystem();
        lastPulse = now;
        nextScan = now;
        collectUntil = 0f;
        ship.blockCommandForOneFrame(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK);
    }

    private ShipAPI chooseTarget(CombatEngineAPI engine, ShipwideAIFlags flags, ShipAPI assigned) {
        var fog = engine.getFogOfWar(ship.getOwner());
        if (flank.active() && Moci_ExcelsiorThreats.valid(ship, flank.target(), fog)) return flank.target();
        ShipAPI locked = ship.getShipTarget();
        boolean valid = Moci_ExcelsiorThreats.valid(ship, locked, fog);
        boolean maySwitch = freeToSwitch && !ship.isRetreating() && !ship.isDirectRetreat()
                && !flags.hasFlag(AIFlags.ESCORT_OTHER_SHIP) && !flags.hasFlag(AIFlags.AVOIDING_BORDER)
                && !flags.hasFlag(AIFlags.DO_NOT_PURSUE) && !Moci_ExcelsiorManeuvers.turning(ship);
        // A short displacement can clear the host's lock. Remember the damaged mark but
        // never aim at an invisible ship or pursue a ship past an explicit fleet order.
        if (!maySwitch || lastUpdate >= pursueUntil) pursuit = null;
        if (maySwitch && !field.obstacle && !field.overlap) {
            if (pursuit != null && Moci_ExcelsiorThreats.valid(ship, pursuit, fog) && canFinish(pursuit)) {
                if (locked != pursuit) ship.setShipTarget(pursuit);
                return pursuit;
            }
            if (Moci_ExcelsiorThreats.valid(ship, target, fog) && canFinish(target)) {
                pursuit = target;
                pursueUntil = lastUpdate + 1.1f;
                if (locked != target) ship.setShipTarget(target);
                return target;
            }
        }
        if (maySwitch && Moci_ExcelsiorThreats.valid(ship, target, fog) && keepTarget(target)) {
            if (target != locked) ship.setShipTarget(target);
            return target;
        }
        if (maySwitch && field.opening != null && field.opening != locked
                && (!valid || lastUpdate >= holdTargetUntil && worthSwitching(locked))) {
            // A faster wingman may cut across the guns while the original target flees.
            // Let the same mark drive the hardpoints and the intercept, not two opposing turns.
            ship.setShipTarget(field.opening);
            holdTargetUntil = lastUpdate + .85f;
            return field.opening;
        }
        // Do not wait for the host to select a distant carrier while its fighters are closing.
        // Restrict the earlier approach to small fights and ships that are free to choose targets.
        if (!maySwitch || field.opening != null || field.obstacle || field.overlap
                || ship.getHullLevel() < .60f || recentLoss > .04f || ship.getFluxTracker().isOverloadedOrVenting()) {
            contact = null;
        } else if (lastUpdate >= nextContactCheck) {
            nextContactCheck = lastUpdate + .25f;
            contact = Moci_ExcelsiorThreats.smallEngagement(engine, ship, fog);
        }
        if (valid) return locked;
        if (Moci_ExcelsiorThreats.valid(ship, assigned, fog)) return assigned;
        if (Moci_ExcelsiorThreats.valid(ship, contact, fog)) {
            ship.setShipTarget(contact);
            return contact;
        }
        if (flags.getCustom(AIFlags.MANEUVER_TARGET) instanceof ShipAPI t
                && Moci_ExcelsiorThreats.valid(ship, t, fog)) return t;
        return field.nearest;
    }

    private boolean canFinish(ShipAPI unit) {
        if (unit.getHullLevel() > .7f && unit.getFluxLevel() < .86f && !unit.getFluxTracker().isOverloadedOrVenting())
            return false;
        float dx = unit.getLocation().x - ship.getLocation().x;
        float dy = unit.getLocation().y - ship.getLocation().y;
        float reach = unit.getCollisionRadius() + 765f;
        float d2 = dx * dx + dy * dy;
        if (d2 > reach * reach) return false;
        double heading = Math.toRadians(ship.getFacing());
        float along = dx * (float) Math.cos(heading) + dy * (float) Math.sin(heading);
        return along > 0f && along * along > .18f * d2;
    }

    private boolean keepTarget(ShipAPI unit) {
        if (field.overlap || field.obstacle) return false;
        float dx = unit.getLocation().x - ship.getLocation().x;
        float dy = unit.getLocation().y - ship.getLocation().y;
        float reach = unit.getCollisionRadius() + 710f;
        float squared = dx * dx + dy * dy;
        if (squared >= reach * reach) return false;
        double a = Math.toRadians(ship.getFacing());
        float forward = (float) (dx * Math.cos(a) + dy * Math.sin(a));
        if (forward <= 0f) return false;
        if (unit.getHullLevel() <= .26f || unit.getFluxTracker().isOverloadedOrVenting()) return true;
        float distance = Math.max(1f, (float) Math.sqrt(squared));
        return Moci_ExcelsiorDoctrine.keepPressure(distance - unit.getCollisionRadius(), forward / distance,
                unit.getHullLevel(), unit.getFluxLevel(), field.openingScore);
    }

    private boolean worthSwitching(ShipAPI locked) {
        float dx = locked.getLocation().x - ship.getLocation().x;
        float dy = locked.getLocation().y - ship.getLocation().y;
        float distance = Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
        double a = Math.toRadians(ship.getFacing());
        float alignment = (float) (dx * Math.cos(a) + dy * Math.sin(a)) / distance;
        float current = Moci_ExcelsiorThreats.opportunity(locked, distance - locked.getCollisionRadius(), alignment);
        return field.openingScore > current + 215f;
    }

    private void manageCloak(CombatEngineAPI engine, ShipSystemAPI cloak, float now, float flux, boolean retreat, boolean turnReady) {
        float seconds = Moci_ExcelsiorPhaseStats.remaining(ship);
        boolean mayFly = freeToPursue && !retreat && (!field.obstacle || field.overlap)
                && !ship.getAIFlags().hasFlag(AIFlags.AVOIDING_BORDER);
        if (cloak.getState() != ShipSystemAPI.SystemState.IDLE) awaitingCloak = false;
        if (cloak.isChargedown()) {
            if (flank.active()) Moci_ExcelsiorFlank.brake(ship);
            return;
        }
        if (ship.isPhased() || cloak.isOn()) {
            recentLoss = recentDirectLoss = 0f;
            if (phaseStart < 0f) {
                phaseStart = now;
                route.reset();
            }
            boolean repair = servicing && (ship.getHullLevel() < .94f || field.breached && seconds > 2.2f) && seconds > .95f;
            boolean approach = crossing && commit && run.gap > 480f && seconds > 1.1f && now - phaseStart < .55f;
            boolean reached = !flank.active() || flank.advance(ship, now, seconds);
            boolean release = (!flank.active() || reached) && route.plan(engine, ship, target, mayFly && !flank.active(), repair || approach, now,
                    now - phaseStart, seconds, field);
            if (cloak.isStateActive() && release) {
                // deactivate() jumps directly to cooldown. Toggle like a player so OUT protects
                // the ship while it travels to the point the route planner tested.
                ship.giveCommand(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK, null, 0);
                if (flank.active()) flank.leaving(now);
                collectUntil = now + cloak.getChargeDownDur() + .35f;
                lastOrder = now;
            } else if (flux > Moci_ExcelsiorPhaseStats.stopFuel(cloak)) {
                ship.blockCommandForOneFrame(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK);
            }
            return;
        }
        phaseStart = -1f;
        boolean repair = !field.overlap && (ship.getHullLevel() < .77f && seconds > 1.65f
                || field.breached && seconds > 3.1f)
                && (mode != Approach.PRESS || ship.getHullLevel() < .56f || run.gap > 680f);
        boolean damaged = ship.getEngineController().isFlamedOut() && seconds > .68f;
        boolean intercept = !retreat && commit && seconds > 1.85f && run.alignment > .84f && field.emitter == null
                && run.gap > 740f && run.gap < 1490f && run.closing < 140f;
        boolean cut = mayFly && turnReady && commit && !reverse && now - lastOrder > .23f
                && cloak.getState() == ShipSystemAPI.SystemState.IDLE && field.guided < 600f
                && flank.start(engine, ship, target, run, field, seconds, now);
        if (cut) response = Response.PHASE;
        // An order on the last roll tick can still meet the subsystem's one-frame
        // interlock. Retry once only if the cloak is still idle and the threat remains.
        boolean retry = awaitingCloak && response == Response.PHASE && now - lastOrder >= .024f
                && now - lastOrder < .23f;
        if ((response == Response.PHASE || response == Response.NONE && !reverse && (repair || damaged || intercept))
                && (now - lastOrder >= .23f || retry) && cloak.getState() == ShipSystemAPI.SystemState.IDLE) {
            servicing = repair || damaged;
            crossing = intercept;
            awaitingCloak = !retry;
            ship.giveCommand(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK, null, 0);
            lastOrder = now;
        } else if (!retreat || response == Response.ROLL) {
            ship.blockCommandForOneFrame(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK);
        }
    }

    private static boolean depletedArmor(ShipAPI ship) {
        var armor = ship.getArmorGrid();
        float limit = armor.getMaxArmorInCell() * .42f;
        int lost = 0;
        for (float[] row : armor.getGrid()) {
            for (float cell : row) if (cell < limit && ++lost >= 4) return true;
        }
        return false;
    }

    private void steer(ShipwideAIFlags flags, boolean maneuver, boolean overloaded, float flux) {
        if (target == null) {
            mode = Approach.PROBE;
            return;
        }
        run.lock(ship, target);
        boolean exposed = target.getFluxTracker().isOverloadedOrVenting()
                || target.getFluxLevel() > .82f || target.getHullLevel() < .27f;
        boolean close = run.gap < 1380f;
        boolean approachContact = !close && contact == target && run.distance <= Moci_ExcelsiorThreats.CONTACT_RANGE
                && freeToSwitch && ship.getHullLevel() >= .60f && recentLoss <= .04f
                && !flags.hasFlag(AIFlags.DO_NOT_PURSUE);
        if (close) lastContact = lastUpdate;
        boolean follow = !close && Moci_ExcelsiorDoctrine.pursue(run.distance * run.distance, lastUpdate - lastContact,
                flux, ship.getHullLevel(), exposed) && !flags.hasFlag(AIFlags.DO_NOT_PURSUE);
        boolean pressure = field.closeHostiles > 1 || field.incoming > 85f || field.beams > 115f;
        boolean risky = overloaded || field.overlap || !maneuver && (recentLoss > .14f
                || field.closeHostiles >= 3 && flux < 720f && ship.getHullLevel() < .6f);
        mode = Moci_ExcelsiorDoctrine.approach(mode, close || follow || approachContact, pressure, exposed,
                maneuver, flux, ship.getHullLevel(), risky);
        if (!freeToPursue || flags.hasFlag(AIFlags.AVOIDING_BORDER) || flags.hasFlag(AIFlags.ESCORT_OTHER_SHIP)
                || field.obstacle) return;
        if (!maneuver && !overloaded && !ship.isPhased() && !field.crowded && !flank.active()
                && response == Response.NONE && Math.abs(field.lateral) >= 50f) {
            // Keep the main battery tracking while nothing is available to absorb a hit.
            run.evade(ship, field.lateral > 0f);
            return;
        }
        if (inGap && !maneuver && !overloaded && !ship.isPhased() && !flank.active()
                && !field.overlap && !exposed && response == Response.NONE && run.gap < 520f
                && run.alignment > .62f && ship.getSystem().isOutOfAmmo()) {
            // Start moving off the nose before a heavy shot is in flight; from this
            // distance the time of flight can be shorter than our acceleration time.
            run.slip(ship, target);
            return;
        }
        if (mode == Approach.BREAK) {
            flags.setFlag(AIFlags.BACK_OFF, .12f);
            return;
        }
        if (mode != Approach.PRESS) return;
        commit = true;
        flags.setFlag(AIFlags.DO_NOT_BACK_OFF, .16f);
        flags.setFlag(AIFlags.HARASS_MOVE_IN, .16f);
        if (follow || exposed || run.gap > 650f) flags.setFlag(AIFlags.PURSUING, .16f);
        if (flank.active()) return;
        if (approachContact) {
            if (!ship.isPhased()) run.closeOnContact(ship);
            return;
        }
        if (!ship.isPhased()) run.commit(ship, target, maneuver, exposed, flux < 900f && !ship.getSystem().canBeActivated(),
                field, flank.orbitSide(ship, target, lastUpdate));
        run.face(ship);
    }

    static boolean shouldReverse(ShipAPI ship, ShipAPI target) {
        if (target == null || ship.isRetreating() || ship.isDirectRetreat()) return false;
        float dx = target.getLocation().x - ship.getLocation().x;
        float dy = target.getLocation().y - ship.getLocation().y;
        float reach = 900f + target.getCollisionRadius();
        if (dx * dx + dy * dy > reach * reach) return false;
        float vx = target.getVelocity().x - ship.getVelocity().x;
        float vy = target.getVelocity().y - ship.getVelocity().y;
        // Confirm an actual pass, then check the projected aim point at the end of the firing lock.
        float leadX = dx + 1.2f * vx, leadY = dy + 1.2f * vy;
        if (leadX * leadX + leadY * leadY > reach * reach) return false;
        return behind(ship.getFacing(), dx + .28f * vx, dy + .28f * vy)
                && behind(ship.getFacing(), leadX, leadY);
    }

    static boolean behind(float facing, float dx, float dy) {
        double r = Math.toRadians(facing);
        double ahead = dx * Math.cos(r) + dy * Math.sin(r);
        return ahead < -70 && ahead * ahead > .55 * (dx * dx + dy * dy);
    }
}
