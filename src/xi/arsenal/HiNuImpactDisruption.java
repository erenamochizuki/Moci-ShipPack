package xi.arsenal;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;
import java.util.*;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;

/** Impact stun plus temporary accuracy/reload impairment. Never disables or
 * repairs a real weapon. Contact-local cloned weapon spread/regen are restored
 * independently of foreign modifiers and real weapon damage. */
public final class HiNuImpactDisruption implements Moci_CombatSink {
 public static final String KEY="xi.arsenal.hinu.impact",MOD=KEY+".stats";
 private final CombatEngineAPI engine;private final Map<ShipAPI,Effect> effects=new IdentityHashMap<>();private final List<Impact> impacts=new ArrayList<>();private boolean closed;
 private HiNuImpactDisruption(CombatEngineAPI e){engine=e;}
 private static HiNuImpactDisruption owner(CombatEngineAPI engine){Object old=engine.getCustomData().get(KEY+".owner");if(old instanceof HiNuImpactDisruption d)return d;if(old!=null)throw new IllegalStateException("Impact owner collision");HiNuImpactDisruption d=new HiNuImpactDisruption(engine);engine.getCustomData().put(KEY+".owner",d);Moci_CombatBus.register(d);return d;}
 public static boolean regional(ShipAPI root){return root.isCapital()||root.isCruiser()||root.getHullSize()==ShipAPI.HullSize.CAPITAL_SHIP||root.getHullSize()==ShipAPI.HullSize.CRUISER;}
 public static void hit(CombatEngineAPI engine,ShipAPI target,float power){hitAt(engine,target,target,new Vector2f(target.getLocation()),power);}
 public static void hitAt(CombatEngineAPI engine,ShipAPI target,ShipAPI root,Vector2f point,float power){if(root==null||!root.isAlive()||root.isHulk())return;HiNuImpactDisruption own=owner(engine);boolean local=regional(root);List<ShipAPI> members=new ArrayList<>();members.add(root);for(ShipAPI child:root.getChildModulesCopy())if(child.getParentStation()==root&&child.isAlive()&&engine.isEntityInPlay(child))members.add(child);
  for(ShipAPI member:members){List<WeaponAPI> picked=new ArrayList<>();for(WeaponAPI weapon:member.getAllWeapons())if(!weapon.isDecorative()&&(!local||Vector2f.sub(weapon.getLocation(),point,null).length()<=LOCAL_RADIUS))picked.add(weapon);if(!local||member==root||!picked.isEmpty())own.apply(member,power,local,picked,point);}
 }
 public static final float LOCAL_RADIUS=130;
 public static void punch(CombatEngineAPI engine,ShipAPI source,ShipAPI target,ShipAPI root,Vector2f point,Vector2f direction,float power,float damage,float impulse,Map<String,Object> report){punch(engine,source,target,root,point,direction,power,damage,impulse,DamageType.KINETIC,report);}
 public static void punch(CombatEngineAPI engine,ShipAPI source,ShipAPI target,ShipAPI root,Vector2f point,Vector2f direction,float power,float damage,float impulse,DamageType type,Map<String,Object> report){HiNuImpactDisruption own=owner(engine);hitAt(engine,target,root,point,power);report.put("disruption",status(root));own.impacts.add(own.new Impact(source,target,root,point,direction,power,damage,impulse,type,report));engine.addHitParticle(point,root.getVelocity(),20,1,.07f,new Color(230,245,255));}
 private void apply(ShipAPI target,float power,boolean local,List<WeaponAPI> weapons,Vector2f point){Effect e=effects.computeIfAbsent(target,Effect::new);e.local=local;e.stun=Math.max(e.stun,.65f+.35f*power);e.remaining=Math.max(e.remaining,3+power);e.point=new Vector2f(point);for(WeaponAPI w:weapons)e.weapons.computeIfAbsent(w,WeaponEffect::new).refresh(power);e.apply();}
 public boolean owns(CombatEngineAPI e){return engine==e;}
 public void advance(float dt,List<InputEventAPI> events){if(closed||engine.isPaused())return;impacts.removeIf(p->p.advance(dt));Iterator<Effect> it=effects.values().iterator();while(it.hasNext()){Effect e=it.next();if(!e.target.isAlive()||e.target.wasRemoved()||!engine.isEntityInPlay(e.target)){e.close();it.remove();continue;}float local=dt*e.target.getMutableStats().getTimeMult().getModifiedValue();e.stun=Math.max(0,e.stun-local);e.remaining-=local;if(e.remaining<=0){e.close();it.remove();}else {e.step(local);e.apply();}}if(engine.isCombatOver())close();}
 public static Map<String,Object> status(ShipAPI target){Object s=target.getCustomData().get(KEY);return s instanceof Map<?,?> m?copy(m):Map.of("active",false);}
 private static Map<String,Object> copy(Map<?,?> m){Map<String,Object> out=new LinkedHashMap<>();m.forEach((k,v)->out.put(String.valueOf(k),v));return out;}
 public void close(){if(closed)return;closed=true;for(Effect e:effects.values())e.close();effects.clear();impacts.clear();Moci_CombatBus.unregister(this);if(engine.getCustomData().get(KEY+".owner")==this)engine.getCustomData().remove(KEY+".owner");}
 /** Contact -> damage burst -> gradual velocity delivery; no root position writes. */
 private final class Impact {
  static final float DAMAGE_DELAY=.055f,PUSH_DELAY=.10f,PUSH_TIME=.24f;
  final ShipAPI source,target,root;final Vector2f localPoint,direction;final float power,damage,total;final DamageType type;final Map<String,Object> row;float age,delivered;boolean damaged;
  Impact(ShipAPI s,ShipAPI t,ShipAPI r,Vector2f point,Vector2f direction,float power,float damage,float total,DamageType type,Map<String,Object> row){this.type=type;source=s;target=t;root=r;localPoint=BimanualRifleKinematics.rotate(Vector2f.sub(point,t.getLocation(),null),-t.getFacing());this.direction=new Vector2f(direction);this.power=power;this.damage=damage;this.total=total;this.row=row;}
  boolean advance(float dt){age+=dt;row.put("impactAge",age);if(!engine.isEntityInPlay(target)||!damaged&&(!target.isAlive()||target.isHulk())){row.put("phase","TARGET_GONE");return true;}
   if(!damaged&&age>=DAMAGE_DELAY){Vector2f point=Vector2f.add(target.getLocation(),BimanualRifleKinematics.rotate(localPoint,target.getFacing()),null);float hull=target.getHitpoints(),armor=armor(target),flux=target.getCurrFlux();engine.applyDamage(target,point,damage,type,0,false,false,source);if(total>0)HiNuGrapple.punchLanded(source,root);row.put("nativeArmorHullDamage",Math.max(0,hull-target.getHitpoints())+Math.max(0,armor-armor(target)));row.put("nativeFluxGain",Math.max(0,target.getCurrFlux()-flux));row.put("phase","DAMAGE");row.put("damageAt",age);damaged=true;engine.addHitParticle(point,root.getVelocity(),42+18*power,1,.16f,new Color(160,220,255));engine.addFloatingText(point,"\u5b95\u673a",18,new Color(150,230,255),root,0,0);}
   if(age<PUSH_DELAY)return false;float t=Math.min(1,(age-PUSH_DELAY)/PUSH_TIME),p=t*t*(3-2*t),want=total*p,dv=Math.max(0,want-delivered);root.getVelocity().translate(direction.x*dv,direction.y*dv);delivered+=dv;row.put("knockbackDeltaV",delivered);row.put("pushProgress",t);row.put("phase",t>=1?"DONE":"KNOCKBACK");return t>=1;
  }
 }
 private static float armor(ShipAPI ship){if(ship.getArmorGrid()==null)return 0;float value=0;for(float[] r:ship.getArmorGrid().getGrid())for(float a:r)value+=a;return value;}
 private static final class WeaponEffect {
  final WeaponAPI weapon;final float min,max,decay,buildup,ammo;float remaining,stun;boolean reloaded;float writtenMin,writtenMax,writtenDecay,writtenBuildup,writtenAmmo;
  WeaponEffect(WeaponAPI w){weapon=w;w.ensureClonedSpec();var spec=w.getSpec();min=spec.getMinSpread();max=spec.getMaxSpread();decay=spec.getSpreadDecayRate();buildup=spec.getSpreadBuildup();ammo=w.getAmmoTracker()==null?0:w.getAmmoTracker().getAmmoPerSecond();}
  void refresh(float power){remaining=Math.max(remaining,3+power);stun=Math.max(stun,.65f+.35f*power);reloaded=false;}
  void step(float dt,boolean local){remaining-=dt;stun=Math.max(0,stun-dt);if(local&&weapon.getCooldownRemaining()>0)weapon.setRemainingCooldownTo(weapon.getCooldownRemaining()+dt*.35f);}
  void apply(boolean local){if(!reloaded){weapon.setRemainingCooldownTo(Math.max(weapon.getCooldownRemaining(),Math.min(5,Math.max(.9f,weapon.getCooldown()*1.5f))));reloaded=true;}if(stun>0){weapon.setForceNoFireOneFrame(true);weapon.stopFiring();}
   var spec=weapon.getSpec();writtenMin=Math.max(2.5f,min*3);writtenMax=Math.max(writtenMin+4,max*3);writtenDecay=decay*.5f;writtenBuildup=Math.max(1,buildup*3);spec.setMinSpread(writtenMin);spec.setMaxSpread(writtenMax);spec.setSpreadDecayRate(writtenDecay);spec.setSpreadBuildup(writtenBuildup);if(local&&weapon.getAmmoTracker()!=null){writtenAmmo=ammo*.5f;weapon.getAmmoTracker().setAmmoPerSecond(writtenAmmo);}
  }
  void close(){var s=weapon.getSpec();if(s.getMinSpread()==writtenMin)s.setMinSpread(min);if(s.getMaxSpread()==writtenMax)s.setMaxSpread(max);if(s.getSpreadDecayRate()==writtenDecay)s.setSpreadDecayRate(decay);if(s.getSpreadBuildup()==writtenBuildup)s.setSpreadBuildup(buildup);if(weapon.getAmmoTracker()!=null&&weapon.getAmmoTracker().getAmmoPerSecond()==writtenAmmo)weapon.getAmmoTracker().setAmmoPerSecond(ammo);}
 }
 private static final class Effect {
  final ShipAPI target;final Map<WeaponAPI,WeaponEffect> weapons=new IdentityHashMap<>();float stun,remaining;boolean local;Vector2f point;
  Effect(ShipAPI target){this.target=target;}
  void step(float dt){weapons.values().removeIf(w->{w.step(dt,local);if(w.remaining<=0){w.close();return true;}return false;});}
  void apply(){var stats=target.getMutableStats();if(!local){stats.getBallisticAmmoRegenMult().modifyMult(MOD,.5f);stats.getEnergyAmmoRegenMult().modifyMult(MOD,.5f);stats.getMissileAmmoRegenMult().modifyMult(MOD,.5f);stats.getBallisticRoFMult().modifyMult(MOD,.65f);stats.getEnergyRoFMult().modifyMult(MOD,.65f);stats.getMissileRoFMult().modifyMult(MOD,.65f);}for(WeaponEffect w:weapons.values())w.apply(local);
   Map<String,Object> s=new LinkedHashMap<>();s.put("active",true);s.put("scope",local?"LOCAL":"WHOLE_SHIP");s.put("regionRadius",local?LOCAL_RADIUS:0);s.put("stunRemaining",stun);s.put("remaining",remaining);s.put("ammoRegenMultiplier",.5f);s.put("fireRateMultiplier",.65f);s.put("maxRecoilMultiplier",3);s.put("recoilBuildupMultiplier",3);s.put("affectedWeapons",weapons.size());s.put("slots",weapons.keySet().stream().map(w->w.getSlot().getId()).sorted().toList());target.setCustomData(KEY,Collections.unmodifiableMap(s));
  }
  void close(){for(WeaponEffect w:weapons.values())w.close();weapons.clear();var s=target.getMutableStats();s.getBallisticAmmoRegenMult().unmodify(MOD);s.getEnergyAmmoRegenMult().unmodify(MOD);s.getMissileAmmoRegenMult().unmodify(MOD);s.getBallisticRoFMult().unmodify(MOD);s.getEnergyRoFMult().unmodify(MOD);s.getMissileRoFMult().unmodify(MOD);target.removeCustomData(KEY);}
 }
}
