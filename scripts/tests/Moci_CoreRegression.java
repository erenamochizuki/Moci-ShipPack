package data.campaign.fighter;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAIPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.Skills;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import com.fs.starfarer.api.util.DynamicStatsAPI;
import data.hullmods.carrier.Moci_LandingSequence;
import data.hullmods.carrier.Moci_RepairBayScript;
import data.hullmods.combatsquad.Moci_PilotManager;
import data.hullmods.combatsquad.Moci_PilotTraining;
import data.hullmods.mobilesuit.Moci_MobileSuitsIDcard;
import data.scripts.combat.Moci_CollisionStateManager;
import data.scripts.combatsquad.Moci_CombatSquadCombatPlugin;
import data.scripts.combatsquad.Moci_SquadRecallController;
import data.shipsystems.scripts.travel.Moci_MSLaunchTravelDrive;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import org.json.JSONObject;

/** Offline only. Game interfaces supply state, all decisions come from the production JAR. */
public final class Moci_CoreRegression {
    private static int checks;

    private static void check(boolean success, String message) {
        if (!success) throw new AssertionError(message);
        checks++;
    }

    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> calls) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            String name = method.getName();
            if (name.equals("hashCode")) return System.identityHashCode(proxy);
            if (name.equals("equals")) return proxy == args[0];
            Object value = calls.apply(name, args);
            if (value instanceof IOException e) throw e;
            if (value != null) return value;
            Class<?> result = method.getReturnType();
            if (result == boolean.class) return false;
            if (result == int.class) return 0;
            if (result == float.class) return 0f;
            if (result == List.class) return List.of();
            return null;
        }));
    }

    private static final class Unit {
        int side, bays = 1;
        boolean phased, hulk, lifting;
        CollisionClass collision = CollisionClass.SHIP;
        final Map<String, Object> data = new HashMap<>();
        final WeaponSlotAPI slot = stub(WeaponSlotAPI.class, (n, a) -> n.equals("getId") ? "deck" : null);
        final ShipVariantAPI variant = stub(ShipVariantAPI.class, (n, a) -> switch (n) {
            case "getLaunchBaysSlotIds" -> List.of("deck");
            case "getSlot" -> slot;
            case "getHullSize" -> ShipAPI.HullSize.FRIGATE;
            case "hasHullMod" -> "Moci_MobileSuits".equals(a[0]);
            default -> null;
        });
        final DynamicStatsAPI dynamic = stub(DynamicStatsAPI.class, (n, a) -> n.equals("getValue") ? 1f : null);
        final MutableShipStatsAPI stats = stub(MutableShipStatsAPI.class, (n, a) -> switch (n) {
            case "getVariant" -> variant;
            case "getDynamic" -> dynamic;
            default -> null;
        });
        final ShipAIPlugin ai = stub(ShipAIPlugin.class, (n, a) -> null);
        final ShipAPI ship = stub(ShipAPI.class, (n, a) -> switch (n) {
            case "getOwner" -> hulk ? 100 : side;
            case "getOriginalOwner" -> side;
            case "isHulk" -> hulk;
            case "getCollisionRadius" -> 60f;
            case "getCurrentCR" -> 1f;
            case "isLiftingOff" -> lifting;
            case "getNumFighterBays" -> bays;
            case "isPhased" -> phased;
            case "isAlive" -> !hulk;
            case "getHitpoints" -> 100f;
            case "getShipAI" -> ai;
            case "getVariant" -> variant;
            case "getMutableStats" -> stats;
            case "getHullSize" -> ShipAPI.HullSize.FIGHTER;
            case "getCollisionClass" -> collision;
            case "setCollisionClass" -> collision = (CollisionClass) a[0];
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String)a[0], a[1]);
            case "removeCustomData" -> data.remove(a[0]);
            default -> null;
        });
    }

    private static void combat() {
        var pilot = new Unit();
        var carrier = new Unit();
        Map<String, Object> state = new HashMap<>();
        Global.setCombatEngine(stub(CombatEngineAPI.class, (n, a) -> switch (n) {
            case "isEntityInPlay" -> true;
            case "getShips" -> List.of(pilot.ship, carrier.ship);
            case "getCustomData" -> state;
            default -> null;
        }));
        check(Moci_MobileSuitsIDcard.inheritsFrigateRules(pilot.ship), "original frigate hull and registered card ID");
        var pd = stub(WeaponAPI.class, (n, a) -> n.equals("hasAIHint") ? a[0] == WeaponAPI.AIHints.PD : null);
        var beam = stub(BeamAPI.class, (n, a) -> n.equals("getWeapon") ? pd : null);
        check(Moci_MobileSuitsIDcard.isPointDefenseHit(beam), "PD beam");
        var regular = stub(DamagingProjectileAPI.class, (n, a) -> switch (n) {
            case "getSource" -> pilot.ship;
            case "getCollisionRadius" -> DamagingExplosionSpec.getShipExplosionRadius(pilot.ship);
            default -> null;
        });
        var damage = stub(DamageAPI.class, (n, a) -> n.equals("getType") ? DamageType.HIGH_EXPLOSIVE : null);
        check(!Moci_MobileSuitsIDcard.isShipExplosion(regular, damage), "same radius alone does not grant immunity");
        var source = new Unit();
        var spec = DamagingExplosionSpec.explosionSpecForShip(source.ship);
        var explosion = stub(DamagingProjectileAPI.class, (n, a) -> switch (n) {
            case "getSource" -> source.ship;
            case "getExplosionSpecIfExplosion" -> spec;
            case "getCollisionRadius" -> spec.getRadius();
            default -> null;
        });
        check(!Moci_MobileSuitsIDcard.isShipExplosion(explosion, damage), "source is still alive");
        source.hulk = true;
        check(Moci_MobileSuitsIDcard.isShipExplosion(explosion, damage), "native ship explosion");
        var manager = Moci_CollisionStateManager.getInstance();
        pilot.phased = true;
        manager.setCollisionModifier(pilot.ship, "launch", 150, CollisionClass.FIGHTER);
        check(pilot.collision == CollisionClass.NONE, "phase during launch");
        manager.removeCollisionModifier(pilot.ship, "launch");
        check(pilot.collision == CollisionClass.NONE, "phase at launch expiry");
        pilot.phased = false;
        pilot.collision = CollisionClass.SHIP;
        var repair = new Moci_RepairBayScript(carrier.ship);
        var berth = repair.getBay(repair.getVacancy());
        check(berth.tryReserve(pilot.ship) && berth.renewReservation(pilot.ship), "own reservation on last deck");
        carrier.bays = 0;
        check(!berth.renewReservation(pilot.ship), "lost deck");
        carrier.bays = 1;
        carrier.phased = true;
        check(!berth.isAvailableFor(pilot.ship), "phased carrier");
        carrier.phased = false;
        pilot.data.put(Moci_SquadRecallController.COMMANDER_KEY, carrier.ship);
        check(Moci_SquadRecallController.countRecallable(carrier.ship) == 1, "friendly before change");
        // Lifting defers navigation while leaving the plugin's forced retreat decision observable.
        pilot.lifting = true;
        var plugin = new Moci_CombatSquadCombatPlugin();
        plugin.advance(0f, List.of());
        carrier.hulk = true;
        plugin.advance(0f, List.of());
        check(Boolean.TRUE.equals(pilot.data.get("Moci_ForcedRetreat")), "neutral wreck is still a lost commander");
        carrier.hulk = false;
        pilot.lifting = false;
        carrier.side = 1;
        plugin.advance(0f, List.of());
        check(!pilot.data.containsKey("Moci_ForcedRetreat"), "changed side releases old retreat order");
        check(!berth.renewReservation(pilot.ship), "enemy carrier");
        check(Moci_SquadRecallController.countRecallable(carrier.ship) == 0, "enemy cannot issue recall");
        pilot.data.put(Moci_MSLaunchTravelDrive.MEMORY_CARRIER_KEY, "first");
        pilot.data.put(Moci_MSLaunchTravelDrive.MEMORY_SLOT_KEY, "launch-slot");
        check("first".equals(Moci_LandingSequence.getRememberedLandingCarrierId(pilot.ship)), "first return");
        pilot.data.put(Moci_LandingSequence.LAST_LANDING_CARRIER_ID_KEY, "other");
        check("other".equals(Moci_LandingSequence.getRememberedLandingCarrierId(pilot.ship))
                && Moci_LandingSequence.getRememberedLandingBaySlotId(pilot.ship) == null, "no slot borrowed from first ship");
    }

    private static void training() {
        Map<String, Object> saved = new HashMap<>();
        Global.setSector(stub(SectorAPI.class, (n, a) -> n.equals("getPersistentData") ? saved : null));
        int[] level = {1};
        Map<String, Float> skills = new HashMap<>();
        boolean[] reject = {true};
        var stats = stub(MutableCharacterStatsAPI.class, (n, a) -> switch (n) {
            case "getLevel" -> level[0];
            case "setLevel" -> level[0] = (int)a[0];
            case "hasSkill" -> skills.getOrDefault(a[0], 0f) > 0;
            case "getSkillLevel" -> skills.getOrDefault(a[0], 0f);
            case "setSkillLevel" -> {
                skills.put((String)a[0], (float)a[1]);
                if (reject[0]) {
                    reject[0] = false;
                    throw new IllegalStateException("injected partial skill write");
                }
                yield null;
            }
            default -> null;
        });
        var pilot = stub(PersonAPI.class, (n, a) -> n.equals("getStats") ? stats : null);
        Moci_PilotManager.savePilotData("test", 0, pilot, "test", 462.5f, true);
        check(!Moci_PilotTraining.upgrade("test", 0, true, Skills.HELMSMANSHIP)
                && level[0] == 1 && !stats.hasSkill(Skills.HELMSMANSHIP)
                && Moci_PilotManager.getExperience("test", 0, true) == 462.5f, "undo partial skill write");
        check(!Moci_PilotTraining.upgrade("test", 0, true, "not_trainable"), "invalid skill");
        int total = 0;
        for (int cost : new int[]{450, 1200, 2700, 5700, 10700, 18700}) {
            int before = level[0];
            String skill = Moci_PilotTraining.availableSkills(pilot).get(0);
            Moci_PilotManager.savePilotData("test", 0, pilot, "test", cost - 1, true);
            check(!Moci_PilotTraining.upgrade("test", 0, true, skill), "insufficient XP at level " + before);
            Moci_PilotManager.savePilotData("test", 0, pilot, "test", cost + 12.5f, true);
            check(Moci_PilotTraining.upgrade("test", 0, true, skill) && level[0] == before + 1
                    && Moci_PilotManager.getExperience("test", 0, true) == 12.5f, "upgrade at level " + before);
            total += cost;
        }
        check(total == 39450 && level[0] == 7 && !Moci_PilotTraining.manualLevelUpPilot("test", 0, true), "level cap");
    }

    private static ShipVariantAPI variant(String wing) {
        List<String> bays = new ArrayList<>(List.of(wing, "other_wing"));
        return stub(ShipVariantAPI.class, (n, a) -> switch (n) {
            case "getWings" -> bays;
            case "getWingId" -> bays.get((int) a[0]);
            case "setWingId" -> bays.set((int) a[0], (String) a[1]);
            case "getHullMods" -> Set.of();
            default -> null;
        });
    }

    /** Simulate a hullmod that silently changes the very object passed to setVariant. */
    private static void inventory() throws Exception {
        // This private entry point runs only in the offline JVM, never from the game script loader.
        var transact = Moci_FighterLoadoutService.class.getDeclaredMethod("transact", FleetMemberAPI.class,
                ShipVariantAPI.class, ShipVariantAPI.class, Map.class, Map.class);
        transact.setAccessible(true);
        for (boolean uninstall : new boolean[]{false, true}) {
            int start = uninstall ? 0 : 1;
            int[] stock = {start};
            CargoAPI cargo = stub(CargoAPI.class, (n, a) -> switch (n) {
                case "getQuantity" -> (float) stock[0];
                case "addWeapons" -> stock[0] += (int) a[1];
                case "removeWeapons" -> stock[0] -= (int) a[1];
                default -> null;
            });
            Moci_FighterLoadoutService.inventorySources = () -> List.of(cargo);
            String old = uninstall ? "custom_wing" : "base_wing";
            String replacement = uninstall ? "base_wing" : "custom_wing";
            ShipVariantAPI original = variant(old);
            ShipVariantAPI[] current = {original};
            boolean[] rewrite = {true};
            FleetMemberAPI member = stub(FleetMemberAPI.class, (n, a) -> switch (n) {
                case "getVariant" -> current[0];
                case "setVariant" -> {
                    current[0] = (ShipVariantAPI) a[0];
                    if (rewrite[0]) {
                        current[0].setWingId(0, old);
                        rewrite[0] = false;
                    }
                    yield null;
                }
                default -> null;
            });
            var consume = uninstall ? Map.of() : Map.of("C", 1);
            var refund = uninstall ? Map.of("C", 1) : Map.of();
            Object error = transact.invoke(null, member, original, variant(replacement), consume, refund);
            check(error != null && current[0] == original && stock[0] == start, "partial update rollback");
            error = transact.invoke(null, member, original, variant(replacement), consume, refund);
            check(error == null && stock[0] == 1 - start && replacement.equals(current[0].getWingId(0)), "retry once");
        }
    }

    private static void catalog() throws Exception {
        var part = stub(WeaponSpecAPI.class, (n, a) -> n.equals("getWeaponId") ? "C" : null);
        var cargo = stub(CargoAPI.class, (n, a) -> null);
        var fleet = stub(CampaignFleetAPI.class, (n, a) -> n.equals("getCargo") ? cargo : null);
        Global.setSector(stub(SectorAPI.class, (n, a) -> n.equals("getPlayerFleet") ? fleet : null));
        Map<String, String> files = new HashMap<>();
        boolean[] truncate = {true};
        Global.setSettings(stub(SettingsAPI.class, (n, a) -> switch (n) {
            case "loadText" -> "{}";
            case "getAllWeaponSpecs" -> List.of(part);
            case "fileExistsInCommon" -> files.containsKey(a[0]);
            case "readTextFileFromCommon" -> files.get(a[0]);
            case "writeTextFileToCommon" -> {
                if (truncate[0] && Moci_FighterLoadoutStore.FILE_NAME.equals(a[0])) {
                    truncate[0] = false;
                    files.put((String)a[0], "truncated");
                    yield new IOException("injected write failure");
                }
                files.put((String)a[0], (String)a[1]);
                yield null;
            }
            default -> null;
        }));
        Moci_FighterLoadoutStore.initialize();
        Map<String, String> base = Map.of("L", "A", "R", "B");
        var first = new Moci_FighterLoadoutSpec("test_wing", base, Map.of("L", "C", "R", "B"));
        var moved = new Moci_FighterLoadoutSpec("test_wing", base, Map.of("L", "A", "R", "C"));
        check(!Moci_FighterLoadoutStore.persist(first), "first partial write");
        check(Moci_FighterLoadoutStore.persist(first), "first in-session retry");
        truncate[0] = true;
        check(!Moci_FighterLoadoutStore.persist(moved), "partial write with old main");
        check(Moci_FighterLoadoutStore.persist(new Moci_FighterLoadoutSpec("test_wing", base, base)), "switch design");
        check(Moci_FighterLoadoutService.paid(first.getLoadout(), base).equals(Moci_FighterLoadoutService.paid(moved.getLoadout(), base)), "same-bay swap is neutral");
        var right = stub(WeaponSlotAPI.class, (n, a) -> switch (n) {
            case "getId" -> "R";
            case "isWeaponSlot", "weaponFits" -> true;
            default -> null;
        });
        var allocated = Moci_FighterLoadoutService.listAvailableFittingWeapons(right, first.getWingId(), first.getLoadout());
        check(allocated.isEmpty(), "no spare copy on the other side");
        var released = Moci_FighterLoadoutService.listAvailableFittingWeapons(right, first.getWingId(), base);
        check(released.size() == 1 && released.get(0).reusable() == 1 && released.get(0).cargo() == 0,
                "draft exposes the last part without adding cargo");
        String pending = Moci_FighterLoadoutStore.PENDING_FILE;
        JSONObject foreign = new JSONObject(files.get(pending));
        var extra = new Moci_FighterLoadoutSpec("test_wing", base, Map.of("L", "B", "R", "B"));
        foreign.getJSONArray("definitions").put(extra.toJSON());
        files.put(pending, foreign.toString());
        var untouched = Map.copyOf(files);
        check(!Moci_FighterLoadoutStore.persist(new Moci_FighterLoadoutSpec("test_wing", base, Map.of("L", "", "R", "B")))
                && files.equals(untouched), "do not overwrite external entries");
    }

    public static void main(String[] args) throws Exception {
        Global.setSettings(stub(SettingsAPI.class, (n, a) -> n.equals("loadText") ? "{}" : null));
        combat();
        training();
        inventory();
        catalog();
        System.out.println("MS core checks passed: " + checks);
    }
}
