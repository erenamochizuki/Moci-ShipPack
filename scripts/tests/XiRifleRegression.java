package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.lwjgl.util.vector.Vector2f;
import org.moci.filmshield.api.FilmShield;
import org.moci.filmshield.api.ShieldVisual;
import org.moci.mechlib.api.MechActionAPI;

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
    private final Vector2f muzzle = new Vector2f();
    private final Vector2f hiddenPivot = new Vector2f(15,-27);
    private final Vector2f[] offsets = {new Vector2f(),new Vector2f(),new Vector2f()};
    private float hiddenAngle;
    private final List<BeamAPI> rays = new ArrayList<>();
    private final List<ShipAPI> ships = new ArrayList<>();
    private final List<WeaponAPI> members = new ArrayList<>();
    private final int[] ammo = {36, 36};
    private final boolean[] triggers = new boolean[2];
    private final boolean[] prevent = new boolean[2];
    private boolean manual, automatic = true, alternating;
    private WeaponGroupAPI rifleGroup, selected;
    private WeaponAPI active;
    private boolean phased, venting;
    private boolean enemyOverloaded, shieldOn = true, shieldFacesLeft = true, fighter, alternateShield = true;
    private Vector2f lead;
    private float gunAngle, pulseCooldown;
    private final boolean penelope;
    private float fluxLevel;
    private BeamRifleAutofireAI ai;
    private ShipAPI ship, enemy, locked;
    private WeaponAPI pulse, beam;

    private XiRifleRegression(boolean penelope) {
        this.penelope = penelope;
    }

    private WeaponAPI weapon(int i) {
        var slot = stub(WeaponSlotAPI.class, (m, a) -> i == 0 ? "ARM_R_SOURCE" : BeamRifleModes.CHARGE_SLOT);
        var sprite = stub(SpriteAPI.class, (m, a) -> switch (m) {
            case "getWidth" -> 102f;
            case "getHeight" -> 360f;
            case "getCenterX" -> 51f;
            case "getCenterY" -> 180f;
            default -> null;
        });
        var tracker = stub(AmmoTrackerAPI.class, (m, a) -> switch (m) {
            case "deductOneAmmo" -> ammo[i] > 0 && --ammo[i] >= 0;
            case "addOneAmmo" -> ++ammo[i];
            default -> null;
        });
        var spec = stub(WeaponSpecAPI.class, (m, a) -> switch (m) {
            case "getTurretFireOffsets" -> i==1 ? List.of(offsets[0]) : List.of();
            case "getHardpointFireOffsets" -> i==1 ? List.of(offsets[1]) : List.of();
            case "getHiddenFireOffsets" -> i==1 ? List.of(offsets[2]) : List.of();
            default -> null;
        });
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
            case "getLocation" -> i==1 ? hiddenPivot : new Vector2f();
            case "getFirePoint" -> muzzle;
            case "getCurrAngle" -> i==1 ? hiddenAngle : gunAngle;
            case "setCurrAngle" -> {
                if (i==1) hiddenAngle=(float)a[0];
                else gunAngle=(float)a[0];
                yield null;
            }
            case "getCooldownRemaining" -> i == 0 ? pulseCooldown : 0f;
            case "setRemainingCooldownTo" -> throw new AssertionError("Controller changed native cooldown");
            case "getProjectileSpeed" -> 3200f;
            case "distanceFromArc" -> {
                Vector2f p = (Vector2f)a[0];
                yield Math.max(0f, (float)Math.abs(Math.toDegrees(Math.atan2(p.y, p.x))) - 50f);
            }
            case "getSpec" -> spec;
            case "getBeams" -> rays;
            case "getRange" -> penelope ? (i == 0 ? 1500f : 3000f) : (i == 0 ? 875f : 1200f);
            case "getBarrelSpriteAPI", "getSprite" -> sprite;
            case "getEffectPlugin" -> mount;
            case "setForceFireOneFrame" -> triggers[i] = (boolean)a[0];
            case "setForceNoFireOneFrame" -> {
                if (!(boolean) a[0]) throw new AssertionError("Cleared an external no-fire flag");
                yield prevent[i] = true;
            }
            case "isForceNoFireOneFrame" -> prevent[i];
            default -> null;
        });
    }

    private ShipAPI vessel(Vector2f at, int owner) {
        Map<String, Object> custom = new HashMap<>();
        var flux = stub(FluxTrackerAPI.class, (m, a) -> enemyOverloaded);
        var shield = stub(ShieldAPI.class, (m, a) -> switch (m) {
            case "getType" -> ShieldAPI.ShieldType.FRONT;
            case "isOn" -> at == position ? shieldOn : alternateShield;
            case "isWithinArc" -> at != position || (((Vector2f)a[0]).x < at.x) == shieldFacesLeft;
            default -> null;
        });
        return stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getLocation" -> at;
            case "getOwner" -> owner;
            case "isAlive", "isTargetable" -> true;
            case "isPhased" -> phased;
            case "isFighter" -> fighter && at == position;
            case "getShield" -> shield;
            case "getFluxTracker" -> flux;
            case "getCustomData" -> custom;
            case "setCustomData" -> custom.put((String)a[0], a[1]);
            case "removeCustomData" -> custom.remove(a[0]);
            case "getCollisionClass" -> CollisionClass.SHIP;
            case "getCollisionRadius" -> 50f;
            case "getHitpoints" -> 1f;
            case "getMaxHitpoints" -> 10000f;
            default -> null;
        });
    }

    private void setup() {
        var grid = stub(CollisionGridAPI.class, (m, a) -> ships.iterator());
        Global.setCombatEngine(stub(CombatEngineAPI.class, (m, a) -> switch (m) {
            case "getPlayerShip" -> manual ? ship : null;
            case "getShipGrid" -> grid;
            case "getAimPointWithLeadForAutofire" -> a[2] == enemy ? lead : null;
            case "getCustomData" -> Map.of();
            case "isEntityInPlay" -> true;
            default -> null;
        }));
        locked = enemy = vessel(position, 1);
        ships.add(enemy);
        var shipAI = stub(ShipAIPlugin.class, (m, a) -> null);
        var flux = stub(FluxTrackerAPI.class, (m, a) -> venting);
        var hull = stub(ShipHullSpecAPI.class, (m, a) -> switch (m) {
            case "getHullId" -> penelope ? "Moci_RX_104FF" : "Moci_RX_105";
            case "getBuiltInWeapons" -> new HashMap<>(Map.of("LEGS", "Moci_RX_105_legs"));
            default -> null;
        });
        rifleGroup = stub(WeaponGroupAPI.class, (m, a) -> switch (m) {
            case "getAutofirePlugin" -> ai;
            case "getWeaponsCopy" -> new ArrayList<>(members);
            case "removeWeapon" -> members.remove((int)a[0]);
            case "isAutofiring" -> automatic;
            case "getActiveWeapon" -> active;
            case "getType" -> alternating ? WeaponGroupType.ALTERNATING : WeaponGroupType.LINKED;
            case "toggleOn", "toggleOff", "setType" -> throw new AssertionError("Changed the pilot's group");
            default -> null;
        });
        ship = stub(ShipAPI.class, (m, a) -> switch (m) {
            case "getOwner" -> 0;
            case "getHullSpec" -> hull;
            case "getShipAI" -> manual ? null : shipAI;
            case "getFluxTracker" -> flux;
            case "getFluxLevel" -> fluxLevel;
            case "getShipTarget" -> locked;
            case "getCustomData" -> data;
            case "setCustomData" -> data.put((String)a[0], a[1]);
            case "removeCustomData" -> data.remove(a[0]);
            case "getVelocity" -> new Vector2f(manual ? 0 : 410, 0);
            case "getAllWeapons" -> List.of(pulse, beam);
            case "getWeaponGroupFor" -> members.contains(a[0]) ? rifleGroup : null;
            case "getSelectedGroupAPI" -> selected;
            case "getWeaponGroupsCopy" -> List.of(rifleGroup);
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

    private void checkTarget(boolean beamReady, ShipAPI committed, ShipAPI expected, boolean expectBeam) {
        boolean wantsBeam = ai.updateXi(Global.getCombatEngine(), beam, .1f, beamReady, committed);
        if (ai.getTargetShip() != expected || wantsBeam != expectBeam)
            throw new AssertionError("Expected target " + ships.indexOf(expected) + ", beam=" + expectBeam
                    + ", got " + ships.indexOf(ai.getTargetShip()) + ", beam=" + wantsBeam);
    }

    private void xiSelection() {
        setup();
        try {
            // A braced barrel can sit more than half a frigate's width off the turret axis.
            muzzle.set(158f, 39f);
            checkTarget(true, null, enemy, false);
            if (ai.canHit(Global.getCombatEngine(), pulse.getRange()))
                throw new AssertionError("An uncorrected gun misses the target");
            Vector2f correction = ai.getTarget();
            gunAngle = (float) Math.toDegrees(Math.atan2(correction.y, correction.x));
            if (!ai.canHit(Global.getCombatEngine(), pulse.getRange()))
                throw new AssertionError("The native tracker must aim from the visible muzzle");
            gunAngle = 0;
            muzzle.set(0f, 0f);
            lead = new Vector2f(700, 120);
            checkTarget(true, null, enemy, false);
            if (!lead.equals(ai.getTarget()) || ai.canHit(Global.getCombatEngine(), pulse.getRange()))
                throw new AssertionError("Pulse must lead and wait for the gun");
            gunAngle = (float)Math.toDegrees(Math.atan2(lead.y, lead.x));
            if (!ai.canHit(Global.getCombatEngine(), pulse.getRange())) throw new AssertionError("Aligned lead");
            gunAngle = 0;
            shieldFacesLeft = false;
            checkTarget(true, null, enemy, true);
            if (!position.equals(ai.getTarget())) throw new AssertionError("Do not lead a continuous beam");
            shieldFacesLeft = true;
            enemyOverloaded = true;
            checkTarget(true, null, enemy, true);
            enemyOverloaded = false;
            shieldOn = false;
            checkTarget(true, null, enemy, true);
            checkTarget(false, null, enemy, true);
            ShieldVisual film = () -> true;
            FilmShield.registerVisual(enemy, film);
            checkTarget(true, null, enemy, false);
            FilmShield.unregisterVisual(enemy, film);
            fighter = true;
            checkTarget(true, null, enemy, true);
            shieldOn = true;
            checkTarget(true, null, enemy, false);
            lead = new Vector2f(1000, 0);
            checkTarget(true, null, null, false);
            lead = new Vector2f(300, 800); // Leading this fighter would put the gun past its stop.
            checkTarget(true, null, null, false);
            fighter = false;
            lead = null;
            position.x = 1100;
            checkTarget(true, null, null, false);
            checkTarget(false, null, null, false);
            shieldOn = false;
            checkTarget(true, null, enemy, true);
            shieldOn = true;
            position.x = -700;
            checkTarget(true, null, null, false);
            position.x = 700;
            ShipAPI alternate = vessel(new Vector2f(450, 260), 1);
            ships.add(alternate);
            checkTarget(true, null, enemy, false); // Lock takes precedence over a nearer ship.
            position.x = 1100;
            checkTarget(true, null, alternate, false); // Do not use a long-range HE beam on a shield.
            position.x = 700;
            shieldOn = false;
            checkTarget(false, null, alternate, false); // Cooling beam, only the alternate has a shield.
            shieldOn = true;
            alternateShield = false;
            pulseCooldown = .25f;
            checkTarget(true, null, alternate, true);
            checkTarget(false, null, enemy, false); // Both cooling: keep the valid lock.
            pulseCooldown = 0f;
            alternateShield = true;
            checkTarget(true, null, enemy, false);
            muzzle.set(178, 14);
            position.x = 120;
            checkTarget(true, null, alternate, false);
            muzzle.set(0, 0);
            position.x = 700;
            checkTarget(true, null, enemy, false);
            ShipAPI friendly = vessel(new Vector2f(320, 0), 0);
            ships.add(friendly);
            checkTarget(true, null, alternate, false);
            if (ai.stableTarget()) throw new AssertionError("New target inherited previous tracking time");
            checkTarget(true, null, alternate, false);
            if (!ai.stableTarget()) throw new AssertionError("Unstable alternate target");
            locked = alternate;
            shieldOn = false;
            checkTarget(false, enemy, enemy, true);
            if (ai.canHit(Global.getCombatEngine(), beam.getRange()))
                throw new AssertionError("Blocked committed beam must stop, never sweep to another target");
            ships.remove(friendly);
            checkTarget(false, enemy, enemy, true);
            if (!ai.canHit(Global.getCombatEngine(), beam.getRange())) throw new AssertionError("Clear beam");
            shieldOn = true;
            checkTarget(false, enemy, null, true);
            ai.reset();
            locked = null;
            if (ai.updateXi(Global.getCombatEngine(), beam, .25f, true, null)
                    || ai.getTargetShip() != alternate || ai.stableTarget())
                throw new AssertionError("Even a long frame needs another target observation");
        } finally {
            Global.setCombatEngine(null);
        }
    }

    private void tick(BeamRifleModes modes, boolean point, boolean light) {
        tick(modes, .1f, point, light);
    }

    private void tick(BeamRifleModes modes, float dt, boolean point, boolean light) {
        Arrays.fill(triggers, false);
        Arrays.fill(prevent, false);
        modes.advance(dt);
        if (!penelope && triggers[0] != point)
            throw new AssertionError("Xi trigger missed the native ready frame");
        ai.forceOff(); // Selected linked groups skip the normal autofire callback.
        BeamRifleModes.beforeWeapon(pulse);
        BeamRifleModes.beforeWeapon(beam);
        if (triggers[0] != point || triggers[1] != light || BeamRifleModes.executionStrikeActive(beam))
            throw new AssertionError("Unexpected trigger " + Arrays.toString(triggers) + " " + modes.status());
    }

    private void checkBeamDamage() {
        float base = penelope ? 600f : 2200f;
        MutableStat modifier = new MutableStat(base);
        int[] hardFluxCalls = {0};
        var damage = stub(DamageAPI.class, (m, a) -> switch (m) {
            case "getModifier" -> modifier;
            case "setForceHardFlux" -> {
                if (penelope || !Boolean.TRUE.equals(a[0])) throw new AssertionError("Unexpected beam flux override");
                hardFluxCalls[0]++;
                yield null;
            }
            case "setDamage", "setType", "setMultiplier" -> throw new AssertionError("Replaced native beam damage");
            default -> null;
        });
        var ray = stub(BeamAPI.class, (m, a) -> switch (m) {
            case "getDamage" -> damage;
            case "getWeapon" -> beam;
            default -> null;
        });
        try (var effect = new BeamRifleChargeEffect()) {
            for (int i = 0; i < 3; i++) {
                effect.advance(.1f, Global.getCombatEngine(), ray);
                if (hardFluxCalls[0] != (penelope ? 0 : i + 1))
                    throw new AssertionError("Missing Xi shield hard flux");
                if (modifier.getModifiedValue() != (penelope ? 1500f : 2200f))
                    throw new AssertionError("Beam modifier applied incorrect DPS " + modifier.getModifiedValue());
            }
        }
        if (modifier.getModifiedValue() != base) throw new AssertionError("Leaked damage modifier");
    }

    private void run() {
        setup();
        try (var modes = new BeamRifleModes(ship)) {
            if (!members.equals(List.of(pulse))) throw new AssertionError("Hidden beam in group");
            tick(modes, true, false);
            // A request is not a shot. Only onFire confirms a native pulse.
            tick(modes, true, false);
            if (penelope) {
                for (int round = 0; round < 2; round++) {
                    BeamRifleModes.nativePulseFired(pulse);
                    for (int i = 0; i < 5; i++) tick(modes, false, false);
                    tick(modes, true, false);
                }
            } else {
                // Feed the remaining cooldown as reported by the engine. A rate bonus can shorten it.
                for (float period : new float[]{.75f, .375f}) {
                    BeamRifleModes.nativePulseFired(pulse);
                    for (int i = 1; i <= 3; i++) {
                        pulseCooldown = period * (3 - i) / 3;
                        tick(modes, period / 3, i == 3, false);
                        if (ai.getTargetShip() != enemy) throw new AssertionError("Dropped aim during pulse cooldown");
                    }
                }
            }
            fluxLevel = .75f;
            tick(modes, false, false);
            fluxLevel = 0f;
            tick(modes, true, false);
            position.x = 3500;
            for (int i = 0; i < 40; i++) tick(modes, false, false);
            float precharge = penelope ? 1f : 0f;
            if (ammo[0] != 36 || BeamRifleModes.heldRatio(beam) != precharge) throw new AssertionError("Precharge");
            position.x = penelope ? 2300 : 1100;
            if (!penelope) {
                for (int i = 0; i < 4; i++) tick(modes, false, false);
                shieldOn = false;
            }
            tick(modes, false, false);
            phased = true;
            tick(modes, false, false);
            if (ammo[0] != 36 || BeamRifleModes.heldRatio(beam) != precharge) throw new AssertionError("Flickering target");
            phased = false;
            tick(modes, false, false);
            tick(modes, false, true);
            if (ammo[0] != 35 || BeamRifleModes.firingScale(beam) != (penelope ? 2.5f : 1f))
                throw new AssertionError("Opening cost or damage");
            rays.add(stub(BeamAPI.class, (m, a) -> 1f));
            BeamRifleModes.afterWeapon(beam);
            checkBeamDamage();
            position.x = 700;
            for (int i = 0; i < 14; i++) tick(modes, false, true);
            tick(modes, false, false);
            rays.clear();
            shieldOn = false;
            for (int i = 0; i < 23; i++) {
                tick(modes, penelope, false);
                if (!penelope && ai.getTargetShip() != enemy)
                    throw new AssertionError("Dropped aim during beam cooldown");
            }
            shieldOn = true;
            for (int i = 0; i < 17; i++) tick(modes, true, false);
            if (ammo[0] != 35 || ammo[1] != 35) throw new AssertionError("Double charge");
            if (!penelope) {
                // During continuous contact a shield rotation alone can open a second beam window.
                shieldFacesLeft = false;
                tick(modes, false, true);
                if (ammo[0] != 34) throw new AssertionError("New beam did not reserve a round");
                ShipAPI friendly = vessel(new Vector2f(350, 0), 0);
                ships.add(friendly);
                tick(modes, false, false);
                if (ammo[0] != 35) throw new AssertionError("Blocked before first light");
                ships.remove(friendly);
                tick(modes, false, false);
                tick(modes, false, true);
                rays.add(stub(BeamAPI.class, (m, a) -> 1f));
                BeamRifleModes.afterWeapon(beam);
                shieldFacesLeft = true;
                tick(modes, false, false);
                rays.clear();
                if (ammo[0] != 34 || !Float.valueOf(2.4f).equals(modes.status().get("cooldownRemaining")))
                    throw new AssertionError("Shield raised after first light must keep cost and cooldown");
                tick(modes, true, false);
                shieldFacesLeft = false;
                for (int i = 0; i < 22; i++) tick(modes, false, false);
            }
            int before = ammo[0];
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
            if (ammo[0] != before) throw new AssertionError("Missing refund before first light");
        } finally {
            Global.setCombatEngine(null);
        }
        System.out.println((penelope ? "Penelope precharge" : "Xi shield targeting")
                + ": groups, cadence, flux, native light, ammo and cancellation passed.");
    }

    private void managedTick(boolean point, boolean light, boolean externalBlock) {
        Arrays.fill(triggers, false);
        Arrays.fill(prevent, false);
        prevent[0] = externalBlock;
        MechActionAPI.get(ship).advance(.1f);
        if (triggers[0] != point || triggers[1] != light || prevent[0] == point || prevent[1] == light)
            throw new AssertionError("Managed triggers " + Arrays.toString(triggers) + " blocked "
                    + Arrays.toString(prevent) + " " + MechActionAPI.status(ship) + " " + BeamRifleModes.instance(ship).status());
        BeamRifleModes.beforeWeapon(pulse);
        BeamRifleModes.beforeWeapon(beam);
        if (triggers[0] != point || triggers[1] != light || prevent[0] == point || prevent[1] == light)
            throw new AssertionError("Late weapon callback changed arbiter decision");
    }

    private void checkMuzzle(WeaponAPI callback, float heading) {
        gunAngle = heading;
        hiddenAngle = 11f;
        for (Vector2f offset : offsets) offset.set(42f, 11f);
        boolean[] oldTriggers = triggers.clone(), oldPrevent = prevent.clone();
        BeamRifleModes.afterWeapon(callback);
        if (gunAngle!=heading || Math.abs(hiddenAngle-heading)>.001f
                || !Arrays.equals(oldTriggers,triggers) || !Arrays.equals(oldPrevent,prevent))
            throw new AssertionError("Idle emitter lost alignment or took firing control");
        double c=Math.cos(Math.toRadians(heading)), s=Math.sin(Math.toRadians(heading));
        for (Vector2f local : offsets) {
            double x=hiddenPivot.x+local.x*c-local.y*s, y=hiddenPivot.y+local.x*s+local.y*c;
            if (Math.abs(x-(178*c-14*s))>.001 || Math.abs(y-(178*s+14*c))>.001)
                throw new AssertionError("Hidden emitter misaligned at "+heading+" with offset "+local);
        }
        hiddenAngle = gunAngle = 0;
    }

    private void checkArbitration() {
        manual = true;
        setup();
        WeaponAPI linked = stub(WeaponAPI.class, (m,a) -> null);
        members.add(linked);
        MechActions.install(ship);
        MechActionAPI api = MechActionAPI.get(ship);
        var left = api.register("test_left", "ARM_L", "BODY");
        var heavy = api.register("test_heavy", "ARM_L", "ARM_R", "BODY");
        boolean[] contested = {false};
        api.addDriver((s,dt) -> {
            left.request(MechActionAPI.MELEE);
            if (contested[0]) heavy.request(MechActionAPI.MANUAL);
        });
        try (var modes = new BeamRifleModes(ship)) {
            if (!members.equals(List.of(pulse, linked))) throw new AssertionError("Split mixed linked group");
            selected = rifleGroup;
            if (!modes.requestMode(BeamRifleModes.Mode.CHARGE).accepted()) throw new AssertionError("Mode switch");
            selected = null;
            managedTick(true, false, false);
            if (!left.isGranted() || !ai.shouldFire() || !"CHARGE".equals(modes.status().get("selectedMode")))
                throw new AssertionError("Automatic pulse must coexist with the left arm and preserve G mode");
            BeamRifleModes.nativePulseFired(pulse);
            managedTick(false, false, true);
            automatic = false;
            managedTick(false, false, false);
            checkMuzzle(pulse, 102.13684f);
            checkMuzzle(beam, 82.42737f);
            automatic = alternating = true;
            active = linked;
            managedTick(false, false, false);
            active = pulse;
            managedTick(true, false, false);
            BeamRifleModes.nativePulseFired(pulse);
            alternating = false;
            contested[0] = true;
            managedTick(false, false, false);
            if (!heavy.isGranted() || ai.shouldFire()) throw new AssertionError("Automatic gun preempted a heavy action");
            contested[0] = false;
            shieldOn = false;
            managedTick(false, true, false);
            rays.add(stub(BeamAPI.class,(m,a)->1f));
            BeamRifleModes.afterWeapon(beam);
            contested[0] = true;
            selected = rifleGroup;
            managedTick(false, true, false);
            if (!left.isGranted() || heavy.isGranted() || ammo[0] != 35 || BeamRifleModes.executionStrikeActive(beam))
                throw new AssertionError("Lost single-hand beam on reselection, charged twice or triggered execution");
        } finally {
            Global.setCombatEngine(null);
        }
        if (!members.equals(List.of(pulse, linked))) throw new AssertionError("Rebuilt mixed group on teardown");
        System.out.println("Xi arbiter: single-hand pulse/beam, autofire, mixed group, alternation, G and handover passed.");
    }

    private void checkManualHandoff() {
        manual = true;
        setup();
        selected = rifleGroup;
        MechActions.install(ship);
        MechActionAPI api = MechActionAPI.get(ship);
        var left = api.register("test_left", "ARM_L", "BODY");
        var salvo = api.register("test_salvo", "ARM_L", "ARM_R", "BODY");
        boolean[] releasing = {false};
        api.addDriver((s,dt) -> {
            if (releasing[0]) left.request(MechActionAPI.MELEE);
            else if (salvo.isGranted()) salvo.commit();
            else salvo.request(MechActionAPI.HEAVY);
        });
        try (var modes = new BeamRifleModes(ship)) {
            managedTick(false,false,false);
            if (!salvo.isGranted()) throw new AssertionError("Idle brace blocked a real attack");
            checkMuzzle(pulse, 99.76178f);
            modes.requestFire(true);
            modes.requestFire(false);
            managedTick(false,false,false);
            releasing[0] = true;
            managedTick(false,false,false); // Released the trigger while the salvo owned the right hand.
            modes.requestFire(true);
            modes.requestFire(false);
            managedTick(true,false,false);
            BeamRifleModes.nativePulseFired(pulse);
            managedTick(false,false,false);
            releasing[0] = false;
            managedTick(false,false,false);
            modes.requestFire(true);
            managedTick(false,false,false);
            releasing[0] = true;
            managedTick(true,false,false); // Still held, so the first available frame should fire.
            BeamRifleModes.nativePulseFired(pulse);
            modes.requestFire(false);
            if (!modes.requestMode(BeamRifleModes.Mode.CHARGE).accepted()) throw new AssertionError("Charge mode");
            modes.requestFire(true);
            modes.requestFire(false);
            managedTick(false,true,false);
            rays.add(stub(BeamAPI.class,(m,a)->1f));
            BeamRifleModes.afterWeapon(beam);
            selected = null;
            automatic = false;
            releasing[0] = false;
            for (int i=0; i<14; i++) managedTick(false,true,false);
            checkMuzzle(beam, 101.38535f);
            managedTick(false,false,false);
            rays.clear();
            managedTick(false,false,false);
            if (!salvo.isGranted() || ammo[0] != 35 || BeamRifleModes.executionStrikeActive(beam))
                throw new AssertionError("Manual beam must finish once before the right arm changes owner");
        } finally {
            Global.setCombatEngine(null);
        }
        System.out.println("Xi manual arbitration: tap cancellation, held handover, single-hand pulse/beam and full duration passed.");
    }

    public static void main(String[] args) {
        new XiRifleRegression(false).checkArbitration();
        new XiRifleRegression(false).checkManualHandoff();
        new XiRifleRegression(false).xiSelection();
        new XiRifleRegression(false).run();
        new XiRifleRegression(true).run();
    }
}
