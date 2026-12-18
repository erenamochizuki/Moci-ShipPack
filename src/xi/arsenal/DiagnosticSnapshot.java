package xi.arsenal;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** For acyclic diagnostics made of string-keyed maps, lists and immutable scalar values. */
final class DiagnosticSnapshot {
    private DiagnosticSnapshot() { }

    static Map<String, Object> copy(Map<?, ?> source) {
        // Some event timestamps are null until their first callback. Keep those keys and their order.
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(String.valueOf(key), copyValue(value)));
        return Collections.unmodifiableMap(result);
    }

    private static Object copyValue(Object value) {
        if (value instanceof Map<?, ?> map) return copy(map);
        if (value instanceof List<?> list) return list.stream().map(DiagnosticSnapshot::copyValue).toList();
        return value;
    }
}
