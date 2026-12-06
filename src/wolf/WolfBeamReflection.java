package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.util.IdentityHashMap;
import org.lwjgl.util.vector.Vector2f;

/** The stock plasma ray sprite has a soft, directional radiance gradient. */
final class WolfBeamReflection extends BaseCombatLayeredRenderingPlugin {
    private final ShipAPI ship;
    private final SpriteAPI light;
    private final IdentityHashMap<BeamAPI,Glint> glints=new IdentityHashMap<>();
    private float clock;
    private static final class Glint {
        final Vector2f contact=new Vector2f();
        float direction,length,width,power,stamp;
        boolean anchored;
    }
    WolfBeamReflection(ShipAPI ship){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.ship=ship;
        light=Global.getSettings().getSprite("graphics/fx/torpedoray32.png");
        light.setAdditiveBlend();
    }
    @Override public boolean isExpired(){return !ship.isAlive();}
    @Override public float getRenderRadius(){return ship.getCollisionRadius()+180;}
    @Override public void advance(float amount){
        clock+=amount;
        entity.getLocation().set(ship.getLocation());
        for(var beam:Global.getCombatEngine().getBeams())
            if(beam.getDamageTarget()==ship)glints.computeIfAbsent(beam,k->{
                var g=new Glint();g.stamp=clock-amount;return g;
            });
        glints.values().removeIf(g->clock-g.stamp>.4f);
    }

    private Vector2f facetNormal(Vector2f point,Vector2f incoming) {
        BoundsAPI bounds=ship.getExactBounds();
        if(bounds==null)return null;
        bounds.update(ship.getLocation(),ship.getFacing());
        Vector2f normal=new Vector2f();
        float closest=Float.POSITIVE_INFINITY;
        for(var edge:bounds.getSegments()){
            var a=edge.getP1();var b=edge.getP2();
            float x=b.x-a.x,y=b.y-a.y,length=(float)Math.hypot(x,y);
            if(length<.01f)continue;
            float along=Math.max(0,Math.min(length,((point.x-a.x)*x+(point.y-a.y)*y)/length));
            float d=(float)Math.hypot(point.x-a.x-along*x/length,point.y-a.y-along*y/length);
            closest=Math.min(closest,d);
            if(d>=4)continue;
            float weight=(1-d/4)*Math.min(length,4)/length;
            if(-y*incoming.x+x*incoming.y>0)weight=-weight;
            normal.translate(-y*weight,x*weight);
        }
        if(closest>1.5f || normal.lengthSquared()<.001f)return null;
        normal.normalise();return normal;
    }

    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        var it=glints.entrySet().iterator();
        while(it.hasNext()){
            var entry=it.next();var beam=entry.getKey();var g=entry.getValue();
            float dt=Math.max(0,clock-g.stamp);g.stamp=clock;
            float wanted=0;
            if(beam.getDamageTarget()==ship && Global.getCombatEngine().getBeams().contains(beam)){
                Vector2f world=beam.getTo();
                var dir=Vector2f.sub(world,beam.getFrom(),null);
                if(dir.lengthSquared()>1){
                    dir.normalise();
                    var normal=facetNormal(world,dir);
                    if(normal!=null){
                        float dot=Vector2f.dot(dir,normal);
                        dir.translate(-2*dot*normal.x,-2*dot*normal.y);
                        float angle=(float)Math.toDegrees(Math.atan2(dir.y,dir.x))-ship.getFacing();
                        var local=WolfGrip.rotate(world.x-ship.getLocation().x,world.y-ship.getLocation().y,-ship.getFacing());
                        // Moving across a gap starts a new contact at the newly struck facet.
                        boolean jump=!g.anchored || Vector2f.sub(local,g.contact,null).lengthSquared()>144;
                        g.direction=jump?angle:g.direction+turn(g.direction,angle)*(1-(float)Math.exp(-dt/.045f));
                        if(jump)g.power=0;
                        g.contact.set(local);g.anchored=true;
                        g.width=Math.min(22f,8+beam.getWidth()*.65f);
                        g.length=1.25f*Math.min(74f,(27+beam.getWidth()*1.6f)*(1.23f-.4f*Math.abs(dot)));
                        wanted=beam.getBrightness();
                    }
                }
            }
            g.power+=(wanted-g.power)*(1-(float)Math.exp(-dt/(wanted>g.power?.048f:.058f)));
            if(wanted==0 && g.power<.006f){it.remove();continue;}
            if(!g.anchored || g.power<=0)continue;
            var hit=WolfGrip.rotate(g.contact.x,g.contact.y,ship.getFacing());
            Vector2f.add(hit,ship.getLocation(),hit);
            float angle=g.direction+ship.getFacing(),alpha=g.power*ship.getCombinedAlphaMult()*view.getAlphaMult();
            // Unequal overlapping lobes diffuse away from the surface using the texture's native falloff.
            lobe(hit,angle,g.length,g.width,beam.getFringeColor(),.74f*alpha);
            lobe(hit,angle+17,g.length*.67f,g.width*1.18f,beam.getFringeColor(),.34f*alpha);
            lobe(hit,angle-24,g.length*.49f,g.width*1.24f,beam.getFringeColor(),.24f*alpha);
        }
    }
    private static float turn(float from,float to){return (to-from+900)%360-180;}
    private void lobe(Vector2f hit,float angle,float length,float width,Color color,float alpha){
        light.setSize(width,length);
        light.setCenter(width*.5f,length*.14f);
        light.setAngle(angle-90);
        light.setColor(color);
        light.setAlphaMult(alpha);
        light.renderAtCenter(hit.x,hit.y);
    }
}
