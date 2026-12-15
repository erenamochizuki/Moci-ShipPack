package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** Wrap the vanilla flame texture along each nozzle's recent exhaust in world space. */
final class WolfExhaust extends BaseCombatLayeredRenderingPlugin {
    private final ShipAPI ship;
    private final Ribbon[] flames;
    private final SpriteAPI texture,aperture;

    WolfExhaust(ShipAPI ship,WolfNozzle left,WolfNozzle right) {
        super(CombatEngineLayers.BELOW_SHIPS_LAYER);
        this.ship=ship;
        flames=new Ribbon[]{new Ribbon(left),new Ribbon(right)};
        try{Global.getSettings().loadTexture("graphics/fx/particlealpha64linear.png");}
        catch(java.io.IOException e){throw new IllegalStateException("Missing native aperture falloff",e);}
        aperture=Global.getSettings().getSprite("graphics/fx/particlealpha64linear.png");
        texture=Global.getSettings().getSprite("graphics/fx/engineflame32.png");
    }

    private boolean poseDrawsRoots;

    @Override public java.util.EnumSet<CombatEngineLayers> getActiveLayers() {
        return java.util.EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER,CombatEngineLayers.ABOVE_SHIPS_LAYER);
    }

    void setPoseDrawsRoots(boolean active) {
        poseDrawsRoots = active;
    }

    void renderOverStowedWeapon() {
        if(poseDrawsRoots)renderFlames(true);
    }

    void sample(int side,float dt,float thrust,float motion,float boost) {
        flames[side].thrust=thrust;
        flames[side].sample(ship,dt,thrust*motion,boost*thrust);
    }
    @Override public float getRenderRadius(){return ship.getCollisionRadius()+360f;}
    @Override public boolean isExpired(){return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);}
    @Override public void render(CombatEngineLayers layer,ViewportAPI view) {
        boolean above=layer==CombatEngineLayers.ABOVE_SHIPS_LAYER;
        if(!above || !poseDrawsRoots)renderFlames(above);
    }

    private void renderFlames(boolean nozzlePass) {
        var engine=Global.getCombatEngine();
        if(ship.isPhased() || !ship.isAlive() || !engine.isAwareOf(0,ship) || ship.getCombinedAlphaMult()<=.01f)return;
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT);
        try {
            glEnable(GL_TEXTURE_2D);glEnable(GL_BLEND);glDisable(GL_ALPHA_TEST);glDisable(GL_CULL_FACE);
            glBlendFunc(GL_SRC_ALPHA,GL_ONE);
            texture.bindTexture();
            for(Ribbon flame:flames)flame.draw(ship,texture,poseDrawsRoots,nozzlePass);
            if(nozzlePass){
                aperture.bindTexture();
                for(Ribbon flame:flames){
                    if(flame.thrust<=0)continue;
                    Vector2f p=flame.slot.computePosition(ship.getLocation(),ship.getFacing());
                    float radius=2.6f+.55f*flame.thrust;
                    glColor4f(.36f,.73f,1f,(.52f+.35f*flame.thrust)*ship.getCombinedAlphaMult());
                    glBegin(GL_QUADS);
                    glTexCoord2f(0,0);glVertex2f(p.x-radius,p.y-radius);
                    glTexCoord2f(aperture.getTexWidth(),0);glVertex2f(p.x+radius,p.y-radius);
                    glTexCoord2f(aperture.getTexWidth(),aperture.getTexHeight());glVertex2f(p.x+radius,p.y+radius);
                    glTexCoord2f(0,aperture.getTexHeight());glVertex2f(p.x-radius,p.y+radius);
                    glEnd();
                }
            }
        } finally { glPopAttrib(); }
    }

    // The engine can render either layer first. Reuse the curve until the flow or pose changes.
    private static final class Ribbon extends WolfExhaustRibbon {
        private final WolfNozzle slot;
        private int points = -1;
        private float x, y, facing, mouthX, mouthY, angle;
        private boolean pose;

        Ribbon(WolfNozzle slot) { this.slot = slot; }

        void sample(ShipAPI ship, float dt, float strength, float boost) {
            sampleWorld(ship.getLocation(), slot.computeMidArcAngle(ship.getFacing()), dt, strength, boost);
            points = -1;
        }

        void draw(ShipAPI ship, SpriteAPI tex, boolean articulated, boolean nozzlePass) {
            Vector2f center = ship.getLocation();
            float heading = ship.getFacing();
            if (points < 0 || x != center.x || y != center.y || facing != heading || pose != articulated
                    || mouthX != slot.local.x || mouthY != slot.local.y || angle != slot.getAngle()) {
                x = center.x;
                y = center.y;
                facing = heading;
                mouthX = slot.local.x;
                mouthY = slot.local.y;
                angle = slot.getAngle();
                pose = articulated;
                points = prepare(ship, slot.computePosition(center, heading), slot.computeMidArcAngle(heading),
                        articulated, false, 1f, 0f);
            }
            drawPrepared(points, tex, ship.getCombinedAlphaMult(), nozzlePass);
        }
    }
}
