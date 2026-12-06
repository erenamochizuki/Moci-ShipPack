package data.scripts.weapons.units;

import xi.arsenal.*;

import com.fs.starfarer.api.combat.WeaponAPI;
import java.util.*;

/**
 * 一把步枪的共用弹仓：点射步枪与隐藏照射光束两个原生武器共享同一个弹数，只有点射步枪的原生弹药回复生效。
 * 照射先“预留”1发（从点射步枪扣），原生光束首亮后确认；首亮前取消就退回这1发。
 */
final class Moci_MsRifleMagazine implements AutoCloseable {
    private final WeaponAPI source;
    private final List<WeaponAPI> weapons;
    private final Map<WeaponAPI, Integer> last = new IdentityHashMap<>();
    private final Map<WeaponAPI, Float> regen = new IdentityHashMap<>();
    private final int capacity;
    private int reserve;
    private boolean reserved, closed;

    Moci_MsRifleMagazine(WeaponAPI source, List<WeaponAPI> weapons) {
        this.source = Objects.requireNonNull(source);
        this.weapons = List.copyOf(weapons);
        capacity = source.getMaxAmmo();
        if (capacity < 1 || this.weapons.size() < 2 || !this.weapons.contains(source))
            throw new IllegalArgumentException("Shared rifle magazine needs its source plus at least one more native driver");
        reserve = capacity;
        for (WeaponAPI weapon : this.weapons) {
            if (weapon.getMaxAmmo() < 1) throw new IllegalStateException("Shared rifle driver has no magazine: " + weapon.getId());
            if (weapon == source) reserve = Math.min(reserve, weapon.getAmmo());
            if (weapon != source) { regen.put(weapon, weapon.getAmmoTracker().getAmmoPerSecond()); weapon.getAmmoTracker().setAmmoPerSecond(0); }
        }
        mirror();
    }

    void observe() {
        if (closed) return;
        int used = 0;
        for (WeaponAPI weapon : weapons) used += Math.max(0, last.get(weapon) - weapon.getAmmo());
        int gained = Math.max(0, source.getAmmo() - last.get(source));
        reserve = Math.max(0, Math.min(capacity, reserve - used + gained));
        mirror();
    }

    private void mirror() {
        // 弹仓上限以点射步枪为准；照射光束的上限被技能 / 船插改得不同时，只镜像到它自己的上限以内。
        for (WeaponAPI weapon : weapons) {
            int wanted = Math.min(reserve, weapon.getMaxAmmo());
            if (weapon.getAmmo() != wanted) weapon.setAmmo(wanted);
            last.put(weapon, weapon.getAmmo());
        }
    }

    int reserve() { return reserve; }
    boolean pending() { return reserved; }

    boolean reserveBeam() {
        observe();
        if (reserved || reserve < 1 || !source.getAmmoTracker().deductOneAmmo()) return false;
        reserved = true; observe(); return true;
    }

    void confirmBeam() { reserved = false; }

    void cancel() {
        if (!reserved) return;
        reserved = false; source.getAmmoTracker().addOneAmmo(); observe();
    }

    @Override public void close() {
        if (closed) return;
        cancel(); closed = true;
        for (var entry : regen.entrySet())
            if (entry.getKey().getAmmoTracker().getAmmoPerSecond() == 0) entry.getKey().getAmmoTracker().setAmmoPerSecond(entry.getValue());
    }
}
