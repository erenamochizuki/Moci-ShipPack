package xi.arsenal;

import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.scripts.weapons.units.Moci_PsycommuTrail;
import org.lwjgl.util.vector.Vector2f;
import wolf.WolfExhaustRibbon;

final class XiMissileWake {
    final MissileAPI missile;
    private final Moci_PsycommuTrail trail=new Moci_PsycommuTrail();
    private final WolfExhaustRibbon exhaust=new WolfExhaustRibbon();
    private final Vector2f previous, nozzle=new Vector2f();
    private float throttle;

    XiMissileWake(MissileAPI missile) {
        this.missile=missile;
        previous=new Vector2f(missile.getLocation());
    }
    void advance(float dt) {
        Vector2f at=missile.getLocation();
        float fraction=Math.min(1,missile.getVelocity().length()/Math.max(1,missile.getMaxSpeed()));
        float response = fraction > throttle ? 1f / .035f : 1f / .055f;
        throttle+=(fraction-throttle)*(float)-Math.expm1(-dt*response);
        float facing=missile.getFacing();
        double a=Math.toRadians(facing);
        nozzle.set(at.x-9.45f*(float)Math.cos(a),at.y-9.45f*(float)Math.sin(a));
        exhaust.sampleWorld(nozzle,facing+180,dt,.32f+.68f*throttle,.14f*throttle);
        trail.sample(dt,previous.x,previous.y,at,facing,false);
        previous.set(at);
    }
    void ghosts(SpriteAPI sprite) { trail.draw(sprite,missile.getLocation(),false); }
    void flame(ShipAPI source,SpriteAPI texture) {
        exhaust.drawShortWorld(source,texture,nozzle,missile.getFacing()+180,.46f+.12f*throttle,4+80*throttle);
    }
}
