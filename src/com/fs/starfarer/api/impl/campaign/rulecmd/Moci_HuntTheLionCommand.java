package com.fs.starfarer.api.impl.campaign.rulecmd;

import java.util.List;
import java.util.Map;

import org.lwjgl.input.Keyboard;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.InteractionDialogImageVisual;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl;
import com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl.OptionId;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.intel.bar.BarEventDialogPlugin;
import com.fs.starfarer.api.impl.campaign.rulecmd.missions.BarCMD;
import com.fs.starfarer.api.util.Misc;

import data.scripts.campaign.bar.Moci_HuntTheLionBarEvent;
import data.scripts.campaign.missionplugin.Moci_HuntTheLionMissionPlugin;

/** 猎杀雄狮的酒吧入口和舰队通讯。故事点的确认和扣除由原版 SetStoryOption 处理。 */
public class Moci_HuntTheLionCommand extends BaseCommandPlugin {
    @Override
    public boolean execute(String ruleId, InteractionDialogAPI dialog, List<Misc.Token> params,
                           Map<String, MemoryAPI> memoryMap) {
        if (dialog == null || dialog.getInteractionTarget() == null || params == null || params.isEmpty()) {
            return false;
        }
        String command = params.get(0).getString(memoryMap);
        switch (command) {
            case "canShowBar":
                return Moci_HuntTheLionMissionPlugin.canOfferAtBar(dialog.getInteractionTarget().getMarket());
            case "openBar":
                return openBarEvent(dialog, memoryMap);
            case "canContactCourier":
                return courierMission(dialog) != null;
            case "courierDeceive":
            case "courierSpook":
                Moci_HuntTheLionMissionPlugin mission = courierMission(dialog);
                if (mission == null) {
                    return false;
                }
                if ("courierDeceive".equals(command)) {
                    mission.resolveCourierByDeception();
                } else {
                    mission.resolveCourierByDeliberateAlert();
                }
                prepareDeparture(dialog, memoryMap);
                return true;
            case "engageCourier":
                engageCourier(dialog);
                return true;
            case "showBroadcast":
                showBroadcast(dialog);
                return true;
            default:
                return false;
        }
    }

    private static boolean openBarEvent(InteractionDialogAPI dialog, Map<String, MemoryAPI> memoryMap) {
        MemoryAPI memory = getEntityMemory(memoryMap);
        if (!(memory.get("$BarCMD") instanceof BarCMD cmd)) {
            return false;
        }
        // 选择字符串选项时 BarCMD 临时交回了规则插件，离开时要恢复酒吧自己的选项处理器。
        memory.unset("$BarCMD");
        BarEventDialogPlugin plugin = new BarEventDialogPlugin(cmd, cmd, new Moci_HuntTheLionBarEvent(), memoryMap);
        dialog.setPlugin(plugin);
        plugin.init(dialog);
        return true;
    }

    private static Moci_HuntTheLionMissionPlugin courierMission(InteractionDialogAPI dialog) {
        if (!(dialog.getInteractionTarget() instanceof CampaignFleetAPI fleet)
                || !fleet.getMemoryWithoutUpdate().getBoolean(Moci_HuntTheLionMissionPlugin.FLEET_TAG_COURIER)) {
            return null;
        }
        Moci_HuntTheLionMissionPlugin mission = Moci_HuntTheLionMissionPlugin.getActiveInstance();
        return mission != null && mission.isActiveCourier(fleet) ? mission : null;
    }

    private static void engageCourier(InteractionDialogAPI dialog) {
        // EndConversation NO_CONTINUE 已重建原版交战菜单。追击、无可用舰船及需二次确认时保留原版选择。
        OptionPanelAPI options = dialog.getOptionPanel();
        if (dialog.getPlugin() instanceof FleetInteractionDialogPluginImpl encounter
                && options.hasOption(OptionId.ENGAGE) && !options.hasOption(OptionId.PURSUE)
                && !options.optionHasConfirmDelegate(OptionId.ENGAGE)
                && Global.getSector().getPlayerFleet().getFleetData().getCombatReadyMembersListCopy()
                        .stream().anyMatch(member -> !member.isAlly())) {
            encounter.optionSelected(null, OptionId.ENGAGE);
        }
    }

    private static void prepareDeparture(InteractionDialogAPI dialog, Map<String, MemoryAPI> memoryMap) {
        // 其他敌舰在场时保留切回交战菜单的原版选项。单独遇到勤务船时，在下一次点击执行原版
        // LEAVE。0.985 会在通讯回调中检查对话是否已关闭，直接嵌套调用 LEAVE 会重复清理战斗。
        if (dialog.getPlugin() instanceof FleetInteractionDialogPluginImpl encounter
                && encounter.getContext() instanceof FleetEncounterContextPlugin context
                && !context.isEngagedInHostilities()) {
            BattleAPI battle = context.getBattle();
            if (battle != null && battle.isPlayerInvolved() && battle.getNonPlayerSide().size() == 1) {
                new EndConversation().execute(null, dialog, Misc.tokenize("DO_NOT_FIRE"), memoryMap);
                OptionPanelAPI options = dialog.getOptionPanel();
                options.clearOptions();
                options.addOption(Moci_CampaignTextCommand.text("common.continue", "继续"), OptionId.LEAVE);
                options.setShortcut(OptionId.LEAVE, Keyboard.KEY_ESCAPE, false, false, false, true);
            }
        }
    }

    private static void showBroadcast(InteractionDialogAPI dialog) {
        // OpenCommLink 运行完毕后引擎会补上指挥官头像。本次通讯只显示卫队徽标。
        dialog.getInteractionTarget().getMemoryWithoutUpdate()
                .set(FleetInteractionDialogPluginImpl.DO_NOT_AUTO_SHOW_FC_PORTRAIT, true, 0f);
        String logo = Global.getSector().getFaction(Factions.LIONS_GUARD).getLogo();
        SpriteAPI sprite = Global.getSettings().getSprite(logo);
        dialog.getVisualPanel().showImageVisual(new InteractionDialogImageVisual(
                logo, sprite.getWidth(), sprite.getHeight()));
    }
}
