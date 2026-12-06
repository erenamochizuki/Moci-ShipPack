package data.missions.Moci_NZ666Saber;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.fleet.FleetGoal;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.mission.*;
import java.util.List;
import org.lwjgl.util.vector.Vector2f;

public class MissionDefinition implements MissionDefinitionPlugin {
    public void defineMission(MissionDefinitionAPI api) {
        api.initFleet(FleetSide.PLAYER,"",FleetGoal.ATTACK,false);
        api.initFleet(FleetSide.ENEMY,"",FleetGoal.ATTACK,true);
        api.setFleetTagline(FleetSide.PLAYER,"刹帝利");
        api.setFleetTagline(FleetSide.ENEMY,"统治者级装甲靶舰");
        api.addBriefingItem("部署刹帝利后，靶舰位于机体正前方。");
        api.addBriefingItem("选中光束军刀组，点击开火。");
        api.addToFleet(FleetSide.PLAYER,"Moci_NZ_666_base",FleetMemberType.SHIP,true);
        api.addToFleet(FleetSide.ENEMY,"dominator_Assault",FleetMemberType.SHIP,"装甲靶舰",false);
        api.initMap(-4000f,4000f,-4000f,4000f);
        api.addPlugin(new TargetRange());
    }

    public static class TargetRange extends BaseEveryFrameCombatPlugin {
        private CombatEngineAPI engine;
        private ShipAPI dummy;

        public void init(CombatEngineAPI engine) { this.engine = engine; }

        public void advance(float dt,List<InputEventAPI> events) {
            ShipAPI player = engine.getPlayerShip();
            if (engine.isPaused() || player == null || !"Moci_NZ_666".equals(player.getHullSpec().getHullId())) return;
            if (dummy == null) {
                double a = Math.toRadians(player.getFacing());
                Vector2f p = new Vector2f(player.getLocation().x+229f*(float)Math.cos(a),
                        player.getLocation().y+229f*(float)Math.sin(a));
                for (ShipAPI ship : engine.getShips()) {
                    if (ship.getOwner()==1 && "dominator".equals(ship.getHullSpec().getHullId())) {
                        dummy=ship;
                        break;
                    }
                }
                if (dummy == null) {
                    CombatFleetManagerAPI enemy=engine.getFleetManager(1);
                    if (enemy.getReservesCopy().isEmpty()) return;
                    dummy=enemy.spawnFleetMember((com.fs.starfarer.api.fleet.FleetMemberAPI)enemy.getReservesCopy().get(0),p,player.getFacing()+180f,0f);
                }
                if (dummy == null) return;
                dummy.getLocation().set(p);
                dummy.setFacing((player.getFacing()+180f)%360f);
                dummy.setShipAI(null);
                dummy.setHoldFire(true);
                for (WeaponAPI w : player.getAllWeapons()) {
                    if (!"SABER_L".equals(w.getSlot().getId())) continue;
                    int index=player.getWeaponGroupsCopy().indexOf(player.getWeaponGroupFor(w));
                    if (index>=0) player.giveCommand(ShipCommand.SELECT_GROUP,null,index);
                    break;
                }
            }
            if (!dummy.isAlive() || !engine.isEntityInPlay(dummy)) return;
            dummy.getVelocity().set(0f,0f);
            dummy.setAngularVelocity(0f);
            if (dummy.getShield()!=null && dummy.getShield().isOn()) dummy.getShield().toggleOff();
            for (WeaponAPI w : dummy.getAllWeapons()) w.setForceNoFireOneFrame(true);
            engine.maintainStatusForPlayerShip(this,null,"装甲靶舰",
                    "结构 "+Math.round(dummy.getHitpoints())+" / "+Math.round(dummy.getMaxHitpoints()),false);
        }
    }
}
