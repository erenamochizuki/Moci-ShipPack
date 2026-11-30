package xi.arsenal;
import com.fs.starfarer.api.combat.*;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/** Mirrored rigid punches and contact-gated left grab/right strike. */
public final class HiNuUnarmedCombat implements AutoCloseable {
 public static final String WEAPON_ID="Moci_fw_hinu_unarmed",SLOT="SHOULDER_R_SOURCE";
 private static final String BOOST="xi.arsenal.hinu.unarmed.boost";
 public static final float CONTACT_RADIUS=24,BASE_DAMAGE=450,HIT_HOLD=.065f;
 private final CombatEngineAPI engine;private final ShipAPI ship;private final WeaponAPI arm,oldGun;
 private HiNuGrabStab stab,drainingStab;private Map<String,Object> lastStab=Map.of();
 private HiNuUnarmedPose pose;private HiNuGrapple grip;private ShipAPI intended;
 private boolean held,allowed,closed,impulse,nextLeft;private float age,boost,forwardHeld,hitPause;
 private HiNuMeleeDirection.Style style=HiNuMeleeDirection.Style.FRONT,lastStyle=HiNuMeleeDirection.Style.FRONT;private ShipAPI previousTarget;private float bearing,attackAim,initialAim,previousFacing;private Vector2f previousShip;private long sweepSegments;private String lastAbort="";
 private boolean grappleMode;private HiNuUnarmedPose.Hand hand=HiNuUnarmedPose.Hand.RIGHT;
 private Vector2f previous,previousLeft;private Map<String,Object> gripStatus=Map.of(),gripImpact;
 private final Set<ShipAPI> hit=Collections.newSetFromMap(new IdentityHashMap<>());private final Map<ShipAPI,Vector2f> positions=new IdentityHashMap<>();
 private long punches,hits,grabs;private final List<Map<String,Object>> history=new ArrayList<>();
 public HiNuUnarmedCombat(CombatEngineAPI engine,ShipAPI ship,WeaponAPI arm,WeaponAPI oldGun){this.engine=engine;this.ship=ship;this.arm=arm;this.oldGun=oldGun;}
 public void setAvailable(boolean available){allowed=available&&!closed&&!ship.isPhased();}
 public boolean observeFire(boolean down){if(!down){held=false;return true;}if(closed||!allowed)return false;held=true;if(pose!=null||stab!=null&&!stab.upperBodyFree())return false;return start(false);}
 public boolean active(){return pose!=null||stab!=null&&!stab.upperBodyFree();}
 public String poseBlock(){return RifleFiringPose.blockedReason(ship,stab!=null&&stab.ownsBladeLease()?Set.of("MOCI_BLADE_SWING_ACTIVE_LEFT"):Set.of());}
 public String stabBlock(){if(closed||!allowed||ship.isPhased())return "右手未空闲或当前动作不允许";if(active())return "双臂正在执行动作";return HiNuGrabStab.blocked(engine,ship);}
 public boolean requestStab(){if(!stabBlock().isEmpty())return false;held=false;stab=new HiNuGrabStab(engine,ship,arm,oldGun);return true;}
 private boolean enemy(ShipAPI t){return t!=null&&t!=ship&&t.getOwner()!=ship.getOwner()&&t.isAlive()&&!t.isHulk()&&!t.isPhased()&&t.getCollisionClass()!=CollisionClass.NONE&&engine.isEntityInPlay(t)&&t.getCustomData().get(ThrownHandWeapon.KEY)==null;}
 private ShipAPI target(){ShipAPI selected=ship.getShipTarget();if(selected!=null&&selected.getParentStation()!=null)selected=selected.getParentStation();if(enemy(selected))return selected;ShipAPI best=null;float score=Float.POSITIVE_INFINITY;for(ShipAPI t:engine.getShips())if(t.getParentStation()==null&&enemy(t)){Vector2f d=Vector2f.sub(t.getLocation(),ship.getLocation(),null);if(d.length()>520+t.getCollisionRadius())continue;float angle=Math.abs(BimanualRifleKinematics.shortest(ship.getFacing(),BimanualRifleKinematics.angle(d)));if(angle>125)continue;float s=d.length()+angle*3;if(s<score){score=s;best=t;}}return best;}
 private boolean offHandSafe(){boolean safe=true;for(WeaponAPI w:ship.getAllWeapons())if(w.getSlot()!=null&&Set.of("ARM_L_SOURCE","ARM_L_FOLLOW").contains(w.getSlot().getId())){w.setForceNoFireOneFrame(true);w.stopFiring();if(w.isBeam()&&w.getBeams()!=null&&w.getBeams().stream().anyMatch(b->b.getBrightness()>.001f))safe=false;}return safe;}
 private boolean start(boolean rapid){if(!offHandSafe())return false;intended=target();boolean shield=HiNuMeleeDirection.hasLeftShield(engine,ship);bearing=intended==null?0:BimanualRifleKinematics.shortest(ship.getFacing(),BimanualRifleKinematics.angle(Vector2f.sub(intended.getLocation(),ship.getLocation(),null)));if(intended!=previousTarget)lastStyle=HiNuMeleeDirection.Style.FRONT;
  HiNuMeleeDirection.Choice choice=HiNuMeleeDirection.choose(bearing,shield,nextLeft,lastStyle);if(!choice.reachable()){lastAbort="目标在身后，请先转向";return false;}style=choice.style();hand=choice.hand();previousTarget=intended;lastStyle=style;
  grappleMode=style==HiNuMeleeDirection.Style.FRONT&&!shield&&intended!=null&&HiNuGrapple.eligible(ship,intended)&&!intended.getCustomData().containsKey(HiNuGrapple.KEY)&&Vector2f.sub(intended.getLocation(),ship.getLocation(),null).length()<520+intended.getCollisionRadius();if(grappleMode)hand=HiNuUnarmedPose.Hand.RIGHT;nextLeft=hand==HiNuUnarmedPose.Hand.RIGHT;
  attackAim=intended==null?ship.getFacing()+Math.max(-35,Math.min(35,BimanualRifleKinematics.shortest(ship.getFacing(),BimanualRifleKinematics.angle(Vector2f.sub(ship.getMouseTarget(),ship.getLocation(),null))))):ship.getFacing()+(style==HiNuMeleeDirection.Style.FRONT?Math.max(-22,Math.min(22,bearing)):bearing);initialAim=attackAim;
  pose=new HiNuUnarmedPose(ship,arm,oldGun,attackAim,hand,grappleMode,rapid&&!grappleMode,style);age=forwardHeld=boost=0;impulse=false;hitPause=0;hit.clear();positions.clear();previous=pose.handWorld();previousLeft=pose.leftWorld();previousShip=new Vector2f(ship.getLocation());previousFacing=ship.getFacing();gripImpact=null;sweepSegments=0;lastAbort="";punches++;return true;
 }
 public static float knockback(ShipAPI source,ShipAPI target,float power){float ratio=Math.max(1,source.getMass())/Math.max(25,target.getMass());float resistance=target.isCapital()?.1f:target.isCruiser()?.25f:1;return Math.min(180,90*ratio*ratio)*resistance*(1+power);}
 public void advance(float dt,boolean usable){allowed=usable&&!closed&&!ship.isPhased();if(!allowed){cancel();return;}if(stab!=null){stab.advance(dt);lastStab=stab.status();if(stab.finished()){finishStab();}else if(!stab.upperBodyFree())return;}if(pose==null){clearBoost();if(held)start(punches>0);return;}offHandSafe();
  if((hand==HiNuUnarmedPose.Hand.LEFT||grappleMode)&&HiNuMeleeDirection.hasLeftShield(engine,ship)){releaseGrip("left shield reattached");pose.close();pose=null;clearBoost();positions.clear();lastAbort="左臂盾牌已挂接，停止左手格斗";return;}
  float oldAge=age,paused=Math.min(dt,hitPause);hitPause-=paused;age+=dt-paused;boolean forward=ship.getEngineController().isAccelerating();forwardHeld=forward?forwardHeld+dt:0;boost=forward?Math.min(1,forwardHeld/.25f):0;
  float windup=pose.windup(),strikeTime=pose.strikeSeconds(),followTime=pose.followSeconds();if(pose.swinging()&&age<windup&&enemy(intended)){Vector2f delta=Vector2f.sub(intended.getLocation(),ship.getLocation(),null),velocity=Vector2f.sub(intended.getVelocity(),ship.getVelocity(),null);float lead=Math.min(.1f,windup-age),scale=velocity.length()*lead>24?24/Math.max(.001f,velocity.length()):lead;delta.translate(velocity.x*scale,velocity.y*scale);float desired=initialAim+Math.max(-18,Math.min(18,BimanualRifleKinematics.shortest(initialAim,BimanualRifleKinematics.angle(delta)))),change=BimanualRifleKinematics.shortest(attackAim,desired);attackAim+=Math.max(-160*dt,Math.min(160*dt,change));pose.setSwingAim(attackAim);}if(age<windup+strikeTime&&boost>0){ship.getMutableStats().getMaxSpeed().modifyMult(BOOST,1+1.2f*boost);ship.getMutableStats().getAcceleration().modifyMult(BOOST,1+2*boost);}else clearBoost();
  pose.setGripPoint(grip!=null&&grip.active()?grip.point():null);pose.apply(Math.min(age,pose.total()));Vector2f now=pose.handWorld(),left=pose.leftWorld();
  float lungeAt=grappleMode?windup*.22f:windup;if(!impulse&&oldAge<lungeAt&&age>=lungeAt){Vector2f direction=BimanualRifleKinematics.rotate(new Vector2f(1,0),pose.swinging()?attackAim:ship.getFacing());float projection=Vector2f.dot(ship.getVelocity(),direction),dv=Math.min(110+70*boost,Math.max(0,650-projection));ship.getVelocity().translate(direction.x*dv,direction.y*dv);impulse=true;}
  if(grip!=null&&grip.active()){if(age>windup+strikeTime+followTime+.08f)grip.release("strike finished");else grip.advance(dt,left);gripStatus=grip.status();}
  boolean striking=age>=windup&&oldAge<=windup+strikeTime+followTime;
  for(ShipAPI t:engine.getShips()){if(!enemy(t))continue;Vector2f old=positions.put(t,new Vector2f(t.getLocation()));ShipAPI root=t.getParentStation()==null?t:t.getParentStation();
   if(grappleMode&&t==intended&&grip==null&&age<=windup+.03f&&age>=.1f&&HiNuGrapple.eligible(ship,t)&&!root.getCustomData().containsKey(HiNuGrapple.KEY)){HiNuMeleeContact.Touch touch=HiNuMeleeContact.sweep(shifted(previousLeft,t,old),left,t,CONTACT_RADIUS);if(touch!=null){grip=new HiNuGrapple(engine,ship,t,touch);gripStatus=grip.status();grabs++;}}
   if(!striking||hit.contains(root))continue;HiNuMeleeContact.Touch touch=pose.swinging()?swingContact(t,old,oldAge,age,dt):HiNuMeleeContact.sweep(shifted(previous,t,old),now,t,CONTACT_RADIUS);if(touch!=null){hit.add(root);strike(t,root,touch);}
  }
  previous=now;previousLeft=left;previousShip.set(ship.getLocation());previousFacing=ship.getFacing();if(age>=pose.total()){releaseGrip("action complete");pose.close();pose=null;clearBoost();if(held)start(true);}
 }
 private HiNuMeleeContact.Touch swingContact(ShipAPI target,Vector2f old,float before,float after,float dt){float lo=Math.max(before,pose.windup()),hi=Math.min(after,pose.windup()+pose.strikeSeconds()+pose.followSeconds());if(hi<lo)return null;int steps=Math.max(1,Math.min(64,(int)Math.ceil((hi-lo)/.008f)));Vector2f prior=null;for(int i=0;i<=steps;i++){float sample=lo+(hi-lo)*i/steps,t=after-before<.00001f?1:Math.max(0,Math.min(1,(sample-before)/(after-before)));Vector2f location=new Vector2f(previousShip.x+(ship.getLocation().x-previousShip.x)*t,previousShip.y+(ship.getLocation().y-previousShip.y)*t);float facing=previousFacing+BimanualRifleKinematics.shortest(previousFacing,ship.getFacing())*t;Vector2f point=pose.swingPoint(sample,location,facing);if(old!=null){Vector2f delta=Vector2f.sub(target.getLocation(),old,null);point.translate(delta.x*(1-t),delta.y*(1-t));}if(prior!=null){sweepSegments++;HiNuMeleeContact.Touch hit=HiNuMeleeContact.sweep(prior,point,target,CONTACT_RADIUS);if(hit!=null)return hit;}prior=point;}return null;}
 private static Vector2f shifted(Vector2f point,ShipAPI target,Vector2f old){Vector2f from=new Vector2f(point);if(old!=null)Vector2f.add(from,Vector2f.sub(target.getLocation(),old,null),from);return from;}
 private void strike(ShipAPI target,ShipAPI root,HiNuMeleeContact.Touch touch){Vector2f direction=Vector2f.sub(root.getLocation(),ship.getLocation(),null);if(direction.lengthSquared()<1)direction=BimanualRifleKinematics.rotate(new Vector2f(1,0),ship.getFacing());else direction.normalise();float closing=Math.max(0,Vector2f.dot(Vector2f.sub(ship.getVelocity(),root.getVelocity(),null),direction));float damage=BASE_DAMAGE*(1+1.6f*boost)*(1+Math.min(.5f,closing/500));DamageType type=touch.shield()?DamageType.KINETIC:DamageType.HIGH_EXPLOSIVE;if(touch.shield())damage*=2.5f;
  boolean heldTarget=grip!=null&&grip.active()&&root.getCustomData().get(HiNuGrapple.KEY)==grip;float impulse=heldTarget?0:knockback(ship,root,boost);if(hit.size()==1)hitPause=HIT_HOLD;hits++;Map<String,Object> row=new LinkedHashMap<>();row.put("punch",punches);row.put("hand",hand.name());row.put("mode",style!=HiNuMeleeDirection.Style.FRONT?style.name():grappleMode?"GRAB_RIGHT":"ALTERNATING");row.put("style",style.name());row.put("targetBearing",bearing);row.put("shieldContact",touch.shield());row.put("damageType",type.name());row.put("phase","CONTACT");row.put("damage",damage);row.put("boost",boost);row.put("closingSpeed",closing);row.put("knockbackDeltaV",0f);row.put("plannedKnockbackDeltaV",impulse);row.put("nativeArmorHullDamage",0f);row.put("nativeFluxGain",0f);row.put("target",root.getHullSpec().getHullId());row.put("targetIdentity",System.identityHashCode(root));HiNuImpactDisruption.punch(engine,ship,target,root,touch.point(),direction,boost,damage,impulse,type,row);if(grip!=null&&grip.active()&&root.getCustomData().get(HiNuGrapple.KEY)==grip)gripImpact=row;history.add(row);if(history.size()>64)history.remove(0);
 }
 private void releaseGrip(String why){if(grip!=null){grip.release(why);gripStatus=grip.status();grip=null;}}
 public void applyPose(){if(pose!=null)pose.applyAll();if(stab!=null)stab.reassert();}
 public void cancel(){held=false;if(stab!=null){stab.cancel("动作中断");finishStab();}releaseGrip("action cancelled");if(pose!=null){pose.close();pose=null;}clearBoost();positions.clear();}
 private void clearBoost(){ship.getMutableStats().getMaxSpeed().unmodify(BOOST);ship.getMutableStats().getAcceleration().unmodify(BOOST);}
 public Map<String,Object> status(){Map<String,Object> s=new LinkedHashMap<>();s.put("active",active());s.put("stab",stab==null?lastStab:stab.status());s.put("punches",punches);s.put("hits",hits);s.put("grabs",grabs);s.put("grip",grip==null?gripStatus:grip.status());s.put("mode",style!=HiNuMeleeDirection.Style.FRONT?style.name():grappleMode?"GRAB_RIGHT":"ALTERNATING");s.put("style",style.name());s.put("targetBearing",bearing);s.put("leftShieldPresent",HiNuMeleeDirection.hasLeftShield(engine,ship));s.put("sweepSegments",sweepSegments);s.put("lastAbort",lastAbort);s.put("hand",hand.name());s.put("age",age);s.put("cooldown",0);s.put("hardLockSeconds",pose==null?0:pose.total()+HIT_HOLD);s.put("boost",boost);s.put("history",history.stream().map(Map::copyOf).toList());s.put("pose",pose==null?Map.of():pose.status());return s;}
 private void finishStab(){
  stab.close();
  lastStab=stab.status();
  drainingStab=stab.ownsBladeLease()?stab:null;
  stab=null;
 }
 public void close(){
  if(closed)return;
  cancel();
  if(drainingStab!=null){drainingStab.releaseBladeLease();drainingStab=null;}
  closed=true;
 }
}
