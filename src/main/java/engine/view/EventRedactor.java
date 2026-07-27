package engine.view;

import engine.event.Event;
import engine.state.PlayerId;
import java.util.Optional;
import org.pcollections.HashTreePSet;

/**
 * Redacts an {@link Event} for {@code viewer} (docs/architecture.md §6) — the same "who can see what"
 * mechanism {@link PlayerView} uses for bootstrap/reconnect, so the two channels can never drift
 * apart. {@code viewer} was threaded through from M3 onward for exactly this eventual first real
 * consumer: M5.5's {@code Event.EventCardsRevealedToOwner} (Regrouping Step 8's private read,
 * {@code REGR-BG-140}) is the first event whose redaction genuinely depends on who's asking — full
 * card identities for {@code viewer} when he is the event's own {@code player}, empty otherwise.
 * {@code OrderPlaced} doesn't need it —
 * {@code PLAN-BG-060} hides a face-down order's type from every viewer uniformly, including its
 * own owner (docs/architecture.md §6). {@code OrderRevealed}/{@code OrderReturned} don't need it
 * either — {@code EXEC-BG-030} reveals the order fully for every viewer. Nor does {@code
 * ExecutionPhaseBegan}/{@code ExecutionTurnAdvanced} — whose turn it is is always public. {@code
 * EventCardDrawn} doesn't need it either — {@code EXEC-BG-060} hides the drawn card from every
 * viewer uniformly, including the drawer himself, the same "hidden from its own owner too"
 * treatment {@code OrderPlaced} gets. Nor do {@code BuildingStarted}/{@code BuildStepAdvanced} —
 * {@code BLD-BG-020}/{@code BLD-BG-030} make committing to a Build order and its sub-step cursor
 * fully public for every viewer, same as the order's own reveal. Nor do any of M4.5's construction
 * events ({@code WorkersBuilt}/{@code TransportBuilt}/{@code UnitBuilt}/{@code BaseBuilt}/{@code
 * BuildingPurchased}/{@code ModulePurchased}) — {@code RES-BG-*} worker-to-Resource-card payment
 * has no hidden component, so every field, including the per-card payment outcome, is public. Nor
 * do M4.6's destroy events ({@code UnitDestroyed}/{@code BaseDestroyed}/{@code
 * TransportDestroyed}) — {@code UNIT-BG-070} voluntary destruction is a physical token leaving the
 * board, visible to every viewer uniformly. Nor do M5.2's {@code RegroupingPhaseBegan}/{@code
 * RegroupingStepAdvanced} — a phase transition and its step cursor are always public, the same
 * treatment {@code ExecutionPhaseBegan}/{@code BuildStepAdvanced} already get. Nor do M5.3's {@code
 * ResourceCardLost}/{@code ResourceCardGained}/{@code WorkersRetrieved} — a Resource card changing
 * hands and workers returning to a pool are both physically visible on the board, the same
 * treatment the destroy events above get. Nor do M5.4's {@code ConquestPointsGained}/{@code
 * GameEnded} — conquest points and how/who a game ends are both always public. Nor do M5.6's
 * {@code HandLimitExceeded}/{@code CombatCardsDiscarded}/{@code HandLimitSatisfied}/{@code
 * FirstPlayerPassed}/{@code PlanningPhaseBegan} — a hand limit, a Combat card moving to a discard
 * pile, the first-player token passing, and a new round's Planning Phase beginning are all always
 * public, the same treatment every other physically-visible or phase-transition event above gets.
 * Nor does M5.7's {@code PlayerEliminated} — having no bases or units left is a board fact every
 * viewer can already see for himself. Nor does M6.2's {@code SetupStepAdvanced} — a step cursor
 * advancing is always public, the same treatment {@code RegroupingStepAdvanced} already gets. Nor
 * do M6.3's {@code FirstPlayerDetermined}/{@code FactionChosen} — who goes first and who claimed
 * which faction are both open, physical acts at the table. Nor do M6.5's {@code PlanetPlaced}/
 * {@code NavigationRouteCreated}/{@code BaseDecisionPending}/{@code BasePlaced}/{@code
 * BasePlacementDeclined} — placing a planet tile, a route appearing on the table, whose turn it is
 * to decide on a base, and founding or declining a base (with its automatic Resource-card claim)
 * are all open, physical acts, the same treatment every other physically-visible Setup event
 * above gets. Nor do M6.6's {@code ZAxisRoutePlacementBegan}/{@code ZAxisRouteCreated}/{@code
 * ZAxisRouteUnplaceable} — whose turn it is, a route appearing on the table, and an empty-handed
 * turn are all equally open and physically visible, the same treatment M6.5's own turn-cursor and
 * route events already get. Nor does M6.7's {@code StartingForcesPlaced} — starting units and a
 * transport taking the field, and workers joining a pool, are all open, physical acts at the
 * table, the same treatment every other physically-visible Setup event above gets. {@code
 * EventDeckAssembled} is the first
 * event that genuinely does need nonzero-but-partial redaction: its full {@code deckOrder} (and
 * the {@code Rng} draw that produced it) must never reach a client at all — unlike {@code
 * EventCardDrawn}'s single opaque card, exposing an entire deck's future order would let any
 * viewer predict every subsequent Event-card draw for the rest of the game — so only its size
 * survives redaction, dropped uniformly for every viewer. M6.4's {@code PlanetsDrawn} gets the same
 * partial treatment for a different reason — {@code hands} is fully public ({@code GAL-BG-010}
 * has every player reveal his draw), but {@code areaCounts} (catalog data, not a game fact) and
 * {@code rng} still don't belong on the wire, the same "drop what a client already has or must
 * never predict from" reasoning {@code EventDeckAssembled} already established. M6.8's {@code
 * FactionDecksSplit}/{@code StartingHandDrawn} originally gave {@code technologyDeck}/{@code
 * combatCardDrawPile} the same private-reveal redaction {@code EventCardsRevealedToOwner} does; a
 * post-M8.7 fix supersedes that for both face-down piles specifically (a player's freshly-drawn
 * {@code hand} keeps the private-reveal treatment): identity is never exposed for either pile, to
 * any viewer including the event's own {@code player}, and {@code technologyDeckSize}/{@code
 * combatCardDrawPileSize} carry the opaque count replacement instead, public to every viewer
 * uniformly — see {@code PlayerView}'s own Javadoc for the full rationale. Nor does M7.1's {@code
 * MobilizationStarted}/{@code UnitMoved} — committing to a Mobilize order and a unit's new
 * location are both open, physical acts at the table, the same treatment {@code BuildingStarted}/
 * M4.6's destroy events already get. Nor does M8.2's {@code OrderTokenPlacedInBattle}/{@code
 * BattleStepAdvanced}/{@code BattleShortCircuited} (replacing M7.3's now-deleted {@code
 * BattleStarted}/{@code BattleStubResolved}, same treatment) — a battle's order-token placement,
 * step advances, and its (still-placeholder) outcome are just as open and physically visible as
 * every other board event above; the destruction events it brackets already reuse M4.6's own
 * fully-public redaction verbatim. {@code CombatCardsDrawn} gets the same {@code hand}/{@code
 * combatCardDrawPileSize} treatment {@code FactionDecksSplit}/{@code StartingHandDrawn} do, but —
 * unlike either — also carries a genuinely public field of its own, {@code discardPile} (face-up,
 * {@code BTL-BG-230}), which survives verbatim for every viewer. Nor
 * does M8.3's {@code SkirmishPaired}/{@code SkirmishUnpaired}/{@code BattleSideAwaited}/{@code
 * SupportAssigned}/{@code SupportUnassigned} — front-line pairings, whose turn it is to assign
 * support, and support assignments are all open, physical acts at the table, the same treatment
 * {@code OrderTokenPlacedInBattle}/{@code BattleStepAdvanced} already get. M8.4's {@code
 * StandardCardPlaced}/{@code ReinforcementCardPlaced}/{@code CombatCardUnplaced}/{@code
 * CombatCardPlacedFromDeck} are this milestone's first genuinely hidden battle facts: each
 * carries a card identity that survives redaction only for the viewer who is the event's own
 * {@code player}, the same private-reveal treatment {@code CombatCardsDrawn}'s own {@code hand}
 * gets, until {@code BTL-BG-150} reveals it (M8.5). {@code CombatCardPlacedFromDeck}'s own {@code
 * discardPile} stays verbatim for every viewer regardless, being face-up and physically public
 * ({@code BTL-BG-230}) — any reinforcement {@code BTL-BG-120}'s cascade discarded along the way.
 * M8.5's own {@code SkirmishCardsRevealed}/{@code SkirmishTargetChoiceAwaited}/{@code
 * SkirmishResolved} are all public again — {@code BTL-BG-150} is the "flip face-up" moment that
 * ends Step 6's hidden window, and every Step 7 fact after it (final values, who still owes a
 * {@code GVF-BG-040} target choice, a skirmish closing out) is an open, physical act. M8.6's own
 * {@code BattleOutcomeDetermined}/{@code RetreatPending}/{@code BattleConcluded} (replacing the
 * deleted {@code BattleShortCircuited}) are all public too — a battle's classified outcome, whose
 * turn it is to retreat, and the battle concluding are each just as open and physically visible
 * as every other board event above. M9.3's own {@code CombatCardCanceled}/{@code
 * CancelReplacementAwaited}/{@code CancelReplacementFulfilled}/{@code
 * EndOfDestroyUnitsCasualtyAwaited} are public too — {@code BTL-BG-150}'s reveal has already
 * happened by the moment any of these fire, so a canceled card's identity and whose turn it is to
 * replace or supply a forced casualty are all open, physical facts, same as Step 7's other events.
 * M9.7's own {@code SplashTriggerCredited}/{@code ExtraCasualtiesScheduled}/{@code
 * SplashCasualtyResolved} are public too, the same reasoning — every one of them fires strictly
 * after {@code BTL-BG-150}'s own reveal. M10.2's own {@code ResearchStarted}/{@code
 * ResearchStepAdvanced} are public too, the same treatment {@code MobilizationStarted}/{@code
 * BuildStepAdvanced} already get. {@code TechnologyPurchased} is the one M10.2 exception:
 * {@code RCH-BG-060}'s own "must be announced to the other players" makes the purchased cards'
 * identities public for every viewer, unlike an ordinary hand draw — only the remaining Technology
 * deck and reshuffled Combat draw pile still redact to opaque counts, the same {@code
 * CombatCardsDrawn} treatment. M11.1's own {@code StandardCardPlaced}/{@code
 * ReinforcementCardPlaced}/{@code CombatCardPlacedFromDeck} still hide {@code card} by default, but
 * {@code decide} can now compute {@code faceUp = true} for a side under Advanced Reconnaissance's
 * own printed constraint (a card played by a start-of-battle Event card), revealing it to every
 * viewer immediately rather than only {@code player} — the same "decide computes the fact, the
 * event carries it" seam every other redaction decision in this class already relies on.
 */
public final class EventRedactor {

    private EventRedactor() {
    }

    public static RedactedEvent redact(Event event, PlayerId viewer) {
        return switch (event) {
            case Event.OrderPlaced placed -> new RedactedEvent.OrderPlaced(
                    placed.id().owner(), placed.planet());
            case Event.ExecutionPhaseBegan began -> new RedactedEvent.ExecutionPhaseBegan(
                    began.firstPlayer());
            case Event.OrderRevealed revealed -> new RedactedEvent.OrderRevealed(
                    revealed.order().owner(), revealed.order().type(), revealed.planet(), revealed.order().special());
            case Event.OrderReturned returned -> new RedactedEvent.OrderReturned(
                    returned.order().owner(), returned.planet());
            case Event.ExecutionTurnAdvanced advanced -> new RedactedEvent.ExecutionTurnAdvanced(
                    advanced.next());
            case Event.EventCardDrawn drawn -> new RedactedEvent.EventCardDrawn(drawn.player());
            case Event.BuildingStarted started -> new RedactedEvent.BuildingStarted(
                    started.order().owner(), started.planet(), started.step());
            case Event.BuildStepAdvanced advanced -> new RedactedEvent.BuildStepAdvanced(
                    advanced.order().owner(), advanced.step());
            case Event.WorkersBuilt built -> new RedactedEvent.WorkersBuilt(
                    built.order().owner(), built.count(), built.payments());
            case Event.TransportBuilt built -> new RedactedEvent.TransportBuilt(
                    built.order().owner(), built.transport(), built.route(), built.payments());
            case Event.UnitBuilt built -> new RedactedEvent.UnitBuilt(
                    built.order().owner(), built.unit(), built.planet(), built.areaIndex(),
                    built.unitsBuiltThisOrder(), built.payments());
            case Event.BaseBuilt built -> new RedactedEvent.BaseBuilt(
                    built.order().owner(), built.base(), built.planet(), built.areaIndex(), built.payments());
            case Event.BuildingPurchased purchased -> new RedactedEvent.BuildingPurchased(
                    purchased.order().owner(), purchased.building(), purchased.track(), purchased.level(),
                    purchased.payments());
            case Event.ModulePurchased purchased -> new RedactedEvent.ModulePurchased(
                    purchased.order().owner(), purchased.module(), purchased.payments());
            case Event.ResearchStarted started -> new RedactedEvent.ResearchStarted(
                    started.order().owner(), started.planet());
            case Event.ResearchStepAdvanced advanced -> new RedactedEvent.ResearchStepAdvanced(
                    advanced.order().owner(), advanced.step());
            case Event.TechnologyPurchased purchased -> new RedactedEvent.TechnologyPurchased(
                    purchased.player(), purchased.techName(), purchased.cardsGained(), purchased.destination(),
                    purchased.technologyDeck().size(), purchased.combatCardDrawPile().size(),
                    purchased.discardPile(), purchased.playAreaTechnologies(), purchased.payments());
            case Event.TechnologyCardMovedToHand moved -> new RedactedEvent.TechnologyCardMovedToHand(
                    moved.player(),
                    moved.player().equals(viewer) ? moved.hand() : HashTreePSet.empty(),
                    moved.combatCardDrawPile().size());
            case Event.UnitDestroyed destroyed -> new RedactedEvent.UnitDestroyed(
                    destroyed.player(), destroyed.unit());
            case Event.BaseDestroyed destroyed -> new RedactedEvent.BaseDestroyed(
                    destroyed.player(), destroyed.base());
            case Event.TransportDestroyed destroyed -> new RedactedEvent.TransportDestroyed(
                    destroyed.player(), destroyed.transport());
            case Event.RegroupingPhaseBegan began -> new RedactedEvent.RegroupingPhaseBegan(
                    began.pendingStrategyChoices());
            case Event.RegroupingStepAdvanced advanced -> new RedactedEvent.RegroupingStepAdvanced(
                    advanced.step());
            case Event.ResourceCardLost lost -> new RedactedEvent.ResourceCardLost(lost.player(), lost.card());
            case Event.ResourceCardGained gained -> new RedactedEvent.ResourceCardGained(gained.player(), gained.card());
            case Event.WorkersRetrieved retrieved -> new RedactedEvent.WorkersRetrieved(retrieved.player());
            case Event.ConquestPointsGained gained -> new RedactedEvent.ConquestPointsGained(
                    gained.player(), gained.amount());
            case Event.GameEnded ended -> new RedactedEvent.GameEnded(ended.kind(), ended.winners());
            case Event.EventCardsRevealedToOwner revealed -> new RedactedEvent.EventCardsRevealedToOwner(
                    revealed.player(), revealed.player().equals(viewer) ? revealed.cards() : HashTreePSet.empty());
            case Event.EventCardExecuted executed -> new RedactedEvent.EventCardExecuted(
                    executed.player(), executed.card(), executed.resultLocation());
            case Event.UnitsGrantedByEventCard granted -> new RedactedEvent.UnitsGrantedByEventCard(
                    granted.player(), granted.card(), granted.units(), granted.planet(), granted.areaIndex());
            case Event.TransportsGrantedByEventCard granted -> new RedactedEvent.TransportsGrantedByEventCard(
                    granted.player(), granted.card(), granted.transportRoutes());
            case Event.StrategyCardSuperseded superseded -> new RedactedEvent.StrategyCardSuperseded(
                    superseded.player(), superseded.superseded());
            case Event.AreasDepletedByEventCard depleted -> new RedactedEvent.AreasDepletedByEventCard(
                    depleted.player(), depleted.card(), depleted.depletions());
            case Event.WorkersGrantedByEventCard granted -> new RedactedEvent.WorkersGrantedByEventCard(
                    granted.player(), granted.card(), granted.workers());
            case Event.AreaUndepletedByEventCard undepleted -> new RedactedEvent.AreaUndepletedByEventCard(
                    undepleted.player(), undepleted.card(), undepleted.area());
            case Event.TransportsRelocatedByEventCard relocated -> new RedactedEvent.TransportsRelocatedByEventCard(
                    relocated.player(), relocated.card(), relocated.newRoutes());
            case Event.NavigationRouteEndpointsSwapped swapped -> new RedactedEvent.NavigationRouteEndpointsSwapped(
                    swapped.player(), swapped.card(), swapped.routeA(), swapped.routeAMajorEnd(),
                    swapped.newRouteAEndpoint(), swapped.routeB(), swapped.routeBMajorEnd(), swapped.newRouteBEndpoint());
            case Event.IndustrialStrategyUsed used -> new RedactedEvent.IndustrialStrategyUsed(
                    used.player(), used.card(), used.payment());
            case Event.CombatCardsRecoveredByStrategy recovered -> new RedactedEvent.CombatCardsRecoveredByStrategy(
                    recovered.player(), recovered.card(), recovered.cards());
            case Event.BuildingGrantedByEventCard granted -> new RedactedEvent.BuildingGrantedByEventCard(
                    granted.player(), granted.card(), granted.building(), granted.track(), granted.level(),
                    granted.payments());
            case Event.ModuleGrantedByEventCard granted -> new RedactedEvent.ModuleGrantedByEventCard(
                    granted.player(), granted.card(), granted.module(), granted.payments());
            case Event.TechnologyGrantedByEventCard granted -> new RedactedEvent.TechnologyGrantedByEventCard(
                    granted.player(), granted.card(), granted.techName(), granted.cardsGained(), granted.destination(),
                    granted.technologyDeck().size(), granted.combatCardDrawPile().size(),
                    granted.discardPile(), granted.playAreaTechnologies(), granted.payments());
            case Event.TechnologyCardMovedToHandByEventCard moved -> new RedactedEvent.TechnologyCardMovedToHandByEventCard(
                    moved.player(), moved.card(),
                    moved.player().equals(viewer) ? moved.hand() : HashTreePSet.empty(),
                    moved.combatCardDrawPile().size());
            case Event.StrategyChoiceResolved resolved -> new RedactedEvent.StrategyChoiceResolved(resolved.player());
            case Event.EventCardsDiscardedUnexecuted discarded -> new RedactedEvent.EventCardsDiscardedUnexecuted(
                    discarded.player(), discarded.cards());
            case Event.HandLimitExceeded exceeded -> new RedactedEvent.HandLimitExceeded(exceeded.player());
            case Event.CombatCardsDiscarded discarded -> new RedactedEvent.CombatCardsDiscarded(
                    discarded.player(), discarded.cards());
            case Event.HandLimitSatisfied satisfied -> new RedactedEvent.HandLimitSatisfied(satisfied.player());
            case Event.FirstPlayerPassed passed -> new RedactedEvent.FirstPlayerPassed(passed.next());
            case Event.PlanningPhaseBegan began -> new RedactedEvent.PlanningPhaseBegan(
                    began.firstPlayer(), began.pending(), began.pendingPreemptiveActionChoices());
            case Event.PlanningPhaseCloseChoicesOpened opened -> new RedactedEvent.PlanningPhaseCloseChoicesOpened(
                    opened.pendingUnexpectedActionChoices());
            case Event.PreemptiveActionUsed used -> new RedactedEvent.PreemptiveActionUsed(
                    used.player(), used.card(), used.planet());
            case Event.PreemptiveActionDeclined declined ->
                    new RedactedEvent.PreemptiveActionDeclined(declined.player());
            case Event.UnexpectedActionUsed used -> new RedactedEvent.UnexpectedActionUsed(
                    used.player(), used.card(), used.planet());
            case Event.UnexpectedActionDeclined declined ->
                    new RedactedEvent.UnexpectedActionDeclined(declined.player());
            case Event.DoubleTimeUsed used -> new RedactedEvent.DoubleTimeUsed(
                    used.player(), used.card(), used.order());
            case Event.EventCardDiscardedBySaboteur discarded -> new RedactedEvent.EventCardDiscardedBySaboteur(
                    discarded.actor(), discarded.targetOwner(), discarded.target());
            case Event.EventCardShuffledBackIntoDeck shuffled -> new RedactedEvent.EventCardShuffledBackIntoDeck(
                    shuffled.player(), shuffled.card(), shuffled.eventDeck().size());
            case Event.PlayerEliminated eliminated -> new RedactedEvent.PlayerEliminated(eliminated.player());
            case Event.SetupStepAdvanced advanced -> new RedactedEvent.SetupStepAdvanced(advanced.step());
            case Event.FirstPlayerDetermined determined -> new RedactedEvent.FirstPlayerDetermined(
                    determined.player());
            case Event.FactionChosen chosen -> new RedactedEvent.FactionChosen(chosen.player(), chosen.faction());
            case Event.EventDeckAssembled assembled -> new RedactedEvent.EventDeckAssembled(
                    assembled.deckOrder().size());
            case Event.PlanetsDrawn drawn -> new RedactedEvent.PlanetsDrawn(drawn.hands());
            case Event.PlanetPlaced placed -> new RedactedEvent.PlanetPlaced(
                    placed.player(), placed.planet());
            case Event.NavigationRouteCreated created -> new RedactedEvent.NavigationRouteCreated(
                    created.route(), created.a(), created.b());
            case Event.BaseDecisionPending pending -> new RedactedEvent.BaseDecisionPending(
                    pending.player(), pending.planet());
            case Event.BasePlaced placed -> new RedactedEvent.BasePlaced(
                    placed.player(), placed.base(), placed.planet(), placed.areaIndex(), placed.claimedResourceCards());
            case Event.BasePlacementDeclined declined -> new RedactedEvent.BasePlacementDeclined(
                    declined.player(), declined.planet());
            case Event.ZAxisRoutePlacementBegan began -> new RedactedEvent.ZAxisRoutePlacementBegan(began.pending());
            case Event.ZAxisRouteCreated created -> new RedactedEvent.ZAxisRouteCreated(
                    created.route(), created.majorEnd(), created.minorEnd(), created.player());
            case Event.ZAxisRouteUnplaceable unplaceable ->
                    new RedactedEvent.ZAxisRouteUnplaceable(unplaceable.player());
            case Event.StartingForcesPlaced placed -> new RedactedEvent.StartingForcesPlaced(
                    placed.player(), placed.planet(), placed.unitAreas(), placed.transport(), placed.route(),
                    placed.workersGranted());
            case Event.FactionDecksSplit split -> new RedactedEvent.FactionDecksSplit(
                    split.player(), split.technologyDeck().size(), split.combatCardDrawPile().size());
            case Event.StartingHandDrawn drawn -> new RedactedEvent.StartingHandDrawn(
                    drawn.player(),
                    drawn.player().equals(viewer) ? drawn.hand() : HashTreePSet.empty(),
                    drawn.combatCardDrawPile().size());
            case Event.MobilizationStarted started -> new RedactedEvent.MobilizationStarted(
                    started.order().owner(), started.planet());
            case Event.UnitMoved moved -> new RedactedEvent.UnitMoved(moved.unit(), moved.planet(), moved.areaIndex());
            case Event.BaseMoved moved -> new RedactedEvent.BaseMoved(moved.base(), moved.planet(), moved.areaIndex());
            case Event.OrderTokenPlacedInBattle started -> new RedactedEvent.OrderTokenPlacedInBattle(
                    started.planet(), started.areaIndex(), started.attacker(), started.defender());
            case Event.BattleStepAdvanced advanced -> new RedactedEvent.BattleStepAdvanced(advanced.step());
            case Event.CombatCardsDrawn drawn -> new RedactedEvent.CombatCardsDrawn(
                    drawn.player(),
                    drawn.player().equals(viewer) ? drawn.hand() : HashTreePSet.empty(),
                    drawn.combatCardDrawPile().size(),
                    drawn.discardPile());
            case Event.BattleOutcomeDetermined determined ->
                    new RedactedEvent.BattleOutcomeDetermined(determined.outcome());
            case Event.RetreatPending pending -> new RedactedEvent.RetreatPending(
                    pending.side(), pending.requiredCount());
            case Event.BattleConcluded concluded -> new RedactedEvent.BattleConcluded(
                    concluded.planet(), concluded.areaIndex(), concluded.attacker(), concluded.defender());
            case Event.SkirmishPaired paired -> new RedactedEvent.SkirmishPaired(
                    paired.attackerUnit(), paired.defenderUnit());
            case Event.SkirmishUnpaired unpaired -> new RedactedEvent.SkirmishUnpaired(unpaired.skirmishIndex());
            case Event.BattleSideAwaited awaited -> new RedactedEvent.BattleSideAwaited(awaited.side());
            case Event.BattleWideDetectorGranted granted -> new RedactedEvent.BattleWideDetectorGranted(
                    granted.side(), granted.payment());
            case Event.EventCardDiscardedFromPlayArea discarded -> new RedactedEvent.EventCardDiscardedFromPlayArea(
                    discarded.player(), discarded.card());
            case Event.BattleWideBonusGranted granted -> new RedactedEvent.BattleWideBonusGranted(
                    granted.side(), granted.card(), granted.bonus());
            case Event.CardPlayConstraintImposed imposed -> new RedactedEvent.CardPlayConstraintImposed(
                    imposed.constrainedSide(), imposed.card());
            case Event.PlayAreaTechnologyReturnedToDeck returned -> new RedactedEvent.PlayAreaTechnologyReturnedToDeck(
                    returned.player(), returned.card());
            case Event.WorkerDestroyed destroyed -> new RedactedEvent.WorkerDestroyed(destroyed.player());
            case Event.WorkerMovedToUnavailablePool moved -> new RedactedEvent.WorkerMovedToUnavailablePool(
                    moved.player(), moved.skirmishIndex());
            case Event.RecallUsed used -> new RedactedEvent.RecallUsed();
            case Event.SupportAssigned assigned -> new RedactedEvent.SupportAssigned(
                    assigned.supportingUnit(), assigned.skirmishIndex());
            case Event.SupportUnassigned unassigned -> new RedactedEvent.SupportUnassigned(
                    unassigned.supportingUnit(), unassigned.skirmishIndex());
            case Event.StandardCardPlaced placed -> new RedactedEvent.StandardCardPlaced(
                    placed.player(), placed.side(), placed.skirmishIndex(),
                    placed.player().equals(viewer) || placed.faceUp() ? Optional.of(placed.card()) : Optional.empty(),
                    placed.faceUp());
            case Event.ReinforcementCardPlaced placed -> new RedactedEvent.ReinforcementCardPlaced(
                    placed.player(), placed.side(), placed.skirmishIndex(),
                    placed.player().equals(viewer) || placed.faceUp() ? Optional.of(placed.card()) : Optional.empty(),
                    placed.faceUp());
            case Event.CombatCardUnplaced unplaced -> new RedactedEvent.CombatCardUnplaced(
                    unplaced.player(), unplaced.side(), unplaced.skirmishIndex(), unplaced.slot(),
                    unplaced.player().equals(viewer) ? Optional.of(unplaced.card()) : Optional.empty());
            case Event.CombatCardPlacedFromDeck placed -> new RedactedEvent.CombatCardPlacedFromDeck(
                    placed.player(), placed.side(), placed.skirmishIndex(),
                    placed.faceUp() ? Optional.of(placed.standardCard()) : Optional.empty(),
                    placed.combatCardDrawPile().size(), placed.discardPile());
            case Event.AdaptiveStrategyCardsDrawn drawn -> new RedactedEvent.AdaptiveStrategyCardsDrawn(
                    drawn.player(), drawn.side(), drawn.skirmishIndex(), drawn.card(),
                    drawn.player().equals(viewer) ? Optional.of(drawn.candidateA()) : Optional.empty(),
                    drawn.player().equals(viewer) ? Optional.of(drawn.candidateB()) : Optional.empty(),
                    drawn.combatCardDrawPile().size(), drawn.discardPile());
            case Event.AdaptiveStrategyCardChosen chosen -> new RedactedEvent.AdaptiveStrategyCardChosen(
                    chosen.player(), chosen.side(), chosen.skirmishIndex(),
                    chosen.player().equals(viewer) || chosen.faceUp() ? Optional.of(chosen.chosen()) : Optional.empty(),
                    Optional.of(chosen.discarded()), chosen.faceUp());
            case Event.SkirmishCardsRevealed revealed -> new RedactedEvent.SkirmishCardsRevealed(
                    revealed.skirmishIndex(), toRedactedSideResult(revealed.attacker()),
                    toRedactedSideResult(revealed.defender()));
            case Event.SkirmishTargetChoiceAwaited awaited -> new RedactedEvent.SkirmishTargetChoiceAwaited(
                    awaited.skirmishIndex(), awaited.awaiting());
            case Event.SkirmishResolved resolved -> new RedactedEvent.SkirmishResolved(
                    resolved.skirmishIndex(), resolved.returnedToTechnologyDeck(), resolved.triggeredSplash());
            case Event.CombatCardCanceled canceled -> new RedactedEvent.CombatCardCanceled(
                    canceled.skirmishIndex(), canceled.side(), canceled.slot(), canceled.card());
            case Event.CancelReplacementAwaited awaited -> new RedactedEvent.CancelReplacementAwaited(
                    awaited.skirmishIndex(), awaited.awaiting());
            case Event.CancelReplacementFulfilled fulfilled -> new RedactedEvent.CancelReplacementFulfilled(
                    fulfilled.skirmishIndex(), fulfilled.side());
            case Event.EndOfDestroyUnitsCasualtyAwaited awaited -> new RedactedEvent.EndOfDestroyUnitsCasualtyAwaited(
                    awaited.skirmishIndex(), awaited.abilityOwner());
            case Event.CloakWithdrawalAwaited awaited -> new RedactedEvent.CloakWithdrawalAwaited(
                    awaited.skirmishIndex(), awaited.side(), awaited.unit());
            case Event.CloakWithdrawalResolved resolved -> new RedactedEvent.CloakWithdrawalResolved(
                    resolved.skirmishIndex(), resolved.side());
            case Event.SplashTriggerCredited credited -> new RedactedEvent.SplashTriggerCredited(
                    credited.skirmishIndex(), credited.side());
            case Event.ExtraCasualtiesScheduled scheduled -> new RedactedEvent.ExtraCasualtiesScheduled(
                    scheduled.side(), scheduled.count());
            case Event.SplashCasualtyResolved resolved -> new RedactedEvent.SplashCasualtyResolved(
                    resolved.resolved(), resolved.returnedToTechnologyDeck());
        };
    }

    /** {@code BTL-BG-150} (M8.5): {@code Event.SkirmishCardsRevealed.SideResult} carried verbatim — public to every viewer. */
    private static RedactedEvent.SkirmishCardsRevealed.SideResult toRedactedSideResult(
            Event.SkirmishCardsRevealed.SideResult result) {
        return new RedactedEvent.SkirmishCardsRevealed.SideResult(
                result.standard(), result.reinforcement(), result.reinforcementEligible(), result.majorUsed(),
                result.finalAttack(), result.finalHealth());
    }
}
