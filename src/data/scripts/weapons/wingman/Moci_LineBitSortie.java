package data.scripts.weapons.wingman;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import org.moci.mechlib.api.FunnelAPI;

/** 线控炮由原生武器组自由开火，每次出击按活动时间返航。 */
public final class Moci_LineBitSortie {
    private static final String SPEED_ID = "moci_linebit_flight";
    private static final String RECOVERY_KEY = "moci_linebit_recovery";
    private static final String TIME_PREFIX = "MOCI_LINEBIT_";
    private static final float DEFAULT_ACTIVE_SECONDS = 20f;
    private static final float RECHARGE_SECONDS = 2f;

    private final ShipAPI module;
    private final WeaponAPI launcher;
    private final float activeSeconds;
    private float speed = 1f;

    public Moci_LineBitSortie(ShipAPI module, WeaponAPI launcher) {
        this.module = module;
        this.launcher = launcher;
        var stats = FunnelAPI.getSortieStats(launcher);
        activeSeconds = baseDuration(launcher) * stats.activeTimeMult();
        applySpeed(stats.moveSpeedMult());
    }

    private static float baseDuration(WeaponAPI launcher) {
        if (launcher.getSpec() == null || launcher.getSpec().getTags() == null) return DEFAULT_ACTIVE_SECONDS;
        for (String tag : launcher.getSpec().getTags()) {
            if (tag == null || !tag.startsWith(TIME_PREFIX)) continue;
            try {
                float seconds = Float.parseFloat(tag.substring(TIME_PREFIX.length()));
                if (seconds >= 1f && seconds <= 60f) return seconds;
            } catch (NumberFormatException invalidTag) {
                // 同前缀的非数值标签不指定时长，继续查找有效标签。
                continue;
            }
        }
        return DEFAULT_ACTIVE_SECONDS;
    }

    public float activeSeconds() { return activeSeconds; }
    public float moveSpeedMult() { return speed; }

    /** 飞行中允许母舰启停加成，返航原有的百分比加成独立结算。 */
    public void updateSpeed() {
        applySpeed(FunnelAPI.getSortieStats(launcher).moveSpeedMult());
    }

    private void applySpeed(float next) {
        if (next == speed) return;
        var stats = module.getMutableStats();
        if (next == 1f) {
            stats.getMaxSpeed().unmodifyMult(SPEED_ID);
            stats.getAcceleration().unmodifyMult(SPEED_ID);
            stats.getDeceleration().unmodifyMult(SPEED_ID);
        } else {
            stats.getMaxSpeed().modifyMult(SPEED_ID, next);
            stats.getAcceleration().modifyMult(SPEED_ID, next);
            stats.getDeceleration().modifyMult(SPEED_ID, next);
        }
        speed = next;
    }

    public void clearSpeed() {
        applySpeed(1f);
    }

    /** 回收状态跟随模块本身，避免同型舰的同名槽位共用充能进度。 */
    public static void docked(ShipAPI module) {
        Recovery recovery = new Recovery();
        module.setCustomData(RECOVERY_KEY, recovery);
        if (needsRepair(module)) {
            recovery.repairing = true;
            module.addListener(new Repair(module, recovery));
        }
    }

    /** 按原有顺序先修复，再由指令武器推进两秒的基础充能。 */
    public static boolean recovering(ShipAPI module, WeaponAPI launcher, float amount) {
        if (!(module.getCustomData().get(RECOVERY_KEY) instanceof Recovery recovery)) return false;
        if (recovery.repairing || !(amount > 0f) || !Float.isFinite(amount)) return true;
        recovery.remaining -= amount * FunnelAPI.getSortieStats(launcher).rechargeRateMult();
        if (recovery.remaining > 0f) return true;
        module.removeCustomData(RECOVERY_KEY);
        return false;
    }

    private static final class Recovery {
        float remaining = RECHARGE_SECONDS;
        boolean repairing;
    }

    private static boolean needsRepair(ShipAPI module) {
        if (module.getHitpoints() < module.getMaxHitpoints() * .99f) return true;
        var armor = module.getArmorGrid();
        float threshold = armor.getMaxArmorInCell() * .99f;
        float[][] grid = armor.getGrid();
        for (int x = 0; x < grid.length; x++) {
            for (int y = 0; y < grid[x].length; y++) {
                if (armor.getArmorValue(x, y) < threshold) return true;
            }
        }
        return false;
    }

    /** 保留原有的一秒结构和装甲修复，充能倍率不加速维修。 */
    private static final class Repair implements AdvanceableListener {
        private final ShipAPI module;
        private final Recovery recovery;
        private final float maxHitpoints;
        private final float maxArmor;
        private float remaining = 1f;

        Repair(ShipAPI module, Recovery recovery) {
            this.module = module;
            this.recovery = recovery;
            maxHitpoints = module.getMaxHitpoints();
            maxArmor = module.getArmorGrid().getMaxArmorInCell();
        }

        @Override public void advance(float amount) {
            if (!module.isAlive() || module.getCustomData().get(RECOVERY_KEY) != recovery) {
                if (module.getCustomData().get(RECOVERY_KEY) == recovery) module.removeCustomData(RECOVERY_KEY);
                module.removeListener(this);
                return;
            }
            if (!(amount > 0f) || !Float.isFinite(amount)) return;
            remaining -= amount;
            float progress = 1f - Math.max(0f, remaining);
            float hullTarget = maxHitpoints * progress;
            if (remaining <= 0f || module.getHitpoints() < hullTarget) module.setHitpoints(hullTarget);
            var armor = module.getArmorGrid();
            float[][] grid = armor.getGrid();
            float cellTarget = maxArmor * progress;
            for (int x = 0; x < grid.length; x++) {
                for (int y = 0; y < grid[x].length; y++) {
                    if (remaining <= 0f || armor.getArmorValue(x, y) < cellTarget)
                        armor.setArmorValue(x, y, cellTarget);
                }
            }
            if (remaining <= 0f) {
                recovery.repairing = false;
                module.removeListener(this);
            }
        }
    }
}
