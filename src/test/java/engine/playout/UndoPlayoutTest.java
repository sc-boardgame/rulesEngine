package engine.playout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Stage;
import engine.command.Command;
import engine.event.Event;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.Ruleset;
import engine.state.Variant;
import engine.view.EventRedactor;
import engine.view.PlayerView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.VAR_BG_150} in whole random games: undoing a move leads back to exactly the position
 * before it, and a move that can be undone showed nobody anything hidden.
 */
class UndoPlayoutTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final Engine ENGINE = new EngineImpl(CATALOG);

    private static final int STEP_CAP = 2_500;

    /** How often a player undoes a move he may undo. */
    private static final double UNDO = 0.3;

    private record Config(int players, boolean broodWar, Set<Variant> variants, int seeds) {
    }

    private static final List<Config> GATED = List.of(
            new Config(2, false, Set.of(), 8),
            new Config(2, true, Set.of(), 8),
            new Config(3, true, Set.of(), 4),
            new Config(4, true, Set.of(Variant.TEAM_PLAY, Variant.RANDOMIZED_FACTIONS), 2),
            new Config(2, true, Set.of(Variant.SURVIVAL), 2),
            new Config(3, true, Set.of(Variant.TRUMP_CARD), 3),
            new Config(2, true, Set.of(Variant.DESPERATE_ALLIANCE), 2));

    @TestFactory
    Stream<DynamicTest> undoingLeadsBackAndGivesNothingAway() {
        return GATED.stream().map(config -> DynamicTest.dynamicTest(
                config.players() + " players, " + (config.broodWar() ? "Brood War" : "base game") + ", "
                        + config.variants() + ", seeds 1-" + config.seeds(),
                () -> {
                    Map<String, Integer> undone = new HashMap<>();
                    for (long seed = 1; seed <= config.seeds(); seed++) {
                        play(config, seed, undone);
                    }
                    assertTrue(undone.size() > 10, () -> "hardly anything was undone: " + undone);
                }));
    }

    private static void play(Config config, long seed, Map<String, Integer> undone) {
        List<PlayerId> seats = new ArrayList<>();
        for (int i = 1; i <= config.players(); i++) {
            seats.add(new PlayerId("player" + i));
        }
        Ruleset ruleset = new Ruleset(config.broodWar(), HashTreePSet.from(config.variants()).plus(Variant.UNDO));
        GameState state = GameState.newGame(TreePVector.from(seats), ruleset, seed);
        Random pick = new Random(seed);
        for (int step = 0; step < STEP_CAP && !(state.flow().stack().get(0) instanceof Frame.GameOverFrame); step++) {
            GameState before = state;
            Command command = randomMove(before, seats, pick);
            ReduceResult.Reduced reduced = reduced(before, command);
            state = reduced.state();
            PlayerId actor = command.player();
            int undoable = ENGINE.viewFor(state, actor).undoableMoves();
            if (undoable == 0) {
                assertTrue(state.undoPoints().isEmpty(), () -> "points of nobody after " + command);
                continue;
            }
            assertInstanceOf(Event.UndoPointSet.class, reduced.events().get(0));
            assertTrue(reduced.events().stream().noneMatch(Event.OrderRevealed.class::isInstance), command::toString);
            assertNothingWasSeen(before, command, reduced, seats, pick);

            ReduceResult.Reduced back = reduced(state, new Command.Undo(actor));
            assertEquals(List.of(new Event.MoveUndone(actor)), back.events());
            // A point of somebody else's was dropped by the move and doesn't come back.
            assertEquals(withoutUndoPoints(before), withoutUndoPoints(back.state()), () -> "after undoing " + command);
            assertEquals(undoable - 1, back.state().undoPoints().size(), command::toString);
            if (pick.nextDouble() < UNDO) {
                undone.merge(command.getClass().getSimpleName(), 1, Integer::sum);
                state = back.state();
            }
        }
    }

    private static Command randomMove(GameState state, List<PlayerId> seats, Random pick) {
        List<List<Command>> offers = new ArrayList<>();
        for (PlayerId seat : seats) {
            List<Command> legal = ENGINE.legalCommands(state, ENGINE.actingAs(state, seat));
            List<Command> useful = legal.stream()
                    .filter(command -> !command.getClass().getSimpleName().matches("(Un(pair|assign|place)|Destroy).*")).toList();
            if (!legal.isEmpty()) {
                offers.add(useful.isEmpty() ? legal : useful);
            }
        }
        assertTrue(!offers.isEmpty(), () -> "nobody can move in " + state.flow().stack().get(0));
        List<Command> legal = offers.get(pick.nextInt(offers.size()));
        return legal.get(pick.nextInt(legal.size()));
    }

    private static ReduceResult.Reduced reduced(GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, command), command::toString);
    }

    /**
     * Deals everything a player can't see again and makes the same move: if he then sees something else,
     * the move showed him something.
     */
    private static void assertNothingWasSeen(
            GameState before, Command command, ReduceResult.Reduced reduced, List<PlayerId> seats, Random random) {
        for (PlayerId seat : seats) {
            PlayerId viewer = ENGINE.actingAs(before, seat);
            GameState other = dealtAgain(before, viewer, command.player(), random);
            PlayerView known = ENGINE.viewFor(before, viewer);
            assertEquals(known, ENGINE.viewFor(other, viewer), "the other deal must look the same");
            ReduceResult.Reduced otherwise = reduced(other, command);
            assertEquals(ENGINE.viewFor(reduced.state(), viewer), ENGINE.viewFor(otherwise.state(), viewer),
                    () -> viewer + " saw something by " + command);
            assertEquals(reduced.events().stream().map(event -> EventRedactor.redact(event, viewer)).toList(),
                    otherwise.events().stream().map(event -> EventRedactor.redact(event, viewer)).toList(),
                    () -> viewer + " saw something by " + command);
        }
    }

    /** {@code state} with another random generator, Event deck and Combat decks, and other hands of the viewer's idle opponents. */
    private static GameState dealtAgain(GameState state, PlayerId viewer, PlayerId actor, Random random) {
        Map<PlayerId, Player> players = new HashMap<>(state.players());
        boolean searching = state.flow().stack().get(0) instanceof Frame.RegroupingFrame frame
                && !frame.pendingCombatDeckSearch().isEmpty();
        if (!searching) {
            players.replaceAll((id, player) -> dealtAgain(player, !id.equals(viewer) && !id.equals(actor), random));
        }
        return new GameState(
                state.flow(), Rng.seeded(random.nextLong()), state.ruleset(), HashTreePMap.from(players), state.planets(),
                state.routes(), state.units(), state.orders(), state.orderStacks(), state.bases(), state.installations(),
                state.transports(), state.resourceCards(), state.eventCards(),
                TreePVector.from(shuffledWithinStages(state.eventDeck(), random)), state.guardTokens(),
                state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(),
                state.undoPoints());
    }

    private static Player dealtAgain(Player player, boolean handToo, Random random) {
        List<CardId> pile = new ArrayList<>(player.combatCardDrawPile());
        List<CardId> hand = new ArrayList<>(player.hand());
        if (handToo) {
            pile.addAll(hand);
        }
        Collections.shuffle(pile, random);
        if (handToo) {
            List<CardId> newHand = pile.subList(0, hand.size());
            hand = new ArrayList<>(newHand);
            newHand.clear();
        }
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(), player.buildingLevels(),
                player.moduleCounts(), TreePVector.from(pile), HashTreePSet.from(hand), player.discardPile(),
                player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(), player.resourceTokens(),
                player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(), player.specialOrderPool(),
                player.armedLeadershipCards(), player.lostComponents());
    }

    /** The printed stage is on a card's back, so everybody sees it. */
    private static List<EventCardId> shuffledWithinStages(List<EventCardId> deck, Random random) {
        List<EventCardId> shuffled = new ArrayList<>();
        for (int from = 0; from < deck.size(); ) {
            Stage stage = CATALOG.eventCards().get(deck.get(from)).stage();
            int to = from;
            while (to < deck.size() && CATALOG.eventCards().get(deck.get(to)).stage() == stage) {
                to++;
            }
            List<EventCardId> part = new ArrayList<>(deck.subList(from, to));
            Collections.shuffle(part, random);
            shuffled.addAll(part);
            from = to;
        }
        return shuffled;
    }

    private static GameState withoutUndoPoints(GameState state) {
        return new GameState(
                state.flow(), state.rng(), state.ruleset(), state.players(), state.planets(), state.routes(),
                state.units(), state.orders(), state.orderStacks(), state.bases(), state.installations(),
                state.transports(), state.resourceCards(), state.eventCards(), state.eventDeck(), state.guardTokens(),
                state.conquestPointTokens(), state.transportImmunity(), state.scenarioItems(), state.forfeited(),
                TreePVector.empty());
    }
}
