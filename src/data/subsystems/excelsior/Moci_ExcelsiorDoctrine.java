package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.CombatAssignmentType;

/** Pure decisions for the two drives, flight controls and fire control. Flux is fuel on this hull. */
final class Moci_ExcelsiorDoctrine {
    enum Response { NONE, SHUNT, ROLL, PHASE }
    enum Approach { PROBE, PRESS, BREAK }

    private Moci_ExcelsiorDoctrine() {}

    static boolean canCollect(Moci_ExcelsiorThreats field, float room, boolean ready) {
        // The area pulse cannot pick individual objects. Allow for a second packet on the next simulation tick.
        float reserve = Math.max(field.pulseCost + 72f, room < 1700f ? 480f : 210f);
        return ready && !field.friendlyFire && field.gain > 0f && field.gain + field.entering <= room - reserve;
    }

    /** Don't spend the last charge on a stray hit when an active roll can already clear it. */
    static boolean collectDuringRoll(float gain, float trailing, float guided, float flux, boolean last) {
        if (last && guided < 320f && gain < (flux < 1200f ? 550f : 920f)) return false;
        return gain >= (flux < 1800f ? 240f : 660f) && (trailing < 190f || gain > 910f);
    }

    static Response defend(Moci_ExcelsiorThreats field, float flux, float room, int charges,
                           boolean ready, boolean roll, boolean cloak, boolean fragile, boolean critical, boolean takingHits) {
        boolean safe = canCollect(field, room, ready);
        float damage = field.incoming;
        float avoid = fragile ? 65f : 145f;
        boolean beam = field.beams > (fragile ? 100f : 255f);
        boolean sustained = takingHits || beam;
        // An unrelated shell being in range does not make a pulse a defense against
        // a lance or a projectile which the drive cannot remove.
        if (beam || field.bypass >= avoid) {
            if (roll) return Response.ROLL;
            if (cloak && flux > 460f) return Response.PHASE;
        }
        if (safe) {
            // Against staggered fire, let the roll cover the small first volley. Save the
            // pulse for the next heavy round, not just the first pellet to enter its radius.
            boolean save = charges == 1 && field.reloadDelay > 1.1f && flux > 1050f
                    && field.gain < 285f && field.guided < 140f && !fragile && !takingHits;
            if (save && roll && (damage >= 80f || sustained || critical && damage > 0f)) return Response.ROLL;
            if (save && !critical && !sustained && damage < 80f && field.pursuit == 0f) return Response.NONE;
            // Allow following projectiles to enter the pulse. Don't keep waiting for a bigger salvo at impact.
            boolean group = field.trailing >= 100f && field.gain + field.trailing < room - field.pulseCost - 100f;
            if (group && field.urgent == 0f && field.imminent < 130f && field.pursuit < 140f
                    && !sustained && !critical && !fragile) {
                return Response.NONE;
            }
            float refill = flux < 1200f ? 140f : flux < 3000f ? 260f : 450f;
            if (charges <= 1) refill = Math.max(560f, refill * 2f);
            float threshold = fragile ? 15f : charges <= 1 && flux > 3000f && (roll || cloak) ? 130f : 35f;
            boolean intercept = field.interceptable > 0f && (field.imminent >= threshold
                    || field.interceptable >= 325f);
            if (intercept || field.guided >= 320f || !sustained && field.gain >= refill) return Response.SHUNT;
        }

        // A roll does not break guidance. Burn down surplus fuel and collect the missiles on exit.
        if (!safe && cloak && flux > 1600f && field.imminent < 100f && (field.pursuit >= 280f
                || ready && field.seekers >= 2 && field.guided >= 600f && !field.friendlyFire)) return Response.PHASE;

        // A safe, closeable intercept takes priority over a six-second defensive cooldown.
        boolean closing = ready && !field.friendlyFire && field.bypass < avoid && damage > 0f && field.imminent == 0f
                && damage + field.gain - field.interceptable < room - field.pulseCost - 72f;
        if (sustained || !safe && field.pursuit >= avoid || !closing && (damage >= avoid || critical && damage > 0f)) {
            if (cloak && roll && charges == 0 && flux > 3200f && field.imminent < 175f && !sustained) return Response.PHASE;
            if (roll) return Response.ROLL;
            if (cloak && flux > (fragile || takingHits || field.imminent > 300f ? 460f : 950f)) return Response.PHASE;
        }
        return Response.NONE;
    }

    static boolean avoidBlast(float hull, float distance, float approach, float radius) {
        return hull < .095f && distance - Math.max(0f, approach) * .35f < radius + 72f;
    }

    static boolean breakContact(float hull, float lost, boolean underPressure) {
        return lost > .095f || lost > .04f && (hull < .7f || underPressure);
    }

    /** Keep a pressured mark in the firing cone even if the host AI acquires a fresh wingman. */
    static boolean keepPressure(float gap, float alignment, float hull, float flux, float alternative) {
        if (gap > 595f || alignment < .72f || flux < .72f && hull > .65f) return false;
        return Moci_ExcelsiorThreats.opportunity(hull, flux, false, gap, alignment) + 100f >= alternative;
    }

    static Approach approach(Approach current, boolean close, boolean underPressure, boolean vulnerable,
                             boolean protectedRun, float flux, float hull, boolean risky) {
        if (!close) return Approach.PROBE;
        if (vulnerable && !risky && (hull > .38f || protectedRun)) return Approach.PRESS;
        if (risky || !protectedRun && hull < .33f && underPressure) return Approach.BREAK;
        if (current == Approach.BREAK && !protectedRun && hull < .47f && flux < 900f && underPressure) return Approach.BREAK;
        if (flux >= 780f || protectedRun || hull > .6f || current == Approach.PRESS && !underPressure) return Approach.PRESS;
        return Approach.PROBE;
    }

    static boolean allowsPursuit(CombatAssignmentType assignment) {
        return assignment == null || switch (assignment) {
            case SEARCH_AND_DESTROY, INTERCEPT, ENGAGE, STRIKE, ASSAULT -> true;
            default -> false;
        };
    }

    static boolean pursue(float distanceSq, float lastContact, float flux, float hull, boolean opening) {
        return opening && distanceSq < 1800f * 1800f && lastContact < 3.5f && flux > 1700f && hull > .55f;
    }

    static boolean holdCannon(boolean shielded, boolean burstReady, float targetFlux,
                              boolean imminentBreak, float flux, int tier, boolean escaping) {
        if (!shielded || tier == 0) return false;
        // Never spend a high-value discharge just before the rotary knocks down a shield.
        return escaping && flux - 26f * tier < 950f || burstReady && targetFlux > .68f && imminentBreak;
    }
}
