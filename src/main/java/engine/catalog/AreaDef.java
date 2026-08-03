package engine.catalog;

import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one area of a planet (docs/brood-war-plan.md §3 Decision D9).
 * Consolidates what used to be three of {@link PlanetDef}'s own parallel, index-aligned lists
 * (area count, conquest-point value, unit limit) into one list of these, plus the two genuinely
 * new Brood War facts a fourth parallel list would have added: {@code restriction} ({@code
 * RuleId.UNIT_BW_015}'s ground-only/flying-only icon) and {@code strategic} ({@code SPO-BW-037}'s
 * strategic-area flag — data only in this milestone, BW1; the "executes as special" rule itself is
 * BW5's job). Every base-game area is {@code AreaRestriction.ANY}/non-strategic — a base-game
 * refactor with no base-game behavior change.
 *
 * <p>{@code unitLimit} is {@code RuleId.UNIT_BG_010}/{@code 020}'s printed per-area unit limit;
 * {@code conquestPoints} is the printed conquest-point value, {@code 0} where an area has no
 * conquest-point icon at all ({@code RuleId.CORE_BG_030}'s "controls"/{@code REGR-BG-110}/{@code
 * WIN-BG-020}).
 */
public record AreaDef(int unitLimit, AreaRestriction restriction, boolean strategic, int conquestPoints)
        implements Serializable {

    /** Convenience for the base-game common case: no restriction, not strategic. */
    public AreaDef(int unitLimit, int conquestPoints) {
        this(unitLimit, AreaRestriction.ANY, false, conquestPoints);
    }
}
