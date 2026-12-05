package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import data.scripts.visual.Moci_CrescentBurstFx;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 引力奔流收炮时沿光路连续炸开的小爆炸，做法沿用重力冲击（Moci_GravityBlastChargeDown），
 * 改成平行光束的取点方式：只在还没流走的那段光束上（尾部到终点之间）炸开，画面用原作的月牙爆炸（Moci_CrescentBurstFx）。
 */
final class Moci_GravityStreamChargeDown {
    // 每组的间隔（战斗秒）和每组爆炸数（含上下限），整门炮共用一只计时器。
    // 以上是剩余光束不短于 FULL_DENSITY_LENGTH 时的密度；光束越短，每组爆炸越少、间隔越长，
    // 近距离开火时爆炸不会挤成一团（数量约与剩余长度成正比，最低为满密度的 MIN_DENSITY）。
    private static final float GROUP_INTERVAL_MIN = 0.04f, GROUP_INTERVAL_MAX = 0.06f;
    private static final int BURSTS_MIN = 2, BURSTS_MAX = 4;
    private static final float FULL_DENSITY_LENGTH = 1000f;
    private static final float MIN_DENSITY = 0.2f;
    private static final float BEAM_HALF_WIDTH = 60f;  // 光束主体半宽，随亮度收窄
    private static final float EXTRA_WIDTH = 45f;       // 爆点可以落在光束两侧再往外的距离
    // 伤害：外半径和满伤核心半径；爆心伤害为全炮满功率合计秒伤的 10%，外缘为爆心的一半
    private static final float BLAST_RADIUS_MIN = 45f, BLAST_RADIUS_MAX = 65f;
    private static final float CORE_RADIUS_MIN = 22f, CORE_RADIUS_MAX = 33f;
    private static final float DAMAGE_FRACTION = 0.10f;
    private static final float EDGE_DAMAGE_FRACTION = 0.50f;
    private static final float BLAST_DURATION = 0.10f;
    // 画面：月牙爆炸的火球半径和寿命，以及几颗溅出的火星
    private static final float FX_RADIUS_MIN = 28f, FX_RADIUS_MAX = 38f;
    private static final float FX_LIFE = 0.6f;
    private static final Color SPARK = new Color(255, 178, 92);
    private static final String BURST_SOUND = "moci_wpn_gravity_blast_burst";

    private boolean reachedFullPower;
    private float untilNext;
    private float[] lateral = new float[0], ends = new float[0];

    void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine.isPaused() || !(amount > 0f) || !Float.isFinite(amount)) return;
        List<BeamAPI> rays = weapon.getBeams();
        ShipAPI ship = weapon.getShip();
        if (rays == null || rays.isEmpty() || weapon.isDisabled() || ship.isPhased()
                || !ship.isAlive() || !engine.isEntityInPlay(ship) || engine.isCombatOver()
                || ship.getFluxTracker().isOverloadedOrVenting()) {
            reachedFullPower = false;
            return;
        }

        float brightness = 0f;
        for (BeamAPI ray : rays) brightness = Math.max(brightness, ray.getBrightness());
        if (weapon.getCooldownRemaining() <= 0f) {
            reachedFullPower = weapon.isFiring() && brightness >= 0.99999f;
            untilNext = 0f;
            return;
        }
        if (!(brightness > 0f)) reachedFullPower = false;
        if (!reachedFullPower || brightness >= 0.99999f) return;

        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (untilNext == 0f) untilNext = nextInterval(random, 1f);
        untilNext -= Math.min(1f, amount);
        if (untilNext > 0f) return;

        // 光束坐标：中线方向、各射线的横向位置和终点
        double angle = Math.toRadians(weapon.getCurrAngle());
        float fx = (float) Math.cos(angle), fy = (float) Math.sin(angle);
        Vector2f center = new Vector2f();
        for (BeamAPI ray : rays) Vector2f.add(center, ray.getFrom(), center);
        center.scale(1f / rays.size());
        if (ends.length < rays.size()) {
            ends = new float[rays.size()];
            lateral = new float[rays.size()];
        }
        float reach = 0f, totalDps = 0f;
        for (int i = 0; i < rays.size(); i++) {
            BeamAPI ray = rays.get(i);
            DamageAPI damage = ray.getDamage();
            totalDps += damage.getBaseDamage() * damage.getModifier().getModifiedValue();
            // 武器插件在碰撞之前运行：命中时上一帧的终点才是被挡住的位置
            Vector2f end = ray.getDamageTarget() != null && ray.getLengthPrevFrame() > 0f
                    ? ray.getRayEndPrevFrame() : ray.getTo();
            Vector2f from = ray.getFrom();
            lateral[i] = (from.x - center.x) * -fy + (from.y - center.y) * fx;
            ends[i] = Math.max(0f, (end.x - center.x) * fx + (end.y - center.y) * fy);
            reach = Math.max(reach, ends[i]);
        }
        // 与渲染器一致：收炮时尾部随亮度下降加速离开炮口
        float tail = reach * (float) Math.pow(1f - brightness, 1.5);
        float halfWidth = BEAM_HALF_WIDTH * (float) Math.pow(brightness, 0.65);
        float peak = totalDps * DAMAGE_FRACTION;
        float density = Math.max(MIN_DENSITY, Math.min(1f, (reach - tail) / FULL_DENSITY_LENGTH));

        do {
            if (peak > 0f && Float.isFinite(peak) && reach > tail) {
                // 密度一半给“每组几个”，一半给“组间多久”
                int explosions = random.nextInt(BURSTS_MIN, BURSTS_MAX + 1);
                float keep = (float) Math.sqrt(density);
                for (int i = 0; i < explosions; i++) {
                    if (random.nextFloat() > keep) continue;
                    Vector2f point = samplePoint(random, center, fx, fy, tail, halfWidth, rays.size());
                    if (point != null) detonate(engine, ship, point, peak, random);
                }
            }
            untilNext += nextInterval(random, density);
        } while (untilNext <= 0f);
    }

    private static float nextInterval(ThreadLocalRandom random, float density) {
        float base = GROUP_INTERVAL_MIN + (GROUP_INTERVAL_MAX - GROUP_INTERVAL_MIN) * random.nextFloat();
        return base / (float) Math.sqrt(density);
    }

    /** 在剩余光束段上随机取点；落点所在一侧的射线已经被挡住时重抽。 */
    private Vector2f samplePoint(ThreadLocalRandom random, Vector2f center, float fx, float fy,
                                 float tail, float halfWidth, int count) {
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            lo = Math.min(lo, lateral[i]);
            hi = Math.max(hi, lateral[i]);
        }
        lo -= halfWidth + EXTRA_WIDTH;
        hi += halfWidth + EXTRA_WIDTH;
        for (int attempt = 0; attempt < 8; attempt++) {
            float across = lo + (hi - lo) * random.nextFloat();
            int nearest = 0;
            for (int i = 1; i < count; i++) {
                if (Math.abs(across - lateral[i]) < Math.abs(across - lateral[nearest])) nearest = i;
            }
            float end = ends[nearest];
            if (end <= tail) continue;
            float along = tail + (end - tail) * random.nextFloat();
            return new Vector2f(center.x + fx * along - fy * across, center.y + fy * along + fx * across);
        }
        return null;
    }

    private static void detonate(CombatEngineAPI engine, ShipAPI ship, Vector2f point, float peak,
                                 ThreadLocalRandom random) {
        float radius = BLAST_RADIUS_MIN + (BLAST_RADIUS_MAX - BLAST_RADIUS_MIN) * random.nextFloat();
        float core = CORE_RADIUS_MIN + (CORE_RADIUS_MAX - CORE_RADIUS_MIN) * random.nextFloat();
        DamagingExplosionSpec spec = new DamagingExplosionSpec(BLAST_DURATION, radius, core,
                peak, peak * EDGE_DAMAGE_FRACTION, CollisionClass.PROJECTILE_NO_FF, CollisionClass.PROJECTILE_NO_FF,
                0f, 0f, 0f, 0, Color.WHITE, Color.WHITE);
        spec.setSoundSetId(BURST_SOUND);
        spec.setDamageType(DamageType.ENERGY);
        spec.setShowGraphic(false);
        spec.setUseDetailedExplosion(false);
        engine.spawnDamagingExplosion(spec, ship, point, false);
        spawnFx(engine, point, FX_RADIUS_MIN + (FX_RADIUS_MAX - FX_RADIUS_MIN) * random.nextFloat(), random);
    }

    private static void spawnFx(CombatEngineAPI engine, Vector2f point, float radius, ThreadLocalRandom random) {
        if (!engine.getViewport().isNearViewport(point, 2.7f * radius)) return;
        FogOfWarAPI fog = engine.getFogOfWar(0);
        if (fog != null && !fog.isVisible(point)) return;
        Moci_CrescentBurstFx.spawn(engine, point, radius, FX_LIFE);
        double heading = random.nextDouble(2.0 * Math.PI);
        for (int i = 0; i < 3; i++) {
            double angle = heading + i * (2.0 * Math.PI / 3.0) + random.nextDouble(-0.36, 0.36);
            float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle);
            float offset = radius * (0.55f + 0.18f * random.nextFloat());
            float speed = radius * (2.3f + 1.1f * random.nextFloat());
            engine.addHitParticle(new Vector2f(point.x + dx * offset, point.y + dy * offset),
                    new Vector2f(dx * speed, dy * speed), Math.max(2f, 0.15f * radius), 0.85f,
                    0.21f + 0.12f * random.nextFloat(), SPARK);
        }
    }
}
