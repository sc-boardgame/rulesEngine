package engine.catalog;

import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one unit type (docs/architecture.md §4 principle 1): its race,
 * build cost ({@code RES-BG-010}), and the total number of physical unit tokens a faction of that
 * race has ({@code UNIT-BG-050}) — that component-count limit is not enforced before M4.6, this
 * only carries the printed number.
 *
 * <p>Combat stats arrived at M8.1 (docs/plans/m8-combat-core-plan.md, {@code docs/data/units.csv}):
 * {@code type} is {@code RuleId.GVF_BG_010}'s ground/flying; {@code canTargetGround}/
 * {@code canTargetFlying} are {@code RuleId.GVF_BG_020}'s <em>target</em> capabilities — what the
 * unit can shoot at, not its own type, and both being {@code false} is legal and expected;
 * {@code assist} is {@code RuleId.KEY_BG_080}'s printed Faction Sheet keyword — a unit with assist
 * is always a supporting unit, never a front-line unit ({@code docs/plans/gap-fix-assist-printed-unit-property-plan.md});
 * {@code supportValue} is {@code RuleId.CBT_BG_080}'s Faction Sheet support value, printed for
 * every unit, {@code 0} for the five assist units (Queen, Defiler, Science Vessel, High Templar,
 * Arbiter) since {@code assist}, not an absent value, is the real discriminator for those five.
 */
public record UnitDef(
        UnitDefId id,
        Race race,
        String printedName,
        Cost cost,
        int componentCount,
        UnitType type,
        boolean canTargetGround,
        boolean canTargetFlying,
        boolean assist,
        int supportValue
) implements Serializable { }
