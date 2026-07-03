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
 * CLAUDE.md "Rule-ID traceability". At M2 the flow machine legitimately implements and tests
 * exactly two rule IDs — RND-BG-020 (fixed phase order) and RND-BG-030 (turn taking) — via
 * {@code Reducer} and {@code RoundStructure}; every other rule ID remains unimplemented, which is
 * the expected, asserted state for this milestone's scope.
 */
class RuleCoverageReportTest {

    @Test
    void m2ImplementsAndTestsTheTwoFlowMachineRules() {
        RuleCoverageReport.Coverage coverage = RuleCoverageReport.compute();

        assertEquals(345, coverage.total());
        assertEquals(Set.of("RND-BG-020", "RND-BG-030"), coverage.implementedIds());
        assertEquals(Set.of("RND-BG-020", "RND-BG-030"), coverage.testedIds());
        assertEquals(343, coverage.unimplementedCount());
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
