package mechcore;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import mechcore.camera.CameraAgent;
import mechcore.camera.CenteredCamera;
import org.json.JSONObject;
import java.util.HashSet;
import java.util.Set;

public final class MechCorePlugin extends BaseModPlugin {
    private static Set<String> enabledKeys(JSONObject entries) {
        Set<String> keys = new HashSet<>();
        for (var it = entries.keys(); it.hasNext();) {
            String key = (String) it.next();
            if (entries.optBoolean(key, false)) keys.add(key);
        }
        return keys;
    }

    @Override public void onApplicationLoad() throws Exception {
        try {
            if (!CameraAgent.healthy()) {
                Global.getLogger(MechCorePlugin.class).warn("First-person camera hooks are unavailable. Using the game view.");
                return;
            }
        } catch (NoClassDefFoundError missingAgent) {
            Global.getLogger(MechCorePlugin.class).warn("First-person camera agent is missing. See MechCore/README.md.");
            return;
        }
        JSONObject config = Global.getSettings().getMergedJSONForMod("data/config/mech_core/camera.json", "mech_core");
        JSONObject stabilized = config.optJSONObject("stabilizedTurnHulls");
        CenteredCamera.configure(enabledKeys(config.getJSONObject("hullmods")),
                enabledKeys(config.getJSONObject("reservedShiftHulls")),
                stabilized == null ? Set.of() : enabledKeys(stabilized));
    }
}
