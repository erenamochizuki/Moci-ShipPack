package data.missions.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.ModManagerAPI;
import com.fs.starfarer.api.SettingsAPI;

import org.apache.log4j.Level;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** No real common folder, SWP score, campaign sector or Nex installation required. */
public final class RiptideRegression {
    public static void main(String[] args) {
        SettingsAPI previous = Global.getSettings();
        Map<String, String> common = new HashMap<>();
        int[] writes = {0};
        boolean[] readOnly = {true};
        var loader = SettingsAPI.class.getClassLoader();
        var mods = Proxy.newProxyInstance(loader, new Class<?>[]{ModManagerAPI.class}, (o, m, a) -> {
            if (m.getName().equals("isModEnabled") && "nexerelin".equals(a[0])) return false;
            throw new AssertionError(m.getName());
        });
        var settings = (SettingsAPI) Proxy.newProxyInstance(loader, new Class<?>[]{SettingsAPI.class},
                (o, m, a) -> switch (m.getName()) {
                    case "getModManager" -> mods;
                    case "fileExistsInCommon" -> common.containsKey(a[0]);
                    case "readTextFileFromCommon" -> common.get(a[0]);
                    case "writeTextFileToCommon" -> {
                        if (readOnly[0]) throw new IOException("Read-only test directory");
                        common.put((String) a[0], (String) a[1]);
                        writes[0]++;
                        yield null;
                    }
                    default -> throw new AssertionError(m.getName());
                });
        var logger = Global.getLogger(Moci_RiptideUnlock.class);
        Level previousLevel = logger.getLevel();
        try {
            Global.setSettings(settings);
            Moci_RiptideUnlock.restore();
            if (Moci_RiptideUnlock.save(99) || !common.isEmpty()) throw new AssertionError("Early unlock");
            logger.setLevel(Level.OFF); // Deliberately failing the next write.
            if (Moci_RiptideUnlock.save(100)) throw new AssertionError("Save failure reported as success");
            logger.setLevel(previousLevel);
            readOnly[0] = false;
            if (!Moci_RiptideUnlock.save(100) || !"100".equals(common.get("moci_excelsior_riptide.txt"))) {
                throw new AssertionError("Missing unlock at 100");
            }
            Moci_RiptideUnlock.restore();
            if (Moci_RiptideUnlock.save(50) || !Moci_RiptideUnlock.save(400) || writes[0] != 1) {
                throw new AssertionError("Replays must preserve the original unlock");
            }
            System.out.println("Riptide: threshold, failed write, no Nex, reload and replay passed");
        } finally {
            logger.setLevel(previousLevel);
            Global.setSettings(previous);
        }
    }
}
