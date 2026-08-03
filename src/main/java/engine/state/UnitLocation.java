package engine.state;

import java.io.Serializable;

/**
 * Where one physical unit figure currently sits (docs/brood-war-plan.md §3 Decision D11). Most
 * units are {@link InArea}; a unit built onto — or moved onto — certain Stage I Leadership cards
 * (Covert Operations, Conclave Fleet) is held there instead, off the board entirely, until moved
 * back. Neither an {@code Optional<PlanetId>} nor a sentinel planet was acceptable: the first
 * makes ~every reader handle an absence it will forget to handle, and the second is precisely the
 * "quiet field nobody reads" trap the base game's own Assist gap-fix cost three milestones
 * (`docs/plans/gap-fix-assist-printed-unit-property-plan.md`) — a sealed type instead forces the
 * compiler to enumerate every reader.
 *
 * <p>Which readings count an off-board unit and which don't is a standing table, not a per-call
 * judgment — see {@code docs/brood-war-plan.md}'s own D11 table: {@code ComponentLimitQuery} and
 * {@code WIN-BG-090} elimination count it (it is still a physical figure out of the box, and its
 * owner has not physically lost it); area control, area unit limits, {@code REGR-BG-020}
 * unguarded-base destruction, and battle participation all don't (it is on no planet at all).
 */
public sealed interface UnitLocation extends Serializable {

    /** The ordinary case: on the board, in one area of one planet. */
    record InArea(PlanetId planet, int areaIndex) implements UnitLocation {
    }

    /** Held on a Stage I Leadership card's own printed holding area, off the board. */
    record HeldOnLeadershipCard(LeadershipCardId card) implements UnitLocation {
    }
}
