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
 * CLAUDE.md "Rule-ID traceability". M3 (implementation-plan.md) is the first milestone to move
 * the dashboard off zero: the Planning Phase's {@code PLAN-BG-*} rules plus the
 * {@code CORE-BG-030}/{@code CORE-BG-050} presence/adjacency predicates they depend on.
 * {@code PLAN-BG-015} (the fixed per-type order-token supply) was added post-M3, correcting a
 * gap in M3's original order-placement enforcement.
 */
class RuleCoverageReportTest {

    /** Exactly what M3 implements and tests — every {@code RuleId.PLAN_BG_*}/{@code CORE_BG_0{3,5}0} citation. */
    private static final Set<String> M3_RULES = Set.of(
            "CORE-BG-030", "CORE-BG-050",
            "PLAN-BG-010", "PLAN-BG-015", "PLAN-BG-020", "PLAN-BG-030", "PLAN-BG-040",
            "PLAN-BG-050", "PLAN-BG-060", "PLAN-BG-080");

    @Test
    void m3RulesAreImplementedAndTestedAndNothingElseIsYet() {
        RuleCoverageReport.Coverage coverage = RuleCoverageReport.compute();

        assertEquals(346, coverage.total());
        assertEquals(M3_RULES, coverage.implementedIds());
        assertEquals(M3_RULES, coverage.testedIds());
        assertEquals(346 - M3_RULES.size(), coverage.unimplementedCount());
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
