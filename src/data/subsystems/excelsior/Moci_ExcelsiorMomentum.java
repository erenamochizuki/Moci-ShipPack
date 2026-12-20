package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import org.lwjgl.util.vector.Vector2f;

/** The final hull hit owns the kill, not the last ship that happened to touch a shield. */
public final class Moci_ExcelsiorMomentum implements DamageDealtModifier {
    // 独立开关，改为 true 后重新构建中文包 JAR。全关时不挂任何击杀监听。
    public static final boolean ENABLE_KILL_RECOVERY = false;   // 击杀恢复峰值时间与 CR
    public static final boolean ENABLE_KILL_OVERDRIVE = false; // 实弹临时升一档，仍按原档消耗

    private static final String KEY = "moci.excelsior.momentum";
    private final ShipAPI ship;
    private float peakFlat;
    private float until;

    private Moci_ExcelsiorMomentum(ShipAPI ship) {
        this.ship = ship;
    }

    public static void install(ShipAPI ship) {
        if (!ENABLE_KILL_RECOVERY && !ENABLE_KILL_OVERDRIVE) return;
        if (ship.getCustomData().get(KEY) instanceof Moci_ExcelsiorMomentum) return;
        var momentum = new Moci_ExcelsiorMomentum(ship);
        ship.setCustomData(KEY, momentum);
        ship.addListener(momentum);
    }

    static int seconds(ShipAPI.HullSize size) {
        return switch (size) {
            case FRIGATE -> 5;
            case DESTROYER -> 10;
            case CRUISER -> 15;
            case CAPITAL_SHIP -> 25;
            default -> 0;
        };
    }

    @Override
    public String modifyDamageDealt(Object param, CombatEntityAPI target, DamageAPI damage,
                                    Vector2f point, boolean shieldHit) {
        if (shieldHit || !(target instanceof ShipAPI enemy) || !ship.isAlive() || !enemy.isAlive()
                || enemy.getOwner() == ship.getOwner() || enemy.getOwner() == 100
                || enemy.isFighter() || enemy.isDrone() || enemy.isShuttlePod()
                || enemy.isStationModule() || enemy.isPiece() || seconds(enemy.getHullSize()) == 0) return null;
        // One receipt per victim even with multiple Excelsiors. Listen to ALL subsequent hits,
        // so a friendly finisher (or a chain explosion) consumes the claim without paying us.
        if (!enemy.hasListenerOfClass(Receipt.class)) enemy.addListener(new Receipt(enemy));
        return null;
    }

    private static final class Receipt implements DamageListener {
        private final ShipAPI victim;
        private final int owner;
        private final int reward;
        private boolean settled;

        Receipt(ShipAPI victim) {
            this.victim = victim;
            owner = victim.getOwner();
            reward = seconds(victim.getHullSize());
        }

        @Override
        public void reportDamageApplied(Object source, CombatEntityAPI target, ApplyDamageResultAPI damage) {
            if (settled || target != victim || victim.isAlive()) return;
            // A wreck can still take damage and listeners may be copied to fragments.
            settled = true;
            if (damage == null || damage.getDamageToHull() <= 0f) return;
            ShipAPI killer = source instanceof ShipAPI unit ? unit
                    : source instanceof DamagingProjectileAPI shot ? shot.getSource()
                    : source instanceof BeamAPI beam ? beam.getSource() : null;
            if (killer == null || !killer.isAlive() || killer.getOwner() == owner || killer.getOwner() == 100) return;
            if (killer.getCustomData().get(KEY) instanceof Moci_ExcelsiorMomentum credit && credit.ship == killer) {
                var engine = Global.getCombatEngine();
                if (engine != null && engine.isEntityInPlay(killer)) credit.claim(reward, engine.getTotalElapsedTime(false));
            }
        }
    }

    private void claim(int reward, float now) {
        if (ENABLE_KILL_RECOVERY) recover(reward);
        // A new kill replaces the previous duration, even if the new victim is smaller.
        if (ENABLE_KILL_OVERDRIVE) until = now + reward;
    }

    private void recover(int reward) {
        var peak = ship.getMutableStats().getPeakCRDuration();
        float mult = peak.getMult();
        if (mult > 0f) {
            // Native peak is (base + flat + base * percent) * mult. Grant actual seconds,
            // not 1.5x the promised reward with Hardened Subsystems. Expired peak starts at zero.
            float elapsed = ship.getTimeDeployedForCRReduction();
            float limit = peak.computeEffective(ship.getHullSpec().getNoCRLossTime());
            peakFlat += (reward + Math.max(0f, elapsed - limit)) / mult;
            peak.modifyFlat(KEY, peakFlat);
        }
        ship.setCurrentCR(Math.min(1f, ship.getCurrentCR() + reward * .002f));
    }

    /** The shot, sights and aiming all see the elevated tier. The spending tier never changes. */
    public static int firingTier(ShipAPI ship, int paid) {
        if (!ENABLE_KILL_OVERDRIVE || paid >= 5) return paid;
        if (!(ship.getCustomData().get(KEY) instanceof Moci_ExcelsiorMomentum credit)
                || credit.ship != ship || credit.until <= 0f) return paid;
        var engine = Global.getCombatEngine();
        return engine != null && engine.getTotalElapsedTime(false) < credit.until ? paid + 1 : paid;
    }
}
