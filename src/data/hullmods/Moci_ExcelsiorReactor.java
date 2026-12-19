package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.ShipSystemAPI.SystemState;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.util.IntervalUtil;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;
import data.scripts.util.Moci_ExcelsiorMulti;
import data.scripts.util.Moci_ExcelsiorUtil;
import java.awt.Color;
import java.util.List;
import org.dark.shaders.light.LightShader;
import org.dark.shaders.light.StandardLight;
import org.lazywizard.lazylib.MathUtils;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lazywizard.lazylib.combat.CombatUtils;
import org.lazywizard.lazylib.combat.entities.AnchoredEntity;
import org.lwjgl.util.vector.Vector2f;

public class Moci_ExcelsiorReactor extends BaseHullMod {

    public static final float BEAM_DAMAGE_REDUCTION = 50f;
    public static final float EMP_DAMAGE_REDUCTION = 50f;
    public static final float BEAM_TO_FLUX_MULT = 1f;
    public static final float OVERLOAD_MULT = 50f;
    public static final float VENT_BONUS = 200f;

    private static final String ARC_TIMER = "moci.excelsior.reactor.timer";
    private static final String INDICATORS = "Moci_IndicatorRendererObject";

    private static final Color VENT_COLOR_CORE = new Color(255, 100, 175);
    private static final Color VENT_COLOR_CORE_DARK = new Color(150, 0, 50);
    private static final Color VENT_COLOR_FRINGE = new Color(225, 0, 200);
    private static final Color VENT_COLOR_FRINGE_DARK = new Color(125, 0, 75);

    private static final Color GLOW_COLOR_400 = new Color(128, 0, 0);
    private static final Color GLOW_COLOR_6000 = new Color(128, 0, 255);
    private static final Vector2f ZERO = new Vector2f(0f, 0f);

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) return;
        if (engine.getPlayerShip() == ship && !engine.getCustomData().containsKey(INDICATORS)) {
            engine.addLayeredRenderingPlugin(new IndicatorRenderer());
            engine.getCustomData().put(INDICATORS, true);
        }

        if (engine.isPaused()) return;
        if (ship.isHulk()) {
            if (!Boolean.TRUE.equals(ship.getCustomData().get("Moci_excelsiordeath"))) {
                if (ship.getFluxTracker().getCurrFlux() >= 6000f) {
                    Global.getSoundPlayer().playSound("moci_wpn_heavy_energy_02", 1f, 0.8f, ship.getLocation(), ZERO);
                }
                if (ship.getFluxTracker().getCurrFlux() >= 4000f) {
                    Global.getSoundPlayer().playSound("moci_wpn_heavy_energy_01", 1f, 0.5f, ship.getLocation(), ZERO);
                }
                if (ship.getFluxTracker().getCurrFlux() >= 2400f) {
                    Global.getSoundPlayer().playSound("moci_wpn_weapon_02", 1f, 1f, ship.getLocation(), ZERO);
                }
                if (ship.getFluxTracker().getCurrFlux() >= 1200f) {
                    Global.getSoundPlayer().playSound("moci_fx_beam_shot_hit", 1f, 1f, ship.getLocation(), ZERO);

                    float capacity = Math.max(1f, ship.getMutableStats().getFluxCapacity().getBaseValue());
                    float fluxLevel = Math.max(0f, Math.min(1f, ship.getCurrFlux() / capacity));
                    Color glowColor = Moci_ExcelsiorUtil.interpolateColor255(GLOW_COLOR_400, GLOW_COLOR_6000, fluxLevel);
                    Color highlightColor = Moci_ExcelsiorUtil.interpolateColor255(VENT_COLOR_CORE_DARK, VENT_COLOR_CORE, fluxLevel);
                    engine.spawnExplosion(ship.getLocation(), ZERO, highlightColor, 750f * fluxLevel, fluxLevel);
                    engine.addHitParticle(ship.getLocation(), ZERO, 2000f * fluxLevel, 1f, (float) Math.sqrt(fluxLevel) * 2f, glowColor);
                    engine.addSmoothParticle(ship.getLocation(), ZERO, 2000f * fluxLevel, 1f, (float) Math.sqrt(fluxLevel) * 2f, glowColor);

                    StandardLight light = new StandardLight(ship.getLocation(), ZERO, ZERO, null);
                    light.setColor(glowColor);
                    light.setSize(1000f * fluxLevel);
                    light.setIntensity(fluxLevel);
                    light.fadeOut(0.75f * fluxLevel);
                    LightShader.addLight(light);

                    float range = (float) Math.sqrt(ship.getFluxTracker().getCurrFlux()) * 15f;
                    List<ShipAPI> targets = CombatUtils.getShipsWithinRange(ship.getLocation(), range + ship.getCollisionRadius());
                    targets.remove(ship);
                    int num = (int) Math.round(fluxLevel * 40f);
                    for (int i = 0; i < num; i++) {
                        if (!targets.isEmpty() && (Math.random() > 0.5)) {
                            ShipAPI target = targets.get(MathUtils.getRandom().nextInt(targets.size()));
                            if (Moci_ExcelsiorMulti.isWithinEmpRange(ship.getLocation(), range * 1.25f, target)) {
                                Global.getCombatEngine().spawnEmpArcPierceShields(ship, MathUtils.getRandomPointOnCircumference(ship.getLocation(), 30f),
                                        ship, target, DamageType.ENERGY, 200f * fluxLevel, 200f * fluxLevel, range * 1.25f, null, 10f + (20f * fluxLevel),
                                        glowColor, highlightColor);
                            }
                        } else {
                            Global.getCombatEngine().spawnEmpArcVisual(MathUtils.getRandomPointOnCircumference(ship.getLocation(), 30f), ship,
                                    MathUtils.getRandomPointOnCircumference(ship.getLocation(), range), null, 10f + (20f * fluxLevel), glowColor, highlightColor);
                        }
                    }
                }
                ship.getFluxTracker().setHardFlux(0f);
                ship.getFluxTracker().setCurrFlux(0f);
                ship.setCustomData("Moci_excelsiordeath", true);
            }
            return;
        }

        // The timer belongs to this hull, not to a battle-wide map retaining dead ships.
        IntervalUtil interval = (IntervalUtil) ship.getCustomData().get(ARC_TIMER);
        if (interval == null) {
            interval = new IntervalUtil(.1f, .1f);
            ship.setCustomData(ARC_TIMER, interval);
        }
        interval.advance(amount);
        if (ship.getFluxTracker().isOverloaded()) {
            if (interval.intervalElapsed()) {
                if (Math.random() < 0.2) {
                    float shipRadius = Moci_ExcelsiorUtil.effectiveRadius(ship);

                    Global.getCombatEngine().spawnEmpArc(ship,
                            MathUtils.getRandomPointOnCircumference(ship.getLocation(), shipRadius * ((float) Math.random() + 1f)),
                            ship, ship, DamageType.ENERGY, 125f, 125f, 500f, null, 15f,
                            new Color(255, 150, 200),
                            new Color(255, 150, 255));
                }
            }
        } else if (ship.getFluxTracker().isVenting()) {
            if (interval.intervalElapsed()) {
                float r = (float) Math.random();
                ship.setVentCoreColor(Moci_ExcelsiorUtil.interpolateColor255(VENT_COLOR_CORE, VENT_COLOR_CORE_DARK, r));
                ship.setVentFringeColor(Moci_ExcelsiorUtil.interpolateColor255(VENT_COLOR_FRINGE, VENT_COLOR_FRINGE_DARK, r));
                float scale = ship.getMutableStats().getVentRateMult().getModifiedValue() * (2f / 3f)
                        * (ship.getMutableStats().getFluxDissipation().getModifiedValue() / 50f);
                if (Math.random() < (0.3 * Math.sqrt(scale))) {
                    float range = (float) Math.sqrt(ship.getFluxTracker().getCurrFlux()) * (float) Math.sqrt(scale) * 4f;
                    List<ShipAPI> targets = AIUtils.getNearbyEnemies(ship, range);
                    if (!targets.isEmpty()) {
                        ShipAPI target = targets.get(MathUtils.getRandom().nextInt(targets.size()));
                        if (Moci_ExcelsiorMulti.isWithinEmpRange(ship.getLocation(), range * 1.25f, target)) {
                            Global.getCombatEngine().spawnEmpArc(ship, MathUtils.getRandomPointOnCircumference(ship.getLocation(), 30f),
                                    ship, target,
                                    DamageType.ENERGY,
                                    70f * scale, 70f * scale, range * 1.25f,
                                    "moci_fx_lightning", 5f * scale,
                                    new Color(255, 50, 150), new Color(255, 100, 200));
                        }
                    } else {
                        AnchoredEntity entity = new AnchoredEntity(ship, MathUtils.getRandomPointOnCircumference(ship.getLocation(), 30f));
                        Global.getCombatEngine().spawnEmpArc(ship, MathUtils.getRandomPointOnCircumference(ship.getLocation(), range),
                                entity, entity,
                                DamageType.ENERGY, 0f, 0f, range * 2f, null, 5f * scale,
                                new Color(255, 50, 150),
                                new Color(255, 100, 200));
                    }
                }
            }
        }
    }

    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        stats.getOverloadTimeMod().modifyMult(id, OVERLOAD_MULT / 100f);
        stats.getVentRateMult().modifyPercent(id, VENT_BONUS);
        stats.getEmpDamageTakenMult().modifyMult(id, EMP_DAMAGE_REDUCTION / 100f);
        stats.getBeamDamageTakenMult().modifyMult(id, BEAM_DAMAGE_REDUCTION / 100f);
    }

    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        ship.addListener(new ExcelsiorBeamSucc(ship));
    }

    @Override
    public String getDescriptionParam(int index, HullSize hullSize) {
        switch (index) {
            case 0:
                return "" + (int) OVERLOAD_MULT + "%";
            case 1:
                return "" + (int) VENT_BONUS + "%";
            case 2:
                return "" + (int) EMP_DAMAGE_REDUCTION + "%";
            case 3:
                return "" + (int) BEAM_DAMAGE_REDUCTION + "%";
            default:
                break;
        }
        return null;
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return false;
    }

    public static class ExcelsiorBeamSucc implements DamageTakenModifier {

        private final ShipAPI ship;

        public ExcelsiorBeamSucc(ShipAPI ship) {
            this.ship = ship;
        }

        @Override
        public String modifyDamageTaken(Object param, CombatEntityAPI target, DamageAPI damage, Vector2f point, boolean shieldHit) {
            if (shieldHit) {
                return null;
            }

            float beamDamage = 0f;
            float empDamage = 0f;
            float amount = 1f;
            Color color = GLOW_COLOR_6000;
            if (param instanceof BeamAPI) {
                amount = damage.isDps() ? damage.getDpsDuration() : 1f;
                beamDamage = Math.min(5000f * amount, damage.computeDamageDealt(amount));
                empDamage = Math.min(5000f * amount, damage.computeFluxDealt(amount));
                color = ((BeamAPI) param).getFringeColor();
            }

            if ((beamDamage <= 0f) && (empDamage <= 0f)) {
                return null;
            }

            if (ship.getFluxTracker().getFluxLevel() >= 0.99f) {
                return null;
            }

            /* We're not actually modifying damage here; the stat modifiers are handled in the hullmod itself.
             * All we need to do is raise our ship's flux.  Note: these values should be the unmodified base damage of
             * the beam. */
            float fluxToRaise = 0.25f * BEAM_TO_FLUX_MULT * empDamage;
            if (damage.getType() == DamageType.FRAGMENTATION) {
                fluxToRaise += 0.25f * BEAM_TO_FLUX_MULT * beamDamage;
            } else {
                fluxToRaise += BEAM_TO_FLUX_MULT * beamDamage;
            }
            ship.getFluxTracker().increaseFlux(fluxToRaise, true);

            color = Moci_ExcelsiorUtil.fadeColor255(color, Math.min(1f, (float) Math.sqrt(fluxToRaise / amount) / 100f));
            Global.getCombatEngine().addSmoothParticle(ship.getLocation(), ship.getVelocity(), ship.getCollisionRadius() + Math.min(300f, (float) Math.sqrt(fluxToRaise / amount) * 20f),
                    0.1f, 0.1f + (0.4f * Math.min(1f, (float) Math.sqrt((fluxToRaise / amount) / 500f))), color);
            return null;
        }
    }

    /** Base diameters in screen pixels. Use ray thickness, not the length of its luminous trail. */
    public static float indicatorPixels(CombatEntityAPI target, float pixelsPerUnit) {
        float diameter = Math.max(0f, target.getCollisionRadius() * 2f);
        float base;
        if (target instanceof MissileAPI missile) {
            base = 54f;
            SpriteAPI sprite = missile.getSpriteAPI();
            if (sprite != null) diameter = Math.max(diameter, Math.max(sprite.getWidth(), sprite.getHeight()));
        } else if (target instanceof DamagingProjectileAPI round) {
            base = 45f;
            var spec = round.getProjectileSpec();
            if (spec != null && spec.getWidth() > 0f) {
                diameter = round.getSpawnType() == com.fs.starfarer.api.loading.ProjectileSpawnType.BALLISTIC_AS_BEAM
                        ? spec.getWidth() : Math.max(diameter, spec.getWidth());
            }
        } else {
            base = 58.5f;
        }
        return base + Math.min(112f - base, Math.max(0f, diameter * pixelsPerUnit - 6f) * .83f);
    }

    /** One passive overlay per battle. Screen-space arms keep the projectile center unobstructed. */
    private static final class IndicatorRenderer extends BaseCombatLayeredRenderingPlugin {
        private final SpriteAPI reticle = Global.getSettings().getSprite("graphics/ships/excelsior/shunt_reticle.png");

        IndicatorRenderer() {
            super(CombatEngineLayers.FF_INDICATORS_LAYER);
            reticle.setAdditiveBlend();
        }

        @Override
        public void advance(float amount) {
            ShipAPI player = Global.getCombatEngine().getPlayerShip();
            if (player != null) entity.getLocation().set(player.getLocation());
        }

        @Override
        public float getRenderRadius() {
            ShipAPI player = Global.getCombatEngine().getPlayerShip();
            return player == null ? 0f : Moci_PhaseShuntDriveStats.range(player) + 160f;
        }

        @Override
        public void render(CombatEngineLayers layer, ViewportAPI viewport) {
            CombatEngineAPI engine = Global.getCombatEngine();
            ShipAPI ship = engine.getPlayerShip();
            if (ship == null || !ship.isAlive() || !engine.isUIShowingHUD() || ship.getSystem() == null
                    || ship.getSystem().isOutOfAmmo() || ship.getSystem().getState() != SystemState.IDLE
                    || ship.getFluxTracker().isOverloadedOrVenting()) return;
            String hull = ship.getHullSpec().getBaseHullId();
            if (!hull.startsWith("Moci_excelsior") && !hull.startsWith("Moci_boss_excelsior")) return;

            var targets = Moci_ExcelsiorUtil.shuntTargets(ship, Moci_PhaseShuntDriveStats.range(ship));
            if (targets.isEmpty()) return;
            float pixel = viewport.convertScreenWidthToWorldWidth(1f);
            float pixelsPerUnit = 1f / Math.max(.001f, pixel);
            float density = Math.min(1f, Math.max(0, targets.size() - 5) * .05f);
            reticle.setAlphaMult(viewport.getAlphaMult() * (.90f - .23f * density));
            for (CombatEntityAPI target : targets) {
                Vector2f at = target.getLocation();
                if (!viewport.isNearViewport(at, 56f * pixel)) continue;
                float size = pixel * indicatorPixels(target, pixelsPerUnit);
                reticle.setSize(size, size);
                reticle.renderAtCenter(at.x, at.y);
            }
        }
    }
}
