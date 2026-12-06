package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;

/**
 * Entity checks that stay answerable after the owning battle has been destroyed.
 * CombatEngine.destroyInstance() nulls the engine's entity lists, so isEntityInPlay() on a
 * destroyed engine throws. Objects of the previous battle are closed from the next engine's
 * init, when the destroyed engine is no longer the current one.
 */
final class LiveBattle {
    private LiveBattle() { }

    static boolean inPlay(CombatEngineAPI engine, CombatEntityAPI entity) {
        return engine != null && entity != null && Global.getCombatEngine() == engine && engine.isEntityInPlay(entity);
    }
}
