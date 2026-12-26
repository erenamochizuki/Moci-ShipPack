package data.scripts.combat;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** API-only regression. No game installation, GPU or live GL context required. */
public final class ProjectileVisualsRegression {
    private static <T> T mock(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    private final Map<String, Object> data = new HashMap<>();
    private final List<CombatLayeredRenderingPlugin> plugins = new ArrayList<>();
    private final Vector2f at = new Vector2f(12, 7);
    private boolean paused, fading, hit, removed;
    private final ShipAPI owner = mock(ShipAPI.class, (self, method, args) -> null);
    private final DamagingProjectileAPI shot = mock(DamagingProjectileAPI.class, (self, method, args) ->
            switch (method.getName()) {
                case "isExpired" -> false;
                case "isFading" -> fading;
                case "didDamage" -> hit;
                case "getSource" -> owner;
                case "getLocation" -> at;
                default -> throw new AssertionError(method.getName());
            });
    private final CombatEngineAPI engine = mock(CombatEngineAPI.class, (self, method, args) ->
            switch (method.getName()) {
                case "isCombatOver" -> false;
                case "isPaused" -> paused;
                case "getCustomData" -> data;
                case "getMapWidth", "getMapHeight" -> 8000f;
                case "isEntityInPlay" -> args[0] == shot && !removed;
                case "addLayeredRenderingPlugin" -> { plugins.add((CombatLayeredRenderingPlugin) args[0]); yield null; }
                default -> throw new AssertionError("Unexpected engine operation " + method);
            });
    private final ViewportAPI view = mock(ViewportAPI.class, (self, method, args) -> {
        if (method.getName().equals("isNearViewport")) return ((Vector2f) args[0]).x < 500f;
        throw new AssertionError(method.getName());
    });

    private static class Mark extends Moci_ProjectileVisuals.Effect {
        int ticks, draws, clean;
        boolean dead;
        @Override public void advance(float dt) { ticks++; }
        @Override public boolean isExpired() { return dead; }
        @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) { draws++; }
        @Override public void cleanup() { clean++; }
    }

    private void frame() {
        Moci_CombatBus.advanceAll(.016f, List.of());
        for (var plugin : plugins) {
            plugin.advance(.016f);
            for (var layer : plugin.getActiveLayers()) plugin.render(layer, view);
        }
    }

    private void run() {
        Moci_CombatBus.begin(engine);
        Mark body = new Mark(), wake = new Mark(), expired = new Mark(), survivor = new Mark();
        int[] samples = {0};
        Moci_ProjectileVisuals.attach(engine, shot, body);
        Moci_ProjectileVisuals.attach(engine, shot, body);
        Moci_ProjectileVisuals.world(engine, expired);
        expired.dead = true;
        Moci_ProjectileVisuals.attach(engine, shot, new Moci_ProjectileVisuals.Emitter() {
            @Override public void advance(float dt) {
                if (++samples[0] == 1) Moci_ProjectileVisuals.world(engine, wake);
            }
        });
        Moci_ProjectileVisuals.observeRay(engine, shot);
        Moci_ProjectileVisuals.observeRay(engine, shot);
        check(Moci_ProjectileVisuals.rays(engine, owner).size() == 1, "duplicate optical ray");
        frame();
        check(plugins.size() == 1 && Moci_CombatBus.registeredCount() == 1, "one layer and clock");
        check(body.ticks == 1 && body.draws == 1 && expired.clean == 1 && expired.draws == 0, "draw and tick once");
        check(wake.draws == 1 && wake.ticks == 0, "append while advancing");
        paused = true;
        frame();
        check(body.ticks == 1 && body.draws == 2 && samples[0] == 1, "pause draws without ticking");
        paused = false;
        at.x = 501f;
        frame();
        check(body.draws == 2 && body.ticks == 2 && wake.draws == 3, "independent culling");
        at.x = 20f;
        fading = true;
        frame();
        check(samples[0] == 2 && body.draws == 3 && body.clean == 0, "fade stops emitter only");
        hit = true;
        frame();
        check(body.clean == 1 && body.draws == 3 && wake.draws == 5 && wake.clean == 0, "residue survives impact");
        check(Moci_ProjectileVisuals.rays(engine, owner).isEmpty(), "empty ray batch removed");
        wake.dead = true;
        frame();
        check(wake.clean == 1 && wake.draws == 5, "world lifetime");
        hit = fading = false;
        Mark missed = new Mark();
        Moci_ProjectileVisuals.attach(engine, shot, missed);
        removed = true;
        frame();
        check(missed.clean == 1 && missed.draws == 0, "removed projectile");
        Moci_ProjectileVisuals.world(engine, new Mark() {
            @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
                throw new IllegalArgumentException("intentional regression failure");
            }
        });
        Moci_ProjectileVisuals.world(engine, survivor);
        frame();
        frame();
        check(survivor.draws == 2 && survivor.ticks == 2, "fault isolation");
        ProjectileVisualsRegression next = new ProjectileVisualsRegression();
        Moci_CombatBus.begin(next.engine);
        check(plugins.get(0).isExpired() && data.isEmpty() && survivor.clean == 1, "switch cleanup");
        Mark nextBody = new Mark();
        Moci_ProjectileVisuals.attach(next.engine, next.shot, nextBody);
        plugins.get(0).cleanup();
        Moci_CombatBus.closeAll(engine);
        next.frame();
        check(nextBody.draws == 1 && nextBody.ticks == 1, "late close");
        Moci_CombatBus.closeAll(next.engine);
        next.plugins.get(0).cleanup();
        check(nextBody.clean == 1 && Moci_CombatBus.registeredCount() == 0, "idempotent teardown");
        System.out.println("ProjectileVisuals: one renderer, clock, pause, layers, culling, impact, expiry, isolation and engine swap passed");
    }

    public static void main(String[] args) { new ProjectileVisualsRegression().run(); }
}
