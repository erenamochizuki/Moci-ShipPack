package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;
import wolf.WolfExhaustRibbon;
import java.util.ArrayList;
import java.util.List;
import static org.lwjgl.opengl.GL11.*;

/** Visual exhaust only. Sample the animated legs and wings at their current poses. */
public final class Moci_PlatinumThrusters extends BaseCombatLayeredRenderingPlugin implements EveryFrameWeaponEffectPlugin {
    // Top-left pixel coordinates. Angle is measured from the part's nose toward the left side.
    private static final int[][] LEGS = {
        {6,42,24}, {6,51,31}, {5,66,45}, {5,74,64},
        {5,93,90}, {6,103,114}, {5,121,132}, {4,133,146}
    };
    // Upper x,y, lower x,y, rearward cant. On the folded wing the mouths nearly overlap.
    private static final int[][] WINGS = {
        {15,121,15,122,153}, {16,122,15,123,154},
        {14,113,14,118,155}, {13,105,13,111,156}
    };
    private ShipAPI ship;
    private SpriteAPI texture;
    private final List<Port> ports = new ArrayList<>(6);

    public Moci_PlatinumThrusters() { super(CombatEngineLayers.UNDER_SHIPS_LAYER); }

    void attach(ShipAPI owner, CombatEngineAPI engine) {
        ship = owner;
        for (WeaponAPI w : ship.getAllWeapons()) {
            if (w.getSlot() == null || w.getAnimation() == null) continue;
            String id = w.getSlot().getId();
            if (id.equals("WING_L") || id.equals("WING_R")) {
                ports.add(new Port(w, id.equals("WING_L"), 0));
                ports.add(new Port(w, id.equals("WING_L"), 1));
            } else if (id.equals("LEGS")) {
                ports.add(new Port(w, true, -1));
                ports.add(new Port(w, false, -1));
            }
        }
        texture = Global.getSettings().getSprite("graphics/fx/engineflame32.png");
        engine.addLayeredRenderingPlugin(this);
        Moci_PlatinumSilhouette silhouette=new Moci_PlatinumSilhouette(owner);
        if ("Moci_MSN_06S_platinum_study".equals(owner.getHullSpec().getHullId()))
            engine.addLayeredRenderingPlugin(new Moci_PlatinumGoldLight(owner, silhouette));
        engine.addLayeredRenderingPlugin(new Moci_PlatinumReentry(owner,silhouette));
        engine.addLayeredRenderingPlugin(new Moci_PlatinumTransitFilm(owner,silhouette));
        if(Moci_PlatinumJump.singularityVariant(owner))
            engine.addLayeredRenderingPlugin(new Moci_PlatinumBurstRenderer(owner,ports,silhouette));
    }

    @Override public void advance(float dt, CombatEngineAPI engine, WeaponAPI mount) {
        if (ship == null && engine != null && mount != null && mount.getShip() != null && mount.getShip().isAlive())
            attach(mount.getShip(), engine);
    }

    @Override public void advance(float dt) {
        if (dt <= 0 || isExpired() || Global.getCombatEngine().isPaused()) return;
        entity.getLocation().set(ship.getLocation());
        ShipEngineControllerAPI drive = ship.getEngineController();
        boolean powered = !drive.isFlamedOut() && !drive.isFlamingOut() && !drive.isDisabled() && !ship.isPhased();
        boolean dash = Moci_PlatinumJump.drivesForward(ship);
        float along = (dash || drive.isAccelerating()) ? 1 : drive.isAcceleratingBackwards() ? -1 : 0;
        float across = (drive.isStrafingLeft() ? 1 : 0) - (drive.isStrafingRight() ? 1 : 0);
        float turn = (drive.isTurningLeft() ? 1 : 0) - (drive.isTurningRight() ? 1 : 0);
        if (dash) { across = 0; turn = 0; }
        double facing = Math.toRadians(ship.getFacing());
        float c = (float)Math.cos(facing), s = (float)Math.sin(facing);
        float fx = c*along - s*across, fy = s*along + c*across;
        if (drive.isDecelerating() && along == 0 && across == 0) {
            Vector2f v = ship.getVelocity();
            float speed = v.length();
            if (speed > 1) {
                fx = -v.x/speed;
                fy = -v.y/speed;
            }
        }
        for (Port port : ports) port.sample(ship, dt, powered, fx, fy, turn);
    }

    static final class Port {
        final WeaponAPI part;
        final boolean left;
        final int wingMouth;
        final WolfExhaustRibbon ribbon = new WolfExhaustRibbon();
        final Vector2f lip = new Vector2f();
        float angle, power;

        Port(WeaponAPI part, boolean left, int wingMouth) {
            this.part = part;
            this.left = left;
            this.wingMouth = wingMouth;
        }

        void locate(ShipAPI ship) {
            boolean leg = wingMouth < 0;
            int[] row = (leg ? LEGS : WINGS)[part.getAnimation().getFrame()];
            int index = leg ? 0 : 2*wingMouth;
            int width = leg ? 108 : 82, height = leg ? 166 : 164;
            float dx = row[index] + .5f - width*.5f;
            if (!left) dx = -dx;
            float dy = height*.5f - row[index+1] - .5f;
            double basis = Math.toRadians(part.getCurrAngle()-90);
            float c = (float)Math.cos(basis), s = (float)Math.sin(basis);
            Vector2f origin = part.getLocation();
            lip.set(origin.x+c*dx-s*dy, origin.y+s*dx+c*dy);
            angle = part.getCurrAngle() + (left ? 1 : -1)*row[row.length-1];
            if (!leg) {
                Vector2f offset = part.getRenderOffsetForDecorativeBeamWeaponsOnly();
                if (offset != null) {
                    double hull = Math.toRadians(ship.getFacing());
                    float ch = (float)Math.cos(hull), sh = (float)Math.sin(hull);
                    lip.translate(ch*offset.x-sh*offset.y, sh*offset.x+ch*offset.y);
                }
            }
        }

        void sample(ShipAPI ship, float dt, boolean powered, float fx, float fy, float turn) {
            locate(ship);
            double radians = Math.toRadians(angle);
            float jetX = (float)Math.cos(radians), jetY = (float)Math.sin(radians);
            float rx = lip.x-ship.getLocation().x, ry = lip.y-ship.getLocation().y;
            float torque = (ry*jetX-rx*jetY)/Math.max(1f,(float)Math.hypot(rx,ry));
            float level = Math.min(1, Math.max(0, -fx*jetX-fy*jetY + turn*torque));
            float previousPower = power;
            power = powered && !part.isDisabled() && level>.035f ? level : 0;
            if (power == 0) return;
            if (previousPower == 0) ribbon.restart();
            ribbon.sampleAtNozzle(lip, lip, angle, dt, power, 1.05f*power);
        }
    }

    // The shared ribbon fades in downstream. Light the short neck at the aperture itself.
    private static void drawWingNeck(Port port, float alpha) {
        double heading = Math.toRadians(port.angle);
        float dx = (float)Math.cos(heading), dy = (float)Math.sin(heading);
        float length = 3f + 6f*port.power;
        float x = port.lip.x, y = port.lip.y;
        glDisable(GL_TEXTURE_2D);
        glBegin(GL_QUAD_STRIP);
        for (int i=0; i<=3; i++) {
            float t = i/3f;
            float radius = .62f + .85f*t;
            glColor4f(.55f,.87f,1, alpha*port.power*(1-t));
            glVertex2f(x-dy*radius, y+dx*radius);
            glVertex2f(x+dy*radius, y-dx*radius);
            x += dx*length/3;
            y += dy*length/3;
        }
        glEnd();
        glEnable(GL_TEXTURE_2D);
    }

    @Override public boolean isExpired() {
        return ship == null || !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);
    }
    @Override public float getRenderRadius() { return ship.getCollisionRadius()+250; }

    @Override public java.util.EnumSet<CombatEngineLayers> getActiveLayers() {
        return java.util.EnumSet.of(CombatEngineLayers.UNDER_SHIPS_LAYER, CombatEngineLayers.ABOVE_SHIPS_LAYER);
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired() || ship.isPhased()
                || !Global.getCombatEngine().isAwareOf(0,ship)) return;
        Moci_PlatinumJump.Transit transit=Moci_PlatinumJump.state(ship);
        float visibility=transit==null?1:Math.max(0,1-transit.wipe/.88f);
        if(transit!=null && transit.singularity && transit.driving)
            visibility*=transit.emerged?Moci_PlatinumJump.ease(transit.stern-transit.exitPlane(ship),0,48):
                    1-Moci_PlatinumJump.ease(transit.foldAge,.045f,.23f);
        if(visibility<=0)return;
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_TEXTURE_BIT|GL_LIGHTING_BIT);
        try {
            glEnable(GL_TEXTURE_2D);
            glEnable(GL_BLEND);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_CULL_FACE);
            glBlendFunc(GL_SRC_ALPHA,GL_ONE);
            texture.bindTexture();
            for (Port port : ports) {
                if (port.power == 0 || (port.wingMouth >= 0) != (layer == CombatEngineLayers.ABOVE_SHIPS_LAYER)) continue;
                if (port.wingMouth >= 0) {
                    port.locate(ship);
                    drawWingNeck(port,ship.getCombinedAlphaMult()*visibility);
                }
                float width = (port.wingMouth < 0 ? 1.10f : 1.05f)*visibility;
                port.ribbon.drawShortWorld(ship,texture,port.lip,port.angle,width,(24+100*port.power)*visibility);
            }
        } finally { glPopAttrib(); }
    }
}
