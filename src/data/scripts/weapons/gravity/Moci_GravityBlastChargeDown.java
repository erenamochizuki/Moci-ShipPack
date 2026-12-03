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
 * 重力冲击收炮时沿锥形光束连续炸开的小爆炸，九条射线共用一只计时器。
 * 只在还没流走的那段光束上（尾部到各射线终点之间）炸开，画面用原作的月牙爆炸（Moci_CrescentBurstFx）。
 */
final class Moci_GravityBlastChargeDown {
    // 每组的间隔（战斗秒）和每组爆炸数（含上下限）。
    // 以上是剩余光束不短于 FULL_DENSITY_LENGTH 时的密度；光束越短，每组爆炸越少、间隔越长，
    // 近距离开火时爆炸不会挤成一团（数量约与剩余长度成正比，最低为满密度的 MIN_DENSITY）。
    private static final float GROUP_INTERVAL_MIN = 0.04f, GROUP_INTERVAL_MAX = 0.06f;
    private static final int BURSTS_MIN = 2, BURSTS_MAX = 4;
    private static final float FULL_DENSITY_LENGTH = 1000f;
    private static final float MIN_DENSITY = 0.2f;
    private static final float EXTRA_WIDTH = 60f; // 爆点可以落在光束白色主体两侧再往外的距离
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
    private float[] slopes = new float[0], lengths = new float[0];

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
        // 收炮时间是一秒，卡顿的一帧不能把整段爆炸一次放完
        untilNext -= Math.min(1f, amount);
        if (untilNext > 0f) return;

        // 光束坐标：中线方向，各射线的斜率和长度（沿中线量）
        double angle = Math.toRadians(weapon.getCurrAngle());
        float fx = (float) Math.cos(angle), fy = (float) Math.sin(angle);
        if (lengths.length < rays.size()) {
            lengths = new float[rays.size()];
            slopes = new float[rays.size()];
        }
        Vector2f muzzle = new Vector2f();
        for (BeamAPI ray : rays) Vector2f.add(muzzle, ray.getFrom(), muzzle);
        muzzle.scale(1f / rays.size());
        int count = 0;
        float reach = 0f, totalDps = 0f;
        for (BeamAPI ray : rays) {
            DamageAPI damage = ray.getDamage();
            // getDamage().getDamage() 只是当前 0.1 秒的伤害跳数，可能为 0
            totalDps += damage.getBaseDamage() * damage.getModifier().getModifiedValue();
            // 武器插件在碰撞之前运行：命中时上一帧的终点才是被挡住的位置
            Vector2f end = ray.getDamageTarget() != null && ray.getLengthPrevFrame() > 0f
                    ? ray.getRayEndPrevFrame() : ray.getTo();
            float dx = end.x - muzzle.x, dy = end.y - muzzle.y;
            float along = dx * fx + dy * fy;
            if (!(along > 0.01f) || !Float.isFinite(along)) continue;
            slopes[count] = (dy * fx - dx * fy) / along;
            lengths[count++] = along;
            reach = Math.max(reach, along);
        }
        // 与渲染器一致：收炮时尾部随亮度下降加速离开炮口
        float tail = reach * (float) Math.pow(1f - brightness, 1.5);
        float widthScale = (float) Math.pow(brightness, 0.65);
        float peak = totalDps * DAMAGE_FRACTION;
        float density = Math.max(MIN_DENSITY, Math.min(1f, (reach - tail) / FULL_DENSITY_LENGTH));

        do {
            if (count > 0 && peak > 0f && Float.isFinite(peak) && reach > tail) {
                // 密度一半给“每组几个”，一半给“组间多久”
                int explosions = random.nextInt(BURSTS_MIN, BURSTS_MAX + 1);
                float keep = (float) Math.sqrt(density);
                for (int i = 0; i < explosions; i++) {
                    if (random.nextFloat() > keep) continue;
                    Vector2f point = samplePoint(random, muzzle, fx, fy, tail, reach, widthScale, count);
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

    /** 在剩余光束段上随机取点；落点所在方向的射线已经被挡住时重抽。 */
    private Vector2f samplePoint(ThreadLocalRandom random, Vector2f muzzle, float fx, float fy,
                                 float tail, float reach, float widthScale, int count) {
        for (int attempt = 0; attempt < 8; attempt++) {
            float along = tail + (reach - tail) * random.nextFloat();
            float halfWidth = Moci_GravityBlastRenderer.coneRadius(along) * widthScale;
            float across = (2f * random.nextFloat() - 1f) * (halfWidth + EXTRA_WIDTH);
            int nearest = 0;
            for (int i = 1; i < count; i++) {
                if (Math.abs(across - slopes[i] * along) < Math.abs(across - slopes[nearest] * along)) nearest = i;
            }
            if (along > lengths[nearest]) continue;
            return new Vector2f(muzzle.x + fx * along - fy * across, muzzle.y + fy * along + fx * across);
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
