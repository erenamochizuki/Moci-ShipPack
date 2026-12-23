package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A fixed palm pin carries the knuckle, whose hinge carries the gold nail. */
final class WolfFinger {
    private static final String DIR = WolfClawStrike.ROOT + "rig/fingers/";
    private static final Map<String,WolfFinger> cache = new HashMap<>();
    private static JSONObject joints;
    final float palmX, palmY;
    private final WolfFingerJoints axes;
    private final float[] posed = new float[6];
    private final SpriteAPI root, tip, face;
    private final String rootPath, tipPath;

    static WolfFinger get(String key) {
        if (key.endsWith("_palm")) return null;
        WolfFinger finger = cache.get(key);
        if (finger != null) return finger;
        try {
            if (joints == null) joints = Global.getSettings().loadJSON(DIR+"joints.json", "moci_shippack");
            finger = new WolfFinger(key, joints.getJSONObject(key));
            cache.put(key, finger);
            return finger;
        } catch (IOException | JSONException ex) {
            throw new IllegalStateException("Could not load wolf finger " + key, ex);
        }
    }

    private WolfFinger(String key, JSONObject joint) throws JSONException, IOException {
        JSONArray rootPin = joint.getJSONArray("指根"), hinge = joint.getJSONArray("指中");
        JSONArray offset = joint.getJSONArray("fromPalm");
        axes = new WolfFingerJoints(rootPin.getDouble(0),rootPin.getDouble(1),
                hinge.getDouble(0),hinge.getDouble(1),joint.getDouble("rootShare"),joint.getDouble("openCommand"),joint.getDouble("gestureCommand"));
        palmX = (float)offset.getDouble(0);
        palmY = (float)offset.getDouble(1);
        rootPath = DIR+key+"-root.png";
        tipPath = DIR+key+"-tip.png";
        root = load(rootPath);
        tip = load(tipPath);
        face = key.endsWith("_thumb") ? load(DIR+key+"-face.png") : null;
    }

    private static SpriteAPI load(String path) throws IOException {
        Global.getSettings().loadTexture(path);
        SpriteAPI sprite = Global.getSettings().getSprite(path);
        sprite.setCenter(sprite.getWidth()/2f,sprite.getHeight()/2f);
        return sprite;
    }

    private void poseAt(double x,double y,double palmYaw,double tipYaw,float rootTurn) {
        if (Float.isNaN(rootTurn)) axes.solve(posed,x,y,palmYaw,tipYaw);
        else axes.place(posed,x,y,palmYaw,palmYaw+rootTurn,tipYaw);
    }

    void seatTip(float[] pose, int palm, int digit, float rootTurn) {
        double angle = Math.toRadians(pose[palm+2]), c=Math.cos(angle), s=Math.sin(angle);
        double x = pose[palm]+c*palmX-s*palmY, y = pose[palm+1]+s*palmX+c*palmY;
        poseAt(x,y,pose[palm+2],pose[digit+2],rootTurn);
        pose[digit]=posed[3]; pose[digit+1]=posed[4]; pose[digit+2]=posed[5];
    }

    void draw(WolfArmorOutline outline, WolfDamagedParts skin, WolfDamagedParts.Rest rest,
              float x, float y, float rootAngle, float tipAngle, Color color, float alpha, boolean baseLayer) {
        draw(outline,skin,rest,x,y,rootAngle,tipAngle,color,alpha,baseLayer,Float.NaN);
    }

    void draw(WolfArmorOutline outline, WolfDamagedParts skin, WolfDamagedParts.Rest rest,
              float x, float y, float rootAngle, float tipAngle, Color color, float alpha,
              boolean baseLayer, float rootTurn) {
        poseAt(x,y,rootAngle,tipAngle,rootTurn);
        x=posed[0]; y=posed[1]; rootAngle=posed[2];
        float tx=posed[3], ty=posed[4]; tipAngle=posed[5];
        // Only the thumb has a bearing face above its own nail.
        boolean thumb = face != null;
        if (baseLayer || thumb) {
            if (outline == null) drawLayer(root,skin,rest,x,y,rootAngle,color,alpha);
            else outline.addWorld(rootPath,root,x,y,rootAngle);
        }
        if (!baseLayer) {
            if (outline == null) drawLayer(tip,skin,rest,tx,ty,tipAngle,color,alpha);
            else outline.addWorld(tipPath,tip,tx,ty,tipAngle);
        }
        if (thumb && outline == null) drawLayer(face,skin,rest,x,y,rootAngle,color,alpha);
    }

    private static void drawLayer(SpriteAPI layer, WolfDamagedParts skin, WolfDamagedParts.Rest rest,
                                  float x,float y,float angle,Color color,float alpha) {
        layer.setColor(color);
        layer.setAlphaMult(alpha);
        layer.setAngle(angle);
        SpriteAPI surface = skin == null ? layer : skin.compose(layer,rest,0f,0f);
        WolfPixelArt.draw(surface,x,y);
    }
}
