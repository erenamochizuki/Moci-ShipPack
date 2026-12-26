package mechcore.camera;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

public final class CameraAgent {
    private static volatile boolean ready;

    public static boolean healthy() { return ready; }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    public static void premain(String options, Instrumentation instrumentation) {
        try {
            Module agent = CameraAgent.class.getModule();
            instrumentation.redefineModule(Object.class.getModule(), Set.of(),
                    Map.of("jdk.internal.org.objectweb.asm", Set.of(agent),
                           "jdk.internal.org.objectweb.asm.tree", Set.of(agent)), Map.of(), Set.of(), Map.of());
            Properties versions = new Properties();
            try (InputStream in = CameraAgent.class.getResourceAsStream("classes.properties")) {
                versions.load(in);
            }
            Map<String, byte[]> core = new HashMap<>();
            for (String name : versions.stringPropertyNames()) {
                if (name.startsWith("org/dark/shaders/")) continue;
                try (InputStream in = ClassLoader.getSystemResourceAsStream(name + ".class")) {
                    if (in == null) throw new IOException("Missing " + name);
                    byte[] bytes = in.readAllBytes();
                    if (!digest(bytes).equals(versions.getProperty(name))) throw new IOException("Unsupported " + name);
                    core.put(name, CameraHooks.apply(bytes));
                }
            }
            instrumentation.addTransformer(new ClassFileTransformer() {
                @Override public byte[] transform(ClassLoader loader, String name, Class<?> type,
                                                   ProtectionDomain domain, byte[] bytes) {
                    if (!ready || name == null || !versions.containsKey(name)) return null;
                    try {
                        if (!digest(bytes).equals(versions.getProperty(name))) throw new IOException("Changed " + name);
                        return core.containsKey(name) ? core.get(name) : CameraHooks.apply(bytes);
                    } catch (Exception ex) {
                        ready = false;
                        System.err.println("[First Person Driving] Camera disabled: " + ex);
                        return null;
                    }
                }
            });
            ready = true;
            System.out.println("[First Person Driving] Camera hooks ready");
        } catch (Exception ex) {
            System.err.println("[First Person Driving] Camera unavailable: " + ex);
        }
    }
}
