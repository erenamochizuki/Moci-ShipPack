package mechcore.loader;

import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs before the game's renderer is loaded. A missing or disabled mod leaves the JVM untouched. */
public final class OptionalCameraLoader {
    public static void premain(String options, Instrumentation instrumentation) {
        try {
            Path mods = Path.of(System.getProperty("com.fs.starfarer.settings.paths.mods", "../mods"));
            Path selection = mods.resolve("enabled_mods.json");
            if (!Files.isRegularFile(selection)) return;
            JSONArray enabled = new JSONObject(Files.readString(selection)).getJSONArray("enabledMods");
            for (int i = 0; i < enabled.length(); i++) {
                if (!"mech_core".equals(enabled.optString(i))) continue;
                Path jar = mods.resolve("MechCore/jars/mech-camera-agent.jar");
                if (!Files.isRegularFile(jar)) return;
                instrumentation.appendToSystemClassLoaderSearch(new JarFile(jar.toFile()));
                Class<?> agent = Class.forName("mechcore.camera.CameraAgent", true, ClassLoader.getSystemClassLoader());
                MethodHandles.publicLookup().findStatic(agent, "premain",
                        MethodType.methodType(void.class, String.class, Instrumentation.class))
                        .invokeExact(options, instrumentation);
                return;
            }
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError fatal) throw fatal;
            System.err.println("[First Person Driving] Camera startup skipped: " + failure);
        }
    }
}
