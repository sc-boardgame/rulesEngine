package engine.rules;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the coverage dashboard's core logic directly (not only via {@code main}/exit code), per
 * CLAUDE.md "Rule-ID traceability". The architecture was reset onto a redesigned state model
 * (see CLAUDE.md "Current status"): the M0-era {@code state}/{@code command}/{@code event}/
 * {@code reduce}/{@code query}/{@code effect}/{@code view} packages were deleted along with the
 * M1-M3 implementation they held, so every rule ID is once again unimplemented — the expected,
 * asserted state until M0 is rebuilt against the new state model.
 */
class RuleCoverageReportTest {

    private static final Set<String> NO_RULES = Set.of();

    @Test
    void noRulesAreImplementedOrTestedAfterTheArchitectureReset() {
        RuleCoverageReport.Coverage coverage = RuleCoverageReport.compute();

        assertEquals(345, coverage.total());
        assertEquals(NO_RULES, coverage.implementedIds());
        assertEquals(NO_RULES, coverage.testedIds());
        assertEquals(345, coverage.unimplementedCount());
    }

    @Test
    void enumAndReferenceFileAreInParity() {
        RuleCoverageReport.Coverage coverage = RuleCoverageReport.compute();
        Set<String> problems = RuleCoverageReport.checkParity(coverage.allRules());
        assertTrue(problems.isEmpty(), () -> "parity problems: " + problems);
    }

    /**
     * Proves the scanner actually finds {@code RuleId.<CONST>} tokens (so the dashboard isn't
     * silently always-zero) by pointing it at a small in-memory/temp source snippet — entirely
     * separate from the real {@code gameServer}/{@code gameServerTest} trees, so this doesn't
     * affect the "everything unimplemented" assertion above.
     */
    @Test
    void scannerFindsRuleIdTokensInASourceSnippet(@TempDir Path tempDir) throws IOException {
        Path snippet = tempDir.resolve("SomeHandler.java");
        Files.writeString(snippet, """
                package example;

                class SomeHandler {
                    void handle() {
                        if (!condition()) {
                            reject(RuleId.CORE_BG_010);
                        }
                    }

                    private boolean condition() { return true; }
                    private void reject(Object id) { }
                }
                """);

        Set<String> found = RuleCoverageReport.scanReferences(tempDir, Set.of());

        assertTrue(found.contains("CORE_BG_010"));
    }

    @Test
    void scannerIgnoresExcludedFiles(@TempDir Path tempDir) throws IOException {
        Path snippet = tempDir.resolve("Excluded.java");
        Files.writeString(snippet, "class Excluded { Object x = RuleId.CORE_BG_010; }");

        Set<String> found = RuleCoverageReport.scanReferences(tempDir, Set.of("Excluded.java"));

        assertTrue(found.isEmpty());
    }
}
