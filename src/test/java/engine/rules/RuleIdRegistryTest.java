package engine.rules;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The parity guarantee for the whole traceability mechanism: {@link RuleId}'s constants must
 * exactly match the IDs in {@code docs/rules.md}. Any drift — a rule added, removed,
 * renumbered, or a stale/typo'd constant — fails the build, per CLAUDE.md "Rule-ID
 * traceability" and docs/architecture.md §9. If this test fails, regenerate {@code RuleId.java} via
 * {@link RuleIdSourceGenerator#main}.
 */
class RuleIdRegistryTest {

    @Test
    void hasExactly384Constants() {
        assertEquals(384, RuleId.values().length);
    }

    @Test
    void constantsExactlyMatchReferenceRulesMd() {
        Set<String> fromEnum = Arrays.stream(RuleId.values())
                .map(RuleId::ruleId)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<String> fromFile = new LinkedHashSet<>(
                RulesReference.parseById(RulesReference.defaultPath()).keySet());

        assertEquals(fromFile, fromEnum);
    }

    @Test
    void accessorsRoundTripTheDashedId() {
        RuleId id = RuleId.CORE_BG_010;
        assertEquals("CORE-BG-010", id.ruleId());
        assertEquals("CORE", id.section());
        assertEquals(RuleSource.BG, id.source());
        assertEquals(10, id.number());
        assertEquals(id, RuleId.of("CORE-BG-010"));
    }
}
