package data.scripts.combatsquad;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCampaignEventListener;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CombatDamageData;
import com.fs.starfarer.api.campaign.EngagementResultForFleetAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.EngagementResultAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;

import java.util.LinkedHashMap;
import java.util.Map;
import data.hullmods.combatsquad.Moci_CombatSquadPilotConfig;
import data.hullmods.combatsquad.Moci_PilotManager;
import data.hullmods.combatsquad.Moci_PilotTraining;

/**
 * 仿照骤雨wingcom的armaa_wingmanPromotion设计的战斗监听器
 * 专门处理CombatSquad机师的战斗后经验奖励
 */
public class Moci_CombatSquadBattleListener extends BaseCampaignEventListener implements EveryFrameScript {
    
    public Moci_CombatSquadBattleListener() { 
        super(true); 
    }
    
    private transient int numEngagements;
    private transient BattleAPI currentBattle;
    private transient Map<String, Float> contributions;
    
    @Override
    public boolean runWhilePaused() {
        return false;
    }
    
    @Override
    public boolean isDone() { 
        return false; 
    }
    
    @Override
    public void advance(float amount) {
        // 无需处理
    }
    
    @Override
    public void reportPlayerEngagement(EngagementResultAPI result) {
        if (result == null || !enabled()) return;
        BattleAPI battle = result.getBattle();
        if (contributions == null || (currentBattle != null && battle != null && currentBattle != battle)) {
            contributions = new LinkedHashMap<>();
            numEngagements = 0;
        }
        if (battle != null) currentBattle = battle;
        numEngagements++;
        EngagementResultForFleetAPI side = result.getWinnerResult().isPlayer()
                ? result.getWinnerResult() : result.getLoserResult();
        // 原版会把后续战果合并进第一轮的伤害对象。在本轮回调里只保存数值，避免重复计算。
        for (FleetMemberAPI member : Global.getSector().getPlayerFleet().getFleetData().getMembersListCopy()) {
            if (!member.getVariant().hasHullMod("Moci_CombatSquad") || !isParticipated(member, side)) continue;
            PersonAPI commander = member.getCaptain();
            if (commander == null || commander.isDefault() || commander.getId() == null) continue;
            contributions.merge(commander.getId(), damageScore(result.getLastCombatDamageData(), member), Float::sum);
        }
    }

    private static boolean enabled() {
        return Global.getSector() != null && Moci_CombatSquadPilotConfig.isPilotSystemEnabled()
                && Moci_CombatSquadPilotConfig.useDynamicPilots();
    }

    @Override
    public void reportBattleOccurred(CampaignFleetAPI primaryWinner, BattleAPI battle) {
        if (contributions == null || !battle.isPlayerInvolved() || (currentBattle != null && currentBattle != battle)) return;
        Map<String, Float> scores = contributions;
        int rounds = numEngagements;
        contributions = null;
        currentBattle = null;
        numEngagements = 0;
        if (!enabled()) return;
        boolean won = battle.getPlayerSide().contains(primaryWinner);
        for (var entry : scores.entrySet()) {
            awardPilotExperience(entry.getKey(), calculateExpGain(entry.getValue(), won, rounds));
        }
    }

    private boolean isParticipated(FleetMemberAPI member, EngagementResultForFleetAPI playerResult) {
        return playerResult.getDeployed().contains(member)
                || playerResult.getDestroyed().contains(member)
                || playerResult.getDisabled().contains(member)
                || playerResult.getRetreated().contains(member);
    }

    /**
     * 计算舰船的伤害贡献
     */
    private static float damageScore(CombatDamageData data, FleetMemberAPI member) {
        CombatDamageData.DealtByFleetMember dealt = data == null ? null : data.getDealt().get(member);
        if (dealt == null) return 0f;
        float damage = 0f;
        for (var target : dealt.getDamage().values()) damage += target.hullDamage;
        float strength = member.getMemberStrength();
        return strength > 0f ? damage / strength : damage;
    }

    /**
     * 经验计算公式与舰载AI保持一致
     */
    private float calculateExpGain(float damageScore, boolean isWin, int rounds) {
        float base = 25f;
        float damageBonus = Math.min(220f, Math.max(0f, damageScore / 6f));
        float winMult = isWin ? 1.35f : 1f;
        float engagementMult = 1f + Math.min(0.3f, rounds * 0.05f);
        return (base + damageBonus) * winMult * engagementMult;
    }

    /**
     * 为机师编队奖励经验
     */
    private void awardPilotExperience(String commanderId, float expGain) {

        // 获取编队规模
        Integer squadSize = Moci_PilotManager.getSquadSize(commanderId);
        if (squadSize == null || squadSize <= 0) {
            return;
        }

        float baseBattleExp = Moci_PilotTraining.ExperienceEvent.BATTLE_VICTORY.getBaseExperience();
        if (baseBattleExp <= 0f || expGain <= 0f) {
            return;
        }

        // 为每个机师奖励经验
        for (int pilotIndex = 0; pilotIndex < squadSize; pilotIndex++) {
            Moci_PilotTraining.addExperience(commanderId, pilotIndex,
                    Moci_PilotTraining.ExperienceEvent.BATTLE_VICTORY, expGain / baseBattleExp, true);
        }
    }
} 
