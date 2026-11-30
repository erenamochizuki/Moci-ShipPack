package xi.arsenal;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.settings.OoOO;
import java.awt.Color;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/** Ordinary HiNu punch: rigid native forearms, complete shoulder-group moves,
 * right turn/tuck -> left turn/forward strike -> eased return. No limb scaling. */
public final class HiNuUnarmedPose implements AutoCloseable {
 public static final String KEY="xi.arsenal.hinu.unarmed.pose";
 public static final float WINDUP=.55f,STRIKE=.14f,FOLLOW=.12f,RECOVERY=.34f,TOTAL=WINDUP+STRIKE+FOLLOW+RECOVERY;
 public static final float FIST_X=118,FIST_Y=221,LEFT_FIST_X=30,LEFT_FIST_Y=65;
 public enum Hand{RIGHT,LEFT}
 private final HiNuMeleeDirection.Style style;private float swingAim;
 private final Hand hand;private final boolean grapple;private final float windup,recovery;private Vector2f gripPoint;private boolean external;private float externalYaw,externalRight,externalLeft,externalLook;
 private final ShipAPI ship;private final Map<WeaponAPI,Part> parts=new IdentityHashMap<>();
 private final Part body,right,left;private final Vector2f palm,leftPalm,leftShift=new Vector2f();
 private final List<Shield> shields=new ArrayList<>();private final Map<WeaponAPI,Wing> wings=new IdentityHashMap<>();
 private final Map<Object,Paint> paints=new IdentityHashMap<>();private final LeftArmAttachments attachments;
 private final boolean oldBitmap;private final float aim;private boolean closed;private float yaw,rightAngle,leftAngle,age;
 public HiNuUnarmedPose(ShipAPI ship,WeaponAPI arm,WeaponAPI oldGun,float aim){
  this(ship,arm,oldGun,aim,Hand.RIGHT,false,false);
 }
 public HiNuUnarmedPose(ShipAPI ship,WeaponAPI arm,WeaponAPI oldGun,float aim,Hand hand,boolean grapple,boolean rapid){
  this(ship,arm,oldGun,aim,hand,grapple,rapid,HiNuMeleeDirection.Style.FRONT);
 }
 public HiNuUnarmedPose(ShipAPI ship,WeaponAPI arm,WeaponAPI oldGun,float aim,Hand hand,boolean grapple,boolean rapid,HiNuMeleeDirection.Style style){
  this.style=style;swingAim=aim;this.ship=ship;this.aim=aim;this.hand=hand;this.grapple=grapple;windup=grapple?.5f:rapid?.32f:WINDUP;recovery=rapid?.22f:RECOVERY;if(ship.getCustomData().containsKey(KEY)||RifleBracedPose.instance(ship)!=null||ship.getCustomData().containsKey(RifleFiringPose.KEY))throw new IllegalStateException("Upper body is already owned");
  for(WeaponAPI w:ship.getAllWeapons())if(w.getSlot()!=null&&Set.of("BODY","BODY_ARMOR","HEAD","ARM_R","ARM_L","SHOULDER_R","SHOULDER_L","SHOULDER_R_UNDER","SHOULDER_L_UNDER").contains(w.getSlot().getId()))parts.put(w,new Part(w));
  body=find("BODY");right=find("ARM_R");left=find("ARM_L");if(body==null||right==null||left==null||right.weapon!=arm)throw new IllegalStateException("Measured HiNu body and both native arms required");
  palm=fistLocal(arm);leftPalm=leftFistLocal(left.weapon);oldBitmap=ship.isDoNotRenderSprite();ship.setDoNotRenderSprite(true);ship.setCustomData(KEY,this);
  attachments=new LeftArmAttachments(ship,()->leftAngle,()->new Vector2f(leftShift),()->instance(ship)==this,true);
  for(ShipAPI m:ship.getChildModulesCopy())if(HiNuShieldCombat.isShield(ship,m))shields.add(new Shield(m));
  for(WeaponAPI w:ship.getAllWeapons())if(w.getSlot()!=null&&Set.of("WING_L","WING_R").contains(w.getSlot().getId()))wings.put(w,new Wing(w));
  Global.getCombatEngine().addLayeredRenderingPlugin(new Foreground());apply(0);
 }
 public static HiNuUnarmedPose instance(ShipAPI ship){Object p=ship==null?null:ship.getCustomData().get(KEY);return p instanceof HiNuUnarmedPose pose&&!pose.closed?pose:null;}
 private Part find(String id){return parts.values().stream().filter(p->id.equals(p.slot)).findFirst().orElse(null);}
 private static Vector2f rot(Vector2f p,float a){return BimanualRifleKinematics.rotate(p,a);}
 public static Vector2f fistLocal(WeaponAPI arm){Vector2f o=HiNuGripAnchors.renderOrigin(arm),p=HiNuGripAnchors.pixelToWorld(arm.getSprite(),208,540,FIST_X,FIST_Y,o,arm.getCurrAngle()-90);return rot(Vector2f.sub(p,o,null),-arm.getCurrAngle());}
 private static float ease(float x){float t=Math.max(0,Math.min(1,x));return t*t*t*(10+t*(-15+6*t));}
 public void apply(float age){this.age=age;applyAll();}
 public void external(float yaw,float rightJoint,float leftJoint,float look){external=true;externalYaw=yaw;externalRight=Math.max(-85,Math.min(85,rightJoint));externalLeft=Math.max(-54,Math.min(54,leftJoint));externalLook=Math.max(0,Math.min(1,look));applyAll();}
 public Vector2f rightRoot(float bodyYaw){return BimanualRifleKinematics.orbit(right.base(),body.base(),bodyYaw);}
 public float rightJoint(){return BimanualRifleKinematics.shortest(ship.getFacing()+yaw,rightAngle);}
 public Vector2f rightPalmLocal(){return new Vector2f(palm);}
 public float windup(){return windup;}
 public float strikeSeconds(){return style==HiNuMeleeDirection.Style.FRONT?STRIKE:.18f;}
 public float followSeconds(){return FOLLOW;}
 public float total(){return windup+strikeSeconds()+followSeconds()+recovery;}
 public void setSwingAim(float worldAngle){swingAim=worldAngle;}
 public boolean swinging(){return style!=HiNuMeleeDirection.Style.FRONT;}
 public void setGripPoint(Vector2f point){gripPoint=point==null?null:new Vector2f(point);}
 public void applyAll(){if(closed)return;float facing=ship.getFacing(),relative=Math.max(-35,Math.min(35,BimanualRifleKinematics.shortest(facing,aim)));float torso,joint;
  float sign=hand==Hand.RIGHT?1:-1,rest=hand==Hand.RIGHT?right.relative:left.relative,knuckleAim=-BimanualRifleKinematics.angle(hand==Hand.RIGHT?palm:leftPalm);
  if(age<windup){float t=ease(age/(windup*.88f));torso=(relative-sign*45)*t;joint=rest+(sign*45-rest)*t;}
  else if(age<windup+STRIKE){float u=(age-windup)/STRIKE,t=u*u*(2.75f-1.75f*u),arc=8*(float)Math.sin(Math.PI*t)-4*t;torso=relative-sign*45+sign*80*t;joint=sign*45-sign*80*t+sign*arc+knuckleAim*t;}
  else if(age<windup+STRIKE+FOLLOW){float u=(age-windup-STRIKE)/FOLLOW,t=u*(2.857143f+u*(-2.714286f+.857143f*u));torso=relative+sign*(35+6*t);joint=-sign*39+knuckleAim-sign*8*t;}
  else{float t=ease((age-windup-STRIKE-FOLLOW)/recovery);torso=(relative+sign*41)*(1-t);joint=(-sign*47+knuckleAim)*(1-t)+rest*t;}
  yaw=torso;float weight=age<windup?ease(age/windup):age<windup+STRIKE+FOLLOW?1:1-ease((age-windup-STRIKE-FOLLOW)/recovery);
  rightAngle=facing+yaw+(hand==Hand.RIGHT?Math.max(-85,Math.min(85,joint)):right.relative*(1-weight));
  float leftJoint=hand==Hand.LEFT?joint:left.relative*(1-weight);
  if(grapple){float desired=aim-BimanualRifleKinematics.angle(leftPalm);if(gripPoint!=null){Vector2f root=BimanualRifleKinematics.orbit(left.base(),body.base(),yaw);desired=BimanualRifleKinematics.angle(Vector2f.sub(gripPoint,root,null))-BimanualRifleKinematics.angle(leftPalm);}leftJoint=left.relative+(BimanualRifleKinematics.shortest(facing+yaw,desired)-left.relative)*weight;}
  leftAngle=facing+yaw+Math.max(-54,Math.min(54,leftJoint));
  if(swinging()){HiNuMeleeDirection.Frame f=swingFrame(age,ship.getFacing());yaw=f.yaw();if(hand==Hand.RIGHT){rightAngle=facing+yaw+f.joint();leftAngle=facing+yaw+left.relative;}else{leftAngle=facing+yaw+f.joint();rightAngle=facing+yaw+right.relative;}}
  else if(!external&&!grapple&&hand==Hand.RIGHT&&HiNuMeleeDirection.hasLeftShield(Global.getCombatEngine(),ship))leftAngle=facing+yaw+left.relative;
  if(external){yaw=externalYaw;rightAngle=facing+yaw+externalRight;leftAngle=facing+yaw+externalLeft;}
  Vector2f pivot=body.base(),r=Vector2f.add(BimanualRifleKinematics.orbit(right.base(),pivot,yaw),rot(new Vector2f(0,0),facing+yaw),null),l=BimanualRifleKinematics.orbit(left.base(),pivot,yaw);
  for(Part p:parts.values()){
   float angle=facing+p.relative+yaw;Vector2f origin=BimanualRifleKinematics.orbit(p.base(),pivot,yaw);
   if(p==right){angle=rightAngle;origin=r;}else if(p==left){angle=leftAngle;origin=l;}
   else if(p.slot.startsWith("SHOULDER_")){origin=BimanualRifleKinematics.orbit(p.base(),pivot,yaw);angle=facing+yaw+p.weapon.getSlot().getAngle();}
   else if(p.slot.equals("HEAD")){float t=external?externalLook:age<windup?ease(age/windup):age<windup+STRIKE?1:1-ease((age-windup-STRIKE-FOLLOW)/recovery);angle=facing+p.relative+relative*t;}
   if(p.slot.equals("HEAD")&&swinging()&&!external){float headWeight=swingFrame(age,facing).weight(),look=Math.max(-50,Math.min(50,BimanualRifleKinematics.shortest(facing+yaw,swingAim)));angle=facing+yaw+look*headWeight+p.relative*(1-headWeight);}
   p.write(origin,angle);
  }
  leftShift.set(Vector2f.sub(l,left.weapon.getLocation(),null));attachments.applyAll();for(Shield shield:shields)shield.apply(l,leftAngle);AdaptiveShieldGuard.ensureVisualLayer(ship);for(Wing wing:wings.values())wing.apply();hide();
 }
 private HiNuMeleeDirection.Frame swingFrame(float sampleAge,float facing){return HiNuMeleeDirection.swing(style,sampleAge,windup,strikeSeconds(),followSeconds(),recovery,BimanualRifleKinematics.shortest(facing,swingAim),BimanualRifleKinematics.angle(hand==Hand.RIGHT?palm:leftPalm),hand==Hand.RIGHT?right.relative:left.relative);}
 public Vector2f swingPoint(float sampleAge,Vector2f shipPoint,float facing){HiNuMeleeDirection.Frame f=swingFrame(sampleAge,facing);Part active=hand==Hand.RIGHT?right:left;Vector2f bodyLocal=rot(Vector2f.sub(body.base(),ship.getLocation(),null),-ship.getFacing()),armLocal=rot(Vector2f.sub(active.base(),ship.getLocation(),null),-ship.getFacing());Vector2f socket=BimanualRifleKinematics.orbit(armLocal,bodyLocal,f.yaw());Vector2f result=Vector2f.add(shipPoint,rot(socket,facing),null);return Vector2f.add(result,rot(hand==Hand.RIGHT?palm:leftPalm,facing+f.yaw()+f.joint()),result);}
 public Vector2f rightWorld(){return Vector2f.add(HiNuGripAnchors.renderOrigin(right.weapon),rot(palm,rightAngle),null);}
 public Vector2f leftWorld(){return Vector2f.add(HiNuGripAnchors.renderOrigin(left.weapon),rot(leftPalm,leftAngle),null);}
 public Vector2f handWorld(){return hand==Hand.RIGHT?rightWorld():leftWorld();}
 public static Vector2f leftFistLocal(WeaponAPI arm){Vector2f o=HiNuGripAnchors.renderOrigin(arm),p=HiNuGripAnchors.pixelToWorld(arm.getSprite(),90,204,LEFT_FIST_X,LEFT_FIST_Y,o,arm.getCurrAngle()-90);return rot(Vector2f.sub(p,o,null),-arm.getCurrAngle());}
 public float torsoFacing(){return ship.getFacing()+yaw;}
 public float leftAngle(){return leftAngle;}
 public Vector2f leftShift(){return new Vector2f(leftShift);}
 public Vector2f wingOrigin(WeaponAPI wing){return BimanualRifleKinematics.orbit(wing.getSlot().computePosition(ship),body.base(),yaw);}
 public void applyWing(WeaponAPI w){Wing wing=wings.get(w);if(wing!=null)wing.apply();}
 public Map<String,Object> status(){Vector2f p=handWorld(),l=leftWorld();Map<String,Object> s=new LinkedHashMap<>();s.put("active",!closed);s.put("age",age);s.put("bodyYaw",yaw);s.put("rightAngle",rightAngle);s.put("leftAngle",leftAngle);s.put("fistX",p.x);s.put("fistY",p.y);s.put("leftFistX",l.x);s.put("leftFistY",l.y);s.put("hand",hand.name());s.put("style",style.name());s.put("grapple",grapple);s.put("armLength",(hand==Hand.RIGHT?palm:leftPalm).length());s.put("leftArmLength",leftPalm.length());s.put("windup",windup);s.put("total",total());s.put("limbPolicy","Original rigid forearms; shoulder caps fixed to torso; no independent arm/shoulder translation");return s;}
 @Override public void close(){if(closed)return;attachments.close();for(Part p:parts.values())p.close();for(Shield shield:shields)shield.close();for(Wing wing:wings.values())wing.close();for(Paint p:paints.values())p.close();if(ship.isDoNotRenderSprite())ship.setDoNotRenderSprite(oldBitmap);if(ship.getCustomData().get(KEY)==this)ship.removeCustomData(KEY);closed=true;}
 private final class Part {
  final WeaponAPI weapon;final String slot;final float relative;final Vector2f original,baseOffset;Vector2f written;
  Part(WeaponAPI w){weapon=w;slot=w.getSlot().getId();relative=slot.equals("BODY")?w.getSlot().getAngle():BimanualRifleKinematics.shortest(ship.getFacing(),w.getCurrAngle());if(!w.isDecorative()||!w.isBeam())throw new IllegalStateException("HiNu punch needs original decorative-beam bones");original=w.getRenderOffsetForDecorativeBeamWeaponsOnly();baseOffset=original==null?new Vector2f():new Vector2f(original);}
  Vector2f base(){return Vector2f.add(weapon.getLocation(),rot(baseOffset,ship.getFacing()),null);}
  void write(Vector2f world,float angle){weapon.setCurrAngle(angle);written=rot(Vector2f.sub(world,weapon.getLocation(),null),-ship.getFacing());weapon.setRenderOffsetForDecorativeBeamWeaponsOnly(written);}
  void close(){weapon.setCurrAngle(ship.getFacing()+relative);if(weapon.getRenderOffsetForDecorativeBeamWeaponsOnly()==written)weapon.setRenderOffsetForDecorativeBeamWeaponsOnly(original);}
 }
 private final class Shield {
  final ShipAPI module;final WeaponSlotAPI slot;final Vector2f original;final float angle;
  Shield(ShipAPI m){module=m;m.ensureClonedStationSlotSpec();slot=m.getStationSlot();RifleFiringPose.detachLocation(slot);original=new Vector2f(slot.getLocation());angle=slot.getAngle();}
  void apply(Vector2f socket,float facing){if(!module.isAlive()||module.wasRemoved()||module.getParentStation()!=ship)return;slot.getLocation().set(rot(Vector2f.sub(socket,ship.getLocation(),null),-ship.getFacing()));slot.setAngle(BimanualRifleKinematics.shortest(ship.getFacing(),facing));module.getLocation().set(Vector2f.sub(socket,rot(module.getModuleOffset(),facing),null));module.setFacing(facing);}
  void close(){slot.getLocation().set(original);slot.setAngle(angle);}
 }
 private final class Wing {
  final WeaponAPI weapon;final Map<Object,Centre> centres=new IdentityHashMap<>();
  Wing(WeaponAPI w){weapon=w;}
  void apply(){float angle=torsoFacing();Vector2f delta=Vector2f.sub(wingOrigin(weapon),weapon.getSlot().computePosition(ship),null);for(SpriteAPI s:new SpriteAPI[]{weapon.getSprite(),weapon.getUnderSpriteAPI(),weapon.getBarrelSpriteAPI(),weapon.getGlowSpriteAPI()})if(s!=null){Object id=s instanceof OoOO n?n.getSprite():s;centres.computeIfAbsent(id,k->new Centre(s instanceof OoOO n?new OoOO(n.getSprite()):s)).write(delta,angle);}weapon.setCurrAngle(angle);}
  void close(){for(Centre c:centres.values())c.close();weapon.setCurrAngle(ship.getFacing());}
 }
 private static final class Centre {
  final SpriteAPI s;final float x,y;float wx,wy;
  Centre(SpriteAPI s){this.s=s;x=s.getCenterX();y=s.getCenterY();}
  void write(Vector2f delta,float angle){Vector2f local=rot(delta,-angle);wx=(x<0?s.getWidth()/2:x)+local.y;wy=(y<0?s.getHeight()/2:y)-local.x;s.setCenter(wx,wy);}
  void close(){if(Math.abs(s.getCenterX()-wx)<.01f&&Math.abs(s.getCenterY()-wy)<.01f)s.setCenter(x,y);}
 }
 private List<Paint> currentPaints(){List<Paint> list=new ArrayList<>();for(String id:new String[]{"ARM_L","ARM_R","SHOULDER_L","SHOULDER_R","HEAD"}){Part p=find(id);if(p==null)continue;Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<>());for(SpriteAPI s:new SpriteAPI[]{p.weapon.getUnderSpriteAPI(),p.weapon.getSprite(),p.weapon.getBarrelSpriteAPI(),p.weapon.getGlowSpriteAPI()})if(s!=null){Object key=s instanceof OoOO n?n.getSprite():s;if(seen.add(key))list.add(paints.computeIfAbsent(key,k->new Paint(p.weapon,s instanceof OoOO n?new OoOO(n.getSprite()):s)));}}return list;}
 private void hide(){for(Paint p:currentPaints())p.hide();}
 private final class Paint {
  final WeaponAPI weapon;final SpriteAPI sprite;Color base;boolean hidden;
  Paint(WeaponAPI w,SpriteAPI s){weapon=w;sprite=s;base=s.getColor();}
  void hide(){Color c=sprite.getColor();if(!hidden||c.getAlpha()!=0)base=c;sprite.setColor(new Color(base.getRed(),base.getGreen(),base.getBlue(),0));hidden=true;}
  void draw(){Color c=sprite.getColor();float a=sprite.getAngle();try{sprite.setColor(base);sprite.setAngle(weapon.getCurrAngle()-90);Vector2f o=HiNuGripAnchors.renderOrigin(weapon);sprite.renderAtCenter(o.x,o.y);}finally{sprite.setColor(c);sprite.setAngle(a);}}
  void close(){if(hidden&&sprite.getColor().getAlpha()==0)sprite.setColor(base);}
 }
 private final class Foreground extends BaseCombatLayeredRenderingPlugin {
  public EnumSet<CombatEngineLayers> getActiveLayers(){return EnumSet.of(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);}
  public float getRenderRadius(){return 4000;}public boolean isExpired(){return closed||!ship.isAlive();}
  public void advance(float amount){if(entity!=null)entity.getLocation().set(ship.getLocation());}
  public void render(CombatEngineLayers layer,ViewportAPI view){if(!isExpired())for(Paint p:currentPaints())p.draw();}
 }
}
