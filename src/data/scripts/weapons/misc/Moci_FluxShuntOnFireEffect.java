package data.scripts.weapons.misc;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.OnFireEffectPlugin;
import com.fs.starfarer.api.combat.OnHitEffectPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import data.scripts.everyframe.Moci_ExcelsiorTrails;
import data.subsystems.excelsior.Moci_ExcelsiorManeuvers;
import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.RippleDistortion;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/** Excelsior's six shunt bands. Only the two real mounts fire a disposable trigger projectile. */
public class Moci_FluxShuntOnFireEffect implements OnFireEffectPlugin, OnHitEffectPlugin {
    public static final String RAIL = "Moci_excelsiorcannon";
    public static final String ROTARY = "Moci_excelsiormg";
    private static final Color VAPOR = new Color(65, 91, 152, 88);
    private static final Color ASH = new Color(146, 69, 40, 68);
    public static int tier(float flux) {
        if (flux >= 6000f) return 5;
        if (flux >= 4000f) return 4;
        if (flux >= 2400f) return 3;
        if (flux >= 1200f) return 2;
        return flux >= 400f ? 1 : 0;
    }

    public static String roundId(boolean rotary, int level) {
        return (rotary ? ROTARY : RAIL) + Moci_ExcelsiorBand.at(level).suffix;
    }

    public static int damage(boolean rotary, int level) {
        return Math.round(Global.getSettings().getWeaponSpec(roundId(rotary, level)).getDerivedStats().getDamagePerShot());
    }

    /** One ship-local modifier, restricted to the six real rotary rounds. */
    public static final class ShieldBreaker implements DamageDealtModifier {
        private static final String BONUS = "Moci_excelsior_rotary_shield";

        @Override
        public String modifyDamageDealt(Object param, CombatEntityAPI target, DamageAPI damage,
                                        Vector2f point, boolean shieldHit) {
            if (!shieldHit || !(param instanceof DamagingProjectileAPI shot)) return null;
            String id = shot.getProjectileSpecId();
            Moci_ExcelsiorBand band = Moci_ExcelsiorBand.fromRound(id);
            if (band == null || !band.isRotaryRound(id)) return null;
            float base = damage.getBaseDamage();
            if (base <= 0f) return null;
            // Flat shield-only bonus before other multipliers, without changing the projectile's EMP.
            damage.getModifier().modifyMult(BONUS, 1f + band.shieldBonus() / base);
            return BONUS;
        }
    }

    public static float dischargeCost(boolean rotary, int level, float baseDamage) {
        return rotary ? .5f * Math.max(0f, baseDamage - 8f) : 26f * level;
    }

    @Override
    public void onFire(DamagingProjectileAPI trigger, WeaponAPI weapon, CombatEngineAPI engine) {
        if (trigger == null || weapon == null || trigger.getSource() == null) return;
        ShipAPI ship = trigger.getSource();
        boolean rotary = ROTARY.equals(weapon.getId());
        if (!rotary && !RAIL.equals(weapon.getId())) return;
        // Only dispatch the two inert triggers, never a real tier projectile fired through the same mount.
        if (!(weapon.getId() + "_shot").equals(trigger.getProjectileSpecId())) return;
        engine.removeEntity(trigger);
        if (Moci_ExcelsiorManeuvers.turning(ship)) return;

        int level = tier(ship.getCurrFlux());
        Vector2f mouth = new Vector2f(weapon.getFirePoint(0));
        // BALLISTIC_AS_BEAM triggers can report a zero facing until their first update.
        float spread = rotary ? weapon.getCurrSpread() * .5f : 0f;
        float angle = weapon.getCurrAngle() + (rotary ? MathUtils.getRandomNumberInRange(-spread, spread) : 0f);
        if (rotary && !ship.hasListenerOfClass(ShieldBreaker.class)) ship.addListener(new ShieldBreaker());
        CombatEntityAPI round = engine.spawnProjectile(ship, weapon, roundId(rotary, level),
                mouth, angle, ship.getVelocity());
        if (!(round instanceof DamagingProjectileAPI shot)) return;
        // Trigger weapons have zero native cost. Charge only the discharge at the band actually fired.
        ship.getFluxTracker().decreaseFlux(dischargeCost(rotary, level, shot.getBaseDamageAmount()));
        Moci_ExcelsiorBand band = Moci_ExcelsiorBand.at(level);
        Moci_ExcelsiorTrails.track(engine, shot, rotary, band);
        Vector2f velocity = ship.getVelocity();
        Global.getSoundPlayer().playSound(band.discharge(rotary), 1f, rotary ? .76f : .96f, mouth, velocity);
        if (!engine.getViewport().isNearViewport(mouth, 210f)) return;
        Color fringe = band.color(rotary);
        Color core = band.core(rotary);
        float size = rotary ? 9f + 1.4f * level : (19f + 5f * level) * band.cannonScale(shot);
        if (!rotary) cannonFlash(engine, mouth, velocity, angle, size, level, fringe, core);
        engine.addHitParticle(mouth, velocity, size, .92f, rotary ? .05f : .088f, core);
        engine.addSmoothParticle(mouth, velocity, size * 2.2f, .44f, rotary ? .082f : .135f, fringe);
        if (level >= 2) {
            Vector2f vent = MathUtils.getPointOnCircumference(velocity, 78f, angle);
            engine.addNebulaParticle(mouth, vent, size * .65f, 1.75f, .08f, .1f,
                    rotary ? .16f : .31f, rotary ? ASH : VAPOR);
        }
        // Keep rapid fire compact. Muzzle arcs are visual only, independent of the shot's EMP.
        switch (band) {
            case NEEDLE -> sparks(engine, mouth, velocity, angle, 6f, rotary ? 1 : 3, 185f, core);
            case FLASH -> sparks(engine, mouth, velocity, angle, 31f, rotary ? 3 : 9, 270f, fringe);
            case SPLIT, HELIX -> {
                float split = band == Moci_ExcelsiorBand.SPLIT ? 27f : 86f;
                for (int side = -1; side <= 1; side += 2) {
                    sparks(engine, mouth, velocity, angle + side * split, 7f, rotary ? 2 : 6, 238f, fringe);
                }
            }
            case ARC, SURGE -> {
                boolean surge = band == Moci_ExcelsiorBand.SURGE;
                sparks(engine, mouth, velocity, angle, surge ? 64f : 25f, rotary ? 4 : 14, 318f, core);
                if (!rotary || surge) {
                    Vector2f tip = MathUtils.getPointOnCircumference(mouth, rotary ? 18f : size * (surge ? 1.58f : 1.13f), angle);
                    var arc = engine.spawnEmpArcVisual(mouth, null, tip, null, rotary ? .8f : 2f, fringe, core);
                    arc.setRenderGlowAtEnd(false);
                    arc.setSingleFlickerMode(true);
                }
                if (!rotary && surge) {
                    ripple(mouth, velocity, size * 2.12f, 6.5f);
                    for (int side = -1; side <= 1; side += 2) {
                        sparks(engine, mouth, velocity, angle + side * 102f, 6f, 7, 225f, band.tail(false));
                    }
                }
            }
        }
    }

    @Override
    public void onHit(DamagingProjectileAPI shot, CombatEntityAPI target, Vector2f point, boolean shieldHit,
                      ApplyDamageResultAPI result, CombatEngineAPI engine) {
        if (point == null || shot == null) return;
        String id = shot.getProjectileSpecId();
        Moci_ExcelsiorBand band = Moci_ExcelsiorBand.fromRound(id);
        if (band == null) return;
        boolean rotary = band.isRotaryRound(id);
        // Ion-cannon rules: only unshielded ship hits. Combat resolution must also run off camera.
        if (!rotary && !shieldHit && target instanceof ShipAPI
                && MathUtils.getRandom().nextFloat() < band.arcChance()) {
            engine.spawnEmpArc(shot.getSource(), point, target, target, DamageType.ENERGY,
                    shot.getDamageAmount(), shot.getEmpAmount(), 100000f, "tachyon_lance_emp_impact",
                    10f + 2f * band.ordinal(), band.color(false), Color.WHITE);
        }
        if (!engine.getViewport().isNearViewport(point, 230f)) return;
        float power = band.ordinal() * .2f;
        Vector2f velocity = target == null ? new Vector2f() : target.getVelocity();
        float angle = shot.getFacing() + 180f;
        Color tint = band.color(rotary);
        Color center = band.core(rotary);
        float scale = (rotary ? 14f : 37f * band.cannonScale(shot)) * (.72f + power);
        engine.addHitParticle(point, velocity, scale, 1f, rotary ? .07f : .13f, center);
        engine.addSmoothParticle(point, velocity, scale * 2f, .53f, rotary ? .12f : .24f, tint);
        if (shieldHit) {
            for (int side = -1; side <= 1; side += 2) {
                sparks(engine, point, velocity, angle + side * 83f, 9f, rotary ? 2 : 6, 235f, tint);
            }
        } else {
            sparks(engine, point, velocity, angle, 23f + 55f * power, rotary ? 2 + band.ordinal() : 5 + 2 * band.ordinal(), rotary ? 145f : 290f, center);
            engine.addNebulaParticle(point, velocity, scale, 1.6f, .08f, .13f, rotary ? .21f : .47f, rotary ? ASH : VAPOR);
        }
        if (!rotary && power >= .6f) ripple(point, velocity, scale * 1.65f, 4f + power * 6f);
        if (!rotary || MathUtils.getRandom().nextFloat() < .27f) {
            Global.getSoundPlayer().playSound(band.hit(shieldHit), rotary ? 1.32f : 1f,
                    rotary ? .31f : .7f, point, velocity);
        }
    }

    /** Brief axial flash and lateral corona. These do not spawn damaging entities or another round. */
    private static void cannonFlash(CombatEngineAPI engine, Vector2f muzzle, Vector2f motion, float angle,
                                    float size, int level, Color fringe, Color core) {
        Vector2f tip = MathUtils.getPointOnCircumference(muzzle, size * .38f, angle);
        float duration = .05f + .011f * level;
        engine.spawnExplosion(tip, motion, fringe, size * (1.02f + .126f * level), duration);
        engine.addSmoothParticle(tip, motion, size * (2.25f + .42f * level), .22f + .022f * level, duration, fringe);
        for (int i = 1; i <= 6; i++) {
            Vector2f along = MathUtils.getPointOnCircumference(tip, size * .218f * i, angle);
            engine.addHitParticle(along, motion, size * (.80f - i * .09f), .72f, duration * .78f, core);
        }
        if (level < 2) return;
        for (int side = -1; side <= 1; side += 2) {
            Vector2f flare = MathUtils.getPointOnCircumference(muzzle, .32f * size, angle + 90f * side);
            Vector2f jet = MathUtils.getPointOnCircumference(motion, 325f, angle + 112f * side);
            engine.addHitParticle(flare, jet, size * .32f, .80f, duration, core);
            engine.addSmoothParticle(flare, jet, .65f * size, .53f, duration * 1.17f, fringe);
        }
        int count = 4 + level * 3;
        for (int i = 0; i < count; i++) {
            float axis = angle + MathUtils.getRandomNumberInRange(-110f, 110f);
            Vector2f speed = MathUtils.getPointOnCircumference(motion, MathUtils.getRandomNumberInRange(90f, 430f), axis);
            engine.addHitParticle(tip, speed, size * MathUtils.getRandomNumberInRange(.065f, .134f),
                    .94f, MathUtils.getRandomNumberInRange(.10f, .26f), (i & 1) == 0 ? core : fringe);
        }
    }

    private static void ripple(Vector2f point, Vector2f velocity, float size, float intensity) {
        RippleDistortion ring = new RippleDistortion(point, velocity);
        ring.setIntensity(intensity);
        ring.setSize(size);
        ring.fadeInSize(.13f);
        ring.fadeOutIntensity(.21f);
        DistortionShader.addDistortion(ring);
    }

    private static void sparks(CombatEngineAPI engine, Vector2f point, Vector2f motion, float axis, float arc,
                               int count, float speed, Color color) {
        for (int i = 0; i < count; i++) {
            float a = axis + MathUtils.getRandomNumberInRange(-arc, arc);
            float v = speed * MathUtils.getRandomNumberInRange(.35f, 1f);
            Vector2f velocity = MathUtils.getPointOnCircumference(motion, v, a);
            engine.addHitParticle(point, velocity, MathUtils.getRandomNumberInRange(1.4f, 3.6f), .91f,
                    MathUtils.getRandomNumberInRange(.07f, .21f), color);
        }
    }
}
