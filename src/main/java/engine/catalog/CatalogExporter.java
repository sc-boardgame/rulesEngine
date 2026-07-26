package engine.catalog;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The client-facing {@code Catalog} → JSON exporter (docs/architecture.md §11). Generic and
 * reflection-based rather than one hand-written serializer per {@code *Def} type, so the
 * catalog's shape can grow across M1/M6/M9/M10/M12 without a serializer silently going stale.
 *
 * <p>Walks any {@code Catalog} via {@link Class#getRecordComponents()}:
 * <ul>
 *   <li>a record becomes a JSON object, one key per component, in declaration order;
 *   <li>a record implementing a sealed interface is additionally tagged {@code "kind"} with its
 *       simple class name;
 *   <li>a single-component record wrapping a primitive/{@code String} (the "id unwrap rule")
 *       serializes as the bare scalar instead of a nested object;
 *   <li>an enum becomes its {@code name()};
 *   <li>a {@code List}/{@code Set} becomes a JSON array;
 *   <li>a {@code Map} becomes an array of {@code {"id": ..., ...}} entries — the key merged in
 *       as {@code "id"} unless the value already serializes with one of its own.
 * </ul>
 *
 * <p>Run via the {@code catalogExport} Gradle task ({@code ./gradlew catalogExport}) or directly
 * via {@link #main}.
 */
public final class CatalogExporter {

    /** Manually bumped whenever the exported shape changes — see the golden-file drift test. */
    public static final int CATALOG_SCHEMA_VERSION = 26;

    private static final Path DEFAULT_OUTPUT_PATH =
            Paths.get("build", "generated", "catalog", "catalog.json");

    private CatalogExporter() {
    }

    /** Renders {@code catalog} as a pretty-printed JSON string, schema-versioned at the root. */
    public static String toJson(Catalog catalog) {
        return toJsonTree(catalog).print(0);
    }

    static JsonValue toJsonTree(Catalog catalog) {
        JsonObject root = new JsonObject();
        root.put("schemaVersion", new JsonNumber(CATALOG_SCHEMA_VERSION));
        for (RecordComponent component : Catalog.class.getRecordComponents()) {
            root.put(component.getName(), serialize(invoke(component, catalog)));
        }
        return root;
    }

    private static JsonValue serialize(Object value) {
        if (value == null) {
            return JsonNull.INSTANCE;
        }
        if (value instanceof String s) {
            return new JsonString(s);
        }
        if (value instanceof Boolean b) {
            return new JsonBool(b);
        }
        if (value instanceof Double || value instanceof Float) {
            return new JsonNumber(((Number) value).doubleValue());
        }
        if (value instanceof Number n) {
            return new JsonNumber(n.longValue());
        }
        if (value instanceof Enum<?> e) {
            return new JsonString(e.name());
        }
        if (value instanceof Optional<?> optional) {
            return optional.isPresent() ? serialize(optional.get()) : JsonNull.INSTANCE;
        }
        if (value instanceof Map<?, ?> map) {
            return serializeMap(map);
        }
        if (value instanceof Collection<?> collection) {
            JsonArray array = new JsonArray();
            for (Object element : collection) {
                array.add(serialize(element));
            }
            return array;
        }
        Class<?> type = value.getClass();
        if (type.isRecord()) {
            return serializeRecord(value, type);
        }
        throw new IllegalArgumentException("CatalogExporter cannot serialize a " + type);
    }

    private static JsonValue serializeRecord(Object value, Class<?> type) {
        RecordComponent[] components = type.getRecordComponents();
        String kind = sealedKindOf(type);
        if (kind == null && isIdLike(components)) {
            return serialize(invoke(components[0], value));
        }

        JsonObject object = new JsonObject();
        if (kind != null) {
            object.put("kind", new JsonString(kind));
        }
        for (RecordComponent component : components) {
            object.put(component.getName(), serialize(invoke(component, value)));
        }
        return object;
    }

    /**
     * The "id unwrap rule": exactly one component, wrapping a primitive or {@code String} — never
     * applied to a sealed-interface variant ({@code kind != null}, checked by the caller first),
     * since that rule exists for genuine id-wrapper types ({@code CardId}, {@code PlanetDefId}),
     * not for a data variant that happens to carry only one field — a bare-scalar entry would
     * silently drop its own {@code "kind"} tag, the fact a client needs to tell it apart from any
     * other single-field sibling variant (first hit by {@code SpecialVictoryObjective.
     * BasesOnDistinctPlanetsAtLeast}/{@code FullyControlsDistinctPlanetsAtLeast}, both a bare
     * {@code int}).
     */
    private static boolean isIdLike(RecordComponent[] components) {
        if (components.length != 1) {
            return false;
        }
        Class<?> t = components[0].getType();
        return t == String.class
                || t == int.class || t == Integer.class
                || t == long.class || t == Long.class
                || t == short.class || t == Short.class
                || t == byte.class || t == Byte.class
                || t == double.class || t == Double.class
                || t == float.class || t == Float.class
                || t == boolean.class || t == Boolean.class
                || t == char.class || t == Character.class;
    }

    private static String sealedKindOf(Class<?> type) {
        for (Class<?> iface : type.getInterfaces()) {
            if (iface.isSealed()) {
                return type.getSimpleName();
            }
        }
        return null;
    }

    private static JsonValue serializeMap(Map<?, ?> map) {
        List<JsonObject> entries = new ArrayList<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            entries.add(mergeIdEntry(serialize(entry.getKey()), serialize(entry.getValue())));
        }
        // Deterministic output regardless of the input Map's own iteration order: java.util.Map.of(...)
        // (used by catalog fixtures) intentionally randomizes iteration order per JVM run, and the
        // export must be diffable/golden-testable across runs.
        entries.sort(Comparator.comparing(e -> e.fields.get("id").print(0)));
        JsonArray array = new JsonArray();
        entries.forEach(array::add);
        return array;
    }

    private static JsonObject mergeIdEntry(JsonValue key, JsonValue value) {
        if (value instanceof JsonObject object) {
            if (object.has("id")) {
                return object;
            }
            JsonObject withId = new JsonObject();
            withId.put("id", key);
            withId.putAll(object);
            return withId;
        }
        JsonObject wrapper = new JsonObject();
        wrapper.put("id", key);
        wrapper.put("value", value);
        return wrapper;
    }

    private static Object invoke(RecordComponent component, Object target) {
        try {
            return component.getAccessor().invoke(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "Failed to read component " + component.getName() + " of " + target.getClass(), e);
        }
    }

    /** Writes the M1 stub catalog's export to {@code build/generated/catalog/catalog.json}. */
    public static void main(String[] args) throws IOException {
        Path outputPath = DEFAULT_OUTPUT_PATH;
        Files.createDirectories(outputPath.getParent());
        Files.writeString(outputPath, toJson(CatalogFixtures.m1Stub()));
        System.out.println("Wrote " + outputPath.toAbsolutePath());
    }

    // -- A minimal JSON value tree; this is the only place the exporter's output shape lives. --

    sealed interface JsonValue permits JsonObject, JsonArray, JsonString, JsonNumber, JsonBool, JsonNull {
        String print(int indent);
    }

    static final class JsonObject implements JsonValue {
        private final Map<String, JsonValue> fields = new LinkedHashMap<>();

        void put(String key, JsonValue value) {
            fields.put(key, value);
        }

        void putAll(JsonObject other) {
            fields.putAll(other.fields);
        }

        boolean has(String key) {
            return fields.containsKey(key);
        }

        @Override
        public String print(int indent) {
            if (fields.isEmpty()) {
                return "{}";
            }
            StringBuilder sb = new StringBuilder("{\n");
            String childPad = pad(indent + 1);
            int i = 0;
            for (Map.Entry<String, JsonValue> e : fields.entrySet()) {
                sb.append(childPad).append('"').append(escape(e.getKey())).append("\": ")
                        .append(e.getValue().print(indent + 1));
                if (++i < fields.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append(pad(indent)).append('}');
            return sb.toString();
        }
    }

    static final class JsonArray implements JsonValue {
        private final List<JsonValue> elements = new ArrayList<>();

        void add(JsonValue value) {
            elements.add(value);
        }

        @Override
        public String print(int indent) {
            if (elements.isEmpty()) {
                return "[]";
            }
            StringBuilder sb = new StringBuilder("[\n");
            String childPad = pad(indent + 1);
            for (int i = 0; i < elements.size(); i++) {
                sb.append(childPad).append(elements.get(i).print(indent + 1));
                if (i + 1 < elements.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append(pad(indent)).append(']');
            return sb.toString();
        }
    }

    record JsonString(String value) implements JsonValue {
        @Override
        public String print(int indent) {
            return '"' + escape(value) + '"';
        }
    }

    record JsonNumber(Number value) implements JsonValue {
        @Override
        public String print(int indent) {
            return value.toString();
        }
    }

    record JsonBool(boolean value) implements JsonValue {
        @Override
        public String print(int indent) {
            return Boolean.toString(value);
        }
    }

    static final class JsonNull implements JsonValue {
        static final JsonNull INSTANCE = new JsonNull();

        private JsonNull() {
        }

        @Override
        public String print(int indent) {
            return "null";
        }
    }

    private static String pad(int indent) {
        return "  ".repeat(indent);
    }

    private static String escape(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
}
