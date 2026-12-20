package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.ArmorGridAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.FluxTrackerAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipSystemSpecAPI;
import com.fs.starfarer.api.combat.StatBonus;
import com.fs.starfarer.api.plugins.ShipSystemStatsScript.State;
import com.fs.starfarer.api.util.DynamicStatsAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatAssignmentType;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import data.hullmods.Moci_ExcelsiorReactor;
import data.shipsystems.scripts.phase.Moci_ExcelsiorPhaseStats;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.loading.ProjectileSpawnType;
import data.scripts.util.Moci_ExcelsiorUtil;
import data.scripts.weapons.misc.Moci_FluxShuntOnFireEffect;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import data.scripts.weapons.misc.Moci_ExcelsiorSight;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static data.subsystems.excelsior.Moci_ExcelsiorDoctrine.*;
import static data.subsystems.excelsior.Moci_ExcelsiorFireControl.spend;
import static data.subsystems.excelsior.Moci_ExcelsiorRotaryAI.incoming;

/** Offline checks against the built mod. Test doubles are never distributed in MociShipPack. */
public final class ExcelsiorRegression {
    private static int checks;

    private static void check(boolean result, String name) {
        if (!result) throw new AssertionError(name);
        checks++;
    }

    private static ShipAPI ship(int owner) {
        return (ShipAPI) Proxy.newProxyInstance(ShipAPI.class.getClassLoader(), new Class<?>[]{ShipAPI.class},
                (self, method, args) -> switch (method.getName()) {
                    case "getOwner" -> owner;
                    case "getLocation", "getVelocity" -> new Vector2f();
                    default -> throw new AssertionError(method.getName());
                });
    }

    private static DamagingProjectileAPI shot(ShipAPI source, String id, float offset, float facing) {
        return (DamagingProjectileAPI) Proxy.newProxyInstance(DamagingProjectileAPI.class.getClassLoader(),
                new Class<?>[]{DamagingProjectileAPI.class}, (self, method, args) -> switch (method.getName()) {
                    case "getSource" -> source;
                    case "getOwner" -> source.getOwner();
                    case "getLocation" -> new Vector2f(400f, offset);
                    case "getVelocity" -> new Vector2f();
                    case "getMoveSpeed" -> 1600f;
                    case "getFacing" -> facing;
                    case "getBaseDamageAmount", "getDamageAmount" -> 300f;
                    case "getEmpAmount" -> 180f;
                    case "getMass" -> 0f;
                    case "getDamageType" -> DamageType.ENERGY;
                    case "getWeapon" -> null;
                    case "getProjectileSpecId" -> id;
                    case "getSpawnType" -> ProjectileSpawnType.BALLISTIC_AS_BEAM;
                    case "getCollisionClass" -> CollisionClass.RAY;
                    case "isExpired", "didDamage" -> false;
                    default -> throw new AssertionError(method.getName());
                });
    }

    private static void tacticalDecisions() {
        float preview = Moci_PhaseShuntDriveStats.baseRange(20f, 250f, 5000f);
        check(preview > 664f && preview < 665f, "radius includes the native activation fee");
        check(preview == Moci_PhaseShuntDriveStats.baseRange(270f, 0f, 5000f), "charge the activation only once");
        check(Moci_PhaseShuntDriveStats.baseRange(5000f, 0f, 5000f) == 350f, "radius scales with stored energy");
        check(Moci_PhaseShuntDriveStats.baseRange(20f, 100f, 5000f) > preview, "modified pulse cost");
        check(Float.isFinite(Moci_PhaseShuntDriveStats.baseRange(0f, 0f, 0f)), "no NaN on an uninitialized hull");
        var field = new Moci_ExcelsiorThreats();
        field.gain = field.incoming = field.imminent = field.interceptable = 345f;
        check(defend(field, 500f, 6500f, 3, true, true, true, false, false, false) == Response.SHUNT, "collect before roll");
        check(defend(field, 500f, 6500f, 0, false, true, true, false, false, false) == Response.ROLL, "empty magazine");
        check(defend(field, 6800f, 200f, 3, true, true, true, false, false, false) == Response.ROLL, "no room");
        check(defend(field, 6800f, 200f, 3, true, false, true, false, false, false) == Response.PHASE, "backup defense");
        check(defend(field, 80f, 6920f, 0, false, false, true, false, false, false) == Response.NONE, "phase fuel floor");
        field.friendlyFire = true;
        check(!canCollect(field, 7000f, true), "save allied fire");
        field.friendlyFire = false;
        field.entering = 710f;
        check(!canCollect(field, 1120f, true), "next packet overflows");
        field.entering = 0f;
        check(canCollect(field, 1120f, true), "affordable packet");
        field = new Moci_ExcelsiorThreats();
        field.incoming = 340f;
        check(defend(field, 500f, 6500f, 3, true, true, true, false, false, false) == Response.NONE, "wait for pulse range");
        field.gain = field.incoming = field.imminent = field.interceptable = 120f;
        field.reloadDelay = 2.7f;
        check(defend(field, 1600f, 5400f, 1, true, true, true, false, false, false) == Response.ROLL,
                "let the roll handle the light first volley");
        check(!collectDuringRoll(250f, 0f, 0f, 1600f, true), "save last charge while invulnerable");
        check(collectDuringRoll(1150f, 0f, 0f, 1800f, true), "large salvo worth picking up");
        check(collectDuringRoll(440f, 0f, 0f, 950f, false), "restock while protected");
        check(defend(field, 1600f, 5400f, 1, true, true, true, true, false, false) == Response.SHUNT,
                "fragile hull cannot gamble");
        field.reloadDelay = .18f;
        check(defend(field, 1600f, 5400f, 1, true, true, true, false, false, false) == Response.SHUNT,
                "no hoarding when the next charge is nearly ready");
        field.reloadDelay = 3.4f;
        field.imminent = field.interceptable = field.incoming = field.kinetic = field.urgent = field.gain = 200f;
        check(defend(field, 1400f, 5600f, 1, true, false, true, false, false, false) == Response.NONE,
                "preserve the last pulse against light kinetic fire");
        field.breached = true;
        check(defend(field, 1400f, 5600f, 1, true, false, true, false, false, false) == Response.SHUNT,
                "no kinetic gamble on breached armor");
        field.breached = false;
        field.kinetic = 0f;
        check(defend(field, 1400f, 5600f, 1, true, false, true, false, false, false) == Response.SHUNT,
                "paired energy rounds are not kinetic chip damage");
        field = new Moci_ExcelsiorThreats();
        field.incoming = 1000f;
        check(defend(field, 390f, 6610f, 0, false, true, true, false, false, false) == Response.NONE,
                "save the start of a roll until the volley closes");
        field.imminent = 1000f;
        check(defend(field, 390f, 6610f, 0, false, true, true, false, false, false) == Response.ROLL,
                "roll as the volley arrives");
        check(defend(field, 390f, 6610f, 0, false, false, true, false, false, false) == Response.PHASE,
                "short emergency cloak with low fuel");
        field.imminent = 0f;
        field.pursuit = 350f;
        check(defend(field, 590f, 6410f, 0, false, true, true, false, false, false) == Response.ROLL,
                "do not wait for a straight-line impact from a seeker");
        check(Moci_ExcelsiorAttackRun.brakeForBlast(.20f, 344f, 180f, 200f, 220f),
                "stop before the projected blast while closing");
        check(!Moci_ExcelsiorAttackRun.brakeForBlast(.20f, 344f, -180f, 200f, 220f),
                "do not brake if already opening the range");
        check(!Moci_ExcelsiorAttackRun.brakeForBlast(.78f, 244f, 180f, 200f, 220f),
                "keep pressing a healthy target");
        field = new Moci_ExcelsiorThreats();
        field.incoming = 0f;
        field.beams = 400f;
        check(defend(field, 1100f, 5900f, 3, true, true, true, false, false, false) == Response.ROLL, "beam protection");
        field.beams = 0f;
        check(defend(field, 1100f, 5900f, 3, true, true, true, false, false, true) == Response.ROLL, "hull losses");
        check(defend(field, 1100f, 5900f, 3, true, true, true, false, false, false) == Response.NONE, "clear sky");
        field.beams = 800f;
        field.gain = 455f;
        check(defend(field, 2100f, 4900f, 3, true, true, true, false, false, false) == Response.ROLL,
                "intercept a burst beam instead of collecting unrelated shells");
        check(defend(field, 2100f, 4900f, 3, true, false, true, false, false, false) == Response.PHASE,
                "phase through a beam if roll is on cooldown");
        field.beams = 0f;
        field.incoming = field.bypass = 490f;
        check(defend(field, 2000f, 5000f, 2, true, true, true, false, false, false) == Response.ROLL,
                "do not wait for an uncollectible shell");
        check(defend(field, 2000f, 5000f, 2, true, false, true, false, false, false) == Response.PHASE,
                "do not shunt an uncollectible shell");
        check(breakContact(.8f, .11f, false) && !breakContact(.9f, .025f, false), "hull loss trigger");
        check(allowsPursuit(null) && allowsPursuit(CombatAssignmentType.INTERCEPT), "pursuit orders");
        check(!allowsPursuit(CombatAssignmentType.RETREAT) && !allowsPursuit(CombatAssignmentType.HEAVY_ESCORT)
                && !allowsPursuit(CombatAssignmentType.DEFEND), "respect fleet orders");
        check(pursue(1200f * 1200f, .2f, 3400f, .7f, true), "short pursuit");
        check(!pursue(1200f * 1200f, 4f, 3400f, .7f, true), "expire pursuit");
        check(!pursue(1900f * 1900f, .2f, 3400f, .7f, true), "pursuit leash");
        check(!pursue(1200f * 1200f, .2f, 1200f, .7f, true), "save fuel");
        check(Moci_ExcelsiorPhaseStats.endurance(100f, 0f, 1250f, 50f, 100f) == 0f, "empty cloak");
        check(Moci_ExcelsiorPhaseStats.endurance(6350f, 6350f, 1250f, 50f, 100f) == 5f, "hard endurance");
        check(Moci_ExcelsiorPhaseStats.endurance(6600f, 0f, 1250f, 50f, 100f) == 5f, "soft endurance");
        check(Moci_ExcelsiorPhaseStats.endurance(2700f, 1350f, 1250f, 50f, 100f) == 2f, "hard spent first");
        check(Moci_ExcelsiorPhaseStats.endurance(2625f, 2600f, 1250f, 50f, 100f) == 2f, "soft depleted first");
        check(Moci_ExcelsiorPhaseStats.endurance(2650f, 0f, 1250f, 0f, 100f)
                == Moci_ExcelsiorPhaseStats.endurance(2650f, 2650f, 1250f, 0f, 100f), "same power for both kinds");
        check(!Moci_ExcelsiorPhaseRoute.release(3f, false, true, false, false, true, 1.6f), "carry through barrage");
        check(Moci_ExcelsiorPhaseRoute.coastTime(.2f, 1f) == .2f, "normal coast");
        check(Moci_ExcelsiorPhaseRoute.waitForCover(1.8f, .2f, 2f, 1.1f, true), "wait for shunt to recharge");
        check(Moci_ExcelsiorPhaseRoute.waitForCover(2.1f, .2f, 1.2f, 3.5f, true), "roll ready on exit");
        check(Moci_ExcelsiorPhaseRoute.waitForCover(3.6f, .2f, 3f, 2.1f, true), "fund a longer exposed exit");
        check(!Moci_ExcelsiorPhaseRoute.waitForCover(2.15f, .2f, 3f, 2.1f, true), "keep a reserve for the next defense");
        check(!Moci_ExcelsiorPhaseRoute.waitForCover(.65f, .2f, 2f, 1.1f, true), "avoid wasting last fuel");
        check(!Moci_ExcelsiorPhaseRoute.waitForCover(2f, .2f, .12f, 1f, true), "roll ready before exit");
        check(!Moci_ExcelsiorPhaseRoute.waitForCover(2f, .2f, 1f, 2f, false), "already behind the target");
        check(Math.abs(Moci_ExcelsiorPhaseRoute.coastTime(.2f, 4f) - .09242f) < .001f, "accelerated coast");
        check(Moci_ExcelsiorPhaseRoute.crossesExit(-34f, 10f, -1500f, 0f, 58f), "materialization edge");
        check(Moci_ExcelsiorPhaseRoute.crossesExit(172f, 12f, -1440f, 0f, 58f), "post-exit fire");
        check(!Moci_ExcelsiorPhaseRoute.crossesExit(152f, 120f, -1440f, 0f, 58f), "harvest crossing");
        check(!Moci_ExcelsiorPhaseRoute.crossesExit(-260f, 0f, -1440f, 0f, 58f), "spent salvo");
        check(Moci_ExcelsiorAttackRun.boostIntercept(710f, 25f, .98f, 1600f, true, .7f), "close on kiting target");
        check(!Moci_ExcelsiorAttackRun.boostIntercept(710f, 25f, .98f, 1600f, false, .7f), "reserve last defense");
        check(Moci_ExcelsiorAttackRun.leadAngle(400f, 1f, 0f, 0f, 0f, 1000f) == 0, "head-on aim");
        check(keepPressure(330f, .97f, .80f, .85f, 268f), "do not abandon a pressured shield");
        check(!keepPressure(330f, .97f, .80f, .85f, 620f), "switch to a better finisher");
        check(!keepPressure(330f, -.9f, .50f, .85f, 250f), "outside firing cone");
        check(!keepPressure(690f, .98f, .50f, .85f, 250f), "outside reach");
        check(Moci_ExcelsiorThreats.dodge(630f, 12f, -1000f, 0f, 1f, 0f, 0f, 43f, 500f) < 0f,
                "move away from a port-side impact");
        check(Moci_ExcelsiorThreats.dodge(630f, -12f, -1000f, 0f, 1f, 0f, 0f, 43f, 500f) > 0f,
                "mirror starboard impact");
        check(Moci_ExcelsiorThreats.dodge(11f, 600f, 0f, -950f, 0f, 1f, 0f, 43f, 500f) > 0f,
                "rotated forward axis");
        check(Moci_ExcelsiorThreats.dodge(11f, 600f, 0f, -950f, 1f, 0f, 0f, 43f, 500f) == 0f,
                "do not strafe along the shot");
        check(Moci_ExcelsiorThreats.dodge(630f, -65f, -1000f, 0f, 1f, 0f, 0f, 43f, 500f) == 0f,
                "miss does not divert the attack");
        check(Moci_ExcelsiorThreats.dodge(630f, 12f, 1000f, 0f, 1f, 0f, 0f, 43f, 500f) == 0f,
                "ignore receding shot");
        check(Moci_ExcelsiorAttackRun.screened(320f, 10f, 740f, 30f, 110f), "closer mark masks the second");
        check(!Moci_ExcelsiorAttackRun.screened(320f, 10f, 740f, 260f, 110f), "second has a clear shot");
        check(!Moci_ExcelsiorAttackRun.screened(320f, 0f, 170f, 0f, 110f), "wingman in front");
        check(!Moci_ExcelsiorAttackRun.screened(320f, 0f, -740f, 0f, 110f), "pincer is not cover");
        check(Moci_ExcelsiorAttackRun.leadAngle(400f, 1f, 0f, 150f, 0f, 1000f) < -6f, "crossing right");
        check(Moci_ExcelsiorAttackRun.leadAngle(400f, 1f, 0f, -150f, 0f, 1000f) > 6f, "crossing left");
        check(!Moci_ExcelsiorPhaseRoute.release(2f, true, false, false, true, true, 2f), "avoid overlap");
        check(Moci_ExcelsiorPhaseRoute.release(.05f, true, true, false, false, false, 1f), "out of fuel");
        check(!Moci_ExcelsiorPhaseRoute.release(.25f, false, true, false, true, true, 1f), "last quarter-second in danger");
        check(!Moci_ExcelsiorPhaseRoute.release(2f, false, false, true, false, true, .5f), "surplus repair");
        check(Moci_ExcelsiorPhaseRoute.release(1.8f, false, false, true, true, false, .5f), "safe intake");
        check(!Moci_ExcelsiorPhaseRoute.release(2f, false, true, false, true, true, .35f), "unsafe intake");
        check(Moci_ExcelsiorPhaseRoute.release(3f, false, false, false, false, true, .2f), "ready to attack");
        check(Moci_ExcelsiorAttackRun.desiredGap(false, true, false, false) <
                Moci_ExcelsiorAttackRun.desiredGap(false, false, false, false), "close under roll");
        check(Moci_ExcelsiorAttackRun.desiredGap(true, false, true, false) <= 230f, "finish an opening");
        check(approach(Approach.PROBE, true, true, false, false, 2850f, 1f, false) == Approach.PRESS, "energy attack");
        check(approach(Approach.PRESS, true, true, false, false, 650f, 1f, false) == Approach.PRESS, "seek ammo instead of backing out");
        check(approach(Approach.BREAK, true, true, false, false, 710f, .41f, false) == Approach.BREAK, "critical recovery hysteresis");
        check(approach(Approach.BREAK, true, true, true, false, 890f, 1f, false) == Approach.PRESS, "finish opening");
        check(approach(Approach.PRESS, false, false, false, false, 5000f, 1f, false) == Approach.PROBE, "release outside fight");
        check(holdCannon(true, true, .93f, true, 2500f, 78f, false), "rotary before rail");
        check(!holdCannon(true, false, .93f, true, 2500f, 78f, false), "disabled rotary");
        check(!holdCannon(false, true, .93f, true, 900f, 26f, true), "exposed armor");
        check(!holdCannon(true, true, .72f, false, 2500f, 78f, false), "strong shields");
        check(!holdCannon(true, false, .4f, false, 1000f, 49.5f, true), "affordable discharge");
        check(holdCannon(true, false, .4f, false, 1000f, 50.5f, true), "reserve uses table cost");
        check(!holdCannon(true, true, .95f, true, 0f, 0, true), "free discharge");
    }

    private static void fireControl() {
        check(spend(0, 0, 0, true, true, false, false, true, false), "free rotary never drains reserve");
        check(spend(3000, 8.5f, 2, false, true, true, false, false, false), "pressure shield");
        check(!spend(3000, 8.5f, 2, false, true, false, false, true, false), "let rail open armor");
        check(spend(3000, 8.5f, 2, false, true, false, false, false, false), "exploit facing breach");
        check(spend(3000, 8.5f, 2, false, false, false, false, true, false), "do not wait for unavailable rail");
        check(!spend(4010, 12, 3, false, true, true, false, false, false), "protect pending 330 shot");
        check(spend(4012, 12, 3, false, true, true, false, false, false), "threshold equality safe");
        check(!spend(6014, 15, 4, false, true, false, false, false, false), "protect 400 shot");
        check(!spend(840, 2.5f, .58f, true, false, true, false, false, false), "phase escape reserve");
        check(spend(840, 2.5f, .58f, false, false, true, false, false, false), "no reserve in clear duel");
        check(spend(840, 2.5f, .58f, true, true, true, true, false, false), "imminent shield break");
        check(spend(840, 2.5f, .58f, true, true, false, false, true, true), "finish exposed kill");
        check(!spend(1320, 5.5f, .93f, true, false, false, false, false, false), "conserve during crossfire");
        check(spend(1320, 5.5f, .93f, true, true, true, false, false, false), "shield priority during crossfire");
        check(incoming(240, 0, -310, 0, 38), "approaching missile");
        check(!incoming(240, 0, 310, 0, 38), "departing missile");
        check(!incoming(240, 80, -310, 0, 38), "missile passes wide");
        check(!incoming(0, 0, 0, 0, 38), "stationary contact");
        var ai = new Moci_ExcelsiorRotaryAI(null);
        ai.forceOff();
        check(!ai.shouldFire() && ai.getTarget() == null && ai.getTargetShip() == null
                && ai.getTargetMissile() == null, "no stale mark after toggle");
    }

    /** Keep the guns on the mark and use the existing strafe, even as the aim point crosses the nose. */
    private static void coverageGap() {
        var issued = java.util.EnumSet.noneOf(ShipCommand.class);
        var blocked = java.util.EnumSet.noneOf(ShipCommand.class);
        var velocity = new Vector2f(150f, 100f);
        var ship = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getLocation" -> new Vector2f();
            case "getVelocity" -> velocity;
            case "getCurrFlux", "getFacing", "getAngularVelocity" -> 0f;
            case "getCustomData" -> Map.of();
            case "getTurnDeceleration" -> 360f;
            case "giveCommand" -> {
                issued.add((ShipCommand) a[0]);
                yield null;
            }
            case "blockCommandForOneFrame" -> {
                blocked.add((ShipCommand) a[0]);
                yield null;
            }
            default -> throw new AssertionError(m.getName());
        });
        var mark = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getLocation" -> new Vector2f(300f, 0f);
            case "getVelocity" -> new Vector2f();
            case "getCollisionRadius" -> 90f;
            default -> throw new AssertionError(m.getName());
        });
        var run = new Moci_ExcelsiorAttackRun();
        run.lock(ship, mark);
        run.slip(ship, mark);
        check(issued.contains(ShipCommand.STRAFE_LEFT) && blocked.contains(ShipCommand.STRAFE_RIGHT), "lateral evasive thrust");
        check(issued.contains(ShipCommand.ACCELERATE_BACKWARDS) && blocked.contains(ShipCommand.ACCELERATE), "open distance while closing");
        velocity.set(-110f, -95f);
        issued.clear();
        run.lock(ship, mark);
        run.slip(ship, mark);
        check(issued.contains(ShipCommand.STRAFE_LEFT) && !issued.contains(ShipCommand.STRAFE_RIGHT), "keep the chosen flank");
        check(!issued.contains(ShipCommand.ACCELERATE_BACKWARDS), "already opening distance");
        run.clear();
        issued.clear();
        run.lock(ship, mark);
        run.slip(ship, mark);
        check(issued.contains(ShipCommand.STRAFE_RIGHT) && !issued.contains(ShipCommand.STRAFE_LEFT), "reacquire after manual control");
    }

    private static void dischargeSpecs() {
        // Deliberately non-linear prices distinct from the release data, including fractions.
        var original = Global.getSettings();
        Map<String, ProjectileWeaponSpecAPI> rounds = new HashMap<>();
        Map<String, String> highlights = new HashMap<>();
        for (String id : new String[]{"Moci_excelsiormg", "Moci_excelsiorcannon"}) {
            rounds.put(id, mock(ProjectileWeaponSpecAPI.class, (o, m, a) -> {
                if (!m.getName().equals("setCustomPrimaryHL")) throw new AssertionError(m.getName());
                highlights.put(id, (String) a[0]);
                return null;
            }));
        }
        int[] suffixes = {0, 4, 12, 24, 40, 60};
        for (int i = 0; i < 6; i++) {
            for (String prefix : new String[]{"Moci_excelsiormg", "Moci_excelsiorcannon"}) {
                float cost = i * i + (prefix.endsWith("mg") ? .25f : .75f);
                // Middle tiers can be tuned beyond either endpoint. The card must still be exact.
                float damage = i == 2 ? 433f : 18f + i;
                float range = i == 3 ? 475f : 610f + i;
                var derived = mock(com.fs.starfarer.api.combat.WeaponAPI.DerivedWeaponStatsAPI.class, (o, m, a) -> {
                    if (m.getName().equals("getDamagePerShot")) return damage;
                    throw new AssertionError(m.getName());
                });
                var spec = mock(ProjectileWeaponSpecAPI.class, (o, m, a) -> switch (m.getName()) {
                    case "getEnergyPerShot" -> cost;
                    case "getDerivedStats" -> derived;
                    case "getMaxRange" -> range;
                    default -> throw new AssertionError(m.getName());
                });
                rounds.put(prefix + "_" + suffixes[i], spec);
            }
        }
        var fake = (SettingsAPI) Proxy.newProxyInstance(SettingsAPI.class.getClassLoader(), new Class<?>[]{SettingsAPI.class},
                (o, m, args) -> {
                    if (m.getName().equals("getWeaponSpec")) return rounds.get((String) args[0]);
                    throw new AssertionError(m.getName());
                });
        try {
            Global.setSettings(fake);
            Moci_ExcelsiorSight.loadTooltips();
            check("18 至 433 | 0.25 至 25.25 | 475 至 615".equals(highlights.get("Moci_excelsiormg")), "rotary ranges");
            check("18 至 433 | 0.75 至 25.75 | 475 至 615".equals(highlights.get("Moci_excelsiorcannon")), "rail ranges");
            for (int i = 0; i < 6; i++) {
                check(Moci_ExcelsiorBand.at(i).cost(true) == i * i + .25f, "rotary table price");
                check(Moci_ExcelsiorBand.at(i).cost(false) == i * i + .75f, "rail table price");
            }
        } finally {
            Global.setSettings(original);
        }
    }

    private static <T> T mock(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    /** Exercise the real phase callbacks, including more than one apply per game tick. */
    private static void repairs() throws Exception {
        float[][] cells = new float[12][12];
        for (float[] row : cells) java.util.Arrays.fill(row, 10f);
        cells[11][0] = 0f;
        float[] hp = {744f}, now = {0f};
        int[] writes = {0}, syncs = {0}, decals = {0};
        String[] title = {null}, duration = {null};
        var grid = mock(ArmorGridAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getGrid" -> cells;
            case "getMaxArmorInCell" -> 10f;
            case "getLocation" -> new Vector2f();
            case "setArmorValue" -> {
                check((int) a[0] == 11 && (int) a[1] == 0, "only select the single damaged plate");
                cells[11][0] = (float) a[2];
                writes[0]++;
                yield null;
            }
            default -> throw new AssertionError(m.getName());
        });
        var flux = mock(FluxTrackerAPI.class, (o, m, a) -> {
            if (m.getName().equals("getHardFlux")) return 2500f;
            throw new AssertionError("unexpected manual phase payment: " + m.getName());
        });
        var json = new JSONObject().put("mociStopFlux", 100);
        var spec = mock(ShipSystemSpecAPI.class, (o, m, a) -> json);
        var cloak = mock(ShipSystemAPI.class, (o, m, a) -> switch (m.getName()) {
            case "isOn", "isActive" -> true;
            case "getSpecAPI" -> spec;
            case "getFluxPerSecond" -> -1250f;
            default -> throw new AssertionError(m.getName());
        });
        MutableShipStatsAPI[] ownerStats = new MutableShipStatsAPI[1];
        var hull = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getId" -> "armor";
            case "getMutableStats" -> ownerStats[0];
            case "getVelocity" -> new Vector2f();
            case "getArmorGrid" -> grid;
            case "getCurrFlux" -> 2500f;
            case "getFluxTracker" -> flux;
            case "getPhaseCloak" -> cloak;
            case "getHitpoints" -> hp[0];
            case "getMaxHitpoints" -> 750f;
            case "isAlive" -> true;
            case "setHitpoints" -> { hp[0] = (float) a[0]; yield null; }
            case "syncWithArmorGridState" -> { syncs[0]++; yield null; }
            case "clearDamageDecals" -> { decals[0]++; yield null; }
            case "setPhased", "setExtraAlphaMult", "setApplyExtraAlphaToEngines", "addAfterimage" -> null;
            default -> throw new AssertionError(m.getName());
        });
        var dynamic = mock(DynamicStatsAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getValue" -> 1f;
            case "getMod" -> new StatBonus();
            default -> throw new AssertionError(m.getName());
        });
        Map<String, MutableStat> values = new HashMap<>();
        var stats = mock(MutableShipStatsAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getEntity" -> hull;
            case "getDynamic" -> dynamic;
            case "getFluxCapacity" -> new MutableStat(5000f);
            case "getFluxDissipation" -> new MutableStat(50f);
            default -> values.computeIfAbsent(m.getName(), k -> new MutableStat(1f));
        });
        ownerStats[0] = stats;
        var engine = mock(CombatEngineAPI.class, (o, m, a) -> switch (m.getName()) {
            case "isPaused" -> false;
            case "isEntityInPlay" -> true;
            case "getPlayerShip" -> hull;
            case "getTotalElapsedTime" -> now[0];
            case "getTimeMult" -> new MutableStat(1f);
            case "getElapsedInLastFrame" -> .016f;
            case "maintainStatusForPlayerShip" -> {
                if (((String) a[3]).startsWith("预计剩余") || "正在退出相位".equals(a[3])) {
                    title[0] = (String) a[2];
                    duration[0] = (String) a[3];
                }
                yield null;
            }
            case "addHitParticle" -> null;
            default -> throw new AssertionError(m.getName());
        });
        var original = Global.getCombatEngine();
        try {
            Global.setCombatEngine(engine);
            var phase = new Moci_ExcelsiorPhaseStats();
            phase.apply(stats, "test", State.ACTIVE, 1f);
            check(Math.abs(cells[11][0] - 4.95f) < .001f && writes[0] == 1 && syncs[0] == 1, "full single-cell pulse and sync");
            check(title[0].contains("装甲和结构") && duration[0].endsWith(" 秒"), "repair and time in one status");
            phase.apply(stats, "test", State.ACTIVE, 1f);
            check(writes[0] == 1 && syncs[0] == 1, "duplicate callback does not double repair");
            for (int i = 0; i < 2; i++) {
                now[0] += .016f;
                phase.apply(stats, "test", State.ACTIVE, 1f);
            }
            check(cells[11][0] == 10f && syncs[0] == 3 && decals[0] == 0, "no premature decal removal");
            check(!title[0].contains("装甲") && title[0].contains("结构"), "HUD reflects the just-repaired cell");
            for (int i = 0; i < 4; i++) {
                now[0] += .016f;
                phase.apply(stats, "test", State.ACTIVE, 1f);
            }
            check(hp[0] == 750f && syncs[0] == 3 && decals[0] == 1, "full hull stops updates");
            check("相位驱动".equals(title[0]), "repair status removed as soon as full");
            cells[11][0] = 0f;
            now[0] += .016f;
            phase.apply(stats, "test", State.OUT, 1f);
            check(cells[11][0] == 0f && "正在退出相位".equals(duration[0]), "no repair on exit");
            phase.apply(stats, "test", State.COOLDOWN, 0f);
            check(stats.getTimeMult().getModifiedValue() == 1f, "local time released");
        } finally {
            Global.setCombatEngine(original);
        }
    }

    private static void boostAndFuel() {
        Map<String, MutableStat> stats = new HashMap<>();
        MutableShipStatsAPI proxy = (MutableShipStatsAPI) Proxy.newProxyInstance(MutableShipStatsAPI.class.getClassLoader(),
                new Class<?>[]{MutableShipStatsAPI.class}, (o, method, params) ->
                        stats.computeIfAbsent(method.getName(), k -> new MutableStat(1f)));
        proxy.getTimeMult().modifyMult("other", 1.2f);
        Moci_ExcelsiorBoost.apply(proxy);
        Moci_ExcelsiorBoost.apply(proxy);
        check(stats.size() == 6, "local boost stats");
        check(Math.abs(proxy.getTimeMult().getModifiedValue() - 1.5f) < .001f, "local time composition");
        for (var entry : stats.entrySet()) {
            if (!entry.getKey().equals("getTimeMult")) check(entry.getValue().getModifiedValue() == 1.3f, entry.getKey());
        }
        Moci_ExcelsiorBoost.clear(proxy);
        Moci_ExcelsiorBoost.clear(proxy);
        for (var entry : stats.entrySet()) {
            check(entry.getValue().getModifiedValue() == (entry.getKey().equals("getTimeMult") ? 1.2f : 1f),
                    "independent boost cleanup");
        }
        check(Moci_ExcelsiorPhaseStats.endurance(2660f, 2660f, 625f, 50f, 160f) == 4f, "configured drain and exit");
        check(Moci_ExcelsiorPhaseStats.endurance(3850f, 3850f, 937.5f, 50f, 100f) == 4f, "upkeep modifier");
        check(Moci_ExcelsiorPhaseStats.endurance(500f, 500f, 0f, 50f, 100f) == Float.MAX_VALUE, "free cloak");
        check(Moci_ExcelsiorPhaseStats.endurance(500f, 0f, 0f, 50f, 100f) == 8f, "only soft dissipation");
        for (int i = 0; i < 6; i++) {
            float width = (9f + 2f * i) * 1.35f;
            ProjectileSpecAPI spec = (ProjectileSpecAPI) Proxy.newProxyInstance(ProjectileSpecAPI.class.getClassLoader(),
                    new Class<?>[]{ProjectileSpecAPI.class}, (o, method, params) -> width);
            var test = (DamagingProjectileAPI) Proxy.newProxyInstance(DamagingProjectileAPI.class.getClassLoader(),
                    new Class<?>[]{DamagingProjectileAPI.class}, (o, method, params) -> switch (method.getName()) {
                        case "getCollisionRadius" -> 100f;
                        case "getProjectileSpec" -> spec;
                        case "getSpawnType" -> ProjectileSpawnType.BALLISTIC_AS_BEAM;
                        default -> throw new AssertionError(method.getName());
                    });
            check(Math.abs(Moci_ExcelsiorBand.at(i).cannonScale(test) - 1.35f) < .0001f, "projectile-driven effects");
            check(Moci_ExcelsiorReactor.indicatorPixels(test, 1f) < 65f, "ignore ray length");
            check(Moci_ExcelsiorReactor.indicatorPixels(test, .1f) == 45f, "minimum reticle");
        }
        for (Class<?> kind : new Class<?>[]{MissileAPI.class, CombatEntityAPI.class}) {
            CombatEntityAPI target = (CombatEntityAPI) Proxy.newProxyInstance(kind.getClassLoader(),
                    new Class<?>[]{kind}, (o, method, params) -> method.getName().equals("getSpriteAPI") ? null : 20f);
            float minimum = kind == MissileAPI.class ? 54f : 58.5f;
            check(Moci_ExcelsiorReactor.indicatorPixels(target, .01f) == minimum, "indicator floor");
            check(Moci_ExcelsiorReactor.indicatorPixels(target, 1f) > minimum, "larger target");
            check(Moci_ExcelsiorReactor.indicatorPixels(target, 20f) == 112f, "indicator ceiling");
        }
    }

    private static void escapeAndFlank() {
        var field = new Moci_ExcelsiorThreats();
        field.pulseCost = 250f;
        field.gain = field.guided = 2250f;
        field.seekers = 3;
        check(!canCollect(field, 2482f, true), "include native system pulse cost");
        check(Moci_ExcelsiorPurge.candidate(field, 2482f, true), "clear persistent homing threat");
        field.pursuit = 750f;
        check(defend(field, 5350f, 1650f, 0, false, false, true, false, false, false) == Response.PHASE,
                "seeker on curved path, no charges");
        check(defend(field, 120f, 6880f, 0, false, true, true, false, false, false) == Response.ROLL,
                "seeker on curved path, no fuel");
        field.pursuit = 0f;
        check(defend(field, 5000f, 2000f, 2, true, true, true, false, false, false) == Response.PHASE,
                "make space for a following pack instead of rolling too early");
        field.friendlyFire = true;
        check(!Moci_ExcelsiorPurge.candidate(field, 2482f, false), "no allied fire in emergency pulse");
        field.friendlyFire = false;
        field.residual = 750f;
        check(!Moci_ExcelsiorPurge.candidate(field, 2482f, false), "missile outside pulse");
        field.residual = 0f;
        field.beams = 3f;
        check(!Moci_ExcelsiorPurge.candidate(field, 2482f, false), "unsafe beam exposure");
        field.beams = 0f;
        field.seekers = 0;
        field.guided = 0f;
        field.interceptable = field.imminent = 1035f;
        check(!Moci_ExcelsiorPurge.candidate(field, 2482f, true), "roll beats overload for straight shots");
        check(Moci_ExcelsiorPurge.candidate(field, 2482f, false), "unavoidable point blank volley");
        check(Moci_ExcelsiorPurge.estimate(-5f, 50f, .5f) == 0f, "pulse within capacity");
        check(Moci_ExcelsiorPurge.estimate(100f, 50f, .5f) == 4f, "measured overload");
        check(Moci_ExcelsiorPurge.estimate(18f, 50f, 1f) > 4f, "no overload reduction");
        check(Moci_ExcelsiorPurge.estimate(70f, 50f, .25f) < 2f, "additional protection");
        check(Moci_ExcelsiorPurge.survivable(2.4f, 750f, 1f, 1f), "small controlled excess");
        check(!Moci_ExcelsiorPurge.survivable(2.4f, 400f, 1f, 1f), "unhealthy hull");
        check(!Moci_ExcelsiorPurge.survivable(2.4f, 750f, .67f, 1f), "unhealthy armor");
        check(!Moci_ExcelsiorPurge.survivable(4f, 750f, 1f, 1f), "long overload");
        check(!Moci_ExcelsiorPurge.survivable(2.4f, 750f, 1f, 1.4f), "amplified arc damage");
        check(Moci_ExcelsiorFlank.enough(4.85f, 410f, 130f, 249f, 185f), "fund a pass and an exit");
        check(!Moci_ExcelsiorFlank.enough(2.5f, 410f, 130f, 249f, 185f), "no fuel for rear");
        check(!Moci_ExcelsiorFlank.enough(4f, 710f, 350f, 249f, 0f), "too large to traverse");
        check(avoidBlast(.07f, 241f, 190f, 158f), "lethal closing speed after kill");
        check(!avoidBlast(0f, 155f, 0f, 180f), "ignore old wrecks");
        check(!avoidBlast(.03f, 63f, 0f, 0f), "no explosion on this hull");
        check(Moci_ExcelsiorPhaseRoute.watchBlast(.20f, .18f, 3.1f), "do not exit into incoming kill");
        check(!Moci_ExcelsiorPhaseRoute.watchBlast(.60f, .18f, 3.1f), "intact enemy");
        check(!Moci_ExcelsiorPhaseRoute.watchBlast(.11f, .18f, .42f), "save last fuel");
        check(!Moci_ExcelsiorPhaseRoute.watchBlast(.11f, .72f, 3f), "do not wait for a kill forever");
        check(!avoidBlast(.30f, 195f, 230f, 185f), "do not waste defense on intact hull");
        check(!avoidBlast(.07f, 342f, -85f, 160f), "clear blast radius");
        field = new Moci_ExcelsiorThreats();
        field.gain = 455f;
        field.trailing = 350f;
        check(defend(field, 2400f, 4600f, 2, true, true, true, false, false, false) == Response.NONE,
                "wait for second wave in pulse");
        field.incoming = field.interceptable = field.imminent = field.urgent = 290f;
        check(defend(field, 2400f, 4600f, 2, true, true, true, false, false, false) == Response.SHUNT,
                "do not wait through impact");
    }

    private static void cruiseBank() {
        var bank = new Moci_ExcelsiorPose.Bank();
        var other = new Moci_ExcelsiorPose.Bank();
        for (int fps : new int[]{30, 60, 120}) {
            float dt = 1f / fps;
            int frame = 0;
            for (int i = 0; i < fps; i++) frame = bank.advance(dt, 0, i % 2 == 0 ? 5f : -5f, 90f);
            check(frame == 0, "ignore small course corrections");
            for (int i = 0; i < fps; i++) frame = bank.advance(dt, 0, 45f, 90f);
            check(frame == 47, "port turn lowers port wing one step");
            for (int i = 0; i < fps; i++) frame = bank.advance(dt, -1, 90f, 90f);
            check(frame == 46, "combined input limited to 15 degrees");
            check(other.advance(dt, 0, 0f, 0f) == 0, "bank is per ship");
            int changes = 0;
            int[] reversal = {47, 0, 1, 2};
            for (int i = 0; i < fps; i++) {
                int next = bank.advance(dt, 1, 0f, 90f);
                if (next != frame) {
                    check(changes < reversal.length && next == reversal[changes], "reverse through level");
                    changes++;
                }
                frame = next;
            }
            check(changes == reversal.length, "starboard strafe reaches second step");
            for (int i = 0; i < fps; i++) frame = bank.advance(dt, 1, 90f, 90f);
            check(frame == 1, "opposing yaw softens strafe");
            for (int i = 0; i < fps; i++) frame = bank.advance(dt, 0, -180f, 90f);
            check(frame == 2, "over-speed yaw capped");
            boolean stable = true;
            for (int i = 0; i < fps; i++) stable &= bank.advance(dt, 0, i % 2 == 0 ? -64f : -71f, 90f) == 2;
            check(stable, "hysteresis avoids hunting between frames");
            for (int i = 0; i < fps / 3; i++) frame = bank.advance(dt, 0, 0f, 90f);
            check(frame == 0, "release settles to level");
            for (int i = 0; i < fps / 2; i++) bank.advance(dt, -1, 0f, 90f);
            bank.reset();
            check(bank.advance(dt, 0, 0f, 90f) == 0, "maneuver takes over without residual lean");
        }
    }

    private static void tooltip(com.fs.starfarer.api.combat.BaseHullMod effect, String format, String expected) {
        // Same 10 highlight arguments as the refit tooltip, including the null-ship preview.
        String[] values = new String[10];
        for (int i = 0; i < values.length; i++) {
            values[i] = effect.getDescriptionParam(i, ShipAPI.HullSize.FRIGATE, null);
        }
        String text = String.format(format, (Object[]) values);
        if (effect instanceof Moci_ExcelsiorManeuvers) {
            check(!text.contains("180°") && !text.contains("禁火") && !text.contains("可开火")
                    && !text.contains("规避攻击"), "omit redundant instructions");
            check(text.contains("桶滚") && text.contains("响尾蛇机动") && text.contains("0.75 倍"),
                    "timing highlights after shortening");
        }
        check(text.contains(expected) && !text.contains("null") && !text.contains("%s"), "refit: " + text);
    }

    public static void main(String[] args) throws Exception {
        tooltip(new Moci_ExcelsiorManeuvers(), args[1], "30%");
        tooltip(new Moci_ExcelsiorReactor(), args[2], "200%");
        tooltip(new Moci_ExcelsiorReactor(), args[2], "EMP 伤害降低 50%");
        tooltip(new data.hullmods.Moci_PhaseDrive(), args[3], "修复装甲和结构");
        check(Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.FIGHTER) == 0, "no fighter reward");
        check(Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.FRIGATE) == 5
                && Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.DESTROYER) == 10
                && Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.CRUISER) == 15
                && Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.CAPITAL_SHIP) == 25, "reward durations");
        if (!Moci_ExcelsiorMomentum.ENABLE_KILL_RECOVERY && !Moci_ExcelsiorMomentum.ENABLE_KILL_OVERDRIVE) {
            var idle = mock(ShipAPI.class, (o, m, a) -> { throw new AssertionError("disabled rewards: " + m); });
            Moci_ExcelsiorMomentum.install(idle);
            for (int i = 0; i < 6; i++) check(Moci_ExcelsiorMomentum.firingTier(idle, i) == i, "default firing tier");
        }
        coverageGap();
        dischargeSpecs();
        repairs();
        cruiseBank();
        tacticalDecisions();
        fireControl();
        boostAndFuel();
        escapeAndFlank();
        JSONObject file = new JSONObject(Files.readString(Path.of(args[0])));
        for (var clip : Moci_ExcelsiorPose.Clip.values()) {
            var rows = file.getJSONArray(clip.name);
            check(rows.length() == clip.frames.length, "frame count");
            for (int i = 0; i < rows.length(); i++) {
                clip.frames[i] = new Moci_ExcelsiorPose.Frame(clip, i, rows.getJSONObject(i));
                check(clip.at((i + .5f) / rows.length()).index == i, "frame selection " + i);
            }
            check(clip.at(-.5f).index == 0 && clip.at(1f).index == rows.length() - 1, "clip ends");
        }
        int[] phaseFrames = {46, 47, 0, 1, 2};
        for (int i = 0; i < phaseFrames.length; i++) {
            check(Moci_ExcelsiorPose.Clip.ROLL.frames[phaseFrames[i]].phaseRow() == i, "phase glow row " + i);
        }
        check(Moci_ExcelsiorPose.Clip.COBRA.frames[1].phaseRow() == 2, "no turn frame as bank");
        check(Moci_ExcelsiorPose.Clip.ROLL.frames[24].phaseRow() == 2, "no inverted frame as bank");
        String[] slots = {"WS0001", "WS0002", "WS0006", "WS0005"};
        for (int i = 0; i < slots.length; i++) check(Moci_ExcelsiorPose.port(slots[i]) == 2 * i, slots[i]);
        check(Moci_ExcelsiorPose.port("blah") < 0, "fake weapon");
        int[] bands = {0, 400, 1200, 2400, 4000, 6000};
        for (int i = 0; i < bands.length; i++) {
            check(Moci_FluxShuntOnFireEffect.tier(bands[i]) == i, "lower bound");
            check(Moci_FluxShuntOnFireEffect.tier(bands[i] - .01f) == Math.max(i - 1, 0), "upper bound");
            for (boolean mg : new boolean[]{false, true}) {
                String suffix = "_" + bands[i] / 100;
                var band = Moci_ExcelsiorBand.at(i);
                String group = mg ? "rotary" : "rail";
                check(band.discharge(mg).equals("moci_wpn_excelsior_" + group + suffix), "discharge ID");
                check(band.hit(mg).equals("moci_fx_excelsior_" + (mg ? "shield" : "impact") + suffix), "impact ID");
                String prefix = mg ? "Moci_excelsiormg" : "Moci_excelsiorcannon";
                check(Moci_ExcelsiorBand.fromRound(prefix + "_shot" + suffix) == band, "recover tier on hit");
                check(band.weaponId(mg).equals(prefix + "_" + bands[i] / 100), "band ID");
            }
        }
        ShipAPI self = ship(0), ally = ship(0), foe = ship(1);
        float[] rotaryDamage = {8f, 13f, 19f, 25f, 32f, 38f};
        var modifier = new Moci_FluxShuntOnFireEffect.ShieldBreaker();
        for (int i = 0; i < bands.length; i++) {
            var band = Moci_ExcelsiorBand.at(i);
            float raw = rotaryDamage[i];
            check(Math.abs(band.arcChance() * 100f - (20 + 16 * i)) < .001f, "arc chance");
            String suffix = "_shot_" + bands[i] / 100;
            MutableStat mult = new MutableStat(1f);
            DamageAPI damage = (DamageAPI) Proxy.newProxyInstance(DamageAPI.class.getClassLoader(),
                    new Class<?>[]{DamageAPI.class}, (o, method, params) -> switch (method.getName()) {
                        case "getBaseDamage" -> raw;
                        case "getModifier" -> mult;
                        default -> throw new AssertionError(method.getName());
                    });
            var bullet = shot(self, "Moci_excelsiormg" + suffix, 0, 0);
            check(modifier.modifyDamageDealt(bullet, foe, damage, null, false) == null, "armor excluded");
            for (String id : new String[]{"other" + suffix, "Moci_excelsiorcannon" + suffix, "Moci_excelsiormg_shot"}) {
                check(modifier.modifyDamageDealt(shot(self, id, 0, 0), foe, damage, null, true) == null, "shield exclusion");
            }
            mult.modifyMult("other", .75f);
            for (int repeat = 0; repeat < 2; repeat++) {
                check(modifier.modifyDamageDealt(bullet, foe, damage, null, true) != null, "MG shield modifier");
                check(Math.abs(raw * mult.getModifiedValue() - .75f * (raw + 20f + i * 12f)) < .001f,
                        "flat shield bonus before multipliers and no stacking");
            }
        }
        for (String id : new String[]{"Moci_excelsiormg_shot_0", "Moci_excelsiorcannon_shot_60"}) {
            var hostile = shot(foe, id, 0, 180);
            check(!Moci_ExcelsiorUtil.canShunt(self, shot(ally, id, 0, 0)), "allied fire");
            check(Moci_ExcelsiorUtil.canShunt(self, hostile), "hostile fire");
            check(Moci_ExcelsiorUtil.shuntValue(hostile) == 345f, "damage plus one quarter EMP");
            check(Moci_ExcelsiorUtil.approaching(self, hostile, .38f, 38f), "moving ray");
            check(!Moci_ExcelsiorUtil.approaching(self, shot(foe, id, 175, 180), .38f, 38f), "near miss");
            check(!Moci_ExcelsiorUtil.approaching(self, shot(foe, id, 0, 0), .38f, 38f), "moving away");
        }
        check(!Moci_ExcelsiorUtil.canShunt(self, shot(self, "amsrm_srm", 0, 0)), "own missile");
        check(Moci_ExcelsiorTactics.behind(0, -550f, 100f), "astern");
        check(!Moci_ExcelsiorTactics.behind(0, 550f, 0f), "ahead");
        check(!Moci_ExcelsiorTactics.behind(90, 500f, 10f), "abeam");
        check(Moci_ExcelsiorTactics.behind(270, 0f, 500f), "rotated");
        System.out.println("Excelsior JAR: " + checks + " checks passed");
    }
}
