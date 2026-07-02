/**
 * The engine facade package. Holds {@link engine.Engine}, the single entry point to the rules
 * engine (reduce / viewFor / legalCommands). Nothing depends on {@code persistence} or
 * {@code engine.view} except this facade.
 *
 * <p>See architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package engine;
