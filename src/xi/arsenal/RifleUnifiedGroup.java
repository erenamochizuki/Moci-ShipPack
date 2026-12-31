package xi.arsenal;

import com.fs.starfarer.api.combat.AutofireAIPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.WeaponGroupAPI;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.combat.entities.Ship;
import com.fs.starfarer.combat.systems.WeaponGroup;
import com.fs.starfarer.combat.systems.o00O;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The pulse weapon owns the visible group. The installed beam advances outside weapon groups. */
final class RifleUnifiedGroup implements AutoCloseable {
    private record Snapshot(WeaponGroupAPI group, List<WeaponAPI> weapons, List<AutofireAIPlugin> ais,
                            WeaponGroupType type, boolean auto) {}

    private final ShipAPI ship;
    private final UnicornMagnumGroups.Access access;
    private final List<Snapshot> originals = new ArrayList<>();
    private final Map<WeaponGroupAPI, List<WeaponAPI>> written = new IdentityHashMap<>();
    private final Set<WeaponAPI> managed = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<WeaponGroupAPI> originalOrder;
    private final boolean created;
    private boolean closed;
    final WeaponGroupAPI group, pulseGroup, chargeGroup;

    /** 引擎可能给未列入装配分组的内置光束自动补组。AI 保持其余分组、自动开火和选组不变。 */
    static void unlistBeam(ShipAPI ship, WeaponAPI beam, UnicornMagnumGroups.Access access) {
        WeaponGroupAPI group = ship.getWeaponGroupFor(beam);
        if (group == null) return;
        List<WeaponAPI> members = group.getWeaponsCopy();
        int index = members.indexOf(beam);
        if (index < 0) return;
        WeaponGroupAPI selected = ship.getSelectedGroupAPI();
        group.removeWeapon(index);
        if (members.size() == 1) {
            if (access == null) access = nativeAccess(ship);
            access.groups().remove(group);
            if (selected == group) ship.resetSelectedGroup();
            else if (selected != null && selected != ship.getSelectedGroupAPI()) {
                int previous = access.groups().indexOf(selected);
                if (previous >= 0) ship.giveCommand(ShipCommand.SELECT_GROUP, null, previous);
            }
            access.refresh();
        }
    }

    RifleUnifiedGroup(ShipAPI ship, WeaponAPI pulse, WeaponAPI beam) {
        this(ship, pulse, beam, null);
    }

    RifleUnifiedGroup(ShipAPI ship, WeaponAPI pulse, WeaponAPI beam, UnicornMagnumGroups.Access access) {
        this.ship = ship;
        // Xi does not need a new group. Its player may have linked the rifle with the saber
        // or enabled background fire. Never restore a stale snapshot on an autopilot handover.
        if (XiRifleIdentity.isXi(ship)) {
            this.access = null;
            originalOrder = List.of();
            created = false;
            unlistBeam(ship, beam, access);
            group = pulseGroup = chargeGroup = ship.getWeaponGroupFor(pulse);
            return;
        }
        if (access == null) access = nativeAccess(ship);
        this.access = access;
        managed.add(pulse);
        managed.add(beam);
        originalOrder = List.copyOf(access.groups());
        WeaponGroupAPI selected = ship.getSelectedGroupAPI();
        WeaponGroupAPI reusable = null;
        AutofireAIPlugin pulseAI = null;
        boolean selectRifle = selected == null;

        for (WeaponGroupAPI candidate : originalOrder) {
            List<WeaponAPI> members = List.copyOf(candidate.getWeaponsCopy());
            List<AutofireAIPlugin> ais = new ArrayList<>();
            for (WeaponAPI member : members) {
                AutofireAIPlugin ai = candidate.getAutofirePlugin(member);
                ais.add(ai);
                if (member == pulse && pulseAI == null) pulseAI = ai;
                if (candidate == selected && managed.contains(member)) selectRifle = true;
            }
            originals.add(new Snapshot(candidate, members, ais, candidate.getType(), candidate.isAutofiring()));
            if (reusable == null && members.contains(pulse) && members.stream().allMatch(managed::contains)) {
                reusable = candidate;
            }
        }

        try {
            for (Snapshot snapshot : originals) {
                for (int i = snapshot.weapons.size() - 1; i >= 0; i--) {
                    if (managed.contains(snapshot.weapons.get(i))) snapshot.group.removeWeapon(i);
                }
            }
            created = reusable == null;
            group = created ? access.create() : reusable;
            pulseGroup = chargeGroup = group;
            group.setType(WeaponGroupType.LINKED);
            access.append(group, pulse, pulseAI);
            if (group.isAutofiring()) group.toggleOff();
            for (Snapshot snapshot : originals) {
                if (snapshot.group != group && snapshot.group.getWeaponsCopy().isEmpty()
                        && snapshot.weapons.stream().anyMatch(managed::contains)) {
                    access.groups().remove(snapshot.group);
                }
            }
            if (!access.groups().contains(group)) access.groups().add(group);
            for (WeaponGroupAPI original : originalOrder) written.put(original, List.copyOf(original.getWeaponsCopy()));
            written.put(group, List.copyOf(group.getWeaponsCopy()));
            access.refresh();

            if (selected != null && !access.groups().contains(selected)) ship.resetSelectedGroup();
            if (selectRifle) select(false);
        } catch (RuntimeException | LinkageError failure) {
            rollbackConstruction(selected, failure);
            throw failure;
        }
    }

    boolean select(boolean charge) {
        int index = access.groups().indexOf(group);
        if (index < 0) return false;
        ship.giveCommand(ShipCommand.SELECT_GROUP, null, index);
        return true;
    }

    Map<String, Object> status() {
        List<WeaponGroupAPI> current = access == null ? ship.getWeaponGroupsCopy() : access.groups();
        int index = current.indexOf(group);
        return Map.of("unified", true, "pulseGroupIndex", index, "chargeGroupIndex", index,
                "groupCount", current.size(), "input",
                XiRifleIdentity.isXi(ship) ? "XI_KEY_SWITCH" : "CLICK_OR_HOLD_RELEASE");
    }

    private static boolean sameMembers(List<WeaponAPI> current, List<WeaponAPI> expected) {
        if (current.size() != expected.size()) return false;
        for (int i = 0; i < current.size(); i++) {
            if (current.get(i) != expected.get(i)) return false;
        }
        return true;
    }

    private void rollbackConstruction(WeaponGroupAPI selected, Throwable failure) {
        // Construction is synchronous on the combat thread. Only groups containing managed weapons
        // could have been edited; an exception can occur before the post-install snapshots exist.
        for (Snapshot snapshot : originals) {
            if (snapshot.weapons.stream().noneMatch(managed::contains)) continue;
            try {
                restore(snapshot);
            } catch (RuntimeException | LinkageError rollbackFailure) {
                if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
            }
        }
        try {
            access.groups().clear();
            access.groups().addAll(originalOrder);
            if (ship.getSelectedGroupAPI() != selected) {
                int index = selected == null ? -1 : originalOrder.indexOf(selected);
                if (index < 0) ship.resetSelectedGroup();
                else ship.giveCommand(ShipCommand.SELECT_GROUP, null, index);
            }
            access.refresh();
        } catch (RuntimeException | LinkageError rollbackFailure) {
            if (rollbackFailure != failure) failure.addSuppressed(rollbackFailure);
        }
    }

    private void restore(Snapshot snapshot) {
        WeaponGroupAPI original = snapshot.group;
        int count = original.getWeaponsCopy().size();
        for (int i = count - 1; i >= 0; i--) original.removeWeapon(i);
        for (int i = 0; i < snapshot.weapons.size(); i++) {
            access.append(original, snapshot.weapons.get(i), snapshot.ais.get(i));
        }
        original.setType(snapshot.type);
        if (original.isAutofiring() != snapshot.auto) {
            if (snapshot.auto) original.toggleOn();
            else original.toggleOff();
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (access == null) return;
        for (Snapshot snapshot : originals) {
            WeaponGroupAPI original = snapshot.group;
            List<WeaponAPI> members = original.getWeaponsCopy();
            if (!sameMembers(members, written.get(original))) continue;
            restore(snapshot);
        }
        if (created && group.getWeaponsCopy().stream().allMatch(managed::contains)) access.groups().remove(group);
        List<WeaponGroupAPI> restored = new ArrayList<>(originalOrder);
        for (WeaponGroupAPI current : access.groups()) {
            if (!restored.contains(current)) restored.add(current);
        }
        access.groups().clear();
        access.groups().addAll(restored);
        access.refresh();
    }

    private static UnicornMagnumGroups.Access nativeAccess(ShipAPI ship) {
        if (!(ship instanceof Ship nativeShip)) throw new IllegalArgumentException("Native ship required for rifle group");
        return new UnicornMagnumGroups.Access() {
            @SuppressWarnings({"unchecked", "rawtypes"})
            public List<WeaponGroupAPI> groups() {
                return (List) nativeShip.getGroups();
            }
            public WeaponGroupAPI create() {
                WeaponGroup group = new WeaponGroup();
                group.setShip(nativeShip);
                return group;
            }
            public void append(WeaponGroupAPI group, WeaponAPI weapon, AutofireAIPlugin ai) {
                if (ai == null) {
                    group.addWeaponAPI(weapon);
                } else {
                    WeaponGroup nativeGroup = (WeaponGroup) group;
                    nativeGroup.getWeapons().add((o00O) weapon);
                    try {
                        nativeGroup.getAIPlugins().add(ai);
                    } catch (RuntimeException | LinkageError failure) {
                        nativeGroup.getWeapons().remove(nativeGroup.getWeapons().size() - 1);
                        throw failure;
                    }
                }
            }
            public void refresh() {
                nativeShip.setNeedsWeaponGroupUIUpdate(true);
            }
        };
    }
}
