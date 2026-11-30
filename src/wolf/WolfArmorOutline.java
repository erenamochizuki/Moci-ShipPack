package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.combat.entities.Ship;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.*;
import javax.imageio.ImageIO;

/** Give the native ray/ship collision solver the silhouette of the current solid pose. */
final class WolfArmorOutline {
    private static final String KEY="moci.wolf.visibleArmor";
    private static final Map<String,Area> shapes=new HashMap<>();
    private record Piece(String path,float x,float y,float angle,float cx,float cy) {}
    private final Ship ship;
    private BoundsAPI bounds;
    private List<Piece> previous=new ArrayList<>();
    private List<Piece> parts=new ArrayList<>();

    private WolfArmorOutline(Ship ship){this.ship=ship;}

    static WolfArmorOutline of(ShipAPI target){
        var outline=(WolfArmorOutline)target.getCustomData().get(KEY);
        if(outline==null){
            outline=new WolfArmorOutline((Ship)target);
            target.setCustomData(KEY,outline);
        }
        return outline;
    }

    void base(String path){
        parts.clear();
        add(path,ship.getSpriteAPI(),0,0,-90);
    }
    // x/y and rotation are relative to a ship facing east, independent of its world position.
    void add(String path,SpriteAPI sprite,float x,float y,float angle){
        float cx=sprite.getCenterX(),cy=sprite.getCenterY();
        parts.add(new Piece(path,x,y,angle,cx<0?sprite.getWidth()/2:cx,cy<0?sprite.getHeight()/2:cy));
    }
    void addWorld(String path,SpriteAPI sprite,float x,float y,float angle){
        float dx=x-ship.getLocation().x,dy=y-ship.getLocation().y;
        double heading=Math.toRadians(ship.getFacing());
        float c=(float)Math.cos(heading),s=(float)Math.sin(heading);
        add(path,sprite,dx*c+dy*s,dy*c-dx*s,angle-ship.getFacing());
    }
    void commit(){
        if(parts.equals(previous) && ship.getExactBounds()==bounds)return;
        Area exterior=new Area();
        for(Piece p:parts){
            Area art=shapes.computeIfAbsent(p.path,WolfArmorOutline::read);
            var transform=AffineTransform.getTranslateInstance(p.x,p.y);
            transform.rotate(Math.toRadians(p.angle));
            transform.translate(-p.cx,-p.cy);
            exterior.add(art.createTransformedArea(transform));
        }
        if(exterior.isEmpty())return;
        if(bounds==null){
            var copy=ship.getExactBounds().clone();
            ship.setBounds(copy);
            bounds=copy;
        }
        bounds.clear();
        double[] xy=new double[6];
        float firstX=0,firstY=0,lastX=0,lastY=0;
        for(var iter=exterior.getPathIterator(null);!iter.isDone();iter.next()){
            int kind=iter.currentSegment(xy);
            float x=(float)xy[0],y=(float)xy[1];
            if(kind==PathIterator.SEG_MOVETO){firstX=x;firstY=y;}
            else {
                if(kind==PathIterator.SEG_CLOSE){x=firstX;y=firstY;}
                if(Math.hypot(x-lastX,y-lastY)>.001)bounds.addSegment(lastX,lastY,x,y);
            }
            lastX=x;lastY=y;
        }
        bounds.update(ship.getLocation(),ship.getFacing());
        var swap=previous;previous=parts;parts=swap;
    }
    static void resting(ShipAPI target){
        var outline=of(target);
        outline.base(target.getHullSpec().getSpriteName());
        outline.commit();
    }

    static boolean contains(String path,float x,float y){
        return shapes.computeIfAbsent(path,WolfArmorOutline::read).contains(x,y);
    }
    private static Area read(String path){
        try(var stream=Global.getSettings().openStream(path)){
            BufferedImage image=ImageIO.read(stream);
            int w=image.getWidth(),h=image.getHeight();
            Path2D rows=new Path2D.Float();
            for(int y=0;y<h;y++){
                int x=0;
                while(x<w){
                    while(x<w && (image.getRGB(x,y)>>>24)<128)x++;
                    int start=x;
                    while(x<w && (image.getRGB(x,y)>>>24)>=128)x++;
                    if(start<x)rows.append(new Rectangle2D.Float(start,h-y-1,x-start,1),false);
                }
            }
            return new Area(rows);
        }catch(IOException ex){throw new IllegalStateException("Cannot read wolf armor "+path,ex);}
    }
}
