package data.scripts.campaign.bar;

import java.util.Map;

import org.lwjgl.input.Keyboard;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.intel.bar.events.BaseBarEvent;
import com.fs.starfarer.api.util.Misc;

import data.scripts.campaign.missionplugin.Moci_HuntTheLionMissionPlugin;
import data.scripts.campaign.missionplugin.Moci_HuntTheLionMissionPlugin.WorldLine;
import data.scripts.impl.Moci_CampaignFeedback;
import data.scripts.util.Moci_TextLoader;

/** 由 AddBarEvents 放出邀约，只有收下数据平板才创建任务。 */
public class Moci_HuntTheLionBarEvent extends BaseBarEvent {
    private enum OptionId {
        ASK_DETAIL, PITCH_PLAN, ACCEPT, DECLINE, LEAVE
    }

    private WorldLine worldLine;

    @Override
    public boolean shouldShowAtMarket(MarketAPI market) {
        return Moci_HuntTheLionMissionPlugin.canOfferAtBar(market);
    }

    @Override
    public void init(InteractionDialogAPI dialog, Map<String, MemoryAPI> memoryMap) {
        super.init(dialog, memoryMap);
        done = false;
        noContinue = true;
        worldLine = Moci_HuntTheLionMissionPlugin.resolveCurrentWorldLine();

        // 同一位便装中间人。即使拒绝后再交谈，头像也不变，不显示军衔和所属部门。
        PersonAPI agent = Global.getSector().getFaction(Factions.INDEPENDENT)
                .createRandomPerson(FullName.Gender.MALE);
        agent.setPortraitSprite("graphics/portraits/portrait36.png");
        dialog.getInteractionTarget().setActivePerson(agent);
        dialog.getVisualPanel().showPersonInfo(agent, false, false);
        dialog.getVisualPanel().hideRankNamePost();

        String intro = switch (worldLine) {
            case PRE_STANDOFF -> "hunt_lion.bar_intro_pre";
            case HECTOR_REGIME -> "hunt_lion.bar_intro_hector";
            case ACHILLES_REGIME -> "hunt_lion.bar_intro_achilles";
            case DIKTAT_EXILE -> "hunt_lion.bar_intro_exile";
        };
        text.addPara(text(intro));
        options.clearOptions();
        options.addOption(text(worldLine == WorldLine.PRE_STANDOFF
                ? "hunt_lion.bar_option_ask_detail_pre" : "hunt_lion.bar_option_ask_detail_post"), OptionId.ASK_DETAIL);
        options.addOption(text("hunt_lion.bar_option_direct_pitch"), OptionId.PITCH_PLAN);
        addExitOption("hunt_lion.bar_option_decline", OptionId.DECLINE);
    }

    @Override
    public void optionSelected(String optionText, Object optionData) {
        if (!(optionData instanceof OptionId option)) {
            return;
        }
        options.clearOptions();
        switch (option) {
            case ASK_DETAIL -> {
                text.addPara(text(worldLine == WorldLine.PRE_STANDOFF
                        ? "hunt_lion.bar_detail_pre" : "hunt_lion.bar_detail_post"));
                options.addOption(text("hunt_lion.bar_option_after_detail_pitch"), OptionId.PITCH_PLAN);
                addExitOption("hunt_lion.bar_option_decline_after_detail", OptionId.DECLINE);
            }
            case PITCH_PLAN -> {
                text.addPara(text("hunt_lion.bar_plan_pitch"));
                options.addOption(text("hunt_lion.bar_option_accept"), OptionId.ACCEPT, Misc.getHighlightColor(), null);
                addExitOption("hunt_lion.bar_option_decline_pitch", OptionId.DECLINE);
            }
            case ACCEPT -> {
                if (shouldShowAtMarket(dialog.getInteractionTarget().getMarket())
                        && new Moci_HuntTheLionMissionPlugin(dialog).isInitializedSuccessfully()) {
                    Moci_CampaignFeedback.playMissionAccepted();
                    text.addPara(text("hunt_lion.bar_accepted"));
                } else {
                    text.addPara(text("hunt_lion.bar_start_failed"), Misc.getNegativeHighlightColor());
                }
                addExitOption("common.return_to_bar", OptionId.LEAVE);
            }
            case DECLINE -> {
                text.addPara(text("hunt_lion.bar_declined"));
                addExitOption("common.return_to_bar", OptionId.LEAVE);
            }
            case LEAVE -> {
                dialog.getInteractionTarget().setActivePerson(null);
                done = true;
            }
        }
    }

    private void addExitOption(String key, OptionId id) {
        options.addOption(text(key), id);
        options.setShortcut(id, Keyboard.KEY_ESCAPE, false, false, false, true);
    }

    private static String text(String key) {
        return Moci_TextLoader.getText("Moci_CampaignText", key);
    }
}
