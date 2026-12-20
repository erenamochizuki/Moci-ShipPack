package data.missions.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import exerelin.utilities.NexConfig;
import exerelin.utilities.NexFactionConfig;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 独立战役的达标记录，不依赖 SWP 的成绩、战役存档或本局最后的胜负。 */
public final class Moci_RiptideUnlock {
    static final String VARIANT = "Moci_excelsior_Prototype";
    static final int TARGET = 1000;
    private static final String BEST = "moci_excelsior_riptide_best.txt";
    private static final String RECORD = "moci_excelsior_riptide.txt";

    private Moci_RiptideUnlock() {}

    private static boolean earned(SettingsAPI settings) throws IOException {
        if (!settings.fileExistsInCommon(RECORD)) return false;
        String record = settings.readTextFileFromCommon(RECORD).trim();
        // Keep unlocks earned under the original three-wave rules.
        return "100".equals(record) || Integer.toString(TARGET).equals(record);
    }

    /** 仅在加载和首次达标时处理，不额外挂标题界面或战役的全局监听器。 */
    public static void restore() {
        SettingsAPI settings = Global.getSettings();
        try {
            if (earned(settings)) register(settings);
        } catch (IOException e) {
            Global.getLogger(Moci_RiptideUnlock.class).warn("[MOCI-RIPTIDE] 无法读取试飞记录", e);
        }
    }

    // 一旦达标就封存，困难阶段和后续重打都不覆盖这份记录。
    static boolean save(long score) {
        if (score < TARGET) return false;
        SettingsAPI settings = Global.getSettings();
        try {
            if (!earned(settings)) settings.writeTextFileToCommon(RECORD, Integer.toString(TARGET));
        } catch (IOException e) {
            Global.getLogger(Moci_RiptideUnlock.class).error("[MOCI-RIPTIDE] 无法保存试飞记录", e);
            return false;
        }
        register(settings);
        return true;
    }

    // Scores are independent of the permanent unlock. A failed write must not end the challenge.
    static long best() {
        SettingsAPI settings = Global.getSettings();
        try {
            if (!settings.fileExistsInCommon(BEST)) return 0;
            return Math.max(0, Long.parseLong(settings.readTextFileFromCommon(BEST).trim()));
        } catch (IOException | NumberFormatException e) {
            Global.getLogger(Moci_RiptideUnlock.class).warn("[MOCI-RIPTIDE] 无法读取个人纪录", e);
            return 0;
        }
    }

    static boolean saveBest(long score) {
        try {
            Global.getSettings().writeTextFileToCommon(BEST, Long.toString(score));
            return true;
        } catch (IOException e) {
            Global.getLogger(Moci_RiptideUnlock.class).warn("[MOCI-RIPTIDE] 无法保存个人纪录", e);
            return false;
        }
    }

    private static void register(SettingsAPI settings) {
        if (settings.getModManager().isModEnabled("nexerelin")) NexStart.addPrototype();
    }

    // 势力争霸为可选依赖。参照 SWP_PluginStarter 的开局入口，保留其他模组已注册的全部舰队。
    private static final class NexStart {
        static void addPrototype() {
            NexFactionConfig player = NexConfig.getFactionConfig("player");
            var pool = player.getStartFleetSet(NexFactionConfig.StartFleetType.SUPER.name());
            if (pool == null) {
                pool = new NexFactionConfig.StartFleetSet(NexFactionConfig.StartFleetType.SUPER);
                player.startShips.put(NexFactionConfig.StartFleetType.SUPER, pool);
            }
            for (int i = 0; i < pool.getNumFleets(); i++) {
                List<String> fleet = pool.getFleet(i);
                if (fleet.size() == 1 && VARIANT.equals(fleet.get(0))) return;
            }
            pool.addFleet(new ArrayList<>(List.of(VARIANT)));
        }
    }
}
