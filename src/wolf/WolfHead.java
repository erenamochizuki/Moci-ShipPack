package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.lwjgl.util.vector.Vector2f;

/** The Wolf's neck follows its native head mount after the visible chest has been posed. */
final class WolfHead {
    private static final String KEY="moci.wolf.headJoint";
    private static final String HEAD=WolfClawStrike.ROOT+"strike/head.png";
    private static final float REST_X=-1f, REST_Y=-3f;
    private final ShipAPI ship;
    private final WeaponAPI mount;
    private final SpriteAPI sprite;
    private final WolfDamagedParts skin;
    private final Map<String,SpriteAPI> bodies=new HashMap<>();
    private final float[] rest={REST_X,REST_Y,0f,0f,0f,0f};
    private float yaw,velocity;

    static WolfHead of(ShipAPI ship){
        WolfHead head=(WolfHead)ship.getCustomData().get(KEY);
        if(head==null){
            head=new WolfHead(ship);
            ship.setCustomData(KEY,head);
        }
        return head;
    }

    private WolfHead(ShipAPI ship){
        this.ship=ship;
        WeaponAPI source=null;
        for(WeaponAPI weapon:ship.getAllWeapons()){
            if("HEAD_SOURCE".equals(weapon.getSlot().getId())){source=weapon;break;}
        }
        mount=source;
        sprite=load(HEAD);
        skin=new WolfDamagedParts(ship);
    }

    void advance(float dt,float chest,boolean authored,float request){
        if(dt<=0f)return;
        float limit=mount==null?35f:Math.min(35f,Math.max(0f,mount.getSlot().getArc()*.5f));
        float goal=0f;
        if(authored)goal=clamp(request,limit);
        else if(mount!=null && !mount.isDisabled() && !mount.isPermanentlyDisabled()){
            float relative=(float)Math.IEEEremainder(mount.getCurrAngle()-chest,360.);
            // Behind the shoulders, relax towards neutral continuously on either side of 180.
            float front=Math.min(1f,(180f-Math.abs(relative))/55f);
            goal=clamp(relative,limit)*front*front*(3f-2f*front);
        }
        float rate=mount==null?90f:Math.min(140f,Math.max(0f,mount.getTurnRate()));
        float gap=goal-yaw;
        float wanted=clamp(gap/.12f,rate);
        velocity+=(wanted-velocity)*(float)-Math.expm1(-dt/.065f);
        velocity=clamp(velocity,rate);
        float travel=velocity*dt;
        if(travel*gap>=0f && Math.abs(travel)>=Math.abs(gap)){
            yaw=goal;velocity=0f;
        }else{
            float next=yaw+travel;
            yaw=clamp(next,limit);
            if(yaw!=next)velocity=0f;
        }
    }

    // All Wolf head sprites share a socket one pixel aft of the chest origin
    // and an image centre three pixels ahead of that socket in head coordinates.
    void place(float[] pose,int h,int t){
        double chest=Math.toRadians(pose[t+2]), head=Math.toRadians(pose[t+2]+yaw);
        pose[h]=pose[t]+(float)(Math.sin(chest)-3*Math.sin(head));
        pose[h+1]=pose[t+1]+(float)(-Math.cos(chest)+3*Math.cos(head));
        pose[h+2]=pose[t+2]+yaw;
    }

    static String flatPath(String key){return WolfClawStrike.ROOT+"head-rig/"+key+".png";}
    SpriteAPI flatSprite(String key){return bodies.computeIfAbsent(key,k->load(flatPath(k)));}

    void drawFlat(WolfArmorOutline outline){
        place(rest,3,0);
        float basis=ship.getFacing()-90f;
        Vector2f p=WolfGrip.rotate(rest[3],rest[4],basis);
        p.translate(ship.getLocation().x,ship.getLocation().y);
        float angle=basis+rest[5];
        if(outline!=null){outline.addWorld(HEAD,sprite,p.x,p.y,angle);return;}
        sprite.setColor(ship.getSpriteAPI().getColor());
        sprite.setAlphaMult(ship.getCombinedAlphaMult());
        sprite.setAngle(angle);
        var fx = WolfLimitEyes.current(ship);
        skin.compose(sprite,WolfDamagedParts.rest(HEAD),0,0).renderAtCenter(p.x,p.y);
        if (fx != null) fx.lenses(p.x,p.y,angle);
    }

    private static SpriteAPI load(String path){
        try{Global.getSettings().loadTexture(path);}
        catch(IOException ex){throw new IllegalStateException(path,ex);}
        return Global.getSettings().getSprite(path);
    }
    private static float clamp(float v,float limit){return Math.max(-limit,Math.min(limit,v));}
}
