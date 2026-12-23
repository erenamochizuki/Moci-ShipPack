package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

final class WolfMountedCannons {
    private static final Color FLASH_CORE = new Color(255, 235, 186);

    static void flash(CombatEngineAPI engine, ShipAPI ship, WeaponAPI gun, Vector2f muzzle, float angle) {
        engine.spawnMuzzleFlashOrSmoke(ship, new Vector2f(muzzle), gun.getSpec(), angle);
        Vector2f core = Vector2f.add(muzzle, WolfGrip.rotate(3f, 0f, angle), null);
        engine.addHitParticle(core, ship.getVelocity(), 23f, 1f, .065f, FLASH_CORE);
    }

    private final SpriteAPI[][] sprites;
    private final String[][] paths;
    private final float[][] offsets;
    private final int[] stages;
    final WolfCannonModule[] modules;

    WolfMountedCannons(JSONObject clip, JSONArray parts) throws JSONException,java.io.IOException {
        modules=new WolfCannonModule[parts.length()];
        JSONObject mounts = clip.getJSONObject("cannonMounts");
        sprites = new SpriteAPI[parts.length()][];
        paths=new String[parts.length()][];
        offsets = new float[parts.length()][2];
        JSONArray schedule = clip.getJSONArray("cannonStages");
        stages = new int[schedule.length()];
        for (int index = 0; index < stages.length; index++) stages[index] = schedule.getInt(index);
        for (int part = 0; part < parts.length(); part++) {
            JSONObject mount = mounts.optJSONObject(parts.getJSONObject(part).getString("file"));
            if (mount == null) continue;
            if(mount.has("layers")){
                modules[part]=new WolfCannonModule(mount,stages.length);
                continue;
            }
            JSONArray offset = mount.getJSONArray("offset"), files = mount.getJSONArray("files");
            offsets[part][0] = (float)offset.getDouble(0);
            offsets[part][1] = (float)offset.getDouble(1);
            paths[part]=new String[files.length()];
            sprites[part] = new SpriteAPI[files.length()];
            for (int stage = 0; stage < files.length(); stage++) {
                paths[part][stage]=WolfClawStrike.ROOT+files.getString(stage);
                sprites[part][stage] = Global.getSettings().getSprite(paths[part][stage]);
            }
        }
    }

    void render(WolfArmorOutline outline,WolfClawBlur blur,int part, int frame, float x, float y, float angle, float alpha, Color color) {
        render(outline,blur,part,frame,x,y,angle,alpha,color,null,null);
    }
    void render(WolfArmorOutline outline,WolfClawBlur blur,int part, int frame, float x, float y, float angle, float alpha, Color color,WolfDamagedParts skin,WolfDamagedParts.Rest rest) {
        if (sprites[part] == null || stages[frame] == 0) return;
        SpriteAPI sprite = sprites[part][stages[frame]-1];
        double radians = Math.toRadians(angle);
        float dx = offsets[part][0], dy = offsets[part][1];
        float worldX=x+(float)(dx*Math.cos(radians)-dy*Math.sin(radians));
        float worldY=y+(float)(dx*Math.sin(radians)+dy*Math.cos(radians));
        if(outline!=null){
            outline.addWorld(paths[part][stages[frame]-1],sprite,worldX,worldY,angle);
            return;
        }
        if(skin!=null)sprite=skin.compose(sprite,rest,dx,dy);
        if(blur.drawOffset(sprite,part,dx,dy,0,1,color,alpha))return;
        sprite.setAngle(angle);
        sprite.setAlphaMult(alpha);
        sprite.setColor(color);
        WolfPixelArt.draw(sprite,worldX,worldY);
    }
}
