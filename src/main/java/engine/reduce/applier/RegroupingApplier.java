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
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The Regrouping Phase's own state transitions ({@code REGR-BG-*}): the phase-began/step-advance
 * cursor folds (M5.2), Steps 1–4's cascade folds (M5.3), and Step 5's conquest-point gain plus
 * {@code WIN-BG-*}'s game-ending fold (M5.4) — mirrors {@code
 * engine.reduce.decider.RegroupingDecider}'s rule evaluation, this class only ever installs what
 * the event already carries (docs/architecture.md §3.1). {@link Applier} still owns the shared
 * voluntary-destruction folds ({@code UnitDestroyed}/{@code BaseDestroyed}/{@code
 * TransportDestroyed}) Step 1 reuses, since those are not Regrouping-specific.
 */
final class RegroupingApplier {

    private RegroupingApplier() {
    }

    /**
     * Replaces the top of the flow stack with a fresh {@code Frame.RegroupingFrame} at its first
     * step ({@code RuleId.REGR_BG_010}) — mirrors {@code PlanningApplier#applyExecutionPhaseBegan}'s
     * shape exactly. Purely mechanical: the judgment that the Execution Phase's last order just
     * returned was already made by {@code decide} when it emitted this event
     * (docs/architecture.md §3.1).
     */
    static GameState applyRegroupingPhaseBegan(GameState state, Event.RegroupingPhaseBegan event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame regroupingFrame = new Frame.RegroupingFrame(
                RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                HashTreePSet.from(event.pendingStrategyChoices()));
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, regroupingFrame) : stack.with(0, regroupingFrame);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * Replaces the open {@code Frame.RegroupingFrame}'s {@code step} with {@code event.step()}
     * ({@code RuleId.REGR_BG_010}) — mirrors {@code BuildApplier#applyBuildStepAdvanced}'s shape;
     * {@code decide} already computed the next step, so this is a mechanical install, never a
     * re-derivation.
     */
    static GameState applyRegroupingStepAdvanced(GameState state, Event.RegroupingStepAdvanced event) {
        PVector<Frame> stack = state.flow().stack();
        PVector<Frame> newStack = stack.with(0, new Frame.RegroupingFrame(event.step()));
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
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
     * {@code RuleId.WIN_BG_010}: installs {@code Frame.GameOverFrame(event.kind(), event.winners())}
     * as the flow stack's sole remaining frame — {@code decide} already computed the winner set;
     * {@code Applier} only ever installs it, replacing whatever was open when the game ended (the
     * same "replace the top" shape every other Regrouping transition here uses).
     */
    static GameState applyGameEnded(GameState state, Event.GameEnded event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame gameOverFrame = new Frame.GameOverFrame(event.kind(), event.winners());
        PVector<Frame> newStack = stack.isEmpty() ? stack.plus(0, gameOverFrame) : stack.with(0, gameOverFrame);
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
     * (M11.3) Installs each of {@code event.units()} in {@code event.areaIndex()} of {@code
     * event.planet()} — {@code decide} already minted their ids and validated the destination
     * (friendly-or-empty, within {@code RuleId.UNIT_BG_010}'s area limit).
     */
    static GameState applyUnitsGrantedByEventCard(GameState state, Event.UnitsGrantedByEventCard event) {
        PMap<UnitId, Unit> units = state.units();
        for (UnitId id : event.units()) {
            units = units.plus(id, new Unit(id, event.player(), event.planet(), event.areaIndex()));
        }
        return Applier.withUnits(state, units);
    }

    /**
     * (M11.3, Invasion Preparation) Installs one new {@link Transport} per {@code
     * event.transportRoutes()} entry, on the route it's paired with — {@code decide} already minted
     * their ids and validated every route (exists, not already occupied by one of {@code
     * event.player()}'s own transports).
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
        return withOwesDiscard(state, frame -> frame.withOwesDiscard(frame.owesDiscard().plus(event.player())));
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
        return withOwesDiscard(state, frame -> frame.withOwesDiscard(frame.owesDiscard().minus(event.player())));
    }

    /** Rewrites the open {@code Frame.RegroupingFrame}'s {@code owesDiscard} field via {@code update}. */
    private static GameState withOwesDiscard(GameState state, UnaryOperator<Frame.RegroupingFrame> update) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) stack.get(0);
        PVector<Frame> newStack = stack.with(0, update.apply(frame));
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * (M11.2) {@code RuleId.REGR_BG_145}: moves {@code event.superseded()} to {@code
     * EventCardLocation.Discarded} — mirrors {@link #applyEventCardsDiscardedUnexecuted}'s own
     * single-card fold.
     */
    static GameState applyStrategyCardSuperseded(GameState state, Event.StrategyCardSuperseded event) {
        PMap<EventCardId, EventCard> eventCards =
                state.eventCards().plus(event.superseded(), new EventCard(event.superseded(), new EventCardLocation.Discarded()));
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * (M11.4, Refinery Bombardement/Sabotage/Materials Shortage) Installs each of {@code
     * event.depletions()}' already-decided new {@link Depletion} level onto {@code Planet
     * .depletion}, additionally dropping any live {@code GameState.resourceCards} entry for an
     * area stepping to {@code FULLY_DEPLETED} ({@code RuleId.CORE_BG_130}) — a no-op removal if
     * that area was never claimed by any base.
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
     * (Rich Vein, M11.4) Adds {@code event.workers()} directly to {@code event.player()}'s {@code
     * WorkerPool#available} — {@code Event.WorkersGrantedByEventCard}'s own javadoc explains why
     * this differs from {@code BuildApplier#applyWorkersBuilt}'s {@code unavailable} destination.
     */
    static GameState applyWorkersGrantedByEventCard(GameState state, Event.WorkersGrantedByEventCard event) {
        Player player = state.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool updated = new WorkerPool(pool.available() + event.workers(), pool.unavailable(), pool.working());
        return Applier.withPlayers(state, state.players().plus(event.player(), Applier.withWorkerPool(player, updated)));
    }

    /** (Rich Vein's own optional half, M11.4) Steps {@code event.area()} down to {@code Depletion.NONE}. */
    static GameState applyAreaUndepletedByEventCard(GameState state, Event.AreaUndepletedByEventCard event) {
        return Applier.withPlanets(state, withDepletion(state.planets(), event.area(), Depletion.NONE));
    }

    /**
     * (Emergency Rerouting's own relocate branch, M11.4) Reassigns each transport named in {@code
     * event.newRoutes()} to its paired {@code RouteId} — {@code decide} already validated every
     * move, so this is a mechanical replace of each {@code Transport}'s own {@code route} field.
     */
    static GameState applyTransportsRelocatedByEventCard(GameState state, Event.TransportsRelocatedByEventCard event) {
        PMap<TransportId, Transport> transports = state.transports();
        for (Map.Entry<TransportId, RouteId> entry : event.newRoutes().entrySet()) {
            transports = transports.plus(entry.getKey(), new Transport(entry.getKey(), entry.getValue()));
        }
        return Applier.withTransports(state, transports);
    }

    /**
     * (Navigation Error, M11.4) Replaces {@code event.routeA()}'s named end with {@code
     * event.newRouteAEndpoint()} and {@code event.routeB()}'s own with {@code
     * event.newRouteBEndpoint()} — {@code decide} already verified both are distinct {@code
     * NavigationRoute.ZAxisRoute}s and that neither would connect the same planet twice post-swap.
     * Any transport on either route needs no update of its own — it names only the unchanged
     * {@code RouteId}.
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
     * (Base Construction/Brilliant Engineering, M11.5) Folds {@code event.payments()} and installs
     * {@code event.level()} onto {@code Player.buildingLevels.get(event.track())} — mirrors {@code
     * BuildApplier#applyBuildingPurchased} exactly, minus its {@code
     * Frame.BuildFrame.buildingPurchased} mark, since this purchase is funded by {@code
     * event.card()}'s own printed text rather than an open Build order.
     */
    static GameState applyBuildingGrantedByEventCard(GameState state, Event.BuildingGrantedByEventCard event) {
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, event.player(), event.payments());
        Player player = afterPayment.players().get(event.player());
        Player updated =
                Applier.withBuildingLevels(player, player.buildingLevels().plus(event.track(), event.level()));
        return Applier.withPlayers(afterPayment, afterPayment.players().plus(event.player(), updated));
    }

    /**
     * (Base Construction/Brilliant Engineering, M11.5) Folds {@code event.payments()} and
     * increments {@code Player.moduleCounts.get(event.module().type())} — mirrors {@code
     * BuildApplier#applyModulePurchased} exactly, minus its {@code
     * Frame.BuildFrame.modulePurchased} mark.
     */
    static GameState applyModuleGrantedByEventCard(GameState state, Event.ModuleGrantedByEventCard event) {
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, event.player(), event.payments());
        Player player = afterPayment.players().get(event.player());
        ModuleType type = event.module().type();
        Integer existing = player.moduleCounts().get(type);
        int updatedCount = (existing == null ? 0 : existing) + 1;
        Player updated = Applier.withModuleCounts(player, player.moduleCounts().plus(type, updatedCount));
        return Applier.withPlayers(afterPayment, afterPayment.players().plus(event.player(), updated));
    }

    /**
     * (Technological Advance/Technological Breakthrough, M11.5) Folds {@code event.payments()} and
     * installs {@code event.destination()}'s own routed cards — mirrors {@code
     * ResearchApplier#applyTechnologyPurchased} exactly, minus its special-order {@code
     * Frame.ResearchFrame.purchasedCombatDeckCards} store (this purchase is never a special order's
     * own {@code SPO-BG-090} choice; "add one to hand" is instead the card's own printed option,
     * folded via the trailing {@link #applyTechnologyCardMovedToHandByEventCard} in the same
     * command when named).
     */
    static GameState applyTechnologyGrantedByEventCard(GameState state, Event.TechnologyGrantedByEventCard event) {
        GameState afterPayment = ResourcePaymentApplier.applyResourcePayment(state, event.player(), event.payments());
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
     * (Technological Advance/Technological Breakthrough, M11.5) Moves {@code event.movedCard()}
     * from {@code event.combatCardDrawPile()} into {@code event.hand()} — both the full post-move
     * remainder, mirroring {@code ResearchApplier#applyTechnologyCardMovedToHand} exactly.
     */
    static GameState applyTechnologyCardMovedToHandByEventCard(
            GameState state, Event.TechnologyCardMovedToHandByEventCard event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withHandAndCombatCardDrawPile(player, event.hand(), event.combatCardDrawPile());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * (M11.2, Industrial Strategy) Folds {@code event.payment()} through {@code
     * ResourcePaymentApplier#applyResourcePayment} verbatim, the same shared primitive every other
     * worker-to-Resource-card payment already uses.
     */
    static GameState applyIndustrialStrategyUsed(GameState state, Event.IndustrialStrategyUsed event) {
        return ResourcePaymentApplier.applyResourcePayment(state, event.player(), event.payment());
    }

    /**
     * (M11.2, Specialized Strategy) Moves each of {@code event.cards()} from wherever it currently
     * sits — {@code event.player()}'s discard pile or draw pile — into his hand.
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
     * (M11.2) Removes {@code event.player()} from the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster — his start-of-Regrouping-Phase
     * Strategy choice is resolved.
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
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * (Saboteur, M11.6) {@code RuleId.REGR_BG_140}: moves {@code event.target()} to {@code
     * EventCardLocation.Discarded} — mirrors {@link #applyStrategyCardSuperseded}'s own single-card
     * fold exactly.
     */
    static GameState applyEventCardDiscardedBySaboteur(GameState state, Event.EventCardDiscardedBySaboteur event) {
        PMap<EventCardId, EventCard> eventCards = state.eventCards().plus(
                event.target(), new EventCard(event.target(), new EventCardLocation.Discarded()));
        return Applier.withEventCards(state, eventCards);
    }

    /**
     * (Stalling Tactic, M11.6, Decision 7) Removes {@code event.card()}'s own {@code
     * GameState.eventCards} entry entirely (a card back in the deck carries no such entry) and
     * installs {@code event.eventDeck()} verbatim — {@code decide} already computed the freshly
     * shuffled order; {@code Applier.apply}'s own generic {@code rngAfter()} wrapper installs the
     * consumed {@code Rng} state, so this fold never touches it directly.
     */
    static GameState applyEventCardShuffledBackIntoDeck(GameState state, Event.EventCardShuffledBackIntoDeck event) {
        GameState afterRemoval = Applier.withEventCards(state, state.eventCards().minus(event.card()));
        return Applier.withEventDeck(afterRemoval, event.eventDeck());
    }

    /**
     * (Double Time, M11.6) Moves {@code event.card()} to {@code EventCardLocation.Discarded} and
     * returns every worker on {@code event.player()}'s Resource cards ({@code
     * WorkerPool.working()}) to his pool's available count, mirroring {@code
     * #applyWorkersRetrieved}'s own "recompute mechanically, no extra fact to carry" shape.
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
