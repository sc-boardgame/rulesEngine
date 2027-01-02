package engine.reduce.applier;

import engine.event.Event;
import engine.state.CardId;
import engine.state.Depletion;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.NavigationRoute;
import engine.state.PendingLeadershipChoice;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Regrouping Phase state transitions ({@code REGR-BG-*}):
 * phase begin/step advance, cascade/discard, and conquest points/game end.
 */
final class RegroupingApplier {

    private RegroupingApplier() {
    }

    /**
     * {@code RuleId.REGR_BG_010}: replaces the top-of-stack with a fresh {@code RegroupingFrame}.
     */
    static GameState applyRegroupingPhaseBegan(GameState state, Event.RegroupingPhaseBegan event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame regroupingFrame = new Frame.RegroupingFrame(
                RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                HashTreePSet.from(event.pendingStrategyChoices()))
                .withPendingResourceTokenChoices(HashTreePSet.from(event.pendingResourceTokenChoices()));
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, regroupingFrame) : stack.with(0, regroupingFrame);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Replaces the open {@code Frame.RegroupingFrame}'s {@code step} with {@code event.step()}
     * ({@code RuleId.REGR_BG_010}) — mirrors {@code BuildApplier#applyBuildStepAdvanced}'s shape;
     * {@code decide} already computed the next step, so this is a mechanical install, never a
     * re-derivation. Only {@code owesDiscard} resets to empty (it's Step 9-only and repopulated
     * from scratch there, {@code RegroupingDecider#assessHandLimits}); every other pending-choice
     * roster carries over verbatim — BW10.1's own fix (a hero placement opened at Step 5's reveal
     * must survive the several step-advances between then and Step 9/10's own gate, the same way
     * {@code pendingResourceTokenChoices}/{@code pendingLeadershipChoice} need to but, before this
     * fix, silently didn't survive any step-advance either — this had gone uncaught only because
     * every other pending-* roster so far happens to open and drain within a single step).
     * {@code pendingInstallationDecision} (BW10.9, Cerebrate Doggath) is the same shape again —
     * opened at Step 5's own reveal, drained only much later by {@code Command.PlaceInstallation}.
     * BW11's {@code pendingFreeUnitPlacement}/{@code pendingPsiDisruptor} carry over the same way.
     * BW11's {@code leadershipCardsRevealedThisPhase} must likewise survive until Step 10 reads it
     * — {@code Frame.RegroupingFrame#withStep} carries every field but {@code owesDiscard}.
     */
    static GameState applyRegroupingStepAdvanced(GameState state, Event.RegroupingStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        Frame.RegroupingFrame current = (Frame.RegroupingFrame) stack.get(0);
        Frame.RegroupingFrame advanced = current.withStep(event.step());
        PVector<Frame> newStack = stack.with(0, advanced);
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.WIN_BG_100}: takes {@code event.player()} off every roster of the open {@code
     * RegroupingFrame}. A Psi-Disruptor whose planet is already chosen goes on without him.
     */
    static GameState applyRegroupingDecisionsDropped(GameState state, Event.RegroupingDecisionsDropped event) {
        PlayerId player = event.player();
        PVector<Frame> stack = state.flow().stack();
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) stack.get(0);
        Frame.RegroupingFrame without = frame
                .withOwesDiscard(frame.owesDiscard().minus(player))
                .withPendingStrategyChoices(frame.pendingStrategyChoices().minus(player))
                .withPendingLeadershipChoice(frame.pendingLeadershipChoice().flatMap(choice -> without(choice, player)))
                .withPendingResourceTokenChoices(frame.pendingResourceTokenChoices().minus(player))
                .withPendingUndepleteChoices(frame.pendingUndepleteChoices().minus(player))
                .withPendingWarpGateRelocationChoices(frame.pendingWarpGateRelocationChoices().minus(player))
                .withPendingHeroPlacements(frame.pendingHeroPlacements().minus(player))
                .withPendingFreeHeroResearch(frame.pendingFreeHeroResearch().minus(player))
                .withPendingHeroRespawn(frame.pendingHeroRespawn().minus(player))
                .withPendingCombatDeckSearch(frame.pendingCombatDeckSearch().minus(player))
                .withPendingInstallationDecision(
                        frame.pendingInstallationDecision().filter(pending -> !pending.player().equals(player)))
                .withPendingFreeUnitPlacement(
                        frame.pendingFreeUnitPlacement().filter(pending -> !pending.player().equals(player)))
                .withPendingPsiDisruptor(frame.pendingPsiDisruptor()
                        .filter(pending -> pending instanceof Frame.PendingPsiDisruptor.Retreating
                                || !pending.player().equals(player)))
                .withPendingLeadershipCardResolutions(frame.pendingLeadershipCardResolutions().minus(player))
                .withOwedResourceTokens(frame.owedResourceTokens().minus(player));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(
                flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.with(0, without)));
    }

    /** {@code choice} without {@code player}; empty once nobody is left in it. */
    private static Optional<PendingLeadershipChoice> without(PendingLeadershipChoice choice, PlayerId player) {
        PendingLeadershipChoice left = new PendingLeadershipChoice(
                choice.stage(), choice.committed().minus(player), choice.awaiting().minus(player),
                choice.deferred().minus(player), choice.resolutions().minus(player));
        return left.committed().isEmpty() && left.awaiting().isEmpty() && left.deferred().isEmpty()
                ? Optional.empty() : Optional.of(left);
    }

    /**
     * {@code RuleId.REGR_BG_040}/{@code RuleId.REGR_BG_050}: sets {@code event.card()}'s owner back
     * to empty (the card stays on the table — only full depletion, {@code RuleId.CORE_BG_130},
     * removes an entry outright) and discards ({@code RuleId.REGR_BG_060}) any workers {@code
     * event.player()} had working it — removed from {@code WorkerPool.working()} without moving
     * them anywhere, unlike Step 4's retrieval.
     */
    static GameState applyResourceCardLost(GameState state, Event.ResourceCardLost event) {
        ResourceCardId.AreaResourceCardId card = event.card();
        PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards =
                state.resourceCards().plus(card, new ResourceCard(card, Optional.empty()));
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool newPool = new WorkerPool(pool.available(), pool.unavailable(), pool.working().minus(card));
        PMap<PlayerId, Player> newPlayers =
                state.players().plus(event.player(), Applier.withWorkerPool(player, newPool));
        return Applier.withResourceCards(Applier.withPlayers(state, newPlayers), resourceCards);
    }

    /**
     * {@code RuleId.REGR_BG_070}/{@code RuleId.REGR_BG_080}: sets {@code event.card()}'s owner to
     * {@code event.player()}, creating the entry if none existed yet.
     */
    static GameState applyResourceCardGained(GameState state, Event.ResourceCardGained event) {
        ResourceCardId.AreaResourceCardId card = event.card();
        ResourceCard newCard = new ResourceCard(card, Optional.of(event.player()));
        return Applier.withResourceCards(state, state.resourceCards().plus(card, newCard));
    }

    /**
     * {@code RuleId.REGR_BG_100}: moves {@code event.player()}'s {@code WorkerPool.unavailable()}
     * plus every {@code WorkerPool.working()} count into {@code WorkerPool.available()}, clearing
     * both — an unconditional, purely mechanical move; {@code decide} only ever emits this event for
     * a player who actually has something to retrieve, but the fold itself doesn't need to check.
     */
    static GameState applyWorkersRetrieved(GameState state, Event.WorkersRetrieved event) {
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        int retrieved = pool.unavailable();
        for (int count : pool.working().values()) {
            retrieved += count;
        }
        WorkerPool newPool = new WorkerPool(pool.available() + retrieved, 0, HashTreePMap.empty());
        return Applier.withPlayers(state, state.players().plus(event.player(), Applier.withWorkerPool(player, newPool)));
    }

    /**
     * {@code RuleId.REGR_BW_105} (Brood War): clears {@code event.player()}'s {@code
     * Player.specialOrderPool} to empty — an unconditional, purely mechanical move, mirroring
     * {@link #applyWorkersRetrieved}'s own shape; {@code decide} only ever emits this event for a
     * player whose pool is actually non-empty, but the fold itself doesn't need to check.
     */
    static GameState applySpecialOrdersRetrievedFromPool(GameState state, Event.SpecialOrdersRetrievedFromPool event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withSpecialOrderPool(player, HashTreePMap.empty());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.REGR_BG_110}: adds {@code event.amount()} onto {@code event.player()}'s
     * accumulated {@code Player.conquestPoints} — {@code decide} already computed the amount, so
     * this is a mechanical add, never a re-derivation of which areas he controls.
     */
    static GameState applyConquestPointsGained(GameState state, Event.ConquestPointsGained event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withConquestPoints(player, player.conquestPoints() + event.amount());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.WIN_BG_010}: installs {@code Frame.GameOverFrame(event.resolution(),
     * event.winners())} as the flow stack's sole remaining frame — {@code decide} already computed
     * both the winner set and the reasoning behind it ({@code engine.query.WinQuery}); {@code
     * Applier} only ever copies them across, replacing everything that was open when the game ended,
     * a battle say when somebody gives up. Carrying the whole
     * resolution onto the frame, not just its {@code VictoryKind} tag, is what lets a reconnecting
     * client read the explanation off {@code engine.view.PlayerView} rather than only off the
     * event stream it missed.
     */
    static GameState applyGameEnded(GameState state, Event.GameEnded event) {
        Flow flow = state.flow();
        PVector<Frame> newStack =
                TreePVector.singleton(new Frame.GameOverFrame(event.resolution(), event.winners()));
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.REGR_BG_140}: moves each of {@code event.cards()} from {@code
     * DrawnUnread(event.player())} to {@code EventCardLocation.Revealed(event.player())} — {@code
     * decide} already determined these are exactly the cards {@code event.player()} drew this
     * round, so this is a mechanical install, never a re-scan of {@code state.eventCards()}.
     */
    static GameState applyEventCardsRevealedToOwner(GameState state, Event.EventCardsRevealedToOwner event) {
        PMap<EventCardId, EventCard> eventCards = state.eventCards();
        for (EventCardId id : event.cards()) {
            eventCards = eventCards.plus(id, new EventCard(id, new EventCardLocation.Revealed(event.player())));
        }
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * {@code RuleId.REGR_BG_140}/{@code RuleId.REGR_BG_150}/{@code RuleId.REGR_BG_170}: moves
     * {@code event.card()} to {@code event.resultLocation()} — {@code decide} already classified
     * which location that is ({@code engine.query.EventCardTurnQuery#resultLocationForExecution}),
     * so {@code Applier} needs no {@code Catalog} of its own to fold this event.
     */
    static GameState applyEventCardExecuted(GameState state, Event.EventCardExecuted event) {
        PMap<EventCardId, EventCard> eventCards =
                state.eventCards().plus(event.card(), new EventCard(event.card(), event.resultLocation()));
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * {@code RuleId.REGR_BG_140} (Accelerated Progress): pops {@code event.card()} off {@code
     * GameState.eventDeck}'s head — the same "deterministic pop, not an {@code Rng} draw" shape
     * {@link engine.reduce.applier.ExecutionApplier#applyEventCardDrawn} already uses — and files
     * it at {@code EventCardLocation.DrawnForImmediateExecution(event.player())} rather than
     * {@code DrawnUnread}, since unlike an ordinary deck draw this one is already known to
     * {@code event.player()} the instant it happens.
     */
    static GameState applyEventCardDrawnForImmediateExecution(
            GameState state, Event.EventCardDrawnForImmediateExecution event) {
        PVector<EventCardId> newDeck = state.eventDeck().minus(0);
        PMap<EventCardId, EventCard> newEventCards = state.eventCards().plus(
                event.card(), new EventCard(event.card(), new EventCardLocation.DrawnForImmediateExecution(event.player())));
        return Applier.withEventDeck(Applier.withEventCards(state, newEventCards), newDeck);
    }

    /**
     * Installs units in an area granted by a unit-gift Event card.
     */
    static GameState applyUnitsGrantedByEventCard(GameState state, Event.UnitsGrantedByEventCard event) {
        PMap<UnitId, Unit> units = state.units();
        for (UnitId id : event.units()) {
            units = units.plus(id, new Unit(id, event.planet(), event.areaIndex()));
        }
        return Applier.withUnits(state, units);
    }

    /**
     * Installs transports granted by Invasion Preparation or similar Event cards.
     */
    static GameState applyTransportsGrantedByEventCard(GameState state, Event.TransportsGrantedByEventCard event) {
        PMap<TransportId, Transport> transports = state.transports();
        for (var entry : event.transportRoutes().entrySet()) {
            transports = transports.plus(entry.getKey(), new Transport(entry.getKey(), entry.getValue()));
        }
        return Applier.withTransports(state, transports);
    }

    /**
     * {@code RuleId.REGR_BG_140}'s second half: moves each of {@code event.cards()} to {@code
     * EventCardLocation.Discarded} — {@code decide} already determined these are exactly {@code
     * event.player()}'s leftover, unexecuted cards.
     */
    static GameState applyEventCardsDiscardedUnexecuted(GameState state, Event.EventCardsDiscardedUnexecuted event) {
        PMap<EventCardId, EventCard> eventCards = state.eventCards();
        for (EventCardId id : event.cards()) {
            eventCards = eventCards.plus(id, new EventCard(id, new EventCardLocation.Discarded()));
        }
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * {@code RuleId.REGR_BG_180}: adds {@code event.player()} to the open {@code
     * Frame.RegroupingFrame.owesDiscard} roster — {@code decide} already judged his hand exceeds
     * his limit, so this is a mechanical add, never a re-check of his hand size.
     */
    static GameState applyHandLimitExceeded(GameState state, Event.HandLimitExceeded event) {
        return withRegroupingFrame(state, frame -> frame.withOwesDiscard(frame.owesDiscard().plus(event.player())));
    }

    /**
     * {@code RuleId.REGR_BG_180}: moves each of {@code event.cards()} from {@code event.player()}'s
     * {@code Player.hand} to his {@code Player.discardPile}.
     */
    static GameState applyCombatCardsDiscarded(GameState state, Event.CombatCardsDiscarded event) {
        Player player = state.players().get(event.player());
        PSet<CardId> hand = player.hand();
        PSet<CardId> discardPile = player.discardPile();
        for (CardId card : event.cards()) {
            hand = hand.minus(card);
            discardPile = discardPile.plus(card);
        }
        Player updated = Applier.withHandAndDiscardPile(player, hand, discardPile);
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.REGR_BG_180}: removes {@code event.player()} from the open {@code
     * Frame.RegroupingFrame.owesDiscard} roster — {@code decide} already judged his hand is now at
     * or under his limit.
     */
    static GameState applyHandLimitSatisfied(GameState state, Event.HandLimitSatisfied event) {
        return withRegroupingFrame(state, frame -> frame.withOwesDiscard(frame.owesDiscard().minus(event.player())));
    }

    /** Rewrites the open {@code Frame.RegroupingFrame} via {@code update}. */
    private static GameState withRegroupingFrame(GameState state, UnaryOperator<Frame.RegroupingFrame> update) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, update.apply(frame));
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** {@code RuleId.REGR_BG_140}: opens or closes {@code Frame.RegroupingFrame.extraEventCardExecution}. */
    static GameState applyExtraEventCardExecutionChanged(GameState state, Event.ExtraEventCardExecutionChanged event) {
        return withRegroupingFrame(state, frame -> frame.withExtraEventCardExecution(
                event.available() ? Optional.of(event.player()) : Optional.empty()));
    }

    /**
     * {@code RuleId.REGR_BG_145}: discards a Strategy card superseded by another.
     */
    static GameState applyStrategyCardSuperseded(GameState state, Event.StrategyCardSuperseded event) {
        PMap<EventCardId, EventCard> eventCards =
                state.eventCards().plus(event.superseded(), new EventCard(event.superseded(), new EventCardLocation.Discarded()));
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * Updates area depletions from Refinery Bombardement/Sabotage/Materials Shortage cards.
     */
    static GameState applyAreasDepletedByEventCard(GameState state, Event.AreasDepletedByEventCard event) {
        PMap<PlanetId, Planet> planets = state.planets();
        PMap<ResourceCardId.AreaResourceCardId, ResourceCard> resourceCards = state.resourceCards();
        for (Map.Entry<ResourceCardId.AreaResourceCardId, Depletion> entry : event.depletions().entrySet()) {
            planets = withDepletion(planets, entry.getKey(), entry.getValue());
            if (entry.getValue() == Depletion.FULLY_DEPLETED) {
                resourceCards = resourceCards.minus(entry.getKey());
            }
        }
        return Applier.withResourceCards(Applier.withPlanets(state, planets), resourceCards);
    }

    private static PMap<PlanetId, Planet> withDepletion(
            PMap<PlanetId, Planet> planets, ResourceCardId.AreaResourceCardId area, Depletion depletion) {
        Planet planet = planets.get(area.planet());
        PVector<Depletion> updated = planet.depletion().with(area.areaIndex(), depletion);
        return planets.plus(area.planet(), new Planet(planet.id(), planet.inPlayerHand(), updated));
    }

    /**
     * Adds workers to available pool from Rich Vein or similar Event cards.
     */
    static GameState applyWorkersGrantedByEventCard(GameState state, Event.WorkersGrantedByEventCard event) {
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool updated = new WorkerPool(pool.available() + event.workers(), pool.unavailable(), pool.working());
        return Applier.withPlayers(state, state.players().plus(event.player(), Applier.withWorkerPool(player, updated)));
    }

    /** Removes depletion from an area via Rich Vein's optional effect. */
    static GameState applyAreaUndepletedByEventCard(GameState state, Event.AreaUndepletedByEventCard event) {
        return Applier.withPlanets(state, withDepletion(state.planets(), event.area(), Depletion.NONE));
    }

    /**
     * (Riches Of Aiur, {@code RuleId.REGR_BG_190}) steps each of {@code event.areas()} back down
     * to {@code Depletion.NONE}, then — only if a {@code Frame.RegroupingFrame} genuinely has
     * {@code event.player()} on its own {@code pendingUndepleteChoices} roster — drains him from it.
     */
    static GameState applyResourceCardsUndepletedByLeadershipCard(
            GameState state, Event.ResourceCardsUndepletedByLeadershipCard event) {
        var planets = state.planets();
        for (ResourceCardId.AreaResourceCardId area : event.areas()) {
            planets = withDepletion(planets, area, Depletion.NONE);
        }
        GameState withPlanets = Applier.withPlanets(state, planets);

        PVector<Frame> stack = withPlanets.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.RegroupingFrame frame
                && frame.pendingUndepleteChoices().contains(event.player())) {
            Frame.RegroupingFrame updated =
                    frame.withPendingUndepleteChoices(frame.pendingUndepleteChoices().minus(event.player()));
            Flow flow = withPlanets.flow();
            return Applier.withFlow(
                    withPlanets, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack.with(0, updated)));
        }
        return withPlanets;
    }

    /**
     * Relocates transports via Emergency Rerouting or similar Event cards.
     */
    static GameState applyTransportsRelocatedByEventCard(GameState state, Event.TransportsRelocatedByEventCard event) {
        PMap<TransportId, Transport> transports = state.transports();
        for (Map.Entry<TransportId, RouteId> entry : event.newRoutes().entrySet()) {
            transports = transports.plus(entry.getKey(), new Transport(entry.getKey(), entry.getValue()));
        }
        return Applier.withTransports(state, transports);
    }

    /**
     * Swaps route endpoints via Navigation Error or similar Event cards.
     */
    static GameState applyNavigationRouteEndpointsSwapped(GameState state, Event.NavigationRouteEndpointsSwapped event) {
        PMap<RouteId, NavigationRoute> routes = state.routes();
        routes = routes.plus(event.routeA(),
                withZAxisEnd((NavigationRoute.ZAxisRoute) routes.get(event.routeA()), event.routeAMajorEnd(), event.newRouteAEndpoint()));
        routes = routes.plus(event.routeB(),
                withZAxisEnd((NavigationRoute.ZAxisRoute) routes.get(event.routeB()), event.routeBMajorEnd(), event.newRouteBEndpoint()));
        return Applier.withRoutes(state, routes);
    }

    private static NavigationRoute.ZAxisRoute withZAxisEnd(
            NavigationRoute.ZAxisRoute route, boolean majorEnd, RouteEndpoint newEndpoint) {
        return majorEnd
                ? new NavigationRoute.ZAxisRoute(route.id(), newEndpoint, route.minorEnd())
                : new NavigationRoute.ZAxisRoute(route.id(), route.majorEnd(), newEndpoint);
    }

    /**
     * Grants a building upgrade via Base Construction/Brilliant Engineering or similar cards.
     */
    static GameState applyBuildingGrantedByEventCard(GameState state, Event.BuildingGrantedByEventCard event) {
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(
                state, event.player(), event.payments(), event.tokensSpent());
        Player player = afterPayment.players().get(event.player());
        Player updated =
                Applier.withBuildingLevels(player, player.buildingLevels().plus(event.track(), event.level()));
        return Applier.withPlayers(afterPayment, afterPayment.players().plus(event.player(), updated));
    }

    /**
     * Grants a module via Base Construction/Brilliant Engineering or similar cards.
     */
    static GameState applyModuleGrantedByEventCard(GameState state, Event.ModuleGrantedByEventCard event) {
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(
                state, event.player(), event.payments(), event.tokensSpent());
        Player player = afterPayment.players().get(event.player());
        ModuleType type = event.module().type();
        Integer existing = player.moduleCounts().get(type);
        int updatedCount = (existing == null ? 0 : existing) + 1;
        Player updated = Applier.withModuleCounts(player, player.moduleCounts().plus(type, updatedCount));
        return Applier.withPlayers(afterPayment, afterPayment.players().plus(event.player(), updated));
    }

    /**
     * Grants a technology via Technological Advance/Breakthrough or similar cards.
     */
    static GameState applyTechnologyGrantedByEventCard(GameState state, Event.TechnologyGrantedByEventCard event) {
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(
                state, event.player(), event.payments(), event.tokensSpent());
        Player player = afterPayment.players().get(event.player());
        Player updated = switch (event.destination()) {
            case COMBAT_DECK -> Applier.withTechnologyDeckCombatCardDrawPileAndDiscardPile(
                    player, event.technologyDeck(), event.combatCardDrawPile(), event.discardPile());
            case PLAY_AREA -> Applier.withPlayAreaTechnologiesAndTechnologyDeck(
                    player, event.playAreaTechnologies(), event.technologyDeck());
        };
        return Applier.withPlayers(afterPayment, afterPayment.players().plus(event.player(), updated));
    }

    /**
     * Moves a card to hand from the draw pile for Technological Advance/Breakthrough cards.
     */
    static GameState applyTechnologyCardMovedToHandByEventCard(
            GameState state, Event.TechnologyCardMovedToHandByEventCard event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withHandAndCombatCardDrawPile(player, event.hand(), event.combatCardDrawPile());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * Applies resource payment for Industrial Strategy.
     */
    static GameState applyIndustrialStrategyUsed(GameState state, Event.IndustrialStrategyUsed event) {
        return ResourcePaymentApplier.applyResourcePayment(
                state, event.player(), event.payment(), event.tokensSpent());
    }

    /**
     * Recovers cards to hand from draw or discard pile for Specialized Strategy.
     */
    static GameState applyCombatCardsRecoveredByStrategy(GameState state, Event.CombatCardsRecoveredByStrategy event) {
        Player player = state.players().get(event.player());
        PSet<CardId> hand = player.hand();
        PSet<CardId> discardPile = player.discardPile();
        List<CardId> drawPile = new ArrayList<>(player.combatCardDrawPile());
        for (CardId card : event.cards()) {
            hand = hand.plus(card);
            if (discardPile.contains(card)) {
                discardPile = discardPile.minus(card);
            } else {
                drawPile.remove(card);
            }
        }
        Player updated = Applier.withHandDiscardAndCombatCardDrawPile(
                player, hand, TreePVector.from(drawPile), discardPile);
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * Removes a player from pending Strategy choices.
     */
    static GameState applyStrategyChoiceResolved(GameState state, Event.StrategyChoiceResolved event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) stack.get(0);
        Frame.RegroupingFrame updated =
                frame.withPendingStrategyChoices(frame.pendingStrategyChoices().minus(event.player()));
        PVector<Frame> newStack = stack.with(0, updated);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.REGR_BG_190}: installs {@code event.next()} onto {@code Flow.firstPlayer} —
     * {@code decide} already computed who follows the current first player in {@code turnOrder}.
     */
    static GameState applyFirstPlayerPassed(GameState state, Event.FirstPlayerPassed event) {
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), event.next(), flow.turnOrder(), flow.stack()));
    }

    /**
     * {@code RuleId.PLAN_BG_010}/{@code RuleId.RND_BG_020}: replaces the closing {@code
     * Frame.RegroupingFrame} with a fresh {@code Frame.PlanningFrame(event.pending(),
     * event.pendingPreemptiveActionChoices())} — {@code decide} already computed the new round's
     * full placement schedule and Preemptive Action roster, so this installs both verbatim, with no
     * {@code Catalog} dependency of its own.
     */
    static GameState applyPlanningPhaseBegan(GameState state, Event.PlanningPhaseBegan event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame planningFrame = new Frame.PlanningFrame(
                event.pending(), HashTreePSet.from(event.pendingPreemptiveActionChoices()));
        PVector<Frame> newStack = stack.with(0, planningFrame);
        return Applier.withFlow(state, new Flow(event.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.REGR_BG_140}: discards an Event card targeted by Saboteur.
     */
    static GameState applyEventCardDiscardedBySaboteur(GameState state, Event.EventCardDiscardedBySaboteur event) {
        PMap<EventCardId, EventCard> eventCards = state.eventCards().plus(
                event.target(), new EventCard(event.target(), new EventCardLocation.Discarded()));
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * Removes an Event card from play and reinstalls the shuffled deck for Stalling Tactic.
     */
    static GameState applyEventCardShuffledBackIntoDeck(GameState state, Event.EventCardShuffledBackIntoDeck event) {
        GameState afterRemoval = Applier.withEventCards(state, state.eventCards().minus(event.card()));
        return Applier.withEventDeck(afterRemoval, event.eventDeck());
    }

    /**
     * Discards Double Time and returns working workers to available pool.
     */
    static GameState applyDoubleTimeUsed(GameState state, Event.DoubleTimeUsed event) {
        GameState afterDiscard = Applier.withEventCards(state, state.eventCards().plus(
                event.card(), new EventCard(event.card(), new EventCardLocation.Discarded())));
        Player player = afterDiscard.players().get(event.player());
        WorkerPool pool = player.workerPool();
        int recalled = 0;
        for (int count : pool.working().values()) {
            recalled += count;
        }
        WorkerPool updated = new WorkerPool(pool.available() + recalled, pool.unavailable(), HashTreePMap.empty());
        return Applier.withPlayers(
                afterDiscard, afterDiscard.players().plus(event.player(), Applier.withWorkerPool(player, updated)));
    }
}
