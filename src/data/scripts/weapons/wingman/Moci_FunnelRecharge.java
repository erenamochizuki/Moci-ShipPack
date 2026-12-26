package data.scripts.weapons.wingman;

import com.fs.starfarer.api.combat.AmmoTrackerAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.moci.mechlib.api.FunnelAPI;

/** 每个浮游挂架独立维护原生弹药恢复速度。保留发射冷却、弹仓容量和船体弹药恢复加成。 */
public final class Moci_FunnelRecharge {
    private final WeaponAPI launcher;
    private AmmoTrackerAPI ammo;
    private float baseRate, writtenRate, pausedProgress;

    public Moci_FunnelRecharge(WeaponAPI launcher) {
        this.launcher = launcher;
    }

    public void advance() {
        updateRate(FunnelAPI.getSortieStats(launcher).rechargeRateMult());
    }

    void updateRate(float mult) {
        if (mult == 1f && ammo == null) return;
        AmmoTrackerAPI tracker = launcher.getAmmoTracker();
        if (tracker != ammo) {
            if (ammo != null) apply(1f);
            ammo = null;
            if (mult == 1f || tracker == null || launcher.getSpec() == null) return;
            baseRate = launcher.getSpec().getAmmoPerSecond();
            if (!Float.isFinite(baseRate) || baseRate <= 0f) return;
            ammo = tracker;
            writtenRate = baseRate;
            pausedProgress = 0f;
        }
        if (ammo != null) apply(mult);
    }

    private void apply(float mult) {
        if (!ammo.usesAmmo()) return;
        float current = ammo.getAmmoPerSecond();
        // 其他脚本临时接管跟踪器时，等它归还再更新。
        if (current != baseRate && current != writtenRate) return;
        // 整备等外部补给可以在停充期间装满弹仓，旧的半轮进度随之失效。
        if (current == 0f && ammo.getAmmo() >= ammo.getMaxAmmo()) pausedProgress = 0f;
        float next = baseRate * mult;
        if (current != next && Float.isFinite(next)) {
            // RC8 按秒保存装填计时，setAmmoPerSecond 会改变总周期，停充时还会清零计时。
            float progress = current > 0f ? ammo.getReloadProgress() : pausedProgress;
            ammo.setAmmoPerSecond(next);
            writtenRate = next;
            if (next == 0f) pausedProgress = progress;
            else ammo.setReloadProgress(ammo.getAmmo() < ammo.getMaxAmmo() ? progress : 0f);
        }
        if (mult == 1f) ammo = null;
    }
}
