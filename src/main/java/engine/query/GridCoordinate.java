package engine.query;

/**
 * A plain, query-derived 2D grid position — never stored on {@code GameState}. A planet's
 * position in the galaxy is fully derivable by walking {@code GameState.routes()}'s existing
 * {@code NavigationRoute.NormalRoute} edges from an arbitrary already-placed anchor ({@code
 * engine.catalog.Side}'s fixed 4-direction abstraction supplying the direction vectors), the
 * same "don't store what's derivable" reasoning (docs/architecture.md §4 principle 4) that keeps
 * position off {@code Planet} — and a placed planet's chosen orientation too, recovered the same
 * way ({@code engine.query.GalaxyPlacementQuery.Placement}/{@code #derivePlacements}). Not part
 * of {@code GameState}, so never serialized.
 */
public record GridCoordinate(int x, int y) {
}
