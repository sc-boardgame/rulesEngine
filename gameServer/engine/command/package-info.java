/**
 * The sealed {@code Command} hierarchy plus the typed {@code Rejection} hierarchy. Rejections
 * carry the {@code RuleId} that governs them, so every refusal is traceable back to a specific
 * rule in reference/rules.md.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine.command;
