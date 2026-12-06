package data.hullmods.mobilesuit;

import data.scripts.combat.optics.Moci_OpticalProjectiles;
import data.scripts.combat.optics.Moci_BeamDeflection;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.opengl.Display;
import org.lwjgl.util.vector.Vector2f;
import data.scripts.weapons.units.Moci_NZ666FunnelBay;

public final class Moci_NZ666IField extends BaseHullMod {
    private static final String KEY="moci.nz666.wingField";
    private static final String DEPLOYED=KEY+".deployed";
    static final float RIGID_DPS=300f;
    @Override public void advanceInCombat(ShipAPI module,float dt){
        CombatEngineAPI engine=Global.getCombatEngine();
        ShipAPI parent=module.getParentStation();
        if(parent==null || module.getStationSlot()==null || !module.isAlive() || module.getCustomData().containsKey(KEY))return;
        String slot=module.getStationSlot().getId();
        String part=switch(slot){
            case "WING_LF" -> "left_front"; case "WING_RF" -> "right_front";
            case "WING_LB" -> "left_back"; case "WING_RB" -> "right_back";
            default -> null;
        };
        if(part==null || !("Moci_NZ_666_wing_"+part).equals(module.getHullSpec().getBaseHullId()))return;
        for(WeaponAPI cover:parent.getAllWeapons()){
            if(!(slot+"_COVER").equals(cover.getSlot().getId()))continue;
            Barrier field=(Barrier)engine.getCustomData().get(KEY);
            if(field==null){
                field=new Barrier(engine);
                engine.getCustomData().put(KEY,field);
                engine.addPlugin(field);
                engine.getListenerManager().addListener(field);
            }
            Wing wing=new Wing(module,cover,part);
            field.wings.add(wing);
            module.setCustomData(KEY,wing);
            return;
        }
    }

    private static final class Wing {
        final ShipAPI module;
        final WeaponAPI cover;
        final String path;
        final Moci_NZ666FieldShape[] shapes=new Moci_NZ666FieldShape[9];
        final Moci_BeamDeflection scatter;
        final boolean front,left;
        final ShipAPI parent;
        float incidence;
        boolean hullContact;
        Wing(ShipAPI module,WeaponAPI cover,String part){
            this.module=module;this.cover=cover;this.scatter=Moci_BeamDeflection.forSurface(module);
            parent=module.getParentStation();front=part.endsWith("front");left=part.startsWith("left");
            path="graphics/ships/Mobile_Suit/NZ_666/wings/NZ_666_wing_"+part+"_0";
        }
        float entry(ShipAPI source,Vector2f from,Vector2f end){
            hullContact=false;
            if(!deployed(parent) || !Moci_NZ666FunnelBay.powered(cover) || module.getParentStation()!=parent || !parent.isAlive() || !module.isAlive() || module.isHulk() || module.isPhased() || parent.isPhased()
                    || source==parent || source==module || source!=null && source.getParentStation()==parent)return Float.POSITIVE_INFINITY;
            int frame=cover.getAnimation().getFrame();
            if(frame<0 || frame>=shapes.length)return Float.POSITIVE_INFINITY;
            Moci_NZ666FieldShape shape=shapes[frame];
            if(shape==null)shapes[frame]=shape=Moci_NZ666FieldShape.load(path+frame+".png");
            SpriteAPI sprite=cover.getSprite();
            float scaleX=(shape.width-2*Moci_NZ666FieldShape.PAD)/sprite.getWidth();
            float scaleY=(shape.height-2*Moci_NZ666FieldShape.PAD)/sprite.getHeight();
            double angle=Math.toRadians(cover.getCurrAngle()-90);
            float c=(float)Math.cos(angle),s=(float)Math.sin(angle);
            Vector2f origin=cover.getLocation();
            float ox=from.x-origin.x,oy=from.y-origin.y,wx=end.x-from.x,wy=end.y-from.y;
            float x=(ox*c+oy*s+sprite.getCenterX())*scaleX+Moci_NZ666FieldShape.PAD;
            float y=shape.height-Moci_NZ666FieldShape.PAD-(sprite.getCenterY()-s*ox+c*oy)*scaleY;
            float dx=(wx*c+wy*s)*scaleX,dy=(wx*s-wy*c)*scaleY;
            float t=shape.entry(x,y,dx,dy);
            if(Float.isFinite(t))incidence=shape.incidence(x+t*dx,y+t*dy,dx,dy);
            float hull=hullEntry(from,end);
            if(hull<t){hullContact=true;return hull;}
            return t;
        }

        // Clip to the expanded native convex hull. Only the wing owning the entrance quadrant
        // can project here; an intact far-side wing cannot block a ray coming through a breach.
        private float hullEntry(Vector2f from,Vector2f to){
            BoundsAPI bounds=parent.getExactBounds();
            if(bounds==null)return Float.POSITIVE_INFINITY;
            double a=Math.toRadians(parent.getFacing());
            float c=(float)Math.cos(a),s=(float)Math.sin(a);
            float ox=from.x-parent.getLocation().x,oy=from.y-parent.getLocation().y;
            float wx=to.x-from.x,wy=to.y-from.y;
            float x=c*ox+s*oy,y=c*oy-s*ox,dx=c*wx+s*wy,dy=c*wy-s*wx;
            float enter=0,exit=1,hitNormal=0;
            for(var edge:bounds.getOrigSegments()){
                var p=edge.getP1();var q=edge.getP2();
                float nx=q.y-p.y,ny=p.x-q.x,len=(float)Math.hypot(nx,ny);
                if(len==0)continue;
                if(nx*p.x+ny*p.y<0){nx=-nx;ny=-ny;}
                float gap=nx*(p.x-x)+ny*(p.y-y)+Moci_NZ666FieldShape.PAD*len;
                float rate=nx*dx+ny*dy;
                if(Math.abs(rate)<.00001f){if(gap<0)return Float.POSITIVE_INFINITY;continue;}
                float t=gap/rate;
                if(rate<0 && t>enter){enter=t;hitNormal=-rate/len;}
                if(rate>0)exit=Math.min(exit,t);
                if(enter>exit)return Float.POSITIVE_INFINITY;
            }
            if(hitNormal==0)return Float.POSITIVE_INFINITY;
            float longitudinal=x+enter*dx,lateral=y+enter*dy;
            if((front?longitudinal:-longitudinal)<-.1f || (left?lateral:-lateral)<-.1f)return Float.POSITIVE_INFINITY;
            hullIncidence=hitNormal/(float)Math.hypot(dx,dy);
            return enter;
        }
        float hullIncidence;
    }

    /** Actual field projection, including loss or disablement of all four emitters. */
    public static boolean isProjecting(ShipAPI parent) {
        if (!parent.isAlive() || parent.isPhased() || !deployed(parent)) return false;
        for (ShipAPI child : parent.getChildModulesCopy()) {
            if (child.getCustomData().get(KEY) instanceof Wing wing && Moci_NZ666FunnelBay.powered(wing.cover) && child.isAlive() && !child.isHulk()
                    && !child.isPhased() && Global.getCombatEngine().isEntityInPlay(child)) return true;
        }
        return false;
    }

    private static boolean deployed(ShipAPI parent){
        CombatEngineAPI engine=Global.getCombatEngine();
        if(parent.getFluxTracker().isOverloaded() || parent.controlsLocked())return false;
        if(engine.getPlayerShip()==parent && engine.getCombatUI()!=null && !engine.getCombatUI().isAutopilotOn())
            return Boolean.TRUE.equals(parent.getCustomData().get(DEPLOYED));
        return true;
    }

    private static final class Barrier extends BaseEveryFrameCombatPlugin implements DamageTakenModifier {
        final CombatEngineAPI engine;
        final List<Wing> wings=new ArrayList<>();
        final Moci_OpticalProjectiles.Tracker bolts = new Moci_OpticalProjectiles.Tracker(this::boltContact);
        float fraction;
        Barrier(CombatEngineAPI engine){this.engine=engine;}
        @Override public void processInputPreCoreControls(float dt,List<InputEventAPI> events){
            ShipAPI pilot=engine.getPlayerShip();CombatUIAPI ui=engine.getCombatUI();
            if(pilot==null || !pilot.isAlive() || !"Moci_NZ_666".equals(pilot.getHullSpec().getBaseHullId())
                    || ui==null || ui.isAutopilotOn() || ui.isShowingCommandUI() || ui.isShowingDeploymentDialog()
                    || engine.isPaused() || engine.isUIShowingDialog() || pilot.controlsLocked() || !Display.isActive() || events==null)return;
            for(InputEventAPI event:events){
                if(event.isConsumed() || !event.isRMBEvent())continue;
                if(event.isRMBDownEvent())pilot.setCustomData(DEPLOYED,!Boolean.TRUE.equals(pilot.getCustomData().get(DEPLOYED)));
                event.consume();
            }
        }
        Wing nearest(ShipAPI source,Vector2f from,Vector2f end,boolean bolt){
            Wing nearest=null;fraction=Float.POSITIVE_INFINITY;
            for(Wing wing:wings){
                if(bolt && source!=null && source.getOwner()==wing.parent.getOwner())continue;
                Vector2f at=wing.parent.getLocation();
                if(at.x<Math.min(from.x,end.x)-450 || at.x>Math.max(from.x,end.x)+450 ||
                        at.y<Math.min(from.y,end.y)-450 || at.y>Math.max(from.y,end.y)+450)continue;
                float entry=wing.entry(source,from,end);
                if(entry<fraction){nearest=wing;fraction=entry;}
            }
            return nearest;
        }
        Moci_OpticalProjectiles.Contact boltContact(DamagingProjectileAPI p,Vector2f from,Vector2f end){
            Wing wing=nearest(p.getSource(),from,end,true);
            if(wing==null)return null;
            Vector2f point=new Vector2f(from.x+fraction*(end.x-from.x),from.y+fraction*(end.y-from.y));
            return new Moci_OpticalProjectiles.Contact(wing.hullContact?wing.parent:wing.module,point,
                    wing.hullContact?wing.hullIncidence:wing.incidence);
        }

        @Override public void advance(float dt,List<InputEventAPI> events){
            if(engine.isPaused())return;
            wings.removeIf(w->!w.module.isAlive() || !engine.isEntityInPlay(w.module) || w.module.getParentStation()==null);
            ShipAPI pilot=engine.getPlayerShip();
            if(pilot!=null && pilot.isAlive() && "Moci_NZ_666".equals(pilot.getHullSpec().getBaseHullId())){
                int live=0;for(Wing wing:wings)if(wing.parent==pilot && Moci_NZ666FunnelBay.powered(wing.cover))live++;
                boolean active=live>0 && deployed(pilot);
                engine.maintainStatusForPlayerShip(KEY,"graphics/hullmods/Moci_antibeamcoating.png","四翼 I 立场",
                        (active?"已展开":"已收起")+"  "+live+"/4",!active);
            }
            for(BeamAPI beam:engine.getBeams()){
                if(beam.getBrightness()<=0 || beam.getWidth()<=0)continue;
                Vector2f from=beam.getFrom(),to=beam.getTo();
                float dx=to.x-from.x,dy=to.y-from.y,len=(float)Math.hypot(dx,dy);
                if(len<.001f)continue;
                Wing wing=nearest(beam.getSource(),from,to,false);
                if(wing==null)continue;
                float hx=from.x+fraction*dx,hy=from.y+fraction*dy;
                // The engine zeros its tick multiplier between damage intervals, even on a steady laser.
                wing.scatter.intercept(beam, hx, hy, dx/len, dy/len,
                        wing.hullContact ? wing.hullIncidence : wing.incidence, RIGID_DPS,
                        wing.hullContact ? wing.parent : wing.module);
            }
            if(!wings.isEmpty())bolts.advance(engine);
        }
        // A native damage tick may precede this frame's visual clip. Test its own finite path.
        @Override public String modifyDamageTaken(Object param,CombatEntityAPI target,DamageAPI damage,Vector2f point,boolean shieldHit){
            if(point==null)return null;
            if(param instanceof BeamAPI beam){
                if(nearest(beam.getSource(),beam.getFrom(),point,false)==null)return null;
            }else if(!(param instanceof DamagingProjectileAPI p) || !Moci_OpticalProjectiles.qualifies(p)
                    || !bolts.intercept(engine,p,point))return null;
            damage.getModifier().modifyMult(KEY,0);
            return KEY;
        }
    }
}
