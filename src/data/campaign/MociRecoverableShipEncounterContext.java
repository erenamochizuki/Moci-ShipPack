package data.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.DModManager;
import com.fs.starfarer.api.impl.campaign.FleetEncounterContext;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.loading.VariantSource;
import com.fs.starfarer.api.util.Misc;

import java.util.List;
import java.util.Random;

public class MociRecoverableShipEncounterContext extends FleetEncounterContext {
    @Override
    public List<FleetMemberAPI> getRecoverableShips(BattleAPI battle, CampaignFleetAPI winningFleet, CampaignFleetAPI otherFleet) {
        List<FleetMemberAPI> result = super.getRecoverableShips(battle, winningFleet, otherFleet);

        if (Misc.isPlayerOrCombinedContainingPlayer(otherFleet) || computePlayerContribFraction() <= 0f) {
            return result;
        }

        DataForEncounterSide winnerData = getDataFor(winningFleet);
        List<FleetMemberData> enemyCasualties = winnerData.getEnemyCasualties();
        boolean legacyRecovery = MociRecoverableShipHelper.isMarkedRecoverableFleet(otherFleet)
                && !MociRecoverableShipHelper.hasPriorityRecovery(otherFleet);

        for (FleetMemberData data : enemyCasualties) {
            FleetMemberAPI member = data.getMember();
            if (member == null || (data.getStatus() != Status.DISABLED && data.getStatus() != Status.DESTROYED)) {
                continue;
            }
            // 联合舰队不继承任务舰队的记忆，必须按伤亡记录找回原舰队。
            CampaignFleetAPI source = battle == null ? null : battle.getSourceFleet(member);
            if (source == null) {
                source = otherFleet;
            }
            boolean priority = MociRecoverableShipHelper.hasPriorityRecovery(source);
            if (!priority) {
                // 旧任务保持原有的整队标记和故事点打捞规则。
                if (!legacyRecovery) {
                    continue;
                }
                source = otherFleet;
            }
            boolean forced = member.getId() != null
                    && member.getId().equals(MociRecoverableShipHelper.getForcedRecoverableMemberId(source));
            if (!forced && (priority || !MociRecoverableShipHelper.isMemberVariantAlwaysRecoverable(member))) {
                continue;
            }
            if (Misc.isUnboardable(member)) {
                continue;
            }

            boolean clearSMods = priority && MociRecoverableShipHelper.shouldClearSModsOnRecovery(source);
            if (clearSMods) {
                MociRecoverableShipHelper.stripRemainingSMods(member);
            }
            if (result.contains(member) || getStoryRecoverableShips().contains(member)) {
                continue;
            }
            // 两版原版都会先准备残骸再限制名单长度。超过上限的旗舰不可重复抽取 D 插和武器。
            if (priority && member.getVariant().hasTag(Tags.SHIP_RECOVERABLE)) {
                result.add(member);
                recoverableShips.add(member); // 父类的战利品结算也需知道这艘船已处理。
                continue;
            }

            PersonAPI placeholderCaptain = Global.getFactory().createPerson();
            member.setCaptain(placeholderCaptain);

            ShipVariantAPI variant = member.getVariant();
            if (variant != null) {
                variant = variant.clone();
                variant.setSource(VariantSource.REFIT);
                variant.setOriginalVariant(null);
                member.setVariant(variant, false, true);
            }

            Random dModRandom = new Random(1000000L * member.getId().hashCode() + Global.getSector().getPlayerBattleSeed());
            dModRandom = Misc.getRandom(dModRandom.nextLong(), 5);
            DModManager.addDMods(data, false, Global.getSector().getPlayerFleet(), dModRandom);
            if (variant != null && DModManager.getNumDMods(variant) > 0) {
                DModManager.setDHull(variant);
            }

            float weaponProb = Global.getSettings().getFloat("salvageWeaponProb");
            float wingProb = Global.getSettings().getFloat("salvageWingProb");
            prepareShipForRecovery(member, false, true, clearSMods, weaponProb, wingProb, getSalvageRandom());

            getStoryRecoverableShips().add(member);
            Global.getLogger(MociRecoverableShipEncounterContext.class)
                    .info("Added forced recoverable ship to salvage list: " + member.getShipName());
        }

        return result;
    }
}
