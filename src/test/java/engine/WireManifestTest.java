package engine;

import engine.command.Command;
import engine.command.Rejection;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The wire-contract drift alarm (see {@link WireManifest}). Fails the build when the committed
 * {@code docs/data/wire-manifest.json} no longer matches the sealed {@code Command} /
 * {@code RedactedEvent} / {@code Rejection} hierarchies — i.e. whenever a milestone adds,
 * removes, or renames a variant or component without regenerating the manifest that typed
 * clients ({@code ui-console}) diff their rosters against.
 *
 * <p>To regenerate: the freshly-generated manifest is always written to
 * {@code build/reports/wire-manifest/wire-manifest.json} by this test — copy it over
 * {@code docs/data/wire-manifest.json} and re-run.
 */
class WireManifestTest {

    private static final Path COMMITTED = Paths.get("docs/data/wire-manifest.json");
    private static final Path GENERATED_REPORT = Paths.get("build/reports/wire-manifest/wire-manifest.json");

    @Test
    void committedManifestMatchesTheSealedHierarchies() {
        String generated = WireManifest.toJson();
        writeReport(generated);

        assertTrue(Files.exists(COMMITTED),
                "missing " + COMMITTED + " — copy " + GENERATED_REPORT + " there and re-run");
        String committed = read(COMMITTED);
        assertEquals(generated, committed.replace("\r\n", "\n"),
                "wire manifest is stale — the engine's sealed Command/RedactedEvent/Rejection "
                        + "hierarchies changed. Copy " + GENERATED_REPORT + " over " + COMMITTED
                        + ", then update dependent clients (ui-console's wireManifest.test.ts "
                        + "will name exactly what drifted).");
    }

    /**
     * Every record reachable from the wire roots must be {@code public}. A record nested inside
     * another record (unlike one nested in an interface) is package-private by default — its
     * accessors are public but the class is not, so the server's reflection codec, sitting in a
     * different package, fails with {@code IllegalAccessException} at runtime: an HTTP 500 on
     * whatever command first emits the value, fired only *after* the command was already
     * committed. Found live via {@code RedactedEvent.SkirmishCardsRevealed.SideResult}; this
     * walk turns the whole bug class into a build failure.
     */
    @Test
    void everyWireReachableRecordIsPublic() {
        java.util.Set<Class<?>> visited = new java.util.HashSet<>();
        java.util.List<String> offenders = new java.util.ArrayList<>();
        for (Class<?> root : new Class<?>[] {
                engine.command.Command.class, engine.view.RedactedEvent.class,
                engine.command.Rejection.class, engine.view.PlayerView.class }) {
            walk(root, visited, offenders);
        }
        assertTrue(offenders.isEmpty(),
                "wire-reachable records must be declared public (reflection codec access): " + offenders);
    }

    private static void walk(Class<?> type, java.util.Set<Class<?>> visited, java.util.List<String> offenders) {
        if (type == null || type.isPrimitive() || !visited.add(type)) return;
        if (type.getPackageName().startsWith("java.") || type.getPackageName().startsWith("org.pcollections")) return;
        if (type.isSealed()) {
            for (Class<?> sub : type.getPermittedSubclasses()) walk(sub, visited, offenders);
        }
        if (!type.isRecord()) return;
        if (!java.lang.reflect.Modifier.isPublic(type.getModifiers())) {
            offenders.add(type.getName());
        }
        for (var component : type.getRecordComponents()) {
            walk(component.getType(), visited, offenders);
            // descend into List<X>/Set<X>/Map<K,V>/Optional<X> type arguments
            if (component.getGenericType() instanceof java.lang.reflect.ParameterizedType p) {
                for (var arg : p.getActualTypeArguments()) {
                    if (arg instanceof Class<?> c) walk(c, visited, offenders);
                }
            }
        }
    }

    /** Structural invariants clients rely on (documented in both API references). */
    @Test
    void everyCommandNamesTheActingPlayerFirst() {
        for (Class<?> variant : Command.class.getPermittedSubclasses()) {
            assertEquals("player", variant.getRecordComponents()[0].getName(),
                    variant.getSimpleName() + " must declare the acting player as its first component");
        }
    }

    @Test
    void everyRejectionCarriesItsGoverningRuleLast() {
        for (Class<?> variant : Rejection.class.getPermittedSubclasses()) {
            var components = variant.getRecordComponents();
            assertEquals("rule", components[components.length - 1].getName(),
                    variant.getSimpleName() + " must carry its governing RuleId as the last component");
        }
    }

    private static void writeReport(String content) {
        try {
            Files.createDirectories(GENERATED_REPORT.getParent());
            Files.writeString(GENERATED_REPORT, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
