package data.campaign;

import data.scripts.util.Moci_TextLoader;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.AICoreOfficerPlugin;
import com.fs.starfarer.api.campaign.econ.CommoditySpecAPI;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.impl.campaign.BaseAICoreOfficerPluginImpl;
import com.fs.starfarer.api.impl.campaign.ids.Personalities;
import com.fs.starfarer.api.impl.campaign.ids.Ranks;
import com.fs.starfarer.api.impl.campaign.ids.Skills;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;

import java.awt.Color;
import java.util.Random;

/**
 * 欧米茄·列克星敦AI核心插件实现
 * 一个极其强大的11级AI核心，拥有鲁莽的作战风格
 */
public class Moci_OmegaLexingtonAICorePlugin extends BaseAICoreOfficerPluginImpl implements AICoreOfficerPlugin {

    @Override
    public PersonAPI createPerson(String aiCoreId, String factionId, Random random) {
        PersonAPI person = Global.getFactory().createPerson();
        person.setFaction(factionId);
        person.setAICoreId(aiCoreId);
        
        CommoditySpecAPI spec = Global.getSettings().getCommoditySpec(aiCoreId);
        
        boolean isOmegaLexington = "Moci_AICore_Omega_Lexington".equals(aiCoreId);
        
        int points = 0;
        float mult = 1f;
        
        if (isOmegaLexington) {
            // 设置头像
            person.setPortraitSprite("graphics/portraits/Moci_omega_lexington_portrait.png");
            person.setName(new FullName(spec.getName(), "", FullName.Gender.ANY));
            person.setId("Moci_Omega_Lexington");
            person.getName().setFirst(Moci_TextLoader.getText("code_Moci_OmegaLexingtonAICorePlugin", "t001", "Omega·Lex"));
            
            // 设置等级和技能
            person.getStats().setLevel(11);
            
            // 进攻型技能 - 满级配置
            person.getStats().setSkillLevel(Skills.HELMSMANSHIP, 2);
            person.getStats().setSkillLevel(Skills.COMBAT_ENDURANCE, 2);
            person.getStats().setSkillLevel(Skills.IMPACT_MITIGATION, 2);
            person.getStats().setSkillLevel(Skills.DAMAGE_CONTROL, 2);
            person.getStats().setSkillLevel(Skills.FIELD_MODULATION, 2);
            person.getStats().setSkillLevel(Skills.TARGET_ANALYSIS, 2);
            person.getStats().setSkillLevel(Skills.BALLISTIC_MASTERY, 2);
            person.getStats().setSkillLevel(Skills.SYSTEMS_EXPERTISE, 2);
            person.getStats().setSkillLevel(Skills.MISSILE_SPECIALIZATION, 2);
            person.getStats().setSkillLevel(Skills.GUNNERY_IMPLANTS, 2);
            person.getStats().setSkillLevel(Skills.ENERGY_WEAPON_MASTERY, 1);
            
            // 设置个性和军衔 - 鲁莽型
            person.setPersonality(Personalities.RECKLESS);
            person.setRankId(Ranks.SPACE_ADMIRAL);
            person.setPostId(null);
            
            person.getStats().setSkipRefresh(true);
            
            points = 0;
            mult = 4f; // 超高效率倍数
        }
        
        if (points != 0) {
            person.getMemoryWithoutUpdate().set(AUTOMATED_POINTS_VALUE, points);
        }
        person.getMemoryWithoutUpdate().set(AUTOMATED_POINTS_MULT, mult);
        
        return person;
    }

    @Override
    public void createPersonalitySection(PersonAPI person, TooltipMakerAPI tooltip) {
        Color text = person.getFaction().getBaseUIColor();
        Color bg = person.getFaction().getDarkUIColor();
        CommoditySpecAPI spec = Global.getSettings().getCommoditySpec(person.getAICoreId());
        
        tooltip.addSectionHeading(Moci_TextLoader.getText("code_Moci_OmegaLexingtonAICorePlugin", "t002", "鲁莽 — Omega·Lexington"), text, bg, Alignment.MID, 20.0f);
        tooltip.addPara(Moci_TextLoader.getText("code_Moci_OmegaLexingtonAICorePlugin", "t003", "兼具欧米伽级运算架构与独立拟人思维的特异核心。") +
                Moci_TextLoader.getText("code_Moci_OmegaLexingtonAICorePlugin", "t004", "接管舰桥后会毫不迟疑地压近交战距离，将全舰电容与重火器推至过载边缘。") +
                Moci_TextLoader.getText("code_Moci_OmegaLexingtonAICorePlugin", "t005", "在她的火控序列中没有保守试探，只有以绝对火力优势碾碎当面敌阵。"), 10.0f);
    }
}
