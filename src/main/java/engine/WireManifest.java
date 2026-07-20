package engine;

import engine.command.Command;
import engine.command.Rejection;
import engine.view.RedactedEvent;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * The wire-contract manifest: a machine-readable listing of every sealed variant a client can
 * send or receive — each {@link Command} (inbound, {@code @type}-tagged), {@link RedactedEvent}
 * (outbound, {@code @kind}-tagged), and {@link Rejection} (outbound, {@code @kind}-tagged) —
 * with its record component names in declaration order (exactly the JSON keys the server codec
 * reads/writes for it).
 *
 * <p>This is the cross-repo drift alarm's source of truth. The committed copy lives at
 * {@code docs/data/wire-manifest.json}; {@code engine.WireManifestTest} fails the build when it
 * goes stale, and typed clients (e.g. {@code ui-console}) diff their hand-written command/event/
 * rejection rosters against the committed file in their own test suites. Adding a command, event,
 * or rejection variant therefore breaks exactly two builds — this one until the manifest is
 * regenerated, then the client's until its types catch up — instead of silently drifting.
 *
 * <p>Deliberately name-level only (variant names + component names, not types): rich enough to
 * catch every add/remove/rename, cheap enough to never need per-variant maintenance here.
 */
public final class WireManifest {

    /** Bump when the manifest's own JSON shape changes (not when the engine's contract does). */
    public static final int MANIFEST_VERSION = 1;

    private WireManifest() {
    }

    /** The full manifest as deterministic, pretty-printed JSON (variants sorted by name). */
    public static String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"manifestVersion\": ").append(MANIFEST_VERSION).append(",\n");
        appendGroup(sb, "commands", Command.class);
        sb.append(",\n");
        appendGroup(sb, "redactedEvents", RedactedEvent.class);
        sb.append(",\n");
        appendGroup(sb, "rejections", Rejection.class);
        sb.append("\n}\n");
        return sb.toString();
    }

    private static void appendGroup(StringBuilder sb, String label, Class<?> sealedRoot) {
        sb.append("  \"").append(label).append("\": [\n");
        List<Class<?>> variants = variantsOf(sealedRoot);
        for (int i = 0; i < variants.size(); i++) {
            Class<?> variant = variants.get(i);
            sb.append("    { \"name\": \"").append(variant.getSimpleName()).append("\", \"fields\": [");
            RecordComponent[] components = variant.getRecordComponents();
            for (int c = 0; c < components.length; c++) {
                if (c > 0) sb.append(", ");
                sb.append('"').append(components[c].getName()).append('"');
            }
            sb.append("] }");
            if (i < variants.size() - 1) sb.append(',');
            sb.append('\n');
        }
        sb.append("  ]");
    }

    private static List<Class<?>> variantsOf(Class<?> sealedRoot) {
        Class<?>[] permitted = sealedRoot.getPermittedSubclasses();
        if (permitted == null || permitted.length == 0) {
            throw new IllegalStateException(sealedRoot + " is not a sealed interface with variants");
        }
        for (Class<?> variant : permitted) {
            if (!variant.isRecord()) {
                // Every wire variant is a record today; a non-record variant would need its own
                // serialization story and a manifest-shape rethink — fail loudly, don't guess.
                throw new IllegalStateException(variant + " is not a record");
            }
        }
        List<Class<?>> variants = new java.util.ArrayList<>(Arrays.asList(permitted));
        variants.sort(Comparator.comparing(Class::getSimpleName));
        return variants;
    }
}
