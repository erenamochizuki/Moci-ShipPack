package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.io.IOException;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

final class WolfHands extends BaseCombatLayeredRenderingPlugin {
    static final String ART = "mociWolfHands";
    private final ShipAPI ship;
    private final WolfPose pose;
    private final Supplier<WolfClawStrike> currentStrike;
    private final Piece[] pieces;
    private boolean mounted = true;

    WolfHands(ShipAPI ship, WolfPose pose) { this(ship, pose, null); }

    WolfHands(ShipAPI ship, WolfPose pose, Supplier<WolfClawStrike> currentStrike) {
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.ship = ship;
        this.pose = pose;
        this.currentStrike = currentStrike;
        try {
            JSONArray parts = Global.getSettings().loadJSON("graphics/ships/Mobile_Suit/ASW_G_08/combat/rig/parts.json", "moci_shippack").getJSONArray("parts");
            pieces = new Piece[parts.length()];
            for (int index = 0; index < pieces.length; index++) pieces[index] = new Piece(parts.getJSONObject(index));
        } catch (IOException | JSONException error) {
            throw new IllegalStateException("Unable to load wolf hand pivots", error);
        }
    }

    @Override public java.util.EnumSet<CombatEngineLayers> getActiveLayers() {
        return java.util.EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER,CombatEngineLayers.ABOVE_SHIPS_LAYER);
    }

    void detach() { mounted = false; }
    @Override public boolean isExpired() { return !mounted || !ship.isAlive(); }
    @Override public float getRenderRadius() { return 200f; }
    @Override public void advance(float seconds) { entity.getLocation().set(ship.getLocation()); }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if(layer==CombatEngineLayers.BELOW_SHIPS_LAYER){
            if(!isExpired() && !ship.isDoNotRender() && !ship.isDoNotRenderSprite() && currentStrike!=null){
                WolfClawStrike strike=currentStrike.get();
                if(strike!=null && strike.active())strike.renderEmbeddedHead();
            }
            return;
        }
        layout(null);
    }

    void layout(WolfArmorOutline outline) {
        if (isExpired() || ship.isDoNotRender() || ship.isDoNotRenderSprite()) return;
        WolfClawStrike strike = currentStrike == null ? null : currentStrike.get();
        if (strike != null && strike.active()) { strike.layout(outline); return; }
        WolfHead.of(ship).drawFlat(outline);
        if (!pose.usesHandRig()) return;
        Vector2f location = ship.getLocation();
        float worldX = location.x, worldY = location.y;
        float heading = ship.getFacing() - 90f;
        double radians = Math.toRadians(heading);
        float headingCos = (float)Math.cos(radians), headingSin = (float)Math.sin(radians);
        float alpha = ship.getCombinedAlphaMult();
        Color tint = ship.getSpriteAPI().getColor();
        for (Piece piece : pieces) {
            float time = pose.handTimeMs();
            boolean closing = pose.closingHand();
            float amount = closing ? 1f - stroke(time, piece.closeStart, piece.closeEnd, .54f)
                                   : stroke(time, piece.openStart, piece.openEnd, .30f);
            float angle = heading - piece.degrees * amount;
            double rotation = Math.toRadians(angle);
            float cos = (float)Math.cos(rotation), sin = (float)Math.sin(rotation);
            float pivotWorldX = worldX + headingCos * piece.pivotX - headingSin * piece.pivotY;
            float pivotWorldY = worldY + headingSin * piece.pivotX + headingCos * piece.pivotY;
            if(outline!=null){
                outline.addWorld(piece.path,piece.sprite,pivotWorldX+cos*piece.centerX-sin*piece.centerY,
                        pivotWorldY+sin*piece.centerX+cos*piece.centerY,angle);
                continue;
            }
            piece.sprite.setAngle(angle);
            piece.sprite.setColor(tint);
            piece.sprite.setAlphaMult(alpha);
            piece.sprite.renderAtCenter(pivotWorldX + cos * piece.centerX - sin * piece.centerY,
                                        pivotWorldY + sin * piece.centerX + cos * piece.centerY);
        }
    }

    private int[] fingerIndices;
    void fingerPose(float[] row,String[] sprites,WolfPose handPose){
        if(fingerIndices==null){
            fingerIndices=new int[pieces.length];
            java.util.Arrays.fill(fingerIndices,-1);
            for(int i=0;i<pieces.length;i++){
                String file=pieces[i].path.substring(pieces[i].path.lastIndexOf('/'));
                for(int j=0;j<sprites.length;j++)if(sprites[j].endsWith(file))fingerIndices[i]=3*j;
            }
        }
        for(int i=0;i<pieces.length;i++){
            int j=fingerIndices[i];
            if(j<0)continue;
            Piece p=pieces[i];
            float t=handPose.handTimeMs();
            float amount=handPose.closingHand()?1f-stroke(t,p.closeStart,p.closeEnd,.54f):stroke(t,p.openStart,p.openEnd,.30f);
            float angle=-p.degrees*amount;
            double rad=Math.toRadians(angle),c=Math.cos(rad),s=Math.sin(rad);
            row[j]=p.pivotX+(float)(c*p.centerX-s*p.centerY);
            row[j+1]=p.pivotY+(float)(s*p.centerX+c*p.centerY);
            row[j+2]=angle;
        }
    }

    static float stroke(float time, float start, float end, float peak) {
        float progress = Math.max(0f, Math.min(1f, (time-start)/(end-start)));
        if (progress < peak) {
            float phase = progress/peak;
            return peak*phase*phase*phase*(2f-phase);
        }
        float rest = (1f-progress)/(1f-peak);
        return 1f-(1f-peak)*rest*rest*rest*(2f-rest);
    }

    private static final class Piece {
        final SpriteAPI sprite;
        final String path;
        final float pivotX, pivotY, centerX, centerY, degrees, openStart, openEnd, closeStart, closeEnd;
        Piece(JSONObject part) throws JSONException {
            path=Global.getSettings().getSpriteName(ART,part.getString("key"));
            sprite = Global.getSettings().getSprite(ART, part.getString("key"));
            sprite.setCenter(sprite.getWidth()/2f, sprite.getHeight()/2f);
            JSONArray pivot = part.getJSONArray("pivot"), anchor = part.getJSONArray("anchor");
            pivotX = (float)pivot.getDouble(0); pivotY = (float)pivot.getDouble(1);
            centerX = sprite.getWidth()/2f - (float)anchor.getDouble(0);
            centerY = (float)anchor.getDouble(1) - sprite.getHeight()/2f;
            degrees = (float)part.getDouble("degrees");
            JSONArray open = part.getJSONArray("opening"), close = part.getJSONArray("closing");
            openStart = open.getInt(0); openEnd = open.getInt(1);
            closeStart = close.getInt(0); closeEnd = close.getInt(1);
        }
    }
}
