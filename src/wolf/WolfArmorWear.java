package wolf;

import com.fs.graphics.Sprite;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.renderers.damage.E;
import java.util.ArrayList;
import org.lwjgl.util.vector.Vector2f;
import static org.lwjgl.opengl.GL11.*;

/** Surface-attached stock decals for claw cuts and hand-cannon burns. */
final class WolfArmorWear extends BaseCombatLayeredRenderingPlugin {
    private static final String KEY="moci.wolf.armorWear";
    private static final int STENCIL_BIT=0x40;
    private final ShipAPI target;
    private final ArrayList<Chip> chips=new ArrayList<>();

    private static final class Chip {
        final WeaponAPI part;
        final int x,y;
        final Vector2f local;
        final E decal;
        final float size, scale;
        final E.o type;
        final boolean thermal;
        float severity,heat,heatTime,dentAge,dentFrom,dentTo;

        float dentSpan(){
            float t=dentAge/.10f;
            return dentFrom+(dentTo-dentFrom)*t*t*(3f-2f*t);
        }

        Chip(WeaponAPI part,int[] cell,Vector2f local,float cellSize,E.o type,float scale){
            this.scale=scale;
            this.part=part; this.x=cell[0]; this.y=cell[1]; this.local=local;
            this.type=type;
            thermal=type==E.o.Ô00000;
            decal=new E(type,1f,0f,0f,x,y,cellSize);
            size=scale*(thermal?decal.o00000(1f).getWidth()*1.18f:Math.min(32f,Math.max(11f,cellSize*1.85f)));
        }
    }

    private WolfArmorWear(ShipAPI target){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.target=target;
    }

    static float hit(CombatEngineAPI engine,ShipAPI pilot,ShipAPI ship,Vector2f point,Vector2f path,float damage,DamageType type){
        return hit(engine,pilot,ship,point,path,damage,type,false);
    }
    static float hit(CombatEngineAPI engine,ShipAPI pilot,ShipAPI ship,Vector2f point,Vector2f path,float damage,DamageType type,boolean structuralTear){
        var grid=ship.getArmorGrid();
        int[] cell=grid==null?null:grid.getCellAtLocation(point);
        float before=cell==null?0:grid.getArmorFraction(cell[0],cell[1]);
        float hp=ship.getHitpoints();
        WolfImpactResponse.meleeHit(engine,pilot,ship,point,path,damage,type,structuralTear);
        if(cell==null)return 0f;
        float loss=before-grid.getArmorFraction(cell[0],cell[1]);
        return mark(engine,ship,point,cell,loss,ship.getHitpoints()<hp);
    }

    static float mark(CombatEngineAPI engine,ShipAPI ship,Vector2f point,int[] cell,float fractionLost,boolean hullHit){
        if(cell==null || fractionLost<=0 && !hullHit)return 0;
        float loss=Math.max(0,fractionLost);
        float removed=Math.min(1f,loss+(hullHit?.25f:0f));
        if(!ship.isAlive())return removed;
        markAt(engine,ship,WolfClawSurface.at(ship,point),point,cell,removed,false);
        return removed;
    }

    static void markPart(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f point,float loss){
        if(ship.isAlive())markAt(engine,ship,part,point,new int[]{-1,-1},loss,false);
    }

    static void scorch(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f point,float impact,float applied){
        if(!ship.isAlive() || ship.getArmorGrid()==null || applied<=0 || impact<=0)return;
        // Armor absorbs much of the impact on heavy hulls. Actual damage sets
        // the scar depth, while the shell also deposits heat at the surface.
        float loss=Math.min(1f,applied/ship.getArmorGrid().getMaxArmorInCell());
        Chip burn=markAt(engine,ship,part,point,new int[]{-1,-1},loss,true);
        burn.heatTime=Math.min(1.35f,burn.heatTime+.55f+loss*.65f);
        burn.heat=Math.min(1f,burn.heat+(impact*1.65f+Math.min(applied,impact)*.65f)/102f);
    }

    private static Chip markAt(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f point,int[] cell,float loss,boolean thermal){
        return markAt(engine,ship,part,point,cell,loss,thermal,1f);
    }

    // Stock crack decals follow short radial branches with links between neighboring branches.
    static void hammer(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f point,
                       Vector2f swing,float power) {
        if(ship.getArmorGrid()==null || power<=0f)return;
        float strength=power/(power+75f);
        float angle=(float)Math.toDegrees(Math.atan2(swing.y,swing.x));
        int[] local={-1,-1};
        markAt(engine,ship,part,point,local,strength,false,.85f);
        int spokes=4+Math.round(2*strength);
        float spread=(6f+15f*strength)*Math.min(1f,ship.getCollisionRadius()/30f);
        Vector2f[] ring=new Vector2f[spokes];
        for(int i=0;i<spokes;i++) {
            float yaw=angle+360f*i/spokes+com.fs.starfarer.api.util.Misc.random.nextFloat()*14f-7f;
            float length=spread*(.78f+.22f*com.fs.starfarer.api.util.Misc.random.nextFloat());
            ring[i]=WolfGrip.rotate(.53f*length,0,yaw).translate(point.x,point.y);
            hammerCrack(engine,ship,part,ring[i],swing,strength,.54f);
            Vector2f tip=WolfGrip.rotate(length,0,yaw+(i%2==0?9f:-9f)).translate(point.x,point.y);
            hammerCrack(engine,ship,part,tip,swing,strength*.55f,.36f);
        }
        for(int i=0;i<spokes;i++){
            Vector2f mid=Vector2f.add(ring[i],ring[(i+1)%spokes],null);
            mid.scale(.5f);
            hammerCrack(engine,ship,part,mid,swing,strength*.45f,.35f);
        }
    }

    static WolfArmorPlate seat(CombatEngineAPI engine,ShipAPI ship,Vector2f face,Vector2f inward,float width,float depth){
        if(!ship.isAlive() || ship.getArmorGrid()==null || ship.isDoNotRenderSprite())return null;
        // The first collision can be on a transparent margin. Seat the impression on the
        // visible plate under the loaded face and keep its radius tied to the actual contact.
        float radius=Math.min(20f,Math.min(.53f*width,5f+.72f*depth));
        Vector2f center=new Vector2f(face);
        WeaponAPI part=WolfClawSurface.at(ship,center);
        if(part==null && !WolfClawSurface.supportsPalm(ship,center,inward,0f))return null;
        // An edge strike can cover empty space. Move the core only a few units
        // into the same plate, within the hammer footprint.
        Vector2f inside=new Vector2f(center).translate(.48f*radius*inward.x,.48f*radius*inward.y);
        if(WolfClawSurface.at(ship,inside)==part &&
                (part!=null?WolfClawSurface.covers(part,inside):WolfClawSurface.supportsPalm(ship,inside,inward,.25f*radius)))
            center.set(inside);
        SpriteAPI surface=part==null?ship.getSpriteAPI():part.getSprite();
        if(surface==null || surface.getTextureId()<=0 || surface.getWidth()<=0 || surface.getHeight()<=0)return null;
        WolfArmorPlate plate=new WolfArmorPlate(engine,ship,part,center,inward,radius);
        engine.addLayeredRenderingPlugin(plate).getLocation().set(center);
        return plate;
    }

    static void dent(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f center,float radius){
        float cellSpan=Math.min(32f,Math.max(11f,ship.getArmorGrid().getCellSize()*1.85f));
        Chip dent=markAt(engine,ship,part,center,new int[]{-1,-1},.94f,E.o.o00000,2.45f*radius/cellSpan);
        // A second blow on the same panel opens its existing impression from the
        // current visible size. The hammer footprint bounds how far it can spread.
        if(dent.dentTo==0f){
            dent.dentFrom=.50f*dent.size;
            dent.dentTo=dent.size;
        }else{
            dent.dentFrom=dent.dentSpan();
            float spread=Math.max(dent.dentTo,2.45f*radius)+.30f*radius;
            dent.dentTo=Math.max(dent.dentTo,Math.min(2.95f*radius,spread));
            dent.dentAge=0f;
        }
        dent.severity=.97f;
        dent.decal.Object(1f-dent.severity);
    }

    static void rub(CombatEngineAPI engine,ShipAPI ship,Vector2f point,Vector2f normal,float load){
        WeaponAPI part=WolfClawSurface.at(ship,point);
        hammerCrack(engine,ship,part,point,normal,.45f*load,.72f);
    }

    private static void hammerCrack(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f point,
                                    Vector2f swing,float severity,float scale) {
        if(part!=null ? WolfClawSurface.covers(part,point) : WolfClawSurface.supportsPalm(ship,point,swing,0f))
            markAt(engine,ship,part,point,new int[]{-1,-1},severity,false,scale);
    }

    private static Chip markAt(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f point,int[] cell,
                               float loss,boolean thermal,float scale){
        return markAt(engine,ship,part,point,cell,loss,thermal?E.o.Ô00000:E.o.Object,scale);
    }

    private static Chip markAt(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f point,int[] cell,
                               float loss,E.o type,float scale){
        var wear=(WolfArmorWear)ship.getCustomData().get(KEY);
        if(wear==null){
            wear=new WolfArmorWear(ship);
            ship.setCustomData(KEY,wear);
            engine.addLayeredRenderingPlugin(wear).getLocation().set(ship.getLocation());
        }
        var pivot=part==null?ship.getLocation():part.getLocation();
        float angle=part==null?ship.getFacing():part.getCurrAngle();
        Vector2f local=WolfGrip.rotate(point.x-pivot.x,point.y-pivot.y,-angle);
        Chip hit=null;
        for(Chip chip:wear.chips){
            if(chip.type==type && (chip.scale==scale || type==E.o.o00000) && chip.part==part && chip.x==cell[0] && chip.y==cell[1]
                    && Vector2f.sub(local,chip.local,null).lengthSquared()<25f*scale*scale){hit=chip;break;}
        }
        if(hit==null){
            hit=new Chip(part,cell,local,ship.getArmorGrid().getCellSize(),type,scale);
            if(wear.chips.size()==48)wear.chips.remove(0);
            wear.chips.add(hit);
        }
        hit.severity=Math.min(.94f,hit.severity+Math.min(.78f,.49f+loss));
        hit.decal.Object(1f-hit.severity);
        return hit;
    }

    @Override public void advance(float amount){
        entity.getLocation().set(target.getLocation());
        for(Chip chip:chips){
            if(chip.type==E.o.o00000)chip.dentAge=Math.min(.10f,chip.dentAge+amount);
            if(!chip.thermal)continue;
            chip.heatTime=Math.max(0f,chip.heatTime-amount);
            chip.heat=Math.max(0f,chip.heat-amount*(chip.heatTime>0f?.22f:.80f));
            chip.decal.o00000(amount*(chip.heatTime>0?.35f:1f),1f,null);
        }
        if(target.getHitpoints()>=target.getMaxHitpoints())
            chips.removeIf(c->c.x>=0 && target.getArmorGrid().getArmorFraction(c.x,c.y)>=.999f);
    }
    @Override public boolean isExpired(){return target.isExpired() || !target.isAlive();}
    @Override public float getRenderRadius(){return target.getCollisionRadius()+60f;}

    private static void mask(SpriteAPI sprite,Vector2f center,float angle){
        float previous=sprite.getAngle();
        try{
            sprite.setAngle(angle-90f);
            sprite.renderAtCenter(center.x,center.y);
        }finally{sprite.setAngle(previous);}
    }

    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        if(target.isDoNotRenderSprite() || target.isDoNotRender() || chips.isEmpty())return;
        glPushAttrib(GL_COLOR_BUFFER_BIT|GL_STENCIL_BUFFER_BIT|GL_ENABLE_BIT|GL_SCISSOR_BIT|GL_CURRENT_BIT|GL_TEXTURE_BIT);
        try{
            glEnable(GL_STENCIL_TEST);
            glEnable(GL_SCISSOR_TEST);
            for(Chip chip:chips)draw(chip,view);
        }finally{glPopAttrib();}
    }

    private void draw(Chip chip,ViewportAPI view){
        WeaponAPI part=chip.part;
        SpriteAPI surface=part==null?target.getSpriteAPI():part.getSprite();
        if(part!=null && (part.isPermanentlyDisabled() || target.getCustomData().containsKey("moci.wolf.lostMount."+part.getSlot().getId())))return;
        if(surface==null || surface.getWidth()<=0 || surface.getAlphaMult()<=0)return;
        Vector2f pivot=part==null?target.getLocation():part.getLocation();
        float angle=part==null?target.getFacing():part.getCurrAngle();
        Vector2f point=WolfGrip.rotate(chip.local.x,chip.local.y,angle).translate(pivot.x,pivot.y);
        if(!view.isNearViewport(point,chip.size))return;
        int x=(int)Math.floor(view.convertWorldXtoScreenX(point.x-chip.size));
        int y=(int)Math.floor(view.convertWorldYtoScreenY(point.y-chip.size));
        int w=(int)Math.ceil(view.convertWorldXtoScreenX(point.x+chip.size))-x;
        int h=(int)Math.ceil(view.convertWorldYtoScreenY(point.y+chip.size))-y;
        data.scripts.combat.Moci_DrivingView.chipScissor(x,y,w,h);
        glStencilMask(STENCIL_BIT);
        glClearStencil(0);
        glClear(GL_STENCIL_BUFFER_BIT);
        glColorMask(false,false,false,false);
        glEnable(GL_ALPHA_TEST); glAlphaFunc(GL_GREATER,.05f);
        glStencilFunc(GL_ALWAYS,STENCIL_BIT,STENCIL_BIT);
        glStencilOp(GL_KEEP,GL_KEEP,GL_REPLACE);
        mask(surface,pivot,angle);
        glStencilFunc(GL_ALWAYS,0,STENCIL_BIT);
        for(WeaponAPI cover:target.getAllWeapons()){
            if(cover==part || cover.getSprite()==null || cover.getSprite().getWidth()<=0 || cover.getSlot().isHidden())continue;
            if(part!=null && cover.getSlot().getRenderOrderMod()<=part.getSlot().getRenderOrderMod())continue;
            mask(cover.getSprite(),cover.getLocation(),cover.getCurrAngle());
        }
        glColorMask(true,true,true,true);
        glDisable(GL_ALPHA_TEST); glStencilMask(0);
        glStencilFunc(GL_EQUAL,STENCIL_BIT,STENCIL_BIT);
        glStencilOp(GL_KEEP,GL_KEEP,GL_KEEP);
        float alpha=view.getAlphaMult()*target.getCombinedAlphaMult();
        glPushMatrix();
        try{
            glTranslatef(point.x,point.y,0);
            glRotatef(angle,0,0,1);
            if(chip.thermal){
                glScalef(1.18f*chip.scale,1.18f*chip.scale,1f);
                chip.decal.Õ00000(alpha);
                if(chip.heat>0f){
                    Sprite glow=chip.decal.Ò00000(alpha);
                    java.awt.Color color=glow.getColor();
                    float opacity=glow.getAlphaMult();
                    try {
                        glow.setColor(new java.awt.Color(255,154,72));
                        glow.setAlphaMult(chip.heat*alpha);
                        glow.renderAtCenter(0,0);
                    }finally{glow.setColor(color);glow.setAlphaMult(opacity);}
                }
            }else{
                Sprite sprite=chip.decal.o00000(alpha);
                float span=(chip.type==E.o.o00000?chip.dentSpan():chip.size)*(.73f+.27f*chip.severity);
                sprite.setSize(span,span);
                sprite.renderAtCenter(0,0);
            }
        }finally{glPopMatrix();}
    }
}
