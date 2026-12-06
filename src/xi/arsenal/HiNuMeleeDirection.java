package xi.arsenal;
import com.fs.starfarer.api.combat.*;

/** Angle routing and physical left-hand clearance, independent of energy-shield on/off. */
public final class HiNuMeleeDirection {
 public enum Style { FRONT, RIGHT_SWING, LEFT_SWING }
 public record Choice(boolean reachable,Style style,HiNuUnarmedPose.Hand hand,float bearing) { }
 private HiNuMeleeDirection(){}
 public static boolean hasLeftShield(CombatEngineAPI engine,ShipAPI ship){
  for(ShipAPI m:ship.getChildModulesCopy())if(m!=null&&m.getParentStation()==ship&&m.getStationSlot()!=null&&"SHIELD_L".equals(m.getStationSlot().getId())&&(engine==null?!m.wasRemoved():LiveBattle.inPlay(engine,m)))return true;
  return false;
 }
 public static Choice choose(float bearing,boolean shield,boolean nextLeft,Style previous){
  float b=BimanualRifleKinematics.shortest(0,bearing);if(Math.abs(b)>125)return new Choice(false,Style.FRONT,HiNuUnarmedPose.Hand.RIGHT,b);
  boolean right=b< -22||previous==Style.RIGHT_SWING&&b< -16;
  boolean left=b>22||previous==Style.LEFT_SWING&&b>16;
  if(right)return new Choice(true,Style.RIGHT_SWING,HiNuUnarmedPose.Hand.RIGHT,b);
  if(left)return new Choice(true,shield?Style.FRONT:Style.LEFT_SWING,shield?HiNuUnarmedPose.Hand.RIGHT:HiNuUnarmedPose.Hand.LEFT,b);
  return new Choice(true,Style.FRONT,!shield&&nextLeft?HiNuUnarmedPose.Hand.LEFT:HiNuUnarmedPose.Hand.RIGHT,b);
 }
 public record Frame(float yaw,float joint,float weight) { }
 private static float ease(float x){float t=Math.max(0,Math.min(1,x));return t*t*t*(10+t*(-15+6*t));}
 private static Frame frame(float yaw,float joint,float weight,float limit){return new Frame(yaw,Math.max(-limit,Math.min(limit,joint)),weight);}
 public static Frame swing(Style style,float age,float windup,float strike,float follow,float recovery,float bearing,float palmAngle,float rest){
  boolean right=style==Style.RIGHT_SWING;float load=right?40:-40,impact=right?-42:42,loadJoint=right?45:-45;
  float limit=style==Style.LEFT_SWING?54:85,goal=Math.max(-limit,Math.min(limit,BimanualRifleKinematics.shortest(impact,bearing)-palmAngle));
  if(age<windup){float t=ease(age/windup);return frame(load*t,rest+(loadJoint-rest)*t,t,limit);}
  if(age<windup+strike){float u=Math.max(0,Math.min(1,(age-windup)/strike)),t=u*u*(3-2*u);return frame(load+(impact-load)*t,loadJoint+(goal-loadJoint)*t,1,limit);}
  float extra=right?-5:5;
  if(age<windup+strike+follow){float t=ease((age-windup-strike)/follow);return frame(impact+extra*t,goal-extra*t,1,limit);}
  float t=ease((age-windup-strike-follow)/recovery);return frame((impact+extra)*(1-t),(goal-extra)*(1-t)+rest*t,1-t,limit);
 }
}
