package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;
import com.fs.starfarer.api.util.Misc;
import java.util.IdentityHashMap;

/** Visible armor on moving decorative mounts can extend beyond the torso's collision polygon. */
final class WolfClawSurface {
    private static final Map<String,BufferedImage> masks = new HashMap<>();
    private static final BufferedImage EMPTY = new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB);
    private static final String ASSEMBLY="moci.wolf.componentSurfaces";
    private static final class Assembly {
        final Map<WeaponAPI,WolfMounts.Mount> pieces=new IdentityHashMap<>();
        final float reach;
        Assembly(ShipAPI ship) {
            float far=0;
            for(var m:new WolfMounts(ship).mounts){
                if(m.owner!=ship || m.weapon==null || !m.structural() || m.weapon.getSlot().isHidden())continue;
                var sprite=m.weapon.getSprite();
                if(sprite==null)continue;
                pieces.put(m.weapon,m);
                far=Math.max(far,m.local.length()+(float)Math.hypot(sprite.getWidth(),sprite.getHeight()));
            }
            reach=far;
        }
    }
    private static Assembly assembly(ShipAPI ship){
        var data=(Assembly)ship.getCustomData().get(ASSEMBLY);
        if(data==null){data=new Assembly(ship);ship.setCustomData(ASSEMBLY,data);}
        return data;
    }

    record Hit(WeaponAPI part,Vector2f point) {}
    static WeaponAPI componentAt(ShipAPI ship,Vector2f point){
        var a=assembly(ship);
        if (MathUtils.getDistanceSquared(ship.getLocation(), point) > a.reach * a.reach) return null;
        WeaponAPI part=at(ship,point);
        var mount=a.pieces.get(part);
        return mount!=null && mount.active()?part:null;
    }
    static float reach(ShipAPI ship){return assembly(ship).reach;}

    static Vector2f aim(ShipAPI target,Vector2f cursor){
        return cursor!=null && componentAt(target,cursor)!=null ? cursor : target.getLocation();
    }

    static Vector2f hullOrShield(ShipAPI ship,Vector2f from,Vector2f to){
        var shield=ship.getShield();
        Vector2f first=null;
        if(shield!=null && shield.isOn()){
            first=Misc.intersectSegmentAndCircle(from,to,shield.getLocation(),shield.getRadius());
            if(first!=null && !shield.isWithinArc(first))first=null;
        }
        return nearestHull(ship,from,to,first);
    }

    static Vector2f hull(ShipAPI ship,Vector2f from,Vector2f to){
        return nearestHull(ship,from,to,null);
    }

    private static Vector2f nearestHull(ShipAPI ship,Vector2f from,Vector2f to,Vector2f first){
        var bounds=ship.getExactBounds();
        if(bounds==null){
            var p=Misc.intersectSegmentAndCircle(from,to,ship.getLocation(),ship.getCollisionRadius());
            return p!=null && (first==null || MathUtils.getDistanceSquared(from, p) < MathUtils.getDistanceSquared(from, first))?p:first;
        }
        bounds.update(ship.getLocation(),ship.getFacing());
        for(var edge:bounds.getSegments()){
            var p=Misc.intersectSegments(from,to,edge.getP1(),edge.getP2());
            if(p!=null && (first==null || MathUtils.getDistanceSquared(from, p) < MathUtils.getDistanceSquared(from, first)))first=p;
        }
        return first;
    }

    static Hit first(ShipAPI ship,Vector2f from,Vector2f to){
        float radius = reach(ship);
        if (radius == 0f) return null;
        float length = Misc.getDistance(from, to);
        float limit = radius + length;
        if (MathUtils.getDistanceSquared(ship.getLocation(), from) > limit * limit) return null;
        int steps = Math.max(1, (int)Math.ceil(length * (1f / .75f)));
        double invSteps = 1.0 / steps;
        Vector2f p=new Vector2f();
        for(int i=0;i<=steps;i++){
            float t = (float)(i * invSteps);
            p.set(from.x+(to.x-from.x)*t,from.y+(to.y-from.y)*t);
            WeaponAPI part=componentAt(ship,p);
            if(part!=null)return new Hit(part,p);
        }
        return null;
    }

    static void hurt(ShipAPI ship,WeaponAPI part,Vector2f point,float damage){
        if(part==null || damage<=0)return;
        damagePart(part,damage);
        WolfArmorWear.markPart(Global.getCombatEngine(),ship,part,point,damage/Math.max(1,part.getMaxHealth()));
    }

    static void damagePart(WeaponAPI part,float damage){
        if(part==null || damage<=0)return;
        float hp=part.getCurrHealth();
        if(hp>0){
            part.setCurrHealth(Math.max(0,hp-damage));
            if(hp<=damage && !part.isDisabled())part.disable();
        }
    }

    static WeaponAPI at(ShipAPI ship,Vector2f point) {
        WeaponAPI top = null;
        for (WeaponAPI part : ship.getAllWeapons()) {
            if (!(part.isDecorative() && part.getSpec().isShowDamageWhenDecorative()) && !assembly(ship).pieces.containsKey(part)
                    || part.getSlot().isHidden() || part.getSprite()==null) continue;
            if(part.isPermanentlyDisabled() || ship.getCustomData().containsKey("moci.wolf.lostMount."+part.getSlot().getId()))continue;
            if (top!=null && part.getSlot().getRenderOrderMod()<top.getSlot().getRenderOrderMod()) continue;
            if (covers(part,point)) top=part;
        }
        return top;
    }

    static boolean covers(WeaponAPI part,Vector2f point) {
        SpriteAPI sprite=part.getSprite();
        float w=sprite.getWidth(), h=sprite.getHeight();
        if (w<=0 || h<=0 || sprite.getAlphaMult()<=.01f || sprite.getColor().getAlpha()==0) return false;
        Vector2f pivot=part.getLocation();
        double angle=Math.toRadians(part.getCurrAngle()-90);
        double c=Math.cos(angle),s=Math.sin(angle),dx=point.x-pivot.x,dy=point.y-pivot.y;
        double cx=sprite.getCenterX()<0?w*.5:sprite.getCenterX(), cy=sprite.getCenterY()<0?h*.5:sprite.getCenterY();
        double u=(dx*c+dy*s+cx)/w, v=1-(-dx*s+dy*c+cy)/h;
        if (u<0 || u>=1 || v<0 || v>=1) return false;
        String path=part.getSlot().isTurret()?part.getSpec().getTurretSpriteName():part.getSpec().getHardpointSpriteName();
        if (path==null) return false;
        int frame=part.getAnimation()==null?0:part.getAnimation().getFrame();
        if (frame>0 && path.endsWith("00.png"))
            path=path.substring(0,path.length()-6)+(frame<10?"0":"")+frame+".png";
        BufferedImage mask=masks.computeIfAbsent(path,WolfClawSurface::load);
        return (mask.getRGB((int)(u*mask.getWidth()),(int)(v*mask.getHeight()))>>>24)>=128;
    }

    /** Require supporting solid pixels under and around a palm, including its approach side. */
    static boolean supportsPalm(ShipAPI ship,Vector2f point,Vector2f approach,float inset){
        var sprite=ship.getSpriteAPI();
        String path=ship.getHullSpec().getSpriteName();
        if(sprite==null || path==null)return false;
        var mask=masks.computeIfAbsent(path,WolfClawSurface::load);
        if(mask==EMPTY)return false;
        var p=WolfGrip.rotate(point.x-ship.getLocation().x,point.y-ship.getLocation().y,90-ship.getFacing());
        var axis=WolfGrip.rotate(approach.x,approach.y,90-ship.getFacing());
        float w=sprite.getWidth(),h=sprite.getHeight();
        float x=p.x+(sprite.getCenterX()<0?w*.5f:sprite.getCenterX());
        float y=p.y+(sprite.getCenterY()<0?h*.5f:sprite.getCenterY());
        if (w <= 0f || h <= 0f) return false;
        double pixelsPerUnitX = mask.getWidth() / (double)w;
        double invHeight = 1.0 / h;
        float lateral=inset*.45f;
        for(int along=-1;along<=1;along++){
            for(int across=-1;across<=1;across++){
                float a=along*inset,b=across*lateral;
                int u=(int)Math.floor((x+a*axis.x-b*axis.y) * pixelsPerUnitX);
                int v=(int)Math.floor((1-(y+a*axis.y+b*axis.x) * invHeight)*mask.getHeight());
                if(u<0 || v<0 || u>=mask.getWidth() || v>=mask.getHeight() || (mask.getRGB(u,v)>>>24)<128)return false;
            }
        }
        return true;
    }

    private static BufferedImage load(String path) {
        try (var in=Global.getSettings().openStream(path)) {
            BufferedImage img=ImageIO.read(in);
            return img==null?EMPTY:img;
        } catch (IOException ex) {
            Global.getLogger(WolfClawSurface.class).warn("[MOCI-WOLF] 读不到爪面遮罩图，按空图处理: " + path, ex);
            return EMPTY;
        }
    }
}
