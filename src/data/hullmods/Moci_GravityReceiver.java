package data.hullmods;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.impl.hullmods.BaseLogisticsHullMod;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.IntervalUtil;
import com.fs.starfarer.api.util.Misc;
import data.hullmods.ships.nadesico.Moci_GravityWaveRange;
import data.hullmods.ships.nadesico.Moci_GravitySignal;
import data.scripts.util.Moci_TextLoader;
import data.scripts.weapons.wingman.Moci_FunnelDroneSortie;

/**
 * 重力波接收器
 * 功能：
 * 1. 降低舰船50%的CR下降速率
 * 2. 当在重力波天线范围内时：
 *    - 每10秒补充所有武器弹药
 *    - CR/峰值时间不下降
 */
public class Moci_GravityReceiver extends BaseLogisticsHullMod {
    private static final String TEXT_ID = "Moci_GravityReceiver";
    
    // 基础效果常量
    public static final float CR_DECAY_REDUCTION = 0.5f; // 50%减少CR下降速率
    
    // 距离常量 - 根据舰船级别
    public static final float FIGHTER_RANGE = 4000f;
    public static final float FRIGATE_RANGE = 3000f;
    public static final float DESTROYER_RANGE = 2200f;
    public static final float CRUISER_RANGE = 1800f;
    public static final float CAPITAL_RANGE = 1500f;
    
    // 弹药补充间隔
    public static final float AMMO_RELOAD_INTERVAL = 10f; // 回弹时间
    
    // 数据键
    private static final String AMMO_TIMER_KEY = "moci_gravity_receiver_ammo_timer";
    private static final String IN_RANGE_KEY = "moci_gravity_receiver_in_range";
    private static final String STATUS_KEY = "moci_gravity_receiver_status";
    
    @Override
    public void applyEffectsBeforeShipCreation(HullSize hullSize, MutableShipStatsAPI stats, String id) {
        // 基础效果：减少50%的CR下降速率
        stats.getCRLossPerSecondPercent().modifyMult(id, 1f - CR_DECAY_REDUCTION);
    }
    
    @Override
    public String getUnapplicableReason(ShipAPI ship) {
        // 检查是否已经安装了重力波天线
        if (ship != null && ship.getVariant().hasHullMod("Moci_GravityAntenna")) {
            return String.format(Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.unapplicable_conflict", "无法与 %s 同时安装"), Moci_HullmodTooltip.getModName("Moci_GravityAntenna", "重力波天线"));
        }
        return null;
    }
    
    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        // 不能与重力波天线同时安装
        return ship == null || !ship.getVariant().hasHullMod("Moci_GravityAntenna");
    }
    
    @Override
    public void applyEffectsAfterShipCreation(ShipAPI ship, String id) {
        // 蒲公英使用原生联队和通用轨道炮，按浮游单元本身识别，避免影响同型普通武器。
        if (ship.getHullSpec() != null && "Moci_Aestivalis_bit".equals(ship.getHullSpec().getHullId())) {
            Moci_FunnelDroneSortie.attachWingMember(ship);
        }
        ensureManager();

        // 初始化舰船计时器
        if (ship.getCustomData().get(AMMO_TIMER_KEY) == null) {
            ship.setCustomData(AMMO_TIMER_KEY, new IntervalUtil(AMMO_RELOAD_INTERVAL, AMMO_RELOAD_INTERVAL));
        }
    }
    
    static void ensureManager() {
        CombatEngineAPI engine = Global.getCombatEngine();
        String key = "moci_gravity_wave_manager";
        if (engine == null || engine.getCustomData().containsKey(key)) return;
        GravityWaveManager manager = new GravityWaveManager();
        engine.getCustomData().put(key, manager);
        engine.addPlugin(manager);
    }

    private static boolean isNelgarManufacturer(ShipAPI ship) {
        if (ship == null || ship.getHullSpec() == null) return false;
        String name = ship.getHullSpec().getManufacturer();
        return "尼尔加重工".equals(name) || "尼尔加重工(特装)".equals(name)
                || "Nergal Heavy Industries".equals(name) || "Nergal Heavy Industries(Special)".equals(name);
    }

    // 与 BaseHullMod.isSMod 一致，兼顾后装再内置和强化原生内置船插。
    private static boolean isReceiverSMod(ShipAPI ship) {
        ShipVariantAPI variant = ship == null ? null : ship.getVariant();
        return variant != null && (variant.getSMods().contains(TEXT_ID)
                || variant.getSModdedBuiltIns().contains(TEXT_ID));
    }

    private static boolean fullReception(ShipAPI ship) {
        return ship == null || isNelgarManufacturer(ship) || isReceiverSMod(ship);
    }

    // 说明、供能判定和战场边界共用接收舰的实际距离。
    private static float getRequiredRange(HullSize hullSize, ShipAPI ship) {
        float base = switch (hullSize) {
            case FIGHTER -> FIGHTER_RANGE;
            case DESTROYER -> DESTROYER_RANGE;
            case CRUISER -> CRUISER_RANGE;
            case CAPITAL_SHIP -> CAPITAL_RANGE;
            default -> FRIGATE_RANGE;
        };
        return fullReception(ship) ? base : base * 0.4f;
    }

    @Override
    public String getDescriptionParam(int index, HullSize hullSize, ShipAPI ship) {
        if (index == 0) return Moci_TextLoader.getText(TEXT_ID, "description.param_cr_decay_reduction"); // CR下降减少
        if (index == 1) return Moci_TextLoader.getText(TEXT_ID, "description.param_reload_interval"); // 弹药补充间隔
        if (index == 2) return String.valueOf((int) getRequiredRange(hullSize, ship));
        if (index == 3) {
            // 弹药补充比例
            if (!fullReception(ship)) {
                return Moci_TextLoader.getText(TEXT_ID, "description.param_reload_reduced"); // 非尼尔加制造商且未内置
            } else {
                return Moci_TextLoader.getText(TEXT_ID, "description.param_reload_default"); // 尼尔加制造商或内置
            }
        }
        return null;
    }
    

    @Override
    public String getSModDescriptionParam(int index, HullSize hullSize, ShipAPI ship) {
        if (index == 0) return Moci_TextLoader.getText(TEXT_ID, "description.smod_param_nelgar");
        if (index == 1) return Moci_TextLoader.getText(TEXT_ID, "description.smod_param_other");
        return null;
    }
    
    @Override
    public boolean shouldAddDescriptionToTooltip(HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }
    
    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, HullSize hullSize, ShipAPI ship, float width,
            boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();
        String antennaName = Moci_HullmodTooltip.getModName("Moci_GravityAntenna", "重力波天线");

        boolean sMod = isReceiverSMod(ship);
        boolean isNelgar = ship == null || isNelgarManufacturer(ship);
        float range = getRequiredRange(hullSize, ship);
        String reloadPercent = fullReception(ship) ?  "50%" :  "20%";

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t01", "通用款的重力波接收器，安装后即可接收来自 %s 的重力波无线供能。"), pad, hl, antennaName);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t02", "战备(CR)衰减速率常驻降低 %s 。"),
                opad, good, Math.round(CR_DECAY_REDUCTION * 100f) + "%");
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t03", "特殊效果"), Alignment.MID, opad);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t04", "%s 处于友方 %s 周围 %s 范围内时，峰值与战备停止衰减，每 %s 为全武器回复 %s 备弹。"),
                pad, new Color[]{hl, hl, hl, hl, good},
                "#", antennaName, String.valueOf((int) range), (int) AMMO_RELOAD_INTERVAL + "秒", reloadPercent);

        if (!sMod) {
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t05", "%s 非 %s 设计的舰体，有效接收距离与补弹比例均衰减至 %s 。"),
                    pad, new Color[]{hl, hl, bad},  "#", Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t06", "尼尔加重工"),  "40%");
        } else if (isNelgar) {
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t07", "%s 内置强化：处于供能范围内时获得 %s 。"),
                    pad, new Color[]{hl, good},  "#", Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t08", "零幅能加速常驻"));
        } else {
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t09", "%s 内置强化： %s 。"),
                    pad, new Color[]{hl, good},  "#", Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t10", "免除非尼尔加制造的衰减惩罚"));
        }
        tooltip.addPara("%s %s %s 。", pad, new Color[]{hl, bad, hl},  "#", Moci_HullmodTooltip.text("Moci_GravityReceiver", "tooltip.t11", "不兼容"), antennaName);
    }
    
    /**
     * 全局重力波管理器 - 避免重复执行
     * 作为战斗插件运行，确保整个战斗只有一个实例在处理重力波逻辑
     */
    public static class GravityWaveManager extends BaseEveryFrameCombatPlugin {
        private static final String ANTENNA = "Moci_GravityAntenna";
        private final List<ShipAPI> antennas = new ArrayList<>();
        private final List<ShipAPI> receivers = new ArrayList<>();
        private final Moci_GravityWaveRange boundary = new Moci_GravityWaveRange();
        private final Moci_GravitySignal signals = new Moci_GravitySignal();

        @Override
        public void advance(float amount, List<InputEventAPI> events) {
            CombatEngineAPI engine = Global.getCombatEngine();
            if (engine == null || engine.isPaused()) return;

            antennas.clear();
            receivers.clear();
            boundary.clearRanges();
            for (ShipAPI ship : engine.getShips()) {
                if (ship == null || !ship.isAlive() || ship.getVariant() == null) continue;
                if (ship.getVariant().hasHullMod(ANTENNA)) antennas.add(ship);
                if (ship.getVariant().hasHullMod(TEXT_ID)) receivers.add(ship);
            }
            for (ShipAPI ship : receivers) {
                float range = getRequiredRange(ship.getHullSize(), ship);
                if (ship.getOwner() == 0) boundary.addRange(range);
                boolean inRange = inRange(ship, range);
                ship.setCustomData(IN_RANGE_KEY, inRange);
                
                if (inRange) {
                    // 在范围内时的特殊效果
                    handleInRangeEffects(ship, amount);
                } else {
                    // 不在范围内时，移除零幅能加速效果
                    ship.getMutableStats().getZeroFluxMinimumFluxLevel().unmodify("Moci_GravityReceiver_sMod");
                }
                
                // 显示状态（仅玩家舰船）
                displayStatus(ship, engine, inRange);
            }
        }
        
        /**
         * 显示状态信息
         */
        private void displayStatus(ShipAPI ship, CombatEngineAPI engine, boolean inRange) {
            // 只为玩家舰船显示
            if (ship != engine.getPlayerShip()) return;
            
            // 获取弹药补充计时器
            IntervalUtil ammoTimer = (IntervalUtil) ship.getCustomData().get(AMMO_TIMER_KEY);
            if (ammoTimer == null) return;
            
            // 计算倒计时
            float elapsed = ammoTimer.getElapsed();
            float interval = ammoTimer.getIntervalDuration();
            float remaining = interval - elapsed;
            
            // 构建状态信息
            String statusTitle = Moci_TextLoader.getText(TEXT_ID, "status.title");
            String statusInfo;
            
            if (inRange) {
                if (remaining > 0.1f) {
                    statusInfo = Moci_TextLoader.getTextWithReplacements(TEXT_ID, "status.in_range_countdown",
                            Moci_TextLoader.mapOf("seconds", String.format("%.1f", remaining)));
                } else {
                    statusInfo = Moci_TextLoader.getText(TEXT_ID, "status.in_range_ready");
                }
            } else {
                statusInfo = Moci_TextLoader.getText(TEXT_ID, "status.out_of_range");
            }
            
            // 显示状态
            engine.maintainStatusForPlayerShip(
                STATUS_KEY,
                "graphics/icons/hullsys/recall_device.png",
                statusTitle,
                statusInfo,
                !inRange // 如果不在范围内，显示为负面状态（红色）
            );
        }
        
        private boolean inRange(ShipAPI receiver, float range) {
            for (int i = 0; i < antennas.size(); i++) {
                ShipAPI antenna = antennas.get(i);
                if (antenna != receiver && antenna.getOwner() == receiver.getOwner()
                        && Misc.getDistanceSq(receiver.getLocation(), antenna.getLocation()) <= range * range) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public void renderInWorldCoords(ViewportAPI viewport) {
            CombatEngineAPI engine = Global.getCombatEngine();
            // 只看当前座舰及阵营，切换自动驾驶不改变可见性。
            ShipAPI pilot = engine.getPlayerShip();
            if (pilot == null || pilot.getOwner() != 0 || !pilot.isAlive()
                    || !engine.isEntityInPlay(pilot) || pilot.getVariant() == null) return;

            boolean receiver = pilot.getVariant().hasHullMod(TEXT_ID);
            if (!receiver && !pilot.getVariant().hasHullMod(ANTENNA)) return;
            float personalRange = receiver ? getRequiredRange(pilot.getHullSize(), pilot) : 0f;
            float time = engine.getTotalElapsedTime(false);
            for (int i = 0; i < antennas.size(); i++) {
                ShipAPI antenna = antennas.get(i);
                if (antenna.getOwner() != 0 || !antenna.isAlive() || !engine.isEntityInPlay(antenna)) continue;
                boundary.render(viewport, antenna.getLocation(), personalRange, time);
            }
            signals.begin(viewport);
            try {
                for (int i = 0; i < antennas.size(); i++) {
                    ShipAPI ship = antennas.get(i);
                    if (ship.getOwner() == 0 && ship.isAlive() && engine.isEntityInPlay(ship)) {
                        signals.mark(ship, Moci_GravitySignal.Icon.ANTENNA);
                    }
                }
                if (receiver) markReceiver(pilot);
                for (int pass = 0; pass < 2; pass++) {
                    for (int i = 0; i < receivers.size(); i++) {
                        ShipAPI ship = receivers.get(i);
                        if (ship == pilot || ship.getOwner() != 0 || ship.isFighter() != (pass == 1)
                                || !ship.isAlive() || !engine.isEntityInPlay(ship)) continue;
                        markReceiver(ship);
                    }
                }
            } finally {
                signals.end();
            }
        }

        private void markReceiver(ShipAPI ship) {
            // 任一友方天线覆盖即可。格数表示实际供能档位，距离只决定通断。
            boolean connected = Boolean.TRUE.equals(ship.getCustomData().get(IN_RANGE_KEY));
            signals.mark(ship, !connected ? Moci_GravitySignal.Icon.OFFLINE
                    : fullReception(ship) ? Moci_GravitySignal.Icon.FULL : Moci_GravitySignal.Icon.REDUCED);
        }

        /**
         * 处理在范围内时的特殊效果
         */
        private void handleInRangeEffects(ShipAPI ship, float amount) {
            // 获取弹药补充计时器
            IntervalUtil ammoTimer = (IntervalUtil) ship.getCustomData().get(AMMO_TIMER_KEY);
            if (ammoTimer == null) {
                ammoTimer = new IntervalUtil(AMMO_RELOAD_INTERVAL, AMMO_RELOAD_INTERVAL);
                ship.setCustomData(AMMO_TIMER_KEY, ammoTimer);
            }
            
            // 推进计时器
            ammoTimer.advance(amount);
            
            // 弹药补充
            if (ammoTimer.intervalElapsed()) {
                reloadAllWeapons(ship);
            }
            
            // CR/峰值时间不下降 - 通过重置CR损失来实现
            preventCRDecay(ship, amount);
            
            // 内置效果：尼尔加的船在范围内获得零幅能加速
            if (isReceiverSMod(ship) && isNelgarManufacturer(ship)) {
                ship.getMutableStats().getZeroFluxMinimumFluxLevel().modifyFlat("Moci_GravityReceiver_sMod", 1f);
            }
        }
        
        /**
         * 补充所有武器弹药
         */
        private void reloadAllWeapons(ShipAPI ship) {
            float reloadPercent = fullReception(ship) ? .5f : .2f;
            
            for (WeaponAPI weapon : ship.getAllWeapons()) {
                if (weapon.usesAmmo() && weapon.getAmmo() < weapon.getMaxAmmo()) {
                    int maxAmmo = weapon.getMaxAmmo();
                    int currentAmmo = weapon.getAmmo();
                    int reloadAmount = (int) (maxAmmo * reloadPercent);
                    
                    // 保底至少补充1发弹药
                    if (reloadAmount < 1) {
                        reloadAmount = 1;
                    }
                    
                    int newAmmo = Math.min(maxAmmo, currentAmmo + reloadAmount);
                    weapon.setAmmo(newAmmo);
                }
            }
            
            // 播放补充音效（如果是玩家舰船）
            if (ship == Global.getCombatEngine().getPlayerShip()) {
                Global.getSoundPlayer().playSound("missile_weapon_reloaded", 1f, 1f, 
                    ship.getLocation(), ship.getVelocity());
            }
        }
        
        /**
         * 防止CR下降
         */
        private void preventCRDecay(ShipAPI ship, float amount) {
            // 通过修改时间部署来实现CR不下降
            // 让时间部署不增加，从而避免CR损失
            float timeDeployed = ship.getTimeDeployedForCRReduction();
            ship.setTimeDeployed(timeDeployed - amount);
            
            // 确保时间不会变成负数
            if (ship.getTimeDeployedForCRReduction() < 0) {
                ship.setTimeDeployed(0);
            }
        }
    }
}
