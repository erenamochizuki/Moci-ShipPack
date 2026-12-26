package data.subsystems.excelsior;

import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;

/** An emergency can spend part of the normal reserve, never the last safety margin. */
final class Moci_ExcelsiorPurge {
    private Moci_ExcelsiorPurge() {}

    static boolean candidate(Moci_ExcelsiorThreats f, float room, boolean evasionAvailable) {
        if (f.friendlyFire || f.crowded || f.beams > 0f || f.residual > 0f || f.entering > 0f
                || f.emitter != null || f.gain <= 0f
                || !Moci_PhaseShuntDriveStats.fitsAutoShunt(room - f.pulseCost, f.gain)) return false;
        // A roll beats a single straight shot. Seekers can turn around and hit us again.
        return f.guided >= 1050f && f.seekers >= 2 || !evasionAvailable
                && f.interceptable >= 820f && f.imminent >= 480f;
    }
}
