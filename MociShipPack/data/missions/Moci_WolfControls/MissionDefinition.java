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
        api.setFleetTagline(FleetSide.ENEMY, "Z 高达与鞭笞者级护卫舰");
        api.addBriefingItem("1 爪形近身格斗  2 展开大锤  |  按住 Shift 持续冲刺  双击方向键紧急闪避");
        api.addBriefingItem("爪形用方向+左键触发冲刺与擒拿派生，S+右键展开手炮，快速 S 再 W 进入弹反。");
        api.addBriefingItem("锤形按左键或 W+左键起手连击，段内点右键可在第三段突刺后衔接双手重锤；A/D+左键发动追击型锤法。");
        api.addBriefingItem("空格发射尾刃自动寻隙打击；R 锁定敌舰后优先追踪该目标，F 切换限制解除。");
        api.addToFleet(FleetSide.PLAYER, "Moci_ASW_G_08_Standard", FleetMemberType.SHIP, "巴巴托斯-天狼座帝皇型", true);
        api.addToFleet(FleetSide.ENEMY, "Moci_MSZ_006_Base", FleetMemberType.SHIP, false);
        api.addToFleet(FleetSide.ENEMY, "lasher_Standard", FleetMemberType.SHIP, false);
        api.initMap(-4000f, 4000f, -4000f, 4000f);
    }
}
