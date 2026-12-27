package engine.rules;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies {@link RulesReference} against the real {@code docs/rules.md}. These numbers
 * are the "VERIFIED parsing facts" anchor for the whole rule-ID traceability subsystem — if
 * this test's counts ever change, {@code docs/rules.md} changed and {@code RuleId.java}
 * must be regenerated (see {@link RuleIdSourceGenerator}).
 */
class RulesReferenceTest {

    private final Path path = RulesReference.defaultPath();

    @Test
    void parsesExactly382UniqueRuleIds() {
        List<RulesReference.ParsedRule> rules = RulesReference.parse(path);
        assertEquals(382, rules.size());

        long uniqueIds = rules.stream().map(RulesReference.ParsedRule::id).distinct().count();
        assertEquals(382, uniqueIds);
    }

    @Test
    void splitsBySourceCorrectly() {
        List<RulesReference.ParsedRule> rules = RulesReference.parse(path);

        long bg = rules.stream().filter(r -> r.source() == RuleSource.BG).count();
        long bw = rules.stream().filter(r -> r.source() == RuleSource.BW).count();

        // Measured directly against docs/rules.md (269 + 113 = 382 total unique IDs).
        assertEquals(269, bg);
        assertEquals(113, bw);
        assertEquals(382, bg + bw);
    }

    @Test
    void has26DistinctSectionPrefixes() {
        List<RulesReference.ParsedRule> rules = RulesReference.parse(path);
        Set<String> prefixes = rules.stream().map(RulesReference.ParsedRule::prefix).collect(Collectors.toSet());
        assertEquals(26, prefixes.size());
    }

    @Test
    void containsKnownAnchorIds() {
        var byId = RulesReference.parseById(path);

        assertTrue(byId.containsKey("CORE-BG-010"));
        assertEquals(RuleSource.BG, byId.get("CORE-BG-010").source());

        assertTrue(byId.containsKey("REGR-BW-015"));
        assertEquals(RuleSource.BW, byId.get("REGR-BW-015").source());
    }

    @Test
    void detectsAtLeastOneSupersededRule() {
        List<RulesReference.ParsedRule> rules = RulesReference.parse(path);
        assertTrue(rules.stream().anyMatch(RulesReference.ParsedRule::superseded));
    }
}
