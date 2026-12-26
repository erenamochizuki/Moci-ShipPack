package data.shipsystems.scripts.phase;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ArmorGridAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.util.IntervalUtil;
import data.hullmods.Moci_PhaseDrive;
import data.scripts.util.Moci_ExcelsiorUtil;
import data.subsystems.excelsior.Moci_ExcelsiorBoost;
import data.subsystems.excelsior.Moci_ExcelsiorManeuvers;
import java.awt.Color;
import java.util.Random;
import org.apache.log4j.Logger;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

/** Based on the authorized SWP Excelsior drive. Native negative phase upkeep consumes flux. */
public class Moci_ExcelsiorPhaseStats extends BaseShipSystemScript {

    /** 时间倍率排查日志开关。 */
    public static final boolean TRACE = true;

    private static final String LOG_PREFIX = "[MOCI-TIME] ";
    private static final Logger LOG = Global.getLogger(Moci_ExcelsiorPhaseStats.class);

    private static final float ARMOR_REPAIR_MULTIPLIER = 300.0f;
    private static final float HULL_REPAIR_MULTIPLIER = 100.0f;
    private static final float MAX_TIME_MULT_MAX = 4f;
    private static final float SHIP_ALPHA_MULT = 0.25f;
    private static final float SPARK_BRIGHTNESS = 0.9f;
    private static final Color SPARK_COLOR = new Color(255, 0, 200);
    private static final Color GLOW_COLOR = new Color(200, 0, 255, 75);
    private static final Color SHADOW_COLOR = new Color(0, 0, 0, 100);
    private static final float SPARK_DURATION = 0.5f;
    private static final float SPARK_MAX_RADIUS = 5f;
    private static final Vector2f ZERO = new Vector2f(0f, 0f);

    public static float getMaxTimeMult(MutableShipStatsAPI stats) {
        return 1f + (MAX_TIME_MULT_MAX - 1f) * stats.getDynamic().getValue(Stats.PHASE_TIME_BONUS_MULT);
    }

    private final Object STATUSKEY1 = new Object();
    private final Object STATUSKEY4 = new Object();
    private final Object STATUSKEY5 = new Object();
    private final IntervalUtil interval = new IntervalUtil(0.033f, 0.033f);
    private final IntervalUtil afterimageInterval = new IntervalUtil(0.033f, 0.033f);
    private final Random rand = new Random();
    private int[] damagedCells;

    private boolean applied;
    private float lastUpdate = -1f;
    private int displayedTenths = -1;
    private String durationText;

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) {
            return;
        }
        if (!(stats.getEntity() instanceof ShipAPI ship) || engine.isPaused()) return;

        // 0.98a subtracts negative hard-flux upkeep even when only soft flux remains.
        // Only repair the invalid hard component. The engine owns both costs and total flux.
        var flux = ship.getFluxTracker();
        if (flux.getHardFlux() < 0f) flux.setHardFlux(0f);
        if (state == State.COOLDOWN || state == State.IDLE || !ship.isAlive() || !engine.isEntityInPlay(ship)) {
            if (applied) unapply(stats, id);
            return;
        }
        applied = true;
        boolean player = ship == engine.getPlayerShip();
        String actualId = id + "_" + ship.getId();

        float speedPercentMod = stats.getDynamic().getMod(Stats.PHASE_CLOAK_SPEED_MOD).computeEffective(0f);

        float fluxLevel = Math.max(0f, ship.getCurrFlux()) / Math.max(1f, stats.getFluxCapacity().getBaseValue());

        float levelForAlpha = effectLevel;
        ship.setPhased(true);

        ship.setExtraAlphaMult(1f - (1f - SHIP_ALPHA_MULT) * levelForAlpha);
        ship.setApplyExtraAlphaToEngines(true);

        float shipTimeMult = Math.min(Math.max(1f + ((getMaxTimeMult(stats) - 1f) * effectLevel * Math.max(0f, fluxLevel)), 1f), getMaxTimeMult(stats));
        stats.getTimeMult().modifyMult(actualId, shipTimeMult);
        if (player) {
            Moci_ExcelsiorBoost.phaseClock(engine, ship, actualId, 1f / shipTimeMult);
        } else {
            engine.getTimeMult().unmodify(actualId);
        }

        float localTime = engine.getElapsedInLastFrame() * stats.getTimeMult().getModifiedValue();
        float now = engine.getTotalElapsedTime(false);
        boolean tick = lastUpdate != now;
        if (tick) {
            lastUpdate = now;
            if (state == State.ACTIVE && ship.getCurrFlux() < stopFuel(ship.getPhaseCloak())) {
                ship.getPhaseCloak().deactivate();
            }
        }
        boolean repairing = state != State.OUT && ship.getPhaseCloak().isOn() && fluxLevel > 0f;
        boolean changed = false;
        if (repairing && tick) {
            interval.advance(localTime);
            if (interval.intervalElapsed()) changed = repair(ship, engine, fluxLevel * interval.getIntervalDuration());
        }
        // Use the same HUD key for the countdown and repairs. A separate status lingers after the final cell.
        String repair = repairing && (changed || player) ? repairStatus(ship) : null;
        if (changed && repair == null) ship.clearDamageDecals();
        if (player) {
            float seconds = remaining(ship);
            int tenths = seconds == Float.MAX_VALUE ? Integer.MAX_VALUE : (int) (seconds * 10f);
            if (tenths != displayedTenths) {
                durationText = tenths == Integer.MAX_VALUE ? "幅能充足"
                        : "预计剩余 " + tenths / 10 + "." + tenths % 10 + " 秒";
                displayedTenths = tenths;
            }
            engine.maintainStatusForPlayerShip(STATUSKEY1, "graphics/icons/hullsys/phase_cloak.png",
                    repair == null ? "相位驱动" : repair, repairing ? durationText : "正在退出相位", true);
        }

        if (state == State.OUT) {
            stats.getMaxSpeed().unmodify(actualId);
            stats.getMaxTurnRate().unmodify(actualId);
        } else {
            float level = (1f + fluxLevel * 0.5f) * effectLevel;
            stats.getMaxSpeed().modifyFlat(actualId, 50f * level);
            stats.getMaxSpeed().modifyPercent(actualId, speedPercentMod * effectLevel);
            stats.getMaxTurnRate().modifyPercent(actualId, 50f * level);
            stats.getAcceleration().modifyFlat(actualId, 200f * level);
            stats.getDeceleration().modifyFlat(actualId, 200f * level);
            stats.getTurnAcceleration().modifyPercent(actualId, 75f * level);
            if (player) {
                engine.maintainStatusForPlayerShip(STATUSKEY4, "graphics/icons/hullsys/phase_cloak.png",
                        "相位驱动", "+" + (int) (50f * level) + " 速度", false);
                engine.maintainStatusForPlayerShip(STATUSKEY5, "graphics/icons/hullsys/phase_cloak.png",
                        "相位驱动", "+" + (int) (125f * level) + "% 机动性",
                        false);
            }
            if (tick) afterimageInterval.advance(localTime);
            if (tick && afterimageInterval.intervalElapsed()) {
                float randRange = 15f * level;
                float randAngle = MathUtils.getRandomNumberInRange(0f, 360f);
                float randRadiusFrac = (float) (Math.random() + Math.random());
                randRadiusFrac = (randRadiusFrac > 1f ? 2f - randRadiusFrac : randRadiusFrac);
                Vector2f randLoc = MathUtils.getPointOnCircumference(ZERO, randRange * randRadiusFrac, randAngle);
                ship.addAfterimage(GLOW_COLOR, randLoc.x, randLoc.y, 0f, 0f,
                        randRange, 0f, 0f, 0.1f, true, false, false);

                Color afterimageColor = Moci_ExcelsiorUtil.fadeColor255(SPARK_COLOR, fluxLevel);
                ship.addAfterimage(SHADOW_COLOR, 0f, 0f, 0f, 0f,
                        0, 0.033f, 0f, 0.033f, false, false, false);
                ship.addAfterimage(afterimageColor, 0f, 0f, -ship.getVelocity().x, -ship.getVelocity().y,
                        0, 0f, 0f, 0.1f * level, true, false, false);
            }
        }
    }

    /** Sample uniformly from damaged cells only. Never scale the repair pulse by the number of holes. */
    private boolean repair(ShipAPI ship, CombatEngineAPI engine, float amount) {
        ArmorGridAPI grid = ship.getArmorGrid();
        float[][] cells = grid.getGrid();
        float max = grid.getMaxArmorInCell();
        int height = cells[0].length;
        int size = cells.length * height;
        if (damagedCells == null || damagedCells.length < size) damagedCells = new int[size];
        int count = 0;
        for (int x = 0; x < cells.length; x++) {
            for (int y = 0; y < height; y++) {
                if (cells[x][y] < max) damagedCells[count++] = x * height + y;
            }
        }
        if (count > 0) {
            int index = damagedCells[rand.nextInt(count)];
            int x = index / height, y = index % height;
            grid.setArmorValue(x, y, Math.min(max, cells[x][y] + ARMOR_REPAIR_MULTIPLIER * amount));
            // 0.98a syncWithArmorGridState also updates weapon damage decals.
            ship.syncWithArmorGridState();
            engine.addHitParticle(grid.getLocation(x, y), ship.getVelocity(),
                    SPARK_MAX_RADIUS * (1f + rand.nextFloat()), SPARK_BRIGHTNESS, SPARK_DURATION, SPARK_COLOR);
        }
        float hp = ship.getHitpoints();
        if (hp < ship.getMaxHitpoints()) {
            ship.setHitpoints(Math.min(ship.getMaxHitpoints(), hp + HULL_REPAIR_MULTIPLIER * amount));
            return true;
        }
        return count > 0;
    }

    private static String repairStatus(ShipAPI ship) {
        boolean hull = ship.getHitpoints() < ship.getMaxHitpoints();
        ArmorGridAPI grid = ship.getArmorGrid();
        float max = grid.getMaxArmorInCell();
        for (float[] row : grid.getGrid()) {
            for (float cell : row) {
                if (cell < max) return hull ? "相位驱动 · 修复装甲和结构" : "相位驱动 · 修复装甲";
            }
        }
        return hull ? "相位驱动 · 修复结构" : null;
    }

    @Override
    public void unapply(MutableShipStatsAPI stats, String id) {
        ShipAPI ship;
        if (stats.getEntity() instanceof ShipAPI) {
            ship = (ShipAPI) stats.getEntity();
        } else {
            return;
        }

        applied = false;
        interval.nextInterval();
        // apply() 写的是 id + "_" + ship.getId()，这里必须用同一个键，
        // 否则整组摘除全是 no-op —— 这就是「相位引擎关掉之后加速与被压住的世界时间一直留着」的根因。
        String actualId = actualIdOf(id, ship);

        // 六项逐条独立兜底：一项抛错不能挡住其余项，尤其不能挡住船侧时间倍率的摘除。
        releaseQuietly(() -> stats.getMaxSpeed().unmodify(actualId), "unapply maxSpeed");
        releaseQuietly(() -> stats.getMaxTurnRate().unmodify(actualId), "unapply maxTurnRate");
        releaseQuietly(() -> stats.getTurnAcceleration().unmodify(actualId), "unapply turnAcceleration");
        releaseQuietly(() -> stats.getAcceleration().unmodify(actualId), "unapply acceleration");
        releaseQuietly(() -> stats.getDeceleration().unmodify(actualId), "unapply deceleration");
        releaseQuietly(() -> stats.getTimeMult().unmodify(actualId), "unapply shipTimeMult");

        // 世界侧：actualId 形态一定对得上；再补一次基 id 形态（历史上有过不带舰 ID 的写法），两者都幂等。
        releaseEngineTime(actualId, "unapply(actualId)");
        releaseEngineTime(id, "unapply(base id)");

        Moci_PhaseDrive.clearCloseBonus(stats);
        ship.setPhased(false);
        ship.setExtraAlphaMult(1f);
    }

    public static float stopFuel(ShipSystemAPI cloak) {
        return cloak.getSpecAPI().getSpecJson().optInt("mociStopFlux");
    }

    public static float remaining(ShipAPI ship) {
        ShipSystemAPI cloak = ship.getPhaseCloak();
        if (cloak == null) return 0f;
        // Already scaled to flux points by the engine, including skill and hullmod modifiers.
        float entry = cloak.isActive() ? 0f : cloak.getFluxPerUse();
        return endurance(ship.getCurrFlux() + entry, ship.getFluxTracker().getHardFlux() + entry,
                -cloak.getFluxPerSecond(), ship.getMutableStats().getFluxDissipation().getModifiedValue(), stopFuel(cloak));
    }

    /** Native hard upkeep spends hard flux first. Soft dissipation runs alongside it. */
    public static float endurance(float flux, float hard, float rate, float dissipation, float stop) {
        float spendable = Math.max(0f, flux - stop);
        if (spendable == 0f) return 0f;
        float softRate = Math.max(0f, dissipation);
        if (rate <= 0f) {
            return hard >= stop || rate + softRate <= 0f ? Float.MAX_VALUE : spendable / (rate + softRate);
        }
        return Math.max(spendable / (rate + softRate), (hard - stop) / rate);
    }

    @Override
    public boolean isUsable(ShipSystemAPI system, ShipAPI ship) {
        if (ship == null || system == null) return false;
        if (system.isActive()) return true;
        return !Moci_ExcelsiorManeuvers.maneuvering(ship) && hasStartFuel(system, ship.getCurrFlux());
    }

    /** canBeActivated() checks engine readiness, but not this cloak's custom fuel floor. */
    public static boolean hasStartFuel(ShipSystemAPI system, float flux) {
        float start = system.getSpecAPI().getSpecJson().optInt("mociStartFlux");
        return flux > start && flux + system.getFluxPerUse() > stopFuel(system);
    }

    // ===== 时间修饰的兜底工具 =====

    /**
     * apply()/unapply() 共用的真实键：带舰 ID 后缀。
     * 框架在 COOLDOWN 分支会把已经带后缀的 actualId 再传回 unapply，这里做幂等判定，避免二次拼接。
     */
    private String actualIdOf(String id, ShipAPI ship) {
        if (id == null || ship == null) {
            return id;
        }
        String suffix = "_" + ship.getId();
        return id.endsWith(suffix) ? id : id + suffix;
    }

    /** 摘引擎上的时间修饰；引擎不在、键为空都直接跳过。unmodify 幂等，可重复调用。
     *  空闲帧（runScriptWhileIdle）每帧都会走到这里，只有真摘掉了修饰才记日志。 */
    private void releaseEngineTime(String timeId, String why) {
        if (timeId == null) {
            return;
        }
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) {
            return;
        }
        try {
            boolean present = engine.getTimeMult().getMultStatMod(timeId) != null;
            engine.getTimeMult().unmodify(timeId);
            if (TRACE && present) {
                LOG.info(LOG_PREFIX + "摘除世界时间修饰 id=" + timeId + " 原因=" + why);
            }
        } catch (RuntimeException | LinkageError failure) {
            LOG.warn(LOG_PREFIX + "摘除世界时间修饰失败 id=" + timeId + " 原因=" + why + " 异常=" + failure);
        }
    }

    /** 单项解除的兜底：一项失败只记一行，继续摘下一项。 */
    private void releaseQuietly(Runnable step, String what) {
        try {
            step.run();
        } catch (RuntimeException | LinkageError failure) {
            LOG.warn(LOG_PREFIX + "解除修饰失败 步骤=" + what + " 异常=" + failure);
        }
    }

}


