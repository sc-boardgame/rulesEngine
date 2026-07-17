package engine.query;

/**
 * A plain, query-derived 2D grid position (M6.1, {@code docs/plans/m6-setup-galaxy-plan.md}'s
 * Finding 3) — never stored on {@code GameState}. A planet's position in the galaxy is fully
 * derivable by walking {@code GameState.routes()}'s existing {@code NavigationRoute.NormalRoute}
 * edges from an arbitrary already-placed anchor ({@code engine.catalog.Side}'s fixed 4-direction
 * abstraction supplying the direction vectors), the same "don't store what's derivable" reasoning
 * (docs/architecture.md §4 principle 4) that keeps position off {@code Planet} — and, since a
 * correction post-M6.5, a placed planet's chosen orientation too, recovered the same way ({@code
 * engine.query.GalaxyPlacementQuery.Placement}/{@code #derivePlacements}). {@code
 * engine.query.GalaxyPlacementQuery} (M6.5) is the first real consumer; not part of {@code
 * GameState}, so never serialized.
 */
public record GridCoordinate(int x, int y) {
}
