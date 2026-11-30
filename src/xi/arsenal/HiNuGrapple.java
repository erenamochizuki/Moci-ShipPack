package xi.arsenal;
import com.fs.starfarer.api.combat.*;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/** Short contact-created grip: damped physical velocity constraint, never a position snap. */
public final class HiNuGrapple implements AutoCloseable {
 public static final String KEY="xi.arsenal.hinu.grapple";
 private final CombatEngineAPI engine;private final ShipAPI source,target,root;private final Vector2f contactLocal;private final boolean shield;private final boolean heavyAnchor;private final boolean continuousGrip;private Vector2f previousPalm;private float gap;private final float maximum;
 private final String modifier=KEY+"."+UUID.randomUUID();private boolean closed;private float age,maxGap;private String reason="holding";
 public static boolean eligible(ShipAPI source,ShipAPI target){ShipAPI r=target.getParentStation()==null?target:target.getParentStation();return !r.isStation()&&!r.isStationModule()&&!r.isCruiser()&&!r.isCapital()&&r.getMass()<=source.getMass()*2&&r.getCollisionRadius()<=200;}
 public HiNuGrapple(CombatEngineAPI e,ShipAPI s,ShipAPI t,HiNuMeleeContact.Touch touch){this(e,s,t,touch,.85f,false);}
 public HiNuGrapple(CombatEngineAPI e,ShipAPI s,ShipAPI t,HiNuMeleeContact.Touch touch,float maximum,boolean braceHeavy){this.maximum=maximum;continuousGrip=braceHeavy;heavyAnchor=braceHeavy&&!eligible(s,t);engine=e;source=s;target=t;root=t.getParentStation()==null?t:t.getParentStation();shield=touch.shield();if(root.getCustomData().containsKey(KEY))throw new IllegalStateException("Target already held");contactLocal=BimanualRifleKinematics.rotate(Vector2f.sub(touch.point(),target.getLocation(),null),-target.getFacing());root.setCustomData(KEY,this);root.getMutableStats().getAcceleration().modifyMult(modifier,0);root.getMutableStats().getMaxTurnRate().modifyMult(modifier,0);root.getMutableStats().getTurnAcceleration().modifyMult(modifier,0);}
 public static void punchLanded(ShipAPI source,ShipAPI root){Object value=root.getCustomData().get(KEY);if(value instanceof HiNuGrapple g&&g.source==source)g.release("punch landed");}
 public boolean shieldContact(){return shield;}
 public boolean anchorsHeavy(){return heavyAnchor;}
 public boolean active(){return !closed;}
 public Vector2f point(){return Vector2f.add(target.getLocation(),BimanualRifleKinematics.rotate(contactLocal,target.getFacing()),null);}
 public boolean advance(float dt,Vector2f palm){if(closed)return false;age+=dt;
  if(!source.isAlive()||source.isPhased()||!target.isAlive()||target.wasRemoved()||!root.isAlive()||root.isHulk()||root.isPhased()||!engine.isEntityInPlay(root)||root.getCustomData().get(KEY)!=this||age>maximum){release("invalid or expired");return false;}
  if(shield&&(target.getShield()==null||!target.getShield().isOn()||!target.getShield().isWithinArc(point()))){release("shield lost");return false;}
  Vector2f error=Vector2f.sub(palm,point(),null);gap=error.length();maxGap=Math.max(maxGap,gap);if(error.length()>90){release("out of reach");return false;}
  Vector2f anchorVelocity=new Vector2f(source.getVelocity());if(continuousGrip&&previousPalm!=null&&dt>.001f){anchorVelocity=Vector2f.sub(palm,previousPalm,null);anchorVelocity.scale(1/dt);if(anchorVelocity.length()>400)anchorVelocity.scale(400/anchorVelocity.length());}previousPalm=new Vector2f(palm);Vector2f velocity=Vector2f.sub(root.getVelocity(),anchorVelocity,null);float stiffness=continuousGrip?400:120,damping=continuousGrip?40:22;float ax=error.x*stiffness-velocity.x*damping,ay=error.y*stiffness-velocity.y*damping,length=(float)Math.hypot(ax,ay),scale=length>2200?2200/length:1;
  if(heavyAnchor)source.getVelocity().translate(-ax*scale*dt,-ay*scale*dt);else root.getVelocity().translate(ax*scale*dt,ay*scale*dt);root.setAngularVelocity(root.getAngularVelocity()*(float)Math.exp(-22*dt));return true;
 }
 public void release(String why){if(closed)return;reason=why;close();}
 public Map<String,Object> status(){Map<String,Object> s=new LinkedHashMap<>(Map.of("active",!closed,"age",age,"shield",shield,"maxGap",maxGap,"reason",reason,"positionWrites",0,"target",root.getHullSpec().getHullId(),"heavyAnchor",heavyAnchor));Vector2f p=point();s.put("point",List.of(p.x,p.y));s.put("gap",gap);s.put("continuousGrip",continuousGrip);return s;}
 public void close(){if(closed)return;closed=true;root.getMutableStats().getAcceleration().unmodify(modifier);root.getMutableStats().getMaxTurnRate().unmodify(modifier);root.getMutableStats().getTurnAcceleration().unmodify(modifier);if(root.getCustomData().get(KEY)==this)root.removeCustomData(KEY);}
}
