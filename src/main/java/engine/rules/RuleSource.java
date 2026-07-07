package engine.rules;

/**
 * Which ruleset a rule ID belongs to: base game or the Brood War expansion. Mirrors the
 * {@code SRC} segment of a rule ID in {@code docs/rules.md} (e.g. {@code CORE-BG-010},
 * {@code REGR-BW-015}). See CLAUDE.md "BG/BW as config from day one" and docs/architecture.md §8.
 */
public enum RuleSource {
    BG,
    BW
}
