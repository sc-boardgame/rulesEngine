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

    /**
     * (Refinery Bombardement/Sabotage/Materials Shortage, M11.4) "Choose [up to] {@code maxAreas}
     * resource-providing area(s). In each, if partially depleted, deplete it; if undepleted,
     * partially deplete it." {@code optional} is {@code false} only for Refinery Bombardement's own
     * "Choose one" (exactly one, mandatory); Refinery Sabotage/Materials Shortage's own "Choose up
     * to two/three" set it {@code true} (0..{@code maxAreas} allowed). Resolved via {@code
     * engine.command.EventCardResolution.DepleteAreasChoice} against {@code RuleId.CORE_BG_120}…
     * {@code 140}'s existing depletion step-up.
     */
    record DepleteAreas(int maxAreas, boolean optional) implements EventCardEffect {
    }

    /**
     * (Rich Vein, M11.4) "Immediately gain {@code workers} free workers and place them in your
     * Worker Pool area" — unlike an ordinary Build order's own {@code BLD_BG_080} (new workers land
     * unavailable until Regrouping), this card's own printed text lands them directly in {@code
     * WorkerPool#available}, the same destination {@code SetupApplier#applyStartingForcesPlaced}
     * already gives a game's starting workers. "You may then remove a partially depleted token from
     * one resource of your choice" is the one optional undeplete in the whole milestone — resolved
     * via {@code engine.command.EventCardResolution.UndepleteAreaChoice}'s {@code Optional} field.
     */
    record GrantsWorkersAndOptionallyUndepletesArea(int workers) implements EventCardEffect {
    }

    /**
     * (Emergency Rerouting, M11.4) "Move up to {@code maxTransportsToRelocate} of your transports
     * to any other navigation routes" (resolved via {@code engine.command.EventCardResolution
     * .RelocateTransportsChoice}) OR "Gain {@code grantedTransportCount} free transport(s) on any
     * navigation route" — exactly {@link GainUnitsOrTransports}'s own transport-branch shape, reused
     * verbatim via {@code engine.command.EventCardResolution.GainTransportsChoice}.
     */
    record RelocatesOrGrantsTransports(int maxTransportsToRelocate, int grantedTransportCount)
            implements EventCardEffect {
    }

    /**
     * (Stellar Maelstrom, M11.4) "Immediately choose one navigation route. Any transports in the
     * navigation route are destroyed" — every transport there, regardless of owner. Resolved via
     * {@code engine.command.EventCardResolution.ChooseRouteChoice}, reusing {@code
     * Event.TransportDestroyed} verbatim (the same event {@code Command.DestroyTransport}'s own
     * voluntary destruction already uses) once per transport found on the route.
     */
    record DestroysTransportsOnChosenRoute() implements EventCardEffect {
    }

    /**
     * (Navigation Error, M11.4) "Choose either end of any z-axis navigation route. Switch its
     * location with either end of any other z-axis navigation route. ... Both ends of a z-axis
     * navigation route may never connect to the same planet" ({@code RuleId.GAL_BG_110}, reused
     * verbatim from Setup's own {@code Command.PlaceZAxisRoute} check). Resolved via {@code
     * engine.command.EventCardResolution.SwapZAxisRouteEndpointsChoice}; contained to a runtime
     * endpoint mutation since {@code engine.query.GalaxyPlacementQuery} derives 2D position/
     * orientation from {@code NormalRoute} edges only, never {@code ZAxisRoute} ones (Finding 5).
     */
    record SwapsZAxisRouteEndpoints() implements EventCardEffect {
    }

    /**
     * (Surprise Assault, M11.4) "Immediately choose one area. You may move up to {@code maxUnits}
     * of your units from the chosen area to one empty or friendly area on any planet. Units in
     * excess of the unit limit are destroyed" — resolved via {@code engine.command
     * .EventCardResolution.RelocateUnitsChoice}, reusing {@code Event.UnitMoved}/{@code
     * UnitDestroyed} verbatim, exactly {@code BattleDecider.decideUseRetreatEventCard}'s own
     * capacity-vs-destroy shape but unrestricted to the source planet.
     */
    record RelocatesUpToNUnitsToAnyPlanet(int maxUnits) implements EventCardEffect {
    }

    /**
     * (Base Construction/Brilliant Engineering, M11.5) "Immediately purchase/receive one building
     * or module" — funded either at the standing {@code SPO-BG-060} one-resource discount ({@code
     * free} {@code false}, Base Construction) or entirely free ({@code free} {@code true},
     * Brilliant Engineering). Resolved via {@code engine.command.EventCardResolution
     * .PurchaseBuildingOrModuleChoice}, reusing {@code Command.PurchaseBuildingOrModule.Upgrade}'s
     * own Building/Module shape and every ordinary purchase legality check ({@code
     * RuleId.BLG_BG_010}/{@code BLG_BG_040}/{@code MOD_BG_010}) — a card-funded purchase is not
     * exempt from any of them.
     */
    record GrantsBuildingOrModule(boolean free) implements EventCardEffect {
    }

    /**
     * (Technological Advance/Technological Breakthrough, M11.5) "Immediately purchase/receive the
     * technology of your choice" — {@code free} distinguishes Technological Advance's own
     * one-resource discount ({@code false}) from Technological Breakthrough's own "for free"
     * ({@code true}). Both printed texts add "You may choose to add one of the [purchased/newly
     * gained] cards directly to your hand" — {@code SPO-BG-110}'s own "no player choice among
     * fungible copies" precedent applies verbatim (Decision 9), so {@code engine.command
     * .EventCardResolution.PurchaseTechnologyChoice} only ever carries a boolean, never which
     * specific card. "Then shuffle your discard pile into your Combat deck" is already what an
     * ordinary {@code TechnologyOutcome.JoinsCombatDeckAsStandard}/{@code AsReinforcement}
     * purchase's own reshuffle already does — no separate handling needed.
     */
    record GrantsTechnology(boolean free) implements EventCardEffect {
    }
}
