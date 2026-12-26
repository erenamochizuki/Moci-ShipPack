package data.scripts.weapons.animation;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.lwjgl.util.vector.Vector2f;
import org.moci.mechlib.api.FunnelAPI;
import org.moci.mechlib.api.FunnelSortieStats;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;

/** Exercises each real HSI controller with an engine-free launcher and simulated completed beam pulses. */
public final class HSISortieRegression {
    private static final String BUFF = "test_sortie";
    private static int checks;

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private static <T> T fake(Class<T> type, BiFunction<String, Object[], Object> behavior) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
            if (m.getName().equals("equals")) return p == a[0];
            if (m.getName().equals("hashCode")) return System.identityHashCode(p);
            Object result = behavior.apply(m.getName(), a);
            if (result == null && m.getReturnType() == boolean.class) return false;
            if (result == null && m.getReturnType() == float.class) return 0f;
            if (result == null && m.getReturnType() == int.class) return 0;
            return result;
        }));
    }

    private static final class Unit {
        final Vector2f pos = new Vector2f();
        final Map<String, Object> data = new HashMap<>();
        final List<WeaponAPI> guns = new ArrayList<>();
        final MutableStat energyDamage = new MutableStat(1f);
        final MutableShipStatsAPI stats = fake(MutableShipStatsAPI.class, (method, args) -> switch (method) {
            case "getEnergyWeaponDamageMult" -> energyDamage;
            case "getEnergyWeaponRangeBonus" -> new StatBonus();
            case "getDynamic" -> null;
            default -> new MutableStat(1f);
        });
        final ShipEngineControllerAPI engines = fake(ShipEngineControllerAPI.class, (method, args) ->
                method.equals("getShipEngines") ? List.of() : null);
        final ShipAPI api = fake(ShipAPI.class, (method, args) -> switch (method) {
            case "isAlive" -> true;
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String) args[0], args[1]);
            case "removeCustomData" -> data.remove(args[0]);
            case "getLocation" -> pos;
            case "getAllWeapons" -> guns;
            case "getEngineController" -> engines;
            case "getMutableStats" -> stats;
            default -> null;
        });

        WeaponAPI addGun(String tag) {
            WeaponSpecAPI spec = fake(WeaponSpecAPI.class, (method, args) -> switch (method) {
                case "hasTag" -> tag.equals(args[0]);
                case "getHardpointFireOffsets" -> List.of(new Vector2f());
                default -> null;
            });
            WeaponAPI gun = fake(WeaponAPI.class, (method, args) -> switch (method) {
                case "getSpec" -> spec;
                case "getShip" -> api;
                case "getLocation" -> pos;
                case "getBeams" -> List.of();
                case "getRange" -> 700f;
                case "getCooldownRemaining" -> 1f;
                default -> null;
            });
            guns.add(gun);
            return gun;
        }
    }

    private static void run(Class<?> controller, int base, float returnMult) throws Exception {
        Unit carrier = new Unit(), drone = new Unit(), enemy = new Unit();
        carrier.energyDamage.modifyMult("ship", 1.4f);
        WeaponAPI launcher = carrier.addGun(FunnelAPI.LAUNCHER_TAG);
        drone.addGun(FunnelAPI.WEAPON_TAG);
        enemy.pos.set(100f, 0f);
        // The four controllers expose similar commands but use different nested enums and constructors.
        Class<?> craft = Class.forName(controller.getName() + "$HSITunnelScript");
        Class<?> stage = Class.forName(controller.getName() + "$AIStage");
        Object script = base == 5
                ? craft.getConstructor(ShipAPI.class, WeaponAPI.class, int.class).newInstance(drone.api, launcher, 0)
                : craft.getConstructor(ShipAPI.class, WeaponAPI.class, int.class, WeaponAPI.class)
                        .newInstance(drone.api, launcher, 0, null);
        Method advance = craft.getMethod("advance", float.class);
        Method set = craft.getMethod("setStage", stage), get = craft.getMethod("getStage");
        Object move = stage.getField("MOVE").get(null), attack = stage.getField("ATTACK").get(null);
        Object returning = stage.getField("GO_TO_LAND").get(null);
        var target = craft.getDeclaredField("shipTarget");
        var charge = craft.getDeclaredField("CD");
        Class<?> side = Class.forName(controller.getName() + "$WeaponSide");
        Method setTarget = craft.getMethod("setTarget", Vector2f.class, base == 5 ? boolean.class : side);
        Object direction = base == 5 ? Boolean.TRUE : side.getField("LEFT").get(null);
        for (int bonus : new int[]{2, 0, -1}) {
            FunnelAPI.setLauncherModifier(launcher, BUFF, new FunnelSortieStats(2f, 1.5f, bonus));
            set.invoke(script, move);
            setTarget.invoke(script, new Vector2f(2500, 0), direction);
            for (int i = 0; i < 120 && get.invoke(script) == move; i++) advance.invoke(script, .05f);
            require(get.invoke(script) == attack, controller + " missed outbound destination");
            FunnelAPI.removeLauncherModifier(launcher, BUFF);
            set.invoke(script, move); // A repeated command in flight must not resample the attack limit.
            target.set(script, enemy.api);
            for (int i = 1; i <= base + bonus; i++) {
                set.invoke(script, attack);
                drone.pos.set(0, 0);
                advance.invoke(script, .01f);
                require((get.invoke(script) == returning) == (i == base + bonus),
                        controller + " wrong return order at pulse " + i);
            }
            require(charge.getFloat(script) == 5f, "attack bonus changed full recharge cost");
            require(drone.energyDamage.getMult() == 1.4f, "mother's normal energy modifier changed");
            drone.pos.set(2000f, 0f);
            FunnelAPI.setLauncherModifier(launcher, BUFF, new FunnelSortieStats(2f, 1.5f, 0));
            Vector2f previous = new Vector2f(drone.pos);
            advance.invoke(script, .01f);
            require(Math.abs(Vector2f.sub(previous, drone.pos, null).length() - 9f * returnMult) < .001f,
                    controller + " return speed");
            for (int i = 0; i < 100 && get.invoke(script) == returning; i++) advance.invoke(script, .05f);
            require(get.invoke(script).toString().equals("IN_CD"), "missed docking point at high speed");
            advance.invoke(script, 1f);
            require(charge.getFloat(script) == 3f, "live recharge multiplier");
            FunnelAPI.setLauncherModifier(launcher, BUFF, new FunnelSortieStats(0f, 1f, 0));
            advance.invoke(script, 10f);
            require(charge.getFloat(script) == 3f, "zero recharge pauses recovery");
            FunnelAPI.removeLauncherModifier(launcher, BUFF);
            advance.invoke(script, 1f);
            require(charge.getFloat(script) == 2f, "removing a modifier must preserve charge progress");
            advance.invoke(script, 2f);
            advance.invoke(script, .01f);
            require(get.invoke(script).toString().equals("WAITING_ORDER"), "next sortie");
        }
    }

    public static void main(String[] args) throws Exception {
        Global.setSettings(fake(SettingsAPI.class, (name, params) -> null));
        run(Moci_HSITunnelController.class, 3, 1.5f);
        run(Moci_HSITunnelController_new.class, 3, 1.5f);
        run(Moci_HSITunnelController_new_RX93.class, 5, 1.5f);
        run(Moci_HSITunnelController_v2.class, 3, 3.5f);
        System.out.println("HSI sortie regression: " + checks + " checks passed");
    }
}
