package xi.arsenal;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.settings.OoOO;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/** Left shield ownership, rigid forearm guard, physical throwing and contact-only recovery. */
public final class HiNuShieldCombat implements AutoCloseable {
 public static final String KEY="xi.arsenal.hinu.shield",BOOST=KEY+".rush";
 public enum State{ATTACHED,RAISING,GUARD,LOWERING,THROWING,FLOATING,RETURNING,LOST,CLOSED}
 private final CombatEngineAPI engine;private final ShipAPI ship,shield;private final WeaponAPI right,left,held;private final HiNuHandCannon owner;
 private final AutoCloseable port;private final Set<ShipAPI> hits=Collections.newSetFromMap(new IdentityHashMap<>());private final Map<ShipAPI,Vector2f> positions=new IdentityHashMap<>();private final List<Map<String,Object>> history=new ArrayList<>();
 static boolean isShield(ShipAPI parent,ShipAPI module){
  return module.getParentStation()==parent && module.getStationSlot()!=null
      && "SHIELD_L".equals(module.getStationSlot().getId()) && module.getHullSpec()!=null
      && "Moci_RX_93_v2_shield".equals(module.getHullSpec().getHullId());
 }
 private WeaponGroupAPI poseGroup;
 private State state=State.ATTACHED;private HiNuUnarmedPose pose;private GunLink gun;private ThrownHiNuShield thrown;
 private float age,blend,leftRest,rightRest,returnAngle;private Vector2f aim,previousShield,returnLocal;private int throwsMade,pickups;private boolean closed,detached;
 public HiNuShieldCombat(CombatEngineAPI engine,ShipAPI ship,WeaponAPI right,WeaponAPI held,HiNuHandCannon owner){this.engine=engine;this.ship=ship;this.right=right;this.held=held;this.owner=owner;left=slot("ARM_L");shield=ship.getChildModulesCopy().stream().filter(m->isShield(ship,m)).findFirst().orElse(null);ship.setCustomData(KEY+".owner",this);engine.addLayeredRenderingPlugin(new LateSync());port=ArmamentThrowApi.bind(ship,ArmamentThrowApi.Slot.LEFT_SHIELD,new ArmamentThrowApi.Port(){public boolean available(){return canThrow();}public ArmamentThrowApi.Result request(Vector2f aim){return requestThrow(aim);}public Map<String,Object> status(){return HiNuShieldCombat.this.status();}});}
 private WeaponAPI slot(String name){return ship.getAllWeapons().stream().filter(w->w.getSlot()!=null&&name.equals(w.getSlot().getId())).findFirst().orElse(null);}
 public static boolean applyHeld(WeaponAPI weapon){Object o=weapon.getShip().getCustomData().get(KEY+".owner");if(o instanceof HiNuShieldCombat c&&c.pose!=null&&c.gun!=null&&weapon==c.held){c.gun.apply();return true;}return false;}
 static boolean shieldOffArm(ShipAPI ship) {
  Object owner = ship.getCustomData().get(KEY + ".owner");
  return owner instanceof HiNuShieldCombat combat && (combat.detached || combat.state == State.RETURNING);
 }
 public boolean attached(){return shield!=null&&!detached&&shield.isAlive()&&!shield.isHulk()&&LiveBattle.inPlay(engine,shield);}
 public boolean ownsPose(){return pose!=null;}
 public boolean canThrow(){return !closed&&attached()&&(state==State.ATTACHED||state==State.GUARD)&&owner.shieldActionAllowed()&&!ship.isPhased();}
 public boolean canGuard(){return state==State.GUARD||state==State.RAISING||!closed&&state==State.ATTACHED&&attached()&&owner.shieldActionAllowed()&&!ship.isPhased();}
 private boolean beginPose(){owner.prepareShieldAction();if(HiNuUnarmedPose.instance(ship)!=null||!RifleFiringPose.blockedReason(ship).isEmpty())return false;rightRest=BimanualRifleKinematics.shortest(ship.getFacing(),right.getCurrAngle());leftRest=BimanualRifleKinematics.shortest(ship.getFacing(),left.getCurrAngle());poseGroup=ship.getSelectedGroupAPI();pose=new HiNuUnarmedPose(ship,right,held,ship.getFacing());gun=owner.holdsHandGun()&&held!=null?new GunLink():null;ship.setCustomData("xi.arsenal.pose.blockRifle",true);ship.setCustomData("xi.arsenal.pose.blockShield",true);return true;}
 public boolean toggleGuard(){if(state==State.GUARD||state==State.RAISING){state=State.LOWERING;age=0;return true;}if(!canGuard()||!beginPose())return false;state=State.RAISING;age=0;blend=0;hits.clear();positions.clear();previousShield=centre(shield);return true;}
 public ArmamentThrowApi.Result requestThrow(Vector2f target){if(!canThrow())return new ArmamentThrowApi.Result(false,"左盾未在手或动作占用");if(pose==null&&!beginPose())return new ArmamentThrowApi.Result(false,"等待当前动作结束");aim=target==null?null:new Vector2f(target);state=State.THROWING;age=0;hits.clear();return new ArmamentThrowApi.Result(true,"向准星掷出盾牌");}
 private static float curve(float t){t=Math.max(0,Math.min(1,t));return t*t*t*(10+t*(-15+6*t));}
 private static Vector2f rot(Vector2f p,float a){return BimanualRifleKinematics.rotate(p,a);}
 private static Vector2f centre(ShipAPI s){return Vector2f.add(s.getLocation(),rot(new Vector2f(21,0),s.getFacing()),null);}
 public void advance(float dt){if(closed||engine.isPaused())return;age+=dt;
  if(thrown!=null&&state==State.FLOATING){thrown.advance(dt);if(thrown.destroyed()){state=State.LOST;age=0;}else if(thrown.touchesSource()&&owner.shieldActionAllowed()&&beginPose()){returnLocal=rot(Vector2f.sub(thrown.entity().getLocation(),ship.getLocation(),null),-ship.getFacing());returnAngle=BimanualRifleKinematics.shortest(ship.getFacing(),thrown.entity().getFacing());thrown.collectInto(shield);shield.setDoNotRender(false);engine.addEntity(shield);detached=false;state=State.RETURNING;age=0;pickups++;blend=0;}}
  if(pose!=null&&(poseGroup!=ship.getSelectedGroupAPI()||!owner.shieldControlAllowed()||ship.isPhased()||!attached()&&state!=State.THROWING))cancelPose();
  if(state==State.ATTACHED&&!attached())state=State.LOST;
  switch(state){case RAISING->{blend=curve(age/.38f);applyPose();if(age>=.38f){state=State.GUARD;age=0;}}
   case GUARD->{blend=1;applyPose();boolean w=ship.getEngineController().isAccelerating();if(w){ship.getMutableStats().getMaxSpeed().modifyMult(BOOST,2.2f);ship.getMutableStats().getAcceleration().modifyMult(BOOST,3.2f);ram();}else clearBoost();}
   case LOWERING->{blend=1-curve(age/.3f);applyPose();clearBoost();if(age>=.3f){finishPose();state=State.ATTACHED;age=0;}}
   case THROWING->{clearBoost();float t=curve(age/.46f);pose.external(-24*(float)Math.sin(Math.PI*t),rightRest*(1-t),leftRest+(48-leftRest)*t,t);if(gun!=null)gun.apply();if(age>=.46f){thrown=new ThrownHiNuShield(engine,ship,shield,aim);shield.setDoNotRender(true);engine.removeEntity(shield);detached=true;throwsMade++;finishPose();state=State.FLOATING;age=0;}}
   case RETURNING->{float t=curve(age/.42f);blend=(float)Math.sin(Math.PI*t);applyPose();if(age>=.42f){finishPose();state=State.ATTACHED;age=0;}}
   default->clearBoost();}
  ship.setCustomData(KEY,status());
 }
 public void applyPose(){if(pose==null)return;if(state==State.THROWING){pose.applyAll();if(gun!=null)gun.apply();return;}pose.external(-22*blend,rightRest*(1-blend),leftRest+(-54-leftRest)*blend,blend);if(gun!=null)gun.apply();if(state==State.RETURNING&&returnLocal!=null){float t=curve(age/.42f);Vector2f endpoint=new Vector2f(shield.getLocation()),start=Vector2f.add(ship.getLocation(),rot(returnLocal,ship.getFacing()),null);Vector2f location=new Vector2f(start.x+(endpoint.x-start.x)*t,start.y+(endpoint.y-start.y)*t);float target=shield.getFacing(),angle=ship.getFacing()+returnAngle+BimanualRifleKinematics.shortest(ship.getFacing()+returnAngle,target)*t;shield.getLocation().set(location);shield.setFacing(angle);shield.ensureClonedStationSlotSpec();Vector2f socket=Vector2f.add(location,rot(shield.getModuleOffset(),angle),null);shield.getStationSlot().getLocation().set(rot(Vector2f.sub(socket,ship.getLocation(),null),-ship.getFacing()));shield.getStationSlot().setAngle(BimanualRifleKinematics.shortest(ship.getFacing(),angle));}}
 private void ram(){Vector2f now=centre(shield),before=previousShield==null?now:previousShield;for(ShipAPI t:engine.getShips()){if(t==ship||t==shield||t.getOwner()==ship.getOwner()||!t.isAlive()||t.isHulk()||t.isPhased()||t.getCollisionClass()==CollisionClass.NONE||t.getCustomData().containsKey(ThrownHiNuShield.KEY)||t.getCustomData().containsKey(ThrownHandWeapon.KEY))continue;ShipAPI root=t.getParentStation()==null?t:t.getParentStation();Vector2f old=positions.put(t,new Vector2f(t.getLocation()));if(hits.contains(root))continue;Vector2f start=new Vector2f(before);if(old!=null)Vector2f.add(start,Vector2f.sub(t.getLocation(),old,null),start);HiNuMeleeContact.Touch touch=HiNuMeleeContact.sweep(start,now,t,18);Vector2f contact=touch==null?ThrownWeaponCollision.contact(start,now,shield.getFacing(),58,12,t):touch.point();if(contact==null)continue;Vector2f direction=Vector2f.sub(root.getLocation(),ship.getLocation(),null);if(direction.lengthSquared()<1)continue;direction.normalise();float closing=Vector2f.dot(Vector2f.sub(ship.getVelocity(),root.getVelocity(),null),direction);if(closing<70)continue;hits.add(root);float power=Math.min(1,closing/450),damage=500+Math.min(700,closing*1.5f);Map<String,Object> row=new LinkedHashMap<>();row.put("kind","SHIELD_RUSH");row.put("closingSpeed",closing);row.put("damage",damage);row.put("knockbackDeltaV",0f);HiNuImpactDisruption.punch(engine,ship,t,root,contact,direction,power,damage,HiNuUnarmedCombat.knockback(ship,root,power),DamageType.KINETIC,row);history.add(row);if(history.size()>32)history.remove(0);}previousShield=new Vector2f(now);}
 private void clearBoost(){ship.getMutableStats().getMaxSpeed().unmodify(BOOST);ship.getMutableStats().getAcceleration().unmodify(BOOST);}
 void cancelPose(){
  if(pose==null)return;
  finishPose();
  state=detached?State.FLOATING:attached()?State.ATTACHED:State.LOST;
  age=0;
 }
 private void finishPose(){clearBoost();if(gun!=null){gun.close();gun=null;}if(pose!=null){pose.close();pose=null;ship.removeCustomData("xi.arsenal.pose.blockRifle");ship.removeCustomData("xi.arsenal.pose.blockShield");}}
 public Map<String,Object> status(){Map<String,Object> s=new LinkedHashMap<>();s.put("state",state.name());s.put("attached",attached());s.put("active",pose!=null);s.put("guard",state==State.GUARD);s.put("structure",shield==null?0:shield.getHitpoints());s.put("maxStructure",shield==null?0:shield.getMaxHitpoints());s.put("throws",throwsMade);s.put("pickups",pickups);s.put("rushHistory",history.stream().map(Map::copyOf).toList());s.put("thrown",thrown==null?Map.of():thrown.status());s.put("pose",pose==null?Map.of():pose.status());return Collections.unmodifiableMap(s);}
 public void close(){if(closed)return;closed=true;finishPose();if(thrown!=null)thrown.close();try{port.close();}catch(Exception e){throw new IllegalStateException(e);}state=State.CLOSED;ship.removeCustomData(KEY+".owner");ship.removeCustomData(KEY);}
 private final class LateSync extends BaseCombatLayeredRenderingPlugin {
  public EnumSet<CombatEngineLayers> getActiveLayers(){return EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER,CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);}public float getRenderRadius(){return 4000;}public boolean isExpired(){return closed||!ship.isAlive();}public void advance(float amount){if(entity!=null)entity.getLocation().set(ship.getLocation());}public void render(CombatEngineLayers layer,ViewportAPI view){if(!isExpired()&&pose!=null)applyPose();}
 }
 /** Real right gun follows the same rigid socket while a shield action owns the torso. */
 private final class GunLink implements AutoCloseable {
  final Map<Object,Layer> layers=new IdentityHashMap<>();final float rest=held.getCurrAngle()-right.getCurrAngle();final Vector2f grip=HiNuGripAnchors.gunGripLocal(HiNuGripAnchors.nativePart(held),HiNuGripAnchors.profile(held));
  void apply(){float angle=right.getCurrAngle()+rest;held.setForceNoFireOneFrame(true);held.stopFiring();held.setCurrAngle(angle);Vector2f desired=Vector2f.sub(HiNuGripAnchors.handWorld(right,owner.carriedPalmLocal()),rot(grip,angle-90),null);Vector2f delta=Vector2f.sub(desired,held.getLocation(),null);for(SpriteAPI s:new SpriteAPI[]{held.getSprite(),held.getBarrelSpriteAPI(),held.getUnderSpriteAPI(),held.getGlowSpriteAPI()})if(s!=null){Object key=s instanceof OoOO n?n.getSprite():s;layers.computeIfAbsent(key,k->new Layer(s instanceof OoOO n?new OoOO(n.getSprite()):s)).write(delta,angle);}}
  public void close(){for(Layer l:layers.values())l.close();}
 }
 private static final class Layer {final SpriteAPI sprite;final float x,y;float wx,wy;Layer(SpriteAPI s){sprite=s;x=s.getCenterX();y=s.getCenterY();}void write(Vector2f d,float angle){Vector2f p=rot(d,-angle);wx=(x<0?sprite.getWidth()/2:x)+p.y;wy=(y<0?sprite.getHeight()/2:y)-p.x;sprite.setCenter(wx,wy);}void close(){if(sprite.getCenterX()==wx&&sprite.getCenterY()==wy)sprite.setCenter(x,y);}}
}
