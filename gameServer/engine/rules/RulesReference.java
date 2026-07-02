package engine.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser for {@code reference/rules.md}, the rule-ID source of truth.
 *
 * <p>This is the read side of the rule-ID traceability mechanism described in CLAUDE.md
 * ("Conventions" / "Rule-ID traceability") and architecture.md §9: {@code reference/rules.md}
 * is a live completeness checklist, and this class is what turns its ID-tagged bullet lines
 * into data the rest of the tooling ({@link RuleId}, {@link RuleCoverageReport}) can consume.
 *
 * <p>This is dev/tooling code, not part of the {@code reduce} hot path — file I/O here is
 * intentional and does not violate the engine's purity discipline (CLAUDE.md "Non-negotiable
 * properties").
 */
public final class RulesReference {

    /**
     * Matches a rule definition line, e.g.:
     * {@code - **[CORE-BG-010]** A **unit** is a single plastic figure...}
     * or a superseded (struck-through) one:
     * {@code - ~~**[SPO-BG-020]**~~ **(replaced under Brood War → SPO-BW-025)** ...}
     *
     * <p>Group 1: present ({@code ~~}) iff the rule is struck through (superseded/replaced).
     * Group 2: section prefix (e.g. {@code CORE}). Group 3: source ({@code BG}|{@code BW}).
     * Group 4: number.
     */
    private static final Pattern RULE_LINE =
            Pattern.compile("^- (~~)?\\*\\*\\[([A-Z]+)-(BG|BW)-(\\d+)\\]\\*\\*");

    private RulesReference() {
    }

    /**
     * A single parsed rule-ID definition line from {@code reference/rules.md}.
     *
     * @param id         the dashed rule ID, e.g. {@code "CORE-BG-010"}
     * @param prefix     the section prefix, e.g. {@code "CORE"}
     * @param source     {@link RuleSource#BG} or {@link RuleSource#BW}
     * @param number     the numeric suffix, e.g. {@code 10}
     * @param superseded whether this definition line is struck through in the source (i.e. the
     *                   base rule has been replaced by a Brood War rule)
     */
    public record ParsedRule(String id, String prefix, RuleSource source, int number, boolean superseded) {
    }

    /**
     * Resolves the path to {@code reference/rules.md}: the {@code sc.rules.reference} system
     * property if set (wired for tests by {@code build.gradle.kts}), otherwise the
     * repo-root-relative path {@code reference/rules.md} (so tools like
     * {@link RuleCoverageReport#main} work when run from the repo root without that property).
     */
    public static Path defaultPath() {
        String property = System.getProperty("sc.rules.reference");
        return property != null ? Paths.get(property) : Paths.get("reference/rules.md");
    }

    /**
     * Parses every rule definition line in {@code path}, in file order, deduplicated by ID
     * (first occurrence wins — see {@code reference/rules.md}'s Conventions section, which
     * contains two IDs also used as illustrative examples ahead of their real definitions).
     */
    public static List<ParsedRule> parse(Path path) {
        return new ArrayList<>(parseById(path).values());
    }

    /**
     * Same as {@link #parse(Path)} but keyed by ID, preserving encounter (file) order.
     */
    public static LinkedHashMap<String, ParsedRule> parseById(Path path) {
        LinkedHashMap<String, ParsedRule> byId = new LinkedHashMap<>();
        List<String> lines;
        try {
            lines = Files.readAllLines(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read rules reference at " + path, e);
        }
        for (String line : lines) {
            Matcher matcher = RULE_LINE.matcher(line);
            if (!matcher.find()) {
                continue;
            }
            boolean superseded = matcher.group(1) != null;
            String prefix = matcher.group(2);
            RuleSource source = RuleSource.valueOf(matcher.group(3));
            int number = Integer.parseInt(matcher.group(4));
            String id = prefix + "-" + source + "-" + matcher.group(4);
            byId.putIfAbsent(id, new ParsedRule(id, prefix, source, number, superseded));
        }
        return byId;
    }
}
