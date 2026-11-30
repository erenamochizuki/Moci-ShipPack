package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.util.Misc;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.lwjgl.util.vector.Vector2f;

/** Contact anchors sampled on opaque armor pixels. All arc rendering is done by the combat engine. */
final class WolfEmpSurface {
    private static final Map<String,List<Vector2f>> artCache=new HashMap<>();
    private final WolfMounts.Mount mount;
    private final List<Vector2f> art;

    WolfEmpSurface(WolfMounts.Mount mount){
        this.mount=mount;
        String path;
        if(mount.module!=null)path=mount.module.getHullSpec().getSpriteName();
        else if(mount.weapon.getSlot().isTurret())path=mount.weapon.getSpec().getTurretSpriteName();
        else path=mount.weapon.getSpec().getHardpointSpriteName();
        art=artCache.computeIfAbsent(path,WolfEmpSurface::readArt);
    }

    private static List<Vector2f> readArt(String path){
        if(path!=null && !path.isEmpty())try(var input=Global.getSettings().openStream(path)){
            var image=ImageIO.read(input);
            if(image!=null){
                int width=image.getWidth(),height=image.getHeight();
                int step=Math.max(1,Math.max(width,height)/128);
                List<Vector2f> points=new ArrayList<>();
                for(int y=0;y<height;y+=step)for(int x=0;x<width;x+=step){
                    if((image.getRGB(x,y)>>>24)>=128)
                        points.add(new Vector2f((x+.5f)/width,1f-(y+.5f)/height));
                }
                return points;
            }
        }catch(IOException ex){Global.getLogger(WolfEmpSurface.class).warn("Could not read mount artwork: "+path,ex);}
        return List.of();
    }

    Vector2f contact(){
        Vector2f pivot=mount.position();
        SpriteAPI s=mount.module==null?mount.weapon.getSprite():mount.module.getSpriteAPI();
        if(art.isEmpty() || s==null)return pivot;
        Vector2f uv=art.get(Misc.random.nextInt(art.size()));
        float w=s.getWidth(),h=s.getHeight();
        float cx=s.getCenterX()<0?w/2:s.getCenterX(),cy=s.getCenterY()<0?h/2:s.getCenterY();
        return WolfGrip.rotate(uv.x*w-cx,uv.y*h-cy,mount.angle()).translate(pivot.x,pivot.y);
    }
}
