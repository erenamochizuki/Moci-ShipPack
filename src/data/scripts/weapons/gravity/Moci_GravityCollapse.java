package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.RippleDistortion;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** 抚子 B 的两种炮共用同一个收炮时序。每次满功率射击只留下一个坍缩点。 */
final class Moci_GravityCollapse {
    enum Pattern { BLAST, STREAM }

    private static final float FULL = 0.99999f;
    private static final float INWARD = 0.385f, OUTWARD = 0.5f;
    private static final float RADIUS = 600f;
    static final float DRAW_RADIUS = 1.6f * RADIUS;
    private static final Color ICE = new Color(166, 215, 255);
    private final Pattern pattern;
    private final List<Burst> active = new ArrayList<>();
    private final Vector2f point = new Vector2f();
    private CombatEntityAPI target;
    private float damage;
    private float residualLight = 1f;

    Moci_GravityCollapse(Pattern pattern) { this.pattern = pattern; }

    List<Burst> active() { return active; }

    // 原生收炮余光持续一秒。把自绘光束的尾部提前收进爆点，避免九束叠白盖住冲击环。
    // 只影响画面，原生射线和伤害计时不变。爆炸结束后保持熄灭，直至下一轮。
    float visibleLevel(float nativeLevel) { return Math.min(nativeLevel, residualLight); }

    static final class Burst {
        final CombatEntityAPI target;
        final Vector2f local = new Vector2f();
        final Vector2f point;
        final float damage, radius, core, seed;
        float age;
        boolean detonated;

        Burst(Pattern pattern, CombatEntityAPI target, Vector2f at, float damage) {
            this.target = target;
            this.damage = damage;
            point = new Vector2f(at);
            Moci_GravityStreamEffect.toLocal(target, at, local);
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            seed = rng.nextFloat() * 251f;
            radius = RADIUS;
            core = pattern == Pattern.BLAST ? 22f + rng.nextFloat() * 11f : 70f;
        }

        /** 负数为收拢，过零那一帧伤害和白闪一起发生。 */
        float pulse() {
            return (age - INWARD) * (detonated ? 1f / OUTWARD : 1f / INWARD);
        }
    }

    void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon, List<BeamAPI> beams, float brightness) {
        if (engine.isPaused() || !(amount > 0f) || !Float.isFinite(amount)) return;
        ShipAPI ship = weapon.getShip();
        if (engine.isCombatOver() || !ship.isAlive() || !engine.isEntityInPlay(ship)) {
            active.clear();
            reset();
            return;
        }
        for (int i = active.size() - 1; i >= 0; i--) {
            Burst b = active.get(i);
            b.age += amount;
            residualLight = Math.max(0f, 1f - b.age * (1f / INWARD));
            if (b.target != null && engine.isEntityInPlay(b.target)) {
                Moci_GravityStreamEffect.toWorld(b.target, b.local, b.point);
            }
            if (!b.detonated && b.age >= INWARD) {
                b.detonated = true;
                detonate(engine, ship, b);
            }
            if (b.age >= INWARD + OUTWARD) active.remove(i);
        }

        if (weapon.isDisabled() || ship.isPhased() || ship.getFluxTracker().isOverloadedOrVenting()) {
            reset();
        } else if (weapon.getCooldownRemaining() <= 0f) {
            residualLight = 1f;
            // 低帧率下收炮首帧可能已经取不到射线，保留最后满功率帧的快照。
            if (weapon.isFiring() && brightness >= FULL) sample(weapon, beams);
            else reset();
        } else if (damage > 0f && brightness < FULL) {
            if (beams != null && !beams.isEmpty()) sample(weapon, beams);
            if (damage > 0f) active.add(new Burst(pattern, target, point, damage));
            reset();
        }
    }

    private void reset() {
        target = null;
        damage = 0f;
    }

    private void sample(WeaponAPI weapon, List<BeamAPI> beams) {
        reset();
        if (beams == null || beams.isEmpty()) return;
        double angle = Math.toRadians(weapon.getCurrAngle());
        float fx = (float) Math.cos(angle), fy = (float) Math.sin(angle);
        point.set(0f, 0f);
        for (int i = 0; i < beams.size(); i++) Vector2f.add(point, beams.get(i).getFrom(), point);
        point.scale(1f / beams.size());

        // 锥形九束共用炮口，按配置的偏转角选。平行五束角度相同，按横向距离选。
        List<Float> angles = pattern == Pattern.BLAST
                ? (weapon.getSlot().isHardpoint() ? weapon.getSpec().getHardpointAngleOffsets()
                        : weapon.getSpec().getTurretAngleOffsets()) : null;
        BeamAPI best = null;
        float bestOffset = Float.POSITIVE_INFINITY, total = 0f, selected = 0f;
        for (int i = 0; i < beams.size(); i++) {
            BeamAPI ray = beams.get(i);
            Vector2f from = ray.getFrom();
            float offset = angles != null && i < angles.size() ? Math.abs(angles.get(i))
                    : Math.abs((from.y - point.y) * fx - (from.x - point.x) * fy);
            DamageAPI stats = ray.getDamage();
            // getDamage() 是某一跳的伤害，不能当作秒伤。
            float dps = stats.getBaseDamage() * stats.getModifier().getModifiedValue();
            total += dps;
            boolean hit = ray.getDamageTarget() != null;
            if (best == null || (hit != (target != null) ? hit : offset < bestOffset)) {
                best = ray;
                bestOffset = offset;
                target = ray.getDamageTarget();
                selected = dps;
            }
        }
        if (target != null) {
            // 武器回调早于本帧碰撞。上一帧的碰撞端点才与命中目标对应。
            point.set(best.getRayEndPrevFrame());
        } else {
            float range = weapon.getRange();
            point.translate(fx * range, fy * range);
        }
        float peak = pattern == Pattern.BLAST ? total * 0.10f : selected * 0.75f;
        if (Float.isFinite(peak) && peak > 0f && Float.isFinite(point.x) && Float.isFinite(point.y)) damage = peak;
    }

    private static void detonate(CombatEngineAPI engine, ShipAPI ship, Burst b) {
        DamagingExplosionSpec spec = new DamagingExplosionSpec(0.1f, b.radius, b.core,
                b.damage, b.damage * 0.5f, CollisionClass.PROJECTILE_NO_FF, CollisionClass.PROJECTILE_NO_FF,
                0f, 0f, 0f, 0, Color.WHITE, Color.WHITE);
        spec.setDamageType(DamageType.ENERGY);
        spec.setShowGraphic(false);
        spec.setUseDetailedExplosion(false);
        spec.setSoundSetId("rifttorpedo_explosion");
        engine.spawnDamagingExplosion(spec, ship, new Vector2f(b.point), false);

        if (!engine.getViewport().isNearViewport(b.point, b.radius * 2f)) return;
        FogOfWarAPI fog = engine.getFogOfWar(0);
        if (fog != null && !fog.isVisible(b.point)) return;
        // 扩大冲击环时保留紧凑的闪光中心，避免整片目标被白光盖住。
        engine.addHitParticle(new Vector2f(b.point), new Vector2f(), 255f, 1f, 0.14f, Color.WHITE);
        engine.addSmoothParticle(new Vector2f(b.point), new Vector2f(), 450f, 0.55f, OUTWARD, ICE);
        RippleDistortion ripple = new RippleDistortion(new Vector2f(b.point), new Vector2f());
        ripple.setSize(b.radius);
        ripple.setIntensity(60f);
        ripple.setFrameRate(60f / OUTWARD);
        ripple.fadeInSize(0.2f);
        ripple.fadeOutIntensity(OUTWARD);
        DistortionShader.addDistortion(ripple);
    }
}
