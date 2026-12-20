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
    private static void progression() {
        var run = new Moci_Riptide.Run();
        var first = new Moci_Riptide.Threat("lasher_Assault", 100);
        if (!run.canLaunch(1) || run.canLaunch(2)) throw new AssertionError("Opening pressure");
        var second = run.next();
        run.launched();
        if (run.destroyed(second) || run.score != second.points() || run.kills != 1)
            throw new AssertionError("Per-ship credit before clearing the field");
        run.destroyed(first);
        for (int i = 2; i < 7; i++) {
            var enemy = run.next();
            if ("medusa_Attack".equals(enemy.variant())) throw new AssertionError("Early Medusa");
            run.launched();
            if (i == 6 && run.canLaunch(1)) throw new AssertionError("Medusa must wait for qualification");
            if (run.destroyed(enemy) != (i == 6)) throw new AssertionError("Qualification timing");
        }
        if (run.score != 1000 || !run.canLaunch(0) || !"medusa_Attack".equals(run.next().variant()))
            throw new AssertionError("First Medusa at 1000");
        boolean capital = false;
        for (int i = 0; i < 100; i++) {
            var enemy = run.next();
            capital |= "paragon_Elite".equals(enemy.variant());
            run.launched();
            if (run.destroyed(enemy)) throw new AssertionError("Repeated unlock");
        }
        if (!capital || run.kills != 107 || !run.canLaunch(5) || run.canLaunch(6))
            throw new AssertionError("Endless escalation and live cap");
    }

    public static void main(String[] args) {
        progression();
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
            if (Moci_RiptideUnlock.save(999) || !common.isEmpty()) throw new AssertionError("Early unlock");
            logger.setLevel(Level.OFF); // Deliberately failing the next write.
            if (Moci_RiptideUnlock.save(1000)) throw new AssertionError("Save failure reported as success");
            logger.setLevel(previousLevel);
            readOnly[0] = false;
            if (!Moci_RiptideUnlock.save(1000) || !"1000".equals(common.get("moci_excelsior_riptide.txt"))) {
                throw new AssertionError("Missing unlock at 1000");
            }
            Moci_RiptideUnlock.restore();
            if (Moci_RiptideUnlock.save(50) || !Moci_RiptideUnlock.save(4000) || writes[0] != 1) {
                throw new AssertionError("Replays must preserve the original unlock");
            }
            common.put("moci_excelsior_riptide.txt", "100");
            if (!Moci_RiptideUnlock.save(1000) || writes[0] != 1) throw new AssertionError("Legacy qualification");
            if (Moci_RiptideUnlock.best() != 0 || !Moci_RiptideUnlock.saveBest(1550)
                    || Moci_RiptideUnlock.best() != 1550) throw new AssertionError("Best score");
            System.out.println("Riptide progression, qualification, no Nex, legacy record and best score passed");
        } finally {
            logger.setLevel(previousLevel);
            Global.setSettings(previous);
        }
    }
}
