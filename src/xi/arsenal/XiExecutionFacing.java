package xi.arsenal;
import com.fs.starfarer.api.combat.*;
import java.util.Map;
/** Native angular acceleration turns the complete mecha; no bone or hull angle teleport. */
public final class XiExecutionFacing {
 public static float error(ShipAPI ship,ShipAPI target){float bearing=(float)Math.toDegrees(Math.atan2(target.getLocation().y-ship.getLocation().y,target.getLocation().x-ship.getLocation().x));return ((bearing-ship.getFacing()+540)%360)-180;}
 public static boolean ready(ShipAPI ship,ShipAPI target){return Math.abs(error(ship,target))<=4&&Math.abs(ship.getAngularVelocity())<=8;}
 public static void advance(ShipAPI ship,ShipAPI target){
  float e=error(ship,target),w=ship.getAngularVelocity();
  float accel=Math.max(1,ship.getMutableStats().getTurnAcceleration().getModifiedValue()),max=Math.max(1,ship.getMutableStats().getMaxTurnRate().getModifiedValue());
  float desired=Math.copySign(Math.min(max,(float)Math.sqrt(2*accel*Math.abs(e))*.65f),e);
  if(Math.abs(e)<.5f)desired=0;
  float correction=desired-w;
  if(Math.abs(correction)>.75f){ShipCommand turn=correction>0?ShipCommand.TURN_LEFT:ShipCommand.TURN_RIGHT;ship.giveCommand(turn,null,0);ship.blockCommandForOneFrame(correction>0?ShipCommand.TURN_RIGHT:ShipCommand.TURN_LEFT);}
  else{ship.blockCommandForOneFrame(ShipCommand.TURN_LEFT);ship.blockCommandForOneFrame(ShipCommand.TURN_RIGHT);}
 }
 public static Map<String,Object> status(ShipAPI ship,ShipAPI target){return Map.of("facing",ship.getFacing(),"errorDegrees",error(ship,target),"angularVelocity",ship.getAngularVelocity(),"ready",ready(ship,target),"policy","NATIVE_TURN_COMMANDS_BEFORE_EXECUTION_FIRE");}
}
