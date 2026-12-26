package data.scripts.weapons.wingman;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import org.moci.mechlib.api.FunnelAPI;
import org.moci.mechlib.api.FunnelSortieStats;

import java.util.ArrayList;
import java.util.List;

/**
 * 原生 AI 浮游炮会一直作战，直到被击毁或被下一批替换，没有固定开火轮数。
 * 这些挂架在弹体上注册 onFire，不能依赖武器的 everyFrameEffect 驱动充能。
 */
public final class Moci_FunnelDroneSortie implements AdvanceableListener {
    private static final String SPEED = "moci_funnel_sortie_speed";
    private final WeaponAPI launcher;
    private final ShipAPI source;
    private final List<ShipAPI> drones = new ArrayList<>();
    private final Moci_FunnelRecharge recharge;
    private float speed = 1f;

    /** Native wing members have a carrier link but no command weapon or recharge timer. */
    public static void attachWingMember(ShipAPI fighter) {
        if (!fighter.hasListenerOfClass(WingMember.class)) fighter.addListener(new WingMember(fighter));
    }

    private static final class WingMember implements AdvanceableListener {
        private final ShipAPI fighter;
        private float speed = 1f;

        WingMember(ShipAPI fighter) { this.fighter = fighter; }

        @Override public void advance(float amount) {
            if (amount <= 0f || !fighter.isAlive()) return;
            var wing = fighter.getWing();
            ShipAPI carrier = wing == null ? null : wing.getSourceShip();
            float next = carrier != null && carrier.isAlive() && !carrier.wasRemoved()
                    && carrier.getOwner() == fighter.getOwner()
                    ? FunnelAPI.getShipSortieStats(carrier).moveSpeedMult() : 1f;
            if (speed != next) {
                move(fighter, next);
                speed = next;
            }
        }
    }

    private Moci_FunnelDroneSortie(WeaponAPI launcher) {
        this.launcher = launcher;
        source = launcher.getShip();
        recharge = new Moci_FunnelRecharge(launcher);
    }

    static void onLaunch(WeaponAPI launcher, ShipAPI drone) {
        if (drone == null || !FunnelAPI.isFunnelLauncher(launcher) || launcher.getShip() == null) return;
        FunnelAPI.bindDrone(drone, Moci_WingmanSupport.resolveWeaponMothership(launcher));
        ShipAPI source = launcher.getShip();
        for (var listener : source.getListeners(Moci_FunnelDroneSortie.class)) {
            if (listener.launcher == launcher) {
                listener.add(drone);
                return;
            }
        }
        var listener = new Moci_FunnelDroneSortie(launcher);
        source.addListener(listener);
        listener.add(drone);
    }

    private void add(ShipAPI drone) {
        update(FunnelAPI.getSortieStats(launcher));
        // 生成脚本已经给出 400 的初速，只在出击时缩放一次。
        if (speed != 1f) {
            drone.getVelocity().scale(speed);
            move(drone, speed);
        }
        drones.add(drone);
    }

    @Override public void advance(float amount) {
        if (amount <= 0f) return;
        boolean active = source.isAlive() && !source.isHulk() && !source.wasRemoved() && launcher.getShip() == source;
        update(active ? FunnelAPI.getSortieStats(launcher) : FunnelSortieStats.DEFAULT);
        if (!active) source.removeListener(this);
    }

    private void update(FunnelSortieStats stats) {
        recharge.updateRate(stats.rechargeRateMult());
        float next = stats.moveSpeedMult();
        for (int i = drones.size() - 1; i >= 0; i--) {
            ShipAPI drone = drones.get(i);
            if (!drone.isAlive() || drone.isHulk() || drone.wasRemoved() || drone.getOwner() != source.getOwner()) {
                if (speed != 1f) move(drone, 1f);
                drones.remove(i);
            } else if (speed != next) {
                move(drone, next);
            }
        }
        speed = next;
    }

    private static void move(ShipAPI drone, float mult) {
        var stats = drone.getMutableStats();
        if (mult == 1f) {
            stats.getMaxSpeed().unmodifyMult(SPEED);
            stats.getAcceleration().unmodifyMult(SPEED);
            stats.getDeceleration().unmodifyMult(SPEED);
        } else {
            stats.getMaxSpeed().modifyMult(SPEED, mult);
            stats.getAcceleration().modifyMult(SPEED, mult);
            stats.getDeceleration().modifyMult(SPEED, mult);
        }
    }
}
