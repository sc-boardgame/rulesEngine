package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.ScenarioQuery;
import engine.query.StageThreeLeadershipQuery;
import engine.query.UnitLocationQuery;
import engine.query.UnitQuery;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RouteId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The BW11 Stage III Leadership cards' own rule evaluation — the four Protoss cards so far:
 * Destiny, The Will Of The Conclave (Aldaris), Return To Aiur and Ultimate Sacrifice (Tassadar).
 * {@code LeadershipDecider#resolveEffect} delegates each card's reveal-time resolution to {@link
 * #resolveEffect}; {@code RegroupingDecider} consults {@link #victoryCheckSkip} at Steps 7/8 and
 * {@link #doubledPlacementSchedule} at Step 10. Every card cites {@code RuleId.LEAD_BW_010} (a
 * one-time ability) and {@code RuleId.LEAD_BW_050} (takes effect immediately, then is removed) —
 * none of the four has a rule ID of its own in {@code docs/rules.md}.
 */
final class StageThreeLeadershipDecider {

    /** Return To Aiur's protection lasts through this Regrouping Phase's end and the next round's. */
    static final int TRANSPORT_IMMUNITY_REGROUPING_PHASES = 2;

    private StageThreeLeadershipDecider() {
    }

    /**
     * {@code RuleId.LEAD_BW_050}: the reveal-time resolution of one of the four Protoss Stage III
     * effects. Destiny and The Will Of The Conclave resolve nothing now — their effects are read
     * from {@code Frame.RegroupingFrame.leadershipCardsRevealedThisPhase} later in the same
     * Regrouping Phase. Return To Aiur's protection starts this instant; its placement, like
     * Ultimate Sacrifice's own choice, is opened as a post-reveal decision.
     */
    static List<Event> resolveEffect(
            GameState state, PlayerId player, LeadershipCardId cardId, LeadershipCardEffect effect) {
        return switch (effect) {
            case LeadershipCardEffect.DoublesOrderPlacementNextPlanningPhase ignored -> List.of();
            case LeadershipCardEffect.SkipsThisRegroupingPhaseVictoryChecks ignored -> List.of();
            case LeadershipCardEffect.PlacesTransportsAndGrantsTransportImmunityNextRound ignored -> List.of(
                    new Event.TransportImmunityGranted(player, cardId, TRANSPORT_IMMUNITY_REGROUPING_PHASES),
                    new Event.LeadershipCardResolutionPending(player, cardId));
            // Nothing to pay with, nothing opens — the same "nothing to offer, nothing opens" shape
            // The Norad II's own Combat-deck search uses for an empty draw pile.
            case LeadershipCardEffect.SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet ignored ->
                    StageThreeLeadershipQuery.hasFriendlyUnitOnBoard(state, player)
                            ? List.of(new Event.LeadershipCardResolutionPending(player, cardId))
                            : List.of();
            default -> throw new IllegalArgumentException("Not a Protoss Stage III effect: " + effect);
        };
    }

    /**
     * (Return To Aiur) {@code command.player()} — still on the open {@code Frame.RegroupingFrame
     * .pendingLeadershipCardResolutions} roster — first voluntarily destroys {@code
     * command.destroyedFirst()}, then places a free transport on each of {@code command.routes()}.
     * Destroying first is only legal when he "cannot place all" of the card's transports as things
     * stand (too few unbuilt transports, or too few routes still free of his own). Every placement
     * obeys {@code RuleId.BLD_BG_100} (one own transport per route) and {@code RuleId.UNIT_BG_050}
     * (the transport component limit), measured after the voluntary destruction.
     */
    static Decider.DecideOutcome decideUseReturnToAiur(GameState state, Catalog catalog, Command.UseReturnToAiur command) {
        Optional<LeadershipCardEffect.PlacesTransportsAndGrantsTransportImmunityNextRound> effect =
                pendingEffect(state, catalog, command.player(),
                        LeadershipCardEffect.PlacesTransportsAndGrantsTransportImmunityNextRound.class);
        if (effect.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoLeadershipCardResolutionPending(command.player(), RuleId.LEAD_BW_050));
        }
        LeadershipCardId card = StageThreeLeadershipQuery.stageThreeCard(state, command.player()).orElseThrow().card();
        int maxTransports = effect.get().maxTransports();
        if (command.routes().size() > maxTransports) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.IllegalLeadershipCardResolution(card, RuleId.LEAD_BW_050));
        }
        for (TransportId transport : command.destroyedFirst()) {
            if (!transport.owner().equals(command.player()) || !state.transports().containsKey(transport)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.TransportNotOwnedByPlayer(transport, RuleId.UNIT_BG_070));
            }
        }
        Player player = state.players().get(command.player());
        int limit = ComponentLimitQuery.transportComponentLimit(state, catalog, player);
        int inPlay = ComponentLimitQuery.transportsInPlay(state, command.player());
        if (!command.destroyedFirst().isEmpty()
                && placeableWithoutDestroying(state, command.player(), limit, inPlay) >= maxTransports) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.IllegalLeadershipCardResolution(card, RuleId.LEAD_BW_050));
        }
        for (RouteId route : command.routes()) {
            if (!state.routes().containsKey(route)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.IllegalLeadershipCardResolution(card, RuleId.LEAD_BW_050));
            }
            Optional<TransportId> own = ConstructionQuery.ownTransportOnRoute(state, command.player(), route);
            if (own.isPresent() && !command.destroyedFirst().contains(own.get())) {
                return new Decider.DecideOutcome.Refused(new Rejection.TransportAlreadyOnRoute(route, RuleId.BLD_BG_100));
            }
        }
        if (inPlay - command.destroyedFirst().size() + command.routes().size() > limit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.TransportComponentLimitExceeded(limit, RuleId.UNIT_BG_050));
        }

        List<Event> events = new ArrayList<>();
        command.destroyedFirst().stream()
                .sorted(Comparator.comparingInt(TransportId::index))
                .forEach(transport -> events.add(new Event.TransportDestroyed(command.player(), transport)));
        int nextIndex = state.transports().keySet().stream()
                .filter(id -> id.owner().equals(command.player()))
                .mapToInt(TransportId::index)
                .max().orElse(-1) + 1;
        Map<TransportId, RouteId> placed = new LinkedHashMap<>();
        for (RouteId route : command.routes().stream().sorted(Comparator.comparingInt(RouteId::index)).toList()) {
            placed.put(new TransportId(command.player(), nextIndex++), route);
        }
        events.add(new Event.TransportsPlacedByLeadershipCard(command.player(), card, placed));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Return To Aiur) how many transports {@code player} could place right now without destroying
     * any: his unbuilt transports, capped by the routes still free of his own transport.
     */
    static int placeableWithoutDestroying(GameState state, PlayerId player, int limit, int inPlay) {
        long freeRoutes = state.routes().keySet().stream()
                .filter(route -> !ConstructionQuery.hasOwnTransportOnRoute(state, player, route))
                .count();
        return (int) Math.min(limit - inPlay, freeRoutes);
    }

    /**
     * (Ultimate Sacrifice) {@code command.player()} — still on the open {@code
     * Frame.RegroupingFrame.pendingLeadershipCardResolutions} roster — destroys {@code
     * command.sacrificed()}, a unit he controls on the board ({@code RuleId.CORE_BG_060}), then
     * every other unit, friendly or enemy, in {@code command.areaIndex()} of that unit's own planet.
     * Heroes are never casualties of the wipe (owner ruling, extending {@code RuleId.HERO_BW_070});
     * a hero may still be the sacrificed unit, since paying the cost is voluntary destruction.
     */
    static Decider.DecideOutcome decideUseUltimateSacrifice(
            GameState state, Catalog catalog, Command.UseUltimateSacrifice command) {
        if (pendingEffect(state, catalog, command.player(),
                LeadershipCardEffect.SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet.class).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoLeadershipCardResolutionPending(command.player(), RuleId.LEAD_BW_050));
        }
        LeadershipCardId card = StageThreeLeadershipQuery.stageThreeCard(state, command.player()).orElseThrow().card();
        Unit sacrificed = state.units().get(command.sacrificed());
        if (sacrificed == null || sacrificed.inArea().isEmpty()
                || !UnitQuery.controllerOf(sacrificed).equals(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.IllegalLeadershipCardResolution(card, RuleId.LEAD_BW_050));
        }
        PlanetId planet = sacrificed.inArea().get().planet();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        if (command.areaIndex() < 0 || command.areaIndex() >= planetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(planet, command.areaIndex(), RuleId.LEAD_BW_050));
        }

        UnitLossCause cause =
                new UnitLossCause.CardEffect(command.player(), Optional.empty(), Optional.empty());
        List<Event> events = new ArrayList<>();
        events.add(new Event.UnitDestroyed(command.player(), command.sacrificed(), cause));
        events.add(new Event.UltimateSacrificeResolved(
                command.player(), card, command.sacrificed(), planet, command.areaIndex()));
        state.units().values().stream()
                .filter(unit -> !unit.id().equals(command.sacrificed())
                        && !UnitQuery.isHero(unit)
                        && UnitLocationQuery.isInArea(unit, planet, command.areaIndex()))
                .sorted(Comparator.comparing((Unit unit) -> unit.id().owner().leader())
                        .thenComparing(unit -> unit.id().type().key())
                        .thenComparingInt(unit -> unit.id().index()))
                .forEach(unit -> events.add(new Event.UnitDestroyed(
                        UnitQuery.controllerOf(unit), unit.id(), cause)));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (The Will Of The Conclave) {@code command.player()} — at the head of {@code
     * Frame.PlanningFrame.pending} on the optional second entry of one of his doubled turns —
     * skips that bonus placement, ending the Planning Phase just as {@code RuleId.PLAN_BG_020}'s
     * own last placement would ({@code PlanningDecider.planningTurnTail}) if it was the last entry.
     */
    static Decider.DecideOutcome decideDeclineBonusOrderPlacement(
            GameState state, Catalog catalog, Command.DeclineBonusOrderPlacement command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame frame)
                || !frame.pendingPreemptiveActionChoices().isEmpty()
                || !isOnBonusPlacement(frame, command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoBonusOrderPlacementPending(command.player(), RuleId.PLAN_BG_020));
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.BonusOrderPlacementDeclined(command.player()));
        events.addAll(PlanningDecider.planningTurnTail(state, catalog, frame));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * Whether the head of {@code frame.pending()} is the optional second entry of one of {@code
     * player}'s doubled turns: his entries come in adjacent pairs, each turn popping exactly one
     * entry, so an odd count of his entries still pending means the head is a pair's second half.
     */
    static boolean isOnBonusPlacement(Frame.PlanningFrame frame, PlayerId player) {
        if (frame.pending().isEmpty() || !frame.pending().get(0).equals(player)
                || !frame.doubleOrderPlacers().contains(player)) {
            return false;
        }
        long remaining = frame.pending().stream().filter(player::equals).count();
        return remaining % 2 == 1;
    }

    /**
     * (Destiny, {@code RuleId.REGR_BW_015} Steps 7/8) the event to emit in place of both victory
     * checks when a Destiny card was revealed during this same Regrouping Phase — empty otherwise.
     */
    static Optional<Event> victoryCheckSkip(GameState state, Catalog catalog) {
        return StageThreeLeadershipQuery.revealedThisPhaseWith(
                        state, catalog, LeadershipCardEffect.SkipsThisRegroupingPhaseVictoryChecks.class)
                .stream().findFirst()
                .map(holder -> new Event.VictoryChecksSkippedByLeadershipCard(holder.player(), holder.card()));
    }

    /**
     * (The Will Of The Conclave, {@code RuleId.PLAN_BG_020}) {@code schedule} with each entry of
     * every holder who revealed the card during this same Regrouping Phase doubled in place — the
     * pair's second entry is the optional bonus placement.
     */
    static PVector<PlayerId> doubledPlacementSchedule(
            PVector<PlayerId> schedule, Collection<PlayerId> doublePlacers) {
        if (doublePlacers.isEmpty()) {
            return schedule;
        }
        List<PlayerId> doubled = new ArrayList<>();
        for (PlayerId entry : schedule) {
            doubled.add(entry);
            if (doublePlacers.contains(entry)) {
                doubled.add(entry);
            }
        }
        return TreePVector.from(doubled);
    }

    /** The Will Of The Conclave holders whose doubled placement the next Planning Phase grants. */
    static List<StageThreeLeadershipQuery.Holder> doubleOrderPlacementHolders(GameState state, Catalog catalog) {
        return StageThreeLeadershipQuery.revealedThisPhaseWith(
                state, catalog, LeadershipCardEffect.DoublesOrderPlacementNextPlanningPhase.class);
    }

    /**
     * (Return To Aiur) one {@code Event.TransportImmunityCountedDown} per protected player, emitted
     * as a Regrouping Phase ends (Step 10).
     */
    static List<Event> transportImmunityCountdown(GameState state) {
        List<Event> events = new ArrayList<>();
        state.transportImmunity().entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(PlayerId::leader)))
                .forEach(entry -> events.add(new Event.TransportImmunityCountedDown(entry.getKey(), entry.getValue() - 1)));
        return events;
    }

    /**
     * (Return To Aiur) whether {@code transport} may be destroyed involuntarily right now ({@code
     * RuleId.CORE_BG_090}'s unsupported-transport check, Stellar Maelstrom, …).
     */
    static boolean isInvoluntarilyDestructible(GameState state, Transport transport) {
        return !StageThreeLeadershipQuery.hasTransportImmunity(state, transport.id().owner())
                // RuleId.SCEN_BW_560: "these transports cannot be destroyed".
                && !ScenarioQuery.isUnplayedOvermind(state, transport.id().owner());
    }

    private static <T extends LeadershipCardEffect> Optional<T> pendingEffect(
            GameState state, Catalog catalog, PlayerId player, Class<T> effectType) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)
                || !frame.pendingLeadershipCardResolutions().contains(player)) {
            return Optional.empty();
        }
        return StageThreeLeadershipQuery.stageThreeEffect(state, catalog, player, effectType);
    }
}
