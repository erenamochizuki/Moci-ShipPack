package wolf;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;

/** Sliding contact of the starboard hammer with one ship's exposed armor. */
final class WolfHammerScrape {
    static final float DURATION=.46f;
    private static final float SPACING=9f;
    final ShipAPI target;
    private final Vector2f course;
    final Vector2f tangent=new Vector2f(), inward=new Vector2f();
    private final Vector2f previous=new Vector2f();
    float age, gap, distance;
    int probe=-1;
    private float sinceMark, lostTime;
    boolean released;

    // Put the target on the right and choose an exposed run of plating before the dash.
    // A capital's extreme corner can satisfy a point hit but only offer a few units of travel.
    record Lane(Vector2f anchor,float heading){
        Vector2f entry(ShipAPI ship){
            Vector2f p=WolfGrip.rotate(anchor.x,anchor.y,ship.getFacing());
            return p.translate(ship.getLocation().x,ship.getLocation().y);
        }
    }

    static Lane plan(ShipAPI ship,ShipAPI pilot){
        BoundsAPI bounds=ship.getExactBounds();
        if(bounds==null)return null;
        Vector2f center=ship.getLocation(),feet=pilot.getLocation();
        bounds.update(center,ship.getFacing());
        Lane best=null;
        float bestScore=-Float.MAX_VALUE;
        for(var edge:bounds.getSegments()){
            Vector2f a=edge.getP1(),b=edge.getP2();
            float dx=b.x-a.x,dy=b.y-a.y,len=(float)Math.hypot(dx,dy);
            if(len<28f)continue;
            float tx=dx/len,ty=dy/len,mx=.5f*(a.x+b.x),my=.5f*(a.y+b.y);
            float nx=-ty,ny=tx;
            Vector2f check=new Vector2f(mx+2f*nx,my+2f*ny);
            if(WolfAim.hullGapSquared(ship,check,0f,ship.getCollisionRadius())<.001f){
                tx=-tx;ty=-ty;nx=-nx;ny=-ny;
            }
            // Allow space for the chassis on the port side of the contact line.
            Vector2f outside=new Vector2f(mx+98f*nx,my+98f*ny);
            float room=(float)Math.sqrt(WolfAim.hullGapSquared(ship,outside,0f,ship.getCollisionRadius()));
            if(room<pilot.getCollisionRadius()*.74f)continue;
            float visible=(feet.x-mx)*nx+(feet.y-my)*ny;
            if(visible< -18f)continue;
            float x=mx-.29f*len*tx-8f*nx,y=my-.29f*len*ty-8f*ny;
            float runup=(float)Math.hypot(x+112f*nx-115f*tx-feet.x,y+112f*ny-115f*ty-feet.y);
            float score=Math.min(len,165f)+.35f*Math.min(105f,room)-.13f*runup;
            if(score<=bestScore)continue;
            bestScore=score;
            best=new Lane(WolfGrip.rotate(x-center.x,y-center.y,-ship.getFacing()),
                    (float)Math.toDegrees(Math.atan2(ty,tx))-ship.getFacing());
        }
        return best;
    }

    WolfHammerScrape(ShipAPI target, Vector2f point, Vector2f forward){
        this.target=target;
        course=new Vector2f(forward);tangent.set(forward);
        Vector2f edge=new Vector2f();
        if (!edgeAt(point,edge)) {released=true;return;}
        previous.set(toLocal(point));
    }

    private Vector2f toLocal(Vector2f p){
        Vector2f c=target.getLocation();
        return WolfGrip.rotate(p.x-c.x,p.y-c.y,-target.getFacing());
    }

    // Follow the actual plate at the belly, including the target's rotation.
    private boolean edgeAt(Vector2f head,Vector2f edge){
        BoundsAPI bounds=target.getExactBounds();
        if(bounds==null)return false;
        bounds.update(target.getLocation(),target.getFacing());
        float best=Float.POSITIVE_INFINITY,tx=0f,ty=0f;
        for(BoundsAPI.SegmentAPI segment:bounds.getSegments()){
            Vector2f a=segment.getP1(),b=segment.getP2();
            float x=b.x-a.x,y=b.y-a.y,len=x*x+y*y;
            if(len<.001f)continue;
            float f=Math.max(0f,Math.min(1f,((head.x-a.x)*x+(head.y-a.y)*y)/len));
            float px=a.x+f*x,py=a.y+f*y;
            float ds=(head.x-px)*(head.x-px)+(head.y-py)*(head.y-py);
            if(ds>=best)continue;
            best=ds;edge.set(px,py);tx=x;ty=y;
        }
        if(!Float.isFinite(best))return false;
        float inv=1f/(float)Math.hypot(tx,ty);
        tx*=inv;ty*=inv;
        float nx=-ty,ny=tx;
        // Test the local solid side; this also works on concave armor outlines.
        if(!inside(new Vector2f(edge.x+nx,edge.y+ny))){nx=-nx;ny=-ny;}
        inward.set(nx,ny);
        float along=tx*course.x+ty*course.y;
        if((Math.abs(along)<.12f?tx*tangent.x+ty*tangent.y:along)<0f){tx=-tx;ty=-ty;}
        tangent.set(tx,ty);
        gap=(head.x-edge.x)*nx+(head.y-edge.y)*ny;
        edge.translate(nx*2f,ny*2f);
        return true;
    }

    boolean inside(Vector2f point){
        float dx=point.x-target.getLocation().x,dy=point.y-target.getLocation().y;
        return WolfAim.hullGapSquared(target,point,dx*dx+dy*dy,target.getCollisionRadius())<.001f;
    }

    float steer(ShipAPI pilot,Vector2f wanted){
        float lateral=Math.max(-205f,Math.min(110f,12f*(6f-gap)));
        float speed=Math.min(380f,pilot.getMaxSpeed()*.78f);
        wanted.set(target.getVelocity().x+tangent.x*speed+inward.x*lateral,
                   target.getVelocity().y+tangent.y*speed+inward.y*lateral);
        Vector2f feet=pilot.getLocation(),center=target.getLocation();
        float clearance=(float)Math.sqrt(WolfAim.hullGapSquared(target,feet,Vector2f.sub(feet,center,null).lengthSquared(),target.getCollisionRadius()));
        float safety=pilot.getCollisionRadius()+14f;
        if(clearance<safety){
            Vector2f port=new Vector2f(-course.y,course.x);
            float push=Math.min(230f,10f*(safety-clearance));
            wanted.translate(port.x*push,port.y*push);
        }
        // Never drive the feet in reverse into the next facet. Let the face leave
        // the corner while the pilot continues along the original side of the hull.
        float floor=115f-Vector2f.dot(wanted,course)+Vector2f.dot(target.getVelocity(),course);
        if(floor>0f)wanted.translate(floor*course.x,floor*course.y);
        Vector2f velocity=pilot.getVelocity();
        float vx=.72f*velocity.x+.28f*wanted.x,vy=.72f*velocity.y+.28f*wanted.y;
        return (float)Math.toDegrees(Math.atan2(vy,vx));
    }

    void advance(CombatEngineAPI engine, ShipAPI pilot, Vector2f head,boolean onPlate,boolean movedProbe,float dt){
        age+=dt;
        Vector2f edge=new Vector2f();
        if(!target.isAlive() || target.isPhased() || !engine.isEntityInPlay(target) || !edgeAt(head,edge)){
            released=true;return;
        }
        ShieldAPI shield=target.getShield();
        if(shield!=null && shield.isOn() && shield.isWithinArc(edge) &&
                Vector2f.sub(edge,shield.getLocation(),null).lengthSquared()<=shield.getRadius()*shield.getRadius()){
            released=true;return;
        }
        Vector2f local=toLocal(head);
        if(movedProbe)previous.set(local);
        float dx=local.x-previous.x,dy=local.y-previous.y;
        float travel=(float)Math.hypot(dx,dy);
        if(!onPlate || travel>30f){
            // Never bridge an air gap or connect two disjoint sections of plating.
            lostTime+=dt;sinceMark=0f;
        }else{
            lostTime=0f;
            for(float at=SPACING-sinceMark;at<=travel;at+=SPACING){
                float u=at/travel;
                Vector2f p=WolfGrip.rotate(previous.x+dx*u,previous.y+dy*u,target.getFacing());
                p.translate(target.getLocation().x,target.getLocation().y);
                if(!inside(p))continue;
                engine.applyDamage(target,p,SPACING*24f,DamageType.HIGH_EXPLOSIVE,0f,false,false,pilot);
                WolfArmorWear.rub(engine,target,p,inward,1f);
                float eject=(float)Math.toDegrees(Math.atan2(-tangent.y,-tangent.x));
                WolfGripEffects.metalBurst(engine,p,target.getVelocity(),eject,3);
            }
            sinceMark=(sinceMark+travel)%SPACING;
            distance+=travel;
        }
        previous.set(local);
        released=age>=DURATION || lostTime>.075f;
    }
}
