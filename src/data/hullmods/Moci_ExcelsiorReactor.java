package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_ExcelsiorMulti;
import data.scripts.util.Moci_ExcelsiorUtil;
import data.subsystems.excelsior.Moci_ExcelsiorMomentum;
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

        Moci_ExcelsiorMomentum.maintainStatus(ship, engine);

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
        Moci_ExcelsiorMomentum.install(ship);
    }

    @Override
    public String getDescriptionParam(int index, HullSize hullSize) {
        switch (index) {
            case 0:
                return "" + (int) OVERLOAD_MULT + "%";
            case 1:
                return "" + (int) VENT_BONUS + "%";
            case 2:
                return "" + (int) BEAM_DAMAGE_REDUCTION + "%";
            default:
                break;
        }
        return null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = 3f;
        float opad = 10f;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();

        tooltip.addPara("过载时间缩短 %s ，主动排散速度提高 %s 。",
                pad, new Color[]{good, good},
                (int) OVERLOAD_MULT + "%", (int) VENT_BONUS + "%");
        tooltip.addPara("受到的 %s 与 %s 伤害降低 %s 。",
                pad, new Color[]{hl, hl, good},
                "EMP", "光束", (int) BEAM_DAMAGE_REDUCTION + "%");
        tooltip.addPara("无盾受 %s 命中时可吸收能量补充自身 %s 。",
                pad, new Color[]{hl, good},
                "光束", "幅能");

        if (!Moci_ExcelsiorMomentum.ENABLE_KILL_RECOVERY
                && !Moci_ExcelsiorMomentum.ENABLE_KILL_OVERDRIVE
                && !Moci_ExcelsiorMomentum.ENABLE_KILL_AMMO) {
            return;
        }
        tooltip.addSectionHeading("击杀激励", Alignment.MID, opad);
        tooltip.addPara("击毁敌方常规舰船时触发，按目标舰级结算：", 5f);

        boolean hasPlayer = Global.getSector() != null && Global.getSector().getPlayerFaction() != null;
        Color tableBase = hasPlayer ? Misc.getBasePlayerColor() : new Color(70, 200, 255);
        Color tableDark = hasPlayer ? Misc.getDarkPlayerColor() : new Color(31, 94, 112);
        Color tableBright = hasPlayer ? Misc.getBrightPlayerColor() : new Color(170, 222, 255);

        boolean showCr = Moci_ExcelsiorMomentum.ENABLE_KILL_RECOVERY;
        boolean showAmmo = Moci_ExcelsiorMomentum.ENABLE_KILL_AMMO;
        if (showCr && showAmmo) {
            tooltip.beginTable(
                    tableBase,
                    tableDark,
                    tableBright,
                    20f,
                    "舰船级别", width * 0.22f,
                    "激励/峰值", width * 0.27f,
                    "战备(CR)", width * 0.25f,
                    "弹药回复", width * 0.26f
            );
        } else if (showCr) {
            tooltip.beginTable(
                    tableBase,
                    tableDark,
                    tableBright,
                    20f,
                    "舰船级别", width * 0.28f,
                    "激励与峰值延长", width * 0.40f,
                    "战备(CR)回复", width * 0.32f
            );
        } else if (showAmmo) {
            tooltip.beginTable(
                    tableBase,
                    tableDark,
                    tableBright,
                    20f,
                    "舰船级别", width * 0.28f,
                    "激励持续时间", width * 0.36f,
                    "弹药回复", width * 0.36f
            );
        } else {
            tooltip.beginTable(
                    tableBase,
                    tableDark,
                    tableBright,
                    20f,
                    "舰船级别", width * 0.45f,
                    "激励持续时间", width * 0.55f
            );
        }
        addMomentumRow(tooltip, hl, good, "护卫舰", HullSize.FRIGATE, showCr, showAmmo);
        addMomentumRow(tooltip, hl, good, "驱逐舰", HullSize.DESTROYER, showCr, showAmmo);
        addMomentumRow(tooltip, hl, good, "巡洋舰", HullSize.CRUISER, showCr, showAmmo);
        addMomentumRow(tooltip, hl, good, "主力舰", HullSize.CAPITAL_SHIP, showCr, showAmmo);
        tooltip.addTable("", 0, 6f);

        float afterTablePad = opad;
        if (showCr) {
            tooltip.addPara("- 击杀回复的战备值(CR)最高可叠加至 %s 。",
                    afterTablePad, good, "200%");
            afterTablePad = pad;
        }
        if (showAmmo) {
            tooltip.addPara("- 所有耗弹武器按默认弹舱比例回复弹药(最少 %s )，不超过当前上限。",
                    afterTablePad, good, "1发");
            afterTablePad = pad;
        }
        if (Moci_ExcelsiorMomentum.ENABLE_KILL_OVERDRIVE) {
            tooltip.addPara("- 激励期间内置双炮 %s 发射，连杀重叠期最高 %s 发射。",
                    afterTablePad, new Color[]{good, good}, "+1档", "+2档");
            tooltip.addPara("- 处于 %s 时，溢出层数转为降低消耗(最高降 %s 档)。",
                    pad, new Color[]{hl, good}, "最高/次高幅能档", "2/1");
        }
    }

    private static void addMomentumRow(TooltipMakerAPI tooltip, Color hl, Color good,
                                       String label, HullSize size, boolean withCr, boolean withAmmo) {
        int sec = Moci_ExcelsiorMomentum.seconds(size);
        int crPct = Math.round(sec * 0.2f);
        int ammoPct = Moci_ExcelsiorMomentum.ammoPercent(size);
        if (withCr && withAmmo) {
            tooltip.addRow(Alignment.MID, hl, label,
                    Alignment.MID, good, "+" + sec + "秒",
                    Alignment.MID, good, "+" + crPct + "%",
                    Alignment.MID, good, ammoPct + "%");
        } else if (withCr) {
            tooltip.addRow(Alignment.MID, hl, label,
                    Alignment.MID, good, "+" + sec + "秒",
                    Alignment.MID, good, "+" + crPct + "%");
        } else if (withAmmo) {
            tooltip.addRow(Alignment.MID, hl, label,
                    Alignment.MID, good, sec + "秒",
                    Alignment.MID, good, ammoPct + "%");
        } else {
            tooltip.addRow(Alignment.MID, hl, label,
                    Alignment.MID, good, sec + "秒");
        }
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

}
