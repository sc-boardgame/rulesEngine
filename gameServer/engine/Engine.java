package engine;

/**
 * The engine facade: the single entry point through which a client reaches {@code reduce},
 * {@code viewFor}, and {@code legalCommands} (architecture.md §3).
 *
 * <p>Deliberately empty at M0 — its real shape depends on {@code GameState}, {@code Command},
 * {@code Event}, and {@code PlayerView}, none of which exist yet (those arrive in M1 and M2).
 * This placeholder exists only to prove the package skeleton compiles and to give M2 a file to
 * flesh out. See implementation-plan.md's M0/M2 sections.
 */
public interface Engine {
}
