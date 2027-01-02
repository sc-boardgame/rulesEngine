package engine.command;

import engine.catalog.Cost;
import engine.catalog.Faction;
import engine.catalog.InstallationDefId;
import engine.catalog.ModuleDefId;
import engine.catalog.Race;
import engine.catalog.ResourceType;
import engine.catalog.UnitDefId;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BattleStep;
import engine.state.BuildStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.CombatCardSlot;
import engine.state.EventCardId;
import engine.state.GuardTokenId;
import engine.state.HeroRetaliationTarget;
import engine.state.LeadershipCardId;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.ResearchStep;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.state.SetupStep;
import engine.catalog.Side;
import engine.state.TransportId;
import engine.state.ScenarioItem;
import engine.state.UnitId;

/**
 * Typed reasons a {@link Command} may be refused (docs/architecture.md §3) — never a bare boolean, so
 * a client (and its logs) can always point at *why*, citing the {@link RuleId} that governs it.
 */
public sealed interface Rejection {

    /**
     * {@code actual} tried to place an order while the Planning Phase's turn schedule
     * ({@code RuleId.PLAN_BG_020}) is still awaiting {@code expected}, or tried to execute an
     * order out of turn while the Execution Phase's cursor ({@code RuleId.EXEC_BG_010}) is still
     * awaiting {@code expected}.
     */
    record NotYourTurn(PlayerId expected, PlayerId actual, RuleId rule) implements Rejection {
    }

    /** {@code player} has no friendly presence on {@code planet} or an adjacent one ({@code RuleId.PLAN_BG_040}). */
    record NoFriendlyPresence(PlanetId planet, RuleId rule) implements Rejection {
    }

    /** {@code player} has no unused {@code type} tokens left to place this round ({@code RuleId.PLAN_BG_015}). */
    record OrderTypeExhausted(OrderType type, RuleId rule) implements Rejection {
    }

    /**
     * A command was submitted for a phase other than the one {@code Flow.stack()}'s root frame
     * says is active — e.g. {@code PlaceOrder} once the Execution Phase has started ({@code
     * RuleId.RND_BG_030}), or {@code RevealOrder}/{@code ExecuteOrder}/{@code
     * TakeEventCardOption}/{@code DestroyUnit}/{@code DestroyBase}/{@code DestroyTransport}
     * before it has ({@code RuleId.RND_BG_040}).
     */
    record WrongPhase(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.RevealOrder} named a {@code planet} with no revealable order for the acting
     * player — either its order stack is empty, or its top-of-stack token belongs to someone else
     * ({@code RuleId.EXEC_BG_020}).
     */
    record OrderNotRevealable(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ExecuteOrder}/{@code Command.TakeEventCardOption} named {@code order}, but
     * it is not the order currently revealed for the acting player — either nothing has been
     * revealed yet this turn, or a different order was named ({@code RuleId.EXEC_BG_030}: a
     * player may only resolve an order once it has actually been revealed).
     */
    record OrderNotRevealed(OrderId order, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.RevealOrder} was submitted while {@code revealed} is already pending
     * resolution for the acting player ({@code RuleId.EXEC_BG_030}: only one order may be
     * revealed-and-awaiting-resolution at a time).
     */
    record OrderAlreadyRevealed(OrderId revealed, RuleId rule) implements Rejection {
    }

    /**
     * (Decision D12) {@code Command.ExecuteOrder}/{@code TakeEventCardOption} was submitted while
     * {@code Frame.ExecutionFrame.pendingOrderRevealReactions} is still non-empty — one or more
     * players with a live reaction to the just-revealed order (Maelstrom, Conclave Fleet) haven't
     * yet used or declined it.
     */
    record OrderRevealReactionPending(RuleId rule) implements Rejection {
    }

    /**
     * (Decision D12) {@code Command.DeclineOrderRevealReaction}'s {@code player} doesn't currently
     * sit on the open {@code pendingOrderRevealReactions} roster — either no reveal reaction is
     * pending at all, or he already used or declined his own.
     */
    record NoOrderRevealReactionPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PassBuildStep} named {@code order}, but no {@code Frame.BuildFrame} for
     * exactly that order is currently open for the acting player ({@code RuleId.BLD_BG_020}) —
     * either nothing is being built at all right now, or a different order's frame is.
     */
    record NoBuildInProgress(OrderId order, RuleId rule) implements Rejection {
    }

    /**
     * A construction command named an {@code order} whose {@code Frame.BuildFrame} is open, but
     * at a sub-step ({@code actual}) other than the one this command belongs to ({@code
     * RuleId.BLD_BG_030}: fixed order, e.g. {@code Command.BuildUnit} while the frame is at
     * {@link BuildStep#UPGRADES}).
     */
    record WrongBuildStep(BuildStep actual, RuleId rule) implements Rejection {
    }

    /**
     * A construction command's proposed worker-to-Resource-card {@code payment} classifies
     * {@code card} as illegal ({@code engine.query.ResourcePaymentQuery.PaymentOutcome#ILLEGAL},
     * {@code RuleId.RES_BG_050}…{@code 100}) — refused outright, before anything is built, with no
     * events: {@code decide} classifies and refuses, {@code apply} never sees an illegal outcome.
     */
    record IllegalResourcePayment(ResourceCardId card, RuleId rule) implements Rejection {
    }

    /** A construction command's proposed payment would spend more workers than {@code available} ({@code RuleId.RES_BG_020}). */
    record InsufficientWorkers(RuleId rule) implements Rejection {
    }

    /**
     * A construction command's proposed payment, split by each card's mineral/gas type plus any
     * discarded resource tokens, doesn't exactly match the printed {@code cost} of what's being
     * built/purchased ({@code RuleId.RES_BG_020}: "each worker placed pays one resource, matching
     * the card"; {@code RuleId.RES_BW_105}: a token shaves one resource of its own type first).
     */
    record IncorrectResourcePayment(Cost cost, RuleId rule) implements Rejection {
    }

    /**
     * {@code RuleId.RES_BW_105}: a {@code Command.Payment.tokens} claims more resource tokens of
     * {@code type} than {@code player} currently holds ({@code Player.resourceTokens}).
     */
    record InsufficientResourceTokens(ResourceType type, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildUnit} would push this Build order's running tally past {@code limit}
     * ({@code RuleId.UNIT_BG_030}: the unit build limit).
     */
    record UnitBuildLimitExceeded(int limit, RuleId rule) implements Rejection {
    }

    /**
     * A worker-minting command/effect would push {@code player}'s total worker count (available +
     * unavailable + working) past the printed physical component count for his race ({@code
     * RuleId.UNIT_BG_050}).
     */
    record WorkerComponentLimitExceeded(int limit, RuleId rule) implements Rejection {
    }

    /**
     * A base-minting command would push {@code player}'s total base count past the printed
     * physical component count for his race ({@code RuleId.UNIT_BG_050}).
     */
    record BaseComponentLimitExceeded(int limit, RuleId rule) implements Rejection {
    }

    /**
     * A transport-minting command/effect would push {@code player}'s total transport count past
     * the printed physical component count for his race ({@code RuleId.UNIT_BG_050}).
     */
    record TransportComponentLimitExceeded(int limit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildUnit} named a unit type no building {@code player} has constructed
     * unlocks ({@code RuleId.UNIT_BG_040}: a player may only build unit types allowed by the
     * buildings he has constructed).
     */
    record UnitTypeNotUnlocked(UnitDefId unit, RuleId rule) implements Rejection {
    }

    /**
     * A unit ({@code RuleId.BLD_BG_110}) or base ({@code RuleId.BLD_BG_140}) was aimed at an area
     * containing another player's unit or base ({@code RuleId.CORE_BG_030}: an enemy area).
     */
    record AreaOccupiedByEnemy(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildBase} would give the player's team a base in every area of {@code planet}
     * ({@code RuleId.VAR_BG_095}, Team Play without Brood War).
     */
    record TeamWouldHoldEveryArea(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildBase} named an area with no friendly unit present ({@code
     * RuleId.BLD_BG_120}: a base must be founded where the player already has a unit).
     */
    record NoFriendlyUnitInArea(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildBase} named a planet where {@code player} already has a base ({@code
     * RuleId.BLD_BG_130}: only one base per planet, unless the prior one was destroyed).
     */
    record BaseAlreadyOnPlanet(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildBase} named an order that has already built a base this Build order
     * ({@code RuleId.BLD_BG_120}: at most one base per order).
     */
    record BaseAlreadyBuiltThisOrder(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildTransport} named a {@code route} that does not connect to the order's
     * active planet ({@code RuleId.BLD_BG_090}).
     */
    record RouteNotConnected(RouteId route, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildTransport} named a {@code route} where {@code player} already has one
     * of his own transports ({@code RuleId.BLD_BG_100}).
     */
    record TransportAlreadyOnRoute(RouteId route, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PurchaseBuildingOrModule} named a building, but this Build order has already
     * purchased one ({@code RuleId.BLD_BG_150}: at most one building per order).
     */
    record BuildingAlreadyPurchasedThisOrder(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PurchaseBuildingOrModule} named a module, but this Build order has already
     * purchased one ({@code RuleId.BLD_BG_150}: at most one module per order).
     */
    record ModuleAlreadyPurchasedThisOrder(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PurchaseBuildingOrModule} named a building whose {@code level} isn't exactly
     * one above {@code player}'s current level on that building's own {@code track} ({@code
     * RuleId.BLG_BG_030}: the first building of a type must be its first-level version — the
     * {@code currentLevel == 0} case of this same check; {@code RuleId.BLG_BG_040}: levels may not
     * be skipped).
     */
    record BuildingLevelSkipped(BuildingType track, int currentLevel, int attemptedLevel, RuleId rule)
            implements Rejection {
    }

    /**
     * {@code Command.BuildUnit} named a tech-required unit ({@code RuleId.BLG_BG_070}) but {@code
     * destroys} doesn't name exactly {@code requiredCount} of {@code player}'s own existing {@code
     * requiredType} units in the target area ({@code RuleId.BLG_BG_090}: the printed
     * destroy-cost — the new unit occupies a destroyed unit's own area).
     */
    record InvalidTechRequiredUnitDestroyCost(UnitDefId requiredType, int requiredCount, RuleId rule)
            implements Rejection {
    }

    /**
     * {@code Command.DestroyUnit} named a {@code unit} that either doesn't exist or isn't
     * controlled by the acting player ({@code RuleId.UNIT_BG_070}: only your own units may be
     * voluntarily destroyed).
     */
    record UnitNotOwnedByPlayer(UnitId unit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.DestroyBase} named a {@code base} that either doesn't exist or isn't owned by
     * the acting player ({@code RuleId.UNIT_BG_070}).
     */
    record BaseNotOwnedByPlayer(BaseId base, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.DestroyTransport} named a {@code transport} that either doesn't exist or
     * isn't owned by the acting player ({@code RuleId.UNIT_BG_070}).
     */
    record TransportNotOwnedByPlayer(TransportId transport, RuleId rule) implements Rejection {
    }

    /**
     * Every command is refused once {@code Frame.GameOverFrame} sits on top of the flow stack
     * ({@code RuleId.WIN_BG_010}: the game has already ended) — checked once, at the very top of
     * {@code Decider.decide}'s public dispatcher, before any command-specific branch runs. {@code
     * rule} names whichever {@code WIN-BG-*} rule actually ended the game ({@code
     * Frame.GameOverFrame.kind}: {@code RuleId.WIN_BG_020} for {@code VictoryKind.NORMAL}, {@code
     * RuleId.WIN_BG_070} for {@code END_GAME}, {@code RuleId.WIN_BG_080} for {@code ELIMINATION}).
     */
    record GameOver(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlayEventCard}/{@code Command.DeclineEventCards} submitted while nobody
     * currently owes a Regrouping Step 8 turn ({@code RuleId.REGR_BG_140}) — either the Regrouping
     * Phase hasn't reached Step 8 yet, or every player's turn there has already concluded.
     */
    record NoEventCardTurnPending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlayEventCard} named a {@code card} that is not currently
     * {@code EventCardLocation.Revealed} for the acting player ({@code RuleId.REGR_BG_140}: a
     * player may only execute one of his own currently-held cards).
     */
    record EventCardNotHeld(EventCardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlayEventCard}'s own {@code cards} named more cards than {@code
     * engine.query.EventCardTurnQuery#eventCardExecutionLimit} currently allows (Versatile
     * Strategy), was empty, or (holding one or more mandatory "The End Draws Near" cards) named a
     * set other than exactly the mandatory one.
     */
    record IllegalEventCardSelection(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.DeclineEventCards} was submitted while the acting player still holds one or
     * more "The End Draws Near" cards, or {@code Command.PlayEventCard} named a card other than
     * one of those while he holds any ({@code RuleId.REGR_BG_160}: those must be played, not
     * declined or skipped in favor of another card).
     */
    record EndDrawsNearCardMustBePlayedFirst(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlayEventCard} (or, over a drawn "The End Draws Near", {@code
     * Command.DeclineEventCards}) submitted while the acting player owes a {@code engine.query.EventCardTurnQuery#pendingRecursiveResolution} (Accelerated
     * Progress: a card he already drew but hasn't finished executing) — {@code
     * Command.ResolveDrawnEventCard} naming that exact card comes first, the same "must be resolved first" precedence {@link EndDrawsNearCardMustBePlayedFirst}
     * already gives a mandatory "The End Draws Near" card.
     */
    record RecursiveEventCardResolutionMustBeResolvedFirst(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ResolveDrawnEventCard} submitted while the acting player owes no {@code
     * engine.query.EventCardTurnQuery#pendingRecursiveResolution} at all, or naming a {@code card}
     * other than the one he actually does.
     */
    record NoRecursiveEventCardResolutionPending(EventCardId card, RuleId rule) implements Rejection {
    }

    /**
     * (Accelerated Progress) {@code state.eventDeck()} was empty at the moment its own "draw the
     * top card" effect tried to draw — no base-game mechanic reshuffles the Event deck once
     * exhausted, so this is presently unreachable in practice, cited defensively rather than
     * letting the draw throw.
     */
    record EventDeckExhausted(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.DiscardCombatCards} submitted by a {@code player} not currently on the open
     * {@code Frame.RegroupingFrame.owesDiscard} roster ({@code RuleId.REGR_BG_180}) — either his
     * hand was never over his limit this round, or an earlier command already brought it back
     * within it.
     */
    record NoDiscardOwed(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.DiscardCombatCards} named a {@code card} not currently in the acting player's
     * hand ({@code RuleId.REGR_BG_180}: only cards actually held may be discarded). Reused by
     * {@code Command.PlaceStandardCard}/{@code PlaceReinforcementCard} ({@code
     * RuleId.BTL_BG_070}) for the same "must actually hold it" check against a hand-placed Combat
     * card.
     */
    record CardNotInHand(CardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseIndustrialStrategy}/{@code UseProgressiveStrategy}/{@code
     * UseSpecializedStrategy}/{@code DeclineStrategyChoice} submitted by a {@code player} not
     * currently on the open {@code Frame.RegroupingFrame.pendingStrategyChoices} roster — either he
     * holds no eligible Strategy card this Regrouping Phase, or an earlier command already
     * resolved his own choice.
     */
    record NoStrategyChoiceOwed(RuleId rule) implements Rejection {
    }

    /**
     * The command's own {@code card} is not {@code player}'s currently active Strategy
     * card, or that card's own {@link engine.catalog.EventCardEffect} doesn't match the command
     * (e.g. {@code Command.UseIndustrialStrategy} submitted while holding Progressive Strategy).
     */
    record WrongStrategyChoiceCommand(EventCardId card, RuleId rule) implements Rejection {
    }

    /**
     * (Specialized Strategy) {@code Command.UseSpecializedStrategy} named more cards than
     * {@code EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen}'s own printed maximum, or
     * named a card not currently in {@code player}'s discard pile or draw pile.
     */
    record IllegalCombatCardRecoverySelection(RuleId rule) implements Rejection {
    }

    /**
     * (Adaptive Strategy) {@code Command.UseAdaptiveStrategy} was submitted while {@code
     * player} doesn't hold an active Adaptive Strategy card, or {@code Command.
     * ChooseAdaptiveStrategyCard} was submitted with no {@code Frame.BattleFrame.pendingAdaptiveDraw}
     * open, or naming a card that isn't one of its two candidates.
     */
    record NoAdaptiveStrategyChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlayEventCard} executed a card whose {@code
     * engine.catalog.EventCardEffect} is {@code GainUnits}/{@code GainUnitsOrTransports} but named
     * no matching entry in {@code resolutions}, or the entry given doesn't fit — an out-of-range
     * option index, a transport-route count other than the card's own printed number, or a
     * {@code EventCardResolution} variant that doesn't match the effect at all.
     */
    record IllegalEventCardResolution(EventCardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceOrder} was submitted while {@code Frame.
     * PlanningFrame.pendingPreemptiveActionChoices} is still nonempty — ordinary {@code
     * RuleId.PLAN_BG_020} placement is paused until every Preemptive-Action-holder resolves his own
     * start-of-Planning-Phase choice first.
     */
    record PreemptiveActionChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceOrder} was submitted with the Planning schedule already exhausted —
     * {@code Frame.PlanningFrame.pending} is empty, so {@code RuleId.PLAN_BG_020}'s
     * one-placement-per-player cycle has no next placer to name and every player has placed his
     * {@code PLAN-BG-010} allotment.
     *
     * <p>An open {@code Frame.PlanningFrame} with an empty {@code pending} is a real, reachable
     * state, not a contradiction: it is exactly the phase-close window {@code
     * Event.PlanningPhaseCloseChoicesOpened} opens while an Unexpected Action holder still owes a
     * choice ({@code RuleId.RND_BG_020}). Only the bonus-order commands
     * ({@code Command.UseUnexpectedAction}/{@code DeclineUnexpectedAction}) are legal there —
     * ordinary placement is over, which is what this refuses.
     *
     * <p>sc-boardgame/ui-browser#27: before this existed, {@code decidePlaceOrder} read
     * {@code pending().get(0)} unguarded and threw {@code IndexOutOfBoundsException} in that
     * window. Because {@code LegalCommandGenerator} brute-forces every {@code PlaceOrder} candidate
     * through {@code Decider.decide} on every seat's view refresh, that throw escaped
     * {@code Engine.legalCommands} and surfaced as an HTTP 500 for EVERY player, not just the one
     * holding the card.
     */
    record PlanningScheduleExhausted(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UsePreemptiveAction}/{@code DeclinePreemptiveAction}/{@code
     * UseUnexpectedAction}/{@code DeclineUnexpectedAction} submitted by a {@code player} not
     * currently on the relevant open {@code Frame.PlanningFrame} roster — either he holds no
     * eligible card this Planning Phase, or an earlier command already resolved his own choice.
     */
    record NoPlanningPhaseChoiceOwed(RuleId rule) implements Rejection {
    }

    /**
     * (Khala Devotee, BW10.13) {@code Command.RotateOrderStack} named a {@code planet} with no
     * order stack on it — there is no bottom token to move.
     */
    record NoOrderStackOnPlanet(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * The command's own {@code card} is not currently one of {@code player}'s own {@code
     * EventCardLocation.InPlayArea} cards carrying the effect the command expects ({@code
     * Command.UsePreemptiveAction}/{@code UseUnexpectedAction}/{@code UseDoubleTime}) — mirrors
     * {@link WrongStrategyChoiceCommand}'s own reasoning for this broader family of single-card
     * grants.
     */
    record WrongEventCardEffectCommand(EventCardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseFaction} was submitted while {@code Frame.SetupFrame} is open at a step
     * ({@code actual}) other than {@code SetupStep.CHOOSE_FACTIONS} ({@code RuleId.SET_BG_020}) —
     * mirrors {@link WrongBuildStep}'s shape: the phase is right (Setup), but not this step.
     */
    record WrongSetupStep(SetupStep actual, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseFaction} named a {@code faction} another player has already claimed this
     * game ({@code RuleId.SET_BG_020}: "each player chooses... a faction," implicitly a distinct one
     * per player, since he "takes all of that faction's components" — components already claimed by
     * an earlier chooser cannot be taken again).
     */
    record FactionAlreadyClaimed(Faction faction, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseLeadershipCard} was submitted while no {@code PendingLeadershipChoice}
     * is open on the current stack frame ({@code RuleId.LEAD_BW_020}) — either the "Choose
     * Leadership Cards" step hasn't opened one yet, or it already closed (every player committed).
     */
    record NoLeadershipChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseLeadershipCard}'s {@code player} doesn't currently sit in the open
     * {@code PendingLeadershipChoice.awaiting} roster ({@code RuleId.LEAD_BW_020}) — either he's
     * not seated in this game, or he already committed a card this roster.
     */
    record NotAwaitingLeadershipChoice(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseLeadershipCard} named a {@code card} that isn't one of {@code player}'s
     * own faction's Leadership cards matching the stage this roster is currently resolving ({@code
     * RuleId.LEAD_BW_020}).
     */
    record WrongLeadershipCardFactionOrStage(PlayerId player, LeadershipCardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseLeadershipCard} named a {@code card} whose own mechanic isn't authored
     * yet (docs/brood-war-plan.md §6's own "each Stage I card is authored in the milestone that
     * owns its mechanic" scheduling — every Stage I card is authored as of BW5.3, every Stage
     * II/III card until BW10/BW11) — {@code engine.query.LeadershipCardOfferingQuery
     * #isOffered} is the one place this gate is judged.
     */
    record LeadershipCardEffectNotYetAvailable(LeadershipCardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseLeadershipCard.resolution} was present for a card whose effect needs
     * none, or named a resolution that doesn't fit {@code card}'s own effect at all — an invalid
     * planet count/duplicate, a planet outside the reachable pool, or an unseated {@code
     * newFirstPlayer} (Emperor Arcturus I, {@code RuleId.LEAD_BW_020}) — mirrors {@code
     * Rejection.IllegalEventCardResolution}'s identical role for {@code Command.PlayEventCard}.
     */
    record IllegalLeadershipCardResolution(LeadershipCardId card, RuleId rule) implements Rejection {
    }

    /**
     * (Storage Facilities) {@code Command.ChooseRegroupingResourceTokens}'s {@code player} doesn't
     * currently owe this Regrouping Phase's own token-type choice ({@code RuleId.RES_BW_105}) —
     * either he holds no such card, he already claimed it this Regrouping Phase, or {@code
     * Frame.RegroupingFrame.pendingResourceTokenChoices} isn't even open right now.
     */
    record NoResourceTokenChoicePending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * (Storage Facilities) {@code Command.ChooseRegroupingResourceTokens.tokens} named a negative
     * amount for some {@code ResourceType}, or a total exceeding {@code min(Player.workerPool
     * .available, LeadershipCardEffect.GrantsResourceTokensAtGameStartAndEachRegroupingPhase
     * #maxPerRegroupingPhase)} ({@code RuleId.RES_BW_105}).
     */
    record InvalidResourceTokenChoice(RuleId rule) implements Rejection {
    }

    /**
     * (Riches Of Aiur) {@code Command.UndepleteResourceCards}'s {@code player} doesn't currently
     * owe this Regrouping Phase's own end-of-phase undeplete choice ({@code RuleId.REGR_BG_190}) —
     * either he holds no such card, he already resolved it this Regrouping Phase, or {@code
     * Frame.RegroupingFrame.pendingUndepleteChoices} isn't even open right now.
     */
    record NoUndepleteChoicePending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * (Riches Of Aiur) {@code Command.UndepleteResourceCards.cards} named more than {@code
     * LeadershipCardEffect.UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion
     * #maxCardsPerRegroupingPhase} cards, or one that isn't currently {@code player}'s own
     * currently-{@code PARTIALLY_DEPLETED} Resource card ({@code RuleId.REGR_BG_190}).
     */
    record IllegalUndepleteChoice(RuleId rule) implements Rejection {
    }

    /**
     * (Warp Gate) {@code Command.UseWarpGateRelocation}/{@code DeclineWarpGateRelocation} was
     * submitted by a player who doesn't currently owe this Regrouping Phase's own end-of-phase
     * relocation choice ({@code RuleId.REGR_BG_190}) — either he holds no such card, his own Warp
     * Gate installation isn't on the board (or holds no unit) right now, he already resolved it
     * this Regrouping Phase, or {@code Frame.RegroupingFrame.pendingWarpGateRelocationChoices}
     * isn't even open right now.
     */
    record NoWarpGateRelocationChoicePending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * ({@code HERO-BW-020}/{@code 040}/{@code 050}) {@code Command.PlaceHero} was submitted by a
     * player who doesn't currently owe a hero placement — either he holds no Hero-trait card, its
     * own reveal already found him no legal area ({@code Event.HeroPlacementImpossible}), he
     * already placed his hero, or {@code Frame.RegroupingFrame.pendingHeroPlacements} isn't even
     * open right now.
     */
    record NoHeroPlacementPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * (BW11, Scorched Earth Policy) {@code Command.PlaceFreeLeadershipUnit} was submitted by a
     * player who owes no free unit placement right now.
     */
    record NoFreeUnitPlacementPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /** (BW11, Scorched Earth Policy) {@code unit} is not one of the types the card lets its holder place. */
    record IllegalFreeUnitType(UnitDefId unit, RuleId rule) implements Rejection {
    }

    /**
     * (BW11, Psi-Disruptor) {@code Command.ChoosePsiDisruptorPlanet}/{@code RetreatFromPsiDisruptor}
     * was submitted by a player the card's open decision isn't waiting on.
     */
    record NoPsiDisruptorDecisionPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /** (BW11, Psi-Disruptor) the chosen {@code planet} holds no unit the card's holder controls. */
    record NoFriendlyUnitOnPlanet(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * (BW11, Psi-Disruptor, {@code BTL-BG-300}) {@code Command.RetreatFromPsiDisruptor#units} must
     * list exactly the retreating player's units on the chosen planet, each once.
     */
    record PsiDisruptorRetreatUnitsMismatch(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque) {@code Command.RespawnHero}/{@code
     * DeclineHeroRespawn} was submitted by a player who doesn't currently owe a hero respawn choice
     * — either his hero grants no respawn clause, his hero is still in play, {@code
     * engine.query.LeadershipChoiceQuery#hasLegalHeroRespawnArea} finds him no legal area, he
     * already resolved it this Regrouping Phase, or {@code Frame.RegroupingFrame.pendingHeroRespawn}
     * isn't even open right now.
     */
    record NoHeroRespawnPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * ({@code HERO-BW-030}, BW10.7, Torrasque, Decision D6) {@code Command.RespawnHero} named an
     * area containing neither one of {@code player}'s own bases nor his own Overmind installation —
     * the narrower area set Torrasque's own respawn clause names, in place of {@code
     * Command.PlaceHero}'s ordinary "any friendly area."
     */
    record AreaLacksBaseOrOvermindInstallation(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseHeroRetaliationTarget}/{@code DeclineHeroRetaliation} ({@code
     * HERO-BW-030}, BW10.5) was submitted by {@code player}, but {@code Frame.HeroRetaliationFrame}
     * either isn't currently on top of the flow stack at all, or names a different player.
     */
    record NoHeroRetaliationPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ResearchFreeHeroTechnology}/{@code DeclineFreeHeroTechnology} ({@code
     * HERO-BW-030}, BW10.6) was submitted by a player who doesn't currently owe a free-research
     * choice — either his hero grants no such clause, no copy of the design remained in his {@code
     * Player.technologyDeck} when he was placed, he already resolved it, or {@code
     * Frame.RegroupingFrame.pendingFreeHeroResearch} isn't even open right now.
     */
    record NoFreeHeroResearchPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.SearchCombatDeck} ({@code HERO-BW-030}, BW10.8, The Norad II) was submitted by
     * a player who doesn't currently owe a Combat-deck search — either his hero grants no such
     * clause, his own draw pile was empty when he was placed, he already resolved it, or {@code
     * Frame.RegroupingFrame.pendingCombatDeckSearch} isn't even open right now.
     */
    record NoCombatDeckSearchPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseReturnToAiur}/{@code UseUltimateSacrifice} (BW11) was submitted by a player
     * who doesn't currently owe that Leadership card's post-reveal resolution — he didn't reveal
     * that card this Regrouping Phase, already resolved it, or {@code Frame.RegroupingFrame
     * .pendingLeadershipCardResolutions} isn't even open right now.
     */
    record NoLeadershipCardResolutionPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.DeclineBonusOrderPlacement} (The Will Of The Conclave, BW11) was submitted
     * while {@code player} isn't on the optional second entry of one of his own doubled placement
     * turns.
     */
    record NoBonusOrderPlacementPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.SearchCombatDeck} ({@code HERO-BW-030}, BW10.8, The Norad II) named {@code
     * card}, but it isn't currently in {@code player}'s own {@code Player.combatCardDrawPile} —
     * only cards actually in the draw pile may be searched (unlike {@link CardNotInHand}, a card
     * already in hand or in the discard pile is out of reach here too).
     */
    record CardNotInCombatDeckDrawPile(CardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceConquestPointToken} (Tactical Mastery, BW10.12) was submitted by a player
     * who owes no special conquest-point token right now — he didn't choose the card, already
     * placed both tokens, or the Regrouping Phase isn't paused at its Choose Leadership Cards step
     * with the reveal already resolved.
     */
    record NoConquestPointTokenPlacementPending(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceConquestPointToken} (Tactical Mastery, BW10.12, Decision D8) named an
     * area that isn't on the board, or that already provides conquest points — a printed value or
     * a special conquest-point token already placed there.
     */
    record IllegalConquestPointTokenArea(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseHeroRetaliationTarget} ({@code HERO-BW-030}, BW10.5) named {@code
     * target}, but it isn't among {@code engine.query.HeroRetaliationQuery#candidates}' own
     * recomputed pool for the open {@code Frame.HeroRetaliationFrame} — not an enemy, not on the
     * hero's own planet, or no longer there.
     */
    record HeroRetaliationTargetNotEligible(HeroRetaliationTarget target, RuleId rule) implements Rejection {
    }

    /**
     * (Warp Gate, {@code RuleId.REGR_BG_190} — no dedicated rule ID) {@code Command
     * .UseWarpGateRelocation.units()} was empty, or named a unit not currently sharing the card
     * holder's own Warp Gate installation's area.
     */
    record UnitsNotInWarpGateArea(RuleId rule) implements Rejection {
    }

    /**
     * (Covert Operations, Conclave Fleet — D11) named a {@code UnitId} not currently held on the
     * relevant Leadership card, or a {@code LeadershipCardId} the acting player doesn't currently
     * have in his own play area holding the right kind of grant.
     */
    record UnitNotHeldOnLeadershipCard(RuleId rule) implements Rejection {
    }

    /**
     * (Covert Operations, Conclave Fleet — D11) {@code Command.BuildUnitOntoLeadershipCard} named
     * a card that isn't one of the acting player's own, isn't in his play area, or whose printed
     * grant doesn't cover {@code unit}'s own type (Covert Operations only holds Ghosts).
     */
    record IllegalLeadershipCardBuildDestination(LeadershipCardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlacePlanet} named a {@code planet} not currently one of the acting player's
     * two still-in-hand planets ({@code RuleId.GAL_BG_030}) — either never drawn to him at all, or
     * already placed.
     */
    record PlanetNotInHand(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlacePlanet}'s {@code attachment} didn't match what this placement requires
     * ({@code RuleId.GAL_BG_050}): present for the game's very first placement (which has none, by
     * definition — {@code GAL-BG-030}'s center planet), or absent for every placement after it
     * (which must name one, {@code GAL-BG-050}).
     */
    record AttachmentRequired(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlacePlanet}'s {@code attachment} named an {@code existingPlanet} not
     * currently placed on the table ({@code RuleId.GAL_BG_050}: a new planet may only connect to
     * one already there).
     */
    record PlanetNotYetPlaced(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlacePlanet}'s {@code attachment} named a {@code side} of {@code planet}
     * already occupied by another route's endpoint ({@code RuleId.GAL_BG_050}).
     */
    record ConnectorSideOccupied(PlanetId planet, Side side, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlacePlanet}'s derived target grid position already holds another placed
     * planet ({@code RuleId.GAL_BG_050}).
     */
    record TargetPositionOccupied(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlacePlanet} named a {@code side} of {@code planet} that has no printed
     * navigation-route connector there at all ({@code RuleId.GAL_BG_050}) — either {@code
     * existingPlanetPrintedSide} or {@code newPlanetPrintedSide} isn't a member of the named
     * planet's own raw (pre-rotation) {@code engine.catalog.PlanetDef#connectorSides} at all; both
     * checks are symmetric, direct printed-frame containment checks. Distinct from {@link
     * ConnectorSideOccupied}: this is "no connector was ever printed here," not "a connector is
     * printed here but another route already uses it." Replaces the pre-correction {@code
     * InsufficientConnectorSlots} — once every side is validated individually there's no leftover
     * aggregate-count failure mode to report.
     */
    record ConnectorSideNotPrinted(PlanetId planet, Side side, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceBase}/{@code Command.DeclineBasePlacement} was submitted by a player (or
     * naming a planet) that doesn't match the acting player's own currently-pending {@code
     * Frame.SetupFrame.pendingBaseDecision}, or there is none at all ({@code RuleId.GAL_BG_030}).
     */
    record NoBaseDecisionPending(RuleId rule) implements Rejection {
    }

    /**
     * _(Brood War)_ {@code Command.PlaceInstallation} was submitted by a player (or naming an area)
     * that doesn't match the acting player's own currently-pending {@code
     * Frame.SetupFrame.pendingInstallationDecision}, or there is none at all ({@code
     * RuleId.INST_BW_010}).
     */
    record NoInstallationDecisionPending(RuleId rule) implements Rejection {
    }

    /**
     * _(Brood War)_ {@code Command.PlaceInstallation} named an area that already holds a base or an
     * installation — any owner, since {@code RuleId.INST_BW_010}'s "no more than one base or one
     * installation in each area" is a per-area occupancy limit, not a per-player one (unlike {@link
     * AreaOccupiedByEnemy}, which only ever fires for an opposing owner).
     */
    record AreaAlreadyHasBaseOrInstallation(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * (Forward Planning) {@code Command.DeclineBasePlacement} was submitted by the card's own
     * holder — his base decision is mandatory on every planet he places, never declinable, unlike
     * {@code GAL-BG-030}'s ordinary round-1 option.
     */
    record ForwardPlanningBaseIsMandatory(RuleId rule) implements Rejection {
    }

    /** {@code Command.PlaceBase} named an {@code areaIndex} outside {@code planet}'s printed area count ({@code RuleId.GAL_BG_030}). */
    record AreaIndexOutOfRange(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * _(Brood War)_ {@code RuleId.UNIT_BW_015}: a unit's own printed ground/flying type doesn't
     * match {@code areaIndex}'s printed ground-only/flying-only unit-limit icon — refused at every
     * entry point a unit can reach an area through (movement, transport, construction,
     * starting-force placement, retreat/withdrawal, Recall, Event-card unit gifts). Structurally
     * unreachable on a base-game board, where every area is unrestricted.
     */
    record AreaRestrictsUnitType(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * _(Brood War)_ {@code RuleId.UNIT_BW_017}: a base or installation may never be constructed in,
     * move into, or be present in a flying unit-limit area. Structurally unreachable on a base-game
     * board, where every area is unrestricted.
     */
    record AreaRestrictsBaseOrInstallation(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceZAxisRoute} named the same {@code planet} for both its {@code majorEnd}
     * and its {@code minorEnd} ({@code RuleId.GAL_BG_110}: "the two ends of the same z-axis
     * navigation route may never connect to the same planet").
     */
    record ZAxisEndpointsShareSamePlanet(PlanetId planet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceStartingForces}'s {@code unitAreaIndexes} did not have exactly one entry
     * per {@code FactionSheetQuery.of(catalog, player.faction(), ...).startingUnits()} roster slot
     * ({@code RuleId.GAL_BG_140}).
     */
    record StartingUnitCountMismatch(int expected, int actual, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceStartingForces} would push {@code areaIndex} of {@code planet} past its
     * printed {@code limit}, or {@code Command.DestroyExcessUnits} would leave it past that limit ({@code RuleId.UNIT_BG_010}/{@code RuleId.GAL_BG_160}: bases don't
     * count toward it, {@code RuleId.UNIT_BG_020}, but every unit already there plus every one
     * this command assigns there does).
     */
    record AreaUnitLimitExceeded(PlanetId planet, int areaIndex, int limit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.MoveUnit}/{@code Command.PassMobilizeStep} named an {@code order} whose
     * {@code Frame.MobilizeFrame} is not currently open for the acting player ({@code
     * RuleId.MOB_BG_010}) — either nothing is being mobilized right now, or a different order's
     * frame is. Mirrors {@link NoBuildInProgress}'s shape exactly.
     */
    record NoMobilizeInProgress(OrderId order, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.MoveUnit} named a {@code unit} not currently on {@code activePlanet} — the
     * open {@code Frame.MobilizeFrame}'s own planet ({@code RuleId.CORE_BG_040}: Move Units only
     * ever relocates units already on the active planet; bringing one in from elsewhere is {@code
     * Command.TransportUnit}'s job).
     */
    record UnitNotOnActivePlanet(UnitId unit, PlanetId activePlanet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.TransportUnit} named a {@code unit} already sitting on the open {@code
     * Frame.MobilizeFrame}'s own active planet ({@code RuleId.MOB_BG_040}: transporting is for
     * units coming from an <em>adjacent</em> planet — {@code Command.MoveUnit} is the command for a
     * unit already on the active planet).
     */
    record UnitAlreadyOnActivePlanet(UnitId unit, PlanetId activePlanet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.MoveUnit}/{@code Command.MoveUnitForDefend} named a destination {@code
     * areaIndex} of {@code planet} that {@code unit} already occupies ({@code RuleId.MOB_BG_030}:
     * Move Units relocates a unit to an <em>other</em> area of the active planet; {@code
     * RuleId.DEF_BW_030}: a unit already in the defended area has nothing to move into). Staying
     * put is not a move, so it is refused rather than spending the unit's one relocation this order.
     */
    record UnitAlreadyInArea(UnitId unit, PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.TransportUnit} named a {@code unit} held on a Stage I Leadership card
     * (docs/brood-war-plan.md §3 Decision D11) rather than sitting on any planet — transporting
     * needs a source planet to check route connectivity against, which an off-board unit has
     * none of; moving it onto the active planet is instead its own granting card's own dedicated
     * command (e.g. Covert Operations).
     */
    record UnitHeldOnLeadershipCard(UnitId unit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.TransportUnit} named a {@code route} with no friendly transport on it ({@code
     * RuleId.MOB_BG_070}: transporting requires a friendly transport on the connecting route).
     */
    record NoFriendlyTransportOnRoute(RouteId route, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.MoveUnit}/{@code TransportUnit}/{@code UseRecall}/{@code
     * MoveUnitsFromLeadershipCard} named an enemy {@code areaIndex} of {@code planet} (one holding
     * another player's units, base or installation) that is not the one enemy area {@code player}
     * has already entered this Mobilize order ({@code RuleId.MOB_BG_060}). The first enemy area entered this order is always legal (subject to {@code
     * RuleId.MOB_BG_090}'s own limit); only a second, different one is refused.
     */
    record SecondEnemyAreaThisOrder(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.MoveUnit}/{@code Command.TransportUnit}/{@code Command.UseRecall} named a
     * {@code unit} already relocated once this Mobilize order ({@code RuleId.MOB_BG_030}/
     * {@code MOB_BG_040}/{@code KEY_BG_130}): each unit may be relocated at most once per order's
     * Move Units step. Closes a transport-then-move chain that would otherwise bypass Air
     * Support's Limited Orbital Defense ({@code RuleId.MOD_BG_060}) by transporting into an
     * undefended area and then walking into the protected one.
     */
    record UnitAlreadyMovedThisOrder(UnitId unit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.LiftBase} was submitted by a player whose faction's {@code race} is not
     * {@code Race.TERRAN} ({@code RuleId.MOB_BG_130}: Liftoff is a Terran-only racial ability).
     */
    record RaceLacksAbility(Race race, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.LiftBase} named a {@code base} not currently on {@code activePlanet} — the
     * open {@code Frame.MobilizeFrame}'s own planet ({@code RuleId.MOB_BG_130}).
     */
    record BaseNotOnActivePlanet(BaseId base, PlanetId activePlanet, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.LiftBase} was submitted before {@code order} had moved a unit ({@code
     * RuleId.MOB_BG_130}): only then is the Mobilize order being executed ({@code RuleId.EXEC_BG_055}).
     */
    record NoUnitMovedYet(OrderId order, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.LiftBase} named a {@code destAreaIndex} that is neither empty of enemies nor
     * already friendly ({@code RuleId.CORE_BG_030}: contains no unit or base of {@code player}'s
     * own) — {@code RuleId.MOB_BG_130}'s Liftoff destination must be genuinely friendly, unlike
     * {@code Command.MoveUnit}'s friendly-<em>or-empty</em> one.
     */
    record AreaNotFriendly(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseDefendOrder} was submitted under a ruleset/faction combination with no
     * Defend order token at all — {@code FactionSheetDef.defendOrderTokenCount} is {@code 0}
     * (always true under the base game; never true under Brood War, regardless of faction).
     * Deliberately its own type rather than reusing {@link ComponentNotAvailableUnderRuleset}: that
     * one is documented specifically against {@code ComponentAvailability.reachableUnder}'s {@code
     * HasAvailability} catalog marker, which the Defend order — a Faction Sheet scalar, not a
     * catalog-keyed component — never carries.
     */
    record NoDefendOrderTokenAvailable(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseDefendOrder} was submitted by a player who has already resolved his one
     * Defend order this Planning Phase ({@code RuleId.DEF_BW_050}).
     */
    record DefendOrderAlreadyUsedThisPhase(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseDefendOrder} would place a 13th guard token — the shared physical supply
     * of 12 ({@code Catalog.guardTokenComponentLimit}) is already fully in play across every player
     * ({@code RuleId.DEF_BW_040}). Mirrors the {@code *ComponentLimitExceeded} family below, but
     * counts across every owner at once rather than per-owner, since guard tokens are a genuinely
     * shared box supply.
     */
    record GuardTokenComponentLimitExceeded(int limit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.MoveUnitForDefend}/{@code TransportUnitForDefend}/{@code PassDefendMoveUnits}
     * was submitted while no {@code Frame.DefendFrame} sits on top of the flow stack for the acting
     * player ({@code RuleId.DEF_BW_030}) — mirrors {@link NoMobilizeInProgress}'s shape, minus an
     * {@code order} field: a Defend order never has one (Decision D7).
     */
    record NoDefendOrderInProgress(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseGuardToken} named a {@code token} that either isn't owned by the acting
     * player or isn't currently sitting in the open {@code Frame.BattleFrame}'s own contested area
     * ({@code RuleId.BTL_BW_035}).
     */
    record GuardTokenNotInContestedArea(GuardTokenId token, RuleId rule) implements Rejection {
    }

    /**
     * A battle-step command named {@code order}, but no {@code Frame.BattleFrame} for exactly that
     * order sits on top of the flow stack ({@code RuleId.BTL_BG_010}) — mirrors {@code
     * NoMobilizeInProgress}/{@code NoBuildInProgress} exactly.
     */
    record NoBattleInProgress(OrderId order, RuleId rule) implements Rejection {
    }

    /**
     * A battle-step command was submitted while the open {@code Frame.BattleFrame} sits at {@code
     * actual}, a different step than the one it's only legal during — mirrors {@code
     * WrongBuildStep}/{@code WrongSetupStep} exactly.
     */
    record WrongBattleStep(BattleStep actual, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PairSkirmish}/{@code AssignSupport} named a {@code unit} that either
     * isn't {@code controller}'s own or isn't currently sitting in the contested {@code areaIndex}
     * of {@code planet} — {@code CBT-BG-040}'s "collects all units in the contested area" is the
     * only pool either command may draw from.
     */
    record UnitNotInContestedArea(UnitId unit, PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PairSkirmish} named a {@code unit} already paired into some other skirmish as
     * a front-line unit ({@code RuleId.CBT_BG_040}: a unit is front-line at most once), or {@code
     * Command.AssignSupport} named one already a front-line unit ({@code RuleId.CBT_BG_060}:
     * front-line and supporting are mutually exclusive roles).
     */
    record UnitAlreadyFrontLine(UnitId unit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PairSkirmish} ({@code RuleId.KEY_BG_080}) named a {@code unit} currently
     * ineligible to become a front-line unit: it has the Assist keyword and either {@code
     * controller} still has a non-Assist unit available (Assist units are excluded from the
     * attacker's match-ups entirely) or {@code controller}'s own {@code KEY-BG-100} one-exception
     * front-liner has already been fielded this battle ({@code
     * engine.query.BattleQuery#unpairedUnits}).
     */
    record UnitHasAssist(UnitId unit, RuleId rule) implements Rejection {
    }

    /** {@code Command.UnpairSkirmish}/{@code AssignSupport} named a {@code skirmishIndex} outside {@code Frame.BattleFrame.skirmishes}. */
    record SkirmishIndexOutOfRange(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ConfirmArrangement} ({@code RuleId.CBT_BG_050}) was submitted before the
     * current pairing is maximal — the number of skirmishes must equal the smaller side's unit
     * count in the contested area.
     */
    record ArrangementIncomplete(RuleId rule) implements Rejection {
    }

    /**
     * A Step-5 battle command named a {@code player} who is neither the open {@code
     * Frame.BattleFrame}'s {@code attacker} nor its {@code defender} — he has no role in this
     * battle at all.
     */
    record NotABattleParticipant(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * (Brood War, BW9.11 bugfix) A Step-2 command was submitted while {@code
     * Frame.BattleFrame.pending} is still a {@code PendingBattleDecision.StartOfBattleForcedDestroy}
     * — a {@code START_OF_BATTLE}-timed {@code Ability.ForcesOpponentToDestroyMatchingUnit} trigger
     * (Charon Boosters/Leg Enhancements) pauses without advancing {@code frame.awaiting()}, so
     * without this check the ability's own owner would still read as "awaiting" and could submit a
     * second Step-2 action before the opponent ever resolves {@code
     * Command.ChooseStartOfBattleForcedDestroyTarget} for the first one.
     */
    record StartOfBattleForcedDestroyChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.AssignSupport} ({@code CBT-BG-090}) named a {@code unit} already
     * assigned to some skirmish as a supporting unit — {@code Command.UnassignSupport} must free it
     * first before it can be reassigned elsewhere.
     */
    record UnitAlreadyAssignedAsSupport(UnitId unit, RuleId rule) implements Rejection {
    }

    /** {@code Command.UnassignSupport} named a {@code unit} not currently assigned to any skirmish as a supporting unit. */
    record SupportNotAssigned(UnitId unit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ConfirmSupport} ({@code RuleId.CBT_BG_070}) was submitted while the
     * acting side still has a unit in the contested area that is neither a front-line unit nor
     * assigned to any skirmish as a supporting one — every unit must participate.
     */
    record SupportAssignmentIncomplete(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.DestroyUnit}/{@code DestroyBase}/{@code DestroyTransport} was submitted while
     * a {@code Frame.BattleFrame} sits anywhere on the flow stack ({@code RuleId.UNIT_BG_070}'s
     * "except during a battle" clause — see {@code Command.DestroyUnit}'s own Javadoc).
     */
    record CannotDestroyDuringBattle(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceStandardCard} ({@code RuleId.CBT_BG_120}) named a {@code card}
     * whose catalog definition is not a {@code CardDef.CombatCard.Standard} — only a standard card
     * may establish a skirmish's mandatory base combat value.
     */
    record CardNotStandardCard(CardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceReinforcementCard} ({@code RuleId.CBT_BG_130}) named a {@code card}
     * whose catalog definition is not a {@code CardDef.CombatCard.Reinforcement}.
     */
    record CardNotReinforcementCard(CardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceStandardCard}/{@code PlaceCombatCardFromDeck} named a {@code
     * skirmishIndex} whose acting side already holds a standard card there — {@code CBT-BG-120}'s
     * "exactly one standard card" per side per skirmish.
     */
    record SkirmishAlreadyHasStandardCard(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceReinforcementCard} ({@code RuleId.CBT_BG_130}) named a {@code
     * skirmishIndex} whose acting side has no standard card placed yet — {@code CBT-BG-130}'s "may
     * not be the sole card in a skirmish".
     */
    record SkirmishStandardCardMissing(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceReinforcementCard} ({@code RuleId.BTL_BG_080}) named a {@code
     * skirmishIndex} whose acting side's own standard card was played from the deck — "may not add
     * a reinforcement card from hand to a card played from the deck".
     */
    record SkirmishStandardCardFromDeck(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceStandardCard} or {@code Command.UseAdaptiveStrategy} for a mind-controlled
     * front-line unit, whose standard card always comes from the top of its original owner's Combat
     * deck ({@code RuleId.KEY_BW_260}, {@code Command.PlaceCombatCardFromDeck}).
     */
    record MindControlledUnitUsesOwnersDeck(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceReinforcementCard} ({@code RuleId.CBT_BG_130}) named a {@code
     * skirmishIndex} whose acting side already holds a reinforcement card there — "at most one".
     */
    record SkirmishAlreadyHasReinforcementCard(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UnplaceCombatCard} named a {@code skirmishIndex}/{@code slot} the
     * acting side has not actually placed a card into.
     */
    record CombatCardSlotEmpty(int skirmishIndex, CombatCardSlot slot, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceCombatCardFromDeck}/{@code Command.UseAdaptiveStrategy} ({@code
     * RuleId.RCH_BG_080} gap-fix) found no standard Combat card anywhere in the acting player's
     * draw pile or discard pile combined — there is nothing left to draw and place, so the
     * reinforcement-skip cascade is refused up front rather than reshuffling forever.
     */
    record NoStandardCombatCardRemaining(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UnplaceCombatCard} ({@code RuleId.BTL_BG_080}) named a {@code
     * CombatCardSlot.STANDARD} slot filled from the deck with a card a player has already seen:
     * it was played face-up, or the player holds Adaptive Strategy.
     */
    record CannotUnplaceCardPlayedFromDeck(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ConfirmCardPlacement} ({@code RuleId.CBT_BG_120}) was submitted before
     * the acting side has placed a standard card into every one of his own skirmishes.
     */
    record CardPlacementIncomplete(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ResolveSkirmish} ({@code RuleId.BTL_BG_130}) named a {@code
     * skirmishIndex} while a different skirmish, named by {@code skirmishIndex} here, is still
     * mid-resolution ({@code Frame.BattleFrame.pending} present) — {@code BTL-BG-140}'s
     * three sub-steps finish one skirmish before another may begin.
     */
    record SkirmishResolutionPending(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ResolveSkirmish} ({@code RuleId.BTL_BG_130}) named a {@code
     * skirmishIndex} already fully resolved ({@code engine.query.BattleQuery.isSkirmishResolved}).
     */
    record SkirmishAlreadyResolved(int skirmishIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseSkirmishTarget} ({@code RuleId.GVF_BG_040}) named a {@code
     * skirmishIndex} with no pending target choice at all, or one whose {@code
     * Frame.BattleFrame.resolvingSkirmish} names a different skirmish index.
     */
    record NoSkirmishTargetChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseSkirmishTarget} ({@code RuleId.GVF_BG_040}) was submitted by
     * {@code player}, a genuine battle participant, but his own {@link engine.state.BattleSide}
     * isn't named in the pending skirmish's own {@code awaitingChoice} — either the other side
     * owes the only remaining choice, or {@code player}'s own side never owed one to begin with.
     */
    record NotAwaitingTargetChoice(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseSkirmishTarget} ({@code RuleId.GVF_BG_040}) named a {@code target}
     * outside the candidate set {@code engine.rules.CombatValueRules.targetOutcome} computed —
     * either not one of the acting side's own supporting units in the skirmish, or not one his
     * capability is even capable of targeting.
     */
    record UnitNotAValidTarget(UnitId target, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.Retreat} ({@code RuleId.BTL_BG_300}) was submitted while the open
     * {@code Frame.BattleFrame.pendingRetreat} is empty — nobody owes a retreat right now, either
     * because the outcome never required one ({@code BTL-BG-270}/{@code 280}) or because {@code
     * BattleDecider} already resolved it via the "no eligible area" forced-destruction cascade
     * ({@code RuleId.BTL_BG_310}).
     */
    record NoRetreatPending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.DestroyExcessUnits} ({@code RuleId.BTL_BG_260}) was submitted while the open
     * {@code Frame.BattleFrame.pendingExcessUnitLoss} is empty.
     */
    record NoExcessUnitLossPending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseInfestCommandCenterSwap}/{@code DeclineInfestCommandCenterSwap} ({@code
     * RuleId.INST_BW_050}) was submitted while the open {@code
     * Frame.BattleFrame.pendingInstallationSwapOffer} is empty — nobody owes this decision right
     * now, either because no player's own grant is eligible this battle or because it was already
     * resolved.
     */
    record NoInstallationSwapOfferPending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseInfestCommandCenterSwap} ({@code RuleId.INST_BW_050}) named {@code target}
     * — not the one opposing base {@code engine.query.ConstructionQuery.enemyBaseInArea} names in
     * the contested area (owned by a matching-race faction), the offer's own recomputed candidate.
     */
    record BaseNotAnEligibleInstallationSwapTarget(BaseId target, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.Retreat} ({@code RuleId.BTL_BG_300}) named {@code actual} units instead
     * of the open {@code Frame.BattleFrame.pendingRetreat}'s own {@code expected} — either too many
     * (only the retreat-owing units may be named at all), too few (every one of them must retreat
     * together), or a duplicate/non-owned unit inflating the count.
     */
    record RetreatUnitCountMismatch(int expected, int actual, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.Retreat} ({@code RuleId.BTL_BG_300}) named the very area the retreating
     * units are already in as its own same-planet destination — not a retreat at all.
     */
    record RetreatDestinationSameArea(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceStandardCard}/{@code PlaceCombatCardFromDeck} ({@code
     * RuleId.KEY_BG_050}) was submitted outside {@code BattleStep.PLACE_COMBAT_CARDS} naming a
     * {@code skirmishIndex} with no pending Cancel replacement at all, or one whose {@code
     * Frame.BattleFrame.resolvingSkirmish} names a different skirmish index.
     */
    record NoCancelReplacementPending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceStandardCard}/{@code PlaceCombatCardFromDeck} ({@code
     * RuleId.KEY_BG_050}) was submitted by {@code player}, a genuine battle participant, but his own
     * {@link engine.state.BattleSide} isn't named in the pending replacement's own {@code
     * awaitingReplacement} — either the other side owes the only remaining replacement, or {@code
     * player}'s own side never owed one to begin with.
     */
    record NotAwaitingCancelReplacement(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseEndOfDestroyUnitsCasualty} ({@code BTL-BG-210}) named a {@code
     * skirmishIndex} with no pending end-of-Destroy-Units choice at all, or one whose {@code
     * Frame.BattleFrame.resolvingSkirmish}'s own {@code awaitingEndOfDestroyChoice} names a
     * different skirmish index.
     */
    record NoEndOfDestroyUnitsChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseEndOfDestroyUnitsCasualty} ({@code BTL-BG-210}) named a {@code
     * target} outside the recomputed candidate set — either not one of the affected side's own
     * eligible ground units present in the skirmish, or already destroyed. Also reused by {@code
     * Command.ChooseForcedDestroyTarget} (F13, BW8.6) for the same shaped rejection over its own,
     * battle-wide candidate set — same payload, different recomputation.
     */
    record UnitNotAnEligibleCasualty(UnitId target, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.WithdrawCloakedUnit}/{@code DeclineCloakWithdrawal} ({@code
     * RuleId.KEY_BG_020}) was submitted by {@code player}, but the open {@code
     * Frame.BattleFrame.resolvingSkirmish} either doesn't exist, names a different skirmish
     * index, or doesn't name {@code player}'s own side among its own {@code awaitingCloakWithdrawal}.
     */
    record NoCloakWithdrawalPending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseCollateralDamageTarget} ({@code RuleId.KEY_BW_240}) named a {@code
     * skirmishIndex} with no pending Collateral Damage choice at all, or one whose {@code
     * Frame.BattleFrame.resolvingSkirmish}'s own {@code awaitingCollateralDamageChoice} names a
     * different skirmish index.
     */
    record NoCollateralDamageChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseCollateralDamageTarget} ({@code RuleId.KEY_BW_240}) named {@code
     * choice}, but it isn't among the recomputed candidate set — the area has no enemy base
     * ({@code DestroyBase}), no enemy installation ({@code DestroyInstallation}), or the opposing
     * side currently has no worker assigned to the area's own Resource card ({@code
     * DestroyAllWorkers}).
     */
    record CollateralDamageChoiceNotEligible(CollateralDamageChoice choice, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseRecharge}/{@code DeclineRecharge} ({@code RuleId.KEY_BW_270}, BW8.5) named
     * a {@code skirmishIndex} with no pending Recharge choice at all, or one whose {@code
     * Frame.BattleFrame.resolvingSkirmish}'s own {@code awaitingRechargeChoice} names a different
     * skirmish index.
     */
    record NoRechargeChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseForcedDestroyTarget} (F13, BW8.6) named a {@code skirmishIndex} with no
     * pending forced-destroy choice at all, or one whose {@code Frame.BattleFrame.resolvingSkirmish}'s
     * own {@code awaitingForcedDestroyChoice} names a different skirmish index.
     */
    record NoForcedDestroyChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseStartOfBattleForcedDestroyTarget} (D4, BW9.9): the open {@code
     * Frame.BattleFrame.pending} isn't currently a {@code
     * PendingBattleDecision.StartOfBattleForcedDestroy} — no Step 2 forced-destroy choice is owed.
     */
    record NoStartOfBattleForcedDestroyChoicePending(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseStartOfBattleAbility}/{@code UseConsume} ({@code BTL-BG-030}) named
     * {@code card}, but it isn't currently in the acting player's own {@code
     * Player.playAreaTechnologies}.
     */
    record PlayAreaTechnologyNotOwned(CardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseStartOfBattleAbility}/{@code UseConsume} ({@code BTL-BG-030}) named
     * {@code card}, but none of its own printed abilities classify to {@code
     * engine.effect.HookPoint#START_OF_BATTLE} at all, or none matches the specific command
     * variant submitted (e.g. {@code UseConsume} naming Observers instead of Consume).
     */
    record NotAStartOfBattleAbility(CardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseHeroStartOfBattleAbility} ({@code HERO-BW-030}) named {@code hero}, but he
     * carries no <em>command-reachable</em> start-of-battle clause: no Step-2 clause at all (Fenix,
     * The Norad II, Gantrithor — their own front-line gains aren't Step-2 abilities), or {@code
     * hero} isn't a hero of the acting player's own, or — since the gap-fix in {@code
     * docs/plans/gap-fix-raynor-automatic-bonus-plan.md} — {@code hero} is Jim Raynor, whose own
     * {@code Ability.GrantsBattleWideBonus} clause is granted automatically rather than through this
     * command at all. Mirrors {@link NotAStartOfBattleAbility}'s own shape for a hero source instead
     * of a {@code CardId}.
     */
    record NotAHeroStartOfBattleAbility(UnitId hero, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseMaelstromReaction} ({@code KEY-BG-120}, BW9.14) named {@code card}, but none
     * of its own printed abilities is {@code Ability.BlocksOpposingMobilizeIntoOwnUnitAreas} —
     * mirrors {@link NotAStartOfBattleAbility}'s own shape for this reaction-window ability instead.
     */
    record NotAMaelstromCard(CardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseConsume} (Consume) was submitted, but the acting player has no unit
     * matching the ability's own required unit (a Defiler) anywhere in the contested area.
     */
    record ConsumeRequiresUnitPresent(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseStartOfBattleAbility} (BW9.11) named a {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} whose own {@code requiredSide} names the
     * battle role opposite the acting player's own (Charon Boosters requires the defender, Leg
     * Enhancements the attacker).
     */
    record ForcedDestroyAbilityWrongBattleSide(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseStartOfBattleAbility} (BW9.11, Charon Boosters) named a {@code
     * Ability.ForcesOpponentToDestroyMatchingUnit} whose own {@code requiredOwnUnitPresent} (a
     * Goliath) matches none of the acting player's own units currently in the contested area.
     */
    record ForcedDestroyAbilityRequiredUnitAbsent(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseStartOfBattleAbility} (BW9.12, Restoration) named an {@code
     * Ability.DrawsCombatCardsIfUnitPresent} whose own {@code requiredUnitPresent} (a Medic) matches
     * none of the acting player's own units currently in the contested area.
     */
    record RestorationRequiresUnitPresent(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseConsume} (Consume) named an empty {@code unitToDestroy} (destroy a
     * worker instead), but the acting player has no worker currently {@code
     * WorkerPool.available} to destroy.
     */
    record NoWorkersAvailable(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseRecall} ({@code KEY-BG-130}) was submitted, but the open {@code
     * Frame.MobilizeFrame.recallUsed} is already {@code true} — Recall is usable at most once per
     * Mobilize order.
     */
    record RecallAlreadyUsed(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseRecall} ({@code KEY-BG-130}) was submitted, but the acting player
     * owns no play-area technology carrying {@code Ability.RecallsOneUnit} — unlike {@code
     * Command.UseStartOfBattleAbility}/{@code UseConsume}, this command names no specific {@code
     * CardId} to point {@code PlayAreaTechnologyNotOwned} at.
     */
    record RecallNotOwned(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseRecall} ({@code KEY-BG-130}) named {@code destAreaIndex} of {@code
     * planet}, but it contains none of the acting player's own Arbiters — the card's own printed
     * destination condition.
     */
    record NoFriendlyArbiterInArea(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseSplashCasualty} ({@code KEY-BG-190}) was submitted, but the open
     * {@code Frame.BattleFrame.triggeredSplash} is currently empty — nothing left to resolve.
     */
    record NoSplashCasualtyPending(RuleId rule) implements Rejection {
    }

    /** {@code RuleId.RCH_BG_010}: no friendly base on {@code planet} — a Research order's own execution precondition ({@code ExecutionDecider.decideExecuteOrder}), not a placement one. */
    record NoFriendlyBase(PlanetId planet, RuleId rule) implements Rejection {
    }

    /** {@code RuleId.RCH_BG_020}: no {@code Frame.ResearchFrame} for {@code order} is open. */
    record NoResearchInProgress(OrderId order, RuleId rule) implements Rejection {
    }

    /** {@code RuleId.RCH_BG_020}: {@code actual} is not the sub-step the command's own rule requires. */
    record WrongResearchStep(ResearchStep actual, RuleId rule) implements Rejection {
    }

    /** {@code RuleId.RCH_BG_050}: {@code player}'s own {@code Player.technologyDeck} holds no card named {@code techName}. */
    record TechnologyNotInDeck(String techName, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PurchaseBuildingOrModule} named a module, but {@code player} already has
     * {@code limit} built (combined across every module type — {@code RuleId.MOD_BG_010}'s
     * Faction-Sheet space cap, {@code player.faction().race()}'s own printed number).
     */
    record ModuleSpaceExhausted(int limit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PurchaseBuildingOrModule} named a module for which {@code player} already has
     * {@code limit} of that specific type built — the printed physical component count for
     * {@code module} ({@code RuleId.UNIT_BG_050}), distinct from {@code ModuleSpaceExhausted}'s
     * combined Faction-Sheet space cap ({@code RuleId.MOD_BG_010}).
     */
    record ModuleComponentLimitExceeded(ModuleDefId module, int limit, RuleId rule) implements Rejection {
    }

    /**
     * A unit-minting command/effect would push {@code player}'s count of {@code unit} past the
     * printed physical figure count for that unit type ({@code RuleId.UNIT_BG_050}, printed
     * per-faction, not race-wide).
     */
    record UnitComponentLimitExceeded(UnitDefId unit, int limit, RuleId rule) implements Rejection {
    }

    /**
     * _(Brood War)_ {@code Command.PlaceInstallation} would push {@code player}'s count of {@code
     * installation} past its printed physical component count ({@code RuleId.UNIT_BG_050}, the
     * same discipline every other component-minting command already follows) — structurally
     * unreachable for The Overmind/Warp Gate (one-per-card, minted at most once each), but checked
     * in full generality regardless, the same "written to serve all three installation types
     * without modification" discipline {@code ConstructionQuery.hasBaseOrInstallationInArea} (BW4.1)
     * already follows.
     */
    record InstallationComponentLimitExceeded(InstallationDefId installation, int limit, RuleId rule)
            implements Rejection {
    }

    /**
     * {@code Command.PurchaseBuildingOrModule} named a building/module belonging to a race other
     * than {@code player}'s own ({@code RuleId.BLG_BG_010}/{@code RuleId.MOD_BG_010}: each race's
     * buildings/modules occupy that race's own Faction Sheet — there is no cross-race purchase).
     * Also covers {@code Command.PlayEventCard}'s unit-gift resolution naming a branch belonging to
     * a race other than {@code player}'s own ({@code RuleId.REGR_BG_140}: a unit-gift card's printed
     * "OR" branches disambiguate the same effect per race, not a strategic choice among races —
     * there is no cross-race gift either).
     */
    record WrongRaceUpgrade(Race attempted, Race playerRace, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PurchaseBuildingOrModule}/{@code Command.PlaceOrder} (Setup's own planet draw)
     * named a catalog component not reachable under the game's own {@code Ruleset} ({@code
     * ComponentAvailability.reachableUnder} — a base game naming a {@code BROOD_WAR_ONLY} component,
     * or a Brood War game naming a {@code BASE_ONLY} one). {@code SET-BW-006}/{@code 007} are the
     * revision-list rules a {@code BASE_ONLY} mismatch traces back to; there is no single rule ID
     * for the general "wrong ruleset" case, so {@code rule} names whichever specific revision rule
     * is closest.
     */
    record ComponentNotAvailableUnderRuleset(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.TransportUnit} named a {@code planet}/{@code areaIndex} containing a
     * base owned by another player who has built an Air Support module ({@code RuleId.MOD_BG_060}
     * Limited Orbital Defense) — the specific cross-planet-route case it blocks, and nothing else
     * ({@code RuleId.MOD_BG_070}'s own carve-outs).
     */
    record BlockedByLimitedOrbitalDefense(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.MoveUnit}/{@code TransportUnit} ({@code MOB-BG-030}, docs/brood-war-plan.md §3
     * Decision D8, BW9.14): {@code destAreaIndex} of {@code planet} currently holds a Dark Archon
     * belonging to a player who played Maelstrom against this order's own reveal ({@code
     * Frame.ExecutionFrame.maelstromBlockers}) — recomputed live at each move, so this can start
     * refusing (a Dark Archon just arrived) or stop (it was destroyed or moved away) mid-order.
     */
    record BlockedByMaelstrom(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceOrder} named a special order, but {@code player} already has {@code
     * owned} R&D modules built — {@code RuleId.SPO_BG_020}'s "no more than his R&D module count"
     * cap on top of the ordinary per-type token supply (base game only; {@code SPO-BW-*}'s own
     * Special Order Pool replaces this check under Brood War).
     */
    record InsufficientResearchModules(int owned, RuleId rule) implements Rejection {
    }

    /**
     * {@code useSpecialDiscount} was {@code true} on a construction/purchase command whose open
     * {@code Frame.BuildFrame} belongs to an ordinary (non-special) order ({@code
     * RuleId.SPO_BG_060}: the discount is a special-Build capability).
     */
    record NotASpecialOrder(RuleId rule) implements Rejection {
    }

    /**
     * {@code useSpecialDiscount} was {@code true}, but this special order's one-resource discount
     * ({@code RuleId.SPO_BG_060}) was already claimed by an earlier construction/purchase command
     * this same order ({@code Frame.BuildFrame.specialDiscountUsed}).
     */
    record SpecialDiscountAlreadyUsed(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseSpecialResearchCapability} named {@code
     * SpecialResearchCapability.TECH_CARD_TO_HAND}, but this order's own {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards} is empty — no technology purchase this order
     * gained a Combat-deck-bound card to move ({@code RuleId.SPO_BG_110}).
     */
    record NoTechnologyPurchasedThisOrder(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ChooseSpecialResearchCapability}'s {@code card} doesn't fit its {@code
     * choice}: {@code TECH_CARD_TO_HAND} named no card, or one not among this order's own {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards}; or {@code DRAW_EVENT_CARD} named a card at all,
     * which that option never takes ({@code RuleId.SPO_BG_110}).
     */
    record InvalidTechCardChoice(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseEventCardStartOfBattleAbility}/{@code UseRetreatEventCard} ({@code
     * BTL-BG-030}) named {@code card}, but it isn't currently {@code
     * EventCardLocation.InPlayArea} for the acting player — either never placed there, already
     * discarded, or owned by someone else.
     */
    record EventCardNotInPlayArea(EventCardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseEventCardStartOfBattleAbility}/{@code UseRetreatEventCard} ({@code
     * BTL-BG-030}) named {@code card}, but its own printed {@code EventCardDef.abilities} doesn't
     * match the command variant submitted (e.g. {@code UseRetreatEventCard} naming Flawless Defense
     * Plan instead of Retreat) — mirrors {@code Rejection.NotAStartOfBattleAbility}'s own shape for
     * Technology cards.
     */
    record NotAStartOfBattleEventCardAbility(EventCardId card, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ExecuteOrder} named a genuinely gold order ({@code order.special()}) executed
     * off a planet where its owner doesn't control a strategic area ({@code RuleId.SPO_BW_037}'s
     * exemption), but his Special Order Pool already holds {@code poolSize} tokens against a
     * capacity of only {@code poolCapacity} ({@code RuleId.SPO_BW_035}: his built R&D modules).
     * His only legal follow-up is {@code Command.TakeEventCardOption}
     * ({@code RuleId.EXEC_BW_055}).
     */
    record SpecialOrderPoolExhausted(int poolSize, int poolCapacity, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.PlaceOrder} named {@code OrderType.STAR}, but the acting player's chosen
     * Leadership cards don't include one granting access to it (Mengsk's own Stage I card, <em>The
     * Sons Of Korhal</em>) — Finding G1's own "printed component count vs. resolved-card access"
     * split: {@code FactionSheetDef.specialOrderTokenCounts}'s {@code STAR} entry of {@code 1} is a
     * physical-component fact ("this token exists in the box for Mengsk"), not "this player
     * currently has access to it." No dedicated rule ID names the Star order's own placement gate;
     * cites {@code RuleId.SPO_BW_035}, the section introducing the pool this order's own capability
     * ultimately participates in.
     */
    record NoStarOrderTokenGranted(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildFreeWorker}/{@code BuildFreeTransport} was submitted by a player whose
     * play area holds no Make Do With Little (BW10.11). No dedicated rule ID names the card's own
     * grant; cites {@code RuleId.LEAD_BW_050}, the "Place in your play area" rule it rides on.
     */
    record NoFreeBuildGranted(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.BuildFreeWorker}/{@code BuildFreeTransport} was submitted after this Build
     * order's one free worker or transport (Make Do With Little, BW10.11) was already claimed
     * ({@code Frame.BuildFrame.freeBuildUsed}). Cites {@code RuleId.LEAD_BW_050} for the same reason
     * {@code NoFreeBuildGranted} does.
     */
    record FreeBuildAlreadyUsed(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.ExecuteOrder} named a {@code OrderType.STAR} order but left {@code
     * starEffectiveType} empty — a Star order's effective type ({@code BUILD}/{@code MOBILIZE}/
     * {@code RESEARCH}) is never fixed by the token itself and must be chosen at execution time
     * (docs/brood-war-plan.md §3 Decision D13). No dedicated rule ID names the Star order's own
     * execution-time choice; cites {@code RuleId.SPO_BW_035} for the same reason {@code
     * NoStarOrderTokenGranted} does.
     */
    record StarOrderTypeChoiceRequired(RuleId rule) implements Rejection {
    }

    /**
     * A module-gated command ({@code Command.UseDefensiveModule}, {@code RuleId.MOD_BW_120}) was
     * submitted by a player who hasn't built {@code type} at all ({@code Player.moduleCounts()}
     * absent or zero).
     */
    record ModuleNotOwned(ModuleType type, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseDefensiveModule} ({@code BTL-BW-065}) was submitted while {@code player}'s
     * own side, at the open {@code Frame.BattleFrame}'s currently awaited turn, is the attacker —
     * the Defensive module only ever triggers "when defending".
     */
    record DefensiveModuleDefenderOnly(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseDefensiveModule} was submitted a second time in the same battle — the
     * module has only one physical copy ({@code ModuleDef.componentCount} == 1), so {@code
     * Frame.BattleFrame.defensiveModuleUsed} already being {@code true} means this battle's own
     * one switch is already spent.
     */
    record DefensiveModuleAlreadyUsed(RuleId rule) implements Rejection {
    }

    /**
     * {@code DEF-BW-060}: {@code Command.UseGuardToken}/{@code UseEventCardStartOfBattleAbility}
     * (Flawless Defense Plan) would grant the acting side a second nonzero health bonus this
     * battle — a guard token combined with a second guard token or with Flawless Defense Plan, in
     * either order. Checked against both {@code Frame.BattleFrame.guardTokenHealthBonus} and
     * {@code battleWideBonus}'s own {@code healthBonus} (see {@code
     * engine.reduce.decider.BattleAbilityDecider#hasActiveHealthBonus}).
     */
    record HealthBonusAlreadyGranted(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseDefensiveModule} named a {@code unit} that's present in the contested area
     * but currently neither a front-line unit nor an assigned supporting one ({@code
     * engine.query.BattleQuery#positionOf} empty) — {@code MOD-BW-120}'s own "front-line or
     * support units" pool excludes a still-unassigned unit.
     */
    record UnitNotFrontLineOrSupport(UnitId unit, RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseDefensiveModule} named two units supporting the same skirmish (or the same
     * unit twice), so switching them would change nothing. A skirmish's front-line unit and its own
     * supporting unit may switch.
     */
    record DefensiveModuleUnitsMustDifferSkirmishes(RuleId rule) implements Rejection {
    }

    /**
     * {@code Command.UseDefensiveModule} would switch {@code unit} into a skirmish's front-line,
     * but that skirmish's own opposing front-line unit lacks the printed capability to target it
     * ({@code engine.rules.CombatValueRules#canTarget}, {@code BTL-BW-065}'s own restriction).
     */
    record DefensiveModuleTargetIneligible(UnitId unit, RuleId rule) implements Rejection {
    }

    /**
     * ({@code LEAD-BW-050}, BW11: Subtle Influence) an opponent's armed card caps the placing
     * player at {@code cap} order token(s) on {@code planet} for this Planning Phase, and he has
     * already placed that many there.
     */
    record OpponentOrderCapReached(PlanetId planet, int cap, RuleId rule) implements Rejection {
    }

    /**
     * ({@code LEAD-BW-050}, BW11: Deathblow) {@code Command.ExecuteOrder} asked to execute a
     * non-Star order as another type ({@code starEffectiveType}) without an armed card granting
     * exactly that type, or without also treating it as special ({@code starTreatAsSpecial}) —
     * the grant is "as if it were a special (gold) order", never a plain retype.
     */
    record OrderTypeOverrideNotGranted(OrderId order, RuleId rule) implements Rejection {
    }

    /** ({@code VAR-BG-080}) a teammate controls this area or has units in it: it may not be attacked or entered. */
    record AreaHeldByTeammate(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /**
     * ({@code VAR-BW-170}) {@code order}'s token cannot be given up to execute it: the game is not
     * played with Disposable Special Orders, or the token would not go to the Special Order Pool
     * anyway (an ordinary order, or one executed on a planet with a controlled strategic area).
     */
    record SpecialOrderTokenNotRemovable(OrderId order, RuleId rule) implements Rejection {
    }

    /** The starting forces to place come with a transport ({@code expected}) or without one, and the command said otherwise. */
    record StartingTransportMismatch(boolean expected, RuleId rule) implements Rejection {
    }

    /** {@code RuleId.SCEN_BW_020}: {@code faction} is not in the scenario being played. */
    record FactionNotInScenario(Faction faction, RuleId rule) implements Rejection {
    }

    /**
     * {@code RuleId.SCEN_BW_080}: {@code unit} cannot pick up {@code item} — it is carried already,
     * lies somewhere else or in an area {@code unit}'s player does not control, or {@code unit} carries
     * another item or may not carry this one.
     */
    record ScenarioItemOutOfReach(ScenarioItem item, UnitId unit, RuleId rule) implements Rejection {
    }

    /** {@code RuleId.SCEN_BW_460}: the way into this area leads through one its mover does not control. */
    record BridgeClosed(PlanetId planet, int areaIndex, RuleId rule) implements Rejection {
    }

    /** The scenario's special rules forbid it ({@code RuleId.SCEN_BW_530}…{@code 570}). */
    record ForbiddenInScenario(RuleId rule) implements Rejection {
    }

    /** {@code RuleId.SCEN_BW_440}: no Bunker can be taken now, or {@code card} is not one in the deck or discard pile. */
    record BunkerNotRepairable(CardId card, RuleId rule) implements Rejection {
    }

    /** {@code player} can't give up: he has already, was eliminated, or has no seat ({@code RuleId.WIN_BG_100}). */
    record NotInTheGame(PlayerId player, RuleId rule) implements Rejection {
    }

    /** {@code player} has no move he may still undo ({@code RuleId.VAR_BG_150}). */
    record NothingToUndo(PlayerId player, RuleId rule) implements Rejection {
    }

    /**
     * {@code player}'s faction choice can't be moved: the rule isn't in play, he has no seat or a faction
     * already, or he chooses when he should anyway ({@code RuleId.VAR_BG_160}).
     */
    record FactionChoiceNotMovable(PlayerId player, RuleId rule) implements Rejection {
    }
}
