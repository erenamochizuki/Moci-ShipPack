import com.fs.starfarer.api.*;
import com.fs.starfarer.api.campaign.*;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.econ.*;
import com.fs.starfarer.api.campaign.rules.*;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl;
import com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl.OptionId;
import com.fs.starfarer.api.impl.campaign.rulecmd.Moci_HuntTheLionCommand;
import com.fs.starfarer.api.impl.campaign.rulecmd.SetStoryOption;
import com.fs.starfarer.api.impl.campaign.rulecmd.missions.BarCMD;
import com.fs.starfarer.api.util.Misc;
import data.scripts.campaign.missionplugin.Moci_HuntTheLionMissionPlugin;
import org.json.JSONArray;
import org.json.JSONObject;

import java.awt.Color;
import java.lang.reflect.Array;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BiFunction;

/**
 * 在工程根目录运行。使用真实酒吧事件、规则命令、原版故事点选项和工作区中文文本。
 * 界面、市场和舰队用接口替身，勤务船只记录接到的指令。未运行游戏规则解析器，
 * 不验证实际扣点、地图生成、战斗结算、画面或存档。测试代码不打入发布包。
 */
public final class TestLionBar {
    private static final Map<String, Object> flags = new HashMap<>();
    private static final Map<String, MemoryAPI> scopes = new HashMap<>();
    private static final List<String> lines = new ArrayList<>();
    private static final Map<String, Object> options = new LinkedHashMap<>();
    private static final Moci_HuntTheLionCommand command = new Moci_HuntTheLionCommand();

    private static JSONObject texts;
    private static InteractionDialogAPI dialog;
    private static CampaignFleetAPI fleet;
    private static InteractionDialogPlugin current;
    private static PersonAPI active;
    private static TestMission mission;
    private static int storyPoints, confirmationCost, enemies, returns;
    private static boolean disabled, ready, engaged, playedLogo, hidden;

    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (obj, method, args) -> {
            if (method.getName().equals("equals")) return obj == args[0];
            if (method.getName().equals("hashCode")) return System.identityHashCode(obj);
            Object value = handler.apply(method.getName(), args);
            Class<?> result = method.getReturnType();
            if (value == null && result.isPrimitive() && result != void.class) {
                return Array.get(Array.newInstance(result, 1), 0);
            }
            return value;
        }));
    }

    private static <T> T empty(Class<T> type) {
        return stub(type, (method, args) -> null);
    }

    private static boolean run(String subcommand) {
        return command.execute("test", dialog, Misc.tokenize(subcommand), scopes);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message + ", lines=" + lines + ", options=" + options);
    }

    private static void click(String key) throws Exception {
        String group = key.startsWith("bar_") ? "hunt_lion" : "common";
        String label = texts.getJSONObject(group).getString(key);
        check(options.containsKey(label), "Missing " + key);
        current.optionSelected(label, options.get(label));
    }

    private static final class TestBar extends BarCMD {
        @Override
        public void returningFromEvent(boolean withContinue) {
            check(!withContinue, "Unexpected second continue");
            returns++;
        }
    }

    private static final class TestMission extends Moci_HuntTheLionMissionPlugin {
        private String result;

        TestMission() {
            super(null); // 无星系，原构造器不会创建地图实体
        }

        @Override public boolean isActiveCourier(SectorEntityToken target) { return target == fleet && result == null; }
        @Override public void resolveCourierByDeception() { result = "courierDeceive"; }
        @Override public void resolveCourierByDeliberateAlert() { result = "courierSpook"; }
    }

    private static final class Encounter extends FleetInteractionDialogPluginImpl {
        @Override
        public Object getContext() {
            BattleAPI battle = stub(BattleAPI.class, (method, args) -> switch (method) {
                case "isPlayerInvolved" -> true;
                case "getNonPlayerSide" -> Collections.nCopies(enemies, fleet);
                default -> null;
            });
            return stub(FleetEncounterContextPlugin.class, (method, args) ->
                    method.equals("getBattle") ? battle : null);
        }

        @Override
        public void optionSelected(String label, Object data) {
            check(data == OptionId.ENGAGE, "Nested departure during comms");
            engaged = true;
        }
    }

    private static void initSector() throws Exception {
        String raw = Files.readString(Path.of("MociShipPack/data/config/Moci_CampaignText/Moci_Campaign_Texts.json"));
        texts = new JSONObject(raw).getJSONObject("Moci_CampaignText");
        JSONArray providers = new JSONArray().put(new JSONObject().put("modId", "moci_shippack").put("config", "test"));
        JSONObject config = new JSONObject().put("textFiles", new JSONArray().put("test"));
        Global.setSettings(stub(SettingsAPI.class, (method, args) -> switch (method) {
            case "getColor" -> Color.ORANGE;
            case "getBonusXP" -> 1f;
            case "getMergedSpreadsheetData" -> providers;
            case "getModManager" -> stub(ModManagerAPI.class, (name, values) -> name.equals("isModEnabled"));
            case "loadJSON" -> config;
            case "loadText" -> raw;
            case "getSprite" -> stub(SpriteAPI.class, (name, values) -> name.equals("getWidth") ? 410f : 256f);
            default -> null;
        }));
        Global.setFactory(empty(FactoryAPI.class));
        MemoryAPI memory = stub(MemoryAPI.class, (method, args) -> switch (method) {
            case "getBoolean" -> Boolean.TRUE.equals(flags.get(args[0]));
            case "get" -> flags.get(args[0]);
            case "set" -> flags.put((String) args[0], args[1]);
            case "unset" -> flags.remove(args[0]);
            default -> null;
        });
        scopes.put(MemKeys.LOCAL, memory);
        MarketAPI market = stub(MarketAPI.class, (method, args) ->
                method.equals("getFactionId") ? "independent" : null);
        MarketAPI capital = stub(MarketAPI.class, (method, args) -> switch (method) {
            case "getFactionId" -> "sindrian_diktat";
            case "isInEconomy" -> true;
            case "getPrimaryEntity" -> empty(SectorEntityToken.class);
            case "getStarSystem" -> empty(StarSystemAPI.class);
            default -> null;
        });
        fleet = stub(CampaignFleetAPI.class, (method, args) -> {
            if (method.equals("setActivePerson")) active = (PersonAPI) args[0];
            return switch (method) {
                case "getMarket" -> market;
                case "getMemoryWithoutUpdate" -> memory;
                case "getActivePerson" -> active;
                case "getFleetData" -> stub(FleetDataAPI.class, (name, values) ->
                        name.equals("getCombatReadyMembersListCopy") && ready ? List.of(empty(FleetMemberAPI.class)) : List.of());
                default -> null;
            };
        });
        Global.setSector(stub(SectorAPI.class, (method, args) -> switch (method) {
            case "getMemoryWithoutUpdate" -> memory;
            case "getStarSystems" -> List.of();
            case "getPlayerFleet" -> fleet;
            case "getFaction" -> stub(FactionAPI.class, (name, values) ->
                    name.equals("getLogo") ? "graphics/factions/lg.png" : empty(PersonAPI.class));
            case "getIntelManager" -> stub(IntelManagerAPI.class, (name, values) ->
                    mission == null ? List.of() : List.of(mission));
            case "getEconomy" -> stub(EconomyAPI.class, (name, values) -> capital);
            case "getRules" -> stub(RulesAPI.class, (name, values) -> values[1]);
            case "getPlayerStats" -> stub(MutableCharacterStatsAPI.class, (name, values) ->
                    name.equals("getStoryPoints") ? storyPoints : null);
            default -> null;
        }));
    }

    private static void initDialog() {
        OptionPanelAPI optionPanel = stub(OptionPanelAPI.class, (method, args) -> {
            switch (method) {
                case "addOption" -> options.put((String) args[0], args[1]);
                case "clearOptions" -> options.clear();
                case "setEnabled" -> disabled = !(boolean) args[1];
                case "addOptionConfirmation" -> confirmationCost = ((StoryPointActionDelegate) args[1]).getRequiredStoryPoints();
                case "hasOption" -> { return options.containsValue(args[0]); }
            }
            return null;
        });
        TextPanelAPI text = stub(TextPanelAPI.class, (method, args) -> {
            if (method.equals("addPara")) lines.add((String) args[0]);
            return null;
        });
        VisualPanelAPI visual = stub(VisualPanelAPI.class, (method, args) -> {
            if (method.equals("showImageVisual")) {
                playedLogo = ((InteractionDialogImageVisual) args[0]).getSpriteName().equals("graphics/factions/lg.png");
            }
            if (method.equals("hideRankNamePost")) hidden = true;
            return null;
        });
        dialog = stub(InteractionDialogAPI.class, (method, args) -> {
            if (method.equals("setPlugin")) current = (InteractionDialogPlugin) args[0];
            return switch (method) {
                case "getInteractionTarget" -> fleet;
                case "getVisualPanel" -> visual;
                case "getTextPanel" -> text;
                case "getOptionPanel" -> optionPanel;
                case "getPlugin" -> current;
                default -> null;
            };
        });
    }

    private static void checkBar() throws Exception {
        check(!run("canShowBar"), "Missing prerequisite");
        flags.put("$sdtu_missionCompleted", true);
        flags.put("$askoniaStandoff", true);
        check(!run("canShowBar"), "Standoff");
        JSONObject lion = texts.getJSONObject("hunt_lion");
        for (String state : List.of("pre", "hector", "achilles", "exile")) {
            flags.clear();
            flags.put("$sdtu_missionCompleted", true);
            if (!state.equals("pre")) {
                flags.put("$askoniaStandoffCompleted", true);
                flags.put(state.equals("exile") ? "$sdse_achillesWonPL" : "$sdse_" + state + "Won", true);
            }
            for (String choice : List.of("early", "detail", "pitch", "unavailable")) {
                lines.clear();
                hidden = false;
                TestBar bar = new TestBar();
                flags.put("$BarCMD", bar);
                check(run("canShowBar") && run("openBar") && active != null && hidden, "Bar entry");
                check(lines.contains(lion.getString("bar_intro_" + state)), "Intro " + state);
                switch (choice) {
                    case "early" -> click("bar_option_decline");
                    case "detail" -> {
                        String suffix = state.equals("pre") ? "pre" : "post";
                        click("bar_option_ask_detail_" + suffix);
                        check(lines.contains(lion.getString("bar_detail_" + suffix)), "Details");
                        click("bar_option_decline_after_detail");
                    }
                    case "pitch" -> {
                        click("bar_option_direct_pitch");
                        click("bar_option_decline_pitch");
                    }
                    case "unavailable" -> {
                        click("bar_option_direct_pitch");
                        click("bar_option_accept");
                        check(lines.contains(lion.getString("bar_start_failed")), "No suitable system");
                    }
                }
                click("return_to_bar");
                check(active == null && current == bar && run("canShowBar"), "Return to bar");
            }
        }
        check(returns == 16, "Expected 16 returns");
        flags.put(Moci_HuntTheLionMissionPlugin.KEY_MISSION_STARTED, true);
        check(!run("canShowBar"), "Duplicate");
        System.out.println("PASS bar prerequisites, four introductions, declines and failed-start recovery");
    }

    private static void checkComms() throws Exception {
        String rules = Files.readString(Path.of("MociShipPack/data/campaign/rules.csv"));
        String storyLine = rules.lines().filter(line -> line.startsWith("SetStoryOption moci_hunt_lion_courier_deceive "))
                .findFirst().orElseThrow();
        String params = storyLine.substring("SetStoryOption ".length(), storyLine.indexOf("\",,")).replace("\"\"", "\"");
        for (storyPoints = 0; storyPoints <= 1; storyPoints++) {
            disabled = false;
            confirmationCost = -1;
            SetStoryOption.set("test", dialog, scopes, params);
            check(disabled == (storyPoints == 0) && confirmationCost == 1, "Story point confirmation");
        }
        check(!run("canContactCourier") && !run("courierDeceive") && !run("courierSpook"), "Stale contact");
        check(run("showBroadcast") && playedLogo && Boolean.TRUE.equals(flags.get("$doNotAutoShowFleetCommanderPortrait")),
                "Broadcast");
        current = new Encounter();
        options.put("Attack", OptionId.ENGAGE);
        run("engageCourier");
        check(!engaged, "No ships");
        ready = true;
        run("engageCourier");
        check(engaged, "Engage");
        engaged = false;
        options.put("Pursue", OptionId.PURSUE);
        run("engageCourier");
        check(!engaged, "Pursuit choice");
        for (String choice : List.of("courierDeceive", "courierSpook")) {
            for (enemies = 1; enemies <= 2; enemies++) {
                mission = new TestMission();
                flags.put(Moci_HuntTheLionMissionPlugin.FLEET_TAG_COURIER, true);
                options.clear();
                options.put("Continue", "cutCommLinkNoText");
                check(run("canContactCourier") && run(choice) && choice.equals(mission.result), "Courier " + choice);
                check(!run("canContactCourier") && !run(choice), "Duplicate resolution");
                Object exit = enemies == 1 ? OptionId.LEAVE : "cutCommLinkNoText";
                check(options.size() == 1 && options.containsValue(exit), "Departure with " + enemies + " enemies");
            }
        }
        System.out.println("PASS story option, broadcast, engage, pursuit, stale contacts and courier exits");
    }

    public static void main(String[] args) throws Exception {
        initSector();
        initDialog();
        checkBar();
        checkComms();
    }
}
