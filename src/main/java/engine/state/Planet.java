package engine.state;

import java.io.Serializable;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * One planet in the galaxy (docs/architecture.md §4 "Planet & the galaxy"). Which sides *have*
 * connectors at all is printed, catalog data ({@code engine.catalog.PlanetDef#connectorSides}) —
 * not stored here, per principle 4. Neither is a placed planet's orientation: like its position,
 * it is fully derivable from {@code GameState.routes()} — {@code engine.query.GalaxyPlacementQuery
 * #derivePlacements} walks the route graph to recover both together, since each {@link
 * RouteEndpoint#side} is now understood as a printed (planet-local) connector side, and a route
 * therefore pins the relative rotation between the two planets it connects. Nothing about a
 * placed planet's rotation needs storing here.
 *
 * <p>{@code inPlayerHand} is {@code Optional}, unlike docs/architecture.md's sketch: a
 * drawn-but-not-yet-placed planet is held by exactly one player during the two-round placement
 * dance ({@code GAL-BG-010}…{@code 070}), but every planet reachable outside of Setup — the only
 * case M1's fixture builder produces — has already been placed and holds no one.
 */
public record Planet(
        PlanetId id,
        Optional<PlayerId> inPlayerHand,
        PVector<Depletion> depletion
) implements Serializable {

    private Object writeReplace() {
        return new SerialProxy(id, inPlayerHand.orElse(null), depletion);
    }

    private record SerialProxy(PlanetId id, PlayerId inPlayerHand, PVector<Depletion> depletion)
            implements Serializable {
        private Object readResolve() {
            return new Planet(id, Optional.ofNullable(inPlayerHand), depletion);
        }
    }
}
