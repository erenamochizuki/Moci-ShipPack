package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatAssignmentType;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import data.hullmods.Moci_ExcelsiorReactor;
import data.shipsystems.scripts.phase.Moci_ExcelsiorPhaseStats;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.loading.ProjectileSpawnType;
import data.scripts.util.Moci_ExcelsiorUtil;
import data.scripts.weapons.misc.Moci_FluxShuntOnFireEffect;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static data.subsystems.excelsior.Moci_ExcelsiorDoctrine.*;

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
        check(Moci_ExcelsiorPhaseStats.endurance(100f, 0f, 1250f, 50f) == 0f, "empty cloak");
        check(Moci_ExcelsiorPhaseStats.endurance(6350f, 6350f, 1250f, 50f) == 5f, "hard endurance");
        check(Moci_ExcelsiorPhaseStats.endurance(6600f, 0f, 1250f, 50f) == 5f, "soft endurance");
        check(Moci_ExcelsiorPhaseStats.endurance(2650f, 1350f, 1250f, 50f) == 2f, "mixed endurance");
        check(Moci_ExcelsiorPhaseStats.endurance(2650f, 0f, 1250f, 0f)
                == Moci_ExcelsiorPhaseStats.endurance(2650f, 2650f, 1250f, 0f), "same power for both kinds");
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
        check(holdCannon(true, true, .93f, true, 2500f, 3, false), "rotary before rail");
        check(!holdCannon(true, false, .93f, true, 2500f, 3, false), "disabled rotary");
        check(!holdCannon(false, true, .93f, true, 900f, 1, true), "exposed armor");
        check(!holdCannon(true, true, .72f, false, 2500f, 3, false), "strong shields");
        check(!holdCannon(true, true, .95f, true, 0f, 0, true), "free discharge");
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
        check(Moci_ExcelsiorPhaseStats.payment(6000f, 5000f, .5f) == 625f, "phase drain");
        check(Moci_ExcelsiorPhaseStats.payment(12f, 5000f, .5f) == 12f, "no negative fuel");
        check(Moci_ExcelsiorPhaseStats.payment(0f, 5000f, 1f) == 0f, "never refill");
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

    public static void main(String[] args) throws Exception {
        tacticalDecisions();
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
                check(Moci_FluxShuntOnFireEffect.roundId(mg, i).equals(prefix + "_" + bands[i] / 100), "band ID");
            }
        }
        ShipAPI self = ship(0), ally = ship(0), foe = ship(1);
        float[] rotaryDamage = {8f, 13f, 19f, 25f, 32f, 38f};
        float[] costs = {0f, 2.5f, 5.5f, 8.5f, 12f, 15f};
        var modifier = new Moci_FluxShuntOnFireEffect.ShieldBreaker();
        for (int i = 0; i < bands.length; i++) {
            var band = Moci_ExcelsiorBand.at(i);
            float raw = rotaryDamage[i];
            check(Moci_FluxShuntOnFireEffect.dischargeCost(true, i, raw) == costs[i], "MG cost");
            check(Moci_FluxShuntOnFireEffect.dischargeCost(false, i, raw) == 26f * i, "rail cost");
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
