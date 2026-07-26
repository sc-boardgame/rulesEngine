package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * A non-battle-modifier Event card's printed effect, expressed as typed data
 * (docs/plans/m11-event-card-effects-plan.md's Decision 1/6) — {@link EventCardDef#effects}
 * mirrors {@link CardDef}'s own {@code abilities} field exactly, hand-transcribed against {@link
 * EventCardDef#cardText}. M11.2 introduces only the variants the eight Strategy designs need;
 * every one of them is read directly at the exact existing rule check site it overrides (Decision
 * 1: "never through the hook system — they are numeric overrides of an existing rule, not new
 * dispatched behavior"), not through {@code engine.effect.HookRegistry}.
 */
public sealed interface EventCardEffect extends Serializable {

    /**
     * (Aggressive Strategy) {@code RuleId.REGR_BG_180}'s own hand-limit check gains {@code amount}
     * for as long as this card sits in the player's play area — read directly at {@code
     * Catalog.combatCardHandLimit}'s call site via {@code engine.query.EventCardTurnQuery
     * #combatCardHandLimit}.
     */
    record IncreasesCombatCardHandLimit(int amount) implements EventCardEffect {
    }

    /**
     * (Aggressive Strategy) {@code RuleId.BTL_BG_040}'s Step 3 draw gains {@code amount} extra
     * cards for the card holder whenever he is the battle's own attacker — read directly at
     * {@code BattleDecider.drawCombatCardsForBattle}'s attacker draw-count call site.
     */
    record GrantsBonusCombatCardDrawWhenStartingBattle(int amount) implements EventCardEffect {
    }

    /**
     * (Defensive Strategy) {@code RuleId.BTL_BG_040}'s Step 3 draw gains {@code amount} extra
     * cards for the card holder whenever he is the battle's own defender — read directly at
     * {@code BattleDecider.drawCombatCardsForBattle}'s defender draw-count call site.
     */
    record GrantsBonusCombatCardDrawWhenBattledAgainst(int amount) implements EventCardEffect {
    }

    /**
     * (Versatile Strategy) {@code RuleId.REGR_BG_140}'s "may execute one" cap gains {@code amount}
     * — read directly by {@code engine.query.EventCardTurnQuery#eventCardExecutionLimit} at
     * {@code Command.PlayEventCard}'s own precondition.
     */
    record IncreasesEventCardsExecutedPerRegroupingPhase(int amount) implements EventCardEffect {
    }

    /**
     * (Adaptive Strategy) {@code RuleId.BTL_BG_080}'s deck-play draw gains an optional "draw 2,
     * look, choose 1 to play and 1 to discard" sub-choice — read directly by {@code
     * BattleDecider.decidePlaceCombatCardFromDeck}'s own call site via {@code
     * Command.UseAdaptiveStrategy}.
     */
    record OffersDrawTwoChooseOneFromDeck() implements EventCardEffect {
    }

    /**
     * (Industrial Strategy) At the start of each Regrouping Phase, the card holder may pay {@code
     * cost} to gain {@code conquestPoints} — {@code RegroupingDecider}'s new Regrouping-phase-open
     * cascade step (Finding 3), resolved via {@code Command.UseIndustrialStrategy}.
     */
    record OffersConquestPointForResourceCostAtRegroupingOpen(Cost cost, int conquestPoints) implements EventCardEffect {
    }

    /**
     * (Progressive Strategy) At the start of each Regrouping Phase, the card holder may draw the
     * top card of the Event deck — resolved via {@code Command.UseProgressiveStrategy}, reusing
     * {@code Event.EventCardDrawn} verbatim (the same context-free shape every other Event-card
     * draw already uses).
     */
    record OffersEventCardDrawAtRegroupingOpen() implements EventCardEffect {
    }

    /**
     * (Specialized Strategy) At the start of each Regrouping Phase, the card holder may choose up
     * to {@code maxCards} Combat cards from his discard pile or deck and add them to his hand —
     * resolved via {@code Command.UseSpecializedStrategy}.
     */
    record OffersCombatCardRecoveryAtRegroupingOpen(int maxCards) implements EventCardEffect {
    }

    /**
     * (Unconventional Strategy) {@code RuleId.SPO_BG_020}'s own R&D-module-count gate is ignored
     * for as long as this card sits in the player's play area — read directly at {@code
     * PlanningDecider.decidePlaceOrder}'s own special-order gate.
     */
    record IgnoresResearchModuleCapForSpecialOrders() implements EventCardEffect {
    }

    /**
     * (Scouting Party/Air Support/Reinforcements/Flagship, M11.3) "Immediately gain the following
     * units in one friendly or empty area" — the printed OR-list of {@code options}. {@code
     * engine.command.EventCardResolution.GainUnitsChoice} (carried on {@code
     * Command.PlayEventCard#resolutions}) names which option and which area; every unit in the
     * chosen option lands there atomically, subject to {@code RuleId.UNIT_BG_010}'s ordinary
     * area-unit-limit like any other unit — a gift is not exempt from it.
     */
    record GainUnits(PVector<UnitGiftOption> options) implements EventCardEffect {
    }

    /**
     * (Invasion Preparation, M11.3) the same "choose one OR-branch" shape as {@link GainUnits}, but
     * one branch is a transport gift instead of a unit gift: "gain 1 free transport in each of
     * {@code transportRouteCount} different navigation routes" (resolved via {@code
     * engine.command.EventCardResolution.GainTransportsChoice}) OR one of {@code unitOptions}' own
     * unit choices (resolved via {@code GainUnitsChoice}, exactly {@link GainUnits}'s own shape).
     */
    record GainUnitsOrTransports(PVector<UnitGiftOption> unitOptions, int transportRouteCount)
            implements EventCardEffect {
    }
}
