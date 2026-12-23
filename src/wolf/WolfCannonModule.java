package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Original PSD layers in back-to-front order. All offsets use the forearm's local axes. */
final class WolfCannonModule {
    private final Piece barrel, housing, forearm;
    private final float[] housingTravel, housingForward, barrelTravel;

    WolfCannonModule(JSONObject mount,int frames) throws JSONException,IOException {
        JSONObject layers=mount.getJSONObject("layers");
        barrel=new Piece(layers.getJSONObject("barrel"));
        housing=new Piece(layers.getJSONObject("housing"));
        forearm=new Piece(layers.getJSONObject("forearm"));
        JSONArray slide=mount.getJSONArray("slide");
        if(slide.length()!=frames)throw new JSONException("Cannon deployment length does not match clip");
        housingTravel=new float[frames];
        housingForward=new float[frames];
        barrelTravel=new float[frames];
        for(int i=0;i<frames;i++){
            JSONArray distances=slide.getJSONArray(i);
            housingTravel[i]=(float)distances.getDouble(0);
            housingForward[i]=(float)distances.getDouble(1);
            barrelTravel[i]=(float)distances.getDouble(2);
        }
    }

    void render(WolfArmorOutline outline,WolfClawBlur blur,int part,int frame,float fraction,
                float x,float y,float angle,float alpha,Color color,WolfDamagedParts skin,
                WolfDamagedParts.Rest rest,boolean crossing,boolean front,float splitY){
        int next=Math.min(frame+1,housingTravel.length-1);
        float body=housingTravel[frame]+fraction*(housingTravel[next]-housingTravel[frame]);
        float advance=housingForward[frame]+fraction*(housingForward[next]-housingForward[frame]);
        float tube=barrelTravel[frame]+fraction*(barrelTravel[next]-barrelTravel[frame]);
        double rad=Math.toRadians(angle);
        float cos=(float)Math.cos(rad),sin=(float)Math.sin(rad);
        barrel.draw(body,advance+tube,outline,blur,part,x,y,angle,cos,sin,alpha,color,skin,rest,crossing,front,splitY);
        housing.draw(body,advance,outline,blur,part,x,y,angle,cos,sin,alpha,color,skin,rest,crossing,front,splitY);
        forearm.draw(0f,0f,outline,blur,part,x,y,angle,cos,sin,alpha,color,skin,rest,crossing,front,splitY);
    }

    private static final class Piece {
        final String path;
        final SpriteAPI sprite;
        final float restX,restY;
        Piece(JSONObject data)throws JSONException,IOException {
            path=WolfClawStrike.ROOT+data.getString("file");
            Global.getSettings().loadTexture(path);
            sprite=Global.getSettings().getSprite(path);
            sprite.setCenter(sprite.getWidth()/2f,sprite.getHeight()/2f);
            JSONArray offset=data.getJSONArray("offset");
            restX=(float)offset.getDouble(0);restY=(float)offset.getDouble(1);
        }
        void draw(float slideX,float slideY,WolfArmorOutline outline,WolfClawBlur blur,int part,float x,float y,
                  float angle,float cos,float sin,float alpha,Color color,WolfDamagedParts skin,
                  WolfDamagedParts.Rest rest,boolean crossing,boolean front,float splitY){
            float dx=restX+slideX,dy=restY+slideY;
            float worldX=x+cos*dx-sin*dy,worldY=y+sin*dx+cos*dy;
            if(outline!=null){outline.addWorld(path,sprite,worldX,worldY,angle);return;}
            float low=0f,high=1f;
            if(crossing){
                float boundary=Math.max(0f,Math.min(1f,.5f+(splitY-dy)/sprite.getHeight()));
                if(front)low=boundary;else high=boundary;
                if(high<=low)return;
            }
            SpriteAPI art=skin.compose(sprite,rest,restX,restY);
            if(blur.drawOffset(art,part,dx,dy,low,high,color,alpha))return;
            art.setAngle(angle);art.setAlphaMult(alpha);art.setColor(color);
            WolfPixelArt.draw(art,worldX,worldY,low,high);
        }
    }
}
