package engine.catalog;

import java.io.Serializable;

/**
 * {@link Ability.ForcesOpponentToDestroyMatchingUnit}'s own "matching X" clause (F13,
 * docs/brood-war-plan.md §6; BW8.6 shipped the mechanism against a placeholder, BW9.10 (D2,
 * docs/plans/bw9-combat-technology-cards-plan.md) pins down the real hierarchy). Pure, exportable,
 * {@code switch}-able catalog data — no {@code matches} method, unlike {@link UnitIconSet}'s own
 * pure type-membership check — because {@link CostBelowUnitCount} needs a live count of the
 * ability owner's own units in the battle, which a bare {@code UnitDefId} can never answer on its
 * own. {@code engine.query.UnitPredicateQuery} is the one evaluator every forced-destroy candidate
 * set reads, resolving a variant against full {@code GameState}/{@code Catalog}/{@code
 * Frame.BattleFrame} context. A sealed hierarchy, like {@link Ability} itself, so a new variant
 * fails the build until every consumer handles it.
 *
 * <p>The three variants are exactly what BW9.11's three real cards need (D2's own table): {@link
 * OfType} (Charon Boosters: "his participating flying units"), {@link AssistUnit} (Feedback: "his
 * assist units in the skirmish"), {@link CostBelowUnitCount} (Leg Enhancements: "his ground units
 * ... with cost ... less than the number of your Zealots in the battle"). BW10's Zeratul ("his
 * ground units") is expressible with {@link OfType} alone once authored — no fourth variant needed.
 */
public sealed interface UnitPredicate extends Serializable
        permits UnitPredicate.OfType, UnitPredicate.AssistUnit, UnitPredicate.CostBelowUnitCount {

    /** Every unit of a printed {@link UnitType} class (Charon Boosters, BW10's Zeratul). */
    record OfType(UnitType type) implements UnitPredicate {
    }

    /** Every unit whose printed {@code UnitDef.assist} is {@code true} ({@code RuleId.KEY_BG_080}, Feedback). */
    record AssistUnit() implements UnitPredicate {
    }

    /**
     * A unit of {@code type} whose printed cost (mineral + gas) is strictly less than the ability
     * owner's own live count of {@code countedUnit} in the battle (Leg Enhancements: "his ground
     * units participating in the battle with cost (gas + mineral) less than the number of your
     * Zealots in the battle").
     */
    record CostBelowUnitCount(UnitType type, UnitDefId countedUnit) implements UnitPredicate {
    }
}
