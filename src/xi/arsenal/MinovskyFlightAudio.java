package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SoundPlayerAPI;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import java.util.List;
import org.lwjgl.util.vector.Vector2f;

/** One positional loop per flying ship. Cockpit alerts are owned separately by XiSoundscape. */
public final class MinovskyFlightAudio extends BaseEveryFrameCombatPlugin {
    private static final String REMOTE_FLIGHT = "coop.combat.minovskyFlight";
    private static final float AUDIBLE_FULL_DISTANCE = 350f;
    private static final float AUDIBLE_MAX_DISTANCE = 2600f;
    private CombatEngineAPI engine;

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (engine == null || engine.isPaused() || engine.isCombatOver()) return;
        SoundPlayerAPI sound = Global.getSoundPlayer();
        if (sound == null) return;
        ShipAPI listener = LocalCockpitAudio.resolve(engine);
        Vector2f listenerPosition = listener == null ? sound.getListenerPos() : listener.getLocation();
        float now = engine.getTotalElapsedTime(false);
        for (ShipAPI ship : engine.getShips()) {
            if (!ship.isAlive() || ship.isHulk() || ship.wasRemoved() || ship.isStationModule()) continue;
            ShipSystemAPI system = ship.getSystem();
            if (system == null || !MinovskyFlightStats.SYSTEM_ID.equals(system.getId())) continue;
            float level = audibleLevel(ship, system, now);
            if (level <= 0f) continue;
            float volume = level * distanceGain(listenerPosition, ship.getLocation());
            if (volume > 0f) {
                sound.playLoop(XiSoundscape.FLIGHT_SOUND, ship, 1f, volume, ship.getLocation(), ship.getVelocity());
            }
        }
    }

    private static float audibleLevel(ShipAPI ship, ShipSystemAPI system, float now) {
        Object synced = ship.getCustomData().get(REMOTE_FLIGHT);
        if (synced instanceof float[] frame && frame.length == 2) {
            return now - frame[1] <= .75f ? frame[0] : 0f;
        }
        return system.isOn() || system.isActive() ? Math.max(0f, Math.min(1f, system.getEffectLevel())) : 0f;
    }

    static float distanceGain(Vector2f listener, Vector2f source) {
        if (listener == null) return 1f;
        float distance = (float) Math.hypot(listener.x - source.x, listener.y - source.y);
        return Math.max(0f, Math.min(1f, (AUDIBLE_MAX_DISTANCE - distance)
                / (AUDIBLE_MAX_DISTANCE - AUDIBLE_FULL_DISTANCE)));
    }
}
