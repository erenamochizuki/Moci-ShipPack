package xi.arsenal;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SoundPlayerAPI;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import org.moci.mechlib.api.MechActionAPI;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.lwjgl.util.vector.Vector2f;
import xi.arsenal.XiSaberMotion.Move;

/** Damage goes through the production sampler. Stub only the engine geometry, stats and receipt. */
public final class XiSaberRegression {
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
    static final Vector2f ZERO = new Vector2f();
    static final MutableStat NORMAL = new MutableStat(1f);
    static final MutableShipStatsAPI STATS = stub(MutableShipStatsAPI.class,(m,a)->NORMAL);
    static ShipAPI ship(float x, int owner, float radius, float shieldRadius) {
        Vector2f location = new Vector2f(x,0f);
        ShieldAPI shield = shieldRadius<=0 ? null : stub(ShieldAPI.class, (m,a)->switch(m){
            case "getLocation" -> location;
            case "isWithinArc","isOn" -> true;
            case "getRadius" -> shieldRadius;
            default -> null;
        });
        return stub(ShipAPI.class, (m,a)->switch(m) {
            case "getOwner" -> owner;
            case "getLocation" -> location;
            case "getCollisionRadius" -> radius;
            case "getCollisionClass" -> CollisionClass.SHIP;
            case "isAlive" -> true;
            case "getShield" -> shield;
            case "getVelocity" -> ZERO;
            case "getMutableStats" -> STATS;
            default -> null;
        });
    }
    private static void checkGroups() {
        boolean[] auto = new boolean[2];
        String[] disabled = {"", ""};
        WeaponGroupAPI left = stub(WeaponGroupAPI.class, (m, a) -> m.equals("isAutofiring") ? auto[0] : WeaponGroupType.LINKED);
        WeaponGroupAPI right = stub(WeaponGroupAPI.class, (m, a) -> m.equals("isAutofiring") ? auto[1] : WeaponGroupType.LINKED);
        WeaponGroupAPI rifle = stub(WeaponGroupAPI.class, (m, a) -> null);
        WeaponAPI l = stub(WeaponAPI.class, (m, a) -> m.equals(disabled[0]));
        WeaponAPI r = stub(WeaponAPI.class, (m, a) -> m.equals(disabled[1]));
        WeaponGroupAPI alternating = stub(WeaponGroupAPI.class,(m,a)->switch(m) {
            case "getType" -> WeaponGroupType.ALTERNATING;
            case "getActiveWeapon" -> r;
            default -> null;
        });
        assert !XiSaber.active(alternating,l) && XiSaber.active(alternating,r);
        assert XiSaber.active(left,l) && !XiSaber.active(null,l);
        Map<WeaponAPI, WeaponGroupAPI> groups = new IdentityHashMap<>();
        groups.put(l, left);
        groups.put(r, left);
        WeaponGroupAPI[] selected = {left};
        ShipAPI ship = stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getWeaponGroupFor" -> groups.get(a[0]);
            case "getSelectedGroupAPI" -> selected[0];
            default -> null;
        });

        // Xi only has one selectable sword. A missing right mount must remain inactive
        // even if another weapon group is enabled or the left weapon is disabled.
        assert SaberHands.selected(ship, l, null, true) == SaberHands.LEFT;
        assert SaberHands.selected(ship, l, null, false) == SaberHands.LEFT;
        selected[0] = rifle;
        auto[0] = true;
        assert SaberHands.selected(ship, l, null, true) == SaberHands.NONE;
        selected[0] = left;
        auto[0] = false;
        for (String failure : List.of("isDisabled", "isPermanentlyDisabled", "isForceDisabled")) {
            disabled[0] = failure;
            assert SaberHands.selected(ship, l, null, true) == SaberHands.NONE : failure;
            assert SaberHands.selected(ship, l, null, false) == SaberHands.NONE : failure;
        }
        disabled[0] = "";

        // Preserve the shared selector's two-mount behaviour for other machines.
        assert SaberHands.selected(ship, l, r, true) == SaberHands.DUAL;
        groups.put(r, right);
        assert SaberHands.selected(ship, l, r, true) == SaberHands.LEFT;
        auto[1] = true;
        assert SaberHands.selected(ship, l, r, true) == SaberHands.DUAL;
        auto[1] = false;
        assert SaberHands.selected(ship, l, r, true) == SaberHands.LEFT;
        selected[0] = right;
        assert SaberHands.selected(ship, l, r, true) == SaberHands.RIGHT;
        auto[0] = true;
        assert SaberHands.selected(ship, l, r, true) == SaberHands.DUAL;
        auto[0] = false;
        assert SaberHands.selected(ship, l, r, true) == SaberHands.RIGHT;

        selected[0] = rifle;
        auto[1] = true;
        assert SaberHands.selected(ship, l, r, false) == SaberHands.RIGHT;
        auto[0] = true;
        assert SaberHands.selected(ship, l, r, false) == SaberHands.DUAL;
        assert SaberHands.selected(ship, l, r, true) == SaberHands.NONE;
        selected[0] = left;
        for (String failure : List.of("isDisabled", "isPermanentlyDisabled", "isForceDisabled")) {
            disabled[1] = failure;
            assert SaberHands.selected(ship, l, r, true) == SaberHands.LEFT : failure;
            disabled[1] = "";
            assert SaberHands.selected(ship, l, r, true) == SaberHands.DUAL : failure;
        }
        groups.put(r, left);
        disabled[0] = "isPermanentlyDisabled";
        assert SaberHands.selected(ship, l, r, true) == SaberHands.RIGHT;
        disabled[1] = "isDisabled";
        assert SaberHands.selected(ship, l, r, true) == SaberHands.NONE;
        assert SaberHands.selected(ship, l, r, false) == SaberHands.NONE;
    }

    /** Exercise the real rig and arbiter through draw, strike, a group change, and full return. */
    private static void checkLeftArm() {
        var data = new HashMap<String,Object>();
        var guns = new ArrayList<WeaponAPI>();
        var enemy = ship(130,1,20,0);
        var hull = stub(ShipHullSpecAPI.class,
                (m,a) -> m.equals("getHullId") ? "Moci_RX_105" : null);
        boolean[] auto = {false};
        var group = stub(WeaponGroupAPI.class,(m,a)->switch(m) {
            case "isAutofiring" -> auto[0];
            case "getType" -> WeaponGroupType.LINKED;
            default -> null;
        });
        WeaponGroupAPI[] selected = {group};
        var flux = stub(FluxTrackerAPI.class,(m,a)->null);
        var actor = stub(ShipAPI.class, (m,a)->switch(m) {
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String)a[0],a[1]);
            case "removeCustomData" -> data.remove(a[0]);
            case "isAlive" -> true;
            case "getOwner" -> 0;
            case "getMutableStats" -> STATS;
            case "getFluxTracker" -> flux;
            case "getShipTarget" -> enemy;
            case "getHullSpec" -> hull;
            case "getWeaponGroupFor" -> group;
            case "getSelectedGroupAPI" -> selected[0];
            case "getChildModulesCopy" -> List.of();
            case "getAllWeapons" -> guns;
            case "getLocation","getVelocity" -> ZERO;
            default -> null;
        });
        DamageAPI damage = stub(DamageAPI.class,(m,a)->m.equals("getDamage") ? 1234f : null);
        for (String id : List.of("SABER_L","ARM_L","SHIELD_L_COVER","ARM_R_SOURCE","ARM_R","SHOULDER_R","BODY")) {
            boolean right = id.contains("_R");
            Vector2f point = new Vector2f(-4,right ? -51 : 54);
            var slot = stub(WeaponSlotAPI.class,(m,a)->switch(m){
                case "getId" -> id;
                case "getLocation" -> point;
                default -> null;
            });
            var sprite = stub(SpriteAPI.class,(m,a)->switch(m) {
                case "getColor" -> java.awt.Color.WHITE;
                case "getAlphaMult" -> 1f;
                default -> null;
            });
            guns.add(stub(WeaponAPI.class,(m,a)->{
                if (right && (m.startsWith("set") || m.equals("getBarrelSpriteAPI")))
                    throw new AssertionError("Saber took control of "+id+" through "+m);
                return switch(m) {
                    case "getSlot" -> slot;
                    case "getShip" -> actor;
                    case "getSprite" -> sprite;
                    case "getLocation" -> point;
                    case "getCurrAngle" -> right ? 27f : 0f;
                    case "getDamage" -> damage;
                    case "getType" -> WeaponAPI.WeaponType.ENERGY;
                    case "getDamageType" -> DamageType.ENERGY;
                    case "isBeam" -> true;
                    default -> null;
                };
            }));
        }
        int[] hits = {0};
        var entity = stub(CombatEntityAPI.class,(m,a)->m.equals("getLocation") ? new Vector2f() : null);
        var grid = stub(CollisionGridAPI.class,(m,a)->List.of(enemy).iterator());
        var viewport = stub(ViewportAPI.class,(m,a)->null);
        var engine = stub(CombatEngineAPI.class,(m,a)->switch(m) {
            case "addLayeredRenderingPlugin" -> entity;
            case "getViewport" -> viewport;
            case "getShipGrid" -> grid;
            case "getShips" -> List.of(enemy);
            case "getPlayerShip" -> actor;
            case "isEntityInPlay","isInFastTimeAdvance","isAwareOf" -> true;
            case "applyDamage" -> {
                assert a[0]==guns.get(0) && a[1]==enemy;
                hits[0]++;
                yield null;
            }
            default -> null;
        });
        var previous = Global.getCombatEngine();
        Global.setCombatEngine(engine);
        var saber = new XiSaber();
        try {
            MechActions.install(actor);
            var api = MechActionAPI.get(actor);
            var gun = api.register("test_single_hand","ARM_R");
            api.addDriver((s,dt)->gun.request(MechActionAPI.NORMAL));
            saber.advance(.05f,engine,guns.get(0));
            for (int i=0;i<8;i++) api.advance(.05f);
            assert "READY".equals(saber.status().get("stage"));
            assert (float)saber.status().get("rightAngle")==27f && gun.isGranted();
            selected[0]=null;
            for (int i=0;i<10;i++) api.advance(.05f);
            assert "RIFLE".equals(saber.status().get("stage")) && hits[0]==0;
            auto[0]=true;
            for (int i=0;i<8;i++) api.advance(.05f);
            assert "SLASH".equals(saber.status().get("stage"));
            auto[0]=false;
            for (int i=0;i<22;i++) {
                api.advance(.05f);
                assert gun.isGranted();
            }
            assert "RIFLE".equals(saber.status().get("stage")) && hits[0]==1;
        } finally {
            saber.close();
            Global.setCombatEngine(previous);
        }
    }

    private static void checkAudio() {
        Vector2f location = new Vector2f(4, 54);
        Vector2f velocity = new Vector2f(-20, 33);
        ShipAPI owner = stub(ShipAPI.class, (m, a) -> m.equals("getVelocity") ? velocity : null);
        WeaponAPI sword = stub(WeaponAPI.class, (m, a) -> switch (m) {
            case "getShip" -> owner;
            case "getLocation" -> location;
            default -> null;
        });
        SoundPlayerAPI previous = Global.getSoundPlayer();
        List<Float> levels = new ArrayList<>();
        Global.setSoundPlayer(stub(SoundPlayerAPI.class, (m, a) -> {
            assert "playLoop".equals(m) && "moci_wpn_beam_sabre".equals(a[0]);
            assert a[1] == sword && (float) a[2] == 1f;
            assert location.equals(a[4]) && velocity.equals(a[5]);
            levels.add((float) a[3]);
            return null;
        }));
        try {
            SaberAudio.playLoop(null, 1f);
            SaberAudio.playLoop(sword, 0f);
            assert levels.isEmpty();
            SaberAudio.playLoop(sword, .5f);
            SaberAudio.playLoop(sword, 1f);
            assert levels.equals(List.of(.5f, 1f)) : levels;
            for (Move move : List.of(Move.OUTWARD, Move.RETURN_CUT, Move.THRUST)) {
                float start = move.single.start(), end = move.single.end();
                assert SaberAudio.singleLevel(0f, start, end, move.duration) == 0f;
                assert SaberAudio.singleLevel(start, start, end, move.duration) == 1f;
                assert SaberAudio.singleLevel(end, start, end, move.duration) == 1f;
                float attack = SaberAudio.singleLevel(start - .0475f, start, end, move.duration);
                float decay = SaberAudio.singleLevel(end + (move.duration - end) * .325f, start, end, move.duration);
                assert Math.abs(attack - .5f) < .001f && Math.abs(decay - .5f) < .001f;
                assert SaberAudio.singleLevel(move.duration, start, end, move.duration) == 0f;
            }
        } finally {
            Global.setSoundPlayer(previous);
        }
    }

    private static void checkJoints() {
        float idle = Move.IDLE.visibleExtension(0f, Move.IDLE.ignition(0f));
        assert Math.abs(idle * XiSaberSweep.FRONT - 9f) < .001f;
        for (Move strike : List.of(Move.OUTWARD, Move.RETURN_CUT, Move.THRUST)) {
            assert strike.visibleExtension(0, strike.ignition(0)) == idle;
            for (int i = 0; i <= 50; i++) {
                float t = XiSaberMotion.lerp(strike.single.start(), strike.single.end(), i * .02f);
                assert Math.abs(strike.visibleExtension(t, strike.ignition(t)) - strike.projection(t)) < .001f;
            }
            assert strike.visibleExtension(strike.duration, strike.ignition(strike.duration)) == idle;
        }
        assert Move.IDLE.next() == Move.OUTWARD;
        assert Move.OUTWARD.next() == Move.RETURN_CUT;
        assert Move.RETURN_CUT.next() == Move.THRUST;
        assert Move.THRUST.next() == Move.OUTWARD;
        assert Move.DUAL.single == null && Move.IDLE.single == null;
        for (boolean port : new boolean[]{true, false}) {
            var slot = new Vector2f(-4, port ? 54 : -51);
            var initial = XiSaberMotion.draw(port, 0f, 0f);
            var grip = XiSaberMotion.pose(port, slot, initial, 0f, 0f, 0f, 0f).grip();
            assert Math.abs(grip.x - (port ? 36f : 43f)) < .001f;
            assert Math.abs(grip.y - (port ? 46f : -43f)) < .001f;
            assert XiSaberMotion.extension(port, 0f) == 0;
            assert XiSaberMotion.extension(port, 1f) == 1;
            var rest = XiSaberMotion.draw(port, 30f, 1f);
            for (Move move : List.of(Move.DUAL, Move.OUTWARD, Move.RETURN_CUT, Move.THRUST)) {
                if (move.single != null) {
                    float start = move.single.start(), end = move.single.end();
                    assert start > 0 && start < end && end < move.duration;
                    var a = XiSaberMotion.attack(port, move, start, 0);
                    var b = XiSaberMotion.attack(port, move, end, 0);
                    float side = port ? 1f : -1f;
                    // Lock the active sweep itself, excluding wind-up and recovery.
                    if (move == Move.OUTWARD) {
                        assert side * a.blade() < 0 && side * b.blade() > 0;
                        assert Math.abs(side * (b.blade() - a.blade()) - 163f) < .001f;
                    }
                    if (move == Move.RETURN_CUT) {
                        assert side * a.blade() > 0 && side * b.blade() < 0;
                        assert Math.abs(side * (a.blade() - b.blade()) - 160f) < .001f;
                    }
                    if (move == Move.THRUST) {
                        assert side * b.blade() < 0;
                        assert Math.abs(move.projection(start) - .62f) < .001f;
                        assert move.projection(end) == 1f;
                    }
                    // When the right hand cuts, the other hand holds the shield forward.
                    // When the left hand cuts, the other hand lowers the rifle out of its way.
                    var guard = XiSaberMotion.reserve(!port, 0, 1, move, (start + end) * .5f);
                    assert guard.arm() == guard.blade();
                    assert (port ? guard.arm() < -14f : Math.abs(guard.arm()) < 5f);
                    assert XiSaberMotion.reserve(!port, 0, 1, move, move.duration)
                            .equals(XiSaberMotion.reserve(!port, 0, 1, Move.IDLE, 0));
                }
                for (int aim : new int[]{-18, 0, 18}) {
                    assert rest.equals(XiSaberMotion.attack(port, move, 0f, aim));
                    assert rest.equals(XiSaberMotion.attack(port, move, move.duration, aim));
                    for (int i = 0; i <= 200; i++) {
                        float t = move.duration * (i * .005f);
                        var joint = XiSaberMotion.attack(port, move, t, aim);
                        assert Math.abs(joint.blade() - joint.arm()) < 72f : move + " " + t;
                        if (move.single != null) {
                            var mirror = XiSaberMotion.attack(!port, move, t, -aim);
                            assert Math.abs(joint.blade() + mirror.blade()) < .001f;
                            assert Math.abs(joint.arm() + mirror.arm()) < .001f;
                            assert Math.abs(joint.forward() - mirror.forward()) < .001f;
                        }
                        var world = XiSaberMotion.pose(port, slot, joint, 1f, 0f, 0f, 0f);
                        var moved = XiSaberMotion.pose(port, slot, joint, 1f, -87f, 100f, 90f);
                        assert Math.abs(world.grip().x - (moved.grip().y - 100)) < .001f;
                        assert Math.abs(world.grip().y + (moved.grip().x + 87)) < .001f;
                    }
                }
            }
        }
        assert XiSaberMotion.extension(false, XiSaberMotion.GUN_AWAY) == 0;
        checkThrustTravel();
    }

    private static void checkThrustTravel() {
        var slot = new Vector2f(-4, 54);
        Move move = Move.THRUST;
        float start = move.single.start(), end = move.single.end();
        var rest = XiSaberMotion.draw(true, 0, 1);
        float ready = XiSaberMotion.pose(true, slot, rest, 1f, 0f, 0f, 0f).grip().x;
        float drawn = ready, extended = ready;
        for (int i = 0; i <= 240; i++) {
            float t = i <= 120 ? start * (i / 120f) : start + (end - start) * ((i - 120) / 120f);
            var joint = XiSaberMotion.attack(true, move, t, 0);
            var blade = XiSaberMotion.pose(true, slot, joint, 1f, 0f, 0f, 0f);
            if (i <= 120) drawn = Math.min(drawn, blade.grip().x);
            else extended = Math.max(extended, blade.grip().x);
        }
        assert XiSaberMotion.attack(true, move, start, 0).forward() < rest.forward();
        assert drawn < ready && extended > ready;
        assert extended - drawn > 42f : "Grip travel " + (extended - drawn);
    }

    private static void checkSingleCuts(WeaponAPI weapon, CombatEngineAPI engine,
                                        List<ShipAPI> ships, List<Vector2f> points) {
        // Isolate the thrust's changing projection from wrist rotation and test both ends.
        ships.clear();
        ships.add(ship(170, 1, 4, 0));
        ships.add(ship(-75, 1, 3, 0));
        points.clear();
        var projected = new XiSaberSweep(weapon, new XiSaberSweep.Trajectory() {
            @Override public XiSaberSweep.Pose sample(float t, float x, float y, float facing) {
                return new XiSaberSweep.Pose(new Vector2f(x, y), facing);
            }
            @Override public float projection(float t) { return Move.THRUST.projection(t); }
        });
        float start = Move.THRUST.single.start(), end = Move.THRUST.single.end();
        projected.reset(start, end);
        projected.contact(engine, start, start + .02f, -start, .02f, ZERO, 0);
        assert points.isEmpty() : "Hit outside the shortened blade";
        projected.contact(engine, start + .02f, end, -start - .02f, end - start - .02f, ZERO, 0);
        assert points.size() == 2 : "The projected tips did not extend to both targets";

        // Xi's only saber is on ARM_L. Sample without translating or rotating the attacker.
        ships.clear();
        ships.add(ship(145, 1, 10, 0));
        var slot = new Vector2f(-4, 54);
        for (Move move : List.of(Move.OUTWARD, Move.RETURN_CUT, Move.THRUST)) {
            var stroke = new XiSaberSweep(weapon, new XiSaberSweep.Trajectory() {
                @Override public XiSaberSweep.Pose sample(float t, float x, float y, float facing) {
                    var joint = XiSaberMotion.attack(true, move, t, 0);
                    return XiSaberMotion.pose(true, slot, joint, 1f, x, y, facing);
                }
                @Override public float projection(float t) { return move.projection(t); }
            });
            for (int frames : new int[]{1, 15, 36}) {
                points.clear();
                float first = move.single.start(), last = move.single.end();
                stroke.reset(first, last);
                for (int i = 1; i <= frames; i++) {
                    float next = move.single.start() + (last - move.single.start()) * i / frames;
                    stroke.contact(engine, first, next, -first, next - first, ZERO, 0);
                    first = next;
                }
                assert points.size() == 1 : move + " frames=" + frames;
            }
            if (move == Move.THRUST) {
                // Compare collisions to the most extended tip of the moving, projected blade.
                float farX = Float.NEGATIVE_INFINITY, farY = 0;
                for (int i = 0; i <= 500; i++) {
                    float t = start + (end - start) * (i * .002f);
                    var pose = XiSaberMotion.pose(true, slot, XiSaberMotion.attack(true, move, t, 0),
                            1f, 0f, 0f, 0f);
                    double heading = Math.toRadians(pose.angle());
                    float tip = 10f + 170f * move.projection(t);
                    float x = pose.grip().x + tip * (float) Math.cos(heading);
                    if (x > farX) {
                        farX = x;
                        farY = pose.grip().y + tip * (float) Math.sin(heading);
                    }
                }
                for (int gap : new int[]{-2, 2}) {
                    ShipAPI edge = ship(farX + 4f + gap, 1, 4f, 0);
                    edge.getLocation().y = farY;
                    ships.clear();
                    ships.add(edge);
                    points.clear();
                    stroke.reset(start, end);
                    stroke.contact(engine, start, end, -start, end - start, ZERO, 0);
                    assert points.size() == (gap < 0 ? 1 : 0) : "Thrust reach error, gap " + gap;
                }
            }
        }
    }

    private static ShipAPI wreck(float x, int owner, boolean hulk, boolean piece, String excluded) {
        Vector2f location = new Vector2f(x, 0f);
        return stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getOwner" -> owner;
            case "getLocation" -> location;
            case "getVelocity" -> ZERO;
            case "getCollisionRadius" -> 5f;
            case "getCollisionClass" -> "decorative".equals(excluded) ? CollisionClass.NONE : CollisionClass.SHIP;
            case "isHulk" -> hulk;
            case "isPiece" -> piece;
            case "isExpired", "wasRemoved", "isPhased" -> m.equals(excluded);
            default -> null;
        });
    }

    private static void checkWrecks(WeaponAPI weapon) {
        ShipAPI enemy = ship(130, 1, 5, 0), absent = wreck(24, 100, true, false, null);
        List<ShipAPI> ships = new ArrayList<>(List.of(weapon.getShip(), ship(30, 0, 4, 0), ship(40, 100, 4, 0),
                absent, wreck(33, 1, false, false, null), enemy));
        for (String excluded : List.of("decorative", "wasRemoved", "isExpired", "isPhased"))
            ships.add(wreck(20, 100, true, false, excluded));
        List<ShipAPI> hits = new ArrayList<>();
        CollisionGridAPI grid = stub(CollisionGridAPI.class, (m, a) -> ships.iterator());
        ViewportAPI viewport = stub(ViewportAPI.class, (m, a) -> null);
        CombatEngineAPI engine = stub(CombatEngineAPI.class, (m, a) -> switch (m) {
            case "getShips" -> ships;
            case "getShipGrid" -> grid;
            case "getViewport" -> viewport;
            case "isInFastTimeAdvance" -> true;
            case "isEntityInPlay" -> a[0] != absent && ships.contains(a[0]);
            case "applyDamage" -> {
                assert a[0] == weapon && a[8] == weapon.getShip() && (float) a[3] == 1234f;
                hits.add((ShipAPI) a[1]);
                yield null;
            }
            default -> null;
        });
        XiSaberSweep stroke = new XiSaberSweep(weapon, (t, x, y, a) -> new XiSaberSweep.Pose(new Vector2f(x,y), a));
        Vector2f root = new Vector2f(10, 0);
        for (ShipAPI target : List.of(wreck(70, 100, true, false, null), wreck(70, 0, true, true, null),
                wreck(70, 1, true, false, null), wreck(70, 100, false, true, null))) {
            ships.add(target);
            hits.clear();
            stroke.reset(0f, .1f);
            stroke.prepareDisplay(engine);
            assert hits.isEmpty();
            assert Math.abs(stroke.visibleLength(root, 1, 0, 170) - 55f) < .001f : "Blade passed through wreck";
            stroke.contact(engine, 0f, .05f, 0f, .05f, ZERO, 0f);
            stroke.contact(engine, .05f, .1f, -.05f, .05f, ZERO, 0f);
            assert hits.equals(List.of(target)) : "Expected one hit on the blocking wreck";
            ships.remove(target);
            stroke.reset(0f, .1f);
            stroke.contact(engine, 0f, .1f, 0f, .1f, ZERO, 0f);
            assert hits.equals(List.of(target, enemy)) : "Clear lane should admit enemy";
        }
    }

    public static void main(String[] args) {
        if (!XiSaberRegression.class.desiredAssertionStatus()) throw new IllegalStateException("Run with -ea");
        Global.setSettings(stub(com.fs.starfarer.api.SettingsAPI.class,(m,a)->m.equals("getInt")? 1 : null));
        checkGroups();
        checkLeftArm();
        checkJoints();
        checkAudio();
        assert XiSaberSweep.HALF_GRIP == 10f && XiSaberSweep.FRONT == 170f && XiSaberSweep.REAR == 70f;
        ShipAPI source = ship(0,0,1,0), front = ship(130,1,8,25), rear = ship(-64,1,5,11);
        ArrayList<ShipAPI> ships = new ArrayList<>(List.of(source,ship(30,0,6,0),ship(-39,0,2,0),front,rear,ship(141,1,4,0)));
        DamageAPI damage = stub(DamageAPI.class,(m,a)->m.equals("getDamage")?1234f:null);
        WeaponAPI weapon = stub(WeaponAPI.class, (m,a)->switch(m){
            case "getDamage" -> damage;
            case "getType" -> WeaponAPI.WeaponType.ENERGY;
            case "isBeam" -> true;
            case "getShip" -> source;
            case "getDamageType" -> DamageType.ENERGY;
            default -> null;
        });
        List<Vector2f> points = new ArrayList<>();
        List<Vector2f> hitSounds = new ArrayList<>();
        ViewportAPI viewport=stub(ViewportAPI.class,(m,a)->null);
        CollisionGridAPI grid=stub(CollisionGridAPI.class,(m,a)->ships.iterator());
        int[] queries = new int[]{0};
        boolean[] fast = {false};
        CombatEngineAPI engine = stub(CombatEngineAPI.class,(m,a)->switch(m) {
            case "isInFastTimeAdvance" -> fast[0];
            case "isEntityInPlay" -> ships.contains(a[0]);
            case "getShips" -> {queries[0]++;yield ships;}
            case "getShipGrid" -> grid;
            case "getViewport" -> viewport;
            case "getMissiles" -> throw new AssertionError("NZ-666 missile logic on Xi");
            case "applyDamage" -> {
                assert a[0]==weapon && a[8]==source && (float)a[3]==1234f && (float)a[5]==1234f;
                assert ((ShipAPI)a[1]).getOwner()==1;
                points.add(new Vector2f((Vector2f)a[2]));
                yield null;
            }
            default -> null;
        });
        XiSaberSweep sweep = new XiSaberSweep(weapon,(t,x,y,a)->new XiSaberSweep.Pose(new Vector2f(x,y),a));
        sweep.reset(0,.1f);
        sweep.prepareDisplay(engine);
        assert points.isEmpty();
        float f = sweep.visibleLength(new Vector2f(10,0),1,0,XiSaberSweep.FRONT);
        float r = sweep.visibleLength(new Vector2f(-10,0),-1,0,XiSaberSweep.REAR);
        assert Math.abs(f-95f)<.001f && Math.abs(r-43f)<.001f;
        SoundPlayerAPI previous = Global.getSoundPlayer();
        Global.setSoundPlayer(stub(SoundPlayerAPI.class, (m, a) -> {
            assert "playSound".equals(m) && "moci_wpn_beam_sabre_hit".equals(a[0]);
            hitSounds.add(new Vector2f((Vector2f) a[3]));
            return null;
        }));
        try {
            sweep.contact(engine,0,.05f,0,.05f,ZERO,0);
            assert points.size()==2 && Math.abs(points.get(0).x-105)<.001f && Math.abs(points.get(1).x+53)<.001f;
            assert queries[0]==1;
            sweep.contact(engine,.05f,.1f,-.05f,.05f,ZERO,0);
            assert points.size()==2 && hitSounds.equals(points);
        } finally {
            Global.setSoundPlayer(previous);
        }
        fast[0] = true;
        sweep.reset(0,.05f);
        sweep.contact(engine,0,.05f,0,.05f,ZERO,0);
        assert points.size()==4;
        // The full tips are +180 and -80 from the grip. Test one unit beyond and inside each.
        ships.clear();ships.add(ship(-84,1,3,0));ships.add(ship(184,1,3,0));
        sweep.reset(0,.05f);sweep.contact(engine,0,.05f,0,.05f,ZERO,0);
        assert points.size()==4;
        ships.clear();ships.add(ship(-82,1,3,0));ships.add(ship(182,1,3,0));
        sweep.contact(engine,0,.05f,0,.05f,ZERO,0);
        assert points.size()==6;
        assert Math.abs(points.get(4).x-179)<.001f && Math.abs(points.get(5).x+79)<.001f;
        ships.clear();ships.add(ship(50,1,5,0));
        for(int frames: new int[]{1,2,10,30}){
            points.clear();
            XiSaberSweep halfTurn=new XiSaberSweep(weapon,(t,x,y,a)->new XiSaberSweep.Pose(new Vector2f(x,y),1800f*t));
            halfTurn.reset(0,.1f);
            for(int i=0;i<frames;i++) {
                float dt=.1f/frames;
                halfTurn.contact(engine,i*dt,(i+1)*dt,-i*dt,dt,ZERO,0);
            }
            assert points.size()==1;
        }
        checkSingleCuts(weapon, engine, ships, points);
        checkWrecks(weapon);
        System.out.println("PASS: Xi left-only rig, background cut and full return, concurrent right arm, shared hand selection, wide cuts, thrust travel, reach, shield and wreck clipping, shared contact budget, friendlies and saber loop.");
    }
}
