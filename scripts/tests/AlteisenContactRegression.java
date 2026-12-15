package data.scripts.weapons.misc;

import com.fs.starfarer.api.*;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.scripts.combat.Moci_CollisionStateManager;
import data.scripts.weapons.misc.Moci_Weapon2Effect.Moci_EffectScript;
import data.scripts.weapons.misc.Moci_Weapon2Effect.Moci_EffectScript.State;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.BiFunction;
import org.lwjgl.util.vector.Vector2f;

/** Standalone offline fixture. Run against the compiled mod, Starsector API and LazyLib. */
public final class AlteisenContactRegression {
    private static int checks;
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static <T> T stub(Class<T> type, BiFunction<String,Object[],Object> fn) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class[]{type}, (p,m,a) -> {
            String n = m.getName();
            if (n.equals("hashCode")) return System.identityHashCode(p);
            if (n.equals("equals")) return p == a[0];
            Object value = fn.apply(n,a);
            if (value != null) return value;
            var r = m.getReturnType();
            if (r == boolean.class) return false;
            if (r == float.class) return 0f;
            if (r == int.class) return 0;
            if (r == List.class) return List.of();
            return null;
        }));
    }

    private static final class Unit {
        boolean phase, alive = true, present = true;
        float facing;
        int side;
        Vector2f pos = new Vector2f(), vel = new Vector2f(), cursor;
        CollisionClass collision = CollisionClass.SHIP;
        MutableStat speed = new MutableStat(100f), acceleration = new MutableStat(200f);
        MutableShipStatsAPI stats = stub(MutableShipStatsAPI.class,(n,a) -> switch(n) {
            case "getMaxSpeed" -> speed;
            case "getAcceleration" -> acceleration;
            default -> null;
        });
        ShipEngineControllerAPI engines = stub(ShipEngineControllerAPI.class,(n,a) -> null);
        Moci_EffectScript action;
        ShipAPI lock;
        ShipAPI ship = stub(ShipAPI.class,(n,a) -> switch(n) {
            case "getEngineController" -> engines;
            case "getMutableStats" -> stats;
            case "getLocation" -> pos;
            case "getVelocity" -> vel;
            case "getCollisionRadius" -> 12f;
            case "getMaxSpeed" -> 100f;
            case "getMass" -> 200f;
            case "getFacing" -> facing;
            case "setFacing" -> {facing=(float)a[0]; yield null;}
            case "getShipTarget" -> lock;
            case "getMouseTarget" -> cursor;
            case "isAlive" -> alive;
            case "isPhased" -> phase;
            case "getOwner" -> side;
            case "getCollisionClass" -> collision;
            case "setCollisionClass" -> {collision=(CollisionClass)a[0]; yield null;}
            case "addListener" -> {if (a[0] instanceof Moci_EffectScript sc) action = sc; yield null;}
            default -> null;
        });
    }

    private static final class Sim {
        Unit self = new Unit(), enemy = new Unit();
        List<Unit> units = new ArrayList<>(List.of(self,enemy));
        List<CombatLayeredRenderingPlugin> effects = new ArrayList<>();
        int hits, frame, bursts, draws;
        float pileX, pileY, angle;
        boolean pause;
        ShipAPI struck;
        Vector2f hitPoint;
        Sim() {
            enemy.side = 1;
            enemy.pos.set(30,0);
            SpriteAPI sprite = stub(SpriteAPI.class,(n,a) -> switch(n) {
                case "getHeight" -> 40f;
                case "setAngle" -> {angle=(float)a[0]; yield null;}
                case "renderAtCenter" -> {draws++; pileX=(float)a[0]; pileY=(float)a[1]; yield null;}
                default -> null;
            });
            Global.setSettings(stub(SettingsAPI.class,(n,a) -> n.equals("getSprite") ? sprite : null));
            Global.setSoundPlayer(stub(SoundPlayerAPI.class,(n,a) -> null));
            var fog = stub(FogOfWarAPI.class,(n,a) -> n.equals("isVisible") ? true : null);
            Global.setCombatEngine(stub(CombatEngineAPI.class,(n,a) -> switch(n) {
                case "isPaused" -> pause;
                case "getFogOfWar" -> fog;
                case "getPlayerShip" -> self.ship;
                case "getShips" -> units.stream().map(u -> u.ship).toList();
                case "isEntityInPlay" -> units.stream().anyMatch(u -> u.ship == a[0] && u.present);
                case "isAwareOf" -> true;
                case "applyDamage" -> {hits++; struck=(ShipAPI)a[0]; hitPoint=new Vector2f((Vector2f)a[1]); yield null;}
                case "spawnDamagingExplosion" -> {bursts++; yield null;}
                case "addLayeredRenderingPlugin" -> {
                    var fx = (CombatLayeredRenderingPlugin)a[0];
                    Vector2f pos = new Vector2f();
                    var host = stub(CombatEntityAPI.class,(method,args) -> method.equals("getLocation") ? pos : null);
                    fx.init(host);
                    effects.add(fx);
                    yield host;
                }
                default -> null;
            }));
            var animation = stub(AnimationAPI.class,(n,a) -> switch(n) {
                case "getFrameRate" -> 15f;
                case "getNumFrames" -> 15;
                case "getFrame" -> frame;
                case "setFrame" -> {frame=(int)a[0]; yield null;}
                default -> null;
            });
            var slot = stub(WeaponSlotAPI.class,(n,a) -> n.equals("getId") ? "ARM_R" : null);
            var arm = stub(WeaponAPI.class,(n,a) -> switch(n) {
                case "getShip" -> self.ship;
                case "getFirePoint" -> new Vector2f(self.pos.x+30,self.pos.y);
                case "getSlot" -> slot;
                case "getAnimation" -> animation;
                default -> null;
            });
            new Moci_Weapon2Effect().advance(.01f, Global.getCombatEngine(), arm);
            self.action.setFire();
        }
        void draw() {
            for (var fx : effects) {
                for (var layer : fx.getActiveLayers()) fx.render(layer, null);
            }
        }
        void tick(float dt) {
            self.action.advance(dt);
            effects.removeIf(CombatLayeredRenderingPlugin::isExpired);
            for (var fx: effects) fx.advance(dt);
        }
    }

    private static void contact(int hz, String test) {
        Sim s = new Sim();
        float dt = 1f/hz;
        s.tick(dt);
        check(s.self.action.state == State.PUNCH, "expected contact: "+test);
        for (int i=0;i<hz/10;i++) s.tick(dt);
        switch (test) {
            case "phase" -> s.enemy.phase = true;
            case "removed" -> s.enemy.present = false;
            case "dead" -> s.enemy.alive = false;
            case "teleport" -> s.enemy.pos.x += 600;
            case "self-phase" -> s.self.phase = true;
            case "self-removed" -> s.self.present = false;
            case "ally" -> s.enemy.side = 0;
            case "external" -> s.self.collision = CollisionClass.NONE;
            case "refit" -> Moci_CollisionStateManager.getInstance().setCollisionModifier(s.self.ship,"refit",400,CollisionClass.NONE);
            case "pause" -> s.pause = true;
            case "moving" -> {s.enemy.vel.set(8,0); s.enemy.pos.x += 1;}
        }
        for (int i=0;i<hz;i++) {
            s.tick(dt);
            if (s.hits > 0 && test.equals("phase-after")) s.enemy.phase = true;
        }
        check(s.self.pos.lengthSquared()==0, "direct position write: "+test);
        if (s.pause) {
            check(s.hits==0 && s.self.action.state==State.PUNCH, "paused");
            s.pause=false;
            for (int i=0;i<hz;i++) s.tick(dt);
        }
        boolean hit = Set.of("normal","moving","pause","phase-after").contains(test);
        check(s.hits==(hit?1:0), "unexpected hits: "+test);
        boolean none = Set.of("external","refit","self-phase").contains(test);
        check(s.self.collision==(none?CollisionClass.NONE:CollisionClass.SHIP), "restore: "+test);
        check(s.self.speed.getModifiedValue()==100f && s.self.acceleration.getModifiedValue()==200f, "boost leaked");
        if (test.equals("moving")) check(Math.abs(s.hitPoint.x-31f)<.01f,"target-local hit");
        if (test.equals("normal")) check(s.self.vel.x<0f,"rebound");
        for(int i=0;i<4*hz;i++) s.tick(dt);
        check(s.self.action.state==State.IDLE && s.effects.isEmpty(),"unfinished: "+test);
        check(s.bursts==(hit&&!test.equals("phase-after")?6:0),"delayed sequence: "+test);
    }

    private static void visual() {
        Sim s = new Sim();
        s.tick(.01f);
        s.draw();
        check(s.draws == 1 && Math.abs(s.pileX - 10f) < .01f, "initial pile root");
        s.tick(.12f);
        s.draw();
        check(s.draws == 2 && Math.abs(s.pileX - 19f) < .01f && s.hits == 0, "seating");
        s.pause = true;
        s.tick(1f);
        s.draw();
        check(s.draws == 3 && Math.abs(s.pileX - 19f) < .01f && s.hits == 0, "frozen pose");
        s.pause = false;
        s.tick(.125f);
        s.draw();
        check(s.draws == 4 && Math.abs(s.pileX - 29f) < .01f && s.hits == 1, "impact");
        s.enemy.facing = 90;
        s.tick(.1f);
        s.draw();
        check(s.draws == 5 && Math.abs(s.angle) < .01f && s.pileY < -1f, "rotating anchor");
        s.tick(.17f);
        s.draw();
        check(s.draws == 6 && s.pileY < -25f, "withdrawal");
        s.tick(.05f);
        s.draw();
        check(s.draws == 6 && s.hits == 1 && s.self.vel.y < 0f, "release and recoil");
    }

    public static void main(String[] args) {
        visual();
        for(int hz:new int[]{30,60,120}) for(String test:List.of("normal","moving","phase","removed","dead",
                "teleport","self-phase","self-removed","ally","external","refit","pause","phase-after")) contact(hz,test);
        Sim miss=new Sim();
        miss.enemy.pos.set(2000,0);
        for(int i=0;i<2;i++) {
            miss.self.action.setFire();
            miss.tick(.01f);
            check(miss.self.collision==CollisionClass.FIGHTER,"charge "+i);
            for(int step=0;step<160;step++) miss.tick(.02f);
            check(miss.self.action.state==State.IDLE && miss.self.collision==CollisionClass.SHIP,"miss "+i);
        }
        Sim aim = new Sim();
        aim.enemy.pos.set(120,-4);
        Unit lock = new Unit(); lock.pos.set(250,12); lock.side = 1;
        aim.self.lock = lock.ship; aim.units.add(lock);
        aim.tick(.02f);
        check(aim.self.facing>0 && aim.self.facing<=.101f,"lock priority or turn limit");
        aim.self.cursor=new Vector2f(250,12);
        float facing=aim.self.facing;
        aim.tick(.02f);
        check(aim.self.facing==facing,"manual aim");
        lock.pos.set(250,100);
        aim.tick(.02f);
        check(aim.self.facing<facing,"outside cone");
        aim.enemy.pos.set(30,0); lock.pos.set(200,0);
        aim.tick(.02f);
        for(int i=0;i<18;i++) aim.tick(.02f);
        check(aim.struck==aim.enemy.ship,"lock bypassed physical contact");
        System.out.println("Alteisen checks passed: "+checks);
    }
}
