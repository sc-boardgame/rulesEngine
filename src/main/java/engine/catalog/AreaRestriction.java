package engine.catalog;

/**
 * {@code RuleId.UNIT_BW_015}: a Brood War area's printed ground-only/flying-only unit-limit icon,
 * or the absence of one. Every base-game area is {@link #ANY} ({@code docs/brood-war-plan.md} D9's
 * "no base-game behavior change"); enforcement at movement/construction/placement entry points is
 * a later milestone (BW4) — this is only the printed catalog fact.
 */
public enum AreaRestriction {
    ANY,
    GROUND_ONLY,
    FLYING_ONLY
}
