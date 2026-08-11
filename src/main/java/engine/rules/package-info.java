/**
 * Home of the {@code RuleId} traceability registry ({@code RuleId}, {@code RuleCoverageReport},
 * {@code RulesReference}, {@code RuleSource}) plus pure predicates and value calculators that
 * never traverse {@code GameState} — they take only already-resolved values (a {@code Unit}, a
 * {@code CardDef}, a {@code Catalog}) and cite rule IDs. {@link engine.rules.CombatValueRules} is
 * the model case: see its own Javadoc for why it stays independent of {@code engine.query} rather
 * than reusing a query lookup. Anything that needs to scan the live board belongs in {@code
 * engine.query} instead, even if it's equally a "predicate" in shape — see that package's own
 * Javadoc for the operative test. Depends only on {@code engine.state} and {@code engine.catalog}.
 *
 * <p>See docs/architecture.md §9 for the full package layout and dependency-direction rationale.
 */
package engine.rules;
