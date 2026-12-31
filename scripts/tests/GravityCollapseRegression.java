package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.lwjgl.util.vector.Vector2f;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static data.scripts.weapons.gravity.Moci_GravityCollapse.Pattern.*;

/** Real controller and explosion spec with simulated API inputs. No GL or game instance. */
public final class GravityCollapseRegression {
    private static <T> T api(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    private static void near(float actual, float expected) {
        check(Math.abs(actual - expected) < 0.001f, "expected " + expected + ", got " + actual);
    }

    private final Moci_GravityCollapse.Pattern pattern;
    private final Moci_GravityCollapse controller;
    private final List<BeamAPI> rays = new ArrayList<>();
    private final List<Float> offsets = List.of(0f, -4f, 1f, -2f, 2f, -3f, 3f, -1f, 4f);
    private final Vector2f targetPos = new Vector2f(90f, 40f);
    private float facing, cooldown;
    private boolean paused, phased, disabled, venting, removed;
    private int explosions;
    private DamagingExplosionSpec spec;
    private Vector2f impact;

    private final FluxTrackerAPI flux = api(FluxTrackerAPI.class, (self, m, args) -> switch (m.getName()) {
        case "isOverloadedOrVenting" -> venting;
        default -> throw new AssertionError(m);
    });
    private final ShipAPI source = api(ShipAPI.class, (self, m, args) -> switch (m.getName()) {
        case "isAlive" -> true;
        case "isPhased" -> phased;
        case "getFluxTracker" -> flux;
        default -> throw new AssertionError(m);
    });
    private final CombatEntityAPI target = api(CombatEntityAPI.class, (self, m, args) -> switch (m.getName()) {
        case "getLocation" -> targetPos;
        case "getFacing" -> facing;
        default -> throw new AssertionError(m);
    });
    private final WeaponSlotAPI slot = api(WeaponSlotAPI.class, (self, m, args) -> switch (m.getName()) {
        case "isHardpoint" -> true;
        default -> throw new AssertionError(m);
    });
    private final WeaponSpecAPI weaponSpec = api(WeaponSpecAPI.class, (self, m, args) -> switch (m.getName()) {
        case "getHardpointAngleOffsets" -> offsets;
        default -> throw new AssertionError(m);
    });
    private final WeaponAPI weapon = api(WeaponAPI.class, (self, m, args) -> switch (m.getName()) {
        case "getShip" -> source;
        case "getSlot" -> slot;
        case "getSpec" -> weaponSpec;
        case "getCurrAngle" -> 90f;
        case "getRange" -> 1725f;
        case "isDisabled" -> disabled;
        case "getCooldownRemaining" -> cooldown;
        case "isFiring" -> cooldown == 0f;
        default -> throw new AssertionError(m);
    });
    private final ViewportAPI offscreen = api(ViewportAPI.class, (self, m, args) -> switch (m.getName()) {
        case "isNearViewport" -> false;
        default -> throw new AssertionError(m);
    });
    private final CombatEngineAPI engine = api(CombatEngineAPI.class, (self, m, args) -> switch (m.getName()) {
        case "isPaused" -> paused;
        case "isCombatOver" -> false;
        case "isEntityInPlay" -> args[0] == source || args[0] == target && !removed;
        case "getViewport" -> offscreen;
        case "spawnDamagingExplosion" -> {
            check(args[1] == source, "wrong damage source");
            spec = (DamagingExplosionSpec) args[0];
            impact = (Vector2f) args[2];
            explosions++;
            yield null;
        }
        default -> throw new AssertionError(m);
    });

    private GravityCollapseRegression(Moci_GravityCollapse.Pattern pattern, boolean hit) {
        this.pattern = pattern;
        controller = new Moci_GravityCollapse(pattern);
        for (int i = 0; i < (pattern == BLAST ? 9 : 5); i++) {
            // Nearest hit is i=2 for both geometries. The first hit (i=1) is farther off axis.
            int index = i;
            float x = pattern == BLAST ? 10f : 10f + (i - 2) * 28f;
            Vector2f from = new Vector2f(x, 15f);
            Vector2f end = new Vector2f(97f + i, 45f);
            MutableStat mult = new MutableStat(1.5f);
            DamageAPI damage = api(DamageAPI.class, (self, m, args) -> switch (m.getName()) {
                case "getBaseDamage" -> 100f + index;
                case "getModifier" -> mult;
                default -> throw new AssertionError(m);
            });
            rays.add(api(BeamAPI.class, (self, m, args) -> switch (m.getName()) {
                case "getDamageTarget" -> hit && (index == 1 || index == 2) ? target : null;
                case "getFrom" -> from;
                case "getRayEndPrevFrame" -> end;
                case "getDamage" -> damage;
                default -> throw new AssertionError(m);
            }));
        }
    }

    private void step(float dt, float brightness) {
        controller.advance(dt, engine, weapon, rays, brightness);
    }

    private void release() {
        step(0.016f, 1f);
        cooldown = 1f;
        step(0.016f, 1f);
        check(controller.active().isEmpty(), "fired at full brightness");
        step(0.016f, 0.99f);
        check(controller.active().size() == 1, "expected one collapse");
    }

    private void validate() {
        check(explosions == 1, "wrong number of damaging explosions");
        near(spec.getMaxDamage(), pattern == BLAST ? 936f * 1.5f * 0.1f : 102f * 1.5f * 0.75f);
        near(spec.getMinDamage(), 0.5f * spec.getMaxDamage());
        near(spec.getDuration(), 0.1f);
        near(spec.getRadius(), 600f);
        if (pattern == BLAST) {
            check(spec.getCoreRadius() >= 22f && spec.getCoreRadius() <= 33f, "blast core");
        } else {
            near(spec.getCoreRadius(), 70f);
        }
        check(spec.getDamageType() == DamageType.ENERGY, "damage type");
        check(spec.getCollisionClass() == CollisionClass.PROJECTILE_NO_FF
                && spec.getCollisionClassByFighter() == CollisionClass.PROJECTILE_NO_FF, "friendly fire");
        check("rifttorpedo_explosion".equals(spec.getSoundSetId()), "shutdown sound");
    }

    private void hit() {
        release();
        var burst = controller.active().get(0);
        near(burst.point.x, 99f);
        near(burst.pulse(), -1f);
        near(controller.visibleLevel(1f), 1f);
        paused = true;
        step(1f, 0f);
        near(burst.age, 0f);
        paused = false;
        targetPos.set(200f, 100f);
        facing = 90f;
        step(0.384f, 0.5f);
        check(explosions == 0 && !burst.detonated, "early detonation");
        near(burst.point.x, 195f);
        near(burst.point.y, 109f);
        removed = true;
        targetPos.set(900f, 600f);
        step(0.0011f, 0.3f);
        check(burst.detonated && burst.pulse() >= 0f, "detonation and flash out of sync");
        near(controller.visibleLevel(0.3f), 0f);
        near(impact.x, 195f);
        near(impact.y, 109f);
        step(0.51f, 0.1f);
        step(0.5f, 0f);
        check(controller.active().isEmpty(), "lingering or repeated burst");
        near(controller.visibleLevel(0.1f), 0f);
        cooldown = 0f;
        step(0.016f, 1f);
        near(controller.visibleLevel(1f), 1f);
        validate();
    }

    private void miss(boolean lostRays) {
        step(0.016f, 1f);
        cooldown = 2f;
        if (lostRays) rays.clear();
        step(0.016f, lostRays ? 0f : 0.8f);
        step(1f, 0f);
        validate();
        near(impact.x, 10f);
        near(impact.y, 1740f);
    }

    private void interrupted() {
        for (int i = 0; i < 4; i++) {
            cooldown = 0f;
            step(0.016f, i == 0 ? 0.97f : 1f);
            disabled = i == 1;
            venting = i == 2;
            phased = i == 3;
            cooldown = 1f;
            step(0.016f, 0.8f);
            disabled = venting = phased = false;
            step(0.1f, 0.2f);
            step(1f, 0f);
            check(explosions == 0 && controller.active().isEmpty(), "interrupted shot " + i);
        }
    }

    public static void main(String[] args) {
        for (var pattern : Moci_GravityCollapse.Pattern.values()) {
            new GravityCollapseRegression(pattern, true).hit();
            new GravityCollapseRegression(pattern, false).miss(false);
            new GravityCollapseRegression(pattern, false).miss(true);
            new GravityCollapseRegression(pattern, true).interrupted();
            System.out.println(pattern + " passed: moving hit, full-range miss, dropped frame, 4 interruptions");
        }
    }
}
