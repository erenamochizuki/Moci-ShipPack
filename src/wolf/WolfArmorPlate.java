package wolf;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.util.vector.Vector2f;
import java.awt.Color;
import static org.lwjgl.opengl.GL11.*;

/** A small patch of the struck surface buckles in place, breaks, then travels in world space. */
final class WolfArmorPlate extends BaseCombatLayeredRenderingPlugin {
    private static final float LIFE=.50f;
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final WeaponAPI part;
    private final Vector2f socket,center=new Vector2f(),velocity=new Vector2f();
    private final float localAngle, radius;
    private final int texture;
    private final Color tint;
    private final Piece[] pieces;
    private float flight,angle,compression,peak,unloaded,opening,localImpulse;
    private boolean cracked,separated,pressed=true;

    void bear(Vector2f point,float depth,float impulseFraction){
        if(!covers(point))return;
        localImpulse+=impulseFraction;
        peak=Math.max(peak,depth);
        if(depth>=.42f*peak)pressed=true;
    }

    boolean covers(Vector2f point){
        float dx=point.x-center.x,dy=point.y-center.y;
        return !separated && (cracked || unloaded<.10f) && dx*dx+dy*dy<=2.25f*radius*radius;
    }

    Vector2f crack(){
        if(separated || unloaded>=.09f || peak<.12f)return null;
        // The folded material stays in its original socket while the hammer slides onward.
        Vector2f crease=WolfGrip.rotate(socket.x,socket.y,facing());
        crease.translate(pivot().x,pivot().y);
        WolfArmorWear.dent(engine,ship,part,crease,radius);
        cracked=true;
        pressed=true;
        return crease;
    }

    private record Vertex(float x,float y,float u,float v){}
    private record Piece(Vertex[] face,float cx,float cy,float dx,float dy,float spin){}

    WolfArmorPlate(CombatEngineAPI engine,ShipAPI ship,WeaponAPI part,Vector2f contact,Vector2f inward,float radius){
        super(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        this.engine=engine;this.ship=ship;this.part=part;this.radius=radius;
        SpriteAPI sprite=part==null?ship.getSpriteAPI():part.getSprite();
        texture=sprite.getTextureId();tint=sprite.getColor();
        float facing=facing();
        socket=WolfGrip.rotate(contact.x-pivot().x,contact.y-pivot().y,-facing);
        angle=(float)Math.toDegrees(Math.atan2(inward.y,inward.x));
        localAngle=angle-facing;
        center.set(contact);velocity.set(ship.getVelocity());

        // Partition one patch of painted armor. Shared edges start at identical UVs.
        float seam=(Misc.random.nextFloat()-.5f)*.32f;
        float[][] rim={{-.78f,-.45f},{-.15f,-.86f},{.64f,-.51f},{.89f,.05f},
                {.45f,.70f},{-.30f,.82f},{-.90f,.24f},{seam,.04f}};
        Vertex[] vertices=new Vertex[rim.length];
        for(int i=0;i<rim.length;i++){
            float x=radius*rim[i][0],y=radius*rim[i][1];
            Vector2f q=WolfGrip.rotate(x,y,angle).translate(contact.x-pivot().x,contact.y-pivot().y);
            q=WolfGrip.rotate(q.x,q.y,90f-facing);
            float w=sprite.getWidth(),h=sprite.getHeight();
            float u=(q.x+(sprite.getCenterX()<0?w*.5f:sprite.getCenterX()))/w;
            float v=(q.y+(sprite.getCenterY()<0?h*.5f:sprite.getCenterY()))/h;
            // Keep edge fragments inside their own texture when the mount uses an atlas.
            u=Math.max(0f,Math.min(1f,u));v=Math.max(0f,Math.min(1f,v));
            vertices[i]=new Vertex(x,y,sprite.getTexX()+u*sprite.getTexWidth(),sprite.getTexY()+v*sprite.getTexHeight());
        }
        pieces=new Piece[]{piece(vertices,new int[]{7,0,1,2},-48f,-82f,-190f),
                piece(vertices,new int[]{7,2,3,4},-73f,18f,134f),
                piece(vertices,new int[]{7,4,5,6,0},-44f,67f,-102f)};
    }

    private Piece piece(Vertex[] all,int[] indices,float dx,float dy,float spin){
        Vertex[] face=new Vertex[indices.length];float x=0f,y=0f;
        for(int i=0;i<face.length;i++){face[i]=all[indices[i]];x+=face[i].x;y+=face[i].y;}
        float scatter=.85f+.30f*Misc.random.nextFloat();
        return new Piece(face,x/face.length,y/face.length,dx*scatter,dy*scatter,spin*scatter);
    }
    private Vector2f pivot(){return part==null?ship.getLocation():part.getLocation();}
    private float facing(){return part==null?ship.getFacing():part.getCurrAngle();}
    @Override public void advance(float dt){
        if(dt<=0f)return;
        if(cracked)opening+=(1f-opening)*(1f-(float)Math.exp(-dt/.032f));
        if(!separated){
            float lastUnloaded=unloaded;
            unloaded=pressed?0f:unloaded+dt;
            pressed=false;
            float depth=cracked || unloaded<.025f ? peak : 0f;
            compression+=(depth-compression)*(1f-(float)Math.exp(-dt/(depth>compression?.016f:.030f)));
            center.set(WolfGrip.rotate(socket.x,socket.y,facing()).translate(pivot().x,pivot().y));
            angle=facing()+localAngle;
            // A yielding target may carry the plate off the head before it tears.
            // Keep the smaller impression at the original contact after the load comes off.
            if(!cracked && (peak>=.19f || localImpulse>=.055f) && lastUnloaded<.10f && unloaded>=.10f && ship.isAlive() && !ship.isPhased())
                WolfArmorWear.dent(engine,ship,part,center,radius*(.46f+.30f*peak));
            Vector2f r=Vector2f.sub(center,ship.getLocation(),null);
            float omega=(float)Math.toRadians(ship.getAngularVelocity());
            velocity.set(ship.getVelocity().x-omega*r.y,ship.getVelocity().y+omega*r.x);
            separated=cracked && (unloaded>=.045f || !ship.isAlive() || ship.isPhased());
        }else{
            center.translate(velocity.x*dt,velocity.y*dt);
            flight+=dt;
        }
        entity.getLocation().set(center);
    }
    @Override public boolean isExpired(){return flight>=LIFE || ship.isExpired() || (!cracked && unloaded>=.13f);}
    @Override public float getRenderRadius(){return radius+75f;}
    @Override public void render(CombatEngineLayers layer,ViewportAPI view){
        if(!view.isNearViewport(center,getRenderRadius()) || ship.isDoNotRender() || ship.isPhased())return;
        float alpha=ship.getCombinedAlphaMult()*view.getAlphaMult()*Math.min(1f,(LIFE-flight)/.18f);
        if(alpha<=0f)return;
        // The crack exposes the dent underneath while the plate is still loaded.
        // After release only the permanent portion of the bend travels with the chip.
        float squash=compression*(.48f+.52f*(float)Math.exp(-flight/.060f));
        float ejection=.85f+.65f*peak;
        glPushAttrib(GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_ENABLE_BIT|GL_TEXTURE_BIT);
        glPushMatrix();
        try{
            glTranslatef(center.x,center.y,0f);glRotatef(angle,0f,0f,1f);
            glEnable(GL_TEXTURE_2D);glBindTexture(GL_TEXTURE_2D,texture);glEnable(GL_BLEND);
            glDisable(GL_CULL_FACE);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
            for(Piece p:pieces){
                glPushMatrix();
                float gap=.14f*radius*opening*compression;
                glTranslatef(p.cx+p.dx*flight*ejection+gap*p.cx/radius,
                        p.cy+p.dy*flight*ejection+gap*p.cy/radius,0f);
                glRotatef(p.spin*flight,0f,0f,1f);
                float fold=(float)Math.cos(flight*p.spin*.033f);
                glScalef(fold,1f,1f);
                // The facets share one sinking seam. Their outer edges stay bolted
                // to the hull until separation, so the paint visibly folds in place.
                float facet=Math.max(-1f,Math.min(1f,p.cx/radius));
                float shade=(.58f+.42f*Math.abs(fold))*(1f-squash*(.26f+.44f*facet));
                glColor4f(shade*tint.getRed()/255f,shade*tint.getGreen()/255f,shade*tint.getBlue()/255f,alpha*tint.getAlpha()/255f);
                glBegin(GL_TRIANGLE_FAN);
                for(Vertex v:p.face){
                    float inset=v==p.face[0] ? .57f*radius*squash : 0f;
                    glTexCoord2f(v.u,v.v);
                    glVertex2f(v.x+inset-p.cx,v.y-p.cy);
                }
                glEnd();glPopMatrix();
            }
        }finally{glPopMatrix();glPopAttrib();}
    }
}
