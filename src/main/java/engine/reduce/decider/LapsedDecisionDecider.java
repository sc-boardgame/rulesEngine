package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.LeadershipCardEffect;
import engine.command.Command;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.EventCardTurnQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.RoundQuery;
import engine.query.ScenarioQuery;
import engine.query.StageThreeLeadershipQuery;
import engine.query.TerranLeadershipQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * Closes what the game would otherwise wait for in vain: every decision of an eliminated player
 * ({@code RuleId.WIN_BG_100}: he "may not otherwise affect the game"), and every open Leadership
 * card decision its owner has no legal way left to make. {@code Decider#fireAutoTransition} asks here
 * before it goes on with the frame on top of the stack.
 */
final class LapsedDecisionDecider {

    private LapsedDecisionDecider() {
    }

    /**
     * {@code RuleId.WIN_BG_100}: the order or hero ability an eliminated player has open ends at once.
     * The order never goes to his Special Order Pool, like his orders still in the stacks. A battle he
     * lost his last unit in goes on to its end, and he passes wherever it would ask him.
     */
    static List<Event> closeEliminatedPlayersFrame(GameState state, Catalog catalog) {
        return switch (state.flow().stack().get(0)) {
            case Frame.BuildFrame frame when isOut(state, frame.order().owner()) ->
                    LeadershipChoiceQuery.isLeadershipBuildOrder(frame.order())
                            ? List.of(new Event.LeadershipBuildOrderFinished(frame.order()),
                                    new Event.WorkersRetrieved(frame.order().owner()))
                            : returned(frame.order(), frame.planet());
            case Frame.MobilizeFrame frame when isOut(state, frame.order().owner()) ->
                    returned(frame.order(), frame.planet());
            case Frame.ResearchFrame frame when isOut(state, frame.order().owner()) ->
                    returned(frame.order(), frame.planet());
            case Frame.HeroRetaliationFrame frame when isOut(state, frame.player()) ->
                    List.of(new Event.HeroRetaliationDeclined(frame.player()));
            case Frame.BattleFrame frame when isOut(state, frame.attacker()) ->
                    passInBattle(state, catalog, frame, frame.attacker());
            case Frame.BattleFrame frame when isOut(state, frame.defender()) ->
                    passInBattle(state, catalog, frame, frame.defender());
            default -> List.of();
        };
    }

    /** What {@code player}, who has no unit left to decide about, may still do: only pass or confirm. */
    private static List<Event> passInBattle(
            GameState state, Catalog catalog, Frame.BattleFrame frame, PlayerId player) {
        OrderId order = frame.order();
        List<Command> passes = new ArrayList<>(List.of(
                new Command.PassStartOfBattleAbilities(player, order),
                new Command.ConfirmArrangement(player, order),
                new Command.ConfirmSupport(player, order),
                new Command.ConfirmCardPlacement(player, order)));
        frame.resolvingSkirmish().ifPresent(resolving ->
                passes.add(new Command.DeclineRecharge(player, order, resolving.skirmishIndex())));
        BattleQuery.unresolvedSkirmishIndices(frame).stream().findFirst().ifPresent(skirmish ->
                passes.add(new Command.ResolveSkirmish(player, order, skirmish)));
        for (Command pass : passes) {
            if (Decider.dispatch(state, catalog, pass) instanceof Decider.DecideOutcome.Decided decided) {
                return decided.events();
            }
        }
        return List.of();
    }

    private static List<Event> returned(OrderId order, PlanetId planet) {
        return List.of(new Event.OrderReturned(order, planet));
    }

    private static boolean isOut(GameState state, PlayerId player) {
        Player seated = state.players().get(player);
        return seated != null && seated.eliminated() && !ScenarioQuery.isUnplayedOvermind(state, player);
    }

    /** Everything the open {@code frame} waits for that nobody can or may decide any more. */
    static List<Event> closeRegroupingDecisions(GameState state, Catalog catalog, Frame.RegroupingFrame frame) {
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            if (state.players().get(player) != null && state.players().get(player).eliminated()) {
                List<Event> dropped = dropDecisionsOf(state, catalog, player);
                if (!dropped.isEmpty()) {
                    return dropped;
                }
            }
        }
        List<Event> events = new ArrayList<>();
        frame.pendingFreeUnitPlacement()
                .filter(pending -> !TerranLeadershipQuery.hasLegalFreeUnitPlacement(state, catalog, pending.player(),
                        TerranLeadershipQuery.freeUnitEffect(catalog, pending.card()).eligibleUnits()))
                .ifPresent(pending -> events.add(new Event.FreeUnitPlacementEnded(
                        pending.player(), pending.card(), pending.remaining())));
        frame.pendingInstallationDecision()
                .filter(pending -> !LeadershipChoiceQuery.hasLegalInstallationArea(
                        state, catalog, pending.player(), pending.installation()))
                .ifPresent(pending -> events.add(new Event.LeadershipCardDecisionLapsed(pending.player(),
                        LeadershipChoiceQuery.cardWithEffect(state, catalog, pending.player(), LeadershipCardEffect
                                .PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay.class).orElseThrow())));
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            if (frame.pendingLeadershipCardResolutions().contains(player)
                    && !StageThreeLeadershipQuery.hasFriendlyUnitOnBoard(state, player)
                    && StageThreeLeadershipQuery.stageThreeEffect(state, catalog, player, LeadershipCardEffect
                            .SacrificesUnitToDestroyAllUnitsInAreaOnSamePlanet.class).isPresent()) {
                LeadershipCardId card = StageThreeLeadershipQuery.stageThreeCard(state, player).orElseThrow().card();
                events.add(new Event.LeadershipCardDecisionLapsed(player, card));
            }
        }
        events.addAll(TerranLeadershipDecider.closePsiDisruptor(state, catalog));
        return events;
    }

    /**
     * {@code RuleId.WIN_BG_100}: takes the eliminated {@code player} off everything the Regrouping
     * Phase waits for, and discards his unplayed Event cards. If the others had only waited for his
     * Leadership card, they reveal theirs now.
     */
    private static List<Event> dropDecisionsOf(GameState state, Catalog catalog, PlayerId player) {
        List<Event> events = new ArrayList<>();
        PSet<EventCardId> unplayed = HashTreePSet.from(EventCardTurnQuery.heldRevealedCards(state, player));
        Optional<EventCardId> drawn = EventCardTurnQuery.pendingRecursiveResolution(state, player);
        if (drawn.isPresent()) {
            unplayed = unplayed.plus(drawn.get());
        }
        if (!unplayed.isEmpty()) {
            events.add(new Event.EventCardsDiscardedUnexecuted(player, unplayed));
        }
        Event dropped = new Event.RegroupingDecisionsDropped(player);
        GameState after = Applier.apply(state, dropped);
        if (after.flow().equals(state.flow())) {
            return events;
        }
        events.add(dropped);
        Optional<PendingLeadershipChoice> choice = LeadershipChoiceQuery.pendingChoice(after);
        if (choice.isPresent() && choice.get().awaiting().isEmpty()) {
            events.addAll(LeadershipDecider.closeRoster(Applier.applyAll(state, events), catalog));
        }
        return events;
    }
}
