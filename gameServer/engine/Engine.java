package engine;

/**
 * The engine facade — the single entry point to the rules engine (architecture.md §3).
 *
 * <p>At M0 this is an intentionally empty skeleton: the three operations
 * ({@code reduce}, {@code viewFor}, {@code legalCommands}) are defined by the design but the
 * types they operate on ({@code GameState}, {@code Command}, {@code ReduceResult},
 * {@code PlayerView}) do not exist yet — they arrive with the domain model in M1 and the
 * reducer skeleton in M2 (see implementation-plan.md). This placeholder exists so the package
 * skeleton compiles and the build/CI/coverage scaffolding has something real to stand on.
 */
public interface Engine {
    // reduce(GameState, Command)      -> ReduceResult   (M2)
    // viewFor(GameState, PlayerId)    -> PlayerView      (M3)
    // legalCommands(GameState, PlayerId) -> List<Command> (M2+)
}
