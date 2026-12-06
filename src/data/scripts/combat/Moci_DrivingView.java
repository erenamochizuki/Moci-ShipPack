package data.scripts.combat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.opengl.GL11;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Optional first-person integration. The ship pack compiles and loads with only its own combat code. */
public final class Moci_DrivingView {
    private Moci_DrivingView() {}

    private record Camera(MethodHandle steering, MethodHandle pose, MethodHandle scissor) {}
    private static final Camera CAMERA = connect();

    private static Camera connect() {
        if (!Global.getSettings().getModManager().isModEnabled("mech_core")) return null;
        try {
            Class<?> api = Global.getSettings().getScriptClassLoader().loadClass("mechcore.camera.CenteredCamera");
            var lookup = MethodHandles.publicLookup();
            var ready = lookup.findStatic(api, "available", MethodType.methodType(boolean.class));
            if (!(boolean) ready.invokeExact()) return null;
            return new Camera(
                    lookup.findStatic(api, "precisionSteering", MethodType.methodType(boolean.class, ShipAPI.class)),
                    lookup.findStatic(api, "updatePose", MethodType.methodType(void.class, ShipAPI.class,
                            boolean.class, boolean.class, boolean.class)),
                    lookup.findStatic(api, "chipScissor", MethodType.methodType(void.class,
                            int.class, int.class, int.class, int.class)));
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError fatal) throw fatal;
            Global.getLogger(Moci_DrivingView.class).warn("First-person camera unavailable", failure);
            return null;
        }
    }

    public static boolean available() { return CAMERA != null; }

    public static boolean precisionSteering(ShipAPI ship) {
        if (CAMERA == null) return false;
        try { return (boolean) CAMERA.steering.invokeExact(ship); }
        catch (Throwable failure) { throw propagate(failure); }
    }

    public static void updatePose(ShipAPI ship, boolean lockHeading, boolean allowOffset, boolean attacking) {
        if (CAMERA == null) return;
        try { CAMERA.pose.invokeExact(ship, lockHeading, allowOffset, attacking); }
        catch (Throwable failure) { throw propagate(failure); }
    }

    public static void chipScissor(int x, int y, int width, int height) {
        if (CAMERA == null) {
            GL11.glScissor(x, y, width, height);
            return;
        }
        try { CAMERA.scissor.invokeExact(x, y, width, height); }
        catch (Throwable failure) { throw propagate(failure); }
    }

    private static RuntimeException propagate(Throwable failure) {
        if (failure instanceof Error error) throw error;
        return failure instanceof RuntimeException runtime ? runtime : new IllegalStateException(failure);
    }
}
