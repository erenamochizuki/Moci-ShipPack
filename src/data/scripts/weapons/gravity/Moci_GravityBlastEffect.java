package data.scripts.weapons.gravity;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.util.Moci_TextLoader;
import data.scripts.weapons.beam.Moci_WaveMotionGunIntake;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 重力波炮·重力冲击：同一点射出、张开 ±4° 的九条射线合成一道锥形光束（参照机战 V 里抚子号 B 的重力冲击炮）。
 * 本类负责射击阶段、战术系统封锁、音效、充能时被吸进炮口的粒子、命中火花和收炮时的单次坍缩；
 * 画面交给 {@link Moci_GravityBlastRenderer}，开火期间的随机闪电由 .wpn 的 beamEffect
 * （Moci_GravityBlastRayEffect）逐条射线生成。
 */
public final class Moci_GravityBlastEffect implements EveryFrameWeaponEffectPlugin {
    private static final String CHARGE_SOUND = "moci_wpn_gravity_blast_charge";
    private static final String FIRE_SOUND = "moci_wpn_gravity_blast_fire";
    // 充能粒子：一批对应 60 fps 下的一帧
    private static final float INTAKE_BATCHES_PER_SECOND = 60f;
    private static final float SPARK_INTERVAL = 0.05f;
    private static final Color SPARK_SHIELD = new Color(150, 210, 255);
    private static final Color SPARK_HULL = new Color(255, 196, 140);

    private Moci_GravityBlastRenderer renderer;
    private boolean engaged, ignited, shutdown;
    private float shotTime, ignitionTime, chargeLevel, beamLevel, seed;
    private float sparkTimer;
    private double pendingBatches;
    private final Moci_GravityCollapse collapse = new Moci_GravityCollapse(Moci_GravityCollapse.Pattern.BLAST);
    private final Moci_WaveMotionGunIntake intake = new Moci_WaveMotionGunIntake(
            CombatEngineLayers.BELOW_SHIPS_LAYER, Moci_WaveMotionGunIntake.Palette.GRAVITY_BLAST);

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

        advanceIntake(amount, engine, weapon, charging);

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
            // 充能被过载、相位等打断时，炮口的光在 1/3 秒内散去
            chargeLevel = charging ? weapon.getChargeLevel() : Math.max(0f, chargeLevel - amount * 3f);
            if (charging && brightness >= 0.99999f) ignite(weapon);
        }
        beamLevel = ignited ? collapse.visibleLevel(brightness) : 0f;
        if (ignited && !shutdown && weapon.getCooldownRemaining() > 0f && brightness < 0.99999f) shutdown = true;

        if (ignited && beamLevel > 0.2f) spawnSparks(amount, engine, weapon, beams);

        if (engine.isEntityInPlay(ship) && (renderer == null || renderer.isExpired())) {
            renderer = new Moci_GravityBlastRenderer(engine, weapon, this);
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
        Global.getSoundPlayer().playSound(CHARGE_SOUND, 1f, 1f, weapon.getFirePoint(0), ship.getVelocity());
    }

    private void ignite(WeaponAPI weapon) {
        ignited = true;
        ignitionTime = shotTime;
        chargeLevel = 1f;
        ShipAPI ship = weapon.getShip();
        Global.getSoundPlayer().playSound(FIRE_SOUND, 1f, 1f, weapon.getFirePoint(0), ship.getVelocity());
    }

    // ------------------------------------------------------------ 战术系统封锁
    private static void blockSystem(CombatEngineAPI engine, ShipAPI ship, boolean firing) {
        ship.blockCommandForOneFrame(ShipCommand.USE_SYSTEM);
        if (ship != engine.getPlayerShip()) return;
        String text = firing
                ? Moci_TextLoader.getText("code_Moci_GravityBeamCannonEffect", "t001", "重力波炮 发射中 - 禁用战术系统")
                : Moci_TextLoader.getText("code_Moci_GravityBeamCannonEffect", "t002", "重力波炮 充能中 - 禁用战术系统");
        engine.maintainStatusForPlayerShip("Moci_GravityBeamCannon_SystemBlock",
                "graphics/icons/hullsys/fortress_shield.png",
                Moci_TextLoader.getText("code_Moci_GravityBeamCannonEffect", "t003", "重力波炮"), text, true);
    }

    // ------------------------------------------------------------ 充能粒子
    private void advanceIntake(float amount, CombatEngineAPI engine, WeaponAPI weapon, boolean charging) {
        if (amount <= 0f) return;
        float charge = weapon.getChargeLevel();
        boolean drawing = charging && charge > 0f && charge < 1f;
        if (!drawing && !intake.hasTrails()) {
            pendingBatches = 0;
            return;
        }
        ShipAPI ship = weapon.getShip();
        Vector2f muzzle = weapon.getFirePoint(0);
        FogOfWarAPI fog = engine.getFogOfWar(0);
        if (!ship.isAlive() || !engine.isEntityInPlay(ship) || ship.isPhased()
                || !engine.getViewport().isNearViewport(muzzle, 450f)
                || (fog != null && (!fog.isVisible(ship) || !fog.isVisible(muzzle)))) {
            pendingBatches = 0;
            intake.clear();
            return;
        }
        intake.advance(amount);
        if (!drawing || ship.getFluxTracker().isOverloadedOrVenting()) {
            pendingBatches = 0;
            return;
        }
        // 卡顿的一帧不能把一整团粒子堆在同一个位置
        pendingBatches += Math.min(amount, 0.25f) * INTAKE_BATCHES_PER_SECOND;
        int batches = (int) (pendingBatches + 1e-6);
        pendingBatches = Math.max(0, pendingBatches - batches);
        for (int i = 0; i < batches; i++) {
            intake.emit(engine, muzzle, weapon.getCurrAngle(), ship.getVelocity(), charge);
        }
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
        // 九条射线常常打在同一个目标上：每个目标每轮最多两份火花
        List<CombatEntityAPI> seen = new ArrayList<>(beams.size());
        for (BeamAPI ray : beams) {
            CombatEntityAPI target = ray.getDamageTarget();
            if (target == null || Collections.frequency(seen, target) >= 2) continue;
            seen.add(target);
            // 武器插件在碰撞之前运行，上一帧的命中点才与 getDamageTarget() 对应
            Vector2f at = ray.getRayEndPrevFrame();
            if (!engine.getViewport().isNearViewport(at, 200f) || (fog != null && !fog.isVisible(at))) continue;
            Color color = Moci_GravityStreamRenderer.touchesShield(target, at) ? SPARK_SHIELD : SPARK_HULL;
            Vector2f base = target.getVelocity();
            for (int i = 0; i < 3; i++) {
                double angle = Math.toRadians(back + (random.nextFloat() * 2f - 1f) * 80f);
                float speed = 150f + 360f * random.nextFloat();
                Vector2f vel = new Vector2f(base.x + (float) Math.cos(angle) * speed,
                        base.y + (float) Math.sin(angle) * speed);
                engine.addHitParticle(new Vector2f(at), vel, 5f + 5f * random.nextFloat(), 1f,
                        0.25f + 0.3f * random.nextFloat(), color);
            }
        }
    }
}
