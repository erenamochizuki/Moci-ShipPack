package xi.arsenal;

import data.scripts.weapons.units.Moci_MsRifleProfile;

import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

/** Original-canvas hand and support marks. Arm pivots remain the native slot centres. */
public record RifleBraceProfile(String id,float width,float height,
        float gunGripX,float gunGripY,float supportX,float supportY,
        float rightPalmX,float rightPalmY,float leftPalmX,float leftPalmY) {
    public static final RifleBraceProfile XI=new RifleBraceProfile("xi-rifle",102,360,
            49,134,28,94,49,134,55,140);
    public static final RifleBraceProfile PENELOPE=new RifleBraceProfile("penelope-rifle",56,260,
            26,128,16,68,26,128,29,128);
    public static final RifleBraceProfile HINU=new RifleBraceProfile("hinu-large-rifle",52,260,
            38,83,23,78,38,83,30,65);
    public static final RifleBraceProfile ZETA=new RifleBraceProfile("zeta-small-rifle",48,206,
            25,78,18,77,25,78,23,78);
    public static RifleBraceProfile forWeapon(WeaponAPI gun){
        if(gun==null)return null;
        if(BeamRiflePalette.XI_WEAPON.equals(gun.getId()))return XI;
        if(BeamRiflePalette.PENELOPE_WEAPON.equals(gun.getId()))return PENELOPE;
        if(ZetaRifleModes.BURST.equals(gun.getId()))return ZETA;
        if(Moci_MsRifleProfile.hiNuRig(gun.getShip()) && (HiNuGripAnchors.RIFLE.weaponId().equals(gun.getId()) || HiNuGripAnchors.BAZOOKA.weaponId().equals(gun.getId())))return HINU;
        return null;
    }
    public boolean scaledRig(){return this==ZETA||this==HINU;}
    /** Common forward shift of both arm groups while bracing. */
    public float sharedForward(){return this==ZETA?6:this==HINU?3:0;}
    /** Lateral offset of the rifle line used for head clearance. */
    public float gunLineLeft(){return this==ZETA?1:-6;}
    public Vector2f rightLocal(SpriteAPI sprite){
        if(this==HINU&&sprite.getWidth()>100)return onCanvas(sprite,208,540,116,223,sprite.getCenterX(),sprite.getCenterY());
        return local(sprite,rightPalmX,rightPalmY,sprite.getCenterX(),sprite.getCenterY());
    }
    public Vector2f leftLocal(SpriteAPI sprite){return this==HINU?onCanvas(sprite,90,204,leftPalmX,leftPalmY,sprite.getCenterX(),sprite.getCenterY()):local(sprite,leftPalmX,leftPalmY,sprite.getCenterX(),sprite.getCenterY());}
    /** Forward/left point relative to actual sprite rotation centre. */
    public Vector2f local(SpriteAPI sprite,float x,float y,float centerX,float centerY){
        return onCanvas(sprite,width,height,x,y,centerX,centerY);
    }
    private static Vector2f onCanvas(SpriteAPI sprite,float width,float height,float x,float y,float centerX,float centerY){
        float cx=centerX<0?sprite.getWidth()/2:centerX,cy=centerY<0?sprite.getHeight()/2:centerY;
        return new Vector2f((height-y)*sprite.getHeight()/height-cy,cx-x*sprite.getWidth()/width);
    }
}
