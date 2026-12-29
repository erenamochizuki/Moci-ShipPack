package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_NoDefense;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect_shield_arm_keepdef;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BiFunction;
import org.lwjgl.util.vector.Vector2f;
import xi.arsenal.AdaptiveShieldGuard.Intercept;
import xi.arsenal.AdaptiveShieldGuard.JointRange;
import xi.arsenal.AdaptiveShieldGuard.Motion;
import xi.arsenal.AdaptiveShieldGuard.Threat;

/** JDK 17 offline checks. The combat mod itself uses no reflection or test hooks. */
public final class ShieldGuardRegression {
    private static int checks;

    private static void check(boolean ok, String label) {
        checks++;
        if (!ok) throw new AssertionError(label);
    }

    private static <T> T fake(Class<T> type, BiFunction<String,Object[],Object> f) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) ->
            switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "toString" -> type.getSimpleName();
                default -> f.apply(method.getName(), args);
            }));
    }

    private static final class Gun {
        final WeaponAPI weapon;
        final Vector2f point = new Vector2f(-500,0);
        boolean disabled, decorative, firing;
        ShipAPI parent;
        int ranges;
        float angle, charge, range = 1000;
        Gun(String slotId) {
            WeaponSlotAPI slot = fake(WeaponSlotAPI.class,(m,a) -> switch (m) {
                case "getId" -> slotId;
                default -> throw new AssertionError(m);
            });
            weapon = fake(WeaponAPI.class,(m,a) -> switch (m) {
                case "getSlot" -> slot;
                case "getShip" -> parent;
                case "getAnimation" -> null;
                case "getId" -> "gun";
                case "getLocation" -> point;
                case "isDisabled" -> disabled;
                case "isFiring" -> firing;
                case "isDecorative" -> decorative;
                case "getCurrAngle" -> angle;
                case "getRange" -> { ranges++; yield range; }
                case "getChargeLevel" -> charge;
                case "setCurrAngle" -> { angle = (float)a[0]; yield null; }
                default -> throw new AssertionError(m);
            });
        }
    }

    private static final class Unit {
        final Vector2f pos = new Vector2f();
        final Vector2f speed = new Vector2f();
        final List<WeaponAPI> weapons = new ArrayList<>();
        final Map<String,Object> data = new HashMap<>();
        final List<ShipAPI> modules = new ArrayList<>();
        boolean energyShield;
        final ShieldAPI shield = fake(ShieldAPI.class, (m,a) -> switch (m) {
            case "isOn" -> energyShield;
            default -> throw new AssertionError(m);
        });
        WeaponGroupAPI selected;
        final ShipAPI ship;
        int lists;
        boolean live = true;
        float radius = 40f;
        ShipVariantAPI variant;
        Unit(int owner, String id) {
            ship = fake(ShipAPI.class,(m,a) -> switch (m) {
                case "getLocation" -> pos;
                case "getChildModulesCopy" -> List.copyOf(modules);
                case "getSelectedGroupAPI" -> selected;
                case "getCustomData" -> data;
                case "getShield" -> shield;
                case "getVelocity" -> speed;
                case "getHullSpec" -> null;
                case "getVariant" -> variant;
                case "getOwner" -> owner;
                case "getId" -> id;
                case "getFacing" -> 0f;
                case "getCollisionRadius" -> radius;
                case "isHulk" -> false;
                case "isAlive" -> live;
                case "getAllWeapons" -> { lists++; yield List.copyOf(weapons); }
                default -> throw new AssertionError(m);
            });
        }
    }

    private static final class Battle {
        final Map<String,Object> data = new HashMap<>();
        final List<Object> contacts = new ArrayList<>();
        final List<ShipAPI> ships = new ArrayList<>();
        final List<DamagingProjectileAPI> shots = new ArrayList<>();
        final List<MissileAPI> missiles = new ArrayList<>();
        boolean paused, fallback;
        private final CollisionGridAPI grid = fake(CollisionGridAPI.class,(m,a) -> switch (m) {
            case "getCheckIterator" -> {
                check((float)a[1] == 5200f && (float)a[2] == 5200f, "original grid footprint");
                yield contacts.iterator();
            }
            default -> throw new AssertionError(m);
        });
        final CombatEngineAPI engine = fake(CombatEngineAPI.class,(m,a) -> switch (m) {
            case "getCustomData" -> data;
            case "getShips" -> ships;
            case "getProjectiles" -> shots;
            case "getMissiles" -> missiles;
            case "getAllObjectGrid" -> fallback ? null : grid;
            case "isPaused" -> paused;
            case "isCombatOver" -> false;
            case "isEntityInPlay" -> ships.contains(a[0]);
            default -> throw new AssertionError(m);
        });
    }

    private static MissileAPI shot(Vector2f p, Vector2f v, float damage) {
        return fake(MissileAPI.class,(m,a) -> switch (m) {
            case "getOwner" -> 1;
            case "isFading","didDamage" -> false;
            case "getCollisionClass" -> CollisionClass.MISSILE_FF;
            case "getLocation" -> p;
            case "getVelocity" -> v;
            case "getCollisionRadius" -> 0f;
            case "getDamageAmount" -> damage;
            case "getProjectileSpecId" -> "test";
            default -> throw new AssertionError(m);
        });
    }

    private static void geometry() {
        Motion own = new Motion(0,0,0,0,40);
        Random random = new Random(301);
        for (int i = 0; i < 10000; i++) {
            double x = random.nextDouble()*2000 - 1000, y = random.nextDouble()*2000 - 1000;
            double a = random.nextDouble()*360, range = random.nextDouble()*1600;
            double rad = Math.toRadians(a), fwd = -x*Math.cos(rad) - y*Math.sin(rad);
            boolean expected = fwd > 0 && fwd <= range + 40 && Math.abs(-x*Math.sin(rad)+y*Math.cos(rad)) <= 52;
            check(expected == AdaptiveShieldGuard.aimedAt(own,x,y,a,range), "native aim test");
        }
        check(AdaptiveShieldGuard.aimedAt(own,-300,52,0,260), "closed distance and lateral boundaries");
        check(!AdaptiveShieldGuard.aimedAt(own,-300,52,0,Math.nextDown(260d)), "out of range");
        check(!AdaptiveShieldGuard.aimedAt(own,-300,Math.nextUp(52d),0,260), "outside lateral limit");
        check(!AdaptiveShieldGuard.aimedAt(own,-300,0,0,Double.NaN), "invalid range");
        Intercept hit = AdaptiveShieldGuard.predict(own,new Threat("a",600,0,-500,0,0,100),1.2,8);
        check(hit!=null && hit.angle()==0 && hit.seconds()==1.104, "entry time, not time of closest approach");
        check(AdaptiveShieldGuard.predict(own,new Threat("b",600,0,500,0,0,100),1.2,8)==null,"moving away");
        check(AdaptiveShieldGuard.predict(own,new Threat("c",600,49,-500,0,0,100),1.2,8)==null,"miss");
        check(AdaptiveShieldGuard.predict(own,new Threat("d",649,0,-500,0,0,100),1.2,8)==null,"outside horizon");
        JointRange joint = new JointRange(-45,45);
        check(!Float.isFinite(AdaptiveShieldGuard.jointTarget(250,30,45,joint)), "reject unreachable angle");
        check(AdaptiveShieldGuard.guardStep(0,-50,false,30,11,joint)==-34,"fence before first step");
        check(AdaptiveShieldGuard.guardStep(-34,-50,true,30,11,joint)==-23,"active motor retains progress");
    }

    private static void battle(Battle b) {
        Global.setCombatEngine(b.engine);
        Moci_CombatBus.begin(b.engine);
        ShieldGuardManager manager = ShieldGuardManager.get(b.engine);
        check(manager == ShieldGuardManager.get(b.engine) && Moci_CombatBus.registeredCount()==1, "one manager");
        Unit one = new Unit(0,"A"), two = new Unit(0,"B"), enemy = new Unit(1,"Z");
        b.ships.addAll(List.of(one.ship,two.ship,enemy.ship));
        b.contacts.addAll(b.ships);
        JointRange all = new JointRange(-179,180);
        Gun gun = new Gun("FIRST");
        enemy.weapons.add(gun.weapon);
        gun.firing = true;
        gun.angle = 90f;
        check(manager.choose(one.ship,0,all,null).best()==null && gun.ranges==0, "reject before expensive getRange");
        gun.angle = 0;
        Intercept target = manager.choose(one.ship,0,all,null).best();
        check(target!=null && target.id().equals("aim:Z:FIRST"), "hostile firing");
        check(manager.choose(two.ship,0,all,null).best().equals(target) && enemy.lists==1, "shared enemy index");
        gun.range = 100;
        check(manager.choose(two.ship,0,all,null).best()==null,"read dynamic range");
        gun.range = 1200;
        gun.disabled = true;
        check(manager.choose(two.ship,0,all,null).best()==null, "live damage");
        gun.disabled = false;
        gun.firing = false;
        gun.charge = .02f;
        check(manager.choose(two.ship,0,all,null).best()==null, "charge boundary");
        gun.charge = .021f;
        check(manager.choose(two.ship,0,all,null).best()!=null, "charging");
        gun.point.y = 200;
        check(manager.choose(two.ship,0,all,null).best()==null, "live mount position");
        gun.point.y = 0;
        b.paused = true;
        Moci_CombatBus.advanceAll(1,List.of());
        check(enemy.lists==1, "paused cache");
        b.paused = false;
        Moci_CombatBus.advanceAll(.6f,List.of());
        check(enemy.lists==2, "shared periodic rebind");
        enemy.variant = fake(ShipVariantAPI.class, (m,a) -> { throw new AssertionError(m); });
        enemy.weapons.clear();
        check(manager.choose(one.ship,0,all,null).best()==null && enemy.lists==3, "variant refresh");
        Gun follow = new Gun("ARM_L_FOLLOW"), cover = new Gun("SHIELD_L_COVER");
        cover.decorative = true;
        one.weapons.addAll(List.of(follow.weapon,cover.weapon));
        var arm = manager.loadout(one.ship);
        check(arm.blockingAction()==null, "idle");
        follow.firing = true;
        check(arm.blockingAction()!=null, "native hand action wins");
        arm.aimLinks(57);
        check(follow.angle==57 && cover.angle==57, "linked parts");

        enemy.pos.set(1080,0);
        check(!ShieldGuardManager.hasNearbyThreat(b.engine,one.ship), "1000 from hull edge excluded");
        enemy.pos.x = Math.nextDown(1080f);
        check(ShieldGuardManager.hasNearbyThreat(b.engine,one.ship), "just inside hull edge");
        Collections.reverse(b.ships);
        check(ShieldGuardManager.hasNearbyThreat(b.engine,one.ship), "refresh after ship list reorder");
        enemy.live = false;
        check(!ShieldGuardManager.hasNearbyThreat(b.engine,one.ship), "dead enemy");
        Vector2f p = new Vector2f(600,0), v = new Vector2f(-500,0);
        var incoming = shot(p,v,100);
        b.missiles.add(incoming);
        check(ShieldGuardManager.hasNearbyThreat(b.engine,one.ship), "separate missile list at 600");
        p.y = .18f;
        check(p.lengthSquared() > 600f*600f && p.length()==600f
                && ShieldGuardManager.hasNearbyThreat(b.engine,one.ship), "legacy float rounding at projectile boundary");
        p.y = 0;
        p.x = Math.nextUp(600f);
        check(!ShieldGuardManager.hasNearbyThreat(b.engine,one.ship), "outside 600");
        p.x = 500;
        b.contacts.clear();
        b.contacts.addAll(List.of(incoming,incoming));
        var first = manager.choose(one.ship,0,all,null);
        check(first.best()!=null && first.best().kind().equals("projectile"), "projectile");
        var rejected = manager.choose(one.ship,120,new JointRange(-45,45),null);
        check(rejected.unreachable()==1 && rejected.best()==null, "duplicate grid entry counted once");
        var stronger = shot(p,v,130);
        b.contacts.add(stronger);
        check(manager.choose(one.ship,0,all,null).best().score()>first.best().score(), "damage score");
        check(manager.choose(one.ship,0,all,first.best()).best().equals(first.best()), "hysteresis");
        b.fallback = true;
        b.shots.add(incoming);
        check(manager.choose(one.ship,0,all,null).best().equals(first.best()), "missing grid");
        b.fallback = false;
        b.contacts.clear();
        b.contacts.addAll(Collections.nCopies(4096,one.ship));
        b.contacts.add(incoming);
        var truncated = manager.choose(one.ship,0,all,null);
        check(truncated.truncated() && truncated.best()==null, "budget applies before deduplication");
        b.contacts.clear();
        for (int i=0;i<64;i++) b.contacts.add(new Unit(0,"friend"+i).ship);
        Unit late = new Unit(1,"late");
        late.weapons.add(gun.weapon);
        b.contacts.add(late.ship);
        check(manager.choose(one.ship,0,all,null).best()==null && late.lists==0, "ship budget includes friendlies");
        b.contacts.clear();
        Unit limit = new Unit(1,"limit");
        limit.weapons.addAll(Collections.nCopies(96,cover.weapon));
        limit.weapons.add(gun.weapon);
        b.contacts.add(limit.ship);
        check(manager.choose(one.ship,0,all,null).best()==null, "decorations count towards weapon budget");
        Moci_CombatBus.closeAll(b.engine);
        check(Moci_CombatBus.registeredCount()==0 && b.data.isEmpty(), "teardown and ownership");
    }

    private static void originalPoses() {
        Battle b = new Battle();
        Global.setCombatEngine(b.engine);
        Moci_CombatBus.begin(b.engine);
        Unit own = new Unit(0,"own"), enemy = new Unit(1,"enemy");
        b.ships.addAll(List.of(own.ship,enemy.ship));
        enemy.pos.set(50,0);
        Gun arm = new Gun("ARM_L"), source = new Gun("ARM_L_SOURCE");
        arm.parent = source.parent = own.ship;
        own.weapons.addAll(List.of(arm.weapon,source.weapon));
        var slot = fake(WeaponSlotAPI.class,(m,a) -> switch (m) {
            case "getId" -> "SHIELD_L";
            default -> throw new AssertionError(m);
        });
        var hull = fake(ShipHullSpecAPI.class,(m,a) -> switch (m) {
            case "getHullId" -> "test-shield";
            default -> throw new AssertionError(m);
        });
        float[] plate = {0};
        boolean[] alive = {true};
        own.modules.add(fake(ShipAPI.class,(m,a) -> switch (m) {
            case "getStationSlot" -> slot;
            case "getHullSpec" -> hull;
            case "isAlive" -> alive[0];
            case "setFacing" -> { plate[0]=(float)a[0]; yield null; }
            default -> throw new AssertionError(m);
        }));
        var normal = new Moci_MechProjDecoWeaponEffect_shield_arm();
        normal.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==-3.5f && source.angle==arm.angle && plate[0]==arm.angle, "35 degree motor");
        own.energyShield = true;
        source.angle=28;
        normal.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==28 && plate[0]==28, "energy shield overrides ordinary raised stance");
        var keep = new Moci_MechProjDecoWeaponEffect_shield_arm_keepdef();
        keep.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==24.5f && source.angle==24.5f, "keep-defense policy");
        source.firing=true;
        source.angle=37;
        keep.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==37, "keep-defense yields to firing");
        source.firing=false;
        own.energyShield=false;
        var passive = new Moci_MechProjDecoWeaponEffect_shield_arm_NoDefense();
        source.angle=-14;
        passive.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==-14 && plate[0]==-14,"passive policy");
        own.selected=fake(WeaponGroupAPI.class,(m,a) -> switch(m) {
            case "getActiveWeapon" -> source.weapon;
            default -> throw new AssertionError(m);
        });
        source.angle=33;
        normal.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==33 && plate[0]==33, "native manual group");
        own.selected=null;
        own.data.put("MOCI_BLADE_SWING_ACTIVE_LEFT",true);
        source.angle=19;
        normal.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==19 && plate[0]==33, "blade owns pose without forcing shield");
        own.data.clear();
        alive[0]=false;
        source.angle=-6;
        normal.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==-6 && plate[0]==33, "destroyed plate never receives a pose");
        b.paused=true;
        source.angle=12;
        normal.advance(.1f,b.engine,arm.weapon);
        check(arm.angle==-6,"pause does not advance arm");
        Moci_CombatBus.closeAll(b.engine);
    }

    public static void main(String[] args) {
        geometry();
        battle(new Battle());
        battle(new Battle());
        originalPoses();
        System.out.println("Physical shield checks passed: " + checks);
    }
}
