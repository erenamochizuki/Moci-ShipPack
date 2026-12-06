package data.missions.Moci_Goose3D;

import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.fleet.FleetGoal;
import com.fs.starfarer.api.fleet.FleetMemberType;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.mission.FleetSide;
import com.fs.starfarer.api.mission.MissionDefinitionAPI;
import com.fs.starfarer.api.mission.MissionDefinitionPlugin;
import java.util.List;

public class MissionDefinition implements MissionDefinitionPlugin {
    public void defineMission(MissionDefinitionAPI api) {
        api.initFleet(FleetSide.PLAYER, "", FleetGoal.ATTACK, false);
        api.initFleet(FleetSide.ENEMY, "", FleetGoal.ATTACK, true);
        api.setFleetTagline(FleetSide.PLAYER, "佩涅罗佩·三维模型演示");
        api.setFleetTagline(FleetSide.ENEMY, "不会还击的靶舰");
        api.addBriefingItem("机体的贴图已隐藏，画面上看到的是三维模型。转向时自动侧倾，飞行装甲漂移时侧滚一整圈。");
        api.addBriefingItem("I 和 K 调俯仰，J 和 L 调侧滚，N 和 M 调偏航，左右方括号键缩放。");
        api.addBriefingItem("P 开关自动旋转，Home 复位，B 开关参考方块。");
        api.addToFleet(FleetSide.PLAYER, "Moci_RX_104FF_goose3d_Demo", FleetMemberType.SHIP, true);
        api.addToFleet(FleetSide.ENEMY, "dominator_Assault", FleetMemberType.SHIP, "靶舰", false);
        api.initMap(-4000f, 4000f, -4000f, 4000f);
        api.addPlugin(new PassiveTarget());
    }

    public static class PassiveTarget extends BaseEveryFrameCombatPlugin {
        private CombatEngineAPI engine;

        public void init(CombatEngineAPI engine) {
            this.engine = engine;
        }

        public void advance(float dt, List<InputEventAPI> events) {
            if (engine == null || engine.isPaused()) return;
            for (ShipAPI ship : engine.getShips()) {
                if (ship.getOwner() != 1) continue;
                if (ship.getShipAI() != null) ship.setShipAI(null);
                for (WeaponAPI weapon : ship.getAllWeapons()) weapon.setForceNoFireOneFrame(true);
            }
        }
    }
}
