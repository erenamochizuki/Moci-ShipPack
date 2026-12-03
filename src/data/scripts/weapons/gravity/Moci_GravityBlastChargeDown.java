package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** One burst timer per mounted cannon, independent of the nine native beam callbacks. */
final class Moci_GravityBlastChargeDown {
    // 收炮：以下间隔以战斗秒计；每组数量是整门炮的合计，九束共用一只计时器。
    private static final float GROUP_INTERVAL_MIN = 0.04f, GROUP_INTERVAL_MAX = 0.06f;
    private static final int BURSTS_MIN = 2, BURSTS_MAX = 4; // 含上下限
    private static final float EXTRA_WIDTH_PER_SIDE = 100f; // 从当前束宽的两侧各向外扩展的距离
    // 伤害：每个爆点独立抽取外半径和满伤核心半径，单位为战斗距离；核心上限须小于外半径下限。
    private static final float BLAST_RADIUS_MIN = 40f, BLAST_RADIUS_MAX = 60f;
    private static final float CORE_RADIUS_MIN = 20f, CORE_RADIUS_MAX = 30f;
    private static final float DAMAGE_FRACTION = 0.10f; // 爆心伤害占全炮满功率合计秒伤的比例
    private static final float EDGE_DAMAGE_FRACTION = 0.50f; // 爆炸外缘相对爆心的伤害
    private static final float BLAST_DURATION = 0.10f; // 范围爆炸的持续时间（战斗秒）
    // 图集半径只控制视觉大小。两段爆炸声及其三档音量可在 data/config/sounds.json 中调整。
    private static final float FX_RADIUS_MIN = 17f, FX_RADIUS_MAX = 23f;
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

        float brightness = rays.get(0).getBrightness();
        if (weapon.getCooldownRemaining() <= 0f) {
            reachedFullPower = weapon.isFiring() && brightness >= 0.99999f;
            untilNext = 0f;
            return;
        }
        if (!(brightness > 0f)) reachedFullPower = false;
        if (!reachedFullPower || brightness >= 0.99999f) return;

        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (untilNext == 0f) untilNext = nextInterval(random);
        // The configured charge-down is one second even when a stalled frame spans more.
        untilNext -= Math.min(1f, amount);
        if (untilNext > 0f) return;

        double angle = Math.toRadians(weapon.getCurrAngle());
        float fx = (float) Math.cos(angle), fy = (float) Math.sin(angle);
        if (lengths.length < rays.size()) {
            lengths = new float[rays.size()];
            slopes = new float[rays.size()];
        }
        int count = 0;
        float longest = 0f, shortest = Float.MAX_VALUE, totalDps = 0f;
        for (BeamAPI ray : rays) {
            DamageAPI damage = ray.getDamage();
            // Beam.getDamage().getDamage() includes the current 0.1s damage tick and may be zero.
            totalDps += damage.getBaseDamage() * damage.getModifier().getModifiedValue();
            Vector2f start = ray.getFrom();
            Vector2f end = ray.getDamageTarget() != null && ray.getLengthPrevFrame() > 0f
                    ? ray.getRayEndPrevFrame() : ray.getTo();
            float dx = end.x - start.x, dy = end.y - start.y;
            float along = dx * fx + dy * fy;
            if (!(along > 0.01f) || !Float.isFinite(along)) continue;
            slopes[count] = (dy * fx - dx * fy) / along;
            lengths[count++] = along;
            longest = Math.max(longest, along);
            shortest = Math.min(shortest, along);
        }

        float peak = totalDps * DAMAGE_FRACTION;
        float widthScale = (float) Math.pow(brightness, 1.10);
        Vector2f muzzle = rays.get(0).getFrom();
        do {
            if (count > 0 && peak > 0f && Float.isFinite(peak)) {
                int explosions = random.nextInt(BURSTS_MIN, BURSTS_MAX + 1);
                for (int i = 0; i < explosions; i++) {
                    Vector2f point = samplePoint(random, muzzle, fx, fy, widthScale, count, longest, shortest);
                    detonate(engine, ship, point, peak, random);
                }
            }
            untilNext += nextInterval(random);
        } while (untilNext <= 0f);
    }

    private static float nextInterval(ThreadLocalRandom random) {
        return GROUP_INTERVAL_MIN + (GROUP_INTERVAL_MAX - GROUP_INTERVAL_MIN) * random.nextFloat();
    }

    private Vector2f samplePoint(ThreadLocalRandom random, Vector2f muzzle, float fx, float fy,
                                 float widthScale, int count, float longest, float shortest) {
        // Sample the tapering fan, then check the collision distance of the barrel covering
        // that part of it. With heavily occluded lanes the final sample uses their common reach.
        for (int attempt = 0; ; attempt++) {
            float along = random.nextFloat() * (attempt < 6 ? longest : shortest);
            float halfWidth = Moci_GravityBlastEffect.beamCoreRadius(along) * widthScale;
            float across = (2f * random.nextFloat() - 1f) * (halfWidth + EXTRA_WIDTH_PER_SIDE);
            float edge = Math.max(-halfWidth, Math.min(halfWidth, across));
            int nearest = 0;
            for (int i = 1; i < count; i++) {
                if (Math.abs(edge - slopes[i] * along) < Math.abs(edge - slopes[nearest] * along)) nearest = i;
            }
            if (along <= lengths[nearest]) {
                return new Vector2f(muzzle.x + fx * along - fy * across, muzzle.y + fy * along + fx * across);
            }
        }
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
        Moci_GravityBlastBurstFx.spawn(engine, point, FX_RADIUS_MIN + (FX_RADIUS_MAX - FX_RADIUS_MIN) * random.nextFloat());
    }
}
