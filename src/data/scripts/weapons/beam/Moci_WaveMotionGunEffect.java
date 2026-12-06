package data.scripts.weapons.beam;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.WeaponRangeModifier;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import data.scripts.util.Moci_TextLoader;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 大和号的波动炮（Moci_Wave_Motion_Gun）和春兰的双联装波动炮（Moci_Wave_Motion_Dual_Gun）。参照机战 V 的原作动画重做的画面由 {@link Moci_WaveMotionGunRenderer}
 * 绘制；本类负责射击阶段、音效、充能时的空间锚（机动性下降、质量增加、封锁战术系统/护盾/散热）、
 * 充能时炮口的光球、光晕、电弧（{@link Moci_WaveMotionGunChargeFx}，沿用旧版）、
 * 随充能增长的射程（只作用于这门炮：充能 0→100% 时射程从 1 倍升到 2 倍，开火和收炮期间保持 2 倍；
 * AI 按充能前的原射程判断能不能打，打出去的光束却能伸到两倍远）、
 * 光束终点每 0.5 秒一次的范围爆炸和把敌舰吸向光束的力场。
 * 玩法数值沿用旧版（Moci_WaveMotionGunChargeEffect / Moci_WaveMotionGunBeamEffect，两门炮都换成本类后已删除，见 git 历史）。
 * 多根炮管时：充能的光、泡泡和点火都在各炮口的中点；每条光束各有自己的范围爆炸和力场（与旧版双联装相同），
 * 冲击波画面每次只放一组，圆心在各光束前端的中点。
 */
public final class Moci_WaveMotionGunEffect implements EveryFrameWeaponEffectPlugin {
    private static final String CHARGE_SOUND = "moci_wpn_wave_cannon_charge_heavy";
    private static final String FIRE_SOUND = "moci_wpn_wave_cannon_shot_heavy";
    private static final String END_SOUND = "moci_wpn_wave_cannon_end";
    private static final float CHARGE_SOUND_LEVEL = 0.1f;

    // 空间锚：充能 0.1 起逐渐生效，0.5 时满强度；开火后亮度降到 0.8 以下才解除
    private static final float ANCHOR_START = 0.1f, ANCHOR_FULL = 0.5f, ANCHOR_RELEASE = 0.8f;
    private static final float ANCHOR_SPEED_MULT = 0.2f, ANCHOR_MANEUVER_MULT = 0.2f;
    private static final float ANCHOR_DECEL_MULT = 2f, ANCHOR_MASS_MULT = 2f;
    private static final String ANCHOR_ID = "moci_wave_motion_gun_charge";
    private static final String STATUS_KEY = "moci_wave_motion_gun_status";
    private static final String STATUS_ICON = "graphics/icons/hullsys/darkened_gaze.png";

    // 终点范围爆炸：光束伸到最大长度或碰到第一个目标后开始，每 0.5 秒一次，落在光束终点再往前 64 处
    static final float BLAST_INTERVAL = 0.5f;
    static final float BLAST_RADIUS = 512f;
    private static final float BLAST_CORE = 256f;
    private static final float BLAST_OFFSET = 64f;
    private static final float BLAST_DAMAGE_FRACTION = 0.5f;          // 光束秒伤的 50%，EMP 与之相同
    // 力场：光束两侧和终点周围各 500 内的敌舰被拉向光束
    private static final float PULL_RANGE = 500f, PULL_ENDPOINT_RANGE = 500f, PULL_STRENGTH = 300f;
    private static final float PULL_SPEED_CAP = 4f;                   // 被拉后的速度不超过自身最大速度的 4 倍

    private static final Color SPARK = new Color(150, 220, 255);
    // 射程加成：满充能时多出的射程倍数（1 = 两倍射程）
    private static final float RANGE_BONUS = 1f;
    // 充能时炮口的光球、光晕和电弧（旧版的做法）
    private final Moci_WaveMotionGunChargeFx chargeFx = new Moci_WaveMotionGunChargeFx();

    private Moci_WaveMotionGunRenderer renderer;
    private boolean engaged, ignited, shutdown, chargeSoundPlayed, endSoundPlayed, blastsArmed;
    private float shotTime, ignitionTime, chargeLevel, beamLevel, seed, blastTimer;
    private Float originalMass;
    private final List<Shock> shocks = new ArrayList<>();
    private WeaponAPI rangeWeapon;
    private final WeaponRangeModifier rangeModifier = new WeaponRangeModifier() {
        @Override public float getWeaponRangePercentMod(ShipAPI ship, WeaponAPI weapon) { return 0f; }
        @Override public float getWeaponRangeFlatMod(ShipAPI ship, WeaponAPI weapon) { return 0f; }
        @Override public float getWeaponRangeMultMod(ShipAPI ship, WeaponAPI weapon) {
            return weapon == rangeWeapon ? 1f + RANGE_BONUS * rangeLevel() : 1f;
        }
    };

    /** 终点范围爆炸的冲击波画面，圆心跟着光束前端走（光束消失后停在最后的位置）。 */
    static final class Shock {
        final Vector2f point;
        final float seed;
        float facing, age;

        Shock(Vector2f point, float facing, float seed) {
            this.point = point;
            this.facing = facing;
            this.seed = seed;
        }
    }

    // ------------------------------------------------------------ 给渲染器读的状态
    boolean isIgnited() { return ignited; }
    boolean isShuttingDown() { return shutdown; }
    float shotTime() { return shotTime; }
    float sinceIgnition() { return ignited ? shotTime - ignitionTime : 0f; }
    float chargeLevel() { return chargeLevel; }
    float beamLevel() { return beamLevel; }
    float seed() { return seed; }
    List<Shock> shocks() { return shocks; }

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine.isPaused() || weapon == null || weapon.getShip() == null) return;
        ShipAPI ship = weapon.getShip();
        boolean charging = weapon.isFiring() && weapon.getCooldownRemaining() <= 0f && !weapon.isDisabled();
        List<BeamAPI> beams = weapon.getBeams();
        float brightness = 0f;
        if (beams != null) {
            for (BeamAPI b : beams) brightness = Math.max(brightness, b.getBrightness());
        }
        Vector2f muzzle = muzzleCenter(weapon);

        if (rangeWeapon == null) {
            rangeWeapon = weapon;
            ship.addListener(rangeModifier);
        }
        advanceShocks(amount, beams, brightness, weapon);

        if (charging && !engaged) startShot();
        if (engaged) {
            shotTime += amount;
            if (!ignited) {
                chargeLevel = charging ? weapon.getChargeLevel() : Math.max(0f, chargeLevel - amount * 3f);
                if (!chargeSoundPlayed && chargeLevel >= CHARGE_SOUND_LEVEL) {
                    chargeSoundPlayed = true;
                    play(CHARGE_SOUND, weapon);
                }
                if (charging && brightness >= 0.99999f) ignite(engine, weapon, muzzle);
            }
            beamLevel = ignited ? brightness : 0f;
            if (ignited && !shutdown && weapon.getCooldownRemaining() > 0f && brightness < 0.99999f) shutdown = true;
            if (shutdown && !endSoundPlayed) {
                endSoundPlayed = true;
                play(END_SOUND, weapon);
            }
            if (ignited && beams != null && !beams.isEmpty() && brightness > 0f) advanceBlasts(amount, engine, weapon, beams);

            chargeFx.advance(amount, engine, muzzle, weapon.getCurrAngle(),
                    ignited ? beamLevel : chargeLevel, ignited);

            boolean finished = ignited ? !charging && brightness <= 0f : !charging && chargeLevel <= 0f;
            if (finished) {
                engaged = false;
                chargeFx.clear();
            }
        }
        applyAnchor(engine, ship);

        if (engine.isEntityInPlay(ship) && (renderer == null || renderer.isExpired())
                && (engaged || !shocks.isEmpty())) {
            renderer = new Moci_WaveMotionGunRenderer(engine, weapon, this);
            engine.addLayeredRenderingPlugin(renderer);
        }
    }

    private void startShot() {
        engaged = true;
        ignited = false;
        shutdown = false;
        chargeSoundPlayed = false;
        endSoundPlayed = false;
        shotTime = 0f;
        chargeLevel = 0f;
        beamLevel = 0f;
        blastTimer = 0f;
        blastsArmed = false;
        seed = (float) (Math.random() * 251.0);
    }

    private void ignite(CombatEngineAPI engine, WeaponAPI weapon, Vector2f muzzle) {
        ignited = true;
        ignitionTime = shotTime;
        chargeLevel = 1f;
        play(FIRE_SOUND, weapon);
        chargeFx.ignite(engine, muzzle, weapon.getShip().getVelocity());
    }

    private static void play(String sound, WeaponAPI weapon) {
        Global.getSoundPlayer().playSound(sound, 1f, 1f, weapon.getLocation(), weapon.getShip().getVelocity());
    }

    /** 射程加成的进度：充能时跟着充能等级，点火后到这一发结束保持满值。 */
    private float rangeLevel() {
        if (!engaged) return 0f;
        return ignited ? 1f : chargeLevel;
    }

    // ------------------------------------------------------------ 空间锚
    /** 强度：充能 0.1→0.5 从 0 升到 1；开火后保持，亮度从 1 降到 0.8 时降回 0。 */
    private float anchorStrength() {
        if (!engaged) return 0f;
        if (!ignited) {
            if (chargeLevel < ANCHOR_START) return 0f;
            return Math.min(1f, (chargeLevel - ANCHOR_START) / (ANCHOR_FULL - ANCHOR_START));
        }
        if (!shutdown) return 1f;
        return Math.max(0f, (beamLevel - ANCHOR_RELEASE) / (1f - ANCHOR_RELEASE));
    }

    private void applyAnchor(CombatEngineAPI engine, ShipAPI ship) {
        float strength = anchorStrength();
        if (strength <= 0f) {
            ship.getMutableStats().getMaxSpeed().unmodify(ANCHOR_ID);
            ship.getMutableStats().getAcceleration().unmodify(ANCHOR_ID);
            ship.getMutableStats().getDeceleration().unmodify(ANCHOR_ID);
            ship.getMutableStats().getTurnAcceleration().unmodify(ANCHOR_ID);
            ship.getMutableStats().getMaxTurnRate().unmodify(ANCHOR_ID);
            if (originalMass != null) {
                ship.setMass(originalMass);
                originalMass = null;
            }
            return;
        }
        if (originalMass == null) originalMass = ship.getMass();
        float speedMult = 1f - (1f - ANCHOR_SPEED_MULT) * strength;
        float maneuverMult = 1f - (1f - ANCHOR_MANEUVER_MULT) * strength;
        float decelMult = 1f + (ANCHOR_DECEL_MULT - 1f) * strength;
        float massMult = 1f + (ANCHOR_MASS_MULT - 1f) * strength;
        ship.getMutableStats().getMaxSpeed().modifyMult(ANCHOR_ID, speedMult);
        ship.getMutableStats().getAcceleration().modifyMult(ANCHOR_ID, maneuverMult);
        ship.getMutableStats().getDeceleration().modifyMult(ANCHOR_ID, decelMult);
        ship.getMutableStats().getTurnAcceleration().modifyMult(ANCHOR_ID, maneuverMult);
        ship.getMutableStats().getMaxTurnRate().modifyMult(ANCHOR_ID, maneuverMult);
        ship.setMass(originalMass * massMult);

        ShipSystemAPI system = ship.getSystem();
        if (system != null && system.isOn()) system.forceState(ShipSystemAPI.SystemState.OUT, 0f);
        ship.blockCommandForOneFrame(ShipCommand.USE_SYSTEM);
        ship.blockCommandForOneFrame(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK);
        ship.blockCommandForOneFrame(ShipCommand.VENT_FLUX);

        if (ship != engine.getPlayerShip()) return;
        String text = String.format(Moci_TextLoader.getText("code_Moci_WaveMotionGunChargeEffect", "t001", "机动性降低 %d%% - 质量 +%d%%"),
                (int) ((1f - maneuverMult) * 100), (int) ((massMult - 1f) * 100));
        engine.maintainStatusForPlayerShip(STATUS_KEY, STATUS_ICON,
                Moci_TextLoader.getText("code_Moci_WaveMotionGunChargeEffect", "t002", "波动炮 - 空间锚启动"), text, true);
        engine.maintainStatusForPlayerShip(STATUS_KEY + "_system", STATUS_ICON,
                Moci_TextLoader.getText("code_Moci_WaveMotionGunChargeEffect", "t003", "战术系统"),
                Moci_TextLoader.getText("code_Moci_WaveMotionGunChargeEffect", "t004", "已禁用"), true);
        engine.maintainStatusForPlayerShip(STATUS_KEY + "_vent", STATUS_ICON,
                Moci_TextLoader.getText("code_Moci_WaveMotionGunChargeEffect", "t005", "强制排幅"),
                Moci_TextLoader.getText("code_Moci_WaveMotionGunChargeEffect", "t004", "已禁用"), true);
    }

    // ------------------------------------------------------------ 终点范围爆炸与力场
    private void advanceBlasts(float amount, CombatEngineAPI engine, WeaponAPI weapon, List<BeamAPI> beams) {
        if (!blastsArmed) {
            // 光束前沿还在推进时不爆：等伸到最大长度或碰到第一个目标，第一发在那一帧
            boolean reached = false;
            for (BeamAPI beam : beams) {
                Vector2f from = beam.getFrom(), to = beam.getTo();
                float length = (float) Math.hypot(to.x - from.x, to.y - from.y);
                if (length >= weapon.getRange() - 5f || beam.getDamageTarget() != null) reached = true;
            }
            if (!reached) return;
            blastsArmed = true;
            blastTimer = 0f;
        }
        blastTimer -= amount;
        if (blastTimer > 0f) return;
        blastTimer += BLAST_INTERVAL;
        if (blastTimer < 0f) blastTimer = 0f;

        double angle = Math.toRadians(weapon.getCurrAngle());
        ShipAPI ship = weapon.getShip();
        float damage = weapon.getDerivedStats().getDps() * BLAST_DAMAGE_FRACTION;
        for (BeamAPI beam : beams) {
            Vector2f to = beam.getTo();
            Vector2f at = new Vector2f(to.x + (float) Math.cos(angle) * BLAST_OFFSET,
                    to.y + (float) Math.sin(angle) * BLAST_OFFSET);
            DamagingExplosionSpec spec = new DamagingExplosionSpec(0.1f, BLAST_RADIUS, BLAST_CORE, damage, damage,
                    CollisionClass.PROJECTILE_FF, CollisionClass.PROJECTILE_NO_FF,
                    0f, 0f, 0f, 0, Color.WHITE, Color.WHITE);
            spec.setDamageType(DamageType.HIGH_EXPLOSIVE);
            spec.setShowGraphic(false);
            spec.setUseDetailedExplosion(false);
            engine.spawnDamagingExplosion(spec, ship, at, false);
            pullTowardsBeam(engine, beam, at, ship);
        }
        Vector2f end = endCenter(beams);

        FogOfWarAPI fog = engine.getFogOfWar(0);
        // 冲击波和火星从光束前端的光球出来（范围爆炸本身仍落在前方 64 处）
        if (engine.getViewport().isNearViewport(end, BLAST_RADIUS) && (fog == null || fog.isVisible(end))) {
            shocks.add(new Shock(new Vector2f(end), weapon.getCurrAngle(), (float) (Math.random() * 97.0)));
            for (int i = 0; i < 16; i++) {
                double a = angle + (Math.random() - 0.5) * Math.PI * 1.3;
                float speed = 250f + 350f * (float) Math.random();
                engine.addHitParticle(new Vector2f(end), new Vector2f((float) Math.cos(a) * speed, (float) Math.sin(a) * speed),
                        6f + 8f * (float) Math.random(), 1f, 0.4f + 0.3f * (float) Math.random(), SPARK);
            }
        }
    }

    private void advanceShocks(float amount, List<BeamAPI> beams, float brightness, WeaponAPI weapon) {
        boolean follow = beams != null && !beams.isEmpty() && brightness > 0f;
        Vector2f end = follow ? endCenter(beams) : null;
        Iterator<Shock> it = shocks.iterator();
        while (it.hasNext()) {
            Shock s = it.next();
            s.age += amount;
            if (s.age >= Moci_WaveMotionGunRenderer.SHOCK_TIME) {
                it.remove();
                continue;
            }
            if (follow) {
                s.point.set(end);
                s.facing = weapon.getCurrAngle();
            }
        }
    }

    /** 各炮口的中点；getFirePoint(0) 只是第一根炮管的炮口。 */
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

    /** 各光束前端的中点。 */
    private static Vector2f endCenter(List<BeamAPI> beams) {
        Vector2f out = new Vector2f();
        for (BeamAPI b : beams) Vector2f.add(out, b.getTo(), out);
        out.scale(1f / beams.size());
        return out;
    }

    /** 光束两侧和终点周围的敌舰直接获得指向光束的速度（不按质量折算），上限为自身最大速度的 4 倍。 */
    private static void pullTowardsBeam(CombatEngineAPI engine, BeamAPI beam, Vector2f center, ShipAPI source) {
        Vector2f from = beam.getFrom(), to = beam.getTo();
        float dx = to.x - from.x, dy = to.y - from.y;
        float length = (float) Math.hypot(dx, dy);
        if (length <= 0f) return;
        dx /= length;
        dy /= length;
        Vector2f mid = new Vector2f((from.x + to.x) * 0.5f, (from.y + to.y) * 0.5f);
        float width = length + PULL_RANGE * 2f + PULL_ENDPOINT_RANGE;
        float height = PULL_RANGE * 2f + PULL_ENDPOINT_RANGE;
        Iterator<Object> it = engine.getAllObjectGrid().getCheckIterator(mid, width, height);
        while (it.hasNext()) {
            Object o = it.next();
            if (!(o instanceof ShipAPI)) continue;
            ShipAPI target = (ShipAPI) o;
            if (!target.isAlive() || target == source || target.getOwner() == source.getOwner()) continue;
            Vector2f loc = target.getLocation();
            float along = Math.max(0f, Math.min(length, (loc.x - from.x) * dx + (loc.y - from.y) * dy));
            float px = from.x + dx * along, py = from.y + dy * along;
            float toBeam = (float) Math.hypot(px - loc.x, py - loc.y);
            float toEnd = (float) Math.hypot(center.x - loc.x, center.y - loc.y);
            if ((toBeam > PULL_RANGE && toEnd > PULL_ENDPOINT_RANGE) || toBeam <= 0f) continue;
            pull(target, (px - loc.x) / toBeam, (py - loc.y) / toBeam);
        }
    }

    private static void pull(ShipAPI target, float dirX, float dirY) {
        CombatEntityAPI body = target.isStationModule() && target.getParentStation() != null ? target.getParentStation() : target;
        Vector2f v = body.getVelocity();
        float push = PULL_STRENGTH * 100f;
        float nx = v.x + dirX * push, ny = v.y + dirY * push;
        float cap = target.getMaxSpeed() * PULL_SPEED_CAP;
        if (Math.hypot(nx, ny) > cap) {
            float room = cap - v.length();
            if (room <= 0f) return;
            nx = v.x + dirX * room;
            ny = v.y + dirY * room;
        }
        v.set(nx, ny);
    }
}
