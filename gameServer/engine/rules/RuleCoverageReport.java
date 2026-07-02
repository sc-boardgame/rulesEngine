package engine.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The rule-ID coverage dashboard: cross-checks {@code reference/rules.md} (source of truth)
 * against {@link RuleId} (compile-time constants) and against how many of those constants are
 * actually referenced from main and test sources.
 *
 * <p>This is the "live completeness checklist" from CLAUDE.md / architecture.md §9 made
 * concrete: it answers, mechanically, "did we implement the rules?" and "did we test them?" by
 * scanning for {@code RuleId.<CONSTANT>} tokens rather than relying on judgement calls.
 *
 * <p>Run via the {@code ruleCoverage} Gradle task ({@code ./gradlew ruleCoverage}) or directly
 * via {@link #main}.
 */
public final class RuleCoverageReport {

    /** Rules-package tooling files excluded from the "implemented" scan of main sources. */
    static final Set<String> MAIN_EXCLUDED_FILES = Set.of(
            "RuleId.java",
            "RulesReference.java",
            "RuleCoverageReport.java"
    );

    /**
     * Meta-tooling test files excluded from the "tested" scan: these verify the traceability
     * machinery itself (parsing, enum/rules.md parity, the scanner) rather than exercising
     * game rules, so their incidental {@code RuleId.<CONST>} literals must not count as a rule
     * being "tested".
     */
    static final Set<String> TEST_EXCLUDED_FILES = Set.of(
            "RuleIdSourceGenerator.java",
            "RuleIdRegistryTest.java",
            "RuleCoverageReportTest.java",
            "RulesReferenceTest.java"
    );

    private static final Path DEFAULT_MAIN_ROOT = Paths.get("gameServer");
    private static final Path DEFAULT_TEST_ROOT = Paths.get("gameServerTest");
    private static final Path DEFAULT_REPORT_PATH =
            Paths.get("build", "reports", "rule-coverage", "coverage.md");

    /** Matches a {@code RuleId.<CONSTANT>} reference; group 1 is the constant name. */
    private static final Pattern TOKEN = Pattern.compile("RuleId\\.([A-Z][A-Z0-9_]*)");

    private RuleCoverageReport() {
    }

    /**
     * The computed dashboard: every rule ID from {@code reference/rules.md}, plus which of
     * those are referenced ("implemented") from main sources and which are referenced
     * ("tested") from test sources.
     */
    public record Coverage(
            LinkedHashMap<String, RulesReference.ParsedRule> allRules,
            Set<String> implementedIds,
            Set<String> testedIds
    ) {
        public int total() {
            return allRules.size();
        }

        public int implementedCount() {
            return implementedIds.size();
        }

        public int testedCount() {
            return testedIds.size();
        }

        public int unimplementedCount() {
            return total() - implementedCount();
        }

        public long countBySource(RuleSource source) {
            return allRules.values().stream().filter(r -> r.source() == source).count();
        }

        public long implementedCountBySource(RuleSource source) {
            return implementedIds.stream()
                    .filter(id -> allRules.get(id).source() == source)
                    .count();
        }

        public long testedCountBySource(RuleSource source) {
            return testedIds.stream()
                    .filter(id -> allRules.get(id).source() == source)
                    .count();
        }
    }

    /** Computes coverage using the real {@code reference/rules.md}, {@code gameServer/}, and {@code gameServerTest/}. */
    public static Coverage compute() {
        return compute(RulesReference.defaultPath(), DEFAULT_MAIN_ROOT, DEFAULT_TEST_ROOT);
    }

    /** Computes coverage against arbitrary roots — used directly by tests. */
    public static Coverage compute(Path rulesPath, Path mainRoot, Path testRoot) {
        LinkedHashMap<String, RulesReference.ParsedRule> rules = RulesReference.parseById(rulesPath);
        Set<String> implementedIds = toDashedIds(scanReferences(mainRoot, MAIN_EXCLUDED_FILES), rules.keySet());
        Set<String> testedIds = toDashedIds(scanReferences(testRoot, TEST_EXCLUDED_FILES), rules.keySet());
        return new Coverage(rules, implementedIds, testedIds);
    }

    /**
     * Recursively scans {@code root} for {@code .java} files (skipping any file named in
     * {@code excludedFileNames}) and returns the set of underscored {@code RuleId} constant
     * names (e.g. {@code "CORE_BG_010"}) referenced as {@code RuleId.<CONSTANT>} tokens.
     *
     * <p>Package-visible so tests can point it at a temp directory containing a small snippet
     * to prove the scan logic actually finds tokens, independent of the real source trees.
     */
    static Set<String> scanReferences(Path root, Set<String> excludedFileNames) {
        if (!Files.exists(root)) {
            return Set.of();
        }
        Set<String> found = new LinkedHashSet<>();
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !excludedFileNames.contains(p.getFileName().toString()))
                    .forEach(p -> found.addAll(tokensIn(readFile(p))));
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to walk " + root, e);
        }
        return found;
    }

    private static Set<String> tokensIn(String content) {
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = TOKEN.matcher(content);
        while (matcher.find()) {
            tokens.add(matcher.group(1));
        }
        return tokens;
    }

    private static String readFile(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read " + path, e);
        }
    }

    private static Set<String> toDashedIds(Set<String> underscoredTokens, Set<String> knownDashedIds) {
        Set<String> result = new LinkedHashSet<>();
        for (String token : underscoredTokens) {
            String dashed = token.replace('_', '-');
            if (knownDashedIds.contains(dashed)) {
                result.add(dashed);
            }
        }
        return result;
    }

    /**
     * Checks that {@link RuleId}'s constants exactly match the IDs parsed from
     * {@code reference/rules.md} (by dashed ID string). Returns the set of mismatches described
     * as human-readable strings; empty means parity holds.
     */
    static Set<String> checkParity(LinkedHashMap<String, RulesReference.ParsedRule> rulesFromFile) {
        Set<String> fromFile = new LinkedHashSet<>(rulesFromFile.keySet());
        Set<String> fromEnum = new LinkedHashSet<>();
        for (RuleId id : RuleId.values()) {
            fromEnum.add(id.ruleId());
        }

        Set<String> problems = new LinkedHashSet<>();
        for (String id : fromFile) {
            if (!fromEnum.contains(id)) {
                problems.add("in reference/rules.md but missing from RuleId enum: " + id);
            }
        }
        for (String id : fromEnum) {
            if (!fromFile.contains(id)) {
                problems.add("in RuleId enum but not in reference/rules.md: " + id);
            }
        }
        return problems;
    }

    public static void main(String[] args) throws IOException {
        Coverage coverage = compute();

        Set<String> parityProblems = checkParity(coverage.allRules());
        if (!parityProblems.isEmpty()) {
            System.err.println("RuleId enum / reference/rules.md parity check FAILED:");
            parityProblems.forEach(p -> System.err.println("  - " + p));
            System.err.println("Regenerate RuleId.java via engine.rules.RuleIdSourceGenerator.");
            System.exit(1);
            return;
        }

        printSummary(coverage);
        writeMarkdownReport(coverage, DEFAULT_REPORT_PATH);
        System.out.println("Wrote " + DEFAULT_REPORT_PATH.toAbsolutePath());
    }

    private static void printSummary(Coverage coverage) {
        System.out.println("=== Rule-ID coverage dashboard ===");
        System.out.println("Total rule IDs:     " + coverage.total());
        System.out.println("Implemented:        " + coverage.implementedCount());
        System.out.println("Tested:             " + coverage.testedCount());
        System.out.println("Unimplemented:      " + coverage.unimplementedCount());
        System.out.println();
        System.out.println("By source:");
        for (RuleSource source : RuleSource.values()) {
            System.out.printf(
                    "  %-3s total=%-4d implemented=%-4d tested=%-4d%n",
                    source,
                    coverage.countBySource(source),
                    coverage.implementedCountBySource(source),
                    coverage.testedCountBySource(source));
        }
    }

    private static void writeMarkdownReport(Coverage coverage, Path reportPath) throws IOException {
        Files.createDirectories(reportPath.getParent());

        StringBuilder sb = new StringBuilder();
        sb.append("# Rule-ID coverage report\n\n");
        sb.append("Total rule IDs: ").append(coverage.total()).append("\n\n");
        sb.append("- Implemented: ").append(coverage.implementedCount())
                .append(" / ").append(coverage.total()).append("\n");
        sb.append("- Tested: ").append(coverage.testedCount())
                .append(" / ").append(coverage.total()).append("\n");
        sb.append("- Unimplemented: ").append(coverage.unimplementedCount())
                .append(" / ").append(coverage.total()).append("\n\n");
        sb.append("| Rule ID | Source | Implemented | Tested |\n");
        sb.append("|---|---|---|---|\n");
        for (RulesReference.ParsedRule rule : coverage.allRules().values()) {
            sb.append("| ").append(rule.id())
                    .append(" | ").append(rule.source())
                    .append(" | ").append(coverage.implementedIds().contains(rule.id()) ? "yes" : "no")
                    .append(" | ").append(coverage.testedIds().contains(rule.id()) ? "yes" : "no")
                    .append(" |\n");
        }

        Files.writeString(reportPath, sb.toString());
    }
}
