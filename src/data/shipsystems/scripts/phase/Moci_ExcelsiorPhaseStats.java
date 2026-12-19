package data.shipsystems.scripts.phase;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ArmorGridAPI;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.plugins.ShipSystemStatsScript;
import com.fs.starfarer.api.util.IntervalUtil;
import data.scripts.util.Moci_ExcelsiorUtil;
import data.subsystems.excelsior.Moci_ExcelsiorManeuvers;
import java.awt.Color;
import java.util.List;
import java.util.Random;
import org.apache.log4j.Logger;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

/** Based on the authorized SWP Excelsior drive. Flux is fuel, never a native cloak expense. */
public class Moci_ExcelsiorPhaseStats extends BaseShipSystemScript {
    public static final float START_FUEL = 125f;
    public static final float STOP_FUEL = 100f;
    private static final float DRAIN_PER_LOCAL_SECOND = .25f;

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

    public static Vector2f getCellLocation(ShipAPI ship, float x, float y) {
        float xx = x - (ship.getArmorGrid().getGrid().length / 2f);
        float yy = y - (ship.getArmorGrid().getGrid()[0].length / 2f);
        float cellSize = ship.getArmorGrid().getCellSize();
        Vector2f cellLoc = new Vector2f();
        float theta = (float) (((ship.getFacing() - 90f) / 360f) * (Math.PI * 2.0));
        cellLoc.x = (float) (xx * Math.cos(theta) - yy * Math.sin(theta)) * cellSize + ship.getLocation().x;
        cellLoc.y = (float) (xx * Math.sin(theta) + yy * Math.cos(theta)) * cellSize + ship.getLocation().y;

        return cellLoc;
    }

    public static float getMaxTimeMult(MutableShipStatsAPI stats) {
        return 1f + (MAX_TIME_MULT_MAX - 1f) * stats.getDynamic().getValue(Stats.PHASE_TIME_BONUS_MULT);
    }

    private final Object STATUSKEY1 = new Object();
    private final Object STATUSKEY2 = new Object();
    private final Object STATUSKEY3 = new Object();
    private final Object STATUSKEY4 = new Object();
    private final Object STATUSKEY5 = new Object();
    private final IntervalUtil syncInterval = new IntervalUtil(0.4f, 0.8f);
    private final IntervalUtil interval = new IntervalUtil(0.033f, 0.033f);
    private final IntervalUtil afterimageInterval = new IntervalUtil(0.033f, 0.033f);
    private final Random rand = new Random();

    private boolean applied;
    private float lastPayment = -1f;
    private int displayedTenths = -1;
    private String durationText;

    // A ship removed directly from play (e.g. scripted withdrawal) receives no more
    // system callbacks, not even unapply(). Keep a battle-local owner for its world clock.
    private static final class PhaseClock extends BaseEveryFrameCombatPlugin {
        private static final String KEY = "moci.excelsior.phase.clock";
        private final CombatEngineAPI engine;
        private ShipAPI owner;
        private String key;

        private PhaseClock(CombatEngineAPI engine) { this.engine = engine; }

        static void set(CombatEngineAPI engine, ShipAPI owner, String id, float factor) {
            PhaseClock clock = (PhaseClock) engine.getCustomData().get(KEY);
            if (clock == null) {
                clock = new PhaseClock(engine);
                engine.getCustomData().put(KEY, clock);
                engine.addPlugin(clock);
            }
            if (clock.owner != null && clock.owner != owner) engine.getTimeMult().unmodify(clock.key);
            clock.owner = owner;
            clock.key = id;
            engine.getTimeMult().modifyMult(id, factor);
        }

        @Override
        public void advance(float amount, List<InputEventAPI> events) {
            if (owner == null) return;
            if (owner != engine.getPlayerShip() || !owner.isAlive() || !engine.isEntityInPlay(owner)
                    || owner.getPhaseCloak() == null || !owner.getPhaseCloak().isActive()) {
                engine.getTimeMult().unmodify(key);
                owner = null;
            }
        }
    }

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) {
            return;
        }
        ShipAPI ship;
        boolean player;
        String actualId = id;
        if (stats.getEntity() instanceof ShipAPI) {
            ship = (ShipAPI) stats.getEntity();
            player = ship == engine.getPlayerShip();
            actualId = actualId + "_" + ship.getId();
        } else {
            return;
        }

        if (player) {
            maintainStatus(ship, effectLevel);
        }

        if (engine.isPaused()) {
            return;
        }

        if (state == State.COOLDOWN || state == State.IDLE || !ship.isAlive() || !engine.isEntityInPlay(ship)) {
            if (applied) unapply(stats, actualId);
            return;
        }
        applied = true;

        float speedPercentMod = stats.getDynamic().getMod(Stats.PHASE_CLOAK_SPEED_MOD).computeEffective(0f);

        float fluxLevel = Math.max(0f, ship.getCurrFlux()) / Math.max(1f, stats.getFluxCapacity().getBaseValue());

        if (ship == engine.getPlayerShip()) {
            int tenths = (int) (remaining(ship) * 10f);
            if (tenths != displayedTenths) {
                durationText = "预计剩余 " + tenths / 10 + "." + tenths % 10 + " 秒（舰内）";
                displayedTenths = tenths;
            }
            engine.maintainStatusForPlayerShip(STATUSKEY1, "graphics/icons/hullsys/phase_cloak.png",
                    "相位驱动", state == State.OUT ? "正在退出相位" : durationText, true);

            boolean display3 = false;
            String displayStr3 = "正在修复";
            ArmorGridAPI armorGrid = ship.getArmorGrid();
            OUT:
            for (int x = armorGrid.getGrid().length - 1; x >= 0; x--) {
                for (int y = armorGrid.getGrid()[x].length - 1; y >= 0; y--) {
                    if (armorGrid.getArmorValue(x, y) < armorGrid.getMaxArmorInCell()) {
                        displayStr3 += "装甲";
                        display3 = true;
                        break OUT;
                    }
                }
            }

            if (ship.getHitpoints() < ship.getMaxHitpoints()) {
                if (display3) {
                    displayStr3 += "/";
                }
                displayStr3 += "结构";
                display3 = true;
            }

            if (display3) {
                engine.maintainStatusForPlayerShip(STATUSKEY3, "graphics/icons/hullsys/phase_cloak.png",
                        "相位驱动", displayStr3, false);
            }
        }

        float levelForAlpha = effectLevel;
        ship.setPhased(true);

        ship.setExtraAlphaMult(1f - (1f - SHIP_ALPHA_MULT) * levelForAlpha);
        ship.setApplyExtraAlphaToEngines(true);

        float shipTimeMult = Math.min(Math.max(1f + ((getMaxTimeMult(stats) - 1f) * effectLevel * Math.max(0f, fluxLevel)), 1f), getMaxTimeMult(stats));
        stats.getTimeMult().modifyMult(actualId, shipTimeMult);
        if (player) {
            PhaseClock.set(engine, ship, actualId, 1f / shipTimeMult);
        } else {
            engine.getTimeMult().unmodify(actualId);
        }

        // 0.98a treats negative native upkeep as negative hard flux when only soft flux is left.
        // Both native costs are zero. Debit once per simulation tick, without generating fuel on exit.
        float localTime = engine.getElapsedInLastFrame() * stats.getTimeMult().getModifiedValue();
        float now = engine.getTotalElapsedTime(false);
        boolean tick = lastPayment != now;
        if (tick) {
            lastPayment = now;
            if (state != State.OUT) {
                ship.getFluxTracker().decreaseFlux(payment(ship.getCurrFlux(), stats.getFluxCapacity().getBaseValue(), localTime));
            }
            if (state == State.ACTIVE && ship.getCurrFlux() < STOP_FUEL) ship.getPhaseCloak().deactivate();
        }
        if (tick && state != State.OUT) interval.advance(localTime);
        if (tick && state != State.OUT && interval.intervalElapsed()) {
            ArmorGridAPI armorGrid = ship.getArmorGrid();
            int x = rand.nextInt(armorGrid.getGrid().length);
            int y = rand.nextInt(armorGrid.getGrid()[0].length);
            float newArmor = armorGrid.getArmorValue(x, y);
            float cellSize = armorGrid.getCellSize();

            if (Float.compare(newArmor, armorGrid.getMaxArmorInCell()) < 0) {
                newArmor += ARMOR_REPAIR_MULTIPLIER * interval.getIntervalDuration() * fluxLevel;
                armorGrid.setArmorValue(x, y, Math.min(armorGrid.getMaxArmorInCell(), newArmor));

                Vector2f cellLoc = getCellLocation(ship, x, y);
                cellLoc.x += cellSize * 0.1f - cellSize * (float) Math.random();
                cellLoc.y += cellSize * 0.1f - cellSize * (float) Math.random();
                engine.addHitParticle(cellLoc, ship.getVelocity(), SPARK_MAX_RADIUS * (float) Math.random()
                        + SPARK_MAX_RADIUS, SPARK_BRIGHTNESS, SPARK_DURATION,
                        SPARK_COLOR);
            }

            ship.setHitpoints(Math.min(ship.getHitpoints() + interval.getIntervalDuration() * HULL_REPAIR_MULTIPLIER * fluxLevel, ship.getMaxHitpoints()));
        }

        if (tick) syncInterval.advance(engine.getElapsedInLastFrame());
        if (tick && syncInterval.intervalElapsed()) {
            ship.syncWithArmorGridState();
            ship.syncWeaponDecalsWithArmorDamage();

            if ((ship.getHitpoints() / ship.getMaxHitpoints()) >= 0.9f) {
                ArmorGridAPI armorGrid = ship.getArmorGrid();
                float totalArmor = 0f;
                float currArmor = 0f;
                for (int x = armorGrid.getGrid().length - 1; x >= 0; x--) {
                    for (int y = armorGrid.getGrid()[x].length - 1; y >= 0; y--) {
                        totalArmor += armorGrid.getMaxArmorInCell();
                        currArmor += armorGrid.getArmorValue(x, y);
                    }
                }
                if ((currArmor / totalArmor) >= 0.9f) {
                    ship.clearDamageDecals();
                }
            }
        }

        if (state == ShipSystemStatsScript.State.OUT) {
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
            if (ship == engine.getPlayerShip()) {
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

    @Override
    public void unapply(MutableShipStatsAPI stats, String id) {
        ShipAPI ship;
        if (stats.getEntity() instanceof ShipAPI) {
            ship = (ShipAPI) stats.getEntity();
        } else {
            return;
        }

        applied = false;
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

        ship.setPhased(false);
        ship.setExtraAlphaMult(1f);
    }

    public static float drainRate(float capacity) {
        return DRAIN_PER_LOCAL_SECOND * capacity;
    }

    public static float remaining(ShipAPI ship) {
        var stats = ship.getMutableStats();
        return endurance(ship.getCurrFlux(), ship.getFluxTracker().getHardFlux(),
                drainRate(stats.getFluxCapacity().getBaseValue()), stats.getFluxDissipation().getModifiedValue());
    }

    /** Both kinds of flux pay the drive. Passive dissipation only competes for the soft portion. */
    public static float endurance(float flux, float hard, float rate, float dissipation) {
        float spendable = Math.max(0f, flux - STOP_FUEL);
        float soft = Math.min(spendable, Math.max(0f, flux - hard));
        float drain = Math.max(1f, rate);
        return soft / (drain + Math.max(0f, dissipation)) + (spendable - soft) / drain;
    }

    public static float payment(float fuel, float capacity, float localTime) {
        return Math.max(0f, Math.min(fuel, drainRate(capacity) * localTime));
    }

    @Override
    public boolean isUsable(ShipSystemAPI system, ShipAPI ship) {
        return ship != null && system != null && (system.isActive()
                || !Moci_ExcelsiorManeuvers.maneuvering(ship) && ship.getCurrFlux() > START_FUEL);
    }

    private void maintainStatus(ShipAPI playerShip, float effectLevel) {
        ShipSystemAPI cloak = playerShip.getPhaseCloak();
        if (cloak == null) {
            cloak = playerShip.getSystem();
        }
        if (cloak == null) {
            return;
        }

        if (effectLevel > 0f) {
            Global.getCombatEngine().maintainStatusForPlayerShip(STATUSKEY2,
                    cloak.getSpecAPI().getIconSpriteName(),
                    cloak.getDisplayName(), "时间流速改变", false);
        }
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


