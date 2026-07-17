package engine.reduce.applier;

import engine.catalog.PlanetDefId;
import engine.event.Event;
import engine.state.Base;
import engine.state.BuildingType;
import engine.state.Depletion;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.NavigationRoute;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Transport;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The Setup Phase's own state transitions ({@code SET-BG-*}/{@code GAL-BG-*}): at M6.2, just the
 * step-cursor fold — mirrors {@code RegroupingApplier}'s M5.2-era shape, the instant its own
 * skeleton milestone landed and before any real per-step content existed. {@code Frame.SetupFrame}
 * itself is never folded here: it's pushed directly by {@code GameState.newGame}'s bootstrap
 * factory, not by any {@code decide}-side phase-transition event, since a brand-new game has no
 * prior phase to transition from.
 */
final class SetupApplier {

    private SetupApplier() {
    }

    /**
     * Replaces the open {@code Frame.SetupFrame}'s {@code step} with {@code event.step()} — mirrors
     * {@code RegroupingApplier#applyRegroupingStepAdvanced}'s shape; {@code decide} already computed
     * the next step (once M6.3+ start emitting this event for real), so this is a mechanical
     * install, never a re-derivation. Preserves the closing frame's {@code pendingBaseDecision}/
     * {@code pendingZAxisRoutePlacement} rather than resetting them (both are always already empty
     * at every step transition today, but M6.6's {@code pendingZAxisRoutePlacement} is genuinely
     * live in the same command's own event list as this one — see {@code
     * SetupDecider#maybeAdvancePastRound}'s "content event leads, step-advance trails" ordering —
     * so a blind reset here would immediately wipe what {@link #applyZAxisRoutePlacementBegan} just
     * installed).
     */
    static GameState applySetupStepAdvanced(GameState state, Event.SetupStepAdvanced event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame.SetupFrame current = (Frame.SetupFrame) stack.get(0);
        Frame.SetupFrame next = new Frame.SetupFrame(
                event.step(), current.pendingBaseDecision(), current.pendingZAxisRoutePlacement());
        PVector<Frame> newStack = stack.with(0, next);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** {@code RuleId.SET_BG_010}: installs {@code event.player()} onto {@code Flow.firstPlayer}. */
    static GameState applyFirstPlayerDetermined(GameState state, Event.FirstPlayerDetermined event) {
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), event.player(), flow.turnOrder(), flow.stack()));
    }

    /**
     * {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: creates {@code event.player()}'s {@code
     * Player} entity for the first time — the game's very first {@code Player} entry for this seat
     * (docs/plans/m6-setup-galaxy-plan.md's M6.2 bootstrap leaves every seat absent from {@code
     * GameState.players()} until this fires) — with {@code event.faction()} and an otherwise-empty
     * everything else, plus the starting level-1 building already installed on {@code
     * BuildingType.FIRST} ({@code RuleId.BLG_BG_060}).
     */
    static GameState applyFactionChosen(GameState state, Event.FactionChosen event) {
        Player player = new Player(
                event.player(),
                event.faction(),
                0,
                new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false);
        return Applier.withPlayers(state, state.players().plus(event.player(), player));
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: installs
     * {@code event.deckOrder()} verbatim onto {@code GameState.eventDeck} — {@code decide} already
     * shuffled/trimmed/stacked it, so this is a mechanical install, never a re-derivation. No
     * {@code EventCard} entry is created for any card here, kept or removed alike — a card still in
     * the deck (or never dealt in at all) has no footprint in {@code GameState.eventCards()} at
     * all, per {@code EventCard}'s own contract.
     */
    static GameState applyEventDeckAssembled(GameState state, Event.EventDeckAssembled event) {
        return Applier.withEventDeck(state, event.deckOrder());
    }

    /**
     * {@code RuleId.GAL_BG_010}: creates one {@code Planet} entity per drawn planet — {@code
     * event.hands()} already names each owner and {@code event.areaCounts()} already carries the
     * one {@code Catalog} fact ({@code PlanetDef.areaCount()}) needed to size its {@code
     * Depletion.NONE}-filled area vector, since {@code Applier} has no {@code Catalog} of its own.
     * {@code RuleId.GAL_BG_020}'s undrawn planets get no entry at all — nothing to fold.
     */
    static GameState applyPlanetsDrawn(GameState state, Event.PlanetsDrawn event) {
        PMap<PlanetId, Planet> planets = state.planets();
        for (Map.Entry<PlayerId, PVector<PlanetDefId>> hand : event.hands().entrySet()) {
            PlayerId owner = hand.getKey();
            for (PlanetDefId defId : hand.getValue()) {
                PlanetId id = new PlanetId(defId.name());
                int areaCount = event.areaCounts().get(defId);
                PVector<Depletion> depletion = TreePVector.empty();
                for (int i = 0; i < areaCount; i++) {
                    depletion = depletion.plus(Depletion.NONE);
                }
                planets = planets.plus(id, new Planet(id, Optional.of(owner), depletion));
            }
        }
        return Applier.withPlanets(state, planets);
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_070}: clears {@code
     * event.planet()}'s {@code Planet.inPlayerHand} back to empty — a placed planet belongs to no
     * one. No orientation to install — it's derived on demand from {@code routes()}, never stored.
     */
    static GameState applyPlanetPlaced(GameState state, Event.PlanetPlaced event) {
        Planet planet = state.planets().get(event.planet());
        Planet placed = new Planet(planet.id(), Optional.empty(), planet.depletion());
        return Applier.withPlanets(state, state.planets().plus(event.planet(), placed));
    }

    /** {@code RuleId.GAL_BG_050}/{@code RuleId.GAL_BG_060}: installs a fresh {@code NavigationRoute.NormalRoute}. */
    static GameState applyNavigationRouteCreated(GameState state, Event.NavigationRouteCreated event) {
        NavigationRoute route = new NavigationRoute.NormalRoute(event.route(), event.a(), event.b());
        return Applier.withRoutes(state, state.routes().plus(event.route(), route));
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_080}: installs
     * {@code Frame.PendingBaseDecision(event.player(), event.planet())} onto the open {@code
     * Frame.SetupFrame.pendingBaseDecision}.
     */
    static GameState applyBaseDecisionPending(GameState state, Event.BaseDecisionPending event) {
        return withPendingBaseDecision(
                state, Optional.of(new Frame.PendingBaseDecision(event.player(), event.planet())));
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_080}/{@code
     * RuleId.GAL_BG_130}: installs the new {@code Base}, sets every claimed Resource card's owner
     * to {@code event.player()} (creating the entry, non-depleted, if none existed yet — mirroring
     * {@code RegroupingApplier.applyResourceCardGained}'s own fold), and clears {@code
     * Frame.SetupFrame.pendingBaseDecision} back to empty.
     */
    static GameState applyBasePlaced(GameState state, Event.BasePlaced event) {
        Base base = new Base(event.base(), event.planet(), event.areaIndex());
        GameState next = Applier.withBases(state, state.bases().plus(event.base(), base));
        PMap<ResourceCardId.AreaResourceCardId, ResourceCard> cards = next.resourceCards();
        for (ResourceCardId.AreaResourceCardId cardId : event.claimedResourceCards()) {
            cards = cards.plus(cardId, new ResourceCard(cardId, Optional.of(event.player())));
        }
        next = Applier.withResourceCards(next, cards);
        return withPendingBaseDecision(next, Optional.empty());
    }

    /** {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}: clears {@code Frame.SetupFrame.pendingBaseDecision} back to empty. */
    static GameState applyBasePlacementDeclined(GameState state, Event.BasePlacementDeclined event) {
        return withPendingBaseDecision(state, Optional.empty());
    }

    private static GameState withPendingBaseDecision(
            GameState state, Optional<Frame.PendingBaseDecision> pendingBaseDecision) {
        Flow flow = state.flow();
        Frame.SetupFrame setupFrame = (Frame.SetupFrame) flow.stack().get(0);
        Frame.SetupFrame updated = new Frame.SetupFrame(
                setupFrame.step(), pendingBaseDecision, setupFrame.pendingZAxisRoutePlacement());
        PVector<Frame> newStack = flow.stack().with(0, updated);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.GAL_BG_090}/{@code RuleId.GAL_BG_100}: installs {@code event.pending()} onto the
     * open {@code Frame.SetupFrame.pendingZAxisRoutePlacement} — {@code decide} already computed the
     * seating-order schedule, so this is a mechanical install, never a re-derivation.
     */
    static GameState applyZAxisRoutePlacementBegan(GameState state, Event.ZAxisRoutePlacementBegan event) {
        return withPendingZAxisRoutePlacement(state, event.pending());
    }

    /**
     * {@code RuleId.GAL_BG_100}/{@code RuleId.GAL_BG_110}: installs a fresh {@code
     * NavigationRoute.ZAxisRoute}, then removes {@code event.player()} from the head of {@code
     * Frame.SetupFrame.pendingZAxisRoutePlacement} — {@code decide} already validated he was there.
     */
    static GameState applyZAxisRouteCreated(GameState state, Event.ZAxisRouteCreated event) {
        NavigationRoute route = new NavigationRoute.ZAxisRoute(event.route(), event.majorEnd(), event.minorEnd());
        GameState withRoute = Applier.withRoutes(state, state.routes().plus(event.route(), route));
        return popZAxisRoutePending(withRoute);
    }

    /**
     * {@code RuleId.GAL_BG_120}: removes {@code event.player()} from the head of {@code
     * Frame.SetupFrame.pendingZAxisRoutePlacement} — nothing else in state changes, a bounce leaves
     * no other footprint.
     */
    static GameState applyZAxisRouteUnplaceable(GameState state, Event.ZAxisRouteUnplaceable event) {
        return popZAxisRoutePending(state);
    }

    /** Removes the head of the open {@code Frame.SetupFrame.pendingZAxisRoutePlacement} — the player who just acted. */
    private static GameState popZAxisRoutePending(GameState state) {
        Frame.SetupFrame setupFrame = (Frame.SetupFrame) state.flow().stack().get(0);
        return withPendingZAxisRoutePlacement(state, setupFrame.pendingZAxisRoutePlacement().minus(0));
    }

    private static GameState withPendingZAxisRoutePlacement(GameState state, PVector<PlayerId> pendingZAxisRoutePlacement) {
        Flow flow = state.flow();
        Frame.SetupFrame setupFrame = (Frame.SetupFrame) flow.stack().get(0);
        Frame.SetupFrame updated = new Frame.SetupFrame(
                setupFrame.step(), setupFrame.pendingBaseDecision(), pendingZAxisRoutePlacement);
        PVector<Frame> newStack = flow.stack().with(0, updated);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.GAL_BG_140}/{@code RuleId.GAL_BG_150}/{@code RuleId.GAL_BG_160}: installs every
     * {@code Unit} in {@code event.unitAreas()}, the new {@code Transport} on {@code event.route()},
     * and adds {@code event.workersGranted()} onto {@code event.player()}'s {@code
     * WorkerPool.available} — {@code decide} already validated everything, so this is a mechanical
     * install.
     */
    static GameState applyStartingForcesPlaced(GameState state, Event.StartingForcesPlaced event) {
        PMap<UnitId, Unit> units = state.units();
        for (Map.Entry<UnitId, Integer> entry : event.unitAreas().entrySet()) {
            units = units.plus(entry.getKey(), new Unit(entry.getKey(), event.player(), event.planet(), entry.getValue()));
        }
        GameState withUnits = Applier.withUnits(state, units);
        Transport transport = new Transport(event.transport(), event.route());
        GameState withTransport = Applier.withTransports(withUnits, withUnits.transports().plus(event.transport(), transport));

        Player player = withTransport.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool newPool = new WorkerPool(pool.available() + event.workersGranted(), pool.unavailable(), pool.working());
        Player updatedPlayer = Applier.withWorkerPool(player, newPool);
        return Applier.withPlayers(withTransport, withTransport.players().plus(event.player(), updatedPlayer));
    }

    /**
     * {@code RuleId.SET_BG_090}: installs {@code event.player()}'s freshly-split {@code
     * technologyDeck}/{@code combatCardDrawPile} pair — {@code decide} already partitioned the
     * faction's catalog card pool, so this is a mechanical install.
     */
    static GameState applyFactionDecksSplit(GameState state, Event.FactionDecksSplit event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withCombatAndTechnologyDecks(player, event.technologyDeck(), event.combatCardDrawPile());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /**
     * {@code RuleId.SET_BG_100}: installs {@code event.player()}'s drawn starting {@code hand} and
     * the shuffled draw pile's remainder — {@code decide} already shuffled and dealt, so this is a
     * mechanical install.
     */
    static GameState applyStartingHandDrawn(GameState state, Event.StartingHandDrawn event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withHandAndCombatCardDrawPile(player, event.hand(), event.combatCardDrawPile());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }
}
