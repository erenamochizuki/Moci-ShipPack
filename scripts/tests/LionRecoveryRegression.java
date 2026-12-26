package data.campaign;

import com.fs.starfarer.api.FactoryAPI;
import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.*;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.Status;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.fleet.FleetMemberStatusAPI;
import com.fs.starfarer.api.fleet.MutableFleetStatsAPI;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.DynamicStatsAPI;
import data.hullmods.ships.limarch.Moci_LionThrone;
import data.scripts.campaign.missionplugin.Moci_HuntTheLionMissionPlugin;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;

/** Offline test using the game's FleetEncounterContext implementation and stat types. */
public final class LionRecoveryRegression {
    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (obj, method, args) -> {
            if (method.getName().equals("equals")) return obj == args[0];
            if (method.getName().equals("hashCode")) return System.identityHashCode(obj);
            Object value = handler.apply(method.getName(), args);
            if (value != null) return value;
            if (method.getReturnType() == boolean.class) return false;
            if (method.getReturnType() == float.class) return 0f;
            if (method.getReturnType() == int.class) return 0;
            return null;
        }));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final StatBonus avoidDMods = new StatBonus();
    private static final DynamicStatsAPI dynamic = stub(DynamicStatsAPI.class, (method, args) ->
            method.equals("getMod") ? (Stats.DMOD_AVOID_PROB_MOD.equals(args[0]) ? avoidDMods : new StatBonus()) : null);
    private static final MutableShipStatsAPI stats = stub(MutableShipStatsAPI.class, (method, args) ->
            method.equals("getDynamic") ? dynamic : null);
    private static final ShipHullSpecAPI hull = stub(ShipHullSpecAPI.class, (method, args) -> switch (method) {
        case "getHints" -> EnumSet.noneOf(ShipHullSpecAPI.ShipTypeHints.class);
        case "getHullSize" -> ShipAPI.HullSize.CAPITAL_SHIP;
        default -> null;
    });

    private static CampaignFleetAPI fleet(boolean player) {
        var fleetStats = stub(MutableFleetStatsAPI.class, (method, args) -> method.equals("getDynamic") ? dynamic : null);
        Map<String, Object> values = new HashMap<>();
        var memory = stub(MemoryAPI.class, (method, args) -> switch (method) {
            case "getBoolean", "getString" -> values.get(args[0]);
            case "set" -> values.put((String) args[0], args[1]);
            case "unset" -> values.remove(args[0]);
            default -> null;
        });
        return stub(CampaignFleetAPI.class, (method, args) -> switch (method) {
            case "getMemoryWithoutUpdate" -> memory;
            case "isPlayerFleet" -> player;
            case "getStats" -> fleetStats;
            default -> null;
        });
    }

    private static FleetMemberAPI member(String id, boolean retain) {
        var sMods = new LinkedHashSet<>(List.of("armoredweapons", "autorepair", "fluxbreakers", "fluxcoil", "fluxdistributor"));
        var perma = new HashSet<>(sMods);
        perma.add(Moci_LionThrone.HULLMOD_ID);
        perma.add("compromised_hull");
        var tags = new HashSet<>(Set.of(Tags.VARIANT_ALWAYS_RECOVERABLE));
        if (retain) tags.add(Tags.VARIANT_ALWAYS_RETAIN_SMODS_ON_SALVAGE);
        ShipVariantAPI[] variant = new ShipVariantAPI[1];
        variant[0] = stub(ShipVariantAPI.class, (method, args) -> switch (method) {
            case "clone" -> variant[0];
            case "getSMods" -> sMods;
            case "getPermaMods" -> perma;
            case "removePermaMod" -> { sMods.remove(args[0]); yield perma.remove(args[0]); }
            case "getHullMods", "getNonBuiltInWeaponSlots", "getFittedWings" -> List.of();
            case "getStationModules" -> Map.of();
            case "hasTag" -> tags.contains(args[0]);
            case "addTag" -> tags.add((String) args[0]);
            case "removeTag" -> tags.remove(args[0]);
            default -> null;
        });
        var status = stub(FleetMemberStatusAPI.class, (method, args) -> null);
        var buffs = stub(BuffManagerAPI.class, (method, args) -> null);
        return stub(FleetMemberAPI.class, (method, args) -> switch (method) {
            case "getId" -> id;
            case "getUnmodifiedDeploymentPointsCost" -> 65f;
            case "getVariant" -> variant[0];
            case "getHullSpec" -> hull;
            case "getStats" -> stats;
            case "getStatus" -> status;
            case "getBuffManager" -> buffs;
            default -> null;
        });
    }

    private enum Recovery { LEGACY, PRIORITY, PRIORITY_CLEAR }

    private static void recover(Recovery mode, boolean overflow, boolean retain) {
        boolean legacy = mode == Recovery.LEGACY;
        boolean clear = mode == Recovery.PRIORITY_CLEAR;
        CampaignFleetAPI player = fleet(true), combined = fleet(false), source = fleet(false);
        Global.setSector(stub(SectorAPI.class, (method, args) -> switch (method) {
            case "getPlayerFleet" -> player;
            case "getPlayerBattleSeed" -> 123L;
            default -> null;
        }));
        var battle = stub(BattleAPI.class, (method, args) -> switch (method) {
            case "getSourceFleet" -> source;
            case "getCombinedFor" -> args[0];
            default -> null;
        });
        var context = new MociRecoverableShipEncounterContext() {
            @Override public float computePlayerContribFraction() { return 1f; }
        };
        context.setBattle(battle);
        var side = context.getDataFor(player);
        // Own casualties are processed first, so this reliably fills the vanilla list.
        if (overflow) {
            for (int i = 0; i < 24; i++) side.addOwn(member("own_" + i, false), Status.DISABLED);
        }
        var arthur = member("arthur", retain);
        var escort = member("escort", true);
        if (legacy) MociRecoverableShipHelper.markFleetMemberForRecovery(source, arthur);
        else MociRecoverableShipHelper.prioritizeMissionShipForRecovery(source, arthur, clear);
        side.addEnemy(arthur, overflow ? Status.DESTROYED : Status.DISABLED);
        if (!overflow) side.addEnemy(escort, Status.DISABLED);
        var result = context.getRecoverableShips(battle, player, combined);
        int expected = legacy && overflow ? 0 : 1;
        require(Collections.frequency(result, arthur) == expected, "wrong count in normal recovery");
        require(!context.getStoryRecoverableShips().contains(arthur), "duplicate story recovery");
        require(escort.getVariant().getSMods().size() == 5, "escort affected by flagship cleanup");
        require(arthur.getVariant().getSMods().size() == (clear ? 0 : 5), "wrong S-mod count");
        if (clear) require(arthur.getVariant().getPermaMods().equals(Set.of(Moci_LionThrone.HULLMOD_ID, "compromised_hull")),
                "lost a non-S permanent mod");
    }

    private static void checkThrone() {
        MutableStat capacity = new MutableStat(22000), dissipation = new MutableStat(550);
        capacity.modifyFlat("flux_capacitors", 10000);
        dissipation.modifyFlat("flux_vents", 500);
        MutableStat vent = new MutableStat(1f), emp = new MutableStat(1f);
        StatBonus armor = new StatBonus();
        var shipStats = stub(MutableShipStatsAPI.class, (method, args) -> switch (method) {
            case "getFluxCapacity" -> capacity;
            case "getFluxDissipation" -> dissipation;
            case "getVentRateMult" -> vent;
            case "getEmpDamageTakenMult" -> emp;
            case "getEffectiveArmorBonus" -> armor;
            default -> null;
        });
        var throne = new Moci_LionThrone();
        throne.applyEffectsBeforeShipCreation(ShipAPI.HullSize.CAPITAL_SHIP, shipStats, Moci_LionThrone.HULLMOD_ID);
        require(Math.abs(capacity.getModifiedValue() - 38400f) < 0.01f, "capacitor scaling");
        require(Math.abs(dissipation.getModifiedValue() - 1260f) < 0.01f, "vent scaling");
        require(Math.abs(vent.getModifiedValue() - 1.2f) < 0.001f, "active vent scaling");
        var tracker = stub(FluxTrackerAPI.class, (method, args) -> null);
        record Reading(float flux, boolean shield, boolean phase, float bonus) {}
        for (var reading : List.of(new Reading(0f, false, false, 0.25f), new Reading(0.5f, false, false, 0.25f),
                new Reading(0.8f, false, false, 0.4f), new Reading(1f, false, false, 0.5f),
                new Reading(0.1f, false, false, 0.25f), new Reading(0.1f, true, false, 0.05f),
                new Reading(0.1f, false, true, 0.05f))) {
            var shield = stub(ShieldAPI.class, (method, args) -> ShieldAPI.ShieldType.OMNI);
            var ship = stub(ShipAPI.class, (method, args) -> switch (method) {
                case "isAlive" -> true;
                case "getFluxTracker" -> tracker;
                case "getMutableStats" -> shipStats;
                case "getHullSpec" -> stub(ShipHullSpecAPI.class, (m, a) -> reading.phase());
                case "getShield" -> reading.shield() ? shield : null;
                case "getHardFluxLevel" -> reading.flux();
                default -> null;
            });
            throne.advanceInCombat(ship, 0.01f);
            require(Math.abs(armor.computeEffective(1f) - (1f + reading.bonus())) < 0.001f, "armor at " + reading);
            require(Math.abs(emp.getModifiedValue() - (1f - reading.bonus())) < 0.001f, "EMP reduction at " + reading);
        }
    }

    private static void checkTooltip(Boolean completed) {
        MemoryAPI memory = fleet(false).getMemoryWithoutUpdate();
        memory.set(Moci_HuntTheLionMissionPlugin.KEY_COMPLETED_CAPITAL, completed);
        Global.setSector(completed == null ? null : stub(SectorAPI.class, (method, a) ->
                method.equals("getMemoryWithoutUpdate") ? memory : null));
        var lines = new ArrayList<String>();
        var tooltip = stub(TooltipMakerAPI.class, (method, a) -> {
            if (method.equals("addPara")) lines.add((String) a[0]);
            return null;
        });
        new Moci_LionThrone().addPostDescriptionSection(tooltip, ShipAPI.HullSize.CAPITAL_SHIP, null, 450, true);
        require(lines.stream().anyMatch(line -> line.contains("维生")) == Boolean.TRUE.equals(completed),
                "unexpected story visibility");
        require(lines.stream().anyMatch(line -> line.contains("幅能容量")), "missing combat stats");
    }

    public static void main(String[] args) {
        avoidDMods.modifyFlat("test", 1f);
        Global.setFactory(stub(FactoryAPI.class, (method, a) -> null));
        Global.setSettings(stub(SettingsAPI.class, (method, a) -> switch (method) {
            case "getInt" -> 24;
            case "getCurrentState" -> GameState.CAMPAIGN;
            default -> null;
        }));
        recover(Recovery.PRIORITY_CLEAR, false, false);
        for (Recovery mode : Recovery.values()) {
            recover(mode, false, true);
            recover(mode, true, true);
        }
        checkThrone();
        checkTooltip(null);
        checkTooltip(false);
        checkTooltip(true);
        System.out.println("Lion recovery and throne regression passed");
    }
}
