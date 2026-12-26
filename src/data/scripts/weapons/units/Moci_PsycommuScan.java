package data.scripts.weapons.units;

import data.scripts.combat.Moci_ProjectileVisuals;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;
import java.util.IdentityHashMap;
import java.util.Map;

/** Common moving scan front, wave geometry and lock reticles for Psycommu weapons. */
public abstract class Moci_PsycommuScan extends BaseEveryFrameCombatPlugin {
    protected static final float RANGE = 1600, WAVE_SPEED = 1600, HALF_ARC = 20, HOLD = .34f;
    protected final CombatEngineAPI engine;
    protected final ShipAPI ship;
    public static final class ShortWave {
        public final Vector2f origin;
        public final float direction, phase;
        public float radius;
        ShortWave(Vector2f origin,Vector2f aim,float phase) {
            this.origin=new Vector2f(origin);
            direction=Moci_NZ666Funnel.bearing(origin,aim);
            this.phase=phase;
        }
    }
    protected final java.util.List<ShortWave> shortWaves=new java.util.ArrayList<>();
    private float shortPhase;
    protected final void beginShortWave(Vector2f aim) {
        shortPhase=(shortPhase+2.4f)%6.2831855f;
        shortWaves.add(new ShortWave(ship.getLocation(),aim,shortPhase));
    }
    protected final void releaseShortWave(ShortWave wave) { visuals.releaseShortWave(wave); }
    protected final Map<CombatEntityAPI,Float> locks = new IdentityHashMap<>();
    protected final Vector2f origin = new Vector2f();
    protected float radius, direction;
    protected boolean scanning, radial;
    final Moci_NZ666FunnelVisuals visuals;

    protected Moci_PsycommuScan(CombatEngineAPI engine, ShipAPI ship) {
        this.engine = engine;
        this.ship = ship;
        visuals = new Moci_NZ666FunnelVisuals(this);
    }
    protected void drawPayloadTrails(CombatEngineLayers layer,com.fs.starfarer.api.graphics.SpriteAPI texture) { }
    protected final void installVisuals() { Moci_ProjectileVisuals.world(engine, visuals); }
    protected final void beginWave(boolean all, Vector2f aim) {
        origin.set(ship.getLocation());
        direction = all ? 0 : Moci_NZ666Funnel.bearing(origin, aim);
        radial = all; scanning = true; radius = 0;
        visuals.beginScan();
    }
    protected final void endWave() { scanning = false; visuals.releaseScan(); }
    protected boolean expired() { return !ship.isAlive() || !engine.isEntityInPlay(ship); }
    protected float lockLifetime() { return 1.4f; }

    // Distance along the wave to its first contact with this collision circle.
    protected float contactDistance(CombatEntityAPI entity, float inner, float outer) {
        return contactDistance(entity,inner,outer,origin,direction,radial);
    }
    protected static float contactDistance(CombatEntityAPI entity, float inner, float outer,
            Vector2f origin,float direction,boolean radial) {
        Vector2f p = entity.getLocation();
        double dist = Math.hypot(p.x-origin.x, p.y-origin.y);
        double hull = entity.getCollisionRadius(), along = dist, chord = hull;
        if (dist-hull > outer || dist+hull < inner) return Float.POSITIVE_INFINITY;
        if (!radial) {
            double delta = Math.abs(Math.IEEEremainder(Moci_NZ666Funnel.bearing(origin,p)-direction,360));
            double outside = Math.toRadians(Math.max(0,delta-HALF_ARC));
            double cross = dist*Math.sin(outside);
            if (cross > hull) return Float.POSITIVE_INFINITY;
            along = dist*Math.cos(outside);
            chord = Math.sqrt(Math.max(0,hull*hull-cross*cross));
        }
        return along-chord <= outer && along+chord >= inner ? (float)(along-chord) : Float.POSITIVE_INFINITY;
    }

}
