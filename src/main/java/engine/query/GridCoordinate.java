package engine.query;

/**
 * A plain, query-derived 2D grid position (M6.1, {@code docs/plans/m6-setup-galaxy-plan.md}'s
 * Finding 3) — never stored on {@code GameState}. A planet's position in the galaxy is fully
 * derivable by walking {@code GameState.routes()}'s existing {@code NavigationRoute.NormalRoute}
 * edges from the round-1 center planet ({@code engine.state.Planet.Side}'s fixed 4-direction
 * abstraction supplying the direction vectors), the same "don't store what's derivable" reasoning
 * (docs/architecture.md §4 principle 4) that already kept {@code Planet} itself free of a
 * connector-sides field. {@code engine.query.GalaxyPlacementQuery} (M6.5) is the first real
 * consumer; not part of {@code GameState}, so never serialized.
 */
public record GridCoordinate(int x, int y) {
}
