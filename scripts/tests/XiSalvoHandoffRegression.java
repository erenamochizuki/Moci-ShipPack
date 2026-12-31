package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.lwjgl.util.vector.Vector2f;
import org.moci.mechlib.api.MechActionAPI;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;

/** A new short scan must not inherit the previous salvo's grant while the arms are closing. */
public final class XiSalvoHandoffRegression {
    private static final float DT = .025f, CHARGE = .5f;
    private final Vector2f origin = new Vector2f(), aim = new Vector2f(160f, 0f);
    private final List<WeaponAPI> weapons = new ArrayList<>();
    private final Map<String, Object> data = new HashMap<>();
    private final boolean[] trigger = new boolean[2], inhibited = new boolean[2];
    private final int[] ammo = {6, 6};
    private final float[] cooldown = new float[2], charge = new float[2];
    private final ShipAPI ship;
    private ShipAPI enemy;
    private final CombatEngineAPI engine;
    private final MechActionAPI actions;
    private final PsychoSalvoCoordinator salvo;
    private final XiPsycommuScan scanner;
    private float elapsed;

    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (obj, m, args) -> {
            if (m.getName().equals("equals")) return obj == args[0];
            if (m.getName().equals("hashCode")) return System.identityHashCode(obj);
            Object value = answer.apply(m.getName(), args);
            if (value == null && m.getReturnType() == boolean.class) return false;
            if (value == null && m.getReturnType() == float.class) return 0f;
            if (value == null && m.getReturnType() == int.class) return 0;
            return value;
        }));
    }

    private WeaponAPI launcher(int i, String id) {
        var clock = new PsychoWeaponClock();
        var slot = stub(WeaponSlotAPI.class, (m, a) -> m.equals("getId") ? id : null);
        var spec = stub(WeaponSpecAPI.class, (m, a) -> switch (m) {
            case "getTags" -> Set.of("Mech_WP_COOP_XI_MISSILE", "Mech_WP_GROUP_ARM_L",
                    "Mech_WP_GROUP_ARM_R", "Mech_WP_GROUP_BODY");
            case "getChargeTime" -> CHARGE;
            default -> null;
        });
        return stub(WeaponAPI.class, (m, a) -> switch (m) {
            case "getId" -> "Moci_RX_105_psycho_missile_6";
            case "getSpec" -> spec;
            case "getSlot" -> slot;
            case "getShip" -> ship;
            case "getEffectPlugin" -> clock;
            case "getAmmo" -> ammo[i];
            case "getMaxAmmo" -> 6;
            case "getCooldownRemaining" -> cooldown[i];
            case "getChargeLevel" -> charge[i] / CHARGE;
            case "setForceFireOneFrame" -> trigger[i] = (boolean)a[0];
            case "setForceNoFireOneFrame" -> inhibited[i] = (boolean)a[0];
            case "isForceNoFireOneFrame" -> inhibited[i];
            default -> null;
        });
    }

    private XiSalvoHandoffRegression() {
        Global.setSettings(stub(SettingsAPI.class, (m, a) -> null));
        var hull = stub(ShipHullSpecAPI.class, (m, a) -> m.equals("getHullId") ? "Moci_RX_105" : null);
        var group = stub(WeaponGroupAPI.class, (m, a) -> m.equals("getWeaponsCopy") ? weapons : null);
        var flux = stub(FluxTrackerAPI.class, (m, a) -> null);
        var rate = new MutableStat(1);
        var stats = stub(MutableShipStatsAPI.class, (m, a) -> rate);
        ship = stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getId" -> "xi";
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String)a[0], a[1]);
            case "removeCustomData" -> data.remove(a[0]);
            case "getHullSpec" -> hull;
            case "getMutableStats" -> stats;
            case "getFluxTracker" -> flux;
            case "getSelectedGroupAPI", "getWeaponGroupFor" -> group;
            case "getWeaponGroupsCopy" -> List.of(group);
            case "getAllWeapons" -> weapons;
            case "getLocation" -> origin;
            case "getMouseTarget" -> aim;
            case "isAlive" -> true;
            default -> null;
        });
        weapons.add(launcher(0, "WS0001"));
        weapons.add(launcher(1, "WS0004"));
        var ui = stub(CombatUIAPI.class, (m, a) -> null);
        var telemetry = new HashMap<String, Object>();
        engine = stub(CombatEngineAPI.class, (m, a) -> switch (m) {
            case "getPlayerShip" -> ship;
            case "getCombatUI" -> ui;
            case "getShips" -> List.of(ship, enemy);
            case "isEntityInPlay" -> a[0] == ship || a[0] == enemy;
            case "getCustomData" -> telemetry;
            case "getTotalElapsedTime" -> elapsed;
            default -> null;
        });
        Global.setCombatEngine(engine);
        MechActions.install(ship);
        actions = MechActionAPI.get(ship);
        salvo = PsychoSalvoCoordinator.get(engine, ship);
        scanner = (XiPsycommuScan)data.get(XiPsycommuScan.KEY);
    }

    private ShipAPI contact(boolean fighter) {
        return stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getLocation" -> aim;
            case "getCollisionRadius" -> 10f;
            case "getOwner" -> 1;
            case "isAlive", "isTargetable" -> true;
            case "isFighter" -> fighter;
            case "getCollisionClass" -> fighter ? CollisionClass.FIGHTER : CollisionClass.SHIP;
            default -> null;
        });
    }

    private void tap() {
        var down = stub(InputEventAPI.class, (m, a) -> m.equals("isLMBDownEvent"));
        var up = stub(InputEventAPI.class, (m, a) -> m.equals("isLMBUpEvent"));
        scanner.processInputPreCoreControls(DT, List.of(down, up));
    }

    private void tick() {
        elapsed += DT;
        Arrays.fill(trigger, false);
        Arrays.fill(inhibited, false);
        scanner.advance(DT, List.of());
        actions.advance(DT);
        for (int i = 0; i < weapons.size(); i++) {
            WeaponAPI w = weapons.get(i);
            cooldown[i] = Math.max(0f, cooldown[i] - DT);
            if (!trigger[i] || inhibited[i]) continue;
            require(cooldown[i] == 0f && ammo[i] > 0, "triggered unavailable " + w.getSlot().getId());
            // Simulate the engine charge and feed its first-shot callback to the real weapon clock.
            salvo.beforeNativeCharge(w, DT);
            charge[i] += DT;
            if (charge[i] >= CHARGE) {
                ammo[i]--;
                cooldown[i] = 6f;
                charge[i] = 0f;
                ((PsychoWeaponClock)w.getEffectPlugin()).startSalvo(engine, w);
            }
        }
    }

    private void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message + " time=" + elapsed + " " + PsychoSalvoCoordinator.status(ship));
    }

    private void check() {
        enemy = contact(true);
        tap();
        for (int i = 0; i < 80 && ammo[0] == 6; i++) tick();
        require(ammo[0] == 5 && ammo[1] == 6 && salvo.roundNumber() == 1 && scanner.assign() == enemy,
                "single fighter must use one cell");
        require(!PsychoSalvoCoordinator.isActive(ship) && FullSalvoPose.ownsArms(ship)
                        && cooldown[0] > 0f && cooldown[1] == 0f,
                "second launcher should be ready during recovery");
        enemy = contact(false);
        tap();
        for (int i = 0; i < 16; i++) {
            tick();
            require(salvo.roundNumber() == 1 && !trigger[0] && !trigger[1], "tap escaped recovery");
        }
        require(!FullSalvoPose.ownsArms(ship) && !salvo.pending(), "recovery must finish without a queued tap");
        tap();
        for (int i = 0; i < 30 && ammo[1] == 6; i++) tick();
        require(salvo.roundNumber() == 2 && ammo[0] == 5 && ammo[1] == 5
                && salvo.volleySize(weapons.get(0)) == 0 && salvo.volleySize(weapons.get(1)) == 6,
                "fresh tap must plan against the ready launcher");
    }

    public static void main(String[] args) {
        new XiSalvoHandoffRegression().check();
        System.out.println("Xi missile recovery, discarded tap and fresh launcher selection passed.");
    }
}
