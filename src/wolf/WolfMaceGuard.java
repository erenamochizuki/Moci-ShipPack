package wolf;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;

/** The Wolf braces the visible steel across its front. Local +Y runs from butt to tip. */
final class WolfMaceGuard {
    private final float halfLength,halfWidth;
    private static final float DETONATE_INCIDENCE=.55f;
    private static final String CONDITION="moci.wolf.maceCondition";

    private static final class Condition {
        float armor=6000f,integrity=24000f;
        void absorb(DamagingProjectileAPI shot,float incidence){
            float load=Math.max(0f,shot.getDamageAmount())*(.30f+.70f*incidence);
            DamageType type=shot.getDamageType();
            float armorMult=type==null?1f:type.getArmorMult();
            if(armor>0f && load>0f && armorMult>0f){
                float effective=load*armorMult;
                float wear=effective*Math.max(.15f,effective/(armor+effective));
                float spent=Math.min(armor,wear);
                armor-=spent;
                load=(wear-spent)/armorMult;
            }
            integrity=Math.max(0f,integrity-load*(type==null?1f:type.getHullMult()));
        }
    }

    static boolean broken(ShipAPI ship){
        Object state=ship.getCustomData().get(CONDITION);
        return state instanceof Condition c && c.integrity<=0f;
    }

    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final WolfClawStrike pose;
    private final Condition condition;
    private Vector2f origin;
    private float yaw,age;
    private boolean releasing;
    private final java.util.ArrayList<DamagingProjectileAPI> candidates=new java.util.ArrayList<>();

    WolfMaceGuard(CombatEngineAPI engine,ShipAPI ship,WolfClawStrike pose){
        this.engine=engine;this.ship=ship;this.pose=pose;
        halfLength=pose.shaftHalfLength();halfWidth=pose.shaftHalfWidth();
        Object existing=ship.getCustomData().get(CONDITION);
        condition=existing instanceof Condition c?c:new Condition();
        if(existing!=condition)ship.setCustomData(CONDITION,condition);
        pose.maceGuardPose(0f,0f);
        origin=pose.throwPoint(false);yaw=pose.throwAngle();
    }
    boolean releasing(){return releasing;}
    void release(){releasing=true;}

    boolean advance(float dt,WolfParry parry,boolean counterQueued){
        if(condition.integrity<=0f)return false;
        float duration=pose.cycleDuration();
        float before=age;
        age=releasing?Math.max(0f,age-1.65f*dt*(counterQueued?WolfLimitRelease.linkRate(ship):1f)):Math.min(duration,age+dt);
        pose.maceGuardPose(age,dt);
        Vector2f end=pose.throwPoint(false);
        float endYaw=pose.throwAngle();
        if(!releasing && age>=duration){
            // On the first braced tick exclude the remaining fraction of the raise.
            float active=Math.min(dt,Math.max(0f,before+dt-duration));
            if(active>0f){
                float f=active/dt,angle=(float)Math.IEEEremainder(endYaw-yaw,360);
                Vector2f shift=Vector2f.sub(end,origin,null);
                origin.translate(shift.x*(1f-f),shift.y*(1f-f));shift.scale(f);
                yaw+=angle*(1f-f);
                intercept(dt-active,active,shift,angle*f,end,parry);
            }
        }
        origin=end;yaw=endYaw;
        if(engine.getPlayerShip()==ship)engine.maintainStatusForPlayerShip(CONDITION,null,"横锤架防",
                "锤甲 "+(int)Math.ceil(condition.armor)+"  耐久 "+(int)Math.ceil(condition.integrity),false);
        return condition.integrity>0f && (!releasing || age>0f);
    }

    private void intercept(float lead,float dt,Vector2f shift,float turn,Vector2f end,WolfParry parry){
        var nearby=engine.getAllObjectGrid().getCheckIterator(end,840,840);
        candidates.clear();
        while(nearby.hasNext()){
            if(nearby.next() instanceof DamagingProjectileAPI shot && parry.eligible(shot))candidates.add(shot);
        }
        for(var shot:candidates){
            if(condition.integrity<=0f)break;
            if(!engine.isEntityInPlay(shot) || !parry.eligible(shot))continue;
            Contact hit=contact(shot,lead,dt,shift,turn);
            if(hit==null)continue;
            Vector2f incoming=Vector2f.sub(shot.getVelocity(),hit.surface,null);
            float speed=incoming.length();
            if(speed<1f)continue;
            float normalSpeed=-Vector2f.dot(incoming,hit.normal);
            if(normalSpeed<0){hit.normal.negate();normalSpeed=-normalSpeed;}
            float incidence=Math.min(1f,normalSpeed/speed);
            condition.absorb(shot,incidence);
            if(shot instanceof MissileAPI missile && incidence>=DETONATE_INCIDENCE){
                // Native removal is deferred. Retire the missile collider before placing its blast.
                missile.setCollisionClass(CollisionClass.NONE);
                missile.getLocation().set(hit.point);
                WolfSound.DEFLECT.at(ship,hit.point);
                DamagingProjectileAPI blast=missile.explode();
                if(blast!=null && blast.getExplosionSpecIfExplosion()!=null)blast.addDamagedAlready(ship);
                else if(blast==null)engine.spawnExplosion(hit.point,hit.surface,new java.awt.Color(255,161,72,210),
                        Math.min(62f,20f+missile.getCollisionRadius()*2f),.22f);
                if(engine.isEntityInPlay(missile))engine.removeEntity(missile);
                continue;
            }
            Vector2f out=new Vector2f(incoming);
            if(shot instanceof MissileAPI){
                // Skim along the contacting face with a small outward separation.
                out.translate(normalSpeed*hit.normal.x,normalSpeed*hit.normal.y);
                out.scale(.9f);
                out.translate(.14f*speed*hit.normal.x,.14f*speed*hit.normal.y);
            }else{
                out.translate(2f*normalSpeed*hit.normal.x,2f*normalSpeed*hit.normal.y);
                out.scale(.88f);
            }
            out.translate(hit.surface.x-ship.getVelocity().x,hit.surface.y-ship.getVelocity().y);
            float bearing=(float)Math.toDegrees(Math.atan2(out.y,out.x));
            parry.brush(shot,hit.center,bearing,0f,out.length());
            parry.contactSparks(hit.point,bearing);
        }
    }

    private record Contact(Vector2f center,Vector2f point,Vector2f normal,Vector2f surface){}

    private Contact contact(DamagingProjectileAPI shot,float lead,float dt,Vector2f shift,float turn){
        Vector2f v=shot.getVelocity(),start=new Vector2f(shot.getLocation()).translate(lead*v.x,lead*v.y);
        float x=start.x-origin.x,y=start.y-origin.y,dx=v.x*dt-shift.x,dy=v.y*dt-shift.y;
        float near=Math.max(0f,Math.min(1f,-(x*dx+y*dy)/Math.max(.001f,dx*dx+dy*dy)));
        float radius=Math.max(1f,shot.getCollisionRadius());
        if(!(shot instanceof MissileAPI))radius=Math.min(6f,radius);
        float nearestX = x + near * dx, nearestY = y + near * dy;
        float reach = halfLength + halfWidth + radius;
        if (nearestX * nearestX + nearestY * nearestY > reach * reach) return null;
        float radians=(float)Math.toRadians(turn);
        int steps=Math.max(1,(int)Math.ceil((Math.hypot(dx,dy)+Math.abs(radians)*halfLength) * .5f));
        double invSteps = 1.0 / steps;
        for(int i=0;i<=steps;i++){
            float t = (float)(i * invSteps);
            double a=Math.toRadians(yaw+turn*t);
            float c=(float)Math.cos(a),s=(float)Math.sin(a),rx=x+t*dx,ry=y+t*dy;
            float across=rx*c+ry*s,along=ry*c-rx*s;
            if(Math.abs(along)>halfLength+radius || Math.abs(across)>halfWidth+radius ||
                    !pose.shaftContains(across,along,radius))continue;
            Vector2f edge=pose.shaftSurface(across,along);
            float du=edge.x-across,dw=edge.y-along;
            if(du*du+dw*dw>radius*radius+.01f && !pose.shaftContains(across,along,.05f))continue;
            Vector2f center=new Vector2f(start).translate(dt*t*v.x,dt*t*v.y);
            Vector2f point=new Vector2f(center).translate(c*du-s*dw,s*du+c*dw);
            Vector2f hull=WolfClawSurface.hullOrShield(ship,start,point);
            if(hull!=null && Vector2f.sub(point,hull,null).lengthSquared()>radius*radius)return null;
            // Smooth the normal over a few opaque texels at tips and bevels.
            // The same contour supplies the normals for both hammer shapes.
            Vector2f n=new Vector2f(1f,0f);
            {
                float nx=0,ny=0,probe=4.5f;
                for(int k=0;k<24;k++){
                    double ray=k*(Math.PI/12);
                    float u=(float)Math.cos(ray),w=(float)Math.sin(ray);
                    if(pose.shaftContains(edge.x+probe*u,edge.y+probe*w,.75f)){nx-=u;ny-=w;}
                }
                if(nx*nx+ny*ny>1f){n.set(nx,ny);n.normalise();}
            }
            Vector2f normal=new Vector2f(c*n.x-s*n.y,s*n.x+c*n.y);
            Vector2f surface=new Vector2f((shift.x-radians*ry)/dt,(shift.y+radians*rx)/dt);
            return new Contact(center,point,normal,surface);
        }
        return null;
    }
}
