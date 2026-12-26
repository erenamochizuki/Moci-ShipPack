package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.lwjgl.util.vector.Vector2f;

/** Offline controller and real weapon callback checks. The rig and actual hits are checked in combat. */
public final class XiRifleRegression {
    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (obj, m, args) -> {
            if (m.getName().equals("equals")) return obj == args[0];
            if (m.getName().equals("hashCode")) return System.identityHashCode(obj);
            Object value = answer.apply(m.getName(), args);
            if (value == null && m.getReturnType() == boolean.class) return false;
            if (value == null && m.getReturnType() == float.class) return 0f;
            return value;
        }));
    }

    private final Map<String,Object> data = new HashMap<>();
    private final Vector2f position = new Vector2f(700, 0);
    private final List<BeamAPI> rays = new ArrayList<>();
    private final List<ShipAPI> ships = new ArrayList<>();
    private final List<WeaponAPI> members = new ArrayList<>();
    private final int[] ammo = {36, 36};
    private final boolean[] triggers = new boolean[2];
    private boolean phased, venting;
    private final boolean penelope;
    private float fluxLevel;
    private BeamRifleAutofireAI ai;
    private ShipAPI ship;
    private WeaponAPI pulse, beam;

    private XiRifleRegression(boolean penelope) {
        this.penelope = penelope;
    }

    private WeaponAPI weapon(int i) {
        var slot = stub(WeaponSlotAPI.class, (m, a) -> i == 0 ? "ARM_R_SOURCE" : BeamRifleModes.CHARGE_SLOT);
        var sprite = stub(SpriteAPI.class, (m, a) -> switch (m) {
            case "getWidth" -> 102f;
            case "getHeight" -> 360f;
            default -> null;
        });
        var tracker = stub(AmmoTrackerAPI.class, (m, a) -> switch (m) {
            case "deductOneAmmo" -> ammo[i] > 0 && --ammo[i] >= 0;
            case "addOneAmmo" -> ++ammo[i];
            default -> null;
        });
        var spec = stub(WeaponSpecAPI.class, (m, a) -> m.endsWith("FireOffsets") ? List.of() : null);
        BeamRifleMount mount = new BeamRifleMount();
        return stub(WeaponAPI.class, (m, a) -> switch (m) {
            case "getId" -> penelope
                    ? (i == 0 ? BeamRiflePalette.PENELOPE_WEAPON : BeamRifleModes.PENELOPE_CHARGE)
                    : (i == 0 ? BeamRiflePalette.XI_WEAPON : BeamRifleModes.XI_CHARGE);
            case "getSlot" -> slot;
            case "getShip" -> ship;
            case "isBeam" -> i == 1;
            case "getAmmo" -> ammo[i];
            case "setAmmo" -> ammo[i] = (int)a[0];
            case "getMaxAmmo" -> 36;
            case "getAmmoTracker" -> tracker;
            case "getLocation", "getFirePoint" -> new Vector2f();
            case "getSpec" -> spec;
            case "getBeams" -> rays;
            case "getRange" -> penelope ? (i == 0 ? 1500f : 3000f) : (i == 0 ? 875f : 1200f);
            case "getBarrelSpriteAPI", "getSprite" -> sprite;
            case "getEffectPlugin" -> mount;
            case "setForceFireOneFrame" -> triggers[i] = (boolean)a[0];
            default -> null;
        });
    }

    private void setup() {
        var grid = stub(CollisionGridAPI.class, (m, a) -> ships.iterator());
        Global.setCombatEngine(stub(CombatEngineAPI.class, (m, a) -> switch (m) {
            case "getShipGrid" -> grid;
            case "getCustomData" -> Map.of();
            case "isEntityInPlay" -> true;
            default -> null;
        }));
        var enemy = stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getLocation" -> position;
            case "getOwner" -> 1;
            case "isAlive", "isTargetable" -> true;
            case "isPhased" -> phased;
            case "getCollisionClass" -> CollisionClass.SHIP;
            case "getCollisionRadius" -> 50f;
            case "getHitpoints" -> 1f;
            case "getMaxHitpoints" -> 10000f;
            default -> null;
        });
        ships.add(enemy);
        var shipAI = stub(ShipAIPlugin.class, (m, a) -> null);
        var flux = stub(FluxTrackerAPI.class, (m, a) -> venting);
        var hull = stub(ShipHullSpecAPI.class, (m, a) -> switch (m) {
            case "getHullId" -> penelope ? "Moci_RX_104FF" : "Moci_RX_105";
            case "getBuiltInWeapons" -> new HashMap<>(Map.of("LEGS", "Moci_RX_105_legs"));
            default -> null;
        });
        var group = stub(WeaponGroupAPI.class, (m, a) -> switch (m) {
            case "getAutofirePlugin" -> ai;
            case "getWeaponsCopy" -> new ArrayList<>(members);
            case "removeWeapon" -> members.remove((int)a[0]);
            case "isAutofiring" -> true;
            default -> null;
        });
        ship = stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getOwner" -> 0;
            case "getHullSpec" -> hull;
            case "getShipAI" -> shipAI;
            case "getFluxTracker" -> flux;
            case "getFluxLevel" -> fluxLevel;
            case "getShipTarget" -> enemy;
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String)a[0], a[1]);
            case "removeCustomData" -> data.remove(a[0]);
            case "getVelocity" -> new Vector2f(410, 0);
            case "getAllWeapons" -> List.of(pulse, beam);
            case "getWeaponGroupFor" -> members.contains(a[0]) ? group : null;
            case "isAlive" -> true;
            default -> null;
        });
        pulse = weapon(0);
        beam = weapon(1);
        members.addAll(List.of(pulse, beam)); // Simulate the engine assigning the hidden built-in.
        ai = new BeamRifleAutofireAI(pulse);
        ((BeamRifleMount)pulse.getEffectPlugin()).init(pulse);
        data.put(RifleFiringPose.KEY + ".releaseRig", true); // No sprite skeleton in the offline test.
    }

    private void tick(BeamRifleModes modes, boolean point, boolean light) {
        Arrays.fill(triggers, false);
        modes.advance(.1f);
        ai.forceOff(); // Selected linked groups skip the normal autofire callback.
        BeamRifleModes.beforeWeapon(pulse);
        BeamRifleModes.beforeWeapon(beam);
        if (triggers[0] != point || triggers[1] != light || BeamRifleModes.executionStrikeActive(beam))
            throw new AssertionError("Unexpected trigger " + Arrays.toString(triggers) + " " + modes.status());
    }

    private void run() {
        setup();
        try (var modes = new BeamRifleModes(ship)) {
            if (!members.equals(List.of(pulse))) throw new AssertionError("Hidden beam in group");
            tick(modes, true, false);
            // A request is not a shot. Start the delay only on the actual projectile callback.
            tick(modes, true, false);
            BeamRifleModes.nativePulseFired(pulse);
            for (int i = 0; i < 5; i++) tick(modes, false, false);
            tick(modes, true, false);
            BeamRifleModes.nativePulseFired(pulse);
            for (int i = 0; i < 5; i++) tick(modes, false, false);
            tick(modes, true, false);
            fluxLevel = .9f;
            tick(modes, false, false);
            fluxLevel = 0f;
            tick(modes, true, false);
            position.x = 3500;
            for (int i = 0; i < 40; i++) tick(modes, false, false);
            if (ammo[0] != 36 || BeamRifleModes.heldRatio(beam) != 1f) throw new AssertionError("Precharge");
            position.x = penelope ? 2300 : 1100;
            tick(modes, false, false);
            phased = true;
            tick(modes, false, false);
            if (ammo[0] != 36 || BeamRifleModes.heldRatio(beam) != 1f) throw new AssertionError("Flickering target");
            phased = false;
            tick(modes, false, false);
            tick(modes, false, true);
            if (ammo[0] != 35 || BeamRifleModes.firingScale(beam) != 2.5f) throw new AssertionError("Opening cost");
            rays.add(stub(BeamAPI.class, (m, a) -> 1f));
            BeamRifleModes.afterWeapon(beam);
            position.x = 700;
            for (int i = 0; i < 14; i++) tick(modes, false, true);
            tick(modes, false, false);
            rays.clear();
            for (int i = 0; i < 40; i++) tick(modes, true, false);
            if (ammo[0] != 35 || ammo[1] != 35) throw new AssertionError("Double charge");
            venting = true;
            tick(modes, false, false);
            venting = false;
            phased = true;
            for (int i = 0; i < 10; i++) tick(modes, false, false);
            phased = false;
            tick(modes, false, false);
            tick(modes, false, true);
            venting = true;
            tick(modes, false, false);
            if (ammo[0] != 35) throw new AssertionError("Missing refund before first light");
        } finally {
            Global.setCombatEngine(null);
        }
        System.out.println((penelope ? "Penelope" : "Xi") + " rifle: runtime groups, cadence, flux, precharge, native light, ammo and cancellation passed.");
    }

    public static void main(String[] args) {
        new XiRifleRegression(false).run();
        new XiRifleRegression(true).run();
    }
}
