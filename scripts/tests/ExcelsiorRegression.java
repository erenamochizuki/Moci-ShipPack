package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.ArmorGridAPI;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.api.combat.EveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.listeners.CombatListenerManagerAPI;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.FluxTrackerAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipSystemSpecAPI;
import com.fs.starfarer.api.combat.StatBonus;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.plugins.ShipSystemStatsScript.State;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.DynamicStatsAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CollisionGridAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.CombatAssignmentType;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.ShotBehaviorSpecAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import data.hullmods.Moci_ExcelsiorReactor;
import data.shipsystems.scripts.phase.Moci_ExcelsiorPhaseStats;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipAIPlugin;
import com.fs.starfarer.api.combat.WeaponAPI;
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
import java.util.List;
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

    private static void proximityDefense() throws Exception {
        JSONObject params = new JSONObject().put("behavior", "PROXIMITY_FUSE").put("range", 35);
        ProjectileSpecAPI spec = mock(ProjectileSpecAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getBehaviorSpec" -> null;
            case "getBehaviorJSON" -> params;
            default -> throw new AssertionError(m);
        });
        DamagingProjectileAPI shot = mock(DamagingProjectileAPI.class, (o, m, a) -> {
            if (m.getName().equals("getProjectileSpec")) return spec;
            throw new AssertionError(m);
        });
        check(Moci_ExcelsiorThreats.proximityRound(shot), "custom ship proximity trigger");
        var behavior = mock(ShotBehaviorSpecAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getBehavorString" -> "PROXIMITY_FUSE";
            case "getParams" -> params;
            default -> throw new AssertionError(m);
        });
        var nativeSpec = mock(ProjectileSpecAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getBehaviorSpec" -> behavior;
            case "getBehaviorJSON" -> null;
            default -> throw new AssertionError(m);
        });
        var nativeShot = mock(DamagingProjectileAPI.class, (o, m, a) -> nativeSpec);
        check(Moci_ExcelsiorThreats.proximityRound(nativeShot), "behavior spec without raw JSON");
        params.put("range", 0).put("rangeVsFighters", 35);
        check(!Moci_ExcelsiorThreats.proximityRound(shot) && !Moci_ExcelsiorThreats.proximityRound(nativeShot),
                "fighter-only trigger is a direct hit against us");
        params.put("behavior", "OTHER").put("range", 35);
        check(!Moci_ExcelsiorThreats.proximityRound(shot), "range alone does not imply a fuse");
        check(!Moci_ExcelsiorThreats.proximityRound(mock(MissileAPI.class, (o, m, a) -> {
            throw new AssertionError(m);
        })), "guided weapons need a separate defense");

        var f = new Moci_ExcelsiorThreats();
        f.imminent = f.fuseIncoming = f.incoming = 350f;
        check(defend(f, 0, 7000, 0, false, true, true, true, true, false) == Response.NONE, "no roll for flak");
        check(defend(f, 1800, 5200, 0, false, true, true, false, false, false) == Response.PHASE, "phase vs flak");
        f.gain = f.interceptable = 350f;
        check(defend(f, 0, 7000, 2, true, true, true, false, false, false) == Response.SHUNT, "collect flak");
        f.blastPressure = true;
        check(defend(f, 0, 7000, 0, false, true, true, true, true, true) == Response.NONE, "no panic roll after explosion damage");
        check(defend(f, 1500, 5500, 0, false, true, true, true, true, true) == Response.PHASE, "phase after explosion damage");
        f.beams = 500f;
        check(defend(f, 0, 7000, 0, false, true, true, true, true, true) == Response.ROLL, "beam remains dangerous after an explosion");
        f.beams = 0f;
        f.blastPressure = false;
        f.fuseBypass = f.bypass = 350f;
        check(defend(f, 0, 7000, 0, false, true, false, false, false, false) == Response.NONE, "uncollectible flak");
        f.incoming += 60f;
        check(defend(f, 0, 7000, 0, false, true, false, false, false, false) == Response.NONE, "flak cannot inflate a light salvo");
        f.incoming += 200f;
        check(defend(f, 0, 7000, 0, false, true, false, false, false, false) == Response.ROLL, "roll for direct shot in mixed salvo");
        f.incoming = f.imminent = f.fuseIncoming = f.interceptable = f.gain = 115f;
        f.bypass = f.fuseBypass = 0f;
        f.reloadDelay = 2f;
        check(defend(f, 1500, 5500, 1, true, true, true, false, false, false) != Response.ROLL, "saving last shunt cannot force flak roll");
    }

    /** Run the registered combat plugin and damage listener against a pair of aligned hulls. */
    private static void phaseInterception() {
        var data = new HashMap<String, Object>();
        var plugins = new java.util.ArrayList<EveryFrameCombatPlugin>();
        var listeners = new java.util.ArrayList<DamageTakenModifier>();
        var manager = mock(CombatListenerManagerAPI.class, (o, m, a) -> {
            if (!"addListener".equals(m.getName())) throw new AssertionError(m);
            listeners.add((DamageTakenModifier) a[0]);
            return null;
        });
        class Hull {
            float flux = 100f, hard = 40f;
            boolean phased = true, alive = true;
            final ShipAPI ship;
            Hull(float x) {
                var custom = new HashMap<String, Object>();
                var edge = mock(BoundsAPI.SegmentAPI.class, (o, m, a) -> switch (m.getName()) {
                    case "getP1" -> new Vector2f(x, -5f);
                    case "getP2" -> new Vector2f(x, 5f);
                    default -> throw new AssertionError(m);
                });
                var bounds = mock(BoundsAPI.class, (o, m, a) -> switch (m.getName()) {
                    case "getSegments" -> List.of(edge);
                    case "update" -> null;
                    default -> throw new AssertionError(m);
                });
                var tracker = mock(FluxTrackerAPI.class, (o, m, a) -> switch (m.getName()) {
                    case "isOverloaded", "isVenting" -> false;
                    case "getCurrFlux" -> flux;
                    case "getMaxFlux" -> 1000f;
                    case "getFluxLevel" -> flux / 1000f;
                    case "setCurrFlux" -> { flux = (float) a[0]; yield null; }
                    case "increaseFlux" -> {
                        flux += (float) a[0];
                        if ((boolean) a[1]) hard += (float) a[0];
                        yield flux >= 1000f;
                    }
                    default -> throw new AssertionError(m);
                });
                ship = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
                    case "isAlive" -> alive;
                    case "isHulk" -> !alive;
                    case "isPhased" -> phased;
                    case "getOwner" -> 0;
                    case "getLocation" -> new Vector2f(x + 5f, 0f);
                    case "getVelocity" -> new Vector2f();
                    case "getFacing" -> 0f;
                    case "getCollisionRadius" -> 12f;
                    case "getExactBounds" -> bounds;
                    case "getFluxTracker" -> tracker;
                    case "getCustomData" -> custom;
                    case "setCustomData" -> custom.put((String) a[0], a[1]);
                    case "removeCustomData" -> custom.remove(a[0]);
                    default -> throw new AssertionError(m);
                });
            }
        }
        var front = new Hull(30f);
        var rear = new Hull(70f);
        var from = new Vector2f();
        var to = new Vector2f(100f, 0f);
        var modifier = new MutableStat(1f);
        var damage = mock(DamageAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getBaseDamage" -> 400f;
            case "getModifier" -> modifier;
            case "isDps" -> true;
            case "getDpsDuration" -> .1f;
            case "computeDamageDealt" -> 400f * (float) a[0];
            case "computeFluxDealt" -> 80f * (float) a[0];
            case "getType" -> DamageType.ENERGY;
            default -> throw new AssertionError(m);
        });
        var source = new ShipAPI[]{ship(1)};
        var beam = mock(BeamAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getFrom" -> from;
            case "getTo" -> to;
            case "getBrightness" -> .5f;
            case "getWidth" -> 5f;
            case "getSource" -> source[0];
            case "getDamage" -> damage;
            case "getFringeColor" -> java.awt.Color.CYAN;
            default -> throw new AssertionError(m);
        });
        boolean[] paused = {false};
        var engine = mock(CombatEngineAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getCustomData" -> data;
            case "getBeams" -> List.of(beam);
            case "getListenerManager" -> manager;
            case "addPlugin" -> plugins.add((EveryFrameCombatPlugin) a[0]);
            case "isPaused" -> paused[0];
            case "getPlayerShip", "addSmoothParticle" -> null;
            case "isEntityInPlay" -> true;
            default -> throw new AssertionError(m);
        });
        var previous = Global.getCombatEngine();
        Global.setCombatEngine(engine);
        try {
            var reactor = new Moci_ExcelsiorReactor();
            for (Hull hull : List.of(rear, front, front)) reactor.advanceInCombat(hull.ship, .01f);
            check(plugins.size() == 1 && listeners.size() == 1, "one interceptor per battle");
            Runnable tick = () -> plugins.get(0).advance(.25f, List.of());
            tick.run();
            check(to.x == 25f && front.flux == 150f && front.hard == 40f && rear.flux == 100f,
                    "first hull gains soft flux exactly once");
            var listener = new Moci_ExcelsiorReactor.ExcelsiorBeamSucc(front.ship);
            listener.modifyDamageTaken(beam, front.ship, damage, to, false);
            check(front.flux == 150f, "no duplicate hull bonus in phase");
            front.flux = 999f;
            to.x = 100f;
            tick.run();
            check(front.flux == 1000f && front.hard == 40f, "cap soft gain to free space");
            to.x = 100f;
            tick.run();
            check(to.x == 25f && rear.flux == 100f && front.flux == 1000f, "full hull still blocks");
            var guard = listeners.get(0);
            check(guard.modifyDamageTaken(beam, rear.ship, damage, new Vector2f(15f, 0), false) == null,
                    "do not protect targets ahead of contact");
            guard.modifyDamageTaken(beam, rear.ship, damage, new Vector2f(65f, 0), false);
            check(modifier.getModifiedValue() == 0f, "backstop protected even if damage resolves first");
            modifier.unmodify();
            front.phased = false;
            to.x = 100f;
            tick.run();
            check(to.x == 65f && rear.flux == 150f, "exit releases beam to next hull");
            to.x = 100f;
            paused[0] = true;
            tick.run();
            paused[0] = false;
            check(to.x == 100f && rear.flux == 150f, "pause freezes transfer");
            source[0] = ship(0);
            tick.run();
            check(to.x == 100f && rear.flux == 150f, "friendly beam passes");
            source[0] = ship(1);
            from.y = to.y = 9f;
            tick.run();
            check(to.x == 100f && rear.flux == 150f, "collision circle alone is insufficient");
            from.y = to.y = 0f;
            rear.alive = false;
            tick.run();
            check(to.x == 100f && rear.flux == 150f, "dead receiver removed");
            front.flux = 200f;
            listener.modifyDamageTaken(beam, front.ship, damage, to, true);
            check(front.flux == 200f, "shield hit gives no reactor gain");
            listener.modifyDamageTaken(beam, front.ship, damage, to, false);
            check(front.flux == 242f && front.hard == 82f, "unphased hit keeps damage plus quarter EMP as hard flux");
            front.flux = 990f;
            listener.modifyDamageTaken(beam, front.ship, damage, to, false);
            check(front.flux == 990f, "legacy 99 percent cutoff");
        } finally {
            Global.setCombatEngine(previous);
        }
    }

    private static void closeQuarters() {
        var sight = new StatBonus();
        var upkeep = new StatBonus();
        var cooldown = new StatBonus();
        var speed = new MutableStat(200f);
        var stats = mock(MutableShipStatsAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getSightRadiusMod" -> sight;
            case "getPhaseCloakUpkeepCostBonus" -> upkeep;
            case "getPhaseCloakCooldownBonus" -> cooldown;
            case "getMaxSpeed" -> speed;
            case "getVariant" -> null;
            default -> throw new AssertionError(m);
        });
        var maneuvers = new Moci_ExcelsiorManeuvers();
        var drive = new data.hullmods.Moci_PhaseDrive();
        for (int i = 0; i < 2; i++) {
            maneuvers.applyEffectsBeforeShipCreation(ShipAPI.HullSize.FRIGATE, stats, "maneuvers");
            drive.applyEffectsBeforeShipCreation(ShipAPI.HullSize.FRIGATE, stats, "drive");
        }
        check(sight.computeEffective(1500f) == 3500f, "flat sight bonus, applied once");
        check(cooldown.computeEffective(8f) == 6f, "existing phase cooldown");
        class Unit {
            final ShipAPI ship;
            final Vector2f pos;
            float radius;
            boolean phased, fighter, hulk, capital, visible = true, inPlay = true;
            Unit(int owner, float x) {
                pos = new Vector2f(x, 0f);
                ship = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
                    case "getOwner" -> owner;
                    case "getLocation" -> pos;
                    case "getCollisionRadius" -> radius;
                    case "getMutableStats" -> stats;
                    case "isAlive" -> !hulk;
                    case "isHulk" -> hulk;
                    case "isFighter" -> fighter;
                    case "isPhased" -> phased;
                    case "isCapital" -> capital;
                    case "isExpired" -> !inPlay;
                    case "isShuttlePod", "isStation", "isStationModule" -> false;
                    default -> throw new AssertionError(m);
                });
            }
        }
        var hero = new Unit(0, 0);
        var wing = new Unit(1, 10);
        wing.fighter = true;
        var wreck = new Unit(1, 20);
        wreck.hulk = true;
        var left = new Unit(1, 15);
        left.inPlay = false;
        var near = new Unit(1, 400);
        var far = new Unit(1, 600);
        var units = new java.util.ArrayList<>(List.of(hero, new Unit(0, 25), new Unit(100, 35),
                wing, wreck, left, far, near));
        var grid = mock(CollisionGridAPI.class, (o, m, a) -> {
            if (!m.getName().equals("getCheckIterator")) throw new AssertionError(m);
            return units.stream().map(u -> u.ship).iterator();
        });
        var fog = mock(FogOfWarAPI.class, (o, m, a) ->
                units.stream().anyMatch(u -> u.ship == a[0] && u.visible));
        boolean[] paused = {false};
        var engine = mock(CombatEngineAPI.class, (o, m, a) -> switch (m.getName()) {
            case "isPaused" -> paused[0];
            case "isEntityInPlay" -> units.stream().anyMatch(u -> u.ship == a[0] && u.inPlay);
            case "getShipGrid" -> grid;
            default -> throw new AssertionError(m);
        });
        var original = Global.getCombatEngine();
        try {
            Global.setCombatEngine(engine);
            hero.phased = true;
            for (int d : new int[]{400, 300, 200, 100, 0, 500}) {
                near.pos.x = d;
                drive.advanceInCombat(hero.ship, .016f);
                drive.advanceInCombat(hero.ship, .016f);
                float bonus = Math.max(0, 400 - d) / 800f;
                check(upkeep.computeEffective(-1250f) == -1250f * (1f - bonus), "negative upkeep at " + d);
                check(speed.getModifiedValue() == 200f * (1f + bonus), "phase speed at " + d);
            }
            near.pos.set(120f, 160f);
            far.pos.x = 300f;
            drive.advanceInCombat(hero.ship, .016f);
            check(speed.getModifiedValue() == 250f && upkeep.getMult() == .75f, "nearest edge, no stacking");
            hero.radius = 40f;
            near.radius = 160f;
            far.pos.x = 1200f;
            near.pos.set(600f, 0f);
            drive.advanceInCombat(hero.ship, .016f);
            check(speed.getModifiedValue() == 200f && upkeep.getMult() == 1f, "edge gap 400 gives zero bonus");
            near.pos.set(400f, 0f);
            drive.advanceInCombat(hero.ship, .016f);
            check(speed.getModifiedValue() == 250f && upkeep.getMult() == .75f, "edge gap 200 gives half bonus");
            near.pos.set(150f, 0f);
            drive.advanceInCombat(hero.ship, .016f);
            check(speed.getModifiedValue() == 300f && upkeep.getMult() == .5f, "overlapping collision radii cap at full bonus");
            hero.radius = 0f;
            near.radius = 0f;
            near.pos.set(120f, 160f);
            drive.advanceInCombat(hero.ship, .016f);
            paused[0] = true;
            near.pos.set(0, 0);
            drive.advanceInCombat(hero.ship, 0f);
            check(speed.getModifiedValue() == 250f, "paused");
            paused[0] = false;
            hero.phased = false;
            speed.modifyMult("other", 1.2f);
            upkeep.modifyMult("other", .8f);
            drive.advanceInCombat(hero.ship, .016f);
            check(Math.abs(speed.getModifiedValue() - 240f) < .001f && upkeep.getMult() == .8f,
                    "unphase clears only proximity modifiers");
            near.pos.x = 2500f;
            far.pos.x = 3100f;
            check(Moci_ExcelsiorThreats.smallEngagement(engine, hero.ship, fog) == near.ship,
                    "approach the nearer of two visible hulls, ignoring fighters");
            near.visible = false;
            check(Moci_ExcelsiorThreats.smallEngagement(engine, hero.ship, fog) == far.ship,
                    "never lock through fog");
            far.pos.x = 3201f;
            check(Moci_ExcelsiorThreats.smallEngagement(engine, hero.ship, fog) == null, "outside contact range");
            near.visible = true;
            near.capital = true;
            check(Moci_ExcelsiorThreats.smallEngagement(engine, hero.ship, fog) == null, "respect capitals");
            near.capital = false;
            far.pos.x = 2800f;
            units.add(new Unit(1, 3000));
            check(Moci_ExcelsiorThreats.smallEngagement(engine, hero.ship, fog) == null, "do not rush a formation");
        } finally {
            Global.setCombatEngine(original);
        }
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
        var json = new JSONObject().put("mociStopFlux", 100).put("mociStartFlux", 125);
        var spec = mock(ShipSystemSpecAPI.class, (o, m, a) -> json);
        var cloak = mock(ShipSystemAPI.class, (o, m, a) -> switch (m.getName()) {
            case "isOn", "isActive" -> true;
            case "getSpecAPI" -> spec;
            case "getFluxPerSecond" -> -1250f;
            case "getFluxPerUse" -> 0f;
            default -> throw new AssertionError(m.getName());
        });
        check(!Moci_ExcelsiorPhaseStats.hasStartFuel(cloak, 0f)
                && !Moci_ExcelsiorPhaseStats.hasStartFuel(cloak, 125f)
                && Moci_ExcelsiorPhaseStats.hasStartFuel(cloak, 126f), "blast fallback follows custom cloak fuel floor");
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
        var upkeep = new StatBonus();
        var stats = mock(MutableShipStatsAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getEntity" -> hull;
            case "getPhaseCloakUpkeepCostBonus" -> upkeep;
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
            // A final hullmod tick may precede the native cloak's unapply.
            upkeep.modifyMult("Moci_phasedrive_close", .5f);
            stats.getMaxSpeed().modifyMult("Moci_phasedrive_close", 1.5f);
            phase.apply(stats, "test", State.COOLDOWN, 0f);
            check(upkeep.getMult() == 1f && stats.getMaxSpeed().getMult() == 1f,
                    "close bonuses released on the exact unphase tick");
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

    private static void shuntBudget() {
        class Gun {
            boolean held;
            final WeaponAPI weapon;
            Gun(float cost) {
                weapon = mock(WeaponAPI.class, (o, m, a) -> switch (m.getName()) {
                    case "getFluxCostToFire" -> cost;
                    case "isDisabled", "isForceDisabled", "isDecorative", "usesAmmo" -> false;
                    case "isForceNoFireOneFrame" -> held;
                    case "getCooldownRemaining" -> 0f;
                    case "setForceNoFireOneFrame" -> { held = (boolean) a[0]; yield null; }
                    default -> throw new AssertionError(m);
                });
            }
        }
        var first = new Gun(1000f);
        var second = new Gun(1000f);
        var cannon = new Gun(0f);
        var stats = mock(MutableShipStatsAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getFluxCapacity" -> new MutableStat(5000f);
            case "getSystemRangeBonus" -> new StatBonus();
            default -> throw new AssertionError(m);
        });
        var ai = mock(ShipAIPlugin.class, (o, m, a) -> { throw new AssertionError(m); });
        var ship = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getAllWeapons" -> List.of(first.weapon, cannon.weapon, second.weapon);
            case "getLocation" -> new Vector2f(300f, 0f);
            case "getShipAI" -> ai;
            case "getOwner" -> 0;
            case "getCurrFlux" -> 6400f;
            case "getMaxFlux" -> 7000f;
            case "getMutableStats" -> stats;
            default -> throw new AssertionError(m);
        });
        Moci_ExcelsiorFireControl.reserveShunt(ship, 7000f - 5700f - 250f - 500f);
        check(first.held && second.held && !cannon.held, "protect a shunt from a concurrent AMSRM");
        first.held = second.held = false;
        Moci_ExcelsiorFireControl.reserveShunt(ship, 1200f);
        check(!first.held && second.held && !cannon.held, "two launchers share the same remaining room");
        first.held = second.held = false;
        Moci_ExcelsiorFireControl.reserveShunt(ship, 2100f);
        check(!first.held && !second.held && !cannon.held, "no blanket firing lock during a safe pulse");

        // Two real shunt values of 345 each: either fits, together they exceed the 600 left
        // after activation. Fail on any attempt to absorb, remove or draw even the first one.
        var owner = ship(1);
        var packets = List.of(shot(owner, "a", 5f, 180f), shot(owner, "b", -5f, 180f));
        int[] scans = {0};
        var grid = mock(CollisionGridAPI.class, (o, m, a) -> {
            if (!m.getName().equals("getCheckIterator")) throw new AssertionError(m);
            scans[0]++;
            return packets.iterator();
        });
        var engine = mock(CombatEngineAPI.class, (o, m, a) -> {
            if (m.getName().equals("getAllObjectGrid")) return grid;
            throw new AssertionError("unsafe pulse side effect: " + m);
        });
        var systemStats = mock(MutableShipStatsAPI.class, (o, m, a) -> {
            if (m.getName().equals("getEntity")) return ship;
            throw new AssertionError(m);
        });
        var previous = Global.getCombatEngine();
        try {
            Global.setCombatEngine(engine);
            check(Moci_ExcelsiorUtil.shuntTargets(ship, 300f).size() == 2, "both rounds eligible");
            var pulse = new Moci_PhaseShuntDriveStats();
            pulse.apply(systemStats, "shunt", State.IN, .1f);
            pulse.apply(systemStats, "shunt", State.ACTIVE, 1f);
            pulse.apply(systemStats, "shunt", State.OUT, .5f);
            check(scans[0] == 2, "rejected pulse never resamples in ACTIVE or plays a capture sound");
        } finally {
            Global.setCombatEngine(previous);
        }
    }

    private static void escapeAndFlank() {
        var field = new Moci_ExcelsiorThreats();
        field.pulseCost = 250f;
        field.gain = field.guided = 2250f;
        field.seekers = 3;
        check(!canCollect(field, 2482f, true), "include native system pulse cost");
        check(!Moci_ExcelsiorPurge.candidate(field, 2478f, true), "4522 + 250 + three Harpoons must not overload");
        check(!Moci_ExcelsiorPurge.candidate(field, 2500f, true), "emergency shunt needs headroom even at exact capacity");
        check(Moci_ExcelsiorPurge.candidate(field, 2700f, true), "clear affordable persistent homing threat");
        field.pursuit = 750f;
        check(defend(field, 5350f, 1650f, 0, false, false, true, false, false, false) == Response.PHASE,
                "seeker on curved path, no charges");
        check(defend(field, 120f, 6880f, 0, false, true, true, false, false, false) == Response.ROLL,
                "seeker on curved path, no fuel");
        field.pursuit = 0f;
        check(defend(field, 5000f, 2000f, 2, true, true, true, false, false, false) == Response.PHASE,
                "make space for a following pack instead of rolling too early");
        field.friendlyFire = true;
        check(!Moci_ExcelsiorPurge.candidate(field, 2700f, false), "no allied fire in emergency pulse");
        field.friendlyFire = false;
        field.residual = 750f;
        check(!Moci_ExcelsiorPurge.candidate(field, 2700f, false), "missile outside pulse");
        field.residual = 0f;
        field.beams = 3f;
        check(!Moci_ExcelsiorPurge.candidate(field, 2700f, false), "unsafe beam exposure");
        field.beams = 0f;
        field.seekers = 0;
        field.guided = 0f;
        field.interceptable = field.imminent = 1035f;
        check(!Moci_ExcelsiorPurge.candidate(field, 2700f, true), "roll beats last-resort shunt for straight shots");
        check(Moci_ExcelsiorPurge.candidate(field, 2700f, false), "unavoidable affordable point blank volley");
        check(!Moci_ExcelsiorPurge.candidate(field, 2482f, false), "no deliberate overload on a straight volley");
        check(Moci_PhaseShuntDriveStats.fitsAutoShunt(2322f, 2250f), "minimum residual room after native fee");
        check(!Moci_PhaseShuntDriveStats.fitsAutoShunt(2321f, 2250f), "reject even one point below reserve");
        check(!Moci_PhaseShuntDriveStats.fitsAutoShunt(2000f, Float.NaN), "invalid shunt value");
        check(!Moci_PhaseShuntDriveStats.fitsAutoShunt(550f, 1000f), "launcher conflicts with incoming shot");
        check(Moci_PhaseShuntDriveStats.fitsAutoShunt(2100f, 1000f), "affordable simultaneous shot");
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

    private static void checkHighlightSpacing(String fmt) {
        for (int pos = 0; (pos = fmt.indexOf("%s", pos)) >= 0; pos += 2) {
            check(pos == 0 || fmt.charAt(pos - 1) == ' ', "missing leading space before %s: " + fmt);
            check(pos + 2 == fmt.length() || fmt.charAt(pos + 2) == ' ', "missing trailing space after %s: " + fmt);
        }
    }

    private static String postDescription(com.fs.starfarer.api.combat.BaseHullMod effect) {
        StringBuilder out = new StringBuilder();
        SettingsAPI original = Global.getSettings();
        SettingsAPI fakeSettings = mock(SettingsAPI.class, (o, m, a) -> {
            Class<?> ret = m.getReturnType();
            if (ret == java.awt.Color.class) return java.awt.Color.WHITE;
            if (ret == float.class) return 0f;
            if (ret == double.class) return 0d;
            if (ret == int.class) return 0;
            if (ret == long.class) return 0L;
            if (ret == boolean.class) return false;
            if (ret == String.class) return "";
            return null;
        });
        TooltipMakerAPI tip = mock(TooltipMakerAPI.class, (o, m, a) -> {
            if ("addSectionHeading".equals(m.getName())) {
                out.append('[').append(a[0]).append("]\n");
            } else if ("beginTable".equals(m.getName())) {
                Object[] cols = (Object[]) a[a.length - 1];
                out.append("[TABLE:");
                for (int i = 0; i + 1 < cols.length; i += 2) out.append(cols[i]).append('|');
                out.append("]\n");
            } else if ("addRow".equals(m.getName())) {
                Object[] cells = (Object[]) a[0];
                for (Object cell : cells) {
                    if (cell instanceof String s) out.append(s).append('|');
                }
                out.append('\n');
            } else if ("addPara".equals(m.getName())) {
                String fmt = (String) a[0];
                Object last = a[a.length - 1];
                if (last instanceof String[] hl) {
                    checkHighlightSpacing(fmt);
                    for (String token : hl) check(!token.contains(" "), "highlight token must not wrap: " + token);
                    if (a.length == 4 && a[2] instanceof java.awt.Color[] colors) {
                        check(colors.length == hl.length, "highlight color count mismatch: " + fmt);
                    }
                    out.append(String.format(fmt, (Object[]) hl)).append('\n');
                } else {
                    out.append(fmt).append('\n');
                }
            }
            return null;
        });
        try {
            Global.setSettings(fakeSettings);
            effect.addPostDescriptionSection(tip, ShipAPI.HullSize.FRIGATE, null, 360f, true);
        } finally {
            Global.setSettings(original);
        }
        String text = out.toString();
        check(!text.contains("null") && !text.contains("%s"), "post desc: " + text);
        return text;
    }

    private static void tooltip(com.fs.starfarer.api.combat.BaseHullMod effect, String format, String expected) {
        check("<Tooltip created in script>".equals(format), "scripted tooltip marker expected: " + format);
        check(!effect.shouldAddDescriptionToTooltip(ShipAPI.HullSize.FRIGATE, null, true),
                "must suppress CSV placeholder: " + effect.getClass().getSimpleName());
        String post = postDescription(effect);
        check(!post.contains("（") && !post.contains("）"), "use ASCII parentheses: " + post);
        if (effect instanceof Moci_ExcelsiorManeuvers) {
            check(post.contains("2000 点")
                    && post.contains("[特殊效果]")
                    && post.contains("# 提供 2 个特殊的 子系统")
                    && post.contains("[TABLE:机动|持续|冷却|特性|]")
                    && post.contains("桶滚|1秒|6秒|无视碰撞体积|")
                    && post.contains("响尾蛇机动|1.25秒|5秒|快速掉头180°|")
                    && post.contains("# 响尾蛇机动 期间 无法开火"),
                    "maneuver post section: " + post);
        } else if (effect instanceof Moci_ExcelsiorReactor) {
            check(post.contains("200%") && post.contains("50%")
                    && post.contains("[特殊效果]")
                    && post.contains("# 舰船被 光束 命中会提高 硬幅能")
                    && post.contains("# 处于 相位 状态时，会吸收 光束 并转换为 软幅能")
                    && post.contains("[击杀激励]")
                    && post.contains("[TABLE:舰船级别|峰值|战备(CR)|弹药回复|]")
                    && post.contains("护卫舰|+10秒|+2%|20%|")
                    && post.contains("主力舰|+30秒|+6%|80%|")
                    && post.contains("# 触发击杀激励期间 幅能等级 将临时 +1 ，最高 +2"),
                    "reactor post section: " + post);
        } else if (effect instanceof data.hullmods.Moci_PhaseDrive) {
            check(post.contains("25%") && post.contains("[特殊效果]")
                    && post.contains("# 处于敌舰 400 范围内时，根据与敌舰的距离")
                    && post.contains("最高降低 50%") && post.contains("最高提高 50%")
                    && post.contains("# 不兼容 自适应相位线圈"),
                    "phase drive post section: " + post);
        }
        check(post.contains(expected), "refit: " + post);
    }

    private static com.fs.starfarer.api.combat.WeaponAPI mockAmmoWeapon(
            int[] ammo, int currentMax, int defaultMax, boolean usesAmmo, boolean decorative) {
        com.fs.starfarer.api.loading.WeaponSpecAPI spec = mock(com.fs.starfarer.api.loading.WeaponSpecAPI.class,
                (o, m, a) -> "getMaxAmmo".equals(m.getName()) ? defaultMax : null);
        return mock(com.fs.starfarer.api.combat.WeaponAPI.class, (o, m, a) -> switch (m.getName()) {
            case "isDecorative" -> decorative;
            case "usesAmmo" -> usesAmmo;
            case "getMaxAmmo" -> currentMax;
            case "getAmmo" -> ammo[0];
            case "setAmmo" -> { ammo[0] = (Integer) a[0]; yield null; }
            case "getOriginalSpec", "getSpec" -> spec;
            default -> throw new AssertionError(m.getName());
        });
    }

    private static void momentumEnabled() {
        check(Moci_ExcelsiorMomentum.ENABLE_KILL_RECOVERY && Moci_ExcelsiorMomentum.ENABLE_KILL_OVERDRIVE
                && Moci_ExcelsiorMomentum.ENABLE_KILL_AMMO,
                "all kill reward switches enabled");
        Map<String, Object> selfData = new HashMap<>();
        java.util.List<Object> selfListeners = new java.util.ArrayList<>();
        java.util.List<Object> enemyListeners = new java.util.ArrayList<>();
        StatBonus peakStat = new StatBonus();
        peakStat.modifyMult("hardened", 1.5f);
        MutableShipStatsAPI stats = mock(MutableShipStatsAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getPeakCRDuration" -> peakStat;
            default -> throw new AssertionError(m.getName());
        });
        com.fs.starfarer.api.combat.ShipHullSpecAPI hullSpec = mock(com.fs.starfarer.api.combat.ShipHullSpecAPI.class,
                (o, m, a) -> "getNoCRLossTime".equals(m.getName()) ? 100f : null);
        int[] smallRack = {0};   // default 1, expanded max 2 -> min +1 per kill
        int[] bigRack = {2};     // default 10, expanded max 20 -> +2/+4/+6/+8 by hull size
        int[] noAmmo = {0};
        int[] decor = {0};
        java.util.List<com.fs.starfarer.api.combat.WeaponAPI> weapons = java.util.List.of(
                mockAmmoWeapon(smallRack, 2, 1, true, false),
                mockAmmoWeapon(bigRack, 20, 10, true, false),
                mockAmmoWeapon(noAmmo, 0, 0, false, false),
                mockAmmoWeapon(decor, 5, 5, true, true)
        );
        float[] cr = {.70f};
        float[] elapsed = {50f};
        ShipAPI self = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
            case "getCustomData" -> selfData;
            case "setCustomData" -> { selfData.put((String) a[0], a[1]); yield null; }
            case "addListener" -> { selfListeners.add(a[0]); yield null; }
            case "isAlive" -> true;
            case "getOwner" -> 0;
            case "getMutableStats" -> stats;
            case "getHullSpec" -> hullSpec;
            case "getTimeDeployedForCRReduction" -> elapsed[0];
            case "getCurrentCR" -> cr[0];
            case "setCurrentCR" -> { cr[0] = (Float) a[0]; yield null; }
            case "getAllWeapons" -> weapons;
            default -> throw new AssertionError(m.getName());
        });
        boolean[] enemyAlive = {true};
        ShipAPI enemy = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
            case "isAlive" -> enemyAlive[0];
            case "getOwner" -> 1;
            case "isFighter", "isDrone", "isShuttlePod", "isStationModule", "isPiece" -> false;
            case "getHullSize" -> ShipAPI.HullSize.CRUISER;
            case "hasListenerOfClass" -> enemyListeners.stream().anyMatch(((Class<?>) a[0])::isInstance);
            case "addListener" -> { enemyListeners.add(a[0]); yield null; }
            default -> throw new AssertionError(m.getName());
        });
        float[] now = {10f};
        CombatEngineAPI engine = mock(CombatEngineAPI.class, (o, m, a) -> switch (m.getName()) {
            case "isEntityInPlay" -> a[0] == self;
            case "getTotalElapsedTime" -> now[0];
            default -> throw new AssertionError(m.getName());
        });
        CombatEngineAPI previous = Global.getCombatEngine();
        try {
            Global.setCombatEngine(engine);
            Moci_ExcelsiorMomentum.install(self);
            check(selfListeners.size() == 1 && selfListeners.get(0) instanceof Moci_ExcelsiorMomentum, "installed");
            var momentum = (Moci_ExcelsiorMomentum) selfListeners.get(0);
            momentum.modifyDamageDealt(null, enemy, null, null, false);
            check(enemyListeners.size() == 1 && enemyListeners.get(0) instanceof DamageListener, "receipt attached");
            enemyAlive[0] = false;
            ApplyDamageResultAPI result = mock(ApplyDamageResultAPI.class, (o, m, a) ->
                    "getDamageToHull".equals(m.getName()) ? 100f : 0f);
            ((DamageListener) enemyListeners.get(0)).reportDamageApplied(self, enemy, result);
            // Cruiser kill = 20s peak + 4% CR + 60% default ammo (+1 min / +6) + 1 stack overdrive (until t=30).
            check(Math.abs(peakStat.computeEffective(100f) - 170f) < .01f, "peak recovery accounts for mult");
            check(Math.abs(cr[0] - .74f) < .0001f, "CR recovery +4%");
            check(smallRack[0] == 1 && bigRack[0] == 8 && noAmmo[0] == 0 && decor[0] == 0,
                    "cruiser ammo recovery: " + smallRack[0] + "/" + bigRack[0]);
            check(Moci_ExcelsiorMomentum.bonus(self) == 1, "single stack");
            check(Moci_ExcelsiorMomentum.firingTier(self, 2) == 3 && Moci_ExcelsiorMomentum.costTier(self, 2) == 2,
                    "1 stack mid tier");
            check(Moci_ExcelsiorMomentum.firingTier(self, 4) == 5 && Moci_ExcelsiorMomentum.costTier(self, 4) == 4,
                    "1 stack tier 4 elevates to 5 at original cost");
            check(Moci_ExcelsiorMomentum.firingTier(self, 5) == 5 && Moci_ExcelsiorMomentum.costTier(self, 5) == 4,
                    "1 stack tier 5 reduces cost by 1");
            // Follow-up frigate kill at t=12 (+10s -> t=22) overlaps for 2 stacks during [12, 22), then 1 stack [22, 30).
            java.util.List<Object> frigateListeners = new java.util.ArrayList<>();
            boolean[] frigateAlive = {true};
            ShipAPI frigate = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
                case "isAlive" -> frigateAlive[0];
                case "getOwner" -> 1;
                case "isFighter", "isDrone", "isShuttlePod", "isStationModule", "isPiece" -> false;
                case "getHullSize" -> ShipAPI.HullSize.FRIGATE;
                case "hasListenerOfClass" -> frigateListeners.stream().anyMatch(((Class<?>) a[0])::isInstance);
                case "addListener" -> { frigateListeners.add(a[0]); yield null; }
                default -> throw new AssertionError(m.getName());
            });
            now[0] = 12f;
            momentum.modifyDamageDealt(null, frigate, null, null, false);
            frigateAlive[0] = false;
            ((DamageListener) frigateListeners.get(0)).reportDamageApplied(self, frigate, result);
            // Frigate kill = 20% default ammo -> smallRack +1 (min 1, reaches max 2), bigRack +2 (8 -> 10).
            check(smallRack[0] == 2 && bigRack[0] == 10, "frigate ammo recovery: " + smallRack[0] + "/" + bigRack[0]);
            check(Moci_ExcelsiorMomentum.bonus(self) == 2, "overlapping kills stack to 2");
            check(Moci_ExcelsiorMomentum.firingTier(self, 1) == 3 && Moci_ExcelsiorMomentum.costTier(self, 1) == 1,
                    "2 stacks tier 1 -> fire 3, cost 1");
            check(Moci_ExcelsiorMomentum.firingTier(self, 3) == 5 && Moci_ExcelsiorMomentum.costTier(self, 3) == 3,
                    "2 stacks tier 3 -> fire 5, cost 3");
            check(Moci_ExcelsiorMomentum.firingTier(self, 4) == 5 && Moci_ExcelsiorMomentum.costTier(self, 4) == 3,
                    "2 stacks tier 4 -> fire 5, cost 3 (-1 cost)");
            check(Moci_ExcelsiorMomentum.firingTier(self, 5) == 5 && Moci_ExcelsiorMomentum.costTier(self, 5) == 3,
                    "2 stacks tier 5 -> fire 5, cost 3 (-2 cost)");
            // Third overlapping kill caps at 2 stacks and refreshes the shorter slot (t=22 -> t=24).
            java.util.List<Object> thirdListeners = new java.util.ArrayList<>();
            boolean[] thirdAlive = {true};
            ShipAPI third = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
                case "isAlive" -> thirdAlive[0];
                case "getOwner" -> 1;
                case "isFighter", "isDrone", "isShuttlePod", "isStationModule", "isPiece" -> false;
                case "getHullSize" -> ShipAPI.HullSize.FRIGATE;
                case "hasListenerOfClass" -> thirdListeners.stream().anyMatch(((Class<?>) a[0])::isInstance);
                case "addListener" -> { thirdListeners.add(a[0]); yield null; }
                default -> throw new AssertionError(m.getName());
            });
            now[0] = 14f;
            momentum.modifyDamageDealt(null, third, null, null, false);
            thirdAlive[0] = false;
            ((DamageListener) thirdListeners.get(0)).reportDamageApplied(self, third, result);
            check(Moci_ExcelsiorMomentum.bonus(self) == 2, "stacks capped at 2");
            now[0] = 23f;
            check(Moci_ExcelsiorMomentum.bonus(self) == 2, "shorter slot extended to t=24");
            now[0] = 25f;
            check(Moci_ExcelsiorMomentum.bonus(self) == 1, "falls back to 1 stack after shorter slot expires");
            check(Moci_ExcelsiorMomentum.firingTier(self, 5) == 5 && Moci_ExcelsiorMomentum.costTier(self, 5) == 4,
                    "1 stack remaining still reduces tier 5 cost by 1");
            now[0] = 31f;
            check(Moci_ExcelsiorMomentum.bonus(self) == 0, "all stacks expire after longer timer");
            check(Moci_ExcelsiorMomentum.firingTier(self, 5) == 5 && Moci_ExcelsiorMomentum.costTier(self, 5) == 5,
                    "no discount after expiry");
            // CR recovery can stack above 100% and caps at 200%; capital kill grants 80% default ammo (+8 -> 20 max).
            cr[0] = 1.98f;
            bigRack[0] = 15;
            java.util.List<Object> capListeners = new java.util.ArrayList<>();
            boolean[] capAlive = {true};
            ShipAPI cap = mock(ShipAPI.class, (o, m, a) -> switch (m.getName()) {
                case "isAlive" -> capAlive[0];
                case "getOwner" -> 1;
                case "isFighter", "isDrone", "isShuttlePod", "isStationModule", "isPiece" -> false;
                case "getHullSize" -> ShipAPI.HullSize.CAPITAL_SHIP;
                case "hasListenerOfClass" -> capListeners.stream().anyMatch(((Class<?>) a[0])::isInstance);
                case "addListener" -> { capListeners.add(a[0]); yield null; }
                default -> throw new AssertionError(m.getName());
            });
            momentum.modifyDamageDealt(null, cap, null, null, false);
            capAlive[0] = false;
            ((DamageListener) capListeners.get(0)).reportDamageApplied(self, cap, result);
            check(Math.abs(cr[0] - 2f) < .0001f, "CR caps at 200%: " + cr[0]);
            check(bigRack[0] == 20, "capital ammo capped at current max: " + bigRack[0]);
        } finally {
            Global.setCombatEngine(previous);
        }
    }

    public static void main(String[] args) throws Exception {
        tooltip(new Moci_ExcelsiorManeuvers(), args[1], "2000 点");
        tooltip(new Moci_ExcelsiorReactor(), args[2], "200%");
        tooltip(new Moci_ExcelsiorReactor(), args[2], "EMP 与 光束 伤害降低 50%");
        tooltip(new data.hullmods.Moci_PhaseDrive(), args[3], "25%");
        check(Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.FIGHTER) == 0, "no fighter reward");
        check(Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.FRIGATE) == 10
                && Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.DESTROYER) == 15
                && Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.CRUISER) == 20
                && Moci_ExcelsiorMomentum.seconds(ShipAPI.HullSize.CAPITAL_SHIP) == 30, "reward durations");
        check(Moci_ExcelsiorMomentum.ammoPercent(ShipAPI.HullSize.FIGHTER) == 0
                && Moci_ExcelsiorMomentum.ammoPercent(ShipAPI.HullSize.FRIGATE) == 20
                && Moci_ExcelsiorMomentum.ammoPercent(ShipAPI.HullSize.DESTROYER) == 40
                && Moci_ExcelsiorMomentum.ammoPercent(ShipAPI.HullSize.CRUISER) == 60
                && Moci_ExcelsiorMomentum.ammoPercent(ShipAPI.HullSize.CAPITAL_SHIP) == 80, "ammo recovery percents");
        if (!Moci_ExcelsiorMomentum.ENABLE_KILL_RECOVERY && !Moci_ExcelsiorMomentum.ENABLE_KILL_OVERDRIVE
                && !Moci_ExcelsiorMomentum.ENABLE_KILL_AMMO) {
            var idle = mock(ShipAPI.class, (o, m, a) -> { throw new AssertionError("disabled rewards: " + m); });
            Moci_ExcelsiorMomentum.install(idle);
            for (int i = 0; i < 6; i++) check(Moci_ExcelsiorMomentum.firingTier(idle, i) == i, "default firing tier");
        } else {
            momentumEnabled();
        }
        coverageGap();
        dischargeSpecs();
        repairs();
        cruiseBank();
        proximityDefense();
        phaseInterception();
        closeQuarters();
        tacticalDecisions();
        fireControl();
        boostAndFuel();
        shuntBudget();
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
        float split = Moci_ExcelsiorPose.TURN_COMPLETE;
        for (int i = 0; i < 33; i++) {
            var frame = Moci_ExcelsiorPose.flipAt((i + .5f) * split / 33f);
            check(frame == (i < 17 ? Moci_ExcelsiorPose.Clip.COBRA.frames[i]
                    : Moci_ExcelsiorPose.Clip.PITCH.frames[i - 17]), "pitch sequence " + i);
            check(frame.bounds != null && frame.cosRoll == (i < 17 ? 1f : -1f), "pitch silhouette " + i);
        }
        check(Moci_ExcelsiorPose.flipAt(split).index == 24, "roll starts inverted");
        check(Moci_ExcelsiorPose.flipAt(Math.nextDown(split)).cosPitch > .999f, "aft heading before roll");
        for (int i = 0; i < 24; i++) {
            var frame = Moci_ExcelsiorPose.flipAt(split + (i + .5f) * (1f - split) / 24f);
            check(frame == Moci_ExcelsiorPose.Clip.ROLL.frames[24 + i]
                    && frame.bounds != null, "solid recovery roll " + i);
        }
        check(Moci_ExcelsiorPose.flipAt(1f).index == 47, "recovery ends adjacent to idle");
        String[] slots = {"WS0001", "WS0002", "WS0006", "WS0005"};
        for (int i = 0; i < slots.length; i++) check(Moci_ExcelsiorPose.port(slots[i]) == 2 * i, slots[i]);
        check(Moci_ExcelsiorPose.port("blah") < 0, "fake weapon");
        check((Moci_ExcelsiorBand.ARC.color(false).getRGB() & 0xffffff) == 0xa46fff, "violet rail");
        check((Moci_ExcelsiorBand.SURGE.color(false).getRGB() & 0xffffff) == 0xff3e5f, "rose rail");
        check((Moci_ExcelsiorBand.SURGE.core(false).getRGB() & 0xffffff) == 0xffcbd4, "rose core");
        check((Moci_ExcelsiorBand.SURGE.tail(false).getRGB() & 0xffffff) == 0xcd1949, "rose trail");
        check((Moci_ExcelsiorBand.SURGE.color(true).getRGB() & 0xffffff) == 0xff1810, "rotary unchanged");
        int[] bands = {0, 400, 1200, 2400, 4000, 6000};
        float[] lengths = {173.6f, 241.28f, 308.96f, 376.64f, 444.32f, 512f};
        float[] ripples = {0f, 0f, 0f, .5f, .75f, 1f};
        for (int i = 0; i < bands.length; i++) {
            var rail = Moci_ExcelsiorBand.at(i);
            float speed = 1000f + 120f * i;
            for (float v : new float[]{speed, speed * 1.25f, 0f}) {
                float distance = rail.cannonTrailLife(v) * (v > 0f ? v : speed);
                check(Math.abs(distance - lengths[i]) < .001f, "rail trail distance " + i);
            }
            check(rail.cannonDistortionScale() == ripples[i], "Mjolnir flight ripple " + i);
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
            check(Math.abs(band.armorDamage() - (5f + 2f * i)) < .001f, "rotary armor damage");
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
