package data.scripts.weapons.wingman;

import com.fs.starfarer.api.combat.ArmorGridAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.StatBonus;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import com.fs.starfarer.api.util.DynamicStatsAPI;
import org.moci.mechlib.api.FunnelAPI;
import org.moci.mechlib.api.FunnelSortieStats;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/** Exercise the wired modules' actual flight, repair and recharge logic with real MutableStat values. */
public final class LineBitSortieRegression {
    private static final FunnelSortieStats BOOST = new FunnelSortieStats(2f, 1.5f, 3, 1.25f);
    private static int checks;

    public static void main(String[] args) {
        Unit carrier = new Unit(), module = new Unit(), other = new Unit();
        WeaponAPI hand = launcher(carrier.ship, "MOCI_LINEBIT_5");
        WeaponAPI pack = launcher(carrier.ship, "MOCI_LINEBIT_10");
        WeaponAPI large = launcher(carrier.ship, "MOCI_LINEBIT_20");
        check(new Moci_LineBitSortie(module.ship, hand).activeSeconds() == 5f, "hand duration");
        check(new Moci_LineBitSortie(module.ship, pack).activeSeconds() == 10f, "pack duration");
        check(new Moci_LineBitSortie(module.ship, large).activeSeconds() == 20f, "NZ duration");
        check(new Moci_LineBitSortie(module.ship, launcher(carrier.ship, "MOCI_LINEBIT_0")).activeSeconds() == 20f,
                "invalid duration falls back");
        FunnelAPI.setLauncherModifier(hand, "launch", BOOST);
        var flight = new Moci_LineBitSortie(module.ship, hand);
        check(flight.activeSeconds() == 6.25f && flight.moveSpeedMult() == 1.5f, "launch snapshot");
        check(new Moci_LineBitSortie(other.ship, pack).activeSeconds() == 10f, "independent launcher");
        check(module.speed.getModifiedValue() == 150f && module.accel.getModifiedValue() == 75f
                && module.brake.getModifiedValue() == 30f, "flight speed and thrust");
        module.speed.modifyPercent("return", 100f);
        flight.updateSpeed();
        check(module.speed.getModifiedValue() == 300f, "return boost and flight speed stack once");
        FunnelAPI.removeLauncherModifier(hand, "launch");
        flight.updateSpeed();
        check(flight.activeSeconds() == 6.25f && module.speed.getModifiedValue() == 200f,
                "speed is live, active time is fixed for one sortie");
        FunnelAPI.setSortieModifier(carrier.ship, "system", BOOST);
        flight.updateSpeed();
        check(module.speed.getModifiedValue() == 300f, "mother's effect enabled mid-flight");
        flight.clearSpeed();
        check(module.speed.getModifiedValue() == 200f && module.accel.isUnmodified() && module.brake.isUnmodified(),
                "cleanup preserves other modifiers");

        Moci_LineBitSortie.docked(module.ship);
        check(!Moci_LineBitSortie.recovering(other.ship, hand, .5f), "separate module state");
        check(Moci_LineBitSortie.recovering(module.ship, hand, .5f), "one work second left");
        FunnelAPI.removeSortieModifier(carrier.ship, "system");
        check(Moci_LineBitSortie.recovering(module.ship, hand, .5f), "removal retains partial charge");
        check(!Moci_LineBitSortie.recovering(module.ship, hand, .5f), "recharge completed");

        module.hp = 10f;
        module.cells[0][0] = 1f;
        Moci_LineBitSortie.docked(module.ship);
        FunnelAPI.setSortieModifier(carrier.ship, "system", BOOST);
        module.repair.advance(.5f);
        check(module.hp == 50f && module.cells[0][0] == 10f && module.cells[0][1] == 20f,
                "repair runs at vanilla speed without reducing intact armor");
        check(Moci_LineBitSortie.recovering(module.ship, hand, 8f), "no charge before repair finishes");
        module.repair.advance(.5f);
        check(module.repair == null && module.hp == 100f && module.cells[0][0] == 20f, "repair complete");
        check(Moci_LineBitSortie.recovering(module.ship, hand, 0f)
                && Moci_LineBitSortie.recovering(module.ship, hand, .75f), "repair then recharge");
        check(!Moci_LineBitSortie.recovering(module.ship, hand, .25f) && module.data.isEmpty(),
                "recharge at twice the speed");
        Moci_LineBitSortie.docked(module.ship);
        FunnelAPI.setLauncherModifier(hand, "jammer", new FunnelSortieStats(0f, 1f, 0));
        check(Moci_LineBitSortie.recovering(module.ship, hand, 30f), "zero recharge rate holds the launcher");
        FunnelAPI.removeLauncherModifier(hand, "jammer");
        check(Moci_LineBitSortie.recovering(module.ship, hand, .5f)
                && !Moci_LineBitSortie.recovering(module.ship, hand, .5f), "resume after jammer");
        module.cells[0][1] = 0f;
        Moci_LineBitSortie.docked(module.ship);
        check(module.repair != null, "armor damage alone requires repair");
        module.hp = 0f;
        module.repair.advance(.1f);
        check(module.repair == null && module.data.isEmpty(), "destroyed module releases repair state");
        System.out.println("LineBitSortieRegression: " + checks + " checks passed");
    }

    private static WeaponAPI launcher(ShipAPI ship, String duration) {
        var tags = Set.of(FunnelAPI.LAUNCHER_TAG, duration);
        var spec = fake(WeaponSpecAPI.class, (name, args) -> switch (name) {
            case "hasTag" -> tags.contains(args[0]);
            case "getTags" -> tags;
            default -> null;
        });
        return fake(WeaponAPI.class, (name, args) -> switch (name) {
            case "getShip" -> ship;
            case "getSpec" -> spec;
            case "isDecorative" -> true;
            default -> null;
        });
    }

    private static final class Unit {
        final Map<String, Object> data = new HashMap<>();
        final MutableStat speed = new MutableStat(100f), accel = new MutableStat(50f), brake = new MutableStat(20f);
        final float[][] cells = {{20f, 20f}};
        float hp = 100f;
        AdvanceableListener repair;
        final Map<String, StatBonus> bonuses = new HashMap<>();
        final DynamicStatsAPI dynamic = fake(DynamicStatsAPI.class, (name, args) -> switch (name) {
            case "getMod" -> bonuses.computeIfAbsent((String) args[0], key -> new StatBonus());
            case "getMods" -> bonuses;
            default -> null;
        });
        final ArmorGridAPI armor = fake(ArmorGridAPI.class, (name, args) -> switch (name) {
            case "getGrid" -> cells;
            case "getMaxArmorInCell" -> 20f;
            case "getArmorValue" -> cells[(int) args[0]][(int) args[1]];
            case "setArmorValue" -> cells[(int) args[0]][(int) args[1]] = (float) args[2];
            default -> null;
        });
        final MutableShipStatsAPI stats = fake(MutableShipStatsAPI.class, (name, args) -> switch (name) {
            case "getDynamic" -> dynamic;
            case "getMaxSpeed" -> speed;
            case "getAcceleration" -> accel;
            case "getDeceleration" -> brake;
            default -> null;
        });
        final ShipAPI ship = fake(ShipAPI.class, (name, args) -> switch (name) {
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String) args[0], args[1]);
            case "removeCustomData" -> data.remove(args[0]);
            case "getArmorGrid" -> armor;
            case "getMutableStats" -> stats;
            case "getMaxHitpoints" -> 100f;
            case "getHitpoints" -> hp;
            case "setHitpoints" -> hp = (float) args[0];
            case "isAlive" -> hp > 0f;
            case "addListener" -> repair = (AdvanceableListener) args[0];
            case "removeListener" -> repair = null;
            default -> null;
        });
    }

    private static <T> T fake(Class<T> type, BiFunction<String, Object[], Object> handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
            if (m.getName().equals("hashCode")) return System.identityHashCode(p);
            if (m.getName().equals("equals")) return p == a[0];
            Object value = handler.apply(m.getName(), a);
            if (value == null && m.getReturnType() == boolean.class) return false;
            return value;
        }));
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
        checks++;
    }
}
