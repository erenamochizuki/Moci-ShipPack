package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/** Owned, shootable accessory. Native physics owns translation after birth.
 * Its centered hull sprite is the original gun PNG; the installed gun/ammo stay on the mother. */
public final class ThrownHandWeapon implements AutoCloseable {
    public static final String KEY="xi.arsenal.thrown.hand.weapon";
    public static final float LAUNCH_SPEED=700,IMPACT_DAMAGE=60;
    private final CombatEngineAPI engine;private final ShipAPI source,entity;private final WeaponAPI held;
    private final float facing,halfLength,radius;private final Vector2f pivotOffset,previous;
    private final Map<ShipAPI,Vector2f> targetPositions=new IdentityHashMap<>();
    private final Set<ShipAPI> hit=Collections.newSetFromMap(new IdentityHashMap<>());
    private final ArmamentDecoy decoy;private float age;private boolean clearedOwner,closed,collected,destroyed;
    private int impacts;private float settledDamage;private Map<String,Object> lastDecoy=Map.of();
    public record Condition(float structure,float[][] armor){
        public Condition { armor=copy(armor); }
        @Override public float[][] armor(){return copy(armor);}
        private static float[][] copy(float[][] source){if(source==null)return new float[0][];float[][] result=new float[source.length][];for(int i=0;i<source.length;i++)result[i]=source[i].clone();return result;}
    }
    public ThrownHandWeapon(CombatEngineAPI engine,ShipAPI source,WeaponAPI held,Vector2f gunPivot,float spriteAngle,Vector2f aim,Condition condition){
        this.engine=engine;this.source=source;this.held=held;facing=spriteAngle+90;
        boolean rifle=HiNuGripAnchors.profile(held)==HiNuGripAnchors.RIFLE;
        float x=rifle?34:31.5f,y=rifle?60:73;
        halfLength=rifle?55:67;radius=rifle?12:13.5f;
        SpriteAPI sprite=HiNuGripAnchors.nativePart(held);
        Vector2f center=HiNuGripAnchors.pixelToWorld(sprite,52,260,x,y,gunPivot,spriteAngle);
        pivotOffset=BimanualRifleKinematics.rotate(Vector2f.sub(center,gunPivot,null),-facing);
        String hull=rifle?"Moci_RX_93_v2_thrown_rifle":"Moci_RX_93_v2_thrown_bazooka";
        ShipVariantAPI variant=Global.getSettings().createEmptyVariant(hull+"_accessory",Global.getSettings().getHullSpec(hull));
        // Existing Moci discarded-launcher/funnel accessory factory, not a deployed fleet member.
        entity=Objects.requireNonNull(engine.createFXDrone(variant),"Native thrown weapon factory failed");
        entity.setOwner(source.getOwner());entity.setAlly(source.isAlly());entity.setDrone(true);entity.setHullSize(ShipAPI.HullSize.FIGHTER);
        entity.setShipAI(null);entity.setCollisionClass(CollisionClass.FIGHTER);entity.setCurrentCR(1);
        entity.setRenderEngines(false);entity.setInvalidTransferCommandTarget(true);entity.setForceHideFFOverlay(true);
        if(condition!=null){entity.setHitpoints(Math.min(entity.getMaxHitpoints(),condition.structure()));if(entity.getArmorGrid()!=null){float[][] saved=condition.armor(),grid=entity.getArmorGrid().getGrid();for(int i=0;i<Math.min(saved.length,grid.length);i++)for(int j=0;j<Math.min(saved[i].length,grid[i].length);j++)entity.getArmorGrid().setArmorValue(i,j,Math.min(grid[i][j],saved[i][j]));}}
        entity.setFacing(facing);entity.setAngularVelocity(0);entity.getLocation().set(center);
        entity.getSpriteAPI().setCenter(x,260-y);
        Vector2f direction=aim==null?BimanualRifleKinematics.rotate(new Vector2f(1,0),source.getFacing()):Vector2f.sub(aim,gunPivot,null);
        if(direction.lengthSquared()<1)direction=BimanualRifleKinematics.rotate(new Vector2f(1,0),source.getFacing());else direction.normalise();
        entity.getVelocity().set(source.getVelocity());entity.getVelocity().translate(direction.x*LAUNCH_SPEED,direction.y*LAUNCH_SPEED);
        entity.setCustomData(KEY,this);entity.setCustomData(KEY+".source",source);engine.addEntity(entity);previous=new Vector2f(center);
        decoy=new ArmamentDecoy(engine,source,entity);
    }
    public ShipAPI entity(){return entity;}
    public Condition condition(){return new Condition(entity.getHitpoints(),entity.getArmorGrid()==null?null:entity.getArmorGrid().getGrid());}
    public boolean alive(){return !closed&&!destroyed&&entity.isAlive()&&!entity.isHulk()&&!entity.wasRemoved()&&entity.getHitpoints()>0&&LiveBattle.inPlay(engine,entity);}
    public boolean readyForPickup(){return alive()&&clearedOwner&&age>=.25f;}
    public boolean destroyed(){return destroyed;}
    public Vector2f gunPivot(){return Vector2f.sub(entity.getLocation(),BimanualRifleKinematics.rotate(pivotOffset,facing),null);}
    public Vector2f velocity(){return new Vector2f(entity.getVelocity());}
    public void advance(float dt){
        if(closed||engine.isPaused())return;
        if(!alive()){destroyed=true;lastDecoy=decoy.status();close();return;}
        age+=dt;entity.setAngularVelocity(0);entity.setFacing(facing);
        Vector2f now=new Vector2f(entity.getLocation());
        if(Vector2f.sub(now,source.getLocation(),null).length()>HiNuPickupContact.BODY_RADIUS+HiNuPickupContact.GRAZE_ALLOWANCE+entity.getCollisionRadius()+6)clearedOwner=true;
        if(age>=.6f&&Vector2f.sub(entity.getVelocity(),source.getVelocity(),null).length()<140)clearedOwner=true;
        if(age<=1.25f&&entity.getVelocity().length()>100)for(ShipAPI target:engine.getShips()){
            if(target==entity||target==source||target.getOwner()==source.getOwner()||!target.isAlive()||target.isHulk()||target.isPhased()||target.getCollisionClass()==CollisionClass.NONE)continue;
            ShipAPI root=target.getParentStation()==null?target:target.getParentStation();Vector2f old=targetPositions.put(target,new Vector2f(target.getLocation()));if(hit.contains(root))continue;
            Vector2f before=new Vector2f(previous);if(old!=null)Vector2f.add(before,Vector2f.sub(target.getLocation(),old,null),before);
            Vector2f contact=ThrownWeaponCollision.contact(before,now,facing,halfLength,radius,target);
            if(contact==null)continue;hit.add(root);float hull=target.getHitpoints(),armor=armor(target);
            engine.applyDamage(target,contact,IMPACT_DAMAGE,DamageType.KINETIC,0,false,false,source);
            settledDamage+=Math.max(0,hull-target.getHitpoints())+Math.max(0,armor-armor(target));impacts++;
            entity.getVelocity().scale(.25f);break;
        }
        previous.set(now);entity.getVelocity().scale((float)Math.exp(-(age<1?2.2f:.3f)*dt));
        decoy.advance(dt);lastDecoy=decoy.status();
    }
    private static float armor(ShipAPI target){if(target.getArmorGrid()==null)return 0;float total=0;for(float[] row:target.getArmorGrid().getGrid())for(float a:row)total+=a;return total;}
    public void collect(){if(!alive())throw new IllegalStateException("Destroyed weapon cannot be collected");collected=true;lastDecoy=decoy.status();close();}
    public Map<String,Object> status(){Map<String,Object> result=new LinkedHashMap<>();result.put("alive",alive());result.put("destroyed",destroyed);result.put("collected",collected);result.put("age",age);result.put("clearedOwner",clearedOwner);result.put("pickupReady",readyForPickup());result.put("structure",entity.getHitpoints());result.put("maxStructure",entity.getMaxHitpoints());result.put("speed",entity.getVelocity().length());result.put("facing",entity.getFacing());result.put("impacts",impacts);result.put("nativeImpactDamage",settledDamage);result.put("decoy",closed?lastDecoy:decoy.status());result.put("nativeHull",entity.getHullSpec().getHullId());result.put("positionWrites",1);return Collections.unmodifiableMap(result);}
    @Override public void close(){if(closed)return;decoy.close();lastDecoy=decoy.status();closed=true;entity.setDoNotRender(true);if(LiveBattle.inPlay(engine,entity))engine.removeEntity(entity);}
}
