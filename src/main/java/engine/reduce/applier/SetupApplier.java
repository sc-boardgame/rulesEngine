package engine.reduce.applier;

import engine.catalog.PlanetDefId;
import engine.event.Event;
import engine.state.Base;
import engine.state.BuildingType;
import engine.state.Depletion;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Installation;
import engine.state.NavigationRoute;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.RouteId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.Map;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Setup Phase state transitions ({@code SET-BG-*}/{@code GAL-BG-*}):
 * galaxy placement, planet/base/route/force setup, and deck distribution.
 */
final class SetupApplier {

    private SetupApplier() {
    }

    /**
     * Advances the step on the open {@code SetupFrame}, preserving pending decisions.
     */
    static GameState applySetupStepAdvanced(GameState state, Event.SetupStepAdvanced event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        Frame.SetupFrame current = (Frame.SetupFrame) stack.get(0);
        Frame.SetupFrame next = current.withStep(event.step());
        PVector<Frame> newStack = stack.with(0, next);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /** {@code RuleId.SET_BG_010}: installs {@code event.player()} onto {@code Flow.firstPlayer}. */
    static GameState applyFirstPlayerDetermined(GameState state, Event.FirstPlayerDetermined event) {
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), event.player(), flow.turnOrder(), flow.stack()));
    }

    /** (Emperor Arcturus I, F15) overwrites {@code Flow.firstPlayer} with {@code event.player()}. */
    static GameState applyFirstPlayerReassigned(GameState state, Event.FirstPlayerReassigned event) {
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), event.player(), flow.turnOrder(), flow.stack()));
    }

    /** {@code RuleId.VAR_BG_160}: puts {@code event.player()} among those who choose last, or takes him out. */
    static GameState applyFactionChoiceMoved(GameState state, Event.FactionChoiceMoved event) {
        Frame.SetupFrame setup = (Frame.SetupFrame) state.flow().stack().get(0);
        PSet<PlayerId> last = setup.choosingFactionLast();
        return withFlow(state, setup.withChoosingFactionLast(
                event.last() ? last.plus(event.player()) : last.minus(event.player())));
    }

    /**
     * {@code RuleId.SET_BG_020}/{@code RuleId.BLG_BG_060}: creates a player entity with faction and starting building.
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
                false,
                HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
        return Applier.withPlayers(state, state.players().plus(event.player(), player));
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: installs the shuffled Event deck.
     */
    static GameState applyEventDeckAssembled(GameState state, Event.EventDeckAssembled event) {
        return Applier.withEventDeck(state, event.deckOrder());
    }

    /**
     * {@code RuleId.GAL_BG_010}: creates Planet entities for drawn planets.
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
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_080}/{@code RuleId.GAL_BG_130}:
     * installs the base, claims Resource cards, and clears the pending decision.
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

    /**
     * {@code RuleId.INST_BW_010}…{@code 050} (BW4.4; Cerebrate Doggath, BW10.9): installs {@code
     * Frame.PendingInstallationDecision(event.player(), event.installation())} onto whichever
     * frame sits at the stack head's own {@code pendingInstallationDecision} — a {@code
     * Frame.SetupFrame} for a card resolved at Setup, or a {@code Frame.RegroupingFrame} for one
     * resolved mid-game (Cerebrate Doggath's own).
     */
    static GameState applyInstallationDecisionPending(GameState state, Event.InstallationDecisionPending event) {
        Optional<Frame.PendingInstallationDecision> decision =
                Optional.of(new Frame.PendingInstallationDecision(event.player(), event.installation()));
        return withFlow(state, withPendingInstallationDecision(state.flow().stack().get(0), decision));
    }

    /**
     * {@code RuleId.INST_BW_010}…{@code 050}: installs the new {@code Installation} and clears the
     * pending decision, on whichever frame carries it (see {@link #applyInstallationDecisionPending}).
     */
    static GameState applyInstallationPlaced(GameState state, Event.InstallationPlaced event) {
        Installation installation = new Installation(event.installation(), event.planet(), event.areaIndex());
        GameState next = Applier.withInstallations(state, state.installations().plus(event.installation(), installation));
        return withFlow(next, withPendingInstallationDecision(next.flow().stack().get(0), Optional.empty()));
    }

    private static Frame withPendingInstallationDecision(
            Frame frame, Optional<Frame.PendingInstallationDecision> decision) {
        return switch (frame) {
            case Frame.SetupFrame setupFrame -> setupFrame.withPendingInstallationDecision(decision);
            case Frame.RegroupingFrame regroupingFrame -> regroupingFrame.withPendingInstallationDecision(decision);
            default -> throw new IllegalStateException(
                    "InstallationDecisionPending/InstallationPlaced outside Setup/Regrouping: " + frame);
        };
    }

    private static GameState withFlow(GameState state, Frame updated) {
        Flow flow = state.flow();
        PVector<Frame> newStack = flow.stack().with(0, updated);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    private static GameState withPendingBaseDecision(
            GameState state, Optional<Frame.PendingBaseDecision> pendingBaseDecision) {
        Flow flow = state.flow();
        Frame.SetupFrame setupFrame = (Frame.SetupFrame) flow.stack().get(0);
        Frame.SetupFrame updated = setupFrame.withPendingBaseDecision(pendingBaseDecision);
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
        Frame.SetupFrame updated = setupFrame.withPendingZAxisRoutePlacement(pendingZAxisRoutePlacement);
        PVector<Frame> newStack = flow.stack().with(0, updated);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    /**
     * {@code RuleId.GAL_BG_140}/{@code RuleId.GAL_BG_150}/{@code RuleId.GAL_BG_160}: installs every
     * {@code Unit} in {@code event.unitAreas()}, every {@code Transport} in {@code
     * event.transports()}, and adds {@code event.workersGranted()} onto {@code event.player()}'s
     * {@code WorkerPool.available} — {@code decide} already validated everything, so this is a
     * mechanical install.
     */
    static GameState applyStartingForcesPlaced(GameState state, Event.StartingForcesPlaced event) {
        PMap<UnitId, Unit> units = state.units();
        for (Map.Entry<UnitId, Integer> entry : event.unitAreas().entrySet()) {
            units = units.plus(entry.getKey(), new Unit(entry.getKey(), event.planet(), entry.getValue())
                    .withHeroFrom(Optional.ofNullable(event.heroes().get(entry.getKey()))));
        }
        GameState withUnits = Applier.withUnits(state, units);
        PMap<TransportId, Transport> transports = withUnits.transports();
        for (Map.Entry<TransportId, RouteId> entry : event.transports().entrySet()) {
            transports = transports.plus(entry.getKey(), new Transport(entry.getKey(), entry.getValue()));
        }
        GameState withTransport = Applier.withTransports(withUnits, transports);

        Player player = withTransport.players().get(event.player());
        WorkerPool pool = player.workerPool();
        WorkerPool newPool = new WorkerPool(pool.available() + event.workersGranted(), pool.unavailable(), pool.working());
        Player updatedPlayer = Applier.withWorkerPool(player, newPool);
        return ScenarioApplier.popPendingStartingForce(
                Applier.withPlayers(withTransport, withTransport.players().plus(event.player(), updatedPlayer)));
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
