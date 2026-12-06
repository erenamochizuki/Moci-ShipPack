package data.missions.Moci_SinanjuRimLight;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.fleet.FleetGoal;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.mission.*;
import java.util.List;
import org.lwjgl.input.Keyboard;

public class MissionDefinition implements MissionDefinitionPlugin {
    public void defineMission(MissionDefinitionAPI api) {
        api.initFleet(FleetSide.PLAYER,"",FleetGoal.ATTACK,false);
        api.initFleet(FleetSide.ENEMY,"",FleetGoal.ATTACK,true);
        api.addToFleet(FleetSide.PLAYER,"Moci_Yamato_singularity_trial",FleetMemberType.SHIP,"大和号 · 奇点试飞",true);
        api.addToFleet(FleetSide.PLAYER,"Moci_MSN_06S_platinum_study",FleetMemberType.SHIP,false);
        api.addToFleet(FleetSide.PLAYER,"Moci_MSN_06S_platinum_singularity",FleetMemberType.SHIP,"奇点折跃 II",false);
        api.addBriefingItem("部署大和号或奇点折跃 II，启动舰船系统进行奇点折跃试飞。");
        api.setFleetTagline(FleetSide.PLAYER,"白金新安州");
        api.setFleetTagline(FleetSide.ENEMY,"照明试验空域");
        api.addBriefingItem("部署白金新安州后按 K 切换金光，观察轮廓与金纹。");
        api.initMap(-6000,6000,-6000,6000);
        api.addPlugin(new Studio());
    }

    public static class Studio extends BaseEveryFrameCombatPlugin {
        private CombatEngineAPI engine;
        public void init(CombatEngineAPI engine) { this.engine=engine; }
        public void advance(float amount,List<InputEventAPI> events) {
            engine.setCombatNotOverForAtLeast(3f);
            ShipAPI player=engine.getPlayerShip();
            if (player==null || !"Moci_MSN_06S_platinum_study".equals(player.getHullSpec().getHullId())) return;
            if (events==null) return;
            for(InputEventAPI event:events) {
                if(!event.isConsumed() && event.isKeyDownEvent() && event.getEventValue()==Keyboard.KEY_K) {
                    data.scripts.weapons.units.Moci_PlatinumGoldLight.toggle(player);
                    event.consume();
                }
            }
        }
    }
}
