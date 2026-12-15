package data.scripts.weapons.render;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import com.fs.starfarer.combat.entities.Ship;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import org.lazywizard.lazylib.combat.CombatUtils;
import org.lazywizard.lazylib.MathUtils;
import org.lazywizard.lazylib.VectorUtils;
import org.lwjgl.util.vector.Vector2f;
import java.awt.Color;
import com.fs.graphics.particle.BaseParticle;
import com.fs.graphics.particle.NebulaParticle;
import com.fs.starfarer.combat.CombatEngine;
import com.fs.starfarer.renderers.fx.DetailedSmokeParticle;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.opengl.GL11;

/** Type 3 muzzle plume, direct armour impacts and anti-missile flak. */
public final class Moci_YamatoType3 implements OnHitEffectPlugin, ProximityExplosionEffect {
    private static final float IMPACT_FX_RADIUS = 100f;
    private static final Color IMPACT_DUST = new Color(106, 99, 91, 133);
    private static final float IMPULSE = 1900f;
    private static final String PROJECTILE_ID = "Moci_Yamato_maingun_shot_HE";
    private static final String SKIP_FLASH = "moci_type3_skip_damage_flash";
    private static final Color SPARK = new Color(255, 235, 184);
    private static final Color SILVER = new Color(224, 229, 240);

    public static void fire(CombatEngineAPI engine, WeaponAPI weapon, Vector2f mouth, float angle) {
        if (!weapon.getShip().hasListenerOfClass(ColdArmour.class))
            weapon.getShip().addListener(new ColdArmour());
        if (!engine.getViewport().isNearViewport(mouth, 350f)) return;
        ShipAPI ship = weapon.getShip();
        if (ship.isNoMuzzleFlash()) return;
        engine.spawnMuzzleFlashOrSmoke(ship, mouth,
                Global.getSettings().getWeaponSpec("Moci_Yamato_maingun_HE"), angle + 180f);
        float lateral = VectorUtils.rotate(Vector2f.sub(mouth, weapon.getLocation(), null), -angle).y;
        float lane = Math.max(-1f, Math.min(1f, lateral / 7f));
        float side = Math.abs(lane);
        Vector2f throat = MathUtils.getPointOnCircumference(mouth, 4f, angle);
        Vector2f head = MathUtils.getPointOnCircumference(mouth, 8f, angle);

        // At the mouth the two outside jets roll sideways into broad banks of soot.
        // The centre barrel fills the base while the shoulders advance on either side.
        Vector2f bulkVelocity = ship.getVelocity();
        Vector2f axis = MathUtils.getPointOnCircumference(new Vector2f(), 1f, angle);
        float turn = lane < -.5f ? -1f : 1f;
        vent(new SmokeFlow(throat, bulkVelocity, axis, 29f + 5f * side, 49f * lane + 5f, turn, Roll.ROOT));
        vent(new SmokeFlow(throat, bulkVelocity, axis, 58f + 7f * lane, 27f * lane - 5f, -turn, Roll.FOLD));

        // The central neck fills the space between the slower banks and the advancing front.
        SmokeFlow neck = new SmokeFlow(head, bulkVelocity, axis, 77f + 4f * lane, 11f * lane, -turn, Roll.FOLD);
        CombatEngine.getInstance().getSmokeParticles().add(new PlumeSmoke(neck));
        SmokeFlow leadingGas = new SmokeFlow(head, bulkVelocity, axis, 130f - 10f * side + 4f * lane, 12f * lane,
                turn, Roll.HEAD);
        SmokeFlow tip = new SmokeFlow(head, bulkVelocity, axis, 154f - 12f * side + 4f * lane, 9f * lane,
                -turn, Roll.TIP);
        Vector2f gas = new Vector2f(bulkVelocity.x + axis.x * leadingGas.forward,
                bulkVelocity.y + axis.y * leadingGas.forward);
        engine.spawnExplosion(head, gas, new Color(255, 214, 140), 34f, .16f);
        engine.addSmoothParticle(head, gas, 100f, .72f, .17f, new Color(255, 201, 139, 160));
        vent(leadingGas);
        vent(tip);
    }

    // Cooling and circulation times, diameters and final soot tint for each part of one jet.
    private enum Roll {
        ROOT(.48f, 2.18f, 22f, 76f, .42f, 60f, new Color(67, 59, 56)),
        FOLD(.69f, 2.04f, 20f, 64f, .60f, 54f, new Color(88, 72, 62)),
        HEAD(1.12f, 1.70f, 25f, 55f, 1.24f, 47f, new Color(70, 55, 49)),
        TIP(1.02f, 1.40f, 15f, 37f, 1.39f, 39f, new Color(75, 53, 45));

        final float heatTime, lifetime, startSize, endSize, momentumTime, spin;
        final Color soot;

        boolean carriesEmbers() {
            return this == HEAD || this == TIP;
        }

        Roll(float heatTime, float lifetime, float startSize, float endSize,
             float momentumTime, float spin, Color soot) {
            this.heatTime = heatTime;
            this.lifetime = lifetime;
            this.startSize = startSize;
            this.endSize = endSize;
            this.momentumTime = momentumTime;
            this.spin = spin;
            this.soot = soot;
        }
    }

    // All layers of a puff share one release point, velocity and spreading history.
    // Ship velocity is inherited once at ignition. Later ship movement does not pull the smoke along.
    private static final class SmokeFlow {
        final float x, y, bulkX, bulkY, axisX, axisY, forward, lateral, spin;
        final Roll roll;

        SmokeFlow(Vector2f origin, Vector2f bulk, Vector2f axis, float forward, float lateral, float turn, Roll roll) {
            x = origin.x;
            y = origin.y;
            bulkX = bulk.x;
            bulkY = bulk.y;
            axisX = axis.x;
            axisY = axis.y;
            this.forward = forward;
            this.lateral = lateral;
            this.spin = turn * roll.spin;
            this.roll = roll;
        }

        private static float driftTime(float age, float timeScale) {
            return -timeScale * (float) Math.expm1(-age / timeScale);
        }

        void place(BaseParticle particle, float age) {
            float advection = forward * (.10f * age + .90f * driftTime(age, roll.momentumTime));
            // Transverse velocity builds as the jet opens, then dies away.
            // The second, shorter decay gives a rounded shoulder without a timing switch.
            float spread = lateral * (driftTime(age, .78f) - .88f * driftTime(age, .125f));
            particle.setPos(x + bulkX * age + axisX * advection - axisY * spread,
                            y + bulkY * age + axisY * advection + axisX * spread);
            particle.setRotationSpeed(spin * (float) Math.exp(-age / .72f));
        }
    }

    private static void vent(SmokeFlow flow) {
        var group = CombatEngine.getInstance().getNebulaSmokeParticles();
        if (flow.roll != Roll.TIP) CombatEngine.getInstance().getSmokeParticles().add(new PlumeSmoke(flow));
        CoolingSmoke smoke = new CoolingSmoke(flow, false);
        CoolingSmoke flame = new CoolingSmoke(flow, true);
        flame.setAngle(smoke.getAngle());
        group.add(smoke);
        group.add(flame);
    }

    // Use the same particle and render batch as CombatEngineAPI.addSmokeParticle.
    // The dense backing expands as the surface folds cool.
    private static final class PlumeSmoke extends DetailedSmokeParticle {
        private final SmokeFlow flow;

        PlumeSmoke(SmokeFlow flow) {
            super(flow.roll == Roll.HEAD ? new Color(52, 35, 32) : new Color(35, 30, 32),
                    flow.roll.startSize * 1.90f, flow.roll.endSize * (flow.roll == Roll.HEAD ? 1.12f : 1.58f));
            this.flow = flow;
            flow.place(this, 0f);
            setMaxAge(flow.roll.lifetime);
            setBrightnessOverride(0f);
        }

        @Override public void advance(float amount) {
            super.advance(amount);
            float age = getAge();
            // Build optical density as the gas leaves the mouth, hold it while the
            // outer folds cool, then disperse the whole bank gradually.
            float release = Math.max(0f, (age / getMaxAge() - .52f) / .48f);
            float fill = Math.min(1f, age / .10f);
            setBrightnessOverride(fill * (1f - release * release * (3f - 2f * release)));
            flow.place(this, age);
        }
    }

    // The lit folds and dark smoke share the stock nebula atlas. Only their movement and
    // temperature are animated here. The engine handles particle growth, fading and rendering.
    private static final class CoolingSmoke extends NebulaParticle {
        private static final Color WHITE_HOT = new Color(255, 246, 206);
        private static final Color AMBER = new Color(255, 175, 78);
        private static final Color EMBER = new Color(165, 66, 41);
        private static final Color GLOWING_AMBER = new Color(255, 196, 95);
        private static final Color GLOWING_RED = new Color(247, 85, 30, 236);
        private static final Color DARK_EMISSION = new Color(90, 35, 18, 0);
        private final Roll roll;
        private final boolean emissive;
        private final SmokeFlow flow;

        CoolingSmoke(SmokeFlow flow, boolean emissive) {
            super(Global.getSettings().getSpriteName("misc", "nebula_particles"), WHITE_HOT, flow.roll.startSize,
                    emissive && flow.roll.carriesEmbers() ? flow.roll.endSize * .75f : flow.roll.endSize,
                    .87f, false, true);
            this.roll = flow.roll;
            this.flow = flow;
            this.emissive = emissive;
            flow.place(this, 0f);
            setMaxAge(emissive ? roll.heatTime : roll.lifetime);
            setRampUpPeriod(.018f);
            setBlendFunc(GL11.GL_SRC_ALPHA, emissive ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_ALPHA);
        }

        @Override public void advance(float amount) {
            super.advance(amount);
            float age = getAge();
            flow.place(this, age);

            float heatAge = Math.min(1f, age / roll.heatTime);
            if (roll.carriesEmbers()) {
                if (emissive) {
                    if (heatAge < .45f)
                        setColor(Misc.interpolateColor(WHITE_HOT, GLOWING_AMBER, heatAge / .45f));
                    else if (heatAge < .81f)
                        setColor(Misc.interpolateColor(GLOWING_AMBER, GLOWING_RED, (heatAge - .45f) / .36f));
                    else
                        setColor(Misc.interpolateColor(GLOWING_RED, DARK_EMISSION, (heatAge - .81f) / .19f));
                    return;
                }
                heatAge = Math.min(1f, heatAge / .77f);
            }
            if (heatAge < .27f)
                setColor(Misc.interpolateColor(WHITE_HOT, AMBER, heatAge / .27f));
            else if (heatAge < .62f)
                setColor(Misc.interpolateColor(AMBER, EMBER, (heatAge - .27f) / .35f));
            else
                setColor(Misc.interpolateColor(EMBER, emissive ? DARK_EMISSION : roll.soot,
                        (heatAge - .62f) / .38f));
        }
    }

    private static final class ColdArmour implements DamageDealtModifier {
        @Override public String modifyDamageDealt(Object param, CombatEntityAPI target, DamageAPI damage,
                Vector2f point, boolean shield) {
            if (shield || !(target instanceof Ship hull) || !(param instanceof DamagingProjectileAPI shot)
                    || !PROJECTILE_ID.equals(shot.getProjectileSpecId())) return null;
            var grid = hull.getArmorGrid();
            var decals = hull.getDecalRenderer();
            if (decals != null && grid.getListener() == decals) {
                // Vanilla uses lost armour for the hot layer and the remaining cell fraction for the scar.
                // The grid has already applied damage when it notifies this renderer.
                grid.setListener((x, y, hit, loss, primary, a, b, c) -> {
                    boolean cold = hull.getParamAboutToApplyDamage() instanceof DamagingProjectileAPI round
                            && PROJECTILE_ID.equals(round.getProjectileSpecId());
                    decals.o00000(x, y, hit, cold ? 0f : loss, primary, a, b, c);
                });
            }
            if (!hull.isSkipNextDamagedExplosion()) {
                hull.setSkipNextDamagedExplosion(true);
                shot.setCustomData(SKIP_FLASH, hull);
            }
            return null;
        }
    }

    // The original bright spark fan reached about 75 units (195 speed x .38 s).
    // Use that as the visual reference for the spray. In 2D, fan area is proportional
    // to its angle and the square of its radius.
    private static int impactParticleCount(int countAt75, float referenceArc, float arc) {
        float scale = IMPACT_FX_RADIUS / 75f;
        return Math.round(countAt75 * scale * scale * arc / referenceArc);
    }

    @Override public void onHit(DamagingProjectileAPI shot, CombatEntityAPI target, Vector2f point,
            boolean shields, ApplyDamageResultAPI result, CombatEngineAPI engine) {
        if (shields || !(target instanceof ShipAPI ship)) return;
        if (shot.getCustomData().remove(SKIP_FLASH) == ship && ship.isSkipNextDamagedExplosion()) {
            ship.setSkipNextDamagedExplosion(false);
        }
        pushHull(ship, point, shot.getFacing());
        if (!engine.getViewport().isNearViewport(point, 200f)) return;
        Vector2f drift = ship.getVelocity();
        float exit = shot.getFacing() + 180f;
        // Stock debris lives for 2 s (small) or 3 s (medium) and spawns up to one
        // sprite width off-centre. Allow room for that offset and the rotating sprite.
        float smallSpeed = (IMPACT_FX_RADIUS - 14f) / 2f;
        float mediumSpeed = (IMPACT_FX_RADIUS - 21f) / 3f;
        float smallArc = 156f, mediumArc = 112f, sparkArc = 194f, dustArc = 170f;
        engine.spawnDebrisSmall(point, drift, impactParticleCount(9, 70f, smallArc), exit, smallArc, .4f * smallSpeed, .6f * smallSpeed, 165f);
        engine.spawnDebrisMedium(point, drift, impactParticleCount(2, 56f, mediumArc), exit, mediumArc, .5f * mediumSpeed, .5f * mediumSpeed, 100f);
        int sparks = impactParticleCount(30, 152f, sparkArc);
        for (int i = 0; i < sparks; i++) {
            float life = MathUtils.getRandomNumberInRange(.25f, .57f);
            float size = MathUtils.getRandomNumberInRange(2f, 4.3f);
            float reach = (IMPACT_FX_RADIUS - size * .5f) * MathUtils.getRandomNumberInRange(.32f, 1f);
            float angle = exit + MathUtils.getRandomNumberInRange(-sparkArc * .5f, sparkArc * .5f);
            Vector2f velocity = MathUtils.getPointOnCircumference(drift, reach / life, angle);
            engine.addHitParticle(point, velocity, size, .95f, life, i % 3 == 0 ? SPARK : SILVER);
        }
        // Dust was added after the original impact. Use seven puffs at the reference radius.
        int puffs = impactParticleCount(7, dustArc, dustArc);
        for (int i = 0; i < puffs; i++) {
            float life = MathUtils.getRandomNumberInRange(.68f, 1.18f);
            float diameter = MathUtils.getRandomNumberInRange(16f, 30f);
            float growth = 1.9f;
            float reach = (IMPACT_FX_RADIUS - diameter * growth * .5f)
                    * MathUtils.getRandomNumberInRange(.40f, 1f);
            float angle = exit + MathUtils.getRandomNumberInRange(-dustArc * .5f, dustArc * .5f);
            Vector2f velocity = MathUtils.getPointOnCircumference(drift, reach / life, angle);
            engine.addNebulaSmokeParticle(point, velocity, diameter, growth, .08f, .48f, life, IMPACT_DUST);
        }
    }

    @Override public void onExplosion(DamagingProjectileAPI sensor, DamagingProjectileAPI shot) {
        // Vanilla also invokes the fuse on contact and at the end of flight.
        if (shot.didDamage() || shot.getDamageTarget() != null || shot.isFading()) return;
        Vector2f point = sensor.getLocation();
        for (MissileAPI missile : CombatUtils.getMissilesWithinRange(point, 100f)) {
            if (missile.getOwner() == shot.getOwner() || missile.isFading() || missile.didDamage()) continue;
            if (MathUtils.getDistance(point, missile.getLocation()) > 48f + missile.getCollisionRadius()) continue;
            float damage = shot.getBaseDamageAmount();
            DamagingExplosionSpec flak = new DamagingExplosionSpec(.1f, 200f, 125f, damage, damage * .5f,
                    CollisionClass.PROJECTILE_NO_FF, CollisionClass.PROJECTILE_NO_FF, 2.2f, 2.8f, .48f, 32,
                    new Color(255, 191, 89), new Color(255, 126, 37));
            flak.setDamageType(DamageType.HIGH_EXPLOSIVE);
            flak.setSoundSetId("explosion_flak");
            Global.getCombatEngine().spawnDamagingExplosion(flak, shot.getSource(), point);
            break;
        }
    }

    private static void pushHull(ShipAPI ship, Vector2f point, float angle) {
        float mass = ship.getMassWithModules();
        if (mass <= 0f || ship.isStation() || ship.isStationModule()) return;
        Vector2f direction = MathUtils.getPointOnCircumference(new Vector2f(), 1f, angle);
        float speed = IMPULSE / (mass + 100f);
        ship.getVelocity().translate(direction.x * speed, direction.y * speed);

        Vector2f arm = Vector2f.sub(point, ship.getLocation(), null);
        float radius = Math.max(1f, ship.getCollisionRadius());
        float lever = (arm.x * direction.y - arm.y * direction.x) / radius;
        float signedLever = Math.max(-1f, Math.min(1f, lever));
        // Leave a readable off-centre roll after the stock engines countersteer.
        float spin = (float) Math.toDegrees(18f * speed * signedLever / radius);
        ship.setAngularVelocity(ship.getAngularVelocity() + Math.max(-14f, Math.min(14f, spin)));
    }

}
