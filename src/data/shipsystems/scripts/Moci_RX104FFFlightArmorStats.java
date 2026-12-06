package data.shipsystems.scripts;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;

import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.RippleDistortion;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.util.Misc;

import data.hullmods.mobilesuit.Moci_MobileSuitsIDcard;
import data.scripts.combat.Moci_CollisionStateManager;
import data.scripts.weapons.units.Moci_RX104FFLegAnimationController;

/**
 * RX-104FF 飞行装甲漂移。
 *
 * 系统期间整台机体（船体 + 所有部件）隐藏，由本类自己绘制：
 * 正常姿态（实时按部件位置拼装）→ 23 张翻滚帧（3D 模型渲染的整圈侧滚）→ 正常姿态，
 * 相邻帧之间再做交叉淡化，所以任何帧率下都是连续的。
 *
 * 位移不再用推力 + 减速硬拉，而是直接按一条速度曲线写入：
 * 先快速爆发到峰值，再平滑减速，结束时的速度不超过正常最高航速，不会在结束瞬间被顿住。
 * 翻滚进度跟着实际横移距离走，冲得快时转得快，收势时慢慢合拢回正常姿态。
 */
public class Moci_RX104FFFlightArmorStats extends BaseShipSystemScript {
    private static final String MOD_ID = "moci_rx104ff_flight_armor";
    private static final String COLLISION_MODIFIER_ID = "moci_rx104ff_flight_armor_collision";
    private static final int COLLISION_PRIORITY = 400;
    /** 舰船自定义数据里有这个键时，机体由别的脚本自己画（三维模型演示）：漂移和粒子照常，不画翻滚帧和残影。 */
    public static final String EXTERNAL_BODY_KEY = "moci_rx104ff_flight_armor_external_body";
    /** 漂移期间写在舰船自定义数据里的侧滚角（Float，度，向右滚为正，一次漂移滚满一圈），结束时移除。 */
    public static final String ROLL_DEGREES_KEY = "moci_rx104ff_flight_armor_roll";

    // ---------------- 贴图 ----------------
    private static final String SPRITE_CATEGORY = "moci_rx104ff_flight_armor";
    /** 翻滚帧数量：3D 模型渲染的整圈侧滚，第 i 帧转到 15° × (i + 1)。 */
    private static final int ROLL_FRAME_COUNT = 23;
    /** 序列位置 0 与 SEQ_LAST 是「正常姿态」，1..ROLL_FRAME_COUNT 是翻滚帧。 */
    private static final int SEQ_LAST = ROLL_FRAME_COUNT + 1;
    /** 裁切后翻滚帧的图片中心相对舰船中心的偏移（贴图像素，x 向右、y 向下）。帧图 487×468。 */
    private static final float FRAME_OFFSET_X = -0.5f;
    private static final float FRAME_OFFSET_Y = 52f;

    /** 系统期间要藏起来的部件槽位，按游戏里的绘制顺序（renderOrderMod 从低到高）。 */
    private static final String[] PART_SLOTS = {
            "LEGS", "BODY", "ARM_R", "ARM_L", "ARM_R_SOURCE", "BODY_ARMOR", "HEAD"
    };
    private static final int BLANK_FRAME = 1;
    private static final int LEG_BLANK_FRAME = 8;
    private static final int LEG_DEFAULT_FRAME = 4;

    // ---------------- 时间与位移 ----------------
    private static final float DURATION = 0.75f;
    /** 一次漂移的横向距离。 */
    private static final float DODGE_DISTANCE = 300f;
    /** 爆发段占整个过程的比例，之后是平滑减速。 */
    private static final float RISE_FRACTION = 0.16f;
    /** 结束时保留的横向速度（相对正常最高航速）。 */
    private static final float END_LATERAL_SPEED_FRACTION = 0.5f;
    /** 结束时保留原有纵向速度的比例。 */
    private static final float END_FORWARD_KEEP = 0.6f;
    /** 翻滚进度里「跟随位移」与「跟随时间」的比重。 */
    private static final float ANIM_DISPLACEMENT_WEIGHT = 0.65f;
    /** 机体朝漂移方向侧倾的最大角度。 */
    private static final float MAX_BANK = 7f;
    /** 翻滚中段的轻微放大，模拟机体离镜头更近。 */
    private static final float MAX_SCALE_BOOST = 0.035f;

    // ---------------- 特效 ----------------
    private static final float AFTERIMAGE_INTERVAL = 0.03f;
    /**
     * 每道残影的寿命。最后一道在 0.9*DURATION 时生成，所以系统结束后残影还会留约 0.2 秒，
     * 从远到近依次消失，像拖尾收回机体。
     */
    private static final float AFTERIMAGE_LIFE = 0.3f;
    /** 残影先保持满亮度的时间比例，之后再平滑淡出。 */
    private static final float AFTERIMAGE_HOLD = 0.25f;
    private static final Color AFTERIMAGE_COLOR = new Color(255, 150, 70);
    private static final Color BURST_COLOR = new Color(255, 170, 90, 150);
    private static final Color FLASH_COLOR = new Color(255, 210, 150, 255);
    private static final Color SPARK_COLOR = new Color(255, 140, 60, 255);

    private boolean triggered = false;

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        if (!(stats.getEntity() instanceof ShipAPI)) {
            return;
        }
        ShipAPI ship = (ShipAPI) stats.getEntity();
        boolean running = state == State.IN || state == State.ACTIVE;
        if (running && !triggered) {
            triggered = true;
            CombatEngineAPI engine = Global.getCombatEngine();
            if (engine != null) {
                boolean driftLeft = shouldDriftLeft(ship);
                engine.addLayeredRenderingPlugin(new FlightArmorEffect(ship, driftLeft));
            }
        } else if (!running) {
            triggered = false;
        }
    }

    @Override
    public void unapply(MutableShipStatsAPI stats, String id) {
        if (!(stats.getEntity() instanceof ShipAPI)) {
            return;
        }
        ShipAPI ship = (ShipAPI) stats.getEntity();
        // 特效还在跑时由特效自己收尾，这里只兜底处理「特效已经没了但状态残留」的情况。
        if (!Boolean.TRUE.equals(ship.getCustomData().get(Moci_RX104FFLegAnimationController.FLIGHT_ARMOR_ACTIVE_KEY))) {
            ship.removeCustomData(Moci_MobileSuitsIDcard.ENGINE_RENDER_SUPPRESSED_KEY);
            Moci_CollisionStateManager.getInstance().removeCollisionModifier(ship, COLLISION_MODIFIER_ID);
        }
    }

    @Override
    public boolean isUsable(ShipSystemAPI system, ShipAPI ship) {
        if (ship != null && (ship.getEngineController().isFlamedOut() || ship.getEngineController().isFlamingOut())) {
            return false;
        }
        return super.isUsable(system, ship);
    }

    private static boolean shouldDriftLeft(ShipAPI ship) {
        boolean strafeLeft = ship.getEngineController().isStrafingLeft();
        boolean strafeRight = ship.getEngineController().isStrafingRight();
        if (strafeLeft != strafeRight) {
            return strafeLeft;
        }
        boolean turnLeft = ship.getEngineController().isTurningLeft();
        boolean turnRight = ship.getEngineController().isTurningRight();
        if (turnLeft != turnRight) {
            return turnLeft;
        }
        Vector2f velocity = ship.getVelocity();
        if (velocity.length() < 10f) {
            return true;
        }
        float velocityAngle = Misc.getAngleInDegrees(velocity);
        return Misc.getClosestTurnDirection(velocityAngle, ship.getFacing()) < 0f;
    }

    // =====================================================================
    // 曲线工具
    // =====================================================================

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static float smoothstep(float x) {
        x = clamp01(x);
        return x * x * (3f - 2f * x);
    }

    private static float smootherstep(float x) {
        x = clamp01(x);
        return x * x * x * (x * (x * 6f - 15f) + 10f);
    }

    /** ∫0..s (1 - smootherstep) */
    private static float decayIntegral(float s) {
        float s2 = s * s;
        float s4 = s2 * s2;
        return s - (s4 * s2 - 3f * s4 * s + 2.5f * s4);
    }

    // =====================================================================
    // 特效本体
    // =====================================================================

    private static final class Afterimage {
        final Vector2f loc;
        final float angle;
        final float scale;
        final int frame;
        float age = 0f;

        Afterimage(Vector2f loc, float angle, float scale, int frame) {
            this.loc = loc;
            this.angle = angle;
            this.scale = scale;
            this.frame = frame;
        }
    }

    private static final class Part {
        final WeaponAPI weapon;
        final SpriteAPI startSprite;
        final SpriteAPI endSprite;

        Part(WeaponAPI weapon, SpriteAPI startSprite, SpriteAPI endSprite) {
            this.weapon = weapon;
            this.startSprite = startSprite;
            this.endSprite = endSprite;
        }
    }

    private static final class FlightArmorEffect extends BaseCombatLayeredRenderingPlugin {
        private final ShipAPI ship;
        private final boolean driftLeft;
        private final Vector2f dir;
        private final Vector2f perp;
        private final float lat0;
        private final float perp0;
        private final float latPeak;
        private final float latEnd;
        private final float perpEnd;
        private final float totalDisplacement;
        private final float speedBonus;
        private final CombatEngineLayers mainLayer;

        private final SpriteAPI[] frames = new SpriteAPI[ROLL_FRAME_COUNT];
        private final List<Part> parts = new ArrayList<>();
        private final List<Afterimage> afterimages = new ArrayList<>();

        private float elapsed = 0f;
        private float afterimageTimer = 0f;
        private float sparkTimer = 0f;
        private boolean finished = false;
        private boolean settleFlashDone = false;

        // 当前帧的渲染状态（advance 里算好，render 里用）
        private float seqPos = 0f;
        private float bank = 0f;
        private float scale = 1f;

        FlightArmorEffect(ShipAPI ship, boolean driftLeft) {
            super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
            this.ship = ship;
            this.driftLeft = driftLeft;

            float thrustAngle = ship.getFacing() + (driftLeft ? 90f : -90f);
            dir = Misc.getUnitVectorAtDegreeAngle(thrustAngle);
            perp = Misc.getUnitVectorAtDegreeAngle(thrustAngle + 90f);

            Vector2f v0 = ship.getVelocity();
            lat0 = Vector2f.dot(v0, dir);
            float p0 = Vector2f.dot(v0, perp);

            float baseMax = Math.max(50f, ship.getMutableStats().getMaxSpeed().getModifiedValue());
            float endLat = baseMax * END_LATERAL_SPEED_FRACTION;
            float endPerp = p0 * END_FORWARD_KEEP;
            float endSpeed = (float) Math.hypot(endLat, endPerp);
            float limit = baseMax * 0.95f;
            if (endSpeed > limit) {
                endLat *= limit / endSpeed;
                endPerp *= limit / endSpeed;
            }
            latEnd = endLat;
            perp0 = p0;
            perpEnd = endPerp;

            // 由目标距离反推峰值速度：
            // D = T * [a*(lat0/3 + 2*peak/3) + (1-a)*(end + peak)/2]
            float a = RISE_FRACTION;
            float peak = (DODGE_DISTANCE / DURATION - a * lat0 / 3f - (1f - a) * latEnd / 2f)
                    / (2f * a / 3f + (1f - a) / 2f);
            latPeak = Math.max(peak, Math.max(latEnd, lat0));
            totalDisplacement = Math.max(1f, displacementAt(1f));
            speedBonus = Math.max(0f, Math.max(latPeak, (float) Math.hypot(latPeak, p0)) - baseMax + 50f);

            mainLayer = ship.getLayer() != null ? ship.getLayer() : CombatEngineLayers.CRUISERS_LAYER;

            for (int i = 0; i < ROLL_FRAME_COUNT; i++) {
                frames[i] = Global.getSettings().getSprite(SPRITE_CATEGORY, String.format("frame_%02d", i));
            }
            collectParts();
            spawnLaunchEffects();
        }

        // ---------------- 速度曲线 ----------------

        private float lateralSpeedAt(float u) {
            float a = RISE_FRACTION;
            if (u < a) {
                float s = u / a;
                float ease = 1f - (1f - s) * (1f - s);
                return lat0 + (latPeak - lat0) * ease;
            }
            float s = (u - a) / (1f - a);
            return latEnd + (latPeak - latEnd) * (1f - smootherstep(s));
        }

        private float displacementAt(float u) {
            float a = RISE_FRACTION;
            u = clamp01(u);
            if (u < a) {
                float s = u / a;
                return a * DURATION * (lat0 * s + (latPeak - lat0) * (s * s - s * s * s / 3f));
            }
            float rise = a * DURATION * (lat0 + (latPeak - lat0) * (2f / 3f));
            float s = (u - a) / (1f - a);
            return rise + (1f - a) * DURATION * (latEnd * s + (latPeak - latEnd) * decayIntegral(s));
        }

        // ---------------- 部件 ----------------

        private void collectParts() {
            for (String slotId : PART_SLOTS) {
                WeaponAPI weapon = findWeapon(slotId);
                if (weapon == null || weapon.getSpec() == null) {
                    continue;
                }
                String base = weapon.getSpec().getTurretSpriteName();
                if (base == null || base.isEmpty()) {
                    continue;
                }
                SpriteAPI start;
                SpriteAPI end;
                if ("LEGS".equals(slotId)) {
                    int legFrame = LEG_DEFAULT_FRAME;
                    if (weapon.getAnimation() != null) {
                        legFrame = weapon.getAnimation().getFrame();
                        if (legFrame >= LEG_BLANK_FRAME) {
                            legFrame = LEG_DEFAULT_FRAME;
                        }
                    }
                    start = loadSprite(framePath(base, legFrame));
                    end = loadSprite(framePath(base, LEG_DEFAULT_FRAME));
                } else {
                    start = loadSprite(base);
                    end = start;
                }
                if (start != null && end != null) {
                    parts.add(new Part(weapon, start, end));
                }
            }
        }

        private WeaponAPI findWeapon(String slotId) {
            for (WeaponAPI weapon : ship.getAllWeapons()) {
                if (weapon.getSlot() != null && slotId.equals(weapon.getSlot().getId())) {
                    return weapon;
                }
            }
            return null;
        }

        private static String framePath(String base, int frame) {
            if (base.endsWith("_00.png")) {
                return base.substring(0, base.length() - "_00.png".length()) + String.format("_%02d.png", frame);
            }
            return base;
        }

        private static SpriteAPI loadSprite(String path) {
            try {
                return Global.getSettings().getSprite(path);
            } catch (Throwable t) {
                return null;
            }
        }

        private void setSlotFrame(String slotId, int frame) {
            WeaponAPI weapon = findWeapon(slotId);
            if (weapon == null || weapon.getAnimation() == null) {
                return;
            }
            weapon.getAnimation().pause();
            int maxFrame = Math.max(0, weapon.getAnimation().getNumFrames() - 1);
            weapon.getAnimation().setFrame(Math.max(0, Math.min(frame, maxFrame)));
        }

        private void hideRealShip() {
            // 机体由别的脚本自己画时，这里没有要藏的东西，也不去动透明度。
            if (ship.getCustomData().containsKey(EXTERNAL_BODY_KEY)) return;
            ship.setExtraAlphaMult2(0f);
            for (String slotId : PART_SLOTS) {
                setSlotFrame(slotId, "LEGS".equals(slotId) ? LEG_BLANK_FRAME : BLANK_FRAME);
                WeaponAPI weapon = findWeapon(slotId);
                if (weapon != null) {
                    weapon.setForceNoFireOneFrame(true);
                }
            }
        }

        private void restoreRealShip() {
            if (ship.getCustomData().containsKey(EXTERNAL_BODY_KEY)) return;
            ship.setExtraAlphaMult2(1f);
            for (String slotId : PART_SLOTS) {
                setSlotFrame(slotId, "LEGS".equals(slotId) ? LEG_DEFAULT_FRAME : 0);
            }
        }

        // ---------------- 每帧逻辑 ----------------

        @Override
        public void advance(float amount) {
            CombatEngineAPI engine = Global.getCombatEngine();
            if (engine == null || engine.isPaused() || amount <= 0f) {
                return;
            }

            for (Iterator<Afterimage> it = afterimages.iterator(); it.hasNext();) {
                Afterimage img = it.next();
                img.age += amount;
                if (img.age >= AFTERIMAGE_LIFE) {
                    it.remove();
                }
            }

            if (finished) {
                return;
            }
            if (!ship.isAlive() || ship.isHulk() || !engine.isEntityInPlay(ship)) {
                finish(false);
                return;
            }

            elapsed += amount;
            float u = clamp01(elapsed / DURATION);

            ship.setCustomData(Moci_RX104FFLegAnimationController.FLIGHT_ARMOR_ACTIVE_KEY, true);
            ship.setCustomData(Moci_MobileSuitsIDcard.ENGINE_RENDER_SUPPRESSED_KEY, true);
            Moci_CollisionStateManager.getInstance().setCollisionModifier(ship, COLLISION_MODIFIER_ID,
                    COLLISION_PRIORITY, CollisionClass.NONE);
            hideRealShip();

            applyVelocity(u);

            float dispNorm = displacementAt(u) / totalDisplacement;
            float progress = clamp01(ANIM_DISPLACEMENT_WEIGHT * dispNorm + (1f - ANIM_DISPLACEMENT_WEIGHT) * u);
            seqPos = progress * SEQ_LAST;
            float arc = (float) Math.sin(Math.PI * u);
            bank = (driftLeft ? 1f : -1f) * MAX_BANK * arc;
            scale = 1f + MAX_SCALE_BOOST * arc;
            ship.setCustomData(ROLL_DEGREES_KEY, (driftLeft ? -360f : 360f) * progress);

            if (entity != null) {
                entity.getLocation().set(ship.getLocation());
            }

            spawnTrailEffects(amount, u);

            if (elapsed >= DURATION) {
                finish(true);
            }
        }

        private void applyVelocity(float u) {
            ship.getMutableStats().getMaxSpeed().modifyFlat(MOD_ID, speedBonus);

            float lat = lateralSpeedAt(u);
            float fwd = perp0 + (perpEnd - perp0) * smoothstep(u);
            ship.getVelocity().set(dir.x * lat + perp.x * fwd, dir.y * lat + perp.y * fwd);

            ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
            ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
            ship.blockCommandForOneFrame(ShipCommand.STRAFE_LEFT);
            ship.blockCommandForOneFrame(ShipCommand.STRAFE_RIGHT);
            ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
        }

        private void finish(boolean normalEnd) {
            if (finished) {
                return;
            }
            finished = true;
            seqPos = SEQ_LAST;

            ship.removeCustomData(Moci_RX104FFLegAnimationController.FLIGHT_ARMOR_ACTIVE_KEY);
            ship.removeCustomData(Moci_MobileSuitsIDcard.ENGINE_RENDER_SUPPRESSED_KEY);
            ship.removeCustomData(ROLL_DEGREES_KEY);
            Moci_CollisionStateManager.getInstance().removeCollisionModifier(ship, COLLISION_MODIFIER_ID);
            ship.getMutableStats().getMaxSpeed().unmodify(MOD_ID);
            ship.getMutableStats().getDeceleration().unmodify(MOD_ID);
            restoreRealShip();

            if (normalEnd) {
                // 落在曲线终点，保证不超过正常航速
                float lat = latEnd;
                float fwd = perpEnd;
                ship.getVelocity().set(dir.x * lat + perp.x * fwd, dir.y * lat + perp.y * fwd);
            }
        }

        // ---------------- 粒子特效 ----------------

        private Vector2f shipPoint(float forward, float left) {
            float facing = ship.getFacing();
            Vector2f f = Misc.getUnitVectorAtDegreeAngle(facing);
            Vector2f l = Misc.getUnitVectorAtDegreeAngle(facing + 90f);
            Vector2f loc = ship.getLocation();
            return new Vector2f(loc.x + f.x * forward + l.x * left, loc.y + f.y * forward + l.y * left);
        }

        private void spawnLaunchEffects() {
            CombatEngineAPI engine = Global.getCombatEngine();
            Vector2f loc = new Vector2f(ship.getLocation());
            Vector2f shipVel = new Vector2f(ship.getVelocity());

            engine.addHitParticle(loc, shipVel, 260f, 0.7f, 0.12f, FLASH_COLOR);

            // 反方向的喷射气团：从背侧推进器位置喷出
            float sideSign = driftLeft ? -1f : 1f; // 向左漂时从右侧喷
            for (int i = 0; i < 12; i++) {
                Vector2f origin = shipPoint(MathUtils.getRandomNumberInRange(-60f, 40f),
                        sideSign * MathUtils.getRandomNumberInRange(40f, 110f));
                float speed = MathUtils.getRandomNumberInRange(120f, 320f);
                Vector2f vel = new Vector2f(-dir.x * speed, -dir.y * speed);
                Vector2f jitter = MathUtils.getRandomPointInCircle(null, 60f);
                Vector2f.add(vel, jitter, vel);
                engine.addNebulaParticle(origin, vel, MathUtils.getRandomNumberInRange(35f, 75f), 2.2f,
                        0.05f, 0.25f, MathUtils.getRandomNumberInRange(0.45f, 0.8f), BURST_COLOR);
            }
            for (int i = 0; i < 16; i++) {
                Vector2f origin = shipPoint(MathUtils.getRandomNumberInRange(-60f, 40f), sideSign * 70f);
                float speed = MathUtils.getRandomNumberInRange(250f, 600f);
                float angle = Misc.getAngleInDegrees(dir) + 180f + MathUtils.getRandomNumberInRange(-30f, 30f);
                Vector2f vel = Misc.getUnitVectorAtDegreeAngle(angle);
                vel.scale(speed);
                engine.addSmoothParticle(origin, vel, MathUtils.getRandomNumberInRange(8f, 18f), 1f,
                        MathUtils.getRandomNumberInRange(0.25f, 0.5f), SPARK_COLOR);
            }

            try {
                RippleDistortion ripple = new RippleDistortion(loc, shipVel);
                ripple.setSize(320f);
                ripple.setIntensity(28f);
                ripple.setFrameRate(60f / 0.45f);
                ripple.fadeInSize(0.45f);
                ripple.fadeOutIntensity(0.4f);
                DistortionShader.addDistortion(ripple);
            } catch (Throwable ignored) {
                // GraphicsLib 的扭曲着色器被关掉时直接跳过
            }
        }

        private void spawnTrailEffects(float amount, float u) {
            CombatEngineAPI engine = Global.getCombatEngine();

            // 冲刺段的拖尾火花，越快越密
            float speedFactor = clamp01(lateralSpeedAt(u) / Math.max(1f, latPeak));
            sparkTimer += amount;
            if (u < 0.7f && sparkTimer >= 0.02f) {
                sparkTimer = 0f;
                float sideSign = driftLeft ? -1f : 1f;
                int count = speedFactor > 0.6f ? 2 : 1;
                for (int i = 0; i < count; i++) {
                    Vector2f origin = shipPoint(MathUtils.getRandomNumberInRange(-70f, 30f),
                            sideSign * MathUtils.getRandomNumberInRange(50f, 100f));
                    Vector2f vel = new Vector2f(ship.getVelocity());
                    vel.scale(0.25f);
                    vel.x -= dir.x * 180f * speedFactor;
                    vel.y -= dir.y * 180f * speedFactor;
                    engine.addSmoothParticle(origin, vel, MathUtils.getRandomNumberInRange(10f, 22f),
                            0.8f * speedFactor + 0.2f, 0.3f, SPARK_COLOR);
                }
            }

            // 残影：记录当前最接近的翻滚帧
            afterimageTimer += amount;
            if (afterimageTimer >= AFTERIMAGE_INTERVAL && u > 0.05f && u < 0.9f) {
                afterimageTimer = 0f;
                int frame = Math.round(seqPos);
                if (frame >= 1 && frame <= ROLL_FRAME_COUNT) {
                    afterimages.add(new Afterimage(new Vector2f(ship.getLocation()),
                            ship.getFacing() - 90f + bank, scale, displayFrame(frame) - 1));
                }
            }

            // 收势：重新合拢时一道细小的闪光
            if (!settleFlashDone && u >= 0.88f) {
                settleFlashDone = true;
                engine.addHitParticle(new Vector2f(ship.getLocation()), new Vector2f(ship.getVelocity()),
                        170f, 0.45f, 0.14f, FLASH_COLOR);
            }
        }

        // ---------------- 渲染 ----------------

        /** 时间顺序的序列位置 -> 实际显示的帧（向左漂时倒放）。 */
        private int displayFrame(int seqIndex) {
            return driftLeft ? SEQ_LAST - seqIndex : seqIndex;
        }

        @Override
        public EnumSet<CombatEngineLayers> getActiveLayers() {
            return EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER, mainLayer);
        }

        @Override
        public float getRenderRadius() {
            return 900f;
        }

        @Override
        public boolean isExpired() {
            return finished && afterimages.isEmpty();
        }

        @Override
        public void render(CombatEngineLayers layer, ViewportAPI viewport) {
            if (ship.getCustomData().containsKey(EXTERNAL_BODY_KEY)) {
                return;
            }
            float alphaMult = viewport.getAlphaMult();
            if (layer == CombatEngineLayers.BELOW_SHIPS_LAYER) {
                renderAfterimages(alphaMult);
            }
            if (layer == mainLayer && !finished) {
                renderBody(alphaMult);
            }
        }

        private void renderAfterimages(float alphaMult) {
            for (Afterimage img : afterimages) {
                if (img.frame < 0 || img.frame >= ROLL_FRAME_COUNT || frames[img.frame] == null) {
                    continue;
                }
                float fade = (img.age / AFTERIMAGE_LIFE - AFTERIMAGE_HOLD) / (1f - AFTERIMAGE_HOLD);
                float alpha = 0.38f * (1f - smoothstep(fade)) * alphaMult;
                drawFrame(frames[img.frame], img.loc, img.angle, img.scale, alpha, AFTERIMAGE_COLOR, true);
            }
        }

        private void renderBody(float alphaMult) {
            int lower = (int) Math.floor(seqPos);
            if (lower >= SEQ_LAST) {
                drawSeq(SEQ_LAST, alphaMult);
                return;
            }
            float f = seqPos - lower;
            // 下层（来源帧）在后半段才逐渐退场，上层（目标帧）线性淡入：
            // 过渡两端都与相邻区间无缝衔接，中间的透明度损失不超过约 7%。
            float lowerAlpha = f <= 0.5f ? 1f : 1f - ((f - 0.5f) / 0.5f) * ((f - 0.5f) / 0.5f);
            drawSeq(lower, lowerAlpha * alphaMult);
            drawSeq(lower + 1, f * alphaMult);
        }

        private void drawSeq(int seqIndex, float alpha) {
            if (alpha <= 0.003f) {
                return;
            }
            int shown = displayFrame(seqIndex);
            if (shown <= 0 || shown >= SEQ_LAST) {
                drawComposite(alpha, seqIndex == 0);
                return;
            }
            SpriteAPI sprite = frames[shown - 1];
            if (sprite == null) {
                return;
            }
            float angle = ship.getFacing() - 90f + bank;
            drawFrame(sprite, ship.getLocation(), angle, scale, alpha, Color.WHITE, false);
        }

        private void drawFrame(SpriteAPI sprite, Vector2f center, float spriteAngle, float scl, float alpha,
                Color color, boolean additive) {
            // 贴图中心相对舰船中心的偏移：图片 x 向右 = 舰船右侧，图片 y 向下 = 舰船后方
            float facing = spriteAngle + 90f;
            Vector2f fwd = Misc.getUnitVectorAtDegreeAngle(facing);
            Vector2f left = Misc.getUnitVectorAtDegreeAngle(facing + 90f);
            float forwardOff = -FRAME_OFFSET_Y * scl;
            float leftOff = -FRAME_OFFSET_X * scl;
            float x = center.x + fwd.x * forwardOff + left.x * leftOff;
            float y = center.y + fwd.y * forwardOff + left.y * leftOff;

            sprite.setAngle(spriteAngle);
            float w = sprite.getWidth();
            float h = sprite.getHeight();
            sprite.setSize(w * scl, h * scl);
            sprite.setColor(color);
            sprite.setAlphaMult(clamp01(alpha));
            if (additive) {
                sprite.setAdditiveBlend();
            } else {
                sprite.setNormalBlend();
            }
            sprite.renderAtCenter(x, y);
            sprite.setSize(w, h);
        }

        private void drawComposite(float alpha, boolean start) {
            Vector2f center = ship.getLocation();
            float bankRad = (float) Math.toRadians(bank);
            float cos = (float) Math.cos(bankRad);
            float sin = (float) Math.sin(bankRad);
            for (Part part : parts) {
                SpriteAPI sprite = start ? part.startSprite : part.endSprite;
                Vector2f wl = part.weapon.getLocation();
                float dx = (wl.x - center.x) * scale;
                float dy = (wl.y - center.y) * scale;
                float x = center.x + dx * cos - dy * sin;
                float y = center.y + dx * sin + dy * cos;
                float w = sprite.getWidth();
                float h = sprite.getHeight();
                sprite.setSize(w * scale, h * scale);
                sprite.setAngle(part.weapon.getCurrAngle() - 90f + bank);
                sprite.setColor(Color.WHITE);
                sprite.setAlphaMult(clamp01(alpha));
                sprite.setNormalBlend();
                sprite.renderAtCenter(x, y);
                sprite.setSize(w, h);
            }
        }
    }
}
