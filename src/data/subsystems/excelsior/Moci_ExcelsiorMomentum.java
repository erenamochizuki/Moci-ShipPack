package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import data.scripts.weapons.misc.Moci_FluxShuntOnFireEffect;
import org.lwjgl.util.vector.Vector2f;

/** The final hull hit owns the kill, not the last ship that happened to touch a shield. */
public final class Moci_ExcelsiorMomentum implements DamageDealtModifier {
    // 独立开关，改为 true 后重新构建中文包 JAR。全关时不挂任何击杀监听。
    public static final boolean ENABLE_KILL_RECOVERY = true;   // 击杀恢复峰值时间与 CR
    public static final boolean ENABLE_KILL_OVERDRIVE = true;  // 实弹临时升档(最高叠 2 层，溢出转降耗)
    public static final boolean ENABLE_KILL_AMMO = true;       // 击杀按默认弹舱比例回复弹药(最少 1 发)

    private static final String KEY = "moci.excelsior.momentum";
    private static final float MAX_KILL_CR = 2f;
    private static final Object STATUS_KEY = new Object();
    private static final String STATUS_ICON = "graphics/hullmods/Moci_excelsior_reactor.png";
    private final ShipAPI ship;
    private float peakFlat;
    private float firstUntil;
    private float secondUntil;
    private int lastTenths = -1;
    private int lastStacks;
    private int lastPaid = -1;
    private String statusText;

    private Moci_ExcelsiorMomentum(ShipAPI ship) {
        this.ship = ship;
    }

    public static void install(ShipAPI ship) {
        if (!ENABLE_KILL_RECOVERY && !ENABLE_KILL_OVERDRIVE && !ENABLE_KILL_AMMO) return;
        if (ship.getCustomData().get(KEY) instanceof Moci_ExcelsiorMomentum) return;
        var momentum = new Moci_ExcelsiorMomentum(ship);
        ship.setCustomData(KEY, momentum);
        ship.addListener(momentum);
    }

    public static int seconds(ShipAPI.HullSize size) {
        return switch (size) {
            case FRIGATE -> 10;
            case DESTROYER -> 15;
            case CRUISER -> 20;
            case CAPITAL_SHIP -> 30;
            default -> 0;
        };
    }

    public static int ammoPercent(ShipAPI.HullSize size) {
        return switch (size) {
            case FRIGATE -> 20;
            case DESTROYER -> 40;
            case CRUISER -> 60;
            case CAPITAL_SHIP -> 80;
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
        private final ShipAPI.HullSize size;
        private boolean settled;

        Receipt(ShipAPI victim) {
            this.victim = victim;
            owner = victim.getOwner();
            size = victim.getHullSize();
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
                if (engine != null && engine.isEntityInPlay(killer)) credit.claim(size, engine.getTotalElapsedTime(false));
            }
        }
    }

    private void claim(ShipAPI.HullSize size, float now) {
        int reward = seconds(size);
        if (ENABLE_KILL_RECOVERY) recover(reward);
        if (ENABLE_KILL_AMMO) replenishAmmo(ammoPercent(size));
        // Up to 2 overlapping overdrive timers; refreshing the earlier slot preserves longer remaining timers.
        if (ENABLE_KILL_OVERDRIVE) {
            float expires = now + reward;
            if (firstUntil <= secondUntil) firstUntil = Math.max(firstUntil, expires);
            else secondUntil = Math.max(secondUntil, expires);
        }
    }

    private void replenishAmmo(int percent) {
        if (percent <= 0) return;
        float ratio = percent * .01f;
        var weapons = ship.getAllWeapons();
        if (weapons == null) return;
        for (WeaponAPI weapon : weapons) {
            if (weapon == null || weapon.isDecorative() || !weapon.usesAmmo()) continue;
            int currentMax = weapon.getMaxAmmo();
            if (currentMax <= 0 || currentMax == Integer.MAX_VALUE) continue;
            int current = weapon.getAmmo();
            if (current >= currentMax) continue;
            WeaponSpecAPI baseSpec = weapon.getOriginalSpec();
            if (baseSpec == null) baseSpec = weapon.getSpec();
            int defaultMax = (baseSpec != null && baseSpec.getMaxAmmo() > 0 && baseSpec.getMaxAmmo() != Integer.MAX_VALUE)
                    ? baseSpec.getMaxAmmo() : currentMax;
            int add = Math.max(1, Math.round(defaultMax * ratio));
            weapon.setAmmo(Math.min(currentMax, current + add));
        }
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
        ship.setCurrentCR(Math.min(MAX_KILL_CR, ship.getCurrentCR() + reward * .002f));
    }

    /** Active overdrive stacks (0..2) from overlapping kill timers. */
    public static int bonus(ShipAPI ship) {
        if (!ENABLE_KILL_OVERDRIVE) return 0;
        if (!(ship.getCustomData().get(KEY) instanceof Moci_ExcelsiorMomentum credit)
                || credit.ship != ship) return 0;
        var engine = Global.getCombatEngine();
        if (engine == null) return 0;
        float now = engine.getTotalElapsedTime(false);
        return (now < credit.firstUntil ? 1 : 0) + (now < credit.secondUntil ? 1 : 0);
    }

    /** The shot, sights and aiming all see the elevated tier (up to +2 stacks, capped at tier 5). */
    public static int firingTier(ShipAPI ship, int paid) {
        int boost = bonus(ship);
        return boost == 0 ? paid : Math.min(5, paid + boost);
    }

    /** Overflow stacks above tier 5 reduce weapon flux cost (up to -1 at tier 4, -2 at tier 5). */
    public static int costTier(ShipAPI ship, int paid) {
        int boost = bonus(ship);
        return boost == 0 ? paid : Math.max(0, Math.min(paid, 5 - boost));
    }

    public static void maintainStatus(ShipAPI ship, CombatEngineAPI engine) {
        if (!ENABLE_KILL_OVERDRIVE || ship != engine.getPlayerShip()) return;
        if (!(ship.getCustomData().get(KEY) instanceof Moci_ExcelsiorMomentum credit)
                || credit.ship != ship) return;
        float now = engine.getTotalElapsedTime(false);
        float a = Math.max(0f, credit.firstUntil - now);
        float b = Math.max(0f, credit.secondUntil - now);
        int stacks = (a > 0f ? 1 : 0) + (b > 0f ? 1 : 0);
        if (stacks == 0) return;
        float rem = stacks == 2 ? Math.min(a, b) : Math.max(a, b);
        int tenths = (int) Math.ceil(rem * 10f);
        int paid = Moci_FluxShuntOnFireEffect.tier(ship.getCurrFlux());
        if (tenths != credit.lastTenths || stacks != credit.lastStacks || paid != credit.lastPaid) {
            credit.lastTenths = tenths;
            credit.lastStacks = stacks;
            credit.lastPaid = paid;
            int up = Math.min(5, paid + stacks) - paid;
            int discount = paid - Math.max(0, Math.min(paid, 5 - stacks));
            StringBuilder sb = new StringBuilder();
            if (up > 0) sb.append("幅能 +").append(up).append(" 档");
            if (discount > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("降耗 ").append(discount).append(" 档");
            }
            sb.append(" · 剩 ").append(tenths / 10).append('.').append(tenths % 10).append(" 秒");
            credit.statusText = sb.toString();
        }
        engine.maintainStatusForPlayerShip(STATUS_KEY, STATUS_ICON,
                stacks == 2 ? "击杀激励 ×2" : "击杀激励 ×1", credit.statusText, false);
    }
}
