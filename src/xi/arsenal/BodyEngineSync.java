package xi.arsenal;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.loading.specs.EngineSlot;
import com.fs.starfarer.loading.specs.W;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;
import data.scripts.weapons.mech.Moci_MechTransformController;
import java.lang.reflect.Field;
import java.util.*;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/** One final-BODY transform for every articulated mech and every animation.
 * EngineSlotAPI has no mount-position setter. The exact verified 0.98 field
 * detaches the entity-local slot from its hull-shared W node before any write.
 * No guessed fields, hull-definition edits, fake flame or extra native tick. */
public final class BodyEngineSync extends BaseCombatLayeredRenderingPlugin implements Moci_CombatSink {
 public static final String KEY="xi.arsenal.bodyEngineSync";
 private static final Logger LOG=Global.getLogger(BodyEngineSync.class);
 private static boolean unavailableLogged;
 private final CombatEngineAPI engine;private final Map<ShipAPI,Rig> rigs=new IdentityHashMap<>();
 private int cursor;private boolean closed;private long samples;
 private BodyEngineSync(CombatEngineAPI engine){this.engine=engine;}
 public static void ensure(CombatEngineAPI engine){if(engine==null||engine.getCustomData().containsKey(KEY+".owner"))return;
  // 引擎内部字段只在 0.98 上核实过；对不上时整体停用喷口跟随，不让战斗崩溃。
  if(NodeBridge.NODE==null){if(!unavailableLogged){unavailableLogged=true;LOG.warn("[MOCI-ENGINE-SYNC] EngineSlot 节点字段不可用，机体喷口跟随已停用："+NodeBridge.FAILURE);}return;}
 BodyEngineSync own=new BodyEngineSync(engine);engine.getCustomData().put(KEY+".owner",own);Moci_CombatBus.register(own);engine.addLayeredRenderingPlugin(own);}
 public int order(){return ORDER_VISUAL+100;}
 public boolean owns(CombatEngineAPI engine){return this.engine==engine;}
 @Override public void advance(float amount,List<InputEventAPI> events){if(closed)return;if(engine.isCombatOver()){close();return;}
  rigs.entrySet().removeIf(e->{if(!live(e.getKey())){e.getValue().close();return true;}return false;});
  List<ShipAPI> ships=engine.getShips();int size=ships.size();for(int i=0;i<Math.min(size,16);i++){ShipAPI s=ships.get((cursor+i)%Math.max(1,size));if(!live(s)||rigs.containsKey(s)||s.getEngineController()==null||s.getEngineController().getShipEngines().isEmpty())continue;WeaponAPI body=s.getAllWeapons().stream().filter(w->w.getSlot()!=null&&"BODY".equals(w.getSlot().getId())&&w.isDecorative()).findFirst().orElse(null);if(body!=null&&s.getEngineController().getShipEngines().stream().allMatch(e->e.getEngineSlot() instanceof EngineSlot))rigs.put(s,new Rig(s,body));}
  cursor=(cursor+16)%Math.max(1,size);applyAll();
 }
 private boolean live(ShipAPI ship){return ship.isAlive()&&!ship.isHulk()&&!ship.wasRemoved()&&engine.isEntityInPlay(ship);}
 /** Pure late resampling before native engine glows/contrails render. No clocks,
  * callbacks, resource loading or phase transitions occur in this pass. */
 private void applyAll(){for(Rig r:rigs.values())r.apply();samples++;engine.getCustomData().put(KEY,Map.of("ships",rigs.size(),"samples",samples,"scope","Final BODY rigid transform; all pose producers; entity-only engine nodes"));}
 @Override public void advance(float amount){}
 @Override public EnumSet<CombatEngineLayers> getActiveLayers(){return EnumSet.of(CombatEngineLayers.BELOW_PLANETS);}
 @Override public float getRenderRadius(){return 1000000;}
 @Override public boolean isExpired(){return closed;}
 @Override public void render(CombatEngineLayers layer,ViewportAPI viewport){if(!closed)applyAll();}
 @Override public void close(){if(closed)return;closed=true;for(Rig r:rigs.values())r.close();rigs.clear();Moci_CombatBus.unregister(this);if(engine.getCustomData().get(KEY+".owner")==this)engine.getCustomData().remove(KEY+".owner");engine.getCustomData().remove(KEY);}
 private static Vector2f rotate(Vector2f p,float a){return BimanualRifleKinematics.rotate(p,a);}
 private final class Rig {
  final ShipAPI ship;final WeaponAPI body;final Vector2f bodyRest;final List<Mount> mounts=new ArrayList<>();
  Rig(ShipAPI ship,WeaponAPI body){this.ship=ship;this.body=body;bodyRest=new Vector2f(body.getSlot().getLocation());for(var e:ship.getEngineController().getShipEngines())mounts.add(new Mount((EngineSlot)e.getEngineSlot()));}
  void apply(){boolean transformed=Boolean.TRUE.equals(ship.getCustomData().get(Moci_MechTransformController.CUSTOM_PARTS_HIDDEN))||Boolean.TRUE.equals(ship.getCustomData().get(Moci_MechTransformController.CUSTOM_TRANSFORMED));float yaw=transformed?0:BimanualRifleKinematics.shortest(ship.getFacing()+body.getSlot().getAngle(),body.getCurrAngle());Vector2f pivot=transformed?bodyRest:rotate(Vector2f.sub(HiNuGripAnchors.renderOrigin(body),ship.getLocation(),null),-ship.getFacing());for(Mount m:mounts)m.apply(pivot,bodyRest,yaw);}
  void close(){for(Mount m:mounts)m.close();}
 }
 private static final class Mount {
  final EngineSlot slot;final W original,owned;final Vector2f base;final float angle;float writtenAngle;
  Mount(EngineSlot slot){this.slot=slot;original=slot.getNode();base=new Vector2f(original.\u00d200000());angle=slot.getAngle();owned=new W(original.o00000(),new Vector2f(base));NodeBridge.set(slot,owned);}
  void apply(Vector2f pivot,Vector2f rest,float yaw){if(slot.getNode()!=owned)return;owned.\u00d200000().set(Vector2f.add(pivot,rotate(Vector2f.sub(base,rest,null),yaw),null));writtenAngle=angle+yaw;slot.setAngle(writtenAngle);}
  void close(){if(slot.getNode()!=owned)return;NodeBridge.set(slot,original);if(Math.abs(BimanualRifleKinematics.shortest(slot.getAngle(),writtenAngle))<.01f)slot.setAngle(angle);}
 }
 private static final class NodeBridge {
  static String FAILURE;
  static final Field NODE=field();
  private static Field field(){try{Field f=EngineSlot.class.getDeclaredField("\u00f4O0000");if(f.getType()!=W.class){FAILURE="0.98 engine node descriptor mismatch";return null;}f.setAccessible(true);return f;}catch(ReflectiveOperationException|RuntimeException e){FAILURE=String.valueOf(e);return null;}}
  static void set(EngineSlot slot,W node){try{NODE.set(slot,node);}catch(IllegalAccessException e){throw new IllegalStateException("Cannot detach entity-local engine node",e);}}
 }
}
