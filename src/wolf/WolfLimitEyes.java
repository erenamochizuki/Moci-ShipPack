package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;

/** The active rig draws the discharge immediately before its own head sprite. */
final class WolfLimitEyes extends BaseCombatLayeredRenderingPlugin {
    private static final String KEY = "moci.wolf.limitEyes";
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final EyeRibbon eyes = new EyeRibbon();
    private float age, started;
    private boolean releasing;
    private static final float RED_AT = .56f;

    private WolfLimitEyes(CombatEngineAPI engine, ShipAPI ship) {
        super(CombatEngineLayers.BELOW_SHIPS_LAYER);
        this.engine = engine;
        this.ship = ship;
    }
    static WolfLimitEyes current(ShipAPI ship) { return (WolfLimitEyes) ship.getCustomData().get(KEY); }
    static void attach(ShipAPI ship) {
        if (current(ship) != null || !WolfArmaments.HULL.equals(ship.getHullSpec().getHullId())) return;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || !engine.isEntityInPlay(ship)) return;
        WolfLimitEyes fx = new WolfLimitEyes(engine,ship);
        ship.setCustomData(KEY,fx);
        engine.addLayeredRenderingPlugin(fx).getLocation().set(ship.getLocation());
    }
    @Override public void advance(float dt) {
        entity.getLocation().set(ship.getLocation());
        if (engine.isPaused()) return;
        age += dt;
        boolean enabled = ship.getSystem() != null && ship.getSystem().isOn();
        if (enabled != releasing) {
            releasing=enabled; started=age;
            (enabled ? WolfSound.LIMIT_ON : WolfSound.LIMIT_OFF).play(ship);
        }
    }
    static void drawUnderHead(ShipAPI ship, float x, float y, float angle) {
        WolfLimitEyes fx = current(ship);
        if (fx != null) fx.arcs(x, y, angle);
    }

    private void arcs(float x, float y, float angle) {
        float red = age - started - RED_AT;
        if (!releasing || red <= 0f || isExpired() || ship.isDoNotRender()
                || ship.isDoNotRenderSprite() || ship.isPhased()) return;
        var fog = engine.getFogOfWar(0);
        if (ship.getOwner() != 0 && fog != null && !fog.isVisible(ship)) return;
        double heading = Math.toRadians(ship.getFacing());
        float forward = (float)(ship.getVelocity().x * Math.cos(heading) + ship.getVelocity().y * Math.sin(heading));
        eyes.draw(x, y, angle, age, red, forward);
    }

    // An unpiloted hull has its head baked into its sprite.
    @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
        if (!releasing || ship.getCustomData().containsKey(WolfControls.CONTROLLER)) return;
        float angle = ship.getFacing() - 90f;
        var offset = WolfGrip.rotate(-1f, -3f, angle);
        arcs(ship.getLocation().x + offset.x, ship.getLocation().y + offset.y, angle);
    }
    @Override public float getRenderRadius() { return 180f; }
    @Override public boolean isExpired() { return !ship.isAlive() || !engine.isEntityInPlay(ship); }
    @Override public void cleanup() {
        if(current(ship)==this)ship.removeCustomData(KEY);
    }
}
