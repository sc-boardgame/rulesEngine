package engine.state;

import java.io.Serializable;

/**
 * A thin id + location record (docs/architecture.md §4) — one of Tactical Mastery's special
 * conquest-point tokens (docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.12), shaped
 * after {@link GuardToken} per Finding F7. An area holding one "is considered to provide 1
 * conquest point in addition to any other resources or benefits": {@code
 * engine.query.RegroupingQuery#conquestPointValue} adds it on top of the area's printed value.
 * Permanent — no printed text ever removes one (Decision D8).
 */
public record ConquestPointToken(ConquestPointTokenId id, PlanetId planet, int areaIndex) implements Serializable {
}
