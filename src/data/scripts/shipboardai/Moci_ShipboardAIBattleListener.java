package data.scripts.shipboardai;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CombatDamageData;
import com.fs.starfarer.api.campaign.EngagementResultForFleetAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.shipboardai.Moci_ShipboardAIConfigLoader;
import data.hullmods.shipboardai.Moci_ShipboardAIManager;
import data.scripts.campaign.Moci_BattleExperienceListener;
import data.scripts.util.Moci_TextLoader;

import java.util.Map;

/** 舰载 AI 跟随舰船，结算时只奖励仍在玩家舰队中的装机成员。 */
public class Moci_ShipboardAIBattleListener extends Moci_BattleExperienceListener {
    @Override
    protected String recipientId(FleetMemberAPI member) {
        return Moci_ShipboardAIConfigLoader.hasShipboardAISystem(member) ? member.getId() : null;
    }

    @Override
    protected boolean participated(EngagementResultForFleetAPI side, FleetMemberAPI member,
                                   CombatDamageData.DealtByFleetMember dealt) {
        return (dealt != null && !dealt.getDamage().isEmpty()) || super.participated(side, member, dealt);
    }

    @Override
    protected void awardExperience(Map<String, Float> gains) {
        var fleet = Global.getSector().getPlayerFleet();
        if (fleet == null) return;
        for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
            Float exp = gains.get(member.getId());
            if (exp == null || !Moci_ShipboardAIConfigLoader.hasShipboardAISystem(member)) continue;
            Moci_ShipboardAIManager.ExperienceGainResult result = Moci_ShipboardAIManager.addExperience(member, exp);
            if (result.applied && result.levelAfter > result.levelBefore) {
                Global.getSector().getCampaignUI().addMessage(
                        member.getShipName() + Moci_TextLoader.getText("code_Moci_ShipboardAIBattleListener", "t001", " 的舰载AI 升级到 ") + result.levelAfter + Moci_TextLoader.getText("code_Moci_ShipboardAIBattleListener", "t002", " 级"),
                        Misc.getHighlightColor()
                );
            }
        }
    }
}
