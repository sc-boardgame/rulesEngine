package engine.reduce.decider;

import engine.catalog.AreaDef;
import engine.catalog.Catalog;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.GalaxyPlacementQuery;
import engine.query.RoundQuery;
import engine.query.TerranLeadershipQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RouteId;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.pcollections.PVector;

/**
 * BW11's Terran Stage III Leadership cards (docs/plans/bw11-terran-stage-three-leadership-plan.md):
 * each card's reveal-time resolution, called from {@code LeadershipDecider#resolveEffect}, plus the
 * commands that drain the decisions two of them open (Scorched Earth Policy's free placements,
 * Psi-Disruptor's planet choice and forced retreats).
 */
final class TerranLeadershipDecider {

    private TerranLeadershipDecider() {
    }

    // ---- reveal-time resolutions ----

    /**
     * (Terran Civilization) "Build a free level 3 Barracks, Factory and Starport": every track of the
     * holder's race raised to its top reachable level. The card's order clause is its other effect,
     * {@code MayExecuteRevealedOrdersAsSpecialNextActionPhase}, armed by {@code LeadershipDecider}.
     */
    static List<Event> resolveGrantsTopLevelBuildings(
            GameState state, Catalog catalog, PlayerId player, LeadershipCardId card) {
        Player holder = state.players().get(player);
        return List.of(new Event.BuildingsGrantedByLeadershipCard(player, card, TerranLeadershipQuery.topBuildingLevels(
                state, catalog, holder.faction().race(), holder.buildingLevels())));
    }

    /**
     * (To The Bitter End) every other seated, non-eliminated player loses {@code effect.amount()}
     * conquest points, capped at what he holds — seating order from the first player.
     */
    static List<Event> resolveOpponentsLoseConquestPoints(
            GameState state, PlayerId player, LeadershipCardEffect.OpponentsLoseConquestPoints effect) {
        List<Event> events = new ArrayList<>();
        for (PlayerId seat : RoundQuery.seatingOrder(state)) {
            Player opponent = state.players().get(seat);
            if (seat.equals(player) || opponent == null || opponent.eliminated()) {
                continue;
            }
            int lost = Math.min(effect.amount(), opponent.conquestPoints());
            if (lost > 0) {
                events.add(new Event.ConquestPointsLost(seat, lost));
            }
        }
        return events;
    }

    /**
     * (Scorched Earth Policy) opens the free placement if at least one is legal right now;
     * otherwise every placement is forfeited at once. The play-area ability needs nothing here —
     * {@code BattleQuery#playAreaAbilitiesFor} reads it off {@code Player.leadershipCardsInPlayArea}.
     */
    static List<Event> resolvePlacesFreeUnits(
            GameState state, Catalog catalog, PlayerId player, LeadershipCardId card,
            LeadershipCardEffect.PlacesFreeUnitsAndGrantsPlayAreaAbilities effect) {
        if (TerranLeadershipQuery.hasLegalFreeUnitPlacement(state, catalog, player, effect.eligibleUnits())) {
            return List.of(new Event.FreeUnitPlacementPending(player, card, effect.count()));
        }
        return List.of(new Event.FreeUnitPlacementEnded(player, card, effect.count()));
    }

    /** (Psi-Disruptor) opens the planet choice if {@code player} controls a unit anywhere, else the card is spent. */
    static List<Event> resolveForcesOpponentsToRetreat(GameState state, PlayerId player, LeadershipCardId card) {
        if (TerranLeadershipQuery.planetsWithControlledUnits(state, player).isEmpty()) {
            return List.of(new Event.PsiDisruptorImpossible(player, card));
        }
        return List.of(new Event.PsiDisruptorPlanetChoicePending(player, card));
    }

    // ---- Scorched Earth Policy ----

    /**
     * ({@code LEAD-BW-050}, {@code UNIT-BW-015}) places one free unit; closes the decision once
     * nothing is owed or nothing more can legally be placed.
     */
    static Decider.DecideOutcome decidePlaceFreeLeadershipUnit(
            GameState state, Catalog catalog, Command.PlaceFreeLeadershipUnit command) {
        Optional<Frame.PendingFreeUnitPlacement> pending = regroupingFrame(state)
                .flatMap(Frame.RegroupingFrame::pendingFreeUnitPlacement)
                .filter(p -> p.player().equals(command.player()));
        if (pending.isEmpty()) {
            return refused(new Rejection.NoFreeUnitPlacementPending(command.player(), RuleId.LEAD_BW_050));
        }
        var effect = TerranLeadershipQuery.freeUnitEffect(catalog, pending.get().card());
        if (!effect.eligibleUnits().contains(command.unit())) {
            return refused(new Rejection.IllegalFreeUnitType(command.unit(), RuleId.LEAD_BW_050));
        }
        Optional<Rejection> placement = placementRejection(state, catalog, command.player(), command.unit(),
                command.planet(), command.areaIndex());
        if (placement.isPresent()) {
            return refused(placement.get());
        }
        UnitId unit = new UnitId(command.player(), command.unit(),
                BuildDecider.nextUnitIndex(state, command.player(), command.unit()));
        List<Event> events = new ArrayList<>();
        events.add(new Event.FreeLeadershipUnitPlaced(
                command.player(), pending.get().card(), unit, command.planet(), command.areaIndex()));
        int remaining = pending.get().remaining() - 1;
        GameState after = Applier.applyAll(state, events);
        if (remaining <= 0
                || !TerranLeadershipQuery.hasLegalFreeUnitPlacement(after, catalog, command.player(), effect.eligibleUnits())) {
            events.add(new Event.FreeUnitPlacementEnded(command.player(), pending.get().card(), Math.max(0, remaining)));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    private static Optional<Rejection> placementRejection(
            GameState state, Catalog catalog, PlayerId player, UnitDefId unit, PlanetId planet, int areaIndex) {
        PlanetDef def = catalog.planets().get(new PlanetDefId(planet.name()));
        if (def == null || !GalaxyPlacementQuery.placedPlanets(state).contains(planet)
                || areaIndex < 0 || areaIndex >= def.areaCount()) {
            return Optional.of(new Rejection.AreaIndexOutOfRange(planet, areaIndex, RuleId.LEAD_BW_050));
        }
        if (!ConstructionQuery.isFriendlyArea(state, player, planet, areaIndex)) {
            return Optional.of(new Rejection.AreaNotFriendly(planet, areaIndex, RuleId.LEAD_BW_050));
        }
        // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
        UnitType type = catalog.units().get(unit).type();
        if (!AreaRestrictionQuery.permitsUnit(def.areas().get(areaIndex), type)) {
            return Optional.of(new Rejection.AreaRestrictsUnitType(planet, areaIndex, RuleId.UNIT_BW_015));
        }
        int limit = def.unitLimitPerArea().get(areaIndex);
        if (ConstructionQuery.effectiveUnitCountInArea(state, catalog, player, planet, areaIndex) + 1 > limit) {
            return Optional.of(new Rejection.AreaUnitLimitExceeded(planet, areaIndex, limit, RuleId.LEAD_BW_050));
        }
        int componentLimit = ComponentLimitQuery.unitComponentLimit(state, catalog, player, unit);
        if (ComponentLimitQuery.unitsInPlay(state, player, unit) >= componentLimit) {
            return Optional.of(new Rejection.UnitComponentLimitExceeded(unit, componentLimit, RuleId.UNIT_BG_050));
        }
        return Optional.empty();
    }

    // ---- Psi-Disruptor ----

    /**
     * The card's holder chooses a planet holding at least one unit he controls; every opponent with
     * units there is queued to retreat, seating order from the first player, and any opponent
     * without a legal destination loses his units at once ({@link #advanceRetreats}).
     */
    static Decider.DecideOutcome decideChoosePsiDisruptorPlanet(
            GameState state, Catalog catalog, Command.ChoosePsiDisruptorPlanet command) {
        Optional<Frame.PendingPsiDisruptor> pending = regroupingFrame(state)
                .flatMap(Frame.RegroupingFrame::pendingPsiDisruptor)
                .filter(p -> p instanceof Frame.PendingPsiDisruptor.ChoosingPlanet && p.player().equals(command.player()));
        if (pending.isEmpty()) {
            return refused(new Rejection.NoPsiDisruptorDecisionPending(command.player(), RuleId.LEAD_BW_050));
        }
        if (TerranLeadershipQuery.unitsControlledOnPlanet(state, command.player(), command.planet()).isEmpty()) {
            return refused(new Rejection.NoFriendlyUnitOnPlanet(command.planet(), RuleId.LEAD_BW_050));
        }
        PVector<PlayerId> queue =
                TerranLeadershipQuery.psiDisruptorRetreatQueue(state, command.player(), command.planet());
        List<Event> events = new ArrayList<>();
        events.add(new Event.PsiDisruptorPlanetChosen(command.player(), command.planet(), queue));
        events.addAll(advanceRetreats(Applier.applyAll(state, events), catalog));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * ({@code BTL-BG-300}/{@code 310}) the queue's head retreats every unit he controls on the
     * chosen planet to one friendly-or-empty area across a route carrying his own transport; as
     * many as the area admits (ground/flying restriction, unit limit), in his order, move — the rest
     * are destroyed, the same admit-or-destroy split a battle retreat uses.
     */
    static Decider.DecideOutcome decideRetreatFromPsiDisruptor(
            GameState state, Catalog catalog, Command.RetreatFromPsiDisruptor command) {
        Optional<Frame.PendingPsiDisruptor.Retreating> pending = regroupingFrame(state)
                .flatMap(Frame.RegroupingFrame::pendingPsiDisruptor)
                .filter(p -> p instanceof Frame.PendingPsiDisruptor.Retreating r
                        && !r.retreatQueue().isEmpty() && r.retreatQueue().get(0).equals(command.player()))
                .map(Frame.PendingPsiDisruptor.Retreating.class::cast);
        if (pending.isEmpty()) {
            return refused(new Rejection.NoPsiDisruptorDecisionPending(command.player(), RuleId.BTL_BG_300));
        }
        PlanetId planet = pending.get().planet();
        List<UnitId> units = command.units();
        Set<UnitId> expected = new HashSet<>(
                TerranLeadershipQuery.unitsControlledOnPlanet(state, command.player(), planet));
        if (units.size() != expected.size() || !expected.equals(new HashSet<>(units))) {
            return refused(new Rejection.PsiDisruptorRetreatUnitsMismatch(planet, RuleId.BTL_BG_300));
        }
        RouteId route = command.route();
        if (!ConstructionQuery.routeConnectsToPlanet(state, route, planet)) {
            return refused(new Rejection.RouteNotConnected(route, RuleId.BTL_BG_300));
        }
        if (!ConstructionQuery.hasOwnTransportOnRoute(state, command.player(), route)) {
            return refused(new Rejection.NoFriendlyTransportOnRoute(route, RuleId.BTL_BG_300));
        }
        Optional<PlanetId> destination = ConstructionQuery.otherEndOfRoute(state, route, planet);
        if (destination.isEmpty() || destination.get().equals(planet)) {
            return refused(new Rejection.RouteNotConnected(route, RuleId.BTL_BG_300));
        }
        PlanetDef destDef = catalog.planets().get(new PlanetDefId(destination.get().name()));
        if (command.destAreaIndex() < 0 || command.destAreaIndex() >= destDef.areaCount()) {
            return refused(new Rejection.AreaIndexOutOfRange(destination.get(), command.destAreaIndex(), RuleId.BTL_BG_300));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, command.player(), destination.get(), command.destAreaIndex())) {
            return refused(new Rejection.AreaOccupiedByEnemy(destination.get(), command.destAreaIndex(), RuleId.BTL_BG_300));
        }

        AreaDef destArea = destDef.areas().get(command.destAreaIndex());
        int limit = destDef.unitLimitPerArea().get(command.destAreaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(
                state, catalog, command.player(), destination.get(), command.destAreaIndex());
        int capacity = Math.max(0, limit - occupied);
        int placed = 0;
        List<Event> events = new ArrayList<>();
        for (UnitId unit : units) {
            // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
            UnitType type = catalog.units().get(unit.type()).type();
            if (AreaRestrictionQuery.permitsUnit(destArea, type) && placed < capacity) {
                placed++;
                events.add(new Event.UnitMoved(unit, destination.get(), command.destAreaIndex()));
            } else {
                // RuleId.BTL_BG_310: a unit that cannot retreat is destroyed.
                events.add(new Event.UnitDestroyed(command.player(), unit,
                        BattleOutcomeDecider.couldNotEnter(destArea, type)));
            }
        }
        events.add(new Event.PsiDisruptorRetreatResolved(command.player()));
        events.addAll(advanceRetreats(Applier.applyAll(state, events), catalog));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * The open card's next step if nobody has to be asked for it: with no unit left its holder can't
     * choose a planet any more, and the retreats go on as {@link #advanceRetreats} finds them now.
     */
    static List<Event> closePsiDisruptor(GameState state, Catalog catalog) {
        boolean noPlanetLeft = regroupingFrame(state)
                .flatMap(Frame.RegroupingFrame::pendingPsiDisruptor)
                .filter(pending -> pending instanceof Frame.PendingPsiDisruptor.ChoosingPlanet
                        && TerranLeadershipQuery.planetsWithControlledUnits(state, pending.player()).isEmpty())
                .isPresent();
        if (noPlanetLeft) {
            PlayerId holder = regroupingFrame(state).orElseThrow().pendingPsiDisruptor().orElseThrow().player();
            return List.of(new Event.PsiDisruptorResolved(holder));
        }
        return advanceRetreats(state, catalog);
    }

    /**
     * Walks the retreat queue from its head: an opponent with no units left there is simply popped;
     * one with no legal destination ({@code BTL-BG-310}: "e.g. if there is no eligible retreat
     * area") loses every unit there without being asked; the first opponent who has a choice to
     * make stops the walk. An empty queue resolves the card.
     */
    private static List<Event> advanceRetreats(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        GameState working = state;
        while (true) {
            Optional<Frame.PendingPsiDisruptor.Retreating> pending = regroupingFrame(working)
                    .flatMap(Frame.RegroupingFrame::pendingPsiDisruptor)
                    .filter(Frame.PendingPsiDisruptor.Retreating.class::isInstance)
                    .map(Frame.PendingPsiDisruptor.Retreating.class::cast);
            if (pending.isEmpty()) {
                return events;
            }
            if (pending.get().retreatQueue().isEmpty()) {
                events.add(new Event.PsiDisruptorResolved(pending.get().player()));
                return events;
            }
            PlayerId head = pending.get().retreatQueue().get(0);
            PlanetId planet = pending.get().planet();
            List<UnitId> units = TerranLeadershipQuery.unitsControlledOnPlanet(working, head, planet);
            List<Event> step = new ArrayList<>();
            if (!units.isEmpty()) {
                if (!TerranLeadershipQuery.psiDisruptorRetreatDestinations(working, catalog, head, planet).isEmpty()) {
                    return events;
                }
                for (UnitId unit : units) {
                    step.add(new Event.UnitDestroyed(
                            head, unit, new UnitLossCause.CouldNotLeave(UnitLossCause.Obstacle.NO_AREA)));
                }
            }
            step.add(new Event.PsiDisruptorRetreatResolved(head));
            events.addAll(step);
            working = Applier.applyAll(working, step);
        }
    }

    // ---- helpers ----

    /**
     * The top-of-stack {@code Frame.RegroupingFrame}, when it is the top frame — every decision
     * these cards open is answered only while nothing (e.g. a Gantrithor retaliation) sits above it.
     */
    static Optional<Frame.RegroupingFrame> regroupingFrame(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.RegroupingFrame frame) {
            return Optional.of(frame);
        }
        return Optional.empty();
    }

    private static Decider.DecideOutcome refused(Rejection rejection) {
        return new Decider.DecideOutcome.Refused(rejection);
    }
}
