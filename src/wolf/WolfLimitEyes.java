package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;

/** The eye passes bracket the actual head sprite, respecting each clip's pose and layer order. */
final class WolfLimitEyes extends BaseCombatLayeredRenderingPlugin {
    private static final String KEY = "moci.wolf.limitEyes";
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final EyeRibbon eyes = new EyeRibbon();
    private float age, started;
    private boolean releasing, drawnHead;
    private float socketX, socketY, socketAngle;
    private static final float RED_AT = .56f;

    private WolfLimitEyes(CombatEngineAPI engine, ShipAPI ship) {
        super(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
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
    private float redAge() { return releasing ? age-started-RED_AT : -1f; }
    private void arcs(float x,float y,float angle) {
        float red = redAge();
        if (red <= 0f) return;
        double heading = Math.toRadians(ship.getFacing());
        float forward = (float)(ship.getVelocity().x*Math.cos(heading) + ship.getVelocity().y*Math.sin(heading));
        eyes.draw(x,y,angle,age,red,forward);
        eyes.drawSurface(x,y,angle,red,true,true,null);
    }
    void lenses(float x,float y,float angle) {
        lenses(x,y,angle,null);
    }
    void lenses(float x,float y,float angle,float[] shutter) {
        socketX=x;socketY=y;socketAngle=angle;drawnHead=true;
        float red = redAge();
        if (red < 0f) {
            // Use the material's green flicker and fade only during the switch.
            float phase = releasing ? 1.4f + (age-started)*1.6f/RED_AT : 0f;
            eyes.drawSurface(x,y,angle,phase,false,false,shutter);
        } else {
            eyes.drawSurface(x,y,angle,red,true,false,shutter);
        }
    }
    // Unpiloted wolves display the baked neutral head. The pilot rig draws its own eye passes.
    @Override public void render(CombatEngineLayers layer,ViewportAPI view) {
        if (isExpired()
                || ship.isDoNotRender() || ship.isDoNotRenderSprite() || ship.isPhased()) return;
        var fog = engine.getFogOfWar(0);
        if (ship.getOwner()!=0 && fog!=null && !fog.isVisible(ship)) return;
        if(ship.getCustomData().containsKey(WolfControls.CONTROLLER)){
            // The rig submitted the current eye sockets while drawing the head. The
            // overhead pass keeps the full discharge visible across both pauldrons.
            if(drawnHead)arcs(socketX,socketY,socketAngle);
            drawnHead=false;
            return;
        }
        float angle=ship.getFacing()-90f;
        var offset=WolfGrip.rotate(-1f,-3f,angle);
        float x=ship.getLocation().x+offset.x, y=ship.getLocation().y+offset.y;
        lenses(x,y,angle); arcs(x,y,angle); drawnHead=false;
    }
    @Override public float getRenderRadius() { return 180f; }
    @Override public boolean isExpired() { return !ship.isAlive() || !engine.isEntityInPlay(ship); }
    @Override public void cleanup() {
        if(current(ship)==this)ship.removeCustomData(KEY);
        eyes.dispose();
    }
}
