package data.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.loading.VariantSource;

import java.util.List;

public final class MociRecoverableShipHelper {
    public static final String KEY_FORCE_RECOVERABLE_MEMBER = "$moci_force_recoverable_member";
    public static final String KEY_FORCE_RECOVERABLE_MEMBER_ID = "$moci_force_recoverable_member_id";
    private static final String KEY_PRIORITY_RECOVERY = "$moci_priority_recovery";
    private static final String KEY_CLEAR_SMODS_ON_RECOVERY = "$moci_clear_smods_on_recovery";

    private MociRecoverableShipHelper() {
    }

    public static void markFleetFlagshipForRecovery(CampaignFleetAPI fleet) {
        if (fleet == null) {
            return;
        }
        markFleetMemberForRecovery(fleet, fleet.getFlagship());
    }

    public static void markFleetMemberForRecovery(CampaignFleetAPI fleet, FleetMemberAPI member) {
        if (fleet == null || member == null) {
            return;
        }
        ensureMemberVariantAlwaysRecoverable(member);
        fleet.getMemoryWithoutUpdate().set(KEY_FORCE_RECOVERABLE_MEMBER, true);
        fleet.getMemoryWithoutUpdate().set(KEY_FORCE_RECOVERABLE_MEMBER_ID, member.getId());
        fleet.getMemoryWithoutUpdate().unset(KEY_PRIORITY_RECOVERY);
        fleet.getMemoryWithoutUpdate().unset(KEY_CLEAR_SMODS_ON_RECOVERY);
    }

    /** 大型任务战专用。即使原版普通打捞名单已满，也保留指定的任务船。 */
    public static void prioritizeMissionShipForRecovery(CampaignFleetAPI fleet, FleetMemberAPI member, boolean clearSMods) {
        if (fleet == null || member == null) {
            return;
        }
        markFleetMemberForRecovery(fleet, member);
        fleet.getMemoryWithoutUpdate().set(KEY_PRIORITY_RECOVERY, true);
        fleet.getMemoryWithoutUpdate().set(KEY_CLEAR_SMODS_ON_RECOVERY, clearSMods);
    }

    public static void ensureMemberVariantAlwaysRecoverable(FleetMemberAPI member) {
        if (member == null || member.getVariant() == null) {
            return;
        }
        member.setVariant(member.getVariant().clone(), false, true);
        member.getVariant().setSource(VariantSource.REFIT);
        member.getVariant().addTag(Tags.VARIANT_ALWAYS_RECOVERABLE);
        member.getVariant().removeTag(Tags.VARIANT_UNBOARDABLE);
        member.getVariant().removeTag(Tags.VARIANT_UNRESTORABLE);
    }

    public static boolean isMemberVariantAlwaysRecoverable(FleetMemberAPI member) {
        return member != null
                && member.getVariant() != null
                && member.getVariant().hasTag(Tags.VARIANT_ALWAYS_RECOVERABLE);
    }

    public static boolean isMarkedRecoverableTarget(SectorEntityToken interactionTarget) {
        if (!(interactionTarget instanceof CampaignFleetAPI)) {
            return false;
        }
        return isMarkedRecoverableFleet((CampaignFleetAPI) interactionTarget);
    }

    public static boolean isMarkedRecoverableFleet(CampaignFleetAPI fleet) {
        if (fleet == null) {
            return false;
        }
        return fleet.getMemoryWithoutUpdate().getBoolean(KEY_FORCE_RECOVERABLE_MEMBER)
                && getForcedRecoverableMemberId(fleet) != null;
    }

    public static String getForcedRecoverableMemberId(CampaignFleetAPI fleet) {
        if (fleet == null) {
            return null;
        }
        String id = fleet.getMemoryWithoutUpdate().getString(KEY_FORCE_RECOVERABLE_MEMBER_ID);
        if (id == null || id.trim().isEmpty()) {
            return null;
        }
        return id;
    }

    public static FleetMemberAPI findForcedRecoverableMember(CampaignFleetAPI fleet) {
        String id = getForcedRecoverableMemberId(fleet);
        if (fleet == null || id == null) {
            return null;
        }
        for (FleetMemberAPI member : fleet.getFleetData().getMembersListCopy()) {
            if (id.equals(member.getId())) {
                return member;
            }
        }
        return null;
    }

    static boolean hasPriorityRecovery(CampaignFleetAPI fleet) {
        return fleet != null && fleet.getMemoryWithoutUpdate().getBoolean(KEY_PRIORITY_RECOVERY);
    }

    static boolean shouldClearSModsOnRecovery(CampaignFleetAPI fleet) {
        return fleet != null && fleet.getMemoryWithoutUpdate().getBoolean(KEY_CLEAR_SMODS_ON_RECOVERY);
    }

    // 原版一般已清除敌舰 S 插，带有保留标记时才需补做。保留非 S 插的永久改装和 D 插。
    static void stripRemainingSMods(FleetMemberAPI member) {
        ShipVariantAPI variant = member.getVariant();
        if (variant == null || variant.getSMods().isEmpty()) {
            return;
        }
        variant = variant.clone();
        variant.setSource(VariantSource.REFIT);
        for (String modId : List.copyOf(variant.getSMods())) {
            variant.removePermaMod(modId);
        }
        member.setVariant(variant, false, true);
    }

    public static void clearForcedRecoverableMember(CampaignFleetAPI fleet) {
        if (fleet == null) {
            return;
        }
        fleet.getMemoryWithoutUpdate().unset(KEY_FORCE_RECOVERABLE_MEMBER);
        fleet.getMemoryWithoutUpdate().unset(KEY_FORCE_RECOVERABLE_MEMBER_ID);
        fleet.getMemoryWithoutUpdate().unset(KEY_PRIORITY_RECOVERY);
        fleet.getMemoryWithoutUpdate().unset(KEY_CLEAR_SMODS_ON_RECOVERY);
    }
}
