package engine.catalog;

import java.io.Serializable;
import org.pcollections.PMap;
import org.pcollections.PVector;

/**
 * A non-battle-modifier Event card's printed effect, expressed as typed data — {@link
 * EventCardDef#effects} mirrors {@link CardDef}'s own {@code abilities} field exactly,
 * hand-transcribed against {@link EventCardDef#cardText}. Every variant is read directly at the
 * exact existing rule check site it overrides — never through the hook system, since these are
 * numeric overrides of an existing rule, not new dispatched behavior.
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
     * SkirmishArrangementDecider.decidePlaceCombatCardFromDeck}'s own call site via {@code
     * Command.UseAdaptiveStrategy}.
     */
    record OffersDrawTwoChooseOneFromDeck() implements EventCardEffect {
    }

    /**
     * (Industrial Strategy) At the start of each Regrouping Phase, the card holder may pay {@code
     * cost} to gain {@code conquestPoints} — a Regrouping-phase-open cascade step in {@code
     * RegroupingDecider}, resolved via {@code Command.UseIndustrialStrategy}.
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
     * (Subtle Planning, BW11) {@code RuleId.LEAD_BW_020}'s simultaneous choice gains an opt-out
     * for the card holder: during a Regrouping Phase's "Choose Leadership Cards" step ({@code
     * RuleId.REGR_BW_107}) he may discard this card to choose only after every other player has
     * revealed — resolved via {@code Command.UseSubtlePlanning}, which fills {@code
     * engine.state.PendingLeadershipChoice#deferred}.
     */
    record DefersOwnLeadershipChoiceUntilOthersReveal() implements EventCardEffect {
    }

    /**
     * (Scouting Party/Air Support/Reinforcements/Flagship) "Immediately gain the following units
     * in one friendly or empty area" — the printed OR-list of {@code options}. {@code
     * engine.command.EventCardResolution.GainUnitsChoice} (carried on {@code
     * Command.PlayEventCard#resolutions}) names which option and which area; every unit in the
     * chosen option lands there atomically, subject to {@code RuleId.UNIT_BG_010}'s ordinary
     * area-unit-limit like any other unit — a gift is not exempt from it.
     */
    record GainUnits(PVector<UnitGiftOption> options) implements EventCardEffect {
    }

    /**
     * (Invasion Preparation) the same "choose one OR-branch" shape as {@link GainUnits}, but one
     * branch is a transport gift instead of a unit gift: "gain 1 free transport in each of {@code
     * transportRouteCount} different navigation routes" (resolved via {@code
     * engine.command.EventCardResolution.GainTransportsChoice}) OR one of {@code unitOptions}' own
     * unit choices (resolved via {@code GainUnitsChoice}, exactly {@link GainUnits}'s own shape).
     */
    record GainUnitsOrTransports(PVector<UnitGiftOption> unitOptions, int transportRouteCount)
            implements EventCardEffect {
    }

    /**
     * (Refinery Bombardement/Sabotage/Materials Shortage) "Choose [up to] {@code maxAreas}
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
     * (Rich Vein) "Immediately gain {@code workers} free workers and place them in your Worker
     * Pool area" — unlike an ordinary Build order's own {@code BLD_BG_080} (new workers land
     * unavailable until Regrouping), this card's own printed text lands them directly in {@code
     * WorkerPool#available}, the same destination {@code SetupApplier#applyStartingForcesPlaced}
     * already gives a game's starting workers. "You may then remove a partially depleted token from
     * one resource of your choice" is the one optional undeplete of its kind — resolved via {@code
     * engine.command.EventCardResolution.UndepleteAreaChoice}'s {@code Optional} field.
     */
    record GrantsWorkersAndOptionallyUndepletesArea(int workers) implements EventCardEffect {
    }

    /**
     * (Emergency Rerouting) "Move up to {@code maxTransportsToRelocate} of your transports to any
     * other navigation routes" (resolved via {@code engine.command.EventCardResolution
     * .RelocateTransportsChoice}) OR "Gain {@code grantedTransportCount} free transport(s) on any
     * navigation route" — exactly {@link GainUnitsOrTransports}'s own transport-branch shape, reused
     * verbatim via {@code engine.command.EventCardResolution.GainTransportsChoice}.
     */
    record RelocatesOrGrantsTransports(int maxTransportsToRelocate, int grantedTransportCount)
            implements EventCardEffect {
    }

    /**
     * (Stellar Maelstrom) "Immediately choose one navigation route. Any transports in the
     * navigation route are destroyed" — every transport there, regardless of owner. Resolved via
     * {@code engine.command.EventCardResolution.ChooseRouteChoice}, reusing {@code
     * Event.TransportDestroyed} verbatim (the same event {@code Command.DestroyTransport}'s own
     * voluntary destruction already uses) once per transport found on the route.
     */
    record DestroysTransportsOnChosenRoute() implements EventCardEffect {
    }

    /**
     * (Navigation Error) "Choose either end of any z-axis navigation route. Switch its location
     * with either end of any other z-axis navigation route. ... Both ends of a z-axis navigation
     * route may never connect to the same planet" ({@code RuleId.GAL_BG_110}, reused verbatim from
     * Setup's own {@code Command.PlaceZAxisRoute} check). Resolved via {@code
     * engine.command.EventCardResolution.SwapZAxisRouteEndpointsChoice}; contained to a runtime
     * endpoint mutation since {@code engine.query.GalaxyPlacementQuery} derives 2D position/
     * orientation from {@code NormalRoute} edges only, never {@code ZAxisRoute} ones.
     */
    record SwapsZAxisRouteEndpoints() implements EventCardEffect {
    }

    /**
     * (Surprise Assault) "Immediately choose one area. You may move up to {@code maxUnits} of your
     * units from the chosen area to one empty or friendly area on any planet. Units in excess of
     * the unit limit are destroyed" — resolved via {@code engine.command
     * .EventCardResolution.RelocateUnitsChoice}, reusing {@code Event.UnitMoved}/{@code
     * UnitDestroyed} verbatim, exactly {@code BattleAbilityDecider.decideUseRetreatEventCard}'s own
     * capacity-vs-destroy shape but unrestricted to the source planet.
     */
    record RelocatesUpToNUnitsToAnyPlanet(int maxUnits) implements EventCardEffect {
    }

    /**
     * (Base Construction/Brilliant Engineering) "Immediately purchase/receive one building or
     * module" — funded either at the standing {@code SPO-BG-060} one-resource discount ({@code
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
     * (Technological Advance/Technological Breakthrough) "Immediately purchase/receive the
     * technology of your choice" — {@code free} distinguishes Technological Advance's own
     * one-resource discount ({@code false}) from Technological Breakthrough's own "for free"
     * ({@code true}). Both printed texts add "You may choose to add one of the [purchased/newly
     * gained] cards directly to your hand" — {@code SPO-BG-110}'s own "no player choice among
     * fungible copies" precedent applies verbatim, so {@code engine.command
     * .EventCardResolution.PurchaseTechnologyChoice} only ever carries a boolean, never which
     * specific card. "Then shuffle your discard pile into your Combat deck" is already what an
     * ordinary {@code TechnologyOutcome.JoinsCombatDeckAsStandard}/{@code AsReinforcement}
     * purchase's own reshuffle already does — no separate handling needed.
     */
    record GrantsTechnology(boolean free) implements EventCardEffect {
    }

    /**
     * (Preemptive Action) "Discard at the start of the Planning Phase: Place one of your orders on
     * any planet... You will still place 4 more orders during this planning phase" — a marker read
     * by {@code engine.reduce.decider.EventCardDecider#preemptiveActionRoster} the instant {@code
     * Event.PlanningPhaseBegan} fires, offering {@code Command.UsePreemptiveAction}/{@code
     * DeclinePreemptiveAction} before {@code RuleId.PLAN_BG_020}'s ordinary placement cycle may
     * proceed. Never dispatched through {@link engine.reduce.decider.EventCardDecider
     * #resolveEffect} — executing this card only ever places it in the player's play area, the
     * actual bonus order is a separate command entirely.
     */
    record GrantsBonusOrderAtPlanningPhaseOpen() implements EventCardEffect {
    }

    /**
     * (Unexpected Action) "Discard at the end of the Planning Phase: Place one of your orders on
     * any planet... This will be the fifth order you place this phase" — mirrors {@link
     * GrantsBonusOrderAtPlanningPhaseOpen} exactly, except the roster ({@code
     * EventCardDecider#unexpectedActionRoster}) is checked the instant {@code
     * Frame.PlanningFrame#pending} empties rather than at phase-open, via {@code
     * Command.UseUnexpectedAction}/{@code DeclineUnexpectedAction}.
     */
    record GrantsBonusOrderAtPlanningPhaseClose() implements EventCardEffect {
    }

    /**
     * (Double Time) "Immediately before executing one of your orders: You may discard this card to
     * remove all of your workers from your Resource cards and place them in your Worker Pool area"
     * — a marker read directly at {@code Command.UseDoubleTime}'s own legality check, legal any
     * time an order sits revealed for the card's holder ({@code RuleId.EXEC_BG_030}). Never
     * dispatched through {@code resolveEffect} — see {@link
     * GrantsBonusOrderAtPlanningPhaseOpen}'s own reasoning.
     */
    record AllowsWorkersRecalledBeforeOrderExecution() implements EventCardEffect {
    }

    /**
     * (Desperate Measures, BW11) "After revealing a special order during the Action Phase, you may
     * discard this card to execute it and place it back in your pile of unused order tokens
     * (instead of in your special order pool)" — a marker read directly at {@code
     * Command.UseDesperateMeasures}'s own legality check, legal any time one of the holder's gold
     * order tokens sits revealed for him ({@code RuleId.EXEC_BW_055}). The token skips {@code
     * RuleId.SPO_BW_035}'s pool gate entirely, the same reading the rules HQ gives {@code
     * SPO-BW-037}'s identical "not placed in the pool" wording. Never dispatched through {@code
     * resolveEffect} — see {@link GrantsBonusOrderAtPlanningPhaseOpen}'s own reasoning.
     */
    record ExecutesRevealedSpecialOrderOutsidePool() implements EventCardEffect {
    }

    /**
     * (Saboteur) "Choose one Event card in an opponent's play area and discard it from play" —
     * resolved via {@code engine.command.EventCardResolution.ChooseOpponentsEventCardChoice},
     * shared verbatim with {@link StealsAndExecutesOpponentsEventCard} (Informant's own identically-
     * shaped target choice).
     */
    record DiscardsOpponentsEventCard() implements EventCardEffect {
    }

    /**
     * (Informant) "Immediately take one Event card that is in an opponent's play area and execute
     * it (place it in your play area instead)" — resolved via {@code
     * engine.command.EventCardResolution.ChooseOpponentsEventCardChoice} (shared with {@link
     * DiscardsOpponentsEventCard}), re-homing the target to the acting player before recursing into
     * {@code EventCardDecider#resolveCard} — the target's own {@code EventCardExecuted} fold
     * overwrites its location, so no separate "stolen" event is needed to record the ownership
     * change.
     */
    record StealsAndExecutesOpponentsEventCard() implements EventCardEffect {
    }

    /**
     * (Accelerated Progress) "Draw the top card of the Event deck and immediately execute it" —
     * draws {@code state.eventDeck()}'s top card via the ordinary {@code Event.EventCardDrawn}
     * shape, then immediately resolves it as though it were the player's own held card via {@code
     * EventCardDecider#resolveCard}'s recursion, needing no resolution of its own beyond whatever
     * the drawn card's own effect needs (looked up by its own id in {@code
     * Command.PlayEventCard#resolutions}).
     */
    record DrawsAndExecutesTopEventCard() implements EventCardEffect {
    }

    /**
     * (Stalling Tactic) "Gain 1 conquest point and shuffle this card back into the Event card deck"
     * — {@code conquestPoints} is always 1 (never a variable printed number, mirroring {@link
     * GrantsBuildingOrModule}'s own single-field reasoning). Resolved via {@code
     * Event.EventCardShuffledBackIntoDeck}: the card leaves {@code GameState.eventCards} entirely
     * and reenters {@code GameState.eventDeck} at a freshly {@code Rng}-shuffled position, the same
     * shape a Combat-deck reshuffle already has.
     */
    record GrantsConquestPointAndReshufflesIntoDeck(int conquestPoints) implements EventCardEffect {
    }

    /**
     * (The End Draws Near) "You may either gain 1 conquest point OR execute another Event card" —
     * {@code REGR-BG-160}/{@code 170}'s own mandatory-play/common-play-area machinery handles the
     * card itself; this is the printed choice of what executing it does. Resolved via {@code
     * engine.command.EventCardResolution.GainConquestPointChoice} (the first branch) or {@code
     * ExecuteAnotherEventCardChoice} (the second, naming one of the player's own other currently-
     * {@code Revealed} cards — never one already resolved elsewhere in the same command, since
     * resolving a card always moves it off {@code Revealed} first — recursing into {@code
     * EventCardDecider#resolveCard}).
     */
    record OffersConquestPointOrExecutesAnotherEventCard(int conquestPoints) implements EventCardEffect {
    }

    /**
     * (Encrypted Data Chip/Xel'Naga Artifact, BW11) "Receive {@code tokens} resource tokens" — plus,
     * when {@code tokensOfChosenType} is positive, that many more of one type the holder chooses
     * (Encrypted Data Chip's "1 mineral or 1 gas"). "You may then immediately purchase one of the
     * following technologies for free": the printed list names one technology per race, so {@code
     * technologyByRace} keys each printed name by the race owning it and only the holder's own
     * race's entry is a legal choice — {@code RuleId.REGR_BG_140}'s own per-race OR-list reading.
     * Resolved via {@code engine.command.EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice},
     * reusing {@code Event.ResourceTokensGranted} and {@code Event.TechnologyGrantedByEventCard}
     * verbatim.
     */
    record GrantsResourceTokensThenOffersFreeRaceTechnology(
            PMap<ResourceType, Integer> tokens, int tokensOfChosenType, PMap<Race, String> technologyByRace)
            implements EventCardEffect {
    }

    /**
     * (BW11, Heroic Strategy) a Strategy card's standing battle grant: while this card is the
     * holder's active Strategy card ({@code engine.query.EventCardTurnQuery#activeStrategyEffects}),
     * {@code abilities} pool into every skirmish he fights alongside his play-area technologies'
     * and modules' own ({@code SkirmishResolutionDecider#playAreaAbilitiesFor}). Kept off {@link
     * EventCardDef#abilities} on purpose: that field means "discard at the start of a battle to use"
     * ({@code Command.UseEventCardStartOfBattleAbility}), while this grant is passive and is never
     * spent. Resolves with no immediate event when executed, like every other Strategy modifier.
     */
    record GrantsBattleAbilities(PVector<Ability> abilities) implements EventCardEffect {
    }

    /**
     * (Fortified Position, BW11) "Immediately execute a Defend order, then place it back in your
     * pile of unused order tokens" — {@code RuleId.DEF_BW_020}…{@code 040} run from Regrouping Step
     * 8 instead of the Planning Phase. Resolved via {@code engine.command.EventCardResolution
     * .DefendOrderChoice} naming the friendly area, which emits {@code Event.DefendOrderBegan} and
     * opens {@code engine.state.Frame.DefendFrame} above the {@code Frame.RegroupingFrame}; the
     * holder then moves units in with the ordinary {@code Command.MoveUnitForDefend}/{@code
     * TransportUnitForDefend} and closes it with {@code Command.PassDefendMoveUnits}. The order
     * token goes back to the unused pile by construction: a Defend order is never an {@code Order}
     * entity.
     */
    record ExecutesDefendOrder() implements EventCardEffect {
    }

    /**
     * (Inspiring Leadership, BW11) "Immediately select and execute one of your unused Stage II
     * Leadership cards" — the holder names one of his own faction's Stage II Leadership cards he has
     * not chosen ({@code LEAD-BW-010}: two per faction, one chosen at {@code REGR-BW-107}) on {@code
     * engine.command.EventCardResolution.ExecuteLeadershipCardChoice}, and it resolves right then
     * through the same {@code LeadershipCardEffect} resolution a Choose Leadership Cards reveal uses
     * ({@code engine.reduce.decider.LeadershipDecider#resolveUnusedStageIICard}). The executed card
     * joins {@code Player.chosenLeadershipCards} (and the play area, when it stays in play — {@code
     * LEAD-BW-050}), so every ongoing effect it prints reads it from there exactly as it would a
     * chosen card's.
     */
    record ExecutesUnusedStageIILeadershipCard() implements EventCardEffect {
    }
}
