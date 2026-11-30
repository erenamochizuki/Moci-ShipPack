package data.scripts.weapons.render;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import org.apache.log4j.Logger;
import org.json.JSONObject;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.EngineSlotAPI;

/**
 * 引擎样式里公开接口拿不到的那几项：尾迹模式、混合方式、贴图、omega/扩散开关。
 *
 * <p>优先按 {@code ShipEngineAPI.getStyleId()} 去合并后的 engine_styles.json（原版 + 所有 mod）查；
 * 查不到（.ship 里内联的 styleSpec、没有 JSON 的内置导弹样式）时，再调用引擎槽实现类上
 * 未混淆的同名 getter 兜底；都失败就用原版默认值。</p>
 */
public final class Moci_EngineStyleCatalog {

    private static final Logger LOG = Global.getLogger(Moci_EngineStyleCatalog.class);
    private static final String PREFIX = "[MOCI-ENGINE] ";

    public enum ContrailMode { NONE, PARTICLES, QUAD_STRIP }

    public static final class Style {
        public final String id;
        public final ContrailMode mode;
        /** true = GLOW（加色），false = SMOKE（普通混合）。 */
        public final boolean glowBlend;
        public final String glowSprite;
        public final String glowOutline;
        public final boolean omegaMode;
        public final boolean withSpread;

        Style(String id, ContrailMode mode, boolean glowBlend, String glowSprite, String glowOutline,
              boolean omegaMode, boolean withSpread) {
            this.id = id;
            this.mode = mode;
            this.glowBlend = glowBlend;
            this.glowSprite = glowSprite;
            this.glowOutline = glowOutline;
            this.omegaMode = omegaMode;
            this.withSpread = withSpread;
        }
    }

    private static JSONObject merged;
    private static boolean mergedFailed;
    private static final Map<String, Style> CACHE = new HashMap<>();

    private Moci_EngineStyleCatalog() {
    }

    public static Style get(String styleId, EngineSlotAPI slot) {
        String key = styleId == null ? "" : styleId;
        Style cached = CACHE.get(key);
        if (cached != null && !"CUSTOM (inline)".equals(key)) {
            return cached;
        }
        Style style = fromJson(key);
        if (style == null) {
            style = fromSlot(key, slot);
        }
        if (!"CUSTOM (inline)".equals(key)) {
            CACHE.put(key, style);
        }
        return style;
    }

    private static Style fromJson(String id) {
        JSONObject all = merged();
        if (all == null || id.isEmpty() || !all.has(id)) {
            return null;
        }
        JSONObject s = all.optJSONObject(id);
        if (s == null) {
            return null;
        }
        ContrailMode mode;
        String m = s.optString("mode", "PARTICLES");
        try {
            mode = ContrailMode.valueOf(m.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            mode = ContrailMode.PARTICLES;
        }
        boolean glow = !"SMOKE".equalsIgnoreCase(s.optString("type", "GLOW").trim());
        return new Style(id, mode, glow, emptyToNull(s.optString("glowSprite", null)),
                emptyToNull(s.optString("glowOutline", null)), s.optBoolean("omegaMode", false),
                s.optBoolean("withSpread", true));
    }

    /** 内联样式兜底：调用引擎槽实现类的同名 public getter（方法名未混淆）。 */
    private static Style fromSlot(String id, EngineSlotAPI slot) {
        ContrailMode mode = ContrailMode.PARTICLES;
        boolean glow = true;
        String sprite = null, outline = null;
        boolean omega = false, spread = true;
        if (slot != null) {
            Object v = call(slot, "getContrailMode");
            if (v instanceof Enum<?> e) {
                // 声明顺序：NONE, PARTICLES, QUAD_STRIP（常量名被混淆，只能按序号）
                int o = e.ordinal();
                mode = o == 0 ? ContrailMode.NONE : o == 2 ? ContrailMode.QUAD_STRIP : ContrailMode.PARTICLES;
            }
            v = call(slot, "getBlendMode");
            if (v instanceof Enum<?> e) {
                glow = !"SMOKE".equals(e.name());
            }
            v = call(slot, "getGlowTexture");
            if (v instanceof String str) sprite = emptyToNull(str);
            v = call(slot, "getOutlineTexture");
            if (v instanceof String str) outline = emptyToNull(str);
            v = call(slot, "isOmegaMode");
            if (v instanceof Boolean b) omega = b;
            v = call(slot, "isWithSpread");
            if (v instanceof Boolean b) spread = b;
        }
        return new Style(id, mode, glow, sprite, outline, omega, spread);
    }

    private static Object call(Object target, String name) {
        try {
            Method m = target.getClass().getMethod(name);
            return m.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static JSONObject merged() {
        if (merged == null && !mergedFailed) {
            try {
                merged = Global.getSettings().getMergedJSON("data/config/engine_styles.json");
            } catch (Exception e) {
                mergedFailed = true;
                LOG.warn(PREFIX + "读取合并后的 engine_styles.json 失败，改用引擎槽兜底：" + e);
            }
        }
        return merged;
    }

    private static String emptyToNull(String s) {
        return s == null || s.trim().isEmpty() ? null : s;
    }
}
