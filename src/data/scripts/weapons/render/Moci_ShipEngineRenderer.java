package data.scripts.weapons.render;

import java.awt.Color;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.apache.log4j.Logger;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.EngineSlotAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI.ShipEngineAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipSystemSpecAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;

import data.scripts.weapons.mech.Moci_MechTransformController;

/**
 * 舰船引擎火焰 / 辉光 / 尾迹的自绘版，逐行复刻原版 0.98a 的绘制（规格见
 * docs/superpowers/plans/2026-12-01-原版引擎绘制规格.md；来源是原版引擎控制器的反编译）。
 *
 * <p>用途：关节机甲的喷口要跟随 BODY 转动，而原版喷口位置没有公开的写入口。
 * 这里只用公开接口：关掉原生火焰（{@link ShipAPI#setRenderEngines}），尾迹宽度在
 * 舰船加入战斗前置零，然后按原版公式自己画在算好的位置上。</p>
 *
 * <p>三种模式（LunaLib 设置 {@code Moci_engineRenderMode}）：
 * <ul>
 *   <li>takeover：接管并跟随 BODY（默认）；</li>
 *   <li>compare：原生照常绘制，自绘版画在舰船左侧作为“对照影子”，不跟随 BODY，用来肉眼比对是否一致；</li>
 *   <li>native：完全不介入。</li>
 * </ul></p>
 */
public final class Moci_ShipEngineRenderer extends BaseCombatLayeredRenderingPlugin {

    private static final Logger LOG = Global.getLogger(Moci_ShipEngineRenderer.class);
    private static final String PREFIX = "[MOCI-ENGINE] ";

    public static final String KEY = "moci_ship_engine_renderer";
    private static final String PREP_KEY = "moci_ship_engine_renderer_prep";
    private static final String SETTING_ID = "Moci_engineRenderMode";

    public enum Mode { TAKEOVER, COMPARE, NATIVE }

    // ------------------------------------------------------------------ 原版常量
    private static final float MAX_SPREAD = 90f;          // EngineSlot.getMaxSpread() 恒为 90
    private static final float ACCEL_TIME = 1f;           // getAccelTimeToMaxGlow() 恒为 1
    private static final float TEX_INSET = 0.01f;
    private static final String TEX_GLOW = "graphics/fx/engineglow32.png";
    private static final String TEX_OUTLINE = "graphics/fx/engineflame32.png";
    private static final String TEX_HIT_GLOW = "graphics/fx/hit_glow.png";
    private static final String TEX_CONTRAIL = "graphics/fx/contrail64b.png";
    private static final String TEX_PARTICLE = "graphics/fx/particlealpha32sq.png";
    private static final String TEX_SMOKE = "graphics/fx/smoke32.png";

    // ================================================================== 准备与挂载

    /** 舰船加入战斗前尾迹参数的原值（接管模式会把引擎槽的尾迹宽度置零）。 */
    private static final class ContrailParams {
        final float width, duration, widthMult, speedMult, angVelMult, minSeg, spawnDist;
        final Color color;

        ContrailParams(EngineSlotAPI s) {
            width = s.getContrailWidth();
            duration = s.getContrailDuration();
            widthMult = s.getContrailWidthMultiplier();
            speedMult = s.getContrailSpeedMultMaxSpeed();
            angVelMult = s.getContrailSpeedMultAngVel();
            minSeg = s.getContrailMinSegLength();
            spawnDist = s.getContrailSpawnDistMult();
            color = s.getContrailColor();
        }
    }

    private static final class Prep {
        final Mode mode;
        final Map<EngineSlotAPI, ContrailParams> originals;

        Prep(Mode mode, Map<EngineSlotAPI, ContrailParams> originals) {
            this.mode = mode;
            this.originals = originals;
        }
    }

    public static Mode configuredMode() {
        try {
            String v = lunalib.lunaSettings.LunaSettings.getString("moci_shippack", SETTING_ID);
            if ("compare".equalsIgnoreCase(v)) return Mode.COMPARE;
            if ("native".equalsIgnoreCase(v)) return Mode.NATIVE;
        } catch (Throwable ignored) {
            // 没装 LunaLib 或设置未注册：用默认
        }
        return Mode.TAKEOVER;
    }

    /**
     * 在 {@code applyEffectsAfterShipCreation} 里调用（早于舰船加入战斗、原生尾迹注册）。
     * 只处理带装饰 BODY 槽的关节机甲。
     */
    public static void prepare(ShipAPI ship) {
        try {
            if (ship == null || Global.getCurrentState() != GameState.COMBAT) return;
            if (ship.getCustomData().containsKey(PREP_KEY) || ship.isFighter()) return;
            Mode mode = configuredMode();
            if (mode == Mode.NATIVE || !hasBodySlot(ship)) return;
            List<EngineSlotAPI> slots = engineLocations(ship);
            if (slots == null || slots.isEmpty()) return;
            Map<EngineSlotAPI, ContrailParams> originals = new IdentityHashMap<>();
            for (EngineSlotAPI s : slots) {
                originals.put(s, new ContrailParams(s));
            }
            if (mode == Mode.TAKEOVER) {
                for (EngineSlotAPI s : slots) {
                    s.setContrailWidth(0f); // 原生尾迹注册时拷贝宽度 → 两种原生尾迹都不可见
                }
            }
            ship.setCustomData(PREP_KEY, new Prep(mode, originals));
        } catch (Throwable t) {
            LOG.warn(PREFIX + "准备引擎接管失败，保留原生绘制：" + t);
        }
    }

    /** 每帧可调；舰船已准备且引擎列表就绪后挂上渲染器。 */
    public static void ensure(ShipAPI ship) {
        if (ship == null || ship.getCustomData().containsKey(KEY)) return;
        Object p = ship.getCustomData().get(PREP_KEY);
        if (!(p instanceof Prep prep)) return;
        CombatEngineAPI engine = Global.getCombatEngine();
        ShipEngineControllerAPI ec = ship.getEngineController();
        if (engine == null || ec == null || ec.getShipEngines().isEmpty()) return;
        try {
            Moci_ShipEngineRenderer r = new Moci_ShipEngineRenderer(ship, prep);
            ship.setCustomData(KEY, r);
            engine.addLayeredRenderingPlugin(r);
            if (prep.mode == Mode.TAKEOVER) ship.setRenderEngines(false);
        } catch (Throwable t) {
            ship.setCustomData(KEY, Boolean.FALSE);
            LOG.warn(PREFIX + "挂载引擎渲染器失败，保留原生火焰：" + ship.getHullSpec().getHullId() + " " + t);
        }
    }

    public static Moci_ShipEngineRenderer get(ShipAPI ship) {
        Object r = ship == null ? null : ship.getCustomData().get(KEY);
        return r instanceof Moci_ShipEngineRenderer own ? own : null;
    }

    /**
     * 供 Kratogen 等叠加光效查询某个喷口当前的世界位置；返回喷口朝向，未接管时返回 NaN。
     */
    public static float poseOf(ShipAPI ship, ShipEngineAPI engine, Vector2f out) {
        Moci_ShipEngineRenderer r = get(ship);
        if (r == null || r.mode != Mode.TAKEOVER || r.failed) return Float.NaN;
        for (Slot s : r.slots) {
            if (s.engine == engine) {
                r.updateBodyPose();
                return r.pose(s, out);
            }
        }
        return Float.NaN;
    }

    /** 代替 {@code ShipEngineControllerAPI.setFlameLevel}：原生与自绘的电平一起写。 */
    public static void setFlameLevel(ShipAPI ship, EngineSlotAPI slot, float level) {
        if (ship == null || ship.getEngineController() == null) return;
        ship.getEngineController().setFlameLevel(slot, level);
        Moci_ShipEngineRenderer r = get(ship);
        if (r != null) {
            for (Slot s : r.slots) if (s.api == slot) s.level = level;
        }
    }

    /** 代替 {@code fadeToOtherColor}：记录原版用来混合火焰颜色的 effectLevel。 */
    public static void fadeToOtherColor(ShipAPI ship, Object key, Color color, Color contrailColor,
                                        float effectLevel, float maxBlend) {
        if (ship == null || ship.getEngineController() == null) return;
        ship.getEngineController().fadeToOtherColor(key, color, contrailColor, effectLevel, maxBlend);
        Moci_ShipEngineRenderer r = get(ship);
        if (r != null) {
            r.colorBlend = effectLevel;
            if (contrailColor != null) r.contrailShift.shift(key, contrailColor, maxBlend);
        }
    }

    private static boolean hasBodySlot(ShipAPI ship) {
        if (ship.getHullSpec() == null) return false;
        for (WeaponSlotAPI slot : ship.getHullSpec().getAllWeaponSlotsCopy()) {
            if ("BODY".equals(slot.getId()) && slot.isDecorative()) return true;
        }
        return false;
    }

    /** 引擎槽实现类上未混淆的 public 方法；只在加入战斗前（getShipEngines 还为空时）使用。 */
    private static List<EngineSlotAPI> engineLocations(ShipAPI ship) {
        try {
            Method m = ship.getClass().getMethod("getEngineLocations");
            Object v = m.invoke(ship);
            if (!(v instanceof List<?> list)) return null;
            List<EngineSlotAPI> out = new ArrayList<>();
            for (Object o : list) {
                if (!(o instanceof EngineSlotAPI s)) return null;
                out.add(s);
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn(PREFIX + "无法读取引擎槽列表，保留原生绘制：" + e);
            return null;
        }
    }

    // ================================================================== 状态

    private final ShipAPI ship;
    private final Mode mode;
    private final List<Slot> slots = new ArrayList<>();
    private final List<Particle> particles = new ArrayList<>();
    private final EnumSet<CombatEngineLayers> layers;
    private final CombatEngineLayers flameLayer;
    private final boolean omega, withSpread;
    private final SpriteAPI glowTex, outlineTex, hitGlow, contrailTex, particleTex, smokeTex;
    private CombatEngineAPI engine;
    private boolean failed;

    // 原版 G 的整船字段
    private float sinceAccel = 0.05f, sinceFlare = 0.05f;
    private boolean accelFrame, flareFrame, accelVisual;
    private float wobbleClock;
    private final Fader boost = new Fader(0.5f, 0.5f, false);
    private final Fader flash = new Fader(0.5f, 0.5f, true);
    private boolean lastBoost;
    /** 原版字段 interface：最近一次 fadeToOtherColor 的 effectLevel。 */
    private float colorBlend = 1f;
    private final ColorShift contrailShift = new ColorShift();
    private boolean showHiddenNozzles = true;
    private final Fader hiddenNozzleShift = new Fader(1f, 1f, true);
    private boolean lastSystemActive;
    private boolean everAccel;
    private int omegaCounter;

    // BODY 跟随（每帧更新一次）
    private WeaponAPI body;
    private boolean bodySearched;
    private float bodyYaw;
    private final Vector2f bodyPivot = new Vector2f(), bodyRest = new Vector2f();
    private boolean bodyPoseValid;
    private float bodyPoseStamp = -1f;

    private Moci_ShipEngineRenderer(ShipAPI ship, Prep prep) {
        this.ship = ship;
        this.mode = prep.mode;
        List<ShipEngineAPI> engines = ship.getEngineController().getShipEngines();
        Moci_EngineStyleCatalog.Style first = null;
        int unmatched = 0;
        for (ShipEngineAPI e : engines) {
            EngineSlotAPI api = e.getEngineSlot();
            Moci_EngineStyleCatalog.Style style = Moci_EngineStyleCatalog.get(e.getStyleId(), api);
            if (first == null) first = style;
            ContrailParams params = prep.originals.get(api);
            if (params == null) params = matchOriginal(prep, api);
            if (params == null) {
                unmatched++;
                params = new ContrailParams(api);
            }
            slots.add(new Slot(e, api, style, params));
        }
        LOG.info(PREFIX + ship.getHullSpec().getHullId() + " 引擎自绘已挂载：模式=" + prep.mode
                + " 喷口=" + slots.size() + " 未匹配原值=" + unmatched
                + " 样式=" + (first == null ? "-" : first.id + "/" + first.mode));
        omega = first != null && first.omegaMode;
        withSpread = first == null || first.withSpread;
        glowTex = sprite(first != null && first.glowSprite != null ? first.glowSprite : TEX_GLOW);
        outlineTex = sprite(first != null && first.glowOutline != null ? first.glowOutline : TEX_OUTLINE);
        hitGlow = sprite(TEX_HIT_GLOW);
        hitGlow.setAdditiveBlend();
        contrailTex = sprite(TEX_CONTRAIL);
        particleTex = sprite(TEX_PARTICLE);
        smokeTex = sprite(TEX_SMOKE);

        CombatEngineLayers shipLayer = ship.getLayer() == null ? CombatEngineLayers.FRIGATES_LAYER : ship.getLayer();
        // 原版火焰画在船体贴图之后、武器之前；插件无法插到两者之间。机甲的 BODY 等是武器，
        // 必须盖住喷口根部，所以画在舰船所在层的下一层。
        CombatEngineLayers[] all = CombatEngineLayers.values();
        flameLayer = shipLayer.ordinal() > 0 ? all[shipLayer.ordinal() - 1] : shipLayer;
        layers = EnumSet.of(flameLayer, CombatEngineLayers.CONTRAILS_LAYER, CombatEngineLayers.BELOW_PLANETS);
    }

    /** 引擎槽对象若不是准备时那一个，按相对位置、角度、尺寸找回原值。 */
    private static ContrailParams matchOriginal(Prep prep, EngineSlotAPI api) {
        Vector2f p = api.computePosition(new Vector2f(), 0f);
        for (Map.Entry<EngineSlotAPI, ContrailParams> e : prep.originals.entrySet()) {
            EngineSlotAPI o = e.getKey();
            if (Vector2f.sub(o.computePosition(new Vector2f(), 0f), p, null).lengthSquared() < 0.01f
                    && Math.abs(o.getAngle() - api.getAngle()) < 0.01f
                    && o.getLength() == api.getLength() && o.getWidth() == api.getWidth()) {
                return e.getValue();
            }
        }
        return null;
    }

    private static SpriteAPI sprite(String path) {
        try {
            Global.getSettings().loadTexture(path);
        } catch (Exception ignored) {
            // 原版资源通常已加载
        }
        return Global.getSettings().getSprite(path);
    }

    private final class Slot {
        final ShipEngineAPI engine;
        final EngineSlotAPI api;
        final Moci_EngineStyleCatalog.Style style;
        final ContrailParams contrail;
        final boolean hidden;
        float level = 0.4f, spread = 0f, scroll = (float) Math.random(), wobble = 0f, saved = 0f;
        boolean flamedOut;
        boolean wasActive = true;
        final QuadStrip strip;
        final Emitter emitter;

        Slot(ShipEngineAPI engine, EngineSlotAPI api, Moci_EngineStyleCatalog.Style style, ContrailParams contrail) {
            this.engine = engine;
            this.api = api;
            this.style = style;
            this.contrail = contrail;
            this.hidden = engine.isSystemActivated();
            strip = style.mode == Moci_EngineStyleCatalog.ContrailMode.QUAD_STRIP ? new QuadStrip(this) : null;
            emitter = style.mode == Moci_EngineStyleCatalog.ContrailMode.PARTICLES ? new Emitter(this) : null;
        }
    }

    // ================================================================== 位置

    /** 每帧一次：BODY 的支点与转角（不跟随时为 0）。 */
    private void updateBodyPose() {
        CombatEngineAPI e = engine != null ? engine : Global.getCombatEngine();
        float stamp = e == null ? 0f : e.getTotalElapsedTime(true);
        if (stamp == bodyPoseStamp) return;
        bodyPoseStamp = stamp;
        bodyPoseValid = false;
        bodyYaw = 0f;
        if (mode != Mode.TAKEOVER) return;
        if (!bodySearched) {
            bodySearched = true;
            for (WeaponAPI w : ship.getAllWeapons()) {
                if (w.getSlot() != null && "BODY".equals(w.getSlot().getId()) && w.isDecorative()) {
                    body = w;
                    break;
                }
            }
            if (body != null) bodyRest.set(body.getSlot().getLocation());
        }
        if (body == null) return;
        float facing = ship.getFacing();
        boolean transformed = Boolean.TRUE.equals(ship.getCustomData().get(Moci_MechTransformController.CUSTOM_PARTS_HIDDEN))
                || Boolean.TRUE.equals(ship.getCustomData().get(Moci_MechTransformController.CUSTOM_TRANSFORMED));
        if (transformed) {
            bodyPivot.set(bodyRest);
        } else {
            bodyYaw = shortest(facing + body.getSlot().getAngle(), body.getCurrAngle());
            Vector2f origin = new Vector2f(body.getLocation());
            Vector2f offset = body.getRenderOffsetForDecorativeBeamWeaponsOnly();
            if (offset != null) Vector2f.add(origin, rotate(offset, facing), origin);
            bodyPivot.set(rotate(Vector2f.sub(origin, ship.getLocation(), null), -facing));
        }
        bodyPoseValid = true;
    }

    /** 喷口世界坐标写入 out，返回喷口朝向（= 原版 computeMidArcAngle，加 BODY 转角）。 */
    private float pose(Slot s, Vector2f out) {
        float facing = ship.getFacing();
        Vector2f rel = s.api.computePosition(new Vector2f(), facing);
        float angle = s.api.computeMidArcAngle(facing);
        if (bodyPoseValid) {
            Vector2f local = rotate(rel, -facing);
            Vector2f moved = Vector2f.add(bodyPivot, rotate(Vector2f.sub(local, bodyRest, null), bodyYaw), null);
            rel = rotate(moved, facing);
            angle += bodyYaw;
        }
        if (mode == Mode.COMPARE) {
            Vector2f.add(rel, rotate(new Vector2f(0f, compareOffset()), facing), rel);
        }
        out.set(ship.getLocation().x + rel.x, ship.getLocation().y + rel.y);
        return angle;
    }

    private float compareOffset() {
        return Math.max(60f, ship.getCollisionRadius() * 2.2f);
    }

    // ================================================================== 推进

    @Override
    public void init(com.fs.starfarer.api.combat.CombatEntityAPI entity) {
        super.init(entity);
        engine = Global.getCombatEngine();
    }

    private boolean shipLive() {
        return engine != null && engine.isEntityInPlay(ship) && !ship.isHulk();
    }

    @Override
    public void advance(float amount) {
        if (engine == null || engine.isPaused() || amount <= 0f || failed) return;
        try {
            if (shipLive()) {
                if (mode == Mode.TAKEOVER && ship.isRenderEngines()) ship.setRenderEngines(false);
                float timeMult = ship.getMutableStats().getTimeMult().getModifiedValue();
                float dt = amount * (Float.isFinite(timeMult) && timeMult > 0f ? timeMult : 1f);
                updateBodyPose();
                readCommands();
                advanceEngines();
                advanceBoost();
                advanceSystems(dt);
                advanceLevels(dt);
                advanceOmega();
            } else {
                for (Slot s : slots) if (s.strip != null) s.strip.terminated = true;
            }
            for (Slot s : slots) {
                if (s.strip != null) s.strip.advance(amount);
                if (s.emitter != null && shipLive()) s.emitter.advance(amount);
            }
            for (Iterator<Particle> it = particles.iterator(); it.hasNext(); ) {
                Particle p = it.next();
                p.advance(amount);
                if (p.age >= p.maxAge) it.remove();
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    private void fail(Throwable t) {
        failed = true;
        if (mode == Mode.TAKEOVER) ship.setRenderEngines(true);
        LOG.warn(PREFIX + "引擎渲染器出错，已恢复原生火焰（尾迹本场不再显示）："
                + ship.getHullSpec().getHullId(), t);
    }

    /** 原版 processCommands：加速 → G.new；侧移/倒车/减速/自动减速 → G.Ô400000。 */
    private void readCommands() {
        ShipEngineControllerAPI ec = ship.getEngineController();
        if (ec.isDisabled() || ec.isFlamingOut()) return;
        boolean acc = ec.isAccelerating();
        boolean flare = ec.isAcceleratingBackwards() || ec.isDecelerating()
                || ec.isStrafingLeft() || ec.isStrafingRight();
        // 原版 TRIGGER_AUTO_SLOWDOWN：五个移动命令都没有（转向不算）且超速
        boolean autoSlow = !acc && !flare && ship.getVelocity().length() > ship.getMaxSpeed()
                && !(ship.isFighter() && !ship.isWingLeader());
        if (acc) onAccel();
        if (flare || autoSlow) onFlare();
    }

    private void onAccel() {
        if (ship.isStation()) {
            onFlare();
            return;
        }
        if (sinceFlare < 0.05f) return;
        sinceAccel = 0f;
        accelFrame = true;
        flareFrame = false;
    }

    private void onFlare() {
        if (sinceAccel < 0.05f) return;
        sinceFlare = 0f;
        flareFrame = true;
        accelFrame = false;
    }

    /** 原版单引擎 advance：禁用 → 该槽熄灭；恢复 → 电平从 0 爬升。 */
    private void advanceEngines() {
        for (Slot s : slots) {
            if (s.engine.isDisabled()) {
                if (s.wasActive) {
                    s.wasActive = false;
                    s.flamedOut = true;
                }
            } else if (!s.wasActive || s.level == 0f) {
                s.wasActive = true;
                s.level = 0f;
                s.flamedOut = false;
            }
        }
    }

    private void advanceBoost() {
        boolean b = ship.getFluxTracker() != null && ship.getFluxTracker().isEngineBoostActive();
        if (b && !lastBoost) {
            boost.fadeIn();
            flash.fadeIn();
        } else if (!b && lastBoost) {
            boost.fadeOut();
        }
        lastBoost = b;
    }

    /** 舰船系统 / 相位 / 跃迁对引擎的影响：变色混合度、隐藏喷口。 */
    private void advanceSystems(float dt) {
        ShipSystemAPI sys = ship.getSystem();
        boolean sysActive = sys != null && sys.isActive();
        for (ShipSystemAPI s : new ShipSystemAPI[]{sys, ship.getPhaseCloak(), ship.getTravelDrive()}) {
            if (s == null || !s.isActive() || s.getSpecAPI() == null) continue;
            ShipSystemSpecAPI spec = s.getSpecAPI();
            if (spec.getEngineGlowColor() != null) colorBlend = s.getEffectLevel();
            if (spec.getEngineGlowContrailColor() != null) {
                contrailShift.shift(s, spec.getEngineGlowContrailColor(), spec.getEngineGlowMaxBlend());
            }
            showHiddenNozzles = spec.isEngineActivateHiddenNozzles();
        }
        if (sysActive && sys.getSpecAPI() != null) {
            ShipSystemSpecAPI spec = sys.getSpecAPI();
            if (spec.getEngineGlowLengthMult() != 1f || spec.getEngineGlowWidthMult() != 1f
                    || spec.getEngineGlowGlowMult() != 1f) {
                hiddenNozzleShift.fadeIn();
            }
        }
        if (lastSystemActive && !sysActive) showHiddenNozzles = false;
        lastSystemActive = sysActive;
        hiddenNozzleShift.advance(dt);
        contrailShift.advance(dt);
    }

    /** 原版 G.Ø800000：逐字复刻。 */
    private void advanceLevels(float dt) {
        if (ship.isDoNotFlareEnginesWhenStrafingOrDecelerating()) flareFrame = false;
        boost.advance(dt);
        flash.advance(dt);
        sinceAccel += dt;
        sinceFlare += dt;
        ShipEngineControllerAPI ec = ship.getEngineController();
        Vector2f pos = new Vector2f();
        for (Slot s : slots) {
            float rate = 1f / ACCEL_TIME * dt;
            if (s.flamedOut) {
                s.level -= rate;
                if (s.level < 0f) s.level = 0f;
                continue;
            }
            if (s.level < 0.4f) {
                s.level += rate;
                if (s.level > 0.4f) s.level = 0.4f;
                continue;
            }
            s.scroll -= dt;
            while (s.scroll < 0f) s.scroll += 1f;
            wobbleClock += dt;
            s.wobble = (float) Math.sin(wobbleClock * 4f) * 0.5f;
            if (!accelFrame && sinceAccel > 0.05f) {
                s.level += rate * Math.signum(0.4f - s.level);
                accelVisual = false;
            } else {
                s.level += rate;
                if (s.level > 1f) s.level = 1f;
                accelVisual = true;
            }
            if (flareFrame && s.level <= 0.4f) s.level += 0.01f;
            if (!flareFrame) {
                s.spread -= dt * MAX_SPREAD * 3f;
                if (s.spread < 0f) s.spread = 0f;
            } else {
                s.spread += dt * MAX_SPREAD * 3f;
                if (s.spread > MAX_SPREAD) s.spread = MAX_SPREAD;
            }
            if (s.strip != null && accelFrame) {
                float ang = pose(s, pos);
                Vector2f dir = unit(ang);
                float back = s.api.getLength() * Math.min(0.4f, s.level) * s.contrail.spawnDist;
                Vector2f p = new Vector2f(pos.x + dir.x * back, pos.y + dir.y * back);
                float speed = ec.getMaxSpeedWithoutBoost() * s.contrail.speedMult
                        + Math.abs(ship.getAngularVelocity() * s.contrail.angVelMult);
                s.strip.addPoint(p, new Vector2f(dir.x * speed, dir.y * speed), s.level);
            }
        }
        accelFrame = false;
        flareFrame = false;
    }

    /** 原版：槽 0 为 omegaMode 的船，停止加速后每 6 帧断一次带状尾迹。 */
    private void advanceOmega() {
        if (!omega) return;
        if (ship.getEngineController().isAccelerating()) {
            everAccel = true;
            omegaCounter = 0;
        } else if (everAccel) {
            omegaCounter++;
        }
        if (omegaCounter > 5) {
            omegaCounter = 0;
            Vector2f pos = new Vector2f();
            for (Slot s : slots) s.saved = s.level;
            for (Slot s : slots) s.level = 0f;
            for (Slot s : slots) if (s.strip != null) s.strip.terminateSegment();
            for (int i = 0; i < 2; i++) {
                for (Slot s : slots) {
                    if (s.strip == null) continue;
                    float ang = pose(s, pos);
                    Vector2f dir = unit(ang);
                    float speed = ship.getMaxSpeed() * s.contrail.speedMult
                            + Math.abs(ship.getAngularVelocity() * s.contrail.angVelMult);
                    s.strip.addPoint(new Vector2f(pos), new Vector2f(dir.x * speed, dir.y * speed), 0f);
                }
            }
            for (Slot s : slots) s.level = s.saved;
        }
    }

    // ================================================================== 绘制

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public float getRenderRadius() {
        return 1000000f;
    }

    @Override
    public boolean isExpired() {
        if (failed) return true;
        if (engine == null) return false;
        if (engine.isEntityInPlay(ship)) return false;
        if (!particles.isEmpty()) return false;
        for (Slot s : slots) if (s.strip != null && !s.strip.points.isEmpty()) return false;
        return true;
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (failed || engine == null) return;
        try {
            if (layer == CombatEngineLayers.BELOW_PLANETS) {
                renderParticles();
            }
            if (layer == CombatEngineLayers.CONTRAILS_LAYER) {
                for (Slot s : slots) if (s.strip != null) s.strip.render();
            }
            if (layer == flameLayer && shipLive() && !ship.getEngineController().isDisabled()) {
                if (!viewport.isNearViewport(ship.getLocation(), ship.getCollisionRadius() * 1.25f + 50f
                        + (mode == Mode.COMPARE ? compareOffset() : 0f))) return;
                updateBodyPose();
                renderFlames(ship.getCombinedAlphaMult());
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** 原版 G.o00000(float alpha)。 */
    private void renderFlames(float alpha) {
        ShipEngineControllerAPI ec = ship.getEngineController();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        float angVel = ship.getAngularVelocity();
        float turn = -(angVel * 0.15f);
        if (omega) {
            turn *= 2.5f;
            float sgn = Math.signum(-angVel);
            float k = Math.min(1f, Math.abs(angVel) / 120f);
            k *= k;
            turn = sgn * k * 10f;
        }
        float extendLen = ec.getExtendLengthFraction().getCurr();
        float extendWidth = ec.getExtendWidthFraction().getCurr();
        float extendGlow = ec.getExtendGlowFraction().getCurr();
        float boostB = boost.brightness;
        Vector2f pos = new Vector2f();
        for (Slot s : slots) {
            float level = s.level, lvl2 = level;
            if (s.hidden) {
                if (!showHiddenNozzles) continue;
                level *= hiddenNozzleShift.brightness;
                lvl2 = level < 0.25f ? 0f : (level - 0.25f) / 0.75f;
            }
            if (level == 0f) continue;
            float ang = pose(s, pos);
            float spread = s.spread;
            Color color = shifted(ec, s.api.getColor());
            float ramp = level / 0.4f;
            if (ramp > 1f) ramp = 1f;
            GL11.glPushMatrix();
            GL11.glTranslatef(pos.x, pos.y, 0f);
            GL11.glRotatef(ang, 0f, 0f, 1f);
            float wf, lf;
            if (accelVisual) {
                wf = Math.min(lvl2, 0.8f) / 0.8f;
                wf *= wf;
                if (wf < 0.45000005f) wf = 0.45000005f;
                lf = Math.max(0f, lvl2 - 0.8f) / 0.19999999f;
                lf *= lf;
            } else {
                wf = Math.max(0.09f, lvl2 - 0.8f) / 0.19999999f;
                lf = Math.max(0f, lvl2 - 0.8f) / 0.19999999f;
            }
            wf = omega ? wf * ((spread * 2f + MAX_SPREAD) / MAX_SPREAD) : wf * ((spread + MAX_SPREAD) / MAX_SPREAD);
            float length = s.api.getLength(), width = s.api.getWidth();
            float fullLen = length + length * 0.25f * boostB;
            float fullW = width;
            fullLen += length * extendLen;
            float len = fullLen * (0.2f + lf * 0.8f);
            float wBase = width * (0.1f + wf * 0.9f);
            fullW += width * extendWidth;
            float w = fullW * (0.1f + wf * 0.9f);
            if (!withSpread) {
                float k = spread / 90f;
                if (k > 1f) k = 1f;
                if (k < 0f) k = 0f;
                spread = 0f;
                len *= 1f - k * 0.5f;
                w *= 1f + k * 0.25f;
            }
            float fan = (1f - len / fullLen) * spread;
            float texLen = level * 1f;
            float n = 6f;
            if (omega) {
                n = 1f;
                fan = 0f;
            }
            float scroll = s.scroll;
            float head = Math.min(wBase / 2f, len / 4f);
            float headTex = head / len;
            glowTex.bindTexture();
            int passes = omega ? 2 : 1;
            for (int pass = 0; pass < passes; pass++) {
                for (float i = 0f; i < n; i += 1f) {
                    GL11.glPushMatrix();
                    float rot = (n - i - 1f) / n * turn;
                    if (omega) rot = turn;
                    GL11.glRotatef(rot, 0f, 0f, 1f);
                    float sgn = 1f;
                    if (i % 2f == 0f) sgn = -1f;
                    float k = (i + 1f) / 2f;
                    GL11.glRotatef((n / 2f - k - 1f) / (n / 2f) * sgn * 2f * fan, 0f, 0f, 1f);
                    GL11.glTranslatef((n - i - 1f) * head / (n * 2f), 0f, 0f);
                    GL11.glScalef(0.5f + 0.5f * (i + 1f) / n, 1f * (n - i) / n, 1f);
                    GL11.glBegin(GL11.GL_QUAD_STRIP);
                    color(color, (int) (i * 5f * (float) color.getAlpha() / 255f * alpha * ramp));
                    GL11.glTexCoord2f(scroll, 0f + TEX_INSET);
                    GL11.glVertex2f(0f, -w / 2f);
                    GL11.glTexCoord2f(scroll, 1f - TEX_INSET);
                    GL11.glVertex2f(0f, w / 2f);
                    color(color, (int) (100f * 1f * (float) color.getAlpha() / 255f * alpha * ramp));
                    GL11.glTexCoord2f(scroll + headTex, 0f + TEX_INSET);
                    GL11.glVertex2f(head, -w / 2f);
                    GL11.glTexCoord2f(scroll + headTex, 1f - TEX_INSET);
                    GL11.glVertex2f(head, w / 2f);
                    color(color, 0);
                    GL11.glTexCoord2f(scroll + texLen, 0f + TEX_INSET);
                    GL11.glVertex2f(len, -w / 2f);
                    GL11.glTexCoord2f(scroll + texLen, 1f - TEX_INSET);
                    GL11.glVertex2f(len, w / 2f);
                    GL11.glEnd();
                    GL11.glPopMatrix();
                    scroll += 1f / n;
                }
            }
            // 轮廓
            GL11.glRotatef(s.wobble, 0f, 0f, 1f);
            GL11.glScalef(0.9f, 1f, 1f);
            outlineTex.bindTexture();
            GL11.glPushMatrix();
            GL11.glRotatef(omega ? turn : 0f, 0f, 0f, 1f);
            color(color, (int) (level * 50f * (float) color.getAlpha() / 255f * alpha * ramp));
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            GL11.glTexCoord2f(0f + TEX_INSET, 0f + TEX_INSET);
            GL11.glVertex2f(0f, -w / 2f);
            GL11.glTexCoord2f(0f + TEX_INSET, 1f - TEX_INSET);
            GL11.glVertex2f(0f, w / 2f);
            GL11.glTexCoord2f(1f - TEX_INSET, 0f + TEX_INSET);
            GL11.glVertex2f(len, -w / 2f);
            GL11.glTexCoord2f(1f - TEX_INSET, 1f - TEX_INSET);
            GL11.glVertex2f(len, w / 2f);
            GL11.glEnd();
            GL11.glPopMatrix();
            // 辉光
            float fl = flash.brightness;
            if (fl > 0f) fl = (float) Math.sqrt(fl);
            fl *= 0.75f;
            float b = (w - wBase * extendWidth) * 2f;
            float gs = b + b * 0.5f * boostB + b * extendGlow;   // 未伸缩时与原版另一式恒等
            float ga = Math.max(boostB * 0.25f, spread / MAX_SPREAD * 0.5f);
            ga = Math.max(ga, fl);
            ga = Math.max(ga, 1f - 0.4f) * 0.75f * alpha;
            ga = Math.min(ramp, ga);
            if (ship.isFighter()) gs *= 0.66f;
            if (ga < 0.5f) gs *= 0.15f + 0.85f * (ga / 0.5f);
            if (ga > 0f) {
                Color gc = s.api.getGlowAlternateColor() != null ? shifted(ec, s.api.getGlowAlternateColor()) : color;
                float m = s.api.getGlowSizeMult();
                float extra = Math.min(gs, 15f) * 1f * boostB;
                extra *= 1f + fl;
                hitGlow.setAngle(0f);
                hitGlow.setAlphaMult(ga);
                hitGlow.setColor(gc);
                hitGlow.setSize(m * (gs * 2f + extra), m * (gs * 2f + extra));
                hitGlow.renderAtCenter(0f, 0f);
                hitGlow.setColor(Color.white);
                hitGlow.setSize(m * gs * 0.75f, m * gs * 0.75f);
                hitGlow.renderAtCenter(0f, 0f);
            }
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glPopMatrix();
        }
    }

    /** 原版：火焰色 = lerp(base, shifter.getCurrForBase(base), interface)。 */
    private Color shifted(ShipEngineControllerAPI ec, Color base) {
        Color cur = ec.getFlameColorShifter().getCurrForBase(base);
        if (cur == null || cur.equals(base)) return base;
        return lerp(base, cur, colorBlend);
    }

    private void renderParticles() {
        if (particles.isEmpty()) return;
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        // 原版先画加色组、再画烟雾组
        for (int pass = 0; pass < 2; pass++) {
            boolean glowPass = pass == 0;
            boolean bound = false;
            for (Particle p : particles) {
                if (p.glow != glowPass) continue;
                if (!bound) {
                    if (glowPass) {
                        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                        particleTex.bindTexture();
                    } else {
                        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                        smokeTex.bindTexture();
                    }
                    bound = true;
                }
                p.render();
            }
        }
    }

    // ================================================================== 尾迹：带状（原版 ContrailEngine）

    private static final class Point {
        final Vector2f pos;
        final Vector2f vel;
        float width, baseWidth, intensity, duration, age, life, dist, tex;
        final Vector2f normal = new Vector2f(0f, 1f);
        final Vector2f dir = new Vector2f();

        Point(Vector2f pos, Vector2f vel) {
            this.pos = pos;
            this.vel = vel;
        }
    }

    private final class QuadStrip {
        final Slot slot;
        final List<Point> points = new ArrayList<>();
        Vector2f head;
        boolean terminated;

        QuadStrip(Slot slot) {
            this.slot = slot;
        }

        void addPoint(Vector2f pos, Vector2f vel, float intensity) {
            head = new Vector2f(pos);
            Point n = new Point(new Vector2f(pos), vel);
            n.width = slot.contrail.width;
            n.baseWidth = slot.contrail.width;
            n.intensity = intensity;
            n.duration = slot.contrail.duration;
            if (points.isEmpty()) {
                n.normal.set(0f, 1f);
                n.intensity = 0f;
                n.dist = 0f;
                n.tex = 0f;
                points.add(n);
                return;
            }
            Point last = points.get(points.size() - 1);
            if (points.size() >= 2 && Vector2f.sub(last.pos, pos, null).length() < slot.contrail.minSeg) return;
            Vector2f d = Vector2f.sub(n.pos, last.pos, null);
            n.dist = d.length();
            if (n.dist > 0f) d.scale(1f / n.dist);
            last.dir.set(d);
            n.normal.set(d.y, -d.x);
            n.tex = last.tex + n.dist / 256f;
            points.add(n);
        }

        /** 原版 terminateContrail：在末端外推 20 像素加一个强度 0 的点。 */
        void terminateSegment() {
            if (points.size() < 2) return;
            Point tail = points.get(points.size() - 1);
            Point prev = points.get(points.size() - 2);
            Vector2f p = new Vector2f(tail.pos.x + prev.dir.x * 20f, tail.pos.y + prev.dir.y * 20f);
            addPoint(p, tail.vel, 0f);
        }

        void advance(float dt) {
            for (Point p : points) {
                p.age += dt;
                if (terminated) p.age += dt / 3f;
                if (p.age > p.duration) p.age = p.duration;
                p.life = p.duration > 0f ? p.age / p.duration : 1f;
                p.width = p.baseWidth * (p.life * slot.contrail.widthMult + 1f);   // WIDEN
                if (!terminated) {
                    p.vel.scale(1f - p.life);
                    p.pos.x += p.vel.x * dt;
                    p.pos.y += p.vel.y * dt;
                }
            }
            if (points.size() >= 2) {
                while (points.size() >= 2) {
                    Point a = points.get(0), b = points.get(1);
                    if (a.age >= a.duration && b.age >= b.duration) {
                        points.remove(0);
                        b.dist = 0f;
                        continue;
                    }
                    a.intensity = 0f;
                    break;
                }
            } else if (terminated) {
                points.clear();
            }
        }

        void render() {
            if (points.size() <= 1) return;
            Color c = slot.contrail.color;
            if (c == null) return;
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, slot.style.glowBlend ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_ALPHA);
            contrailTex.bindTexture();
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (Point p : points) {
                float f3 = Math.min(0.5f, 0.05f / p.duration);
                float f4 = p.life < f3 ? p.life * 10f : (1f - p.life) / (1f - f3);
                color(c, (int) (c.getAlpha() * p.intensity * f4 * 1f));
                GL11.glTexCoord2f(p.tex, 0.01f);
                GL11.glVertex2f(p.pos.x - p.normal.x * p.width / 2f, p.pos.y - p.normal.y * p.width / 2f);
                GL11.glTexCoord2f(p.tex, 0.99f);
                GL11.glVertex2f(p.pos.x + p.normal.x * p.width / 2f, p.pos.y + p.normal.y * p.width / 2f);
            }
            if (head != null) {
                Point last = points.get(points.size() - 1);
                color(c, 0);
                GL11.glTexCoord2f(last.tex, 0.01f);
                GL11.glVertex2f(head.x - last.normal.x * last.width / 4f, head.y - last.normal.y * last.width / 4f);
                GL11.glTexCoord2f(last.tex, 0.99f);
                GL11.glVertex2f(head.x + last.normal.x * last.width / 4f, head.y + last.normal.y * last.width / 4f);
            }
            GL11.glEnd();
        }
    }

    // ================================================================== 尾迹：粒子（原版 ContrailEmitter）

    private final class Emitter {
        final Slot slot;
        float avgPerFrame = 0.016666668f;
        int framesPerEmit = 1, framesSinceEmit = 0;
        boolean started;

        Emitter(Slot slot) {
            this.slot = slot;
        }

        void advance(float dt) {
            if (!started) {
                started = true;
                emit();
                framesSinceEmit = 0;
            }
            avgPerFrame = avgPerFrame * 0.9f + dt * 0.1f;
            framesPerEmit = (int) (0.1f / avgPerFrame);
            if (framesSinceEmit >= framesPerEmit) {
                emit();
                framesSinceEmit = 0;
            }
            framesSinceEmit += 1;
        }

        void emit() {
            ContrailParams cp = slot.contrail;
            if (cp.width <= 0f || cp.color == null) return;
            ShipEngineControllerAPI ec = ship.getEngineController();
            if (slot.hidden) {
                boolean shifted = ec.getExtendLengthFraction().getCurr() != 0f
                        || ec.getExtendWidthFraction().getCurr() != 0f
                        || ec.getExtendGlowFraction().getCurr() != 0f
                        || !ec.getFlameColorShifter().getCurrForBase(slot.api.getColor()).equals(slot.api.getColor());
                if (!(shifted && showHiddenNozzles)) return;
            }
            Vector2f pos = new Vector2f();
            float ang = pose(slot, pos);
            if (!engine.getViewport().isNearViewport(pos, 100f)) return;
            float level = slot.level;
            if (level <= 0.4f) return;
            float jitter = (float) Math.random() * 10f - 5f;
            float maxSpeed = ship.getMaxSpeed();
            float speed = maxSpeed * cp.speedMult + Math.abs(ship.getAngularVelocity() * cp.angVelMult);
            Vector2f vel = unit(ang + jitter);
            vel.scale(speed);
            float a = maxSpeed > 0f ? Math.min(1f, ship.getVelocity().length() / maxSpeed * level) : 0f;
            Color base = contrailShift.apply(cp.color, colorBlend);
            Color c = new Color(base.getRed(), base.getGreen(), base.getBlue(), (int) (base.getAlpha() * a));
            Particle p = new Particle(slot.style.glowBlend, c, cp.width, cp.width * cp.widthMult,
                    cp.duration, 0.35f / cp.duration, pos, vel);
            if (!p.glow) {
                p.angle = (float) Math.random() * 360f;
                p.rot = (float) Math.random() * 140f - 70f;
            }
            particles.add(p);
        }
    }

    private static final class Particle {
        final boolean glow;
        final Color color;
        final float size0, size1, maxAge, rampUp;
        final Vector2f pos, vel;
        float age, angle, rot;

        Particle(boolean glow, Color color, float size0, float size1, float maxAge, float rampUp,
                 Vector2f pos, Vector2f vel) {
            this.glow = glow;
            this.color = color;
            this.size0 = size0;
            this.size1 = size1;
            this.maxAge = maxAge;
            this.rampUp = rampUp;
            this.pos = new Vector2f(pos);
            this.vel = vel;
        }

        void advance(float dt) {
            age += dt;
            pos.x += vel.x * dt;
            pos.y += vel.y * dt;
            angle += rot * dt;
        }

        void render() {
            float newness = 1f - age / maxAge;
            float cutoff = 1f - rampUp;
            float b = newness > cutoff ? (1f - newness) / (1f - cutoff) : newness / cutoff;
            float size = size0 + (size1 - size0) * age / maxAge;
            float h = size / 2f;
            GL11.glColor4ub((byte) color.getRed(), (byte) color.getGreen(), (byte) color.getBlue(),
                    (byte) (int) (color.getAlpha() * b));
            if (glow) {
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glTexCoord2f(0f, 0f);
                GL11.glVertex2f(pos.x - h, pos.y - h);
                GL11.glTexCoord2f(0f, 1f);
                GL11.glVertex2f(pos.x - h, pos.y + h);
                GL11.glTexCoord2f(1f, 1f);
                GL11.glVertex2f(pos.x + h, pos.y + h);
                GL11.glTexCoord2f(1f, 0f);
                GL11.glVertex2f(pos.x + h, pos.y - h);
                GL11.glEnd();
            } else {
                GL11.glPushMatrix();
                GL11.glTranslatef(pos.x, pos.y, 0f);
                GL11.glRotatef(angle, 0f, 0f, 1f);
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glTexCoord2f(0f, 0f);
                GL11.glVertex2f(-h, -h);
                GL11.glTexCoord2f(0f, 1f);
                GL11.glVertex2f(-h, h);
                GL11.glTexCoord2f(1f, 1f);
                GL11.glVertex2f(h, h);
                GL11.glTexCoord2f(1f, 0f);
                GL11.glVertex2f(h, -h);
                GL11.glEnd();
                GL11.glPopMatrix();
            }
        }
    }

    // ================================================================== 原版小工具的复刻

    /** com.fs.graphics.util.Fader(0, in, out)，可选 bounceDown。 */
    private static final class Fader {
        final float in, out;
        final boolean bounceDown;
        float brightness;
        int state; // 0 IDLE, 1 IN, 2 OUT

        Fader(float in, float out, boolean bounceDown) {
            this.in = in;
            this.out = out;
            this.bounceDown = bounceDown;
        }

        void fadeIn() {
            state = 1;
        }

        void fadeOut() {
            state = 2;
        }

        void advance(float dt) {
            if (state == 1) {
                if (brightness == 1f) {
                    if (bounceDown) state = 2;
                    return;
                }
                brightness += dt / in;
                if (brightness > 1f) brightness = 1f;
            } else if (state == 2) {
                if (brightness == 0f) {
                    state = 0;
                    return;
                }
                brightness -= dt / out;
                if (brightness < 0f) brightness = 0f;
            }
        }
    }

    /** 尾迹颜色的 ColorShifter（原生的不公开），只服务于自绘的粒子尾迹。 */
    private static final class ColorShift {
        private static final class Entry {
            Color to;
            float maxBlend;
            final Fader fader = new Fader(1f, 1f, true);
        }

        final Map<Object, Entry> entries = new IdentityHashMap<>();

        void shift(Object key, Color to, float maxBlend) {
            Entry e = entries.computeIfAbsent(key, k -> new Entry());
            e.to = to;
            e.maxBlend = maxBlend;
            e.fader.fadeIn();
        }

        void advance(float dt) {
            for (Iterator<Entry> it = entries.values().iterator(); it.hasNext(); ) {
                Entry e = it.next();
                e.fader.advance(dt);
                if (e.fader.brightness <= 0f && e.fader.state != 1) it.remove();
            }
        }

        Color apply(Color base, float blend) {
            if (entries.isEmpty()) return base;
            float sumB = 0f;
            for (Entry e : entries.values()) sumB += e.fader.brightness;
            float r = base.getRed(), g = base.getGreen(), b = base.getBlue(), a = base.getAlpha();
            for (Entry e : entries.values()) {
                float bi = e.fader.brightness;
                float k = e.maxBlend * bi / (sumB - bi + 1f);
                r += (e.to.getRed() - base.getRed()) * k;
                g += (e.to.getGreen() - base.getGreen()) * k;
                b += (e.to.getBlue() - base.getBlue()) * k;
                a += (e.to.getAlpha() - base.getAlpha()) * k;
            }
            Color cur = new Color(clamp255(r), clamp255(g), clamp255(b), clamp255(a));
            return lerp(base, cur, blend);
        }
    }

    private static int clamp255(float v) {
        return (int) Math.max(0f, Math.min(255f, v));
    }

    private static Color lerp(Color a, Color b, float t) {
        return new Color(clamp255(a.getRed() + (b.getRed() - a.getRed()) * t),
                clamp255(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                clamp255(a.getBlue() + (b.getBlue() - a.getBlue()) * t),
                clamp255(a.getAlpha() + (b.getAlpha() - a.getAlpha()) * t));
    }

    /** 原版 B.o00000(Color,int)：alpha 直接截成 byte，不 clamp。 */
    private static void color(Color c, int alpha) {
        GL11.glColor4ub((byte) c.getRed(), (byte) c.getGreen(), (byte) c.getBlue(), (byte) alpha);
    }

    private static Vector2f unit(float degrees) {
        double r = Math.toRadians(degrees);
        return new Vector2f((float) Math.cos(r), (float) Math.sin(r));
    }

    private static Vector2f rotate(Vector2f v, float degrees) {
        double r = Math.toRadians(degrees);
        float c = (float) Math.cos(r), s = (float) Math.sin(r);
        return new Vector2f(v.x * c - v.y * s, v.x * s + v.y * c);
    }

    private static float shortest(float from, float to) {
        float d = (to - from) % 360f;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }
}
