package xi.arsenal;

import com.fs.starfarer.api.AnimationAPI;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import data.scripts.weapons.units.Moci_NZ666FunnelBay;
import org.lwjgl.util.vector.Vector2f;
import org.moci.mechlib.api.MechActionAPI;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;

/** Feed the actual input and combo clock. Record the velocity command consumed by the wing controller. */
public final class KshatriyaComboRegression {
    private static final int AIM = 3, CROSS = 4, RETREAT = 5;
    private static final float DT = .01f;
    private boolean ai, auto, interrupted, lostRight, paused, split, autoRight, contest, guns, uiDelay;
    private int scans, steering;
    private final List<ShipAPI> enemies = new ArrayList<>();
    private final List<ShipAPI> modules = new ArrayList<>();
    private final Vector2f origin = new Vector2f();
    private final Vector2f command = new Vector2f();
    private final List<WeaponAPI> weapons = new ArrayList<>();
    private final Map<String, Object> data = new HashMap<>();
    private final WeaponGroupAPI group = stub(WeaponGroupAPI.class, (m, a) -> switch (m) {
        case "getWeaponsCopy" -> weapons.subList(2, split ? 3 : 4);
        case "isAutofiring" -> auto;
        default -> null;
    });
    private final WeaponGroupAPI right = stub(WeaponGroupAPI.class, (m, a) -> switch (m) {
        case "getWeaponsCopy" -> weapons.subList(3, 4);
        case "isAutofiring" -> autoRight;
        default -> null;
    });
    private WeaponGroupAPI selected = group;
    private ShipAPI ship;
    private final KshatriyaSaberCombo combo;
    private final MechActionAPI actions;
    private final List<Integer> phases = new ArrayList<>();
    private int backward;

    private static <T> T stub(Class<T> type, BiFunction<String, Object[], Object> fn) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (obj, method, args) -> {
            if ("equals".equals(method.getName())) return obj == args[0];
            if ("hashCode".equals(method.getName())) return System.identityHashCode(obj);
            Object result = fn.apply(method.getName(), args);
            if (result != null) return result;
            if (method.getReturnType() == boolean.class) return false;
            if (method.getReturnType() == float.class) return 0f;
            if (method.getReturnType() == int.class) return 0;
            return null;
        }));
    }

    private KshatriyaComboRegression() {
        var normal = new MutableStat(1);
        var stats = stub(MutableShipStatsAPI.class, (m, a) -> normal);
        var flux = stub(FluxTrackerAPI.class, (m, a) -> m.equals("isOverloadedOrVenting") && interrupted);
        var hull = stub(ShipHullSpecAPI.class, (m, a) -> switch (m) {
            case "getHullId" -> "Moci_NZ_666";
            case "getWeaponSlotAPI" -> slot((String)a[0]);
            default -> null;
        });
        var autopilot = stub(ShipAIPlugin.class, (m, a) -> null);
        ship = stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String)a[0], a[1]);
            case "getLocation", "getVelocity" -> origin;
            case "getAllWeapons" -> weapons;
            case "getChildModulesCopy" -> modules;
            case "getSelectedGroupAPI" -> selected;
            case "getWeaponGroupFor" -> split && a[0] == weapons.get(3) ? right : group;
            case "getShipAI" -> ai ? autopilot : null;
            case "giveCommand" -> { steering++; yield null; }
            case "isAlive" -> true;
            case "getHullSpec" -> hull;
            case "getMutableStats" -> stats;
            case "getFluxTracker" -> flux;
            default -> null;
        });
        for (String name : List.of("ARM_L", "ARM_R", "SABER_L", "SABER_R")) {
            var mount = slot(name);
            Set<String> tags = name.startsWith("SABER_") ? Set.of("Mech_WP_COOP_NZ_SABER",
                    "Mech_WP_GROUP_ARM_" + name.charAt(name.length()-1)) : Set.of();
            var spec = stub(WeaponSpecAPI.class, (m, a) -> switch (m) {
                case "getMaxRange" -> 167f;
                case "getTags" -> tags;
                default -> null;
            });
            weapons.add(stub(WeaponAPI.class, (m, a) -> switch (m) {
                case "getShip" -> ship;
                case "getSpec" -> spec;
                case "getSlot" -> mount;
                case "isDisabled" -> name.equals("SABER_R") && lostRight;
                default -> null;
            }));
        }
        var ui = stub(CombatUIAPI.class, (m, a) -> m.equals("isAutopilotOn") && ai && !uiDelay);
        var engine = stub(CombatEngineAPI.class, (m, a) -> switch (m) {
            case "getCombatUI" -> ui;
            case "getPlayerShip" -> ship;
            case "isPaused" -> paused;
            case "isEntityInPlay", "isInFastTimeAdvance", "isAwareOf" -> true;
            case "getShips" -> { scans++; yield enemies; }
            default -> null;
        });
        Global.setCombatEngine(engine);
        combo = KshatriyaSaberCombo.attach(engine, ship);
        MechActions.install(ship);
        actions = MechActionAPI.get(ship);
        var chest = actions.register("CHEST", "BODY", "ARM_L", "ARM_R");
        var leftGun = actions.register("ARM_L_SOURCE", "ARM_L");
        var rightGun = actions.register("ARM_R_SOURCE", "ARM_R");
        actions.addDriver(new MechActionAPI.Driver() {
            public void collect(ShipAPI s, float amount) {
                if (contest) {
                    if (chest.isGranted()) chest.commit();
                    else chest.request(MechActionAPI.MANUAL);
                }
                if (guns) {
                    leftGun.request(MechActionAPI.NORMAL);
                    rightGun.request(MechActionAPI.NORMAL);
                }
            }
        });
    }

    private WeaponSlotAPI slot(String name) {
        return stub(WeaponSlotAPI.class, (m, a) -> switch (m) {
            case "getId" -> name;
            case "getLocation" -> origin;
            default -> null;
        });
    }

    private void press() {
        InputEventAPI event = stub(InputEventAPI.class, (m, a) ->
                m.equals("isControlDownEvent") && a[0].equals("SHIP_FIRE"));
        combo.processInputPreCoreControls(DT, List.of(event));
    }

    private void release() {
        InputEventAPI event = stub(InputEventAPI.class, (m, a) ->
                m.equals("isControlUpEvent") && a[0].equals("SHIP_FIRE"));
        combo.processInputPreCoreControls(DT, List.of(event));
    }

    private void enemy(float distance) {
        var at = new Vector2f(distance, 0f);
        enemies.add(stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getOwner" -> 1;
            case "getLocation" -> at;
            case "isAlive" -> true;
            case "getCollisionClass" -> CollisionClass.NONE;
            default -> null;
        }));
    }

    private void ticks(int count) {
        while (count-- > 0) {
            actions.advance(DT);
            combo.advance(DT, List.of());
            if (combo.active() && (phases.isEmpty() || phases.get(phases.size()-1) != combo.cutIndex()))
                phases.add(combo.cutIndex());
            if (combo.assistedVelocity(command) && command.x < 0f) {
                require(combo.cutIndex() == RETREAT);
                backward++;
            }
        }
    }

    private void require(boolean ok) {
        if (!ok) throw new AssertionError("cuts=" + phases + " active=" + combo.active()
                + " t=" + combo.poseTime() + " reverse=" + backward);
    }

    private static KshatriyaComboRegression opener() {
        var test = new KshatriyaComboRegression();
        test.press();
        test.ticks(135);
        test.require(test.phases.equals(List.of(AIM, CROSS)) && test.backward == 0);
        test.require(!test.combo.active() && !test.combo.assistedVelocity(test.command));
        return test;
    }

    private static void checkHands() {
        for (boolean left : new boolean[]{true, false}) {
            var t = new KshatriyaComboRegression();
            t.split = t.guns = true;
            t.selected = left ? t.group : t.right;
            t.ticks(1);
            t.require(t.combo.inspecting(left) && !t.combo.inspecting(!left) && !t.combo.active());
            t.require(t.actions.owner("BODY") == null);
            t.press();
            t.ticks(4);
            t.require(t.combo.active() && t.combo.usesHand(left) && !t.combo.usesHand(!left));
            t.require(t.actions.isGranted(t.weapons.get(left ? 2 : 3))
                    && !t.actions.isGranted(t.weapons.get(left ? 3 : 2)));
            t.require("NZ_SABER".equals(t.actions.owner("BODY")));
            t.require(t.actions.isGranted(left ? "ARM_R_SOURCE" : "ARM_L_SOURCE"));
            t.require(!t.actions.isGranted(left ? "ARM_L_SOURCE" : "ARM_R_SOURCE"));
            t.press();
            t.selected = null;
            t.ticks(48);
            t.require(t.combo.sweeping(left, t.combo.poseTime()) && !t.combo.sweeping(!left, t.combo.poseTime()));
            t.ticks(75);
            t.require(!t.combo.active() && t.phases.equals(List.of(7)));
            t.require(t.actions.isGranted("ARM_L_SOURCE") && t.actions.isGranted("ARM_R_SOURCE"));
        }
        var linked = new KshatriyaComboRegression();
        linked.split = linked.guns = linked.autoRight = true;
        linked.ticks(1);
        linked.require(linked.combo.inspecting(true) && linked.actions.isGranted("ARM_R_SOURCE"));
        linked.press();
        linked.ticks(8);
        linked.autoRight = false;
        linked.ticks(12);
        linked.require(linked.combo.usesHand(true) && linked.combo.usesHand(false));
        linked.require(!linked.actions.isGranted("ARM_L_SOURCE") && !linked.actions.isGranted("ARM_R_SOURCE"));
        linked.lostRight = true;
        linked.ticks(1);
        linked.require(!linked.combo.active() && linked.actions.owner("BODY") == null);
    }

    private static void checkPriority() {
        var consumed = new KshatriyaComboRegression();
        var event = stub(InputEventAPI.class, (m, a) -> {
            if ("isConsumed".equals(m)) return true;
            throw new AssertionError("Read already consumed input via " + m);
        });
        consumed.combo.processInputPreCoreControls(DT, List.of(event));
        consumed.ticks(1);
        consumed.require(!consumed.combo.active());
        for (boolean hold : new boolean[]{true, false}) {
            var t = new KshatriyaComboRegression();
            t.contest = true;
            t.ticks(1);
            t.press();
            t.ticks(3);
            t.require(!t.combo.active() && !t.combo.inspecting(true) && t.actions.isGranted("CHEST"));
            if (!hold) t.release();
            t.contest = false;
            t.ticks(1);
            t.require(t.combo.active() == hold);
            t.ticks(150);
            t.require(!t.combo.active() && t.backward == 0);
        }
        var t = new KshatriyaComboRegression();
        t.press();
        t.ticks(30);
        t.contest = true;
        t.press();
        t.release();
        t.ticks(50);
        t.require(t.combo.active() && !t.actions.isGranted("CHEST"));
        t.ticks(75);
        t.require(!t.combo.active() && t.actions.isGranted("CHEST") && t.backward == 0);
    }

    private static void checkAutopilot() {
        var t = new KshatriyaComboRegression();
        t.ai = true;
        t.uiDelay = true;
        t.ticks(25);
        t.require(!t.combo.active() && !t.combo.inspecting(true) && t.scans == 1 && t.steering == 0);
        t.uiDelay = false;
        t.enemy(500f);
        t.contest = true;
        t.ticks(30);
        t.require(!t.combo.active() && t.steering == 0);
        t.contest = false;
        t.ticks(1);
        t.require(!t.combo.active() && t.steering == 1 && t.actions.owner("BODY") == null);
        t.enemies.get(0).getLocation().x = 220f;
        t.ticks(1);
        t.require(t.combo.isAiAttacking() && !t.combo.isBackgroundAutofire() && t.combo.cutIndex() == AIM);
        var ai = new KshatriyaSaberAutofireAI(t.weapons.get(2));
        t.enemies.get(0).getLocation().x = 225f;
        t.ticks(1);
        t.require(ai.getTarget().x == 225f && ai.getTargetShip() == t.enemies.get(0));
    }

    private void attachPoweredWing() throws ReflectiveOperationException {
        var animation = stub(AnimationAPI.class, (m, a) -> m.equals("getFrame") ? 4 : null);
        var sprite = stub(SpriteAPI.class, (m, a) -> switch (m) {
            case "getWidth" -> 210f;
            case "getHeight" -> 252f;
            case "getCenterX" -> 105f;
            case "getCenterY" -> 126f;
            default -> null;
        });
        var cover = stub(WeaponAPI.class, (m, a) -> switch (m) {
            case "getSlot" -> slot("WING_LF_COVER");
            case "getShip" -> ship;
            case "getAnimation" -> animation;
            case "getSprite" -> sprite;
            case "getLocation" -> origin;
            default -> null;
        });
        var unit = stub(WeaponAPI.class, (m, a) -> m.equals("getSlot") ? slot("WING_UNIT") : null);
        modules.add(stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getParentStation" -> ship;
            case "getStationSlot" -> slot("WING_LF");
            case "getAllWeapons" -> List.of(unit);
            case "getFluxTracker" -> ship.getFluxTracker();
            case "getHitpoints" -> 100f;
            case "isAlive" -> true;
            default -> null;
        }));
        // Exercise the package-local bay lifecycle so the actual module determines wing power.
        var constructor = Moci_NZ666FunnelBay.class.getDeclaredConstructor(WeaponAPI.class, WeaponAPI.class);
        constructor.setAccessible(true);
        var bay = constructor.newInstance(cover, stub(WeaponAPI.class, (m, a) -> null));
        var update = Moci_NZ666FunnelBay.class.getDeclaredMethod("update", ShipAPI.class, float.class);
        update.setAccessible(true);
        update.invoke(bay, ship, DT);
        require(Moci_NZ666FunnelBay.powered(cover));
        combo.attachWing(new KshatriyaWingSaber(weapons.get(2), cover, true, true));
    }

    private static void checkManualSpinTracking() throws ReflectiveOperationException {
        var t = opener();
        t.attachPoweredWing();
        t.press();
        t.ticks(10);
        t.require(t.combo.cutIndex() == RETREAT);
        t.press();
        t.release();
        var at = new Vector2f(380f, 0f);
        var velocity = new Vector2f(0f, 32f);
        t.enemies.add(stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getOwner" -> 1;
            case "getLocation" -> at;
            case "getVelocity" -> velocity;
            case "getCollisionRadius" -> 32f;
            case "isAlive", "isTargetable" -> true;
            case "getCollisionClass" -> CollisionClass.SHIP;
            default -> null;
        }));
        for (int i = 0; i < 350 && t.combo.active(); i++) t.ticks(1);
        t.require(!t.combo.active() && t.phases.equals(List.of(AIM, CROSS, RETREAT, 0, 1)));
        // At the 188-unit surface standoff, match the target's lateral motion without radial thrust.
        at.x = 220f;
        t.ticks(1);
        t.require(t.combo.spinning() && !t.combo.isAiAttacking());
        t.require(t.combo.assistedVelocity(t.command) && Math.abs(t.command.x) < .01f
                && Math.abs(t.command.y - velocity.y) < .01f);
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        Global.setSettings(stub(SettingsAPI.class, (m, a) -> m.equals("getInt") ? 1 : null));
        var single = opener();
        single.ticks(100);
        single.press();
        single.ticks(1);
        single.require(single.combo.cutIndex() == AIM && single.backward == 0);

        for (int delay : new int[]{10, 80, 145}) {
            var test = new KshatriyaComboRegression();
            test.press();
            test.ticks(delay);
            test.require(test.backward == 0);
            test.press();
            test.ticks(440);
            test.require(test.phases.equals(List.of(AIM, CROSS, RETREAT, 0, 1)));
            test.require(test.backward >= 64 && test.backward <= 70 && !test.combo.active());
        }
        var pause = opener();
        pause.paused = true;
        pause.ticks(120);
        pause.paused = false;
        pause.press();
        pause.ticks(1);
        pause.require(pause.combo.cutIndex() == RETREAT);
        pause.ticks(14);
        pause.require(pause.backward > 0);
        pause.interrupted = true;
        pause.ticks(1);
        pause.require(!pause.combo.active() && !pause.combo.assistedVelocity(pause.command));

        for (int cause = 0; cause < 4; cause++) {
            var test = opener();
            test.lostRight = cause == 0;
            test.interrupted = cause == 1;
            test.ai = cause == 2;
            if (cause == 3) test.selected = null;
            test.ticks(1);
            test.lostRight = test.interrupted = test.ai = false;
            test.selected = test.group;
            test.press();
            test.ticks(1);
            test.require(test.combo.cutIndex() == AIM && test.backward == 0);
        }
        var background = new KshatriyaComboRegression();
        background.auto = true;
        background.selected = null;
        background.enemy(220f);
        background.ticks(1);
        background.require(background.combo.active() && background.combo.isBackgroundAutofire());
        background.require(background.combo.cutIndex() == 0 && !background.combo.assistedVelocity(background.command));
        background.auto = false;
        background.enemies.clear();
        new KshatriyaSaberAutofireAI(background.weapons.get(2)).forceOff();
        background.ticks(180);
        background.require(background.phases.equals(List.of(0, 1)) && background.backward == 0
                && background.steering == 0 && !background.combo.active());
        checkHands();
        checkPriority();
        checkAutopilot();
        checkManualSpinTracking();
        System.out.println("NZ-666: pursuit, grouped hands, grants, continuation, interruption, pause and AI steering passed.");
    }
}
