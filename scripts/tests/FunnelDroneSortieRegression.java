package data.scripts.weapons.wingman;

import com.fs.starfarer.api.combat.AmmoTrackerAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import com.fs.starfarer.api.util.DynamicStatsAPI;
import org.lwjgl.util.vector.Vector2f;
import org.moci.mechlib.api.FunnelAPI;
import org.moci.mechlib.api.FunnelSortieStats;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/** Cover native AI launchers with a tracker that stores elapsed seconds, as in 0.98a. */
public final class FunnelDroneSortieRegression {
    private static int checks;

    public static void main(String[] args) {
        Unit ship = new Unit(), first = new Unit(), second = new Unit(), other = new Unit();
        Rack rack = new Rack(ship, .15f, true), ordinary = new Rack(ship, .1f, false);
        Moci_FunnelDroneSortie.onLaunch(ordinary.weapon, other.ship);
        check(ship.listeners.isEmpty() && other.listeners.isEmpty(), "unmarked projectile ignored");

        first.speed.modifyMult("external", .8f);
        Moci_FunnelDroneSortie.onLaunch(rack.weapon, first.ship);
        check(ship.listeners.size() == 1 && rack.writes == 0, "neutral listener");
        check(first.speed.getModifiedValue() == 80f && first.velocity.x == 400f, "default flight unchanged");
        rack.modify(2f, 1.5f);
        ship.advance();
        near(rack.rate, .3f, "charging faster");
        near(rack.progress(), .4f, "progress retained on rate change");
        near(first.speed.getModifiedValue(), 120f, "existing drone and external speed");
        near(first.accel.getModifiedValue(), 90f, "acceleration");
        near(first.decel.getModifiedValue(), 60f, "braking");
        near(first.velocity.x, 400f, "existing drone launch impulse not replayed");
        Moci_FunnelDroneSortie.onLaunch(rack.weapon, second.ship);
        check(ship.listeners.size() == 1 && rack.writes == 1, "second launch shares tracker");
        near(second.velocity.x, 600f, "launch velocity");
        near(second.speed.getModifiedValue(), 150f, "second drone speed");
        rack.modify(0f, .75f);
        ship.advance();
        check(rack.rate == 0f, "pause native recharge");
        rack.elapsed = 0f;
        rack.modify(.5f, 1f);
        ship.advance();
        near(rack.rate, .075f, "re-enable native charge");
        near(rack.progress(), .4f, "paused progress restored");
        near(first.speed.getModifiedValue(), 80f, "independent modifier retained");
        near(second.speed.getModifiedValue(), 100f, "speed removed from sibling");

        rack.rate = .03f;
        FunnelAPI.removeLauncherModifier(rack.weapon, "test");
        ship.advance();
        near(rack.rate, .03f, "respect temporary foreign rate");
        rack.rate = .075f;
        ship.advance();
        near(rack.rate, .15f, "restore baseline once foreign rate released");
        near(rack.progress(), .4f, "restore baseline progress");

        Rack finite = new Rack(ship, 0f, true);
        finite.modify(2f, 1.25f);
        Moci_FunnelDroneSortie.onLaunch(finite.weapon, other.ship);
        ship.advance();
        check(finite.writes == 0 && finite.rate == 0f && ship.listeners.size() == 2, "no free ammo on finite launcher");
        near(other.speed.getModifiedValue(), 125f, "independent launcher");
        near(second.speed.getModifiedValue(), 100f, "launchers isolated");
        other.owner = 1;
        ship.advance();
        near(other.speed.getModifiedValue(), 100f, "captured drone");
        rack.modify(0f, 2f);
        ship.advance();
        rack.remaining = 9;
        ship.advance();
        rack.remaining = 8;
        ship.removed = true;
        ship.advance();
        check(ship.listeners.isEmpty() && rack.rate == .15f, "removed source releases launcher state");
        near(rack.progress(), 0f, "full external resupply cancels old charge");
        near(first.speed.getModifiedValue(), 80f, "removed source restores speed");
        psychoMagazines();
        System.out.println("Native AI funnel sorties and missile recharge: " + checks + " checks passed.");
    }

    private static void psychoMagazines() {
        Unit host = new Unit();
        for (int capacity : new int[]{4, 5, 6, 5, 6, 8}) {
            float rate = capacity / 24f;
            Rack rack = new Rack(host, rate, true);
            rack.capacity = rack.reloadSize = capacity;
            rack.elapsed = 12f;
            var recharge = new Moci_FunnelRecharge(rack.weapon);
            recharge.advance();
            check(rack.writes == 0 && rack.trackerReads == 0, "neutral multiplier leaves tracker untouched");
            rack.hasTracker = false;
            rack.modify(2f, 1.5f);
            recharge.advance();
            check(rack.writes == 0, "no tracker");
            rack.hasTracker = true;
            recharge.advance();
            near(rack.rate, rate * 2f, "native salvo magazine recharges twice as fast");
            near(rack.progress(), .5f, "half-charged missile magazine");
            check(rack.remaining == 2 && rack.capacity == capacity, "missile ammo and capacity unchanged");
            FunnelAPI.removeLauncherModifier(rack.weapon, "test");
            recharge.advance();
            near(rack.rate, rate, "native salvo rate restored");
            near(rack.elapsed, 12f, "salvo percentage retained");
            rack.rate = .01f;
            recharge.advance();
            check(rack.writes == 2 && rack.rate == .01f, "no neutral write after removal");
        }
    }

    private static final class Unit {
        final MutableStat speed = new MutableStat(100f), accel = new MutableStat(60f), decel = new MutableStat(40f);
        final Vector2f velocity = new Vector2f(400f, 0f);
        final List<Object> listeners = new ArrayList<>();
        final Map<String, Object> data = new HashMap<>();
        int owner;
        boolean removed;
        final DynamicStatsAPI dynamic = proxy(DynamicStatsAPI.class, (n,a) -> n.equals("getMods") ? Map.of() : null);
        final MutableShipStatsAPI stats = proxy(MutableShipStatsAPI.class, (n,a) -> switch(n) {
            case "getMaxSpeed" -> speed;
            case "getAcceleration" -> accel;
            case "getDeceleration" -> decel;
            case "getDynamic" -> dynamic;
            default -> throw new AssertionError(n);
        });
        final ShipAPI ship = proxy(ShipAPI.class, (n,a) -> switch (n) {
            case "getListeners" -> listeners.stream().filter(((Class<?>)a[0])::isInstance).toList();
            case "addListener" -> listeners.add(a[0]);
            case "removeListener" -> listeners.remove(a[0]);
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String)a[0], a[1]);
            case "removeCustomData" -> data.remove(a[0]);
            case "getMutableStats" -> stats;
            case "getVelocity" -> velocity;
            case "getOwner" -> owner;
            case "isAlive" -> true;
            case "wasRemoved" -> removed;
            case "isHulk", "isStationModule" -> false;
            case "getStationSlot", "getParentStation" -> null;
            default -> throw new AssertionError(n);
        });

        void advance() {
            for (Object o : List.copyOf(listeners)) if (o instanceof Moci_FunnelDroneSortie state) state.advance(.1f);
        }
    }

    private static final class Rack {
        float rate, elapsed;
        int writes, remaining = 2, capacity = 9, reloadSize = 2, trackerReads;
        boolean hasTracker = true;
        final WeaponAPI weapon;

        Rack(Unit host, float base, boolean funnel) {
            rate = base;
            elapsed = base > 0f ? .4f * reloadSize / base : 0f;
            var spec = proxy(WeaponSpecAPI.class, (n,a) -> switch (n) {
                case "hasTag" -> funnel && a[0].equals("mechlib_funnel_launcher");
                case "getAmmoPerSecond" -> base;
                default -> throw new AssertionError(n);
            });
            var ammo = proxy(AmmoTrackerAPI.class, (n,a) -> switch (n) {
                case "usesAmmo" -> true;
                case "getAmmo" -> remaining;
                case "getMaxAmmo" -> capacity;
                case "getAmmoPerSecond" -> rate;
                case "setAmmoPerSecond" -> { writes++; yield rate = (float)a[0]; }
                case "getReloadProgress" -> progress();
                case "setReloadProgress" -> elapsed = (float)a[0] * reloadSize / rate;
                default -> throw new AssertionError(n);
            });
            weapon = proxy(WeaponAPI.class, (n,a) -> switch (n) {
                case "getSpec" -> spec;
                case "getShip" -> host.ship;
                case "getAmmoTracker" -> { trackerReads++; yield hasTracker ? ammo : null; }
                case "isDecorative", "hasAIHint" -> false;
                default -> throw new AssertionError(n);
            });
        }

        float progress() { return elapsed * rate / reloadSize; }
        void modify(float recharge, float speed) {
            FunnelAPI.setLauncherModifier(weapon, "test", new FunnelSortieStats(recharge, speed, 2));
        }
    }

    private static <T> T proxy(Class<T> api, BiFunction<String, Object[], Object> f) {
        return api.cast(Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api}, (p,m,a) -> switch(m.getName()) {
            case "equals" -> p == a[0];
            case "hashCode" -> System.identityHashCode(p);
            default -> f.apply(m.getName(), a);
        }));
    }

    private static void near(float actual, float expected, String name) {
        check(Math.abs(actual - expected) < .001f, name + " expected " + expected + ", got " + actual);
    }

    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
        checks++;
    }
}
