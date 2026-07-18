package engine.catalog;

import java.io.Serializable;
import java.util.Optional;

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
 * {@code supportValue} is {@code RuleId.CBT_BG_080}'s Faction Sheet support value, printed for
 * every unit except the five that can target neither ground nor flying (Queen, Defiler, Science
 * Vessel, High Templar, Arbiter). An absent value means "nothing printed", genuinely distinct from
 * a printed {@code 0} (the Zerg Scourge has one); {@code RuleId.GVF_BG_060} already treats "cannot
 * target the front-line unit" as contributing nothing regardless, so the distinction is real
 * fidelity to the printed component, not yet behavior-changing.
 *
 * <p>{@code java.util.Optional} does not itself implement {@code Serializable}, so this record
 * substitutes a serializable proxy on the wire (the same pattern {@code engine.state.Planet}/
 * {@code engine.state.ResourceCard} already use) rather than weakening the public
 * {@code Optional<Integer>} accessor type.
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
        Optional<Integer> supportValue
) implements Serializable {

    private Object writeReplace() {
        return new SerialProxy(
                id, race, printedName, cost, componentCount, type, canTargetGround, canTargetFlying,
                supportValue.orElse(null));
    }

    private record SerialProxy(
            UnitDefId id,
            Race race,
            String printedName,
            Cost cost,
            int componentCount,
            UnitType type,
            boolean canTargetGround,
            boolean canTargetFlying,
            Integer supportValue
    ) implements Serializable {
        private Object readResolve() {
            return new UnitDef(
                    id, race, printedName, cost, componentCount, type, canTargetGround, canTargetFlying,
                    Optional.ofNullable(supportValue));
        }
    }
}
