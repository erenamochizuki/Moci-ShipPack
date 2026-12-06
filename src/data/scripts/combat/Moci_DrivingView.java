package data.scripts.combat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Optional first-person integration. The ship pack compiles and loads with only its own combat code. */
public final class Moci_DrivingView {
    private Moci_DrivingView() {}

    private static final MethodHandle UPDATE_POSE = connect();

    private static MethodHandle connect() {
        if (!Global.getSettings().getModManager().isModEnabled("mech_core")) return null;
        try {
            Class<?> api = Global.getSettings().getScriptClassLoader().loadClass("mechcore.camera.CenteredCamera");
            var lookup = MethodHandles.publicLookup();
            var ready = lookup.findStatic(api, "available", MethodType.methodType(boolean.class));
            if (!(boolean) ready.invokeExact()) return null;
            return lookup.findStatic(api, "updatePose", MethodType.methodType(void.class,
                    ShipAPI.class, boolean.class, boolean.class, boolean.class));
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError fatal) throw fatal;
            Global.getLogger(Moci_DrivingView.class).warn("First-person camera unavailable", failure);
            return null;
        }
    }

    public static boolean available() { return UPDATE_POSE != null; }

    public static void updatePose(ShipAPI ship, boolean lockHeading, boolean allowOffset, boolean attacking) {
        if (UPDATE_POSE == null) return;
        try { UPDATE_POSE.invokeExact(ship, lockHeading, allowOffset, attacking); }
        catch (Throwable failure) { throw propagate(failure); }
    }

    private static RuntimeException propagate(Throwable failure) {
        if (failure instanceof Error error) throw error;
        return failure instanceof RuntimeException runtime ? runtime : new IllegalStateException(failure);
    }
}
