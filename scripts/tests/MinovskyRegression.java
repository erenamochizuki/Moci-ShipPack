import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.plugins.ShipSystemStatsScript.State;
import com.fs.starfarer.api.util.DynamicStatsAPI;
import data.shipsystems.scripts.Moci_MissileJammerSystemScript;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.lwjgl.util.vector.Vector2f;

/** Drive the packaged system callbacks and its combat plugin against real stat objects. */
public final class MinovskyRegression {
    private static final String ID = "Moci_minovsky_particle";

    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (o, m, a) -> {
            if (m.getName().equals("hashCode")) return System.identityHashCode(o);
            if (m.getName().equals("equals")) return o == a[0];
            Object value = answer.apply(m.getName(), a);
            if (value == null && m.getReturnType() == boolean.class) return false;
            if (value == null && m.getReturnType() == float.class) return 0f;
            return value;
        }));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private final List<ShipAPI> ships = new ArrayList<>();
    private final List<EveryFrameCombatPlugin> plugins = new ArrayList<>();
    private final Vector2f missilePos = new Vector2f(400f, 0f);
    private final MutableStat turn = new MutableStat(120f);
    private int flashes, particles, quadrants;

    private final class Ship {
        final ShipAPI api;
        final Vector2f pos;
        final StatBonus ballistic = new StatBonus(), energy = new StatBonus(), missiles = new StatBonus();
        final StatBonus ecm = new StatBonus();
        final List<Object> listeners = new ArrayList<>();
        final Set<String> tags = new HashSet<>();
        final Moci_MissileJammerSystemScript script = new Moci_MissileJammerSystemScript();
        boolean active, alive = true;

        Ship(String name, int side, HullSize size, float x) {
            pos = new Vector2f(x, 0f);
            var dynamic = stub(DynamicStatsAPI.class, (m, a) -> m.equals("getMod") ? ecm : null);
            var stats = stub(MutableShipStatsAPI.class, (m, a) -> switch (m) {
                case "getEntity" -> entity();
                case "getDynamic" -> dynamic;
                case "getBallisticWeaponRangeBonus" -> ballistic;
                case "getEnergyWeaponRangeBonus" -> energy;
                case "getMissileWeaponRangeBonus" -> missiles;
                default -> null;
            });
            var system = stub(ShipSystemAPI.class, (m, a) -> m.equals("isActive") ? active : null);
            api = stub(ShipAPI.class, (m, a) -> switch (m) {
                case "getId" -> name;
                case "getOwner" -> side;
                case "getLocation" -> pos;
                case "getVelocity" -> new Vector2f();
                case "getCollisionRadius" -> 100f;
                case "getHullSize" -> size;
                case "isAlive" -> alive;
                case "getSystem" -> system;
                case "getMutableStats" -> stats;
                case "hasTag" -> tags.contains(a[0]);
                case "addListener" -> listeners.add(a[0]);
                case "removeListener" -> listeners.remove(a[0]);
                default -> null;
            });
            ships.add(api);
        }

        ShipAPI entity() { return api; }

        void apply(State state) {
            active = state == State.IN || state == State.ACTIVE || state == State.OUT;
            script.apply(api.getMutableStats(), ID, state, state == State.ACTIVE ? 1f : active ? .5f : 0f);
        }

        void off() {
            active = false;
            script.unapply(api.getMutableStats(), ID);
        }

        void range(float expected) {
            for (StatBonus stat : List.of(ballistic, energy, missiles)) {
                check(stat.computeEffective(1f) == expected, api.getId() + " range expected " + expected);
            }
        }

        void damage(Ship from, float expected) {
            for (Class<?> type : List.of(BeamAPI.class, DamagingProjectileAPI.class)) {
                Object shot = stub(type, (m, a) -> m.equals("getSource") ? from.api : null);
                MutableStat amount = new MutableStat(1f);
                var damage = stub(DamageAPI.class, (m, a) -> m.equals("getModifier") ? amount : null);
                for (Object obj : listeners) {
                    if (obj instanceof DamageTakenModifier mod) mod.modifyDamageTaken(shot, api, damage, pos, false);
                }
                check(amount.getModifiedValue() == expected, type + " from " + from.api.getId() + " to " + api.getId());
            }
        }
    }

    private void advance() {
        for (var p : List.copyOf(plugins)) p.advance(1f / 60f, List.of());
    }

    private void run() {
        // Misc reads settings in its static initializer, including for distance calculations.
        Global.setSettings(stub(SettingsAPI.class, (m, a) -> switch (m) {
            case "getFloat" -> 1f;
            case "getInt" -> 1;
            default -> null;
        }));
        Map<String, Object> data = new HashMap<>();
        var stats = stub(MutableShipStatsAPI.class, (m, a) -> m.equals("getMaxTurnRate") ? turn : null);
        var missile = stub(MissileAPI.class, (m, a) -> switch (m) {
            case "getEngineStats" -> stats;
            case "getLocation" -> missilePos;
            case "getOwner" -> 1;
            default -> null;
        });
        var grid = stub(CollisionGridAPI.class, (m, a) -> List.of(missile).iterator());
        Global.setCombatEngine(stub(CombatEngineAPI.class, (m, a) -> switch (m) {
            case "getCustomData" -> data;
            case "getShips" -> ships;
            case "getMissileGrid" -> grid;
            case "isEntityInPlay" -> a[0] == missile || ships.contains(a[0]);
            case "addPlugin" -> plugins.add((EveryFrameCombatPlugin) a[0]);
            case "removePlugin" -> plugins.remove(a[0]);
            case "addHitParticle" -> flashes++;
            case "addSmoothParticle", "addNebulaParticle" -> {
                Vector2f pos = (Vector2f) a[0], velocity = (Vector2f) a[1];
                // First source is stationary at (0, 0). Exclude slow ambient dust.
                if (flashes == 1 && velocity.lengthSquared() > 100f * 100f) {
                    check(Vector2f.dot(pos, velocity) > 0f, "burst must travel outwards");
                    quadrants |= 1 << ((velocity.x < 0 ? 1 : 0) + (velocity.y < 0 ? 2 : 0));
                }
                yield particles++;
            }
            default -> null;
        }));

        Ship first = new Ship("first", 0, HullSize.CAPITAL_SHIP, 0f);
        Ship second = new Ship("second", 1, HullSize.CAPITAL_SHIP, 5000f);
        Ship ally = new Ship("ally", 0, HullSize.CRUISER, 2100f);
        Ship enemy = new Ship("enemy", 1, HullSize.CAPITAL_SHIP, 3000f);
        Ship small = new Ship("small", 1, HullSize.FRIGATE, 250f);
        Ship immune = new Ship("immune", 0, HullSize.DESTROYER, 500f);
        immune.tags.add(Moci_MissileJammerSystemScript.playerSkillBanTag);
        first.off();
        advance();
        check(first.ecm.isUnmodified(), "passive ECM bonus");
        check(first.listeners.isEmpty() && turn.isUnmodified() && flashes + particles == 0, "idle effects");

        missilePos.x = 3000f;
        for (State state : List.of(State.IN, State.IN, State.ACTIVE, State.ACTIVE, State.OUT)) {
            first.apply(state);
            advance();
            check(flashes == 1 && turn.getModifiedValue() == 0, "one burst and active jamming during " + state);
        }
        check(quadrants == 15, "burst must cover all four quadrants");
        check(particles == 24 + 24 * 12, "original vapor and spray counts");
        for (State state : List.of(State.IN, State.IN, State.ACTIVE)) {
            first.apply(state);
            advance();
            check(flashes == 2, "OUT to IN should restart the burst once");
        }
        int afterRestart = particles;
        check(afterRestart == 2 * (24 + 24 * 12), "original spray on restart");
        for (int i = 0; i < 180; i++) {
            first.apply(State.ACTIVE);
            advance();
        }
        check(flashes == 2 && particles == afterRestart, "steady field must not spawn engine particles");
        first.range(1f);
        ally.range(.55f);
        enemy.range(.5f);
        small.range(.6f);
        small.tags.add(Moci_MissileJammerSystemScript.playerSkillBanTag);
        advance();
        small.range(1f);
        small.tags.remove(Moci_MissileJammerSystemScript.playerSkillBanTag);
        advance();
        small.range(.6f);
        immune.range(1f);
        immune.damage(second, .2f);
        enemy.damage(ally, 1f);
        enemy.damage(second, .2f);
        enemy.damage(first, .2f);

        missilePos.x = enemy.pos.x = 3001f;
        advance();
        enemy.range(1f);
        check(enemy.listeners.isEmpty() && turn.isUnmodified(), "out of range cleanup");
        missilePos.x = enemy.pos.x = 3000f;
        second.apply(State.ACTIVE);
        advance();
        check(plugins.size() == 1 && flashes == 3, "one plugin for two sources");
        enemy.range(.5f);
        enemy.damage(small, 1f);
        first.off();
        advance();
        enemy.range(.5f);
        enemy.damage(small, .2f);
        small.range(1f);
        check(turn.getModifiedValue() == 0, "second field still covers missile");
        second.apply(State.IDLE);
        advance();
        enemy.range(1f);
        check(turn.isUnmodified() && enemy.listeners.isEmpty(), "idle cleanup");

        first.apply(State.IN);
        advance();
        check(flashes == 4 && turn.getModifiedValue() == 0, "reactivation");
        first.alive = false;
        advance();
        enemy.range(1f);
        check(turn.isUnmodified() && ally.listeners.isEmpty(), "source death cleanup");
        second.apply(State.ACTIVE);
        advance();
        enemy.range(.5f);
        ships.remove(second.api);
        advance();
        enemy.range(1f);
        check(plugins.isEmpty() && data.isEmpty() && turn.isUnmodified(), "source removal cleanup");
        System.out.println("Minovsky system passed: idle, burst, range, immunity, damage, overlap, cleanup.");
    }

    public static void main(String[] args) {
        try {
            new MinovskyRegression().run();
        } finally {
            Global.setCombatEngine(null);
            Global.setSettings(null);
        }
    }
}
