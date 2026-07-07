package engine.state;

import java.io.Serializable;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * One planet in the galaxy (docs/architecture.md §4 "Planet & the galaxy"). {@code connectorSides} is
 * deliberately absent: which sides have connectors is derivable from {@code GameState.routes()}
 * plus the planet's catalog entry (principle 4).
 *
 * <p>{@code inPlayerHand} is {@code Optional}, unlike docs/architecture.md's sketch: a drawn-but-not-
 * yet-placed planet is held by exactly one player during the two-round placement dance
 * ({@code GAL-BG-010}…{@code 070}), but every planet reachable outside of Setup — the only case
 * M1's fixture builder produces — has already been placed and holds no one.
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
