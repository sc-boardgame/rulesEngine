package engine.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * One-shot source generator for {@code gameServer/engine/rules/RuleId.java}.
 *
 * <p>This is <strong>not</strong> a JUnit test (it has no {@code @Test} methods, so
 * {@code ./gradlew test} never picks it up or runs it) and it is not wired into any Gradle
 * task. It is a throwaway-but-committed tool: run its {@code main} by hand whenever
 * {@code reference/rules.md} gains, loses, or renumbers a rule ID, to regenerate
 * {@code RuleId.java}. {@link RuleIdRegistryTest} then guarantees the checked-in enum and
 * {@code reference/rules.md} stay in lockstep — never hand-edit {@code RuleId.java}.
 *
 * <p>Invoke with: {@code java -cp <classes> engine.rules.RuleIdSourceGenerator} from the repo
 * root, or via an ad hoc {@code JavaExec}/test run. See CLAUDE.md "Rule-ID traceability".
 */
public final class RuleIdSourceGenerator {

    private RuleIdSourceGenerator() {
    }

    public static void main(String[] args) throws IOException {
        Path rulesPath = RulesReference.defaultPath();
        List<RulesReference.ParsedRule> rules = RulesReference.parse(rulesPath);
        String source = generate(rules);

        Path outPath = Paths.get("gameServer", "engine", "rules", "RuleId.java");
        Files.writeString(outPath, source, StandardCharsets.UTF_8);
        System.out.println("Wrote " + rules.size() + " constants to " + outPath.toAbsolutePath());
    }

    static String generate(List<RulesReference.ParsedRule> rules) {
        StringBuilder sb = new StringBuilder();
        sb.append("package engine.rules;\n\n");
        sb.append("import java.util.LinkedHashMap;\n");
        sb.append("import java.util.Map;\n\n");
        sb.append("/**\n");
        sb.append(" * One compile-time constant per rule ID in {@code reference/rules.md} — the typed\n");
        sb.append(" * traceability constants cited from reducer branches, rule predicates, effect handlers,\n");
        sb.append(" * typed {@code Rejection}s, and tests (CLAUDE.md \"Rule-ID traceability\";\n");
        sb.append(" * architecture.md §9).\n");
        sb.append(" *\n");
        sb.append(" * <p><strong>GENERATED. Do not edit by hand.</strong> Produced from {@code reference/rules.md}\n");
        sb.append(" * by {@code engine.rules.RuleIdSourceGenerator} (in {@code gameServerTest/}). Its parity with\n");
        sb.append(" * {@code reference/rules.md} is enforced by {@code RuleIdRegistryTest} — any drift (a rule\n");
        sb.append(" * added, removed, renumbered, or a stale constant) fails the build. Regenerate by running\n");
        sb.append(" * the generator's {@code main}, never by editing this file directly.\n");
        sb.append(" */\n");
        sb.append("public enum RuleId {\n\n");

        for (int i = 0; i < rules.size(); i++) {
            RulesReference.ParsedRule rule = rules.get(i);
            String constant = rule.id().replace('-', '_');
            sb.append("    ").append(constant);
            sb.append(i == rules.size() - 1 ? ";\n\n" : ",\n");
        }

        sb.append("""
                    private static final Map<String, RuleId> BY_DASHED_ID = new LinkedHashMap<>();

                    static {
                        for (RuleId ruleId : values()) {
                            BY_DASHED_ID.put(ruleId.ruleId(), ruleId);
                        }
                    }

                    /** Looks up a constant by its dashed rule ID, e.g. {@code "CORE-BG-010"}. */
                    public static RuleId of(String dashedId) {
                        RuleId found = BY_DASHED_ID.get(dashedId);
                        if (found == null) {
                            throw new IllegalArgumentException("Unknown rule ID: " + dashedId);
                        }
                        return found;
                    }

                    /** The dashed rule ID this constant represents, e.g. {@code "CORE-BG-010"}. */
                    public String ruleId() {
                        return name().replace('_', '-');
                    }

                    /** The section prefix, e.g. {@code "CORE"} for {@code CORE-BG-010}. */
                    public String section() {
                        return name().substring(0, name().indexOf('_'));
                    }

                    /** {@link RuleSource#BG} or {@link RuleSource#BW}. */
                    public RuleSource source() {
                        String[] parts = name().split("_");
                        return RuleSource.valueOf(parts[parts.length - 2]);
                    }

                    /** The numeric suffix, e.g. {@code 10} for {@code CORE-BG-010}. */
                    public int number() {
                        String[] parts = name().split("_");
                        return Integer.parseInt(parts[parts.length - 1]);
                    }
                }
                """);

        return sb.toString();
    }
}
