package engine.state;

import engine.catalog.Side;
import java.io.Serializable;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * One planet in the galaxy (docs/architecture.md §4 "Planet & the galaxy"). Which sides *have*
 * connectors at all is printed, catalog data ({@code engine.catalog.PlanetDef#connectorSides}) —
 * not stored here, per principle 4. {@code orientation}, though, cannot be derived the same way:
 * it is the one non-derivable galaxy-placement fact, recording how far the tile's printed
 * reference layout has been rotated relative to the galaxy's fixed compass frame ({@code
 * engine.query.GalaxyPlacementQuery}), chosen once at placement time ({@code GAL-BG-050}'s "any
 * position/orientation") and needed to know which compass sides are open even before any route
 * ever occupies one — a fact routes alone could never reconstruct.
 *
 * <p>Both {@code inPlayerHand} and {@code orientation} are {@code Optional}, unlike
 * docs/architecture.md's sketch: a drawn-but-not-yet-placed planet is held by exactly one player
 * during the two-round placement dance ({@code GAL-BG-010}…{@code 070}) and has no orientation
 * yet either, but every planet reachable outside of Setup — the only case M1's fixture builder
 * produces — has already been placed, holds no one, and has a real orientation.
 */
public record Planet(
        PlanetId id,
        Optional<PlayerId> inPlayerHand,
        PVector<Depletion> depletion,
        Optional<Side> orientation
) implements Serializable {

    private Object writeReplace() {
        return new SerialProxy(id, inPlayerHand.orElse(null), depletion, orientation.orElse(null));
    }

    private record SerialProxy(
            PlanetId id, PlayerId inPlayerHand, PVector<Depletion> depletion, Side orientation)
            implements Serializable {
        private Object readResolve() {
            return new Planet(id, Optional.ofNullable(inPlayerHand), depletion, Optional.ofNullable(orientation));
        }
    }
}
