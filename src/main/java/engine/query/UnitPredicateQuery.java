package engine.query;

import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.Cost;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;
import engine.catalog.UnitPredicate;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.UnitId;
import java.util.stream.Stream;

/**
 * The single reading every {@code Ability.ForcesOpponentToDestroyMatchingUnit} candidate set uses
 * to resolve a {@link UnitPredicate} against a real unit (D2, BW9.10,
 * docs/plans/bw9-combat-technology-cards-plan.md). {@code candidate}'s own {@link UnitDef} is
 * resolved via {@link UnitDefQuery#of} ({@code SET-BW-008}); {@code abilityOwner} is read only by
 * {@link UnitPredicate.CostBelowUnitCount}, whose printed comparison counts the ability owner's —
 * not the candidate's — own live units in {@code frame}'s contested area.
 *
 * <p>{@code RuleId.HERO_BW_070} (docs/plans/bw10-heroes-stage-two-leadership-plan.md Decision D3):
 * a hero never matches, whatever the predicate — the one uniform filter every {@code
 * ForcesOpponentToDestroyMatchingUnit} candidate set inherits automatically, regardless of the
 * ability's own source (Technology card, Leadership card, or hero), with no provenance field on
 * the ability record and no per-call-site source tracking.
 */
public final class UnitPredicateQuery {

    private UnitPredicateQuery() {
    }

    public static boolean matches(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId abilityOwner,
            UnitId candidate, UnitPredicate predicate) {
        if (UnitQuery.isHero(state.units().get(candidate))) {
            return false;
        }
        UnitDef def = UnitDefQuery.of(catalog, state.ruleset().broodWar(), candidate.type());
        return switch (predicate) {
            case UnitPredicate.OfType p -> def.type() == p.type();
            case UnitPredicate.AssistUnit ignored -> def.assist();
            case UnitPredicate.CostBelowUnitCount p -> def.type() == p.type()
                    && costWithUnitsSpent(state, catalog, candidate.type()) < liveCountOf(state, frame, abilityOwner, p.countedUnit());
        };
    }

    /**
     * A unit's printed gas and mineral cost, plus that of the units destroyed to build it ({@code
     * RuleId.BLG_BG_090}): the official FAQ counts an Archon as 4, 2 of them for its High Templars.
     */
    private static int costWithUnitsSpent(GameState state, Catalog catalog, UnitDefId unit) {
        Cost own = UnitDefQuery.of(catalog, state.ruleset().broodWar(), unit).cost();
        return own.mineral() + own.gas() + catalog.cards().values().stream()
                .flatMap(card -> card instanceof CardDef.TechnologyCard tech
                        && tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect
                        ? effect.unlock().stream() : Stream.empty())
                .filter(unlock -> unlock.unit().equals(unit))
                .findFirst()
                .map(unlock -> unlock.destroyCount() * costWithUnitsSpent(state, catalog, unlock.destroys()))
                .orElse(0);
    }

    private static long liveCountOf(GameState state, Frame.BattleFrame frame, PlayerId owner, UnitDefId countedUnit) {
        return BattleQuery.unitsInContestedArea(state, frame, owner).stream()
                .filter(unit -> unit.type().equals(countedUnit))
                .count();
    }
}
