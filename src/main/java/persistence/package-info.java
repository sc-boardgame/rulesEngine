/**
 * The command log (durable, re-foldable source of truth) plus an in-memory stack of recent
 * states (cache, for O(1) undo/inspection/reconnection, rebuilt by folding the log on load) —
 * both kept entirely behind {@link engine.Engine} (docs/architecture.md §7). Nothing outside this
 * package and the facade depends on how history is stored.
 *
 * <p>Empty for now: the first implementation can be snapshot-stack only and grow a command log
 * later without touching a reducer or rule (docs/architecture.md §7). Not needed until the engine
 * has real commands to log, starting M2.
 *
 * <p>See docs/architecture.md §10 for the full package layout and dependency-direction rationale.
 */
package persistence;
