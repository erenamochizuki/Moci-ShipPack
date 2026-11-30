package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.loading.specs.nullsuper;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.lwjgl.util.vector.Vector2f;

/** Each native single-handed shot moves instance-local arm and rifle slots. */
public final class XiSingleHandRecoil implements AutoCloseable {
    public static final String KEY = "xi.arsenal.xiSingleHandRecoil";
    private static final Set<String> MOVING_SLOTS = Set.of("ARM_R", "SHOULDER_R", "SHOULDER_R_UNDER",
            "ARM_R_SOURCE", "ARSENAL_RIFLE_CHARGE");
    private static final Class<?> BEAM_CLASS, PROJECTILE_CLASS;
    private static final VarHandle BEAM_SLOT, PROJECTILE_SLOT;
    static {
        try {
            BEAM_CLASS = Class.forName("com.fs.starfarer.combat.entities.ship.A.oOoO");
            BEAM_SLOT = nativeSlot(BEAM_CLASS, "void.return$interface");
            PROJECTILE_CLASS = Class.forName("com.fs.starfarer.combat.entities.ship.A.if");
            PROJECTILE_SLOT = nativeSlot(PROJECTILE_CLASS, "void.this$interface");
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static VarHandle nativeSlot(Class<?> type, String field) throws ReflectiveOperationException {
        return MethodHandles.privateLookupIn(type, MethodHandles.lookup()).findVarHandle(type, field, nullsuper.class);
    }

    private final ShipAPI ship;
    private final WeaponAPI gun;
    private final List<Joint> joints = new ArrayList<>();
    private float age = 2, axis, peak;
    private long impulses;

    public XiSingleHandRecoil(ShipAPI ship, WeaponAPI gun) {
        this.ship = ship;
        this.gun = gun;
        try {
            for (WeaponAPI weapon : ship.getAllWeapons()) {
                if (weapon.getSlot() != null && MOVING_SLOTS.contains(weapon.getSlot().getId())) {
                    joints.add(new Joint(weapon));
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            close();
            throw failure;
        }
    }

    public static float intensity(float age) {
        if (age < 0 || !Float.isFinite(age)) return 0;
        if (age >= .05f) return (float) Math.exp(-6 * (age - .05f));
        float t = age / .05f;
        return t * (2 - t);
    }

    public void trigger() {
        restore();
        age = 0;
        axis = gun.getCurrAngle();
        impulses++;
    }

    public void advance(float dt, boolean allowed) {
        age = allowed && Float.isFinite(dt) ? age + Math.max(0, dt) : 2;
        if (age > 1.1f) restore();
        else apply();
    }

    public void apply() {
        if (age > 1.1f) return;
        float strength = intensity(age);
        peak = Math.max(peak, strength);
        Vector2f local = BimanualRifleKinematics.rotate(new Vector2f(-strength, 0), axis - ship.getFacing());
        for (Joint joint : joints) joint.apply(local);
    }

    private void restore() {
        for (Joint joint : joints) joint.restore();
    }

    public Map<String, Object> status() {
        return Map.of("active", age <= 1.1f, "age", age, "intensity", age <= 1.1f ? intensity(age) : 0,
                "peak", peak, "impulses", impulses, "armPixels", 10, "gunPixels", 11,
                "driver", "native-slot-position; archived v32 0.05s rise / exp(-6*t) recovery");
    }

    @Override public void close() {
        restore();
        for (Joint joint : joints) joint.close();
        age = 2;
    }

    private static final class Joint {
        final WeaponAPI weapon;
        final WeaponSlotAPI original;
        final nullsuper slot;
        final VarHandle handle;
        final Vector2f base;
        final float distance;
        Vector2f written;

        Joint(WeaponAPI weapon) {
            this.weapon = weapon;
            original = weapon.getSlot();
            if (BEAM_CLASS.isInstance(weapon)) handle = BEAM_SLOT;
            else if (PROJECTILE_CLASS.isInstance(weapon)) handle = PROJECTILE_SLOT;
            else throw new IllegalStateException("Unsupported native recoil weapon " + weapon.getClass().getName());

            if (!(original instanceof nullsuper nativeSlot)) throw new IllegalStateException("Unsupported native slot");
            slot = nativeSlot.clone();
            RifleFiringPose.detachLocation(slot);
            base = new Vector2f(slot.getLocation());
            distance = Set.of("ARM_R_SOURCE", "ARSENAL_RIFLE_CHARGE").contains(slot.getId()) ? 11 : 10;
            handle.set(weapon, slot);
            if (weapon.getSlot() != slot) {
                handle.set(weapon, original);
                throw new IllegalStateException("Native slot isolation failed");
            }
        }

        void apply(Vector2f shift) {
            written = new Vector2f(base.x + shift.x * distance, base.y + shift.y * distance);
            slot.getLocation().set(written);
        }

        void restore() {
            if (written != null && Vector2f.sub(slot.getLocation(), written, null).lengthSquared() < .0001f) {
                slot.getLocation().set(base);
            }
            written = null;
        }

        void close() {
            if (weapon.getSlot() == slot) handle.set(weapon, original);
        }
    }
}
