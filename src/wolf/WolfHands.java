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
    private final int[] paintOrder;
    private boolean mounted = true;
    WolfGreatsword sword;

    boolean swordMode() { return sword != null && sword.selected; }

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
            String[] paths=new String[pieces.length];
            for (int i=0;i<pieces.length;i++) paths[i]=pieces[i].path;
            paintOrder=WolfHandLayers.order(java.util.stream.IntStream.range(0,pieces.length).toArray(),paths);
        } catch (IOException | JSONException error) {
            throw new IllegalStateException("Unable to load wolf hand pivots", error);
        }
    }

    @Override public java.util.EnumSet<CombatEngineLayers> getActiveLayers() {
        return java.util.EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER,CombatEngineLayers.ABOVE_SHIPS_LAYER);
    }

    void detach() { mounted = false; if (sword != null) sword.cancel(); }
    @Override public boolean isExpired() { return !mounted || !ship.isAlive(); }
    @Override public float getRenderRadius() { return swordMode() ? 1150f : 200f; }
    @Override public void advance(float seconds) { entity.getLocation().set(ship.getLocation()); }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if(layer==CombatEngineLayers.BELOW_SHIPS_LAYER){
            if (swordMode()) return;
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
        if (swordMode()) { sword.draw(outline); return; }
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
        for (int layer : paintOrder) {
            Piece piece=pieces[layer<0 ? ~layer : layer];
            float time = pose.handTimeMs();
            boolean closing = pose.closingHand();
            float amount = closing ? 1f - stroke(time, piece.closeStart, piece.closeEnd, .54f)
                                   : stroke(time, piece.openStart, piece.openEnd, .30f);
            float angle = heading + piece.gesture(amount);
            double rotation = Math.toRadians(angle);
            float cos = (float)Math.cos(rotation), sin = (float)Math.sin(rotation);
            float pivotWorldX = worldX + headingCos * piece.pivotX - headingSin * piece.pivotY;
            float pivotWorldY = worldY + headingSin * piece.pivotX + headingCos * piece.pivotY;
            if (piece.finger != null) {
                float rootX = pivotWorldX+headingCos*piece.centerX-headingSin*piece.centerY;
                float rootY = pivotWorldY+headingSin*piece.centerX+headingCos*piece.centerY;
                piece.finger.draw(outline,null,null,rootX,rootY,heading,angle,tint,alpha,layer<0);
                continue;
            }
            if(outline!=null){
                outline.addWorld(piece.path,piece.sprite,pivotWorldX+cos*piece.centerX-sin*piece.centerY,
                        pivotWorldY+sin*piece.centerX+cos*piece.centerY,angle);
                continue;
            }
            piece.sprite.setAngle(angle);
            piece.sprite.setColor(tint);
            piece.sprite.setAlphaMult(alpha);
            WolfPixelArt.draw(piece.sprite, pivotWorldX + cos * piece.centerX - sin * piece.centerY,
                                        pivotWorldY + sin * piece.centerX + cos * piece.centerY);
        }
    }

    private final int[] palmIndices = new int[2];
    private int[] fingerIndices;
    void fingerPose(float[] row,String[] sprites,WolfPose handPose){
        if(fingerIndices==null){
            fingerIndices=new int[pieces.length];
            java.util.Arrays.fill(fingerIndices,-1);
            for(int i=0;i<pieces.length;i++){
                String file=pieces[i].path.substring(pieces[i].path.lastIndexOf('/'));
                for(int j=0;j<sprites.length;j++)if(sprites[j].endsWith(file)){
                fingerIndices[i]=3*j;
                if(file.endsWith("_palm.png"))palmIndices[file.contains("left_")?0:1]=j;
            }
            }
        }
        for(int i=0;i<pieces.length;i++){
            int j=fingerIndices[i];
            if(j<0)continue;
            Piece p=pieces[i];
            float t=handPose.handTimeMs();
            float amount=handPose.closingHand()?1f-stroke(t,p.closeStart,p.closeEnd,.54f):stroke(t,p.openStart,p.openEnd,.30f);
            float angle=p.gesture(amount);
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
        final WolfFinger finger;
        final String path;
        final float pivotX, pivotY, centerX, centerY, degrees, closedAngle, nominalClosedAngle, openStart, openEnd, closeStart, closeEnd;
        float gesture(float amount) {
            float u = Math.max(0f, Math.min(1f, 1f - amount * 2.5f));
            return nominalClosedAngle + (-degrees - nominalClosedAngle) * amount
                    + (closedAngle - nominalClosedAngle) * u * u * (3f - 2f * u);
        }
        Piece(JSONObject part) throws JSONException {
            finger = WolfFinger.get(part.getString("key"));
            path=Global.getSettings().getSpriteName(ART,part.getString("key"));
            sprite = Global.getSettings().getSprite(ART, part.getString("key"));
            sprite.setCenter(sprite.getWidth() * .5f, sprite.getHeight() * .5f);
            JSONArray pivot = part.getJSONArray("pivot"), anchor = part.getJSONArray("anchor");
            pivotX = (float)pivot.getDouble(0); pivotY = (float)pivot.getDouble(1);
            centerX = sprite.getWidth() * .5f - (float)anchor.getDouble(0);
            centerY = (float)anchor.getDouble(1) - sprite.getHeight() * .5f;
            degrees = (float)part.getDouble("degrees");
            closedAngle = (float)part.optDouble("closedCommand",0.0);
            nominalClosedAngle = (float)part.optDouble("nominalClosedCommand",closedAngle);
            JSONArray open = part.getJSONArray("opening"), close = part.getJSONArray("closing");
            openStart = open.getInt(0); openEnd = open.getInt(1);
            closeStart = close.getInt(0); closeEnd = close.getInt(1);
        }
    }
}
