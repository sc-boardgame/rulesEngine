package engine.state;

import java.io.Serializable;

/**
 * A thin id + location record; owner resolves via {@code id} (docs/architecture.md §4) — mirrors
 * {@link Base}'s own shape field-for-field. Placed by {@code DEF-BW-040} in the area a Defend
 * order just resolved in; discarded either for {@code BTL-BW-035}'s +2 health start-of-battle
 * bonus or, if its owner no longer controls {@code planet}/{@code areaIndex}, by {@code
 * DEF-BW-070}'s loss-of-control cleanup.
 */
public record GuardToken(GuardTokenId id, PlanetId planet, int areaIndex) implements Serializable {
}
