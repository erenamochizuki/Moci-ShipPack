package data.scripts.weapons.gravity;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.util.Moci_TextLoader;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 重力波炮·引力奔流：五束平行射线合成的一道光束。
 * 本类负责射击阶段、战术系统封锁、音效、命中火花和收炮时的单次坍缩；
 * 光束画面交给 {@link Moci_GravityStreamRenderer}，开火期间的随机闪电由 .wpn 的 beamEffect
 * （与重力冲击共用的 Moci_GravityBlastRayEffect）逐条射线生成。
 * 炮口不做屏幕扭曲：扭曲范围会盖住本舰，把自己也扭曲掉。
 */
public final class Moci_GravityStreamEffect implements EveryFrameWeaponEffectPlugin {
    private static final String CHARGE_SOUND = "moci_wpn_gravity_blast_charge";
    private static final String FIRE_SOUND = "moci_wpn_gravity_blast_fire";

    private static final float SPARK_INTERVAL = 0.05f;
    private static final Color SPARK_SHIELD = new Color(150, 210, 255);
    private static final Color SPARK_HULL = new Color(255, 196, 140);

    private Moci_GravityStreamRenderer renderer;
    private boolean engaged, ignited, shutdown;
    private float shotTime, ignitionTime, chargeLevel, beamLevel, seed;
    private float sparkTimer;
    private final Moci_GravityCollapse collapse = new Moci_GravityCollapse(Moci_GravityCollapse.Pattern.STREAM);

    // ------------------------------------------------------------ 给渲染器读的状态
    boolean isIgnited() { return ignited; }
    boolean isShuttingDown() { return shutdown; }
    float shotTime() { return shotTime; }
    float sinceIgnition() { return ignited ? shotTime - ignitionTime : 0f; }
    float chargeLevel() { return chargeLevel; }
    float beamLevel() { return beamLevel; }
    float seed() { return seed; }
    List<Moci_GravityCollapse.Burst> collapses() { return collapse.active(); }

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine.isPaused() || weapon == null || weapon.getShip() == null) return;
        ShipAPI ship = weapon.getShip();
        boolean charging = weapon.isFiring() && weapon.getCooldownRemaining() <= 0f && !weapon.isDisabled();
        if (charging) blockSystem(engine, ship, weapon.getChargeLevel() >= 1f);

        List<BeamAPI> beams = weapon.getBeams();
        float brightness = 0f;
        if (beams != null) {
            for (BeamAPI beam : beams) brightness = Math.max(brightness, beam.getBrightness());
        }

        collapse.advance(amount, engine, weapon, beams, brightness);
        if (charging && !engaged) startShot(weapon);
        if (!engaged) return;
        shotTime += amount;

        if (!ignited) {
            // 充能被过载、相位等打断时，奇点在 1/3 秒内散去
            chargeLevel = charging ? weapon.getChargeLevel() : Math.max(0f, chargeLevel - amount * 3f);
            if (charging && brightness >= 0.99999f) ignite(engine, weapon);
        }
        beamLevel = ignited ? collapse.visibleLevel(brightness) : 0f;

        if (ignited && !shutdown && weapon.getCooldownRemaining() > 0f && brightness < 0.99999f) {
            shutdown = true;
        }

        if (ignited && beamLevel > 0.2f) spawnSparks(amount, engine, weapon, beams);

        if (engine.isEntityInPlay(ship) && (renderer == null || renderer.isExpired())) {
            renderer = new Moci_GravityStreamRenderer(engine, weapon, this);
            engine.addLayeredRenderingPlugin(renderer);
        }

        boolean finished = ignited ? !charging && brightness <= 0f : !charging && chargeLevel <= 0f;
        if (finished) engaged = false;
    }

    private void startShot(WeaponAPI weapon) {
        engaged = true;
        ignited = false;
        shutdown = false;
        shotTime = 0f;
        chargeLevel = 0f;
        beamLevel = 0f;
        seed = (float) (Math.random() * 251.0);
        ShipAPI ship = weapon.getShip();
        Global.getSoundPlayer().playSound(CHARGE_SOUND, 1f, 1f, muzzleCenter(weapon), ship.getVelocity());
    }

    private void ignite(CombatEngineAPI engine, WeaponAPI weapon) {
        ignited = true;
        ignitionTime = shotTime;
        chargeLevel = 1f;
        ShipAPI ship = weapon.getShip();
        Global.getSoundPlayer().playSound(FIRE_SOUND, 1f, 1f, muzzleCenter(weapon), ship.getVelocity());
    }

    // ------------------------------------------------------------ 战术系统封锁
    private static void blockSystem(CombatEngineAPI engine, ShipAPI ship, boolean firing) {
        ship.blockCommandForOneFrame(ShipCommand.USE_SYSTEM);
        if (ship != engine.getPlayerShip()) return;
        String text = firing
                ? Moci_TextLoader.getText("code_Moci_GravityBeamCannonEffect", "t001", "重力波炮 发射中 - 禁用战术系统")
                : Moci_TextLoader.getText("code_Moci_GravityBeamCannonEffect", "t002", "重力波炮 充能中 - 禁用战术系统");
        engine.maintainStatusForPlayerShip("Moci_GravityStream_SystemBlock",
                "graphics/icons/hullsys/fortress_shield.png",
                Moci_TextLoader.getText("code_Moci_GravityBeamCannonEffect", "t003", "重力波炮"), text, true);
    }

    // ------------------------------------------------------------ 命中火花
    private void spawnSparks(float amount, CombatEngineAPI engine, WeaponAPI weapon, List<BeamAPI> beams) {
        sparkTimer -= amount;
        if (sparkTimer > 0f || beams == null) return;
        sparkTimer += SPARK_INTERVAL;
        if (sparkTimer < 0f) sparkTimer = 0f;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        FogOfWarAPI fog = engine.getFogOfWar(0);
        float back = weapon.getCurrAngle() + 180f;
        for (BeamAPI ray : beams) {
            CombatEntityAPI target = ray.getDamageTarget();
            if (target == null) continue;
            // 武器插件在碰撞之前运行，上一帧的命中点才与 getDamageTarget() 对应
            Vector2f at = ray.getRayEndPrevFrame();
            if (!engine.getViewport().isNearViewport(at, 200f) || (fog != null && !fog.isVisible(at))) continue;
            boolean shield = Moci_GravityStreamRenderer.touchesShield(target, at);
            Color color = shield ? SPARK_SHIELD : SPARK_HULL;
            Vector2f base = target.getVelocity();
            for (int i = 0; i < 2; i++) {
                double angle = Math.toRadians(back + (random.nextFloat() * 2f - 1f) * 75f);
                float speed = 150f + 330f * random.nextFloat();
                Vector2f vel = new Vector2f(base.x + (float) Math.cos(angle) * speed,
                        base.y + (float) Math.sin(angle) * speed);
                engine.addHitParticle(new Vector2f(at), vel, 5f + 4f * random.nextFloat(), 1f,
                        0.25f + 0.3f * random.nextFloat(), color);
            }
        }
    }

    // ------------------------------------------------------------ 坐标换算
    /** 五条射线炮口的中点。getFirePoint(0) 只是其中一条射线的炮口，偏离中线。 */
    static Vector2f muzzleCenter(WeaponAPI weapon) {
        List<Vector2f> offsets = weapon.getSlot().isHardpoint()
                ? weapon.getSpec().getHardpointFireOffsets() : weapon.getSpec().getTurretFireOffsets();
        int count = offsets == null ? 0 : offsets.size();
        if (count <= 1) return new Vector2f(weapon.getFirePoint(0));
        Vector2f out = new Vector2f();
        for (int i = 0; i < count; i++) Vector2f.add(out, weapon.getFirePoint(i), out);
        out.scale(1f / count);
        return out;
    }

    static void toLocal(CombatEntityAPI target, Vector2f world, Vector2f out) {
        if (target == null) {
            out.set(world);
            return;
        }
        double a = Math.toRadians(-target.getFacing());
        float dx = world.x - target.getLocation().x, dy = world.y - target.getLocation().y;
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        out.set(dx * cos - dy * sin, dx * sin + dy * cos);
    }

    static void toWorld(CombatEntityAPI target, Vector2f local, Vector2f out) {
        double a = Math.toRadians(target.getFacing());
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        out.set(target.getLocation().x + local.x * cos - local.y * sin,
                target.getLocation().y + local.x * sin + local.y * cos);
    }
}
