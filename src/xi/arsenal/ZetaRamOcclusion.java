package xi.arsenal;

import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.util.EnumSet;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Vector2f;

/** Draw the native WR backpack below ships while its physical nose occupies a target hull. */
final class ZetaRamOcclusion extends BaseCombatLayeredRenderingPlugin implements AutoCloseable {
    private final ShipAPI ship;
    private final ZetaShieldRam ram;
    private final ZetaOverdriveStats overdrive;
    private final CombatEntityAPI anchor;
    private SpriteAPI hidden;
    private Color originalTint, hiddenTint;
    private float originalAlpha;
    private boolean closed;

    ZetaRamOcclusion(CombatEngineAPI engine,ShipAPI ship,ZetaShieldRam ram,ZetaOverdriveStats overdrive){
        this.ship=ship;
        this.ram=ram;
        this.overdrive=overdrive;
        anchor=engine.addLayeredRenderingPlugin(this);
        anchor.getLocation().set(ship.getLocation());
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers(){return EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER);}
    @Override public float getRenderRadius(){return 260f;}
    @Override public boolean isExpired(){return closed||!ship.isAlive()||ship.isHulk()||ship.wasRemoved();}
    @Override public void advance(float amount){
        finishFrame();
        if(!isExpired())anchor.getLocation().set(ship.getLocation());
    }

    @Override public void render(CombatEngineLayers layer,ViewportAPI viewport){
        finishFrame();
        if(isExpired()||ram.embeddedTarget()==null||ship.isDoNotRender()||ship.isDoNotRenderWeapons())return;
        for(WeaponAPI weapon:ship.getAllWeapons()){
            if(weapon.getSlot()==null||!"BACKPACK".equals(weapon.getSlot().getId())
                    ||!"Moci_MSZ_006_backpack".equals(weapon.getId())
                    ||weapon.getAnimation()==null||weapon.getAnimation().getFrame()!=11)continue;
            SpriteAPI sprite=weapon.getSprite();
            if(sprite!=null&&sprite.getAlphaMult()>0&&sprite.getColor()!=null&&sprite.getColor().getAlpha()>0){
                draw(weapon,sprite,viewport);
                hideNativePass(sprite);
            }
            return;
        }
    }

    private void draw(WeaponAPI weapon,SpriteAPI sprite,ViewportAPI viewport){
        Vector2f position=weapon.getLocation();
        Vector2f offset=ship.getRenderOffset();
        float x=position.x+(offset==null?0:offset.x);
        float y=position.y+(offset==null?0:offset.y);
        float angle=weapon.getCurrAngle()-90f;
        float savedAngle=sprite.getAngle(),savedAlpha=sprite.getAlphaMult();
        int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),texture=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try{
            GL20.glUseProgram(0);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            sprite.setAngle(angle);
            sprite.setAlphaMult(savedAlpha*ship.getCombinedAlphaMult()*viewport.getAlphaMult());
            sprite.renderAtCenter(x,y);
        }finally{
            sprite.setAngle(savedAngle);
            sprite.setAlphaMult(savedAlpha);
            GL11.glPopAttrib();
            GL20.glUseProgram(program);
            GL13.glActiveTexture(texture);
        }
        overdrive.renderLoweredBackpack(sprite,x,y,angle,viewport);
    }

    private void hideNativePass(SpriteAPI sprite){
        hidden=sprite;
        originalAlpha=sprite.getAlphaMult();
        originalTint=sprite.getColor();
        hiddenTint=new Color(originalTint.getRed(),originalTint.getGreen(),originalTint.getBlue(),0);
        sprite.setColor(hiddenTint);
        sprite.setAlphaMult(0);
    }

    void finishFrame(){
        if(hidden==null)return;
        if(hiddenTint.equals(hidden.getColor()))hidden.setColor(originalTint);
        if(hidden.getAlphaMult()==0)hidden.setAlphaMult(originalAlpha);
        hidden=null;
        originalTint=hiddenTint=null;
    }

    @Override public void close(){finishFrame();closed=true;}
}
