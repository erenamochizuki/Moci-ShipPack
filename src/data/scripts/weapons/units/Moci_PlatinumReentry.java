package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.render.Moci_ShaderManager;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL13.*;

final class Moci_PlatinumReentry extends BaseCombatLayeredRenderingPlugin {
    private final ShipAPI ship;
    private final Moci_PlatinumSilhouette silhouette;
    private WeaponAPI leftShoulder,rightShoulder;
    // Centers of the outer seven opaque columns of each left shoulder frame,
    // measured in the original 66 x 40 art (top-left origin). The right is mirrored.
    private static final float[] SHOULDER_X={6.65f,5.98f,5.70f,6.73f};
    private static final float[] SHOULDER_Y={24.71f,21.57f,21.88f,16.22f};
    private final float[] banks=new float[4];
    private float heat, time, flowX, flowY;
    private int program=-1, heatId, timeId, incidentId, alphaId, phaseId, banksId;

    Moci_PlatinumReentry(ShipAPI ship,Moci_PlatinumSilhouette silhouette) {
        super(CombatEngineLayers.ABOVE_PARTICLES_LOWER);
        this.ship=ship;this.silhouette=silhouette;
        for(WeaponAPI weapon:ship.getAllWeapons()){
            if(weapon.getSlot()==null)continue;
            if("SHOULDER_L".equals(weapon.getSlot().getId()))leftShoulder=weapon;
            if("SHOULDER_R".equals(weapon.getSlot().getId()))rightShoulder=weapon;
        }
    }

    private void bank(WeaponAPI w,int index,float c,float s){
        if(w==null){banks[index]=0;banks[index+1]=index==0?48:-48;return;}
        int frame=Math.min(3,w.getAnimation().getFrame());
        float px=SHOULDER_X[frame]+.5f;
        if(index!=0)px=66-px;
        var sprite=w.getSprite();
        px=px*sprite.getWidth()/66-sprite.getCenterX();
        float py=(39.5f-SHOULDER_Y[frame])*sprite.getHeight()/40-sprite.getCenterY();
        double a=Math.toRadians(w.getCurrAngle()-ship.getFacing()-90);
        float wx=w.getLocation().x-ship.getLocation().x,wy=w.getLocation().y-ship.getLocation().y;
        banks[index]=c*wx+s*wy+(float)(px*Math.cos(a)-py*Math.sin(a));
        banks[index+1]=c*wy-s*wx+(float)(px*Math.sin(a)+py*Math.cos(a));
    }

    @Override public void advance(float dt) {
        entity.getLocation().set(ship.getLocation());
        if(dt<=0 || Global.getCombatEngine().isPaused())return;
        silhouette.invalidate();
        float vx=ship.getVelocity().x, vy=ship.getVelocity().y;
        float speed=(float)Math.hypot(vx,vy);

        Moci_PlatinumJump.Transit t=Moci_PlatinumJump.state(ship);
        float demand=0;
        if(t!=null && t.driving)demand=t.emerged?0:Math.min(1,speed/650);
        heat+=(demand-heat)*(float)-Math.expm1(-dt/(demand>heat?.085f:.19f));
        if(speed>4){flowX=vx/speed;flowY=vy/speed;}
        time+=dt;
    }
    @Override public boolean isExpired(){return !ship.isAlive() || !Global.getCombatEngine().isEntityInPlay(ship);}
    @Override public float getRenderRadius(){return 700;}
    @Override public void render(CombatEngineLayers layer,ViewportAPI viewport){
        if(heat<.008f || isExpired() || ship.isPhased() || !Global.getCombatEngine().isAwareOf(0,ship))return;
        if(program<0){
            String path="graphics/fx/platinum_reentry/shield";
            program=Moci_ShaderManager.getInstance().createShader(path+".vert",path+".frag","Moci_PlatinumReentry");
            if(program!=0){
                heatId=glGetUniformLocation(program,"heat");timeId=glGetUniformLocation(program,"time");
                banksId=glGetUniformLocation(program,"banks");
                phaseId=glGetUniformLocation(program,"phase");
                incidentId=glGetUniformLocation(program,"incident");alphaId=glGetUniformLocation(program,"visibility");
            }
        }
        if(program==0)return;
        double angle=Math.toRadians(ship.getFacing());
        float c=(float)Math.cos(angle),s=(float)Math.sin(angle);
        Moci_PlatinumJump.Transit t=Moci_PlatinumJump.state(ship);
        if(t==null || t.singularity || t.frost>=0 || t.wipe>=1)return;
        int mask=silhouette.texture();
        int unit=glGetInteger(GL_ACTIVE_TEXTURE);
        int previous=glGetInteger(GL_CURRENT_PROGRAM);
        glPushAttrib(GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT|GL_TEXTURE_BIT);
        glPushMatrix();
        try{
            glTranslatef(ship.getLocation().x,ship.getLocation().y,0);
            glRotatef(ship.getFacing(),0,0,1);
            glDisable(GL_CULL_FACE);glDisable(GL_ALPHA_TEST);glEnable(GL_BLEND);glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,mask);
            glUseProgram(program);glUniform4f(phaseId,t.wipe,t.dissolveSeed,t.phaseRear,t.phaseNose);glUniform1f(heatId,heat);glUniform1f(timeId,time);
            bank(leftShoulder,0,c,s);bank(rightShoulder,2,c,s);
            glUniform4f(banksId,banks[0],banks[1],banks[2],banks[3]);
            glUniform2f(incidentId,c*flowX+s*flowY,-s*flowX+c*flowY);
            glUniform1f(alphaId,ship.getCombinedAlphaMult()*viewport.getAlphaMult());
            glBegin(GL_QUADS);
            vertex(-585,-365);vertex(256,-365);vertex(256,365);vertex(-585,365);
            glEnd();
        }finally{glUseProgram(previous);glPopMatrix();glPopAttrib();glActiveTexture(unit);}
    }
    private static void vertex(float x,float y){glTexCoord2f(x,y);glVertex2f(x,y);}
}
