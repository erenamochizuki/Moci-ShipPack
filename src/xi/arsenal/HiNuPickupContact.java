package xi.arsenal;

import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

/** Omnidirectional, continuous collection volume. Never changes an entity. */
public final class HiNuPickupContact {
    private HiNuPickupContact(){}
    // The authored ordinary HiNu collision radius, plus a small grazing allowance.
    public static final float BODY_RADIUS=80, GRAZE_ALLOWANCE=16;
    public record Hit(float fraction,float clearance){}
    public static Hit sweep(WeaponAPI held,Vector2f shipBefore,Vector2f shipNow,
                            Vector2f gunBefore,Vector2f gunNow,float spriteAngle){
        HiNuGripAnchors.Profile profile=HiNuGripAnchors.profile(held);SpriteAPI sprite=HiNuGripAnchors.nativePart(held);
        boolean rifle=profile==HiNuGripAnchors.RIFLE;
        float minX=rifle?22:18,maxX=rifle?46:45,minY=rifle?2:3,maxY=rifle?118:143;
        float middle=(minX+maxX)*.5f;
        Vector2f a=HiNuGripAnchors.pixelToWorld(sprite,52,260,middle,minY,new Vector2f(),spriteAngle);
        Vector2f b=HiNuGripAnchors.pixelToWorld(sprite,52,260,middle,maxY,new Vector2f(),spriteAngle);
        Vector2f start=Vector2f.sub(shipBefore,gunBefore,null),end=Vector2f.sub(shipNow,gunNow,null);
        float radius=BODY_RADIUS+GRAZE_ALLOWANCE+(maxX-minX)*sprite.getWidth()/52*.5f;
        float lo=0,hi=1;
        // Distance to a segment is convex along the relative travel segment.
        for(int k=0;k<32;k++){float x=lo+(hi-lo)*.382f,y=lo+(hi-lo)*.618f;
            if(distance(start,end,a,b,x)<distance(start,end,a,b,y))hi=y;else lo=x;}
        float u=(lo+hi)*.5f,d=distance(start,end,a,b,u);
        if(distance(start,end,a,b,0)<d){u=0;d=distance(start,end,a,b,0);}
        if(distance(start,end,a,b,1)<d){u=1;d=distance(start,end,a,b,1);}
        if(d>radius+.001f)return null;
        if(distance(start,end,a,b,0)<=radius)return new Hit(0,d-radius);
        lo=0;hi=u;
        for(int k=0;k<24;k++){float mid=(lo+hi)*.5f;if(distance(start,end,a,b,mid)<=radius)hi=mid;else lo=mid;}
        return new Hit(hi,d-radius);
    }
    private static float distance(Vector2f s,Vector2f e,Vector2f a,Vector2f b,float t){
        float x=s.x+(e.x-s.x)*t,y=s.y+(e.y-s.y)*t,dx=b.x-a.x,dy=b.y-a.y;
        float den=dx*dx+dy*dy,u=den<.0001f?0:Math.max(0,Math.min(1,((x-a.x)*dx+(y-a.y)*dy)/den));
        return (float)Math.hypot(x-a.x-dx*u,y-a.y-dy*u);
    }
}
