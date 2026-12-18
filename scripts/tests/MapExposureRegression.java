package xi.arsenal;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.StatBonus;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import com.fs.starfarer.api.plugins.ShipSystemStatsScript.State;
import data.hullmods.shipboardai.Moci_ShipboardAIConfigLoader.AITypeDefinition;
import data.scripts.weapons.mech.Moci_DecoLaserFacingController;
import data.shipsystems.scripts.Moci_Lidararray;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.util.vector.Vector2f;

/** Offline only. Exercise the packaged accessors and their normal write paths. */
public final class MapExposureRegression {
    private static <T> T stub(Class<T> type) {
        return stub(type, Map.of());
    }

    private static <T> T stub(Class<T> type, Map<String, ?> replies) {
        Map<String, Object> data = new HashMap<>();
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getCustomData" -> data;
                    case "setCustomData" -> data.put((String) args[0], args[1]);
                    default -> {
                        if (!replies.containsKey(method.getName())) throw new AssertionError(method);
                        yield replies.get(method.getName());
                    }
                }));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void readOnly(Runnable write, String name) {
        try {
            write.run();
        } catch (UnsupportedOperationException expected) {
            return;
        }
        throw new AssertionError(name + " was writable");
    }

    private static void telemetry(CombatEngineAPI engine) {
        PsychoTelemetry.point(engine, 1, 0, 1, 2, 3, null, 4);
        var before = PsychoTelemetry.state(engine);
        var paths = (Map<?, ?>) before.get("paths");
        var points = (List<?>) paths.get("1");
        var point = (Map<?, ?>) points.get(0);
        check(point.containsKey("stage") && point.get("stage") == null, "missing null stage");
        readOnly(before::clear, "telemetry");
        readOnly(paths::clear, "paths");
        readOnly(points::clear, "points");
        readOnly(point::clear, "point");
        PsychoTelemetry.point(engine, 1, 1, 1, 2, 3, "flight", 4);
        var current = (Map<?, ?>) PsychoTelemetry.state(engine).get("paths");
        check(points.size() == 1 && ((List<?>) current.get("1")).size() == 2, "path snapshot");

        BeamRifleVisuals.event(engine, "shots", new HashMap<>(Map.of("slot", "A")));
        var rifle = BeamRifleVisuals.state(engine);
        var shots = (List<?>) rifle.get("shots");
        readOnly(rifle::clear, "rifle");
        readOnly(shots::clear, "shots");
        readOnly(((Map<?, ?>) shots.get(0))::clear, "shot");
        BeamRifleVisuals.increment(engine, "nativeOnFire");
        check(Long.valueOf(0).equals(rifle.get("nativeOnFire"))
                && Long.valueOf(1).equals(BeamRifleVisuals.state(engine).get("nativeOnFire")), "rifle counter");
    }

    private static void status(CombatEngineAPI engine, ShipAPI ship) {
        Map<String, Object> mount = new HashMap<>(Map.of("ammo", 5));
        ship.setCustomData(PenaMegaMagazine.KEY, new HashMap<>(Map.of("slots", Map.of("A", mount))));
        var magazine = PenaMegaMagazine.status(ship);
        var slots = (Map<?, ?>) magazine.get("slots");
        readOnly(magazine::clear, "magazine");
        readOnly(((Map<?, ?>) slots.get("A"))::clear, "mount");
        mount.put("ammo", 4);
        check(Map.of("ammo", 5).equals(slots.get("A")), "mount snapshot");

        Map<String, Object> actor = new HashMap<>(Map.of("phase", "normal"));
        engine.getCustomData().put(UnicornNtdEnhancement.KEY, new HashMap<>(Map.of("actors", List.of(actor))));
        var ntd = UnicornNtdEnhancement.status(engine);
        var actors = (List<?>) ntd.get("actors");
        readOnly(ntd::clear, "NTD");
        readOnly(((Map<?, ?>) actors.get(0))::clear, "actor");
        actor.put("phase", "ntd");
        check(Map.of("phase", "normal").equals(actors.get(0)), "actor snapshot");
    }

    private static void salvoHistory() {
        var slot = stub(WeaponSlotAPI.class, Map.of("getId", "A"));
        var spec = stub(WeaponSpecAPI.class, Map.of("getChargeTime", 1f));
        var weapon = stub(WeaponAPI.class, Map.of("getSlot", slot, "getSpec", spec,
                "getId", "Moci_fw_psycho_missile_5", "getEffectPlugin", new PsychoWeaponClock(),
                "getChargeLevel", 0f, "getMaxAmmo", 5, "setForceFireOneFrame", true, "setForceNoFireOneFrame", true));
        var hull = stub(ShipHullSpecAPI.class, Map.of("isDHull", false, "getHullId", "Moci_RX_104FF_framework_arsenal"));
        // Skip the visual pose so this test needs no combat renderer.
        var ship = stub(ShipAPI.class, Map.of("getAllWeapons", List.of(weapon), "getId", "ship",
                "getOwner", 0, "getHullSpec", hull, "isAlive", false));
        var engine = stub(CombatEngineAPI.class, Map.of("getTotalElapsedTime", 0f));
        var controller = PsychoSalvoCoordinator.get(engine, ship);
        for (int shots : new int[]{5, 2}) {
            check(controller.nativeFirstShot(weapon), "native shot");
            readOnly(() -> PsychoSalvoCoordinator.status(ship).remove("lastFireLocalElapsed"), "salvo");
            controller.mountProgress(weapon, shots, 5 - shots, true);
        }
        var byShip = (Map<?, ?>) PsychoTelemetry.state(engine).get("shipSalvoHistoryByShip");
        var rounds = (List<?>) byShip.get("ship");
        List<Object> counts = new ArrayList<>();
        for (Object round : rounds) {
            var slots = (Map<?, ?>) ((Map<?, ?>) round).get("slots");
            counts.add(((Map<?, ?>) slots.get("A")).get("roundShots"));
        }
        check(counts.equals(List.of(5, 2)), "salvo history reused a mount's live map");
    }

    private static final class Laser extends Moci_DecoLaserFacingController {
        int calls;
        boolean firing;
        float angle;

        @Override public void applyDeflection(boolean active, float facing, float offset) {
            calls++;
            firing = active;
            angle = facing + offset;
        }
    }

    private static void lidar() {
        var engines = stub(ShipEngineControllerAPI.class, Map.of("getShipEngines", List.of()));
        var ship = stub(ShipAPI.class, Map.of("getEngineController", engines, "getAllWeapons", List.of(),
                "hasListenerOfClass", true, "getFacing", 90f));
        var stats = stub(MutableShipStatsAPI.class, Map.of("getEntity", ship, "getBeamPDWeaponRangeBonus", new StatBonus()));
        var system = new Moci_Lidararray();
        system.unapply(stats, "lidar"); // System initializes before the weapon effects.
        var left = new Laser();
        var right = new Laser();
        var single = new Laser();
        var foreign = new Laser();
        Moci_Lidararray.registerDecoWeapon(ship, "pair", left);
        var before = Moci_Lidararray.getDecoWeapons(ship);
        readOnly(before::clear, "lidar registry");
        readOnly(before.get("pair")::clear, "lidar group");
        Moci_Lidararray.registerDecoWeapon(ship, "other", single);
        Moci_Lidararray.registerDecoWeapon(ship, "pair", right);
        Moci_Lidararray.registerDecoWeapon(stub(ShipAPI.class), "pair", foreign);
        check(before.get("pair").equals(List.of(left)), "lidar snapshot");
        check(Moci_Lidararray.getDecoWeapons(ship).get("pair").equals(List.of(left, right)), "registration order");

        system.apply(stats, "lidar", State.IN, 0.5f);
        check(left.firing && right.firing && single.firing, "late laser registration");
        check(Math.abs(left.angle - 92f) < 0.01f && Math.abs(right.angle - 88f) < 0.01f
                && single.angle == left.angle, "laser spread must alternate within each group");
        system.unapply(stats, "lidar");
        for (var laser : List.of(left, right, single)) {
            check(laser.calls == 2 && !laser.firing && laser.angle == 90f, "laser shutdown");
        }
        check(foreign.calls == 0, "laser registry leaked across ships");
    }

    private static void weaponBeforeSystem() {
        var ship = stub(ShipAPI.class, Map.of("getAllWeapons", List.of(), "hasListenerOfClass", true,
                "getFacing", 170f, "getEngineController", stub(ShipEngineControllerAPI.class, Map.of("getShipEngines", List.of()))));
        var slot = stub(WeaponSlotAPI.class, Map.of("getLocation", new Vector2f(5, 2), "getAngle", 30f));
        List<Float> angles = new ArrayList<>();
        List<String> fire = new ArrayList<>();
        var weapon = (WeaponAPI) Proxy.newProxyInstance(WeaponAPI.class.getClassLoader(), new Class<?>[]{WeaponAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getShip" -> ship;
                    case "getSlot" -> slot;
                    case "setSuspendAutomaticTurning" -> null;
                    case "setCurrAngle" -> angles.add((float) args[0]);
                    case "setForceFireOneFrame", "setForceNoFireOneFrame" -> fire.add(method.getName());
                    default -> throw new AssertionError(method);
                });
        var controller = new Moci_DecoLaserFacingController();
        var engine = stub(CombatEngineAPI.class, Map.of("isPaused", false));
        controller.advance(0.1f, engine, weapon);
        controller.advance(0.1f, engine, weapon);
        var stats = stub(MutableShipStatsAPI.class, Map.of("getEntity", ship, "getBeamPDWeaponRangeBonus", new StatBonus()));
        var system = new Moci_Lidararray();
        system.apply(stats, "lidar", State.IN, 0.5f);
        system.unapply(stats, "lidar");
        check(angles.size() == 2 && Math.abs(angles.get(0) + 158f) < 0.01f && angles.get(1) == -160f,
                "register once and normalize slot angle before deflection");
        check(fire.equals(List.of("setForceFireOneFrame", "setForceNoFireOneFrame")), "laser firing sequence");
    }

    private static void aiDefinition() {
        List<String> input = new ArrayList<>(List.of("original"));
        var ai = new AITypeDefinition("test", "test", "", false, 1, "", "",
                input, input, 1, input, input, false, true, 1, false, false, false, input);
        input.clear();
        for (var list : List.of(ai.skillPool, ai.defaultSkills, ai.defaultAuxEffects, ai.auxSkillPool, ai.evolvedAiIds)) {
            check(list.equals(List.of("original")), "AI definition retained input");
            readOnly(list::clear, "AI definition list");
        }
        check("original".equals(ai.evolvedAiId), "AI evolution ID");
    }

    public static void main(String[] args) {
        var engine = stub(CombatEngineAPI.class);
        var ship = stub(ShipAPI.class);
        telemetry(engine);
        status(engine, ship);
        salvoHistory();
        lidar();
        weaponBeforeSystem();
        aiDefinition();
        System.out.println("Map exposure checks passed");
    }
}
