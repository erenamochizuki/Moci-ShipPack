package data.shipsystems.scripts.phase;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EmpArcEntityAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI.SystemState;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import data.scripts.util.Moci_ExcelsiorUtil;
import java.awt.Color;
import java.util.List;
import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.RippleDistortion;
import org.dark.shaders.light.LightShader;
import org.dark.shaders.light.StandardLight;
import org.lwjgl.util.vector.Vector2f;

public class Moci_PhaseShuntDriveStats extends BaseShipSystemScript {

    public static final float BASE_RANGE = 700f;
    public static final Color COLOR1 = new Color(103, 173, 255, 150);
    public static final Color COLOR2 = new Color(179, 111, 250);
    public static final Color COLOR3 = new Color(191, 238, 255);

    private static final Vector2f ZERO = new Vector2f();

    /** Room is net of the native activation fee. It has already been charged in IN. */
    public static boolean fitsAutoShunt(float room, float gain) {
        return Float.isFinite(gain) && gain >= 0f && gain <= room - 72f;
    }

    private boolean activated;
    private float total = 0f;

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        ShipAPI ship = (ShipAPI) stats.getEntity();

        if ((state == State.IN || state == State.ACTIVE) && !activated) {
            activated = true;
            CombatEngineAPI engine = Global.getCombatEngine();
            // The native activation fee has already been paid by the time IN runs.
            float range = effectiveRange(ship, 0f);
            List<CombatEntityAPI> targets = Moci_ExcelsiorUtil.shuntTargets(ship, range);
            total = 0f;
            if (ship.getShipAI() != null) {
                // Weapons, newly spawned rounds and changing damage can invalidate the pilot's scan.
                // Recheck the entire real set before touching any projectile. Never give free interception.
                float gain = 0f;
                for (CombatEntityAPI target : targets) gain += Moci_ExcelsiorUtil.shuntValue(target);
                if (!fitsAutoShunt(ship.getMaxFlux() - ship.getCurrFlux(), gain)) return;
            }
            for (CombatEntityAPI target : targets) {
                float power = Moci_ExcelsiorUtil.shuntValue(target);
                total += power;
                returnArc(engine, ship, target, power);
                ship.getFluxTracker().increaseFlux(power, true);
                if (target instanceof MissileAPI missile) missile.interruptContrail();
                engine.removeEntity(target);
            }
            pulse(engine, ship, range, total);
        }
        if (state == State.OUT && activated) {
            activated = false;
            // One return per pulse. Empty activations play only the opening cue in the system spec.
            if (total > 0f) {
                float charge = Math.min(1f, (float) Math.sqrt(total) * (1f / 40f));
                String sound = total >= 800f ? "moci_sys_excelsior_surge" : "moci_sys_excelsior_capture";
                Global.getSoundPlayer().playSound(sound, 1.06f - .10f * charge,
                        .57f + .43f * charge, ship.getLocation(), ship.getVelocity());
            }
        }
    }

    /** Radius at the instant the next pulse would remove its targets, shared by the reticle and pilot. */
    public static float range(ShipAPI ship) {
        ShipSystemAPI drive = ship.getSystem();
        float fee = drive == null || drive.isActive() ? 0f : drive.getFluxPerUse();
        return effectiveRange(ship, fee);
    }

    private static float effectiveRange(ShipAPI ship, float fee) {
        MutableShipStatsAPI stats = ship.getMutableStats();
        float radius = baseRange(ship.getCurrFlux(), fee, stats.getFluxCapacity().getBaseValue());
        return stats.getSystemRangeBonus().computeEffective(radius);
    }

    public static float baseRange(float flux, float fee, float capacity) {
        float level = Math.max(0f, flux + fee) / Math.max(1f, capacity);
        return BASE_RANGE / (1f + level);
    }

    private static void returnArc(CombatEngineAPI engine, ShipAPI ship, CombatEntityAPI target, float power) {
        Vector2f start = new Vector2f(target.getLocation());
        float energy = Math.min(1f, (float) Math.sqrt(power) * .035f);
        var style = new EmpArcEntityAPI.EmpArcParams();
        style.glowSizeMult = .52f;
        style.glowAlphaMult = .65f;
        style.movementDurOverride = .16f;
        style.brightSpotFullFraction = .16f;
        style.nonBrightSpotMinBrightness = .32f;
        var arc = engine.spawnEmpArcVisual(start, null, ship.getLocation(), ship,
                1f + energy * 3f, COLOR2, COLOR3, style);
        arc.setRenderGlowAtEnd(false);
        arc.setSingleFlickerMode(true);
        engine.addHitParticle(start, ZERO, 15f + 22f * energy, .85f, .11f, COLOR3);
        Vector2f flow = Vector2f.sub(ship.getLocation(), start, null);
        flow.scale(5f);
        engine.addSmoothParticle(start, flow, 23f + 31f * energy, .72f, .20f, COLOR1);
        if (power >= 120f) {
            RippleDistortion ripple = new RippleDistortion(start, ZERO);
            ripple.setSize(50f + 85f * energy);
            ripple.setIntensity(3f + 6f * energy);
            ripple.fadeInSize(.12f);
            ripple.fadeOutIntensity(.21f);
            DistortionShader.addDistortion(ripple);
        }
    }

    private static void pulse(CombatEngineAPI engine, ShipAPI ship, float range, float total) {
        float charge = Math.min(1f, (float) Math.sqrt(total) * .025f);
        StandardLight light = new StandardLight(ship.getLocation(), ship.getVelocity(), ZERO, ship);
        light.setIntensity(.12f + .2f * charge);
        light.setSize(143f + 100f * charge);
        light.setColor(COLOR1);
        light.fadeOut(.23f);
        LightShader.addLight(light);
        engine.addSmoothParticle(ship.getLocation(), ship.getVelocity(), 160f, .26f, .21f, COLOR1);
        // Segmented ring collapses towards the hull. The center stays clear enough to see the guns.
        for (int i = 0; i < 64; i++) {
            float theta = (float) (i * (Math.PI / 32.0));
            float x = (float) Math.cos(theta) * range, y = (float) Math.sin(theta) * range;
            Vector2f p = new Vector2f(ship.getLocation().x + x, ship.getLocation().y + y);
            Vector2f velocity = new Vector2f(ship.getVelocity().x - 3.4f * x, ship.getVelocity().y - 3.4f * y);
            engine.addSmoothParticle(p, velocity, 14f + 15f * charge, .65f, .26f, (i & 3) == 0 ? COLOR3 : COLOR2);
        }
        if (total > 0f) {
            Vector2f at = new Vector2f(ship.getLocation().x, ship.getLocation().y + 60f);
            engine.addFloatingText(at, "+" + Math.round(total) + " 幅能", 16f, COLOR3, ship, 0f, 0f);
        }
    }

    @Override
    public void unapply(MutableShipStatsAPI stats, String id) {
        activated = false;
    }

    @Override
    public String getInfoText(ShipSystemAPI system, ShipAPI ship) {
        if ((system == null) || (ship == null)) {
            return null;
        }
        if (system.isOutOfAmmo()) {
            return null;
        }
        if (ship.getFluxTracker().isOverloadedOrVenting()) {
            return null;
        }
        if (!ship.isAlive()) {
            return null;
        }

        if (system.getState() == SystemState.IDLE) {
            float range = range(ship);

            float currTotal = 0f;
            for (CombatEntityAPI target : Moci_ExcelsiorUtil.shuntTargets(ship, range)) {
                currTotal += Moci_ExcelsiorUtil.shuntValue(target);
            }

            if (currTotal > 0f && currTotal + system.getFluxPerUse() > ship.getMaxFlux() - ship.getCurrFlux()) {
                return "可分流 - 过载风险";
            }
            if (currTotal >= 6000f) {
                return "可分流 - 极高";
            } else if (currTotal >= 4000f) {
                return "可分流 - 很高";
            } else if (currTotal >= 2400f) {
                return "可分流 - 高";
            } else if (currTotal >= 1200f) {
                return "可分流 - 中";
            } else if (currTotal >= 400f) {
                return "可分流 - 低";
            } else if (currTotal > 0f) {
                return "可分流 - 微量";
            } else {
                return "可分流 - 无目标";
            }
        }

        return null;
    }
}


