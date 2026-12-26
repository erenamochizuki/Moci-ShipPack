package data.scripts.combat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 每场战斗一个弹体与尾迹管理器。唯一时钟是 CombatBus 的 ORDER_VISUAL，
 * 引擎的分层回调只画图。所有入口限战斗线程。注册不会改变弹丸的任何属性。
 */
public final class Moci_ProjectileVisuals extends BaseCombatLayeredRenderingPlugin implements Moci_CombatSink {
    private static final String KEY = "Moci_ProjectileVisuals";
    private static final Logger LOG = Global.getLogger(Moci_ProjectileVisuals.class);
    private static final EnumSet<CombatEngineLayers> LAYERS = EnumSet.of(
            CombatEngineLayers.BELOW_SHIPS_LAYER, CombatEngineLayers.CONTRAILS_LAYER,
            CombatEngineLayers.BELOW_INDICATORS_LAYER, CombatEngineLayers.ABOVE_SHIPS_LAYER,
            CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER, CombatEngineLayers.ABOVE_PARTICLES,
            CombatEngineLayers.JUST_BELOW_WIDGETS);

    /** 纯数据/绘制对象，不单独注册给引擎。跨多处绘制时由实现逐项做视口裁剪。 */
    public abstract static class Effect {
        protected CombatEngineLayers layer = CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER;
        public EnumSet<CombatEngineLayers> getActiveLayers() { return EnumSet.of(layer); }
        public Vector2f center() { return null; }
        public float getRenderRadius() { return 0f; }
        public void advance(float amount) {}
        public boolean isExpired() { return false; }
        public void render(CombatEngineLayers layer, ViewportAPI viewport) {}
        public void cleanup() {}
    }

    /** 只在活弹飞行时投放世界坐标段。MagicLib / 引擎接手已投放段的寿命。 */
    public abstract static class Emitter extends Effect {
        /** 默认不在射程外补点。旧效果可按弹体亮度继续投放，已发出的段不受影响。 */
        protected boolean stopOnFade() { return true; }
        @Override public final EnumSet<CombatEngineLayers> getActiveLayers() {
            return EnumSet.noneOf(CombatEngineLayers.class);
        }
    }

    private static final class Entry {
        final DamagingProjectileAPI shot;
        final Effect effect;
        final EnumSet<CombatEngineLayers> layers;
        boolean retired;

        Entry(DamagingProjectileAPI shot, Effect effect) {
            this.shot = shot;
            this.effect = effect;
            this.layers = effect.getActiveLayers().clone();
            if (!LAYERS.containsAll(layers)) throw new IllegalArgumentException("Unsupported projectile layers " + layers);
        }

        boolean ended(CombatEngineAPI engine) {
            return retired || (shot != null && (shot.isExpired() || shot.didDamage() || !engine.isEntityInPlay(shot)
                    || (effect instanceof Emitter emitter && emitter.stopOnFade() && shot.isFading()))) || effect.isExpired();
        }
    }

    private final CombatEngineAPI engine;
    private final ArrayList<Entry> entries = new ArrayList<>();
    // 纯发射器和短光束索引永远不进绘制队列，避免按图层反复检查每枚机枪弹。
    private final ArrayList<Entry> drawables = new ArrayList<>();
    private final Map<Effect, Entry> active = new IdentityHashMap<>();
    private final Map<ShipAPI, Rays> rays = new IdentityHashMap<>();
    private final float radius;
    private boolean closed;

    private Moci_ProjectileVisuals(CombatEngineAPI engine) {
        this.engine = engine;
        radius = Math.max(engine.getMapWidth(), engine.getMapHeight()) + 4000f;
    }

    private static Moci_ProjectileVisuals ensure(CombatEngineAPI engine) {
        if (!Moci_CombatBus.owns(engine) || engine.isCombatOver()) return null;
        Object value = engine.getCustomData().get(KEY);
        if (value instanceof Moci_ProjectileVisuals current) return current.closed ? null : current;
        Moci_ProjectileVisuals created = new Moci_ProjectileVisuals(engine);
        engine.addLayeredRenderingPlugin(created);
        engine.getCustomData().put(KEY, created);
        Moci_CombatBus.register(created);
        return created;
    }

    /** 随弹效果在命中/离场时结束。Emitter 默认开始淡出时即停止采样。 */
    public static void attach(CombatEngineAPI engine, DamagingProjectileAPI shot, Effect effect) {
        if (shot == null) throw new IllegalArgumentException("Projectile required");
        register(engine, shot, effect);
    }

    /** 独立余迹、枪口环或整批绘制器。由自身的 isExpired 决定寿命，不依赖弹体存活。 */
    public static void world(CombatEngineAPI engine, Effect effect) {
        register(engine, null, effect);
    }

    private static void register(CombatEngineAPI engine, DamagingProjectileAPI shot, Effect effect) {
        Moci_ProjectileVisuals manager = ensure(engine);
        if (manager == null) {
            effect.cleanup();
            return;
        }
        if (manager.active.containsKey(effect)) return;
        Entry entry = new Entry(shot, effect);
        manager.active.put(effect, entry);
        manager.entries.add(entry);
        if (!entry.layers.isEmpty()) manager.drawables.add(entry);
    }

    /** 武器批绘只查看本舰已登记的短光束。索引按弹丸身份去重，最后一发退场后释放。 */
    private static final class Rays {
        final List<DamagingProjectileAPI> shots = new ArrayList<>();
        final List<DamagingProjectileAPI> view = Collections.unmodifiableList(shots);
    }

    public static void observeRay(CombatEngineAPI engine, DamagingProjectileAPI shot) {
        if (shot == null || shot.getSource() == null) return;
        Moci_ProjectileVisuals manager = ensure(engine);
        if (manager == null) return;
        ShipAPI ship = shot.getSource();
        Rays batch = manager.rays.computeIfAbsent(ship, k -> new Rays());
        for (int i = 0; i < batch.shots.size(); i++) if (batch.shots.get(i) == shot) return;
        batch.shots.add(shot);
        attach(engine, shot, new Effect() {
            @Override public EnumSet<CombatEngineLayers> getActiveLayers() {
                return EnumSet.noneOf(CombatEngineLayers.class);
            }
            @Override public void cleanup() {
                for (int i = batch.shots.size() - 1; i >= 0; i--) {
                    if (batch.shots.get(i) == shot) { batch.shots.remove(i); break; }
                }
                if (batch.shots.isEmpty()) manager.rays.remove(ship);
            }
        });
    }

    /** 仅供当前绘制回调读取，不跨帧保存。 */
    public static List<DamagingProjectileAPI> rays(CombatEngineAPI engine, ShipAPI source) {
        if (engine == null || !(engine.getCustomData().get(KEY) instanceof Moci_ProjectileVisuals manager)) return List.of();
        Rays batch = manager.rays.get(source);
        return batch == null ? List.of() : batch.view;
    }

    @Override public int order() { return ORDER_VISUAL; }
    @Override public boolean owns(CombatEngineAPI current) { return current == engine; }
    @Override public boolean isExpired() { return closed || !Moci_CombatBus.owns(engine); }
    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return LAYERS.clone(); }
    @Override public float getRenderRadius() { return radius; }

    // 继承的 advance(float) 保持空实现，否则同一帧会被引擎和总线推进两次。
    @Override public void advance(float amount, List<InputEventAPI> events) {
        if (isExpired() || !(amount > 0f) || engine.isPaused()) return;
        // 固定本轮上界，推进时追加的余迹当帧可以画，下一帧才计时。原位压紧保持混合顺序。
        int count = entries.size(), kept = 0;
        for (int i = 0; i < count; i++) {
            Entry e = entries.get(i);
            try {
                if (e.ended(engine)) {
                    retire(e);
                    continue;
                }
                e.effect.advance(amount);
                if (!e.effect.isExpired()) {
                    if (kept != i) entries.set(kept, e);
                    kept++;
                    continue;
                }
            } catch (RuntimeException | LinkageError ex) {
                report(e, "advance", ex);
            }
            retire(e);
        }
        if (kept < count) {
            for (int i = count; i < entries.size(); i++) entries.set(kept++, entries.get(i));
            while (entries.size() > kept) entries.remove(entries.size() - 1);
            drawables.removeIf(entry -> entry.retired);
        }
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired() || viewport == null) return;
        for (int i = 0, n = drawables.size(); i < n; i++) {
            Entry e = drawables.get(i);
            if (!e.layers.contains(layer) || e.retired) continue;
            try {
                if (e.ended(engine)) continue;
                Vector2f at = e.effect.center();
                if (at == null && e.shot != null) at = e.shot.getLocation();
                if (at != null && !viewport.isNearViewport(at, e.effect.getRenderRadius())) continue;
                e.effect.render(layer, viewport);
            } catch (RuntimeException | LinkageError ex) {
                report(e, "render", ex);
                retire(e);
            }
        }
    }

    private static void report(Entry e, String phase, Throwable error) {
        LOG.warn("[MOCI-PROJECTILE] " + phase + " failed, retired " + e.effect.getClass().getName(), error);
    }

    private void retire(Entry e) {
        if (e.retired) return;
        e.retired = true;
        active.remove(e.effect);
        try { e.effect.cleanup(); }
        catch (RuntimeException | LinkageError ex) { report(e, "cleanup", ex); }
    }

    @Override public void cleanup() { close(); }
    @Override public void close() {
        if (closed) return;
        closed = true;
        Moci_CombatBus.unregister(this);
        for (int i = 0; i < entries.size(); i++) retire(entries.get(i));
        entries.clear();
        drawables.clear();
        active.clear();
        rays.clear();
        engine.getCustomData().remove(KEY, this);
    }
}
