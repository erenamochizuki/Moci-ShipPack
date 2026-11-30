package data.missions.Moci_WolfControls;

import com.fs.starfarer.api.fleet.FleetGoal;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import com.fs.starfarer.api.mission.MissionDefinitionPlugin;

public class MissionDefinition implements MissionDefinitionPlugin {
    public void defineMission(MissionDefinitionAPI api) {
        api.initFleet(FleetSide.PLAYER, "", FleetGoal.ATTACK, false);
        api.initFleet(FleetSide.ENEMY, "", FleetGoal.ATTACK, true);
        api.setFleetTagline(FleetSide.PLAYER, "巴巴托斯-天狼座帝皇型 · 手动操纵");
        api.setFleetTagline(FleetSide.ENEMY, "Z 高达与征伐级（鞭笞者）");
        api.addBriefingItem("1 近身格斗  2 持械打击  |  按住 Shift 冲刺  双击方向闪避");
        api.addBriefingItem("爪形用方向+左键派生，S+右键展开手炮。空格操控尾刃。");
        api.addBriefingItem("锤形用 W+左键起手，左键续前三段。段内点一次右键，第三段突刺后接双手两锤。W+右键可直接起双手锤。");
        api.addBriefingItem("R 锁定敌舰后，各段攻击优先瞄准该舰。目标沉没后恢复鼠标瞄准。");
        api.addToFleet(FleetSide.PLAYER, "Moci_ASW_G_08_Standard", FleetMemberType.SHIP, "巴巴托斯-天狼座帝皇型", true);
        api.addToFleet(FleetSide.ENEMY, "Moci_MSZ_006_Base", FleetMemberType.SHIP, false);
        api.addToFleet(FleetSide.ENEMY, "lasher_Standard", FleetMemberType.SHIP, false);
        api.initMap(-4000f, 4000f, -4000f, 4000f);
    }
}
