package data.shipsystems.scripts.ai;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAIScript;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipwideAIFlags;
import data.subsystems.excelsior.Moci_ExcelsiorManeuvers;
import org.lwjgl.util.vector.Vector2f;

/**
 * Both drive specs use this adapter. The per-ship pilot runs once even if both callbacks arrive
 * on one tick. In particular, vanilla phase AI must not try to dump a full fuel reserve.
 */
public final class Moci_PhaseShuntDriveAI implements ShipSystemAIScript {
    private ShipAPI ship;
    private ShipwideAIFlags flags;
    private CombatEngineAPI engine;

    @Override
    public void init(ShipAPI ship, ShipSystemAPI system, ShipwideAIFlags flags, CombatEngineAPI engine) {
        this.ship = ship;
        this.flags = flags;
        this.engine = engine;
    }

    @Override
    public void advance(float amount, Vector2f missileDangerDir, Vector2f collisionDangerDir, ShipAPI target) {
        if (engine == null || ship == null || engine.isPaused() || amount <= 0f) return;
        Moci_ExcelsiorManeuvers.advanceAI(ship, engine, flags, target);
    }
}
