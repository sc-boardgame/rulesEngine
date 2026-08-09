package engine.query;

import engine.catalog.Catalog;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;
import engine.catalog.UnitPredicate;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.UnitId;

/**
 * The single reading every {@code Ability.ForcesOpponentToDestroyMatchingUnit} candidate set uses
 * to resolve a {@link UnitPredicate} against a real unit (D2, BW9.10,
 * docs/plans/bw9-combat-technology-cards-plan.md). {@code candidate}'s own {@link UnitDef} is
 * resolved via {@link UnitDefQuery#of} ({@code SET-BW-008}); {@code abilityOwner} is read only by
 * {@link UnitPredicate.CostBelowUnitCount}, whose printed comparison counts the ability owner's —
 * not the candidate's — own live units in {@code frame}'s contested area.
 */
public final class UnitPredicateQuery {

    private UnitPredicateQuery() {
    }

    public static boolean matches(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId abilityOwner,
            UnitId candidate, UnitPredicate predicate) {
        UnitDef def = UnitDefQuery.of(catalog, state.ruleset().broodWar(), candidate.type());
        return switch (predicate) {
            case UnitPredicate.OfType p -> def.type() == p.type();
            case UnitPredicate.AssistUnit ignored -> def.assist();
            case UnitPredicate.CostBelowUnitCount p -> def.type() == p.type()
                    && def.cost().mineral() + def.cost().gas() < liveCountOf(state, frame, abilityOwner, p.countedUnit());
        };
    }

    private static long liveCountOf(GameState state, Frame.BattleFrame frame, PlayerId owner, UnitDefId countedUnit) {
        return BattleQuery.unitsInContestedArea(state, frame, owner).stream()
                .filter(unit -> unit.type().equals(countedUnit))
                .count();
    }
}
