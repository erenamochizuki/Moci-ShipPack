package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import org.json.*;
import org.lwjgl.util.vector.Vector2f;

/** One removable mount and its original artwork, from contact through the closing fist. */
final class WolfPartGrip {
    private static final String LOST = "moci.wolf.lostMount.";
    final int select, crush, hand;
    final float[][] palms;
    final float[] angles;
    private final int throwStart, throwFrame;
    private final float frameSeconds;
    private final float[][] throwPalms;
    private final float[] throwAngles;
    private WolfGripEffects discharge;
    private WolfGripEffects.PalmWake wake;
    private boolean large;
    static final float WHOLE_ARM_SECONDS=3.5f;
    float chargeSeconds(){
        if(selected==null)return 1.5f;
        return switch(selected.role){
            case SHOULDER -> WHOLE_ARM_SECONDS;
            case ARM -> 2.5f;
            case HEAD -> 2f;
            case EQUIPMENT -> .45f;
            default -> 1.5f;
        };
    }
    void aim(ShipAPI target,Vector2f cursor){
        if(target==null)return;
        assembly=new WolfMounts(target);
        selected=assembly.mobileSuit?assembly.randomSuitPart():assembly.underCursor(cursor);
    }
    boolean large(){return large;}
    boolean selected(){return selected!=null;}
    private record Piece(SpriteAPI sprite, int texture, float dx,float dy,float yaw){
        void draw(float x,float y,float angle,float alpha){
            Vector2f shift=WolfGrip.rotate(dx,dy,angle);
            sprite.setAngle(angle+yaw); sprite.setAlphaMult(alpha);
            org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,texture);
            sprite.renderAtCenterNoBind(x+shift.x,y+shift.y);
        }
    }
    private final Vector2f breakPoint=new Vector2f();
    Vector2f breakPoint(){return breakPoint;}
    private float captureX,captureY,captureYaw;
    private WolfMounts assembly;
    private WolfMounts.Mount selected;
    private boolean searched, held;
    private final List<Piece> layers = new ArrayList<>();
    private float rotation;
    private float detachTick;

    WolfPartGrip(JSONObject config,float frameSeconds) throws JSONException {
        this.frameSeconds=frameSeconds;
        select=config.getInt("selectFrame"); crush=config.getInt("crushFrame"); hand=config.getInt("hand");
        throwStart=config.getInt("throwStart"); throwFrame=config.getInt("throwFrame");
        JSONArray alternative=config.getJSONArray("throwPalm");
        throwPalms=new float[alternative.length()][2];throwAngles=new float[alternative.length()];
        for(int i=0;i<alternative.length();i++){
            for(int a=0;a<2;a++)throwPalms[i][a]=(float)alternative.getJSONArray(i).getDouble(a);
            throwAngles[i]=(float)config.getJSONArray("throwAngles").getDouble(i);
        }
        JSONArray points=config.getJSONArray("palm"), rotations=config.getJSONArray("angles");
        palms=new float[points.length()][2]; angles=new float[points.length()];
        for(int i=0;i<palms.length;i++){
            JSONArray p=points.getJSONArray(i);
            palms[i][0]=(float)p.getDouble(0); palms[i][1]=(float)p.getDouble(1);
            angles[i]=(float)rotations.getDouble(i);
        }
    }

    void reset(){searched=false;held=false;large=false;discharge=null;wake=null;assembly=null;selected=null;layers.clear();}

    void sweepSmoke(float tick, CombatEngineAPI engine, ShipAPI pilot, float facing) {
        if (!(engine instanceof com.fs.starfarer.combat.CombatEngine combat) || engine.isPaused()) return;
        if (wake == null) wake = new WolfGripEffects.PalmWake(combat);
        wake.advance(palm(tick,facing,pilot),pilot.getLocation(),pilot.getVelocity(),engine.getElapsedInLastFrame());
    }

    Vector2f destination(ShipAPI target,int lock,float facing,ShipAPI pilot){
        if(!searched){
            if(assembly==null)assembly=new WolfMounts(target);
            if(selected==null || !selected.selectable()){
                Vector2f pick=palm(lock,facing,pilot);
                selected=assembly.mobileSuit?assembly.randomSuitPart():assembly.nearest(target,pick);
            }
            searched=true;
            if(selected!=null)large=assembly.subtree(selected).stream().anyMatch(m ->
                m.module!=null || (m.structural() && m.role!=WolfMounts.Role.HEAD) || m.weapon.getSize()!=WeaponAPI.WeaponSize.SMALL);
        }
        if(selected==null || !selected.active())return null;
        Vector2f palmOffset=WolfGrip.rotate(palms[lock][0],palms[lock][1],facing-90f);
        return Vector2f.sub(selected.position(),palmOffset,null);
    }

    void charge(CombatEngineAPI engine,ShipAPI pilot,float progress){
        if(selected==null || !selected.active())return;
        if(discharge==null)discharge=new WolfGripEffects(engine,selected,assembly.dischargeSurface(selected));
        discharge.charge(pilot,Math.min(1f,progress),chargeSeconds());
    }

    private void copyLayer(String path,SpriteAPI source){
        if(path==null || path.isEmpty() || source==null)return;
        SpriteAPI copy=Global.getSettings().getSprite(path);
        if(copy==null || source.getTextureId()==0 || source.getWidth()<=0 || source.getHeight()<=0 || source.getAlphaMult()==0)return;
        copy.setSize(source.getWidth(),source.getHeight());
        copy.setCenter(source.getCenterX(),source.getCenterY());
        copy.setTexX(source.getTexX()); copy.setTexY(source.getTexY());
        copy.setTexWidth(source.getTexWidth());copy.setTexHeight(source.getTexHeight());
        layers.add(new Piece(copy,source.getTextureId(),captureX,captureY,captureYaw));
    }
    private static void lose(ShipAPI target,WeaponAPI w){
        target.setCustomData(LOST+w.getSlot().getId(),Boolean.TRUE);
        w.disable(true);
        w.setForceDisabled(true);
        w.setForceNoFireOneFrame(true);
        target.removeWeaponFromGroups(w);
        hideLostWeapon(w);
    }
    private static void hideLostWeapon(WeaponAPI w){
        for(SpriteAPI sprite:new SpriteAPI[]{w.getSprite(),w.getBarrelSpriteAPI(),w.getUnderSpriteAPI(),w.getGlowSpriteAPI()})
            if(sprite!=null)sprite.setSize(0f,0f);
    }

    private void captureWeapon(WeaponAPI w){
        boolean turret=w.getSlot().isTurret();
        var spec=w.getSpec();
        String base=turret?spec.getTurretSpriteName():spec.getHardpointSpriteName();
        String barrel=null;
        if(spec instanceof ProjectileWeaponSpecAPI projectile)
            barrel=turret?projectile.getTurretGunSpriteName():projectile.getHardpointGunSpriteName();
        copyLayer(turret?spec.getTurretUnderSpriteName():spec.getHardpointUnderSpriteName(),w.getUnderSpriteAPI());
        if(w.isRenderBarrelBelow())copyLayer(barrel,w.getBarrelSpriteAPI());
        copyLayer(base,w.getSprite());
        if(!w.isRenderBarrelBelow())copyLayer(barrel,w.getBarrelSpriteAPI());
    }

    boolean detach(CombatEngineAPI engine,float tick,float facing,ShipAPI pilot){
        if(selected==null || !selected.active())return false;
        ShipAPI targetHull=selected.owner;
        List<WolfMounts.Mount> parts=assembly.subtree(selected);
        Vector2f origin=selected.position();
        breakPoint.set(origin);
        float baseAngle=selected.angle();
        for(WolfMounts.Mount m:parts){
            if(m.module!=null && !engine.isEntityInPlay(m.module))return false;
            Vector2f delta=Vector2f.sub(m.position(),origin,null);
            Vector2f local=WolfGrip.rotate(delta.x,delta.y,-baseAngle);
            captureX=local.x;captureY=local.y;captureYaw=m.angle()-baseAngle;
            if(m.module!=null)copyLayer(m.module.getHullSpec().getSpriteName(),m.module.getSpriteAPI());
            else captureWeapon(m.weapon);
        }
        if(layers.isEmpty())return false;
        rotation=baseAngle-palmAngle(Math.min((int)tick,angles.length-1))-facing+90;
        WolfGripEffects.contactGlow(engine,targetHull,origin);
        charge(engine,pilot,1f);
        Collections.reverse(parts);
        for(WolfMounts.Mount m:parts){
            if(m.weapon!=null)lose(m.owner,m.weapon);
            else{
                m.owner.setCustomData(LOST+m.id,Boolean.TRUE);
                // This module leaves intact in the claw. A zero-HP kill also starts
                // the engine's ship-death explosion at its old socket.
                m.module.setDoNotRender(true);
                engine.removeEntity(m.module);
            }
        }
        // Some articulated mounts replace their sprite or restore its size after each sim tick.
        var removed=parts.stream().filter(m->m.weapon!=null && m.owner==targetHull).map(m->m.weapon).toList();
        if(!removed.isEmpty()){
            var hidden=new BaseCombatLayeredRenderingPlugin(CombatEngineLayers.BELOW_SHIPS_LAYER){
                public float getRenderRadius(){return targetHull.getCollisionRadius()+250;}
                public boolean isExpired(){return !engine.isEntityInPlay(targetHull);}
                public void advance(float dt){entity.getLocation().set(targetHull.getLocation());}
                public void render(CombatEngineLayers l,ViewportAPI view){for(var weapon:removed)hideLostWeapon(weapon);}
            };
            engine.addLayeredRenderingPlugin(hidden).getLocation().set(targetHull.getLocation());
        }
        detachTick=tick;
        WolfSound.PIERCE.play(pilot);
        held=true;
        return true;
    }

    private float palmAngle(int frame){return large && frame>=throwStart ? throwAngles[frame-throwStart] : angles[frame];}
    private float[] palmAt(int frame){return large && frame>=throwStart ? throwPalms[frame-throwStart] : palms[frame];}
    private Vector2f palm(float tick,float facing,ShipAPI pilot){
        int i=Math.min((int)tick,palms.length-1), j=Math.min(i+1,palms.length-1);
        float blend=tick-i;float[] a=palmAt(i),b=palmAt(j);
        Vector2f p=WolfGrip.rotate(a[0]+blend*(b[0]-a[0]),a[1]+blend*(b[1]-a[1]),facing-90);
        return Vector2f.add(p,pilot.getLocation(),p);
    }
    private float orientation(float tick,float facing){
        int i=Math.min((int)tick,angles.length-1),j=Math.min(i+1,angles.length-1);
        return rotation+palmAngle(i)+((palmAngle(j)-palmAngle(i)+540f)%360f-180f)*(tick-i)+facing-90;
    }
    void render(float tick,float facing,ShipAPI pilot,float alpha,WolfClawBlur blur){
        if(!held)return;
        Vector2f p=palm(tick,facing,pilot);
        float angle=orientation(tick,facing);
        float heldTime=(tick-detachTick)*frameSeconds;
        for(Piece piece:layers){
            Vector2f shift=WolfGrip.rotate(piece.dx,piece.dy,angle);
            if(!blur.drawCarried(piece.sprite,piece.texture,hand,p.x+shift.x,p.y+shift.y,angle+piece.yaw,alpha,heldTime))
                piece.draw(p.x,p.y,angle,alpha);
        }
    }
    void advance(float tick,CombatEngineAPI engine,ShipAPI pilot,float facing){
        if(!held || tick<(large ? throwFrame : crush))return;
        if(large){
            Vector2f p=palm(throwFrame,facing,pilot);
            Vector2f velocityCopy=Vector2f.sub(palm(throwFrame+1,facing,pilot),palm(throwFrame-1,facing,pilot),null);
            velocityCopy.scale(.5f/frameSeconds);
            Vector2f.add(velocityCopy,pilot.getVelocity(),velocityCopy);
            var pieces=List.copyOf(layers);
            final float start=orientation(throwFrame,facing);
            float turn=orientation(throwFrame+1,facing)-orientation(throwFrame-1,facing);
            final float spin=((turn+540f)%360f-180f)*.5f/frameSeconds;
            var debris=new BaseCombatLayeredRenderingPlugin(CombatEngineLayers.BELOW_SHIPS_LAYER){
                float age;
                public float getRenderRadius(){return 300;}
                public boolean isExpired(){return age>=2.0f;}
                public void advance(float dt){if(engine.isPaused())return;age+=dt;entity.getLocation().translate(velocityCopy.x*dt,velocityCopy.y*dt);}
                public void render(CombatEngineLayers layer,ViewportAPI view){
                    float alpha=Math.min(1f,Math.max(0,(2-age)/.35f));
                    for(Piece piece:pieces)piece.draw(entity.getLocation().x,entity.getLocation().y,start+spin*age,alpha);
                }
            };
            engine.addLayeredRenderingPlugin(debris).getLocation().set(p);
        }else{
            Vector2f p=palm(crush,facing,pilot);
            float outward=facing+(hand==0?85f:-85f);
            WolfGripEffects.metalBurst(engine,p,pilot.getVelocity(),outward,5);
        }
        held=false;layers.clear();
    }
}
