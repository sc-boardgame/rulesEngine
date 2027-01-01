package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.rules.RuleId;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.Ruleset;
import engine.state.Variant;
import engine.view.PlayerView;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * {@code Command.Undo} ({@code RuleId.VAR_BG_150}). Moves come from real games; whole games are in
 * {@code engine.playout.UndoPlayoutTest}.
 */
class UndoTest {

    private static final Engine ENGINE = new EngineImpl(CatalogFixtures.m1Stub());
    private static final PlayerId P1 = new PlayerId("player1");
    private static final PlayerId P2 = new PlayerId("player2");
    private static final PSet<Variant> ON = HashTreePSet.singleton(Variant.UNDO);

    /** A move out of a game: the state before it and after it. */
    private record Move(GameState before, Command command, GameState after, List<Event> events) {
        PlayerId player() {
            return command.player();
        }
    }

    @Test
    void movesAreUndoneOneAfterTheOtherTheLastOneFirst() {
        Move second = move(ON, Command.BuildUnit.class, move -> undoable(move.after(), move.player()) == 2);
        PlayerId player = second.player();

        GameState once = undo(second.after(), player);
        assertEquals(second.before(), once);
        assertEquals(1, undoable(once, player));

        GameState twice = undo(once, player);
        assertEquals(0, undoable(twice, player));
        assertTrue(twice.undoPoints().isEmpty());
        assertTrue(ENGINE.legalCommands(twice, player).stream().anyMatch(Command.ExecuteOrder.class::isInstance));
        assertEquals(new Rejection.NothingToUndo(player, RuleId.VAR_BG_150), refusal(twice, player));
    }

    @Test
    void whatWasPaidComesBack() {
        Move built = move(ON, Command.BuildUnit.class, _ -> true);

        GameState back = undo(built.after(), built.player());

        assertEquals(built.before(), back);
        assertTrue(built.after().units().size() > back.units().size());
    }

    /** Its cards are only shuffled into a deck, where nobody sees them. */
    @Test
    void aTechnologyCanBeGivenBack() {
        Move bought = move(ON, Command.PurchaseTechnology.class,
                move -> move.after().rng() != move.before().rng() && undoable(move.after(), move.player()) > 0);

        assertEquals(bought.before(), undo(bought.after(), bought.player()));
    }

    @Test
    void theOtherPlayerCanNotUndoIt() {
        Move built = move(ON, Command.BuildUnit.class, _ -> true);
        PlayerId other = built.player().equals(P1) ? P2 : P1;

        assertEquals(0, undoable(built.after(), other));
        assertEquals(new Rejection.NothingToUndo(other, RuleId.VAR_BG_150), refusal(built.after(), other));
    }

    @Test
    void theEndOfTheTurnIsFinal() {
        assertFinal(move(ON, Command.PlaceOrder.class, _ -> true));
        assertFinal(move(ON, Command.PassBuildStep.class,
                move -> move.events().stream().anyMatch(Event.ExecutionTurnAdvanced.class::isInstance)
                        && !move.before().undoPoints().isEmpty()));
    }

    /** The other players have seen it. */
    @Test
    void aRevealedOrderIsFinal() {
        Move revealed = move(ON, Command.RevealOrder.class, _ -> true);
        assertFinal(revealed);

        Move executed = move(ON, Command.ExecuteOrder.class, move -> undoable(move.after(), move.player()) > 0);
        GameState back = undo(executed.after(), executed.player());
        assertEquals(executed.before(), back);
        assertEquals(new Rejection.NothingToUndo(executed.player(), RuleId.VAR_BG_150), refusal(back, executed.player()));
    }

    @Test
    void whatShowedACardIsFinal() {
        Move drawn = move(ON, Command.DrawResearchCombatCards.class, move -> !move.before().undoPoints().isEmpty());

        assertFinal(drawn);
        assertInstanceOf(Event.UndoPointsCleared.class, drawn.events().get(0));
    }

    @Test
    void handingOverInABattleIsFinal() {
        assertFinal(move(ON, Command.ConfirmCardPlacement.class,
                move -> !move.before().undoPoints().isEmpty()));
    }

    @Test
    void theOtherPlayersMoveEndsIt() {
        Move answered = move(ON, Command.class, move -> !move.before().undoPoints().isEmpty()
                && !move.before().undoPoints().get(0).player().equals(move.player()));

        PlayerId first = answered.before().undoPoints().get(0).player();
        assertEquals(0, undoable(answered.after(), first));
        assertInstanceOf(Rejection.NothingToUndo.class, refusal(answered.after(), first));
    }

    @Test
    void withoutTheSettingNothingIsKept() {
        Move revealed = move(HashTreePSet.empty(), Command.RevealOrder.class, _ -> true);

        assertInstanceOf(Event.OrderRevealed.class, revealed.events().get(0));
        assertTrue(revealed.after().undoPoints().isEmpty());
        assertInstanceOf(Rejection.NothingToUndo.class, refusal(revealed.after(), revealed.player()));
    }

    /** Whoever picks among the legal commands must not go back and forth. */
    @Test
    void itIsNotOfferedButCounted() {
        Move built = move(ON, Command.BuildUnit.class, _ -> true);

        assertTrue(ENGINE.legalCommands(built.after(), built.player()).stream()
                .noneMatch(Command.Undo.class::isInstance));
        assertTrue(undoable(built.after(), built.player()) > 0);
    }

    /** An earlier position holds every hidden card of the game. */
    @Test
    void nobodySeesTheEarlierPositions() {
        Move built = move(ON, Command.BuildUnit.class, _ -> true);

        for (PlayerId seat : List.of(P1, P2)) {
            PlayerView view = ENGINE.viewFor(built.after(), seat);
            assertTrue(view.state().undoPoints().isEmpty());
        }
    }

    @Test
    void itSurvivesSaving() throws IOException, ClassNotFoundException {
        GameState state = move(ON, Command.BuildUnit.class, move -> undoable(move.after(), move.player()) == 2).after();

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(state);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertEquals(state, in.readObject());
        }
    }

    @Test
    void itGoesWithEveryGameMode() {
        assertEquals(Optional.empty(), new Ruleset(true, ON.plus(Variant.TRUMP_CARD)).violation(3));
        assertEquals(Optional.empty(), new Ruleset(true, ON.plus(Variant.SURVIVAL)).violation(2));
        assertEquals(Optional.empty(), new Ruleset(false, ON).violation(2));
    }

    private static void assertFinal(Move move) {
        assertTrue(move.after().undoPoints().isEmpty(), () -> "after " + move.command());
        assertInstanceOf(Rejection.NothingToUndo.class, refusal(move.after(), move.player()));
    }

    private static int undoable(GameState state, PlayerId player) {
        return ENGINE.viewFor(state, player).undoableMoves();
    }

    private static GameState undo(GameState state, PlayerId player) {
        ReduceResult.Reduced undone = reduced(state, new Command.Undo(player));
        assertEquals(List.of(new Event.MoveUndone(player)), undone.events());
        return undone.state();
    }

    /** The first move of that kind in some random games of two. */
    private static Move move(PSet<Variant> variants, Class<? extends Command> kind,
                             Predicate<Move> wanted) {
        for (long seed = 1; seed <= 30; seed++) {
            Random random = new Random(seed);
            GameState state = GameState.newGame(TreePVector.from(List.of(P1, P2)), new Ruleset(true, variants), seed);
            for (int i = 0; i < 1_000; i++) {
                List<Command> legal = new ArrayList<>();
                for (PlayerId seat : List.of(P1, P2)) {
                    ENGINE.legalCommands(state, seat).stream()
                            .filter(command -> !command.getClass().getSimpleName().startsWith("Destroy"))
                            .forEach(legal::add);
                }
                if (legal.isEmpty()) {
                    break;
                }
                List<Command> ofKind = legal.stream().filter(kind::isInstance).toList();
                List<Command> from = ofKind.isEmpty() ? legal : ofKind;
                Command command = from.get(random.nextInt(from.size()));
                ReduceResult.Reduced reduced = reduced(state, command);
                Move move = new Move(state, command, reduced.state(), reduced.events());
                if (kind.isInstance(command) && wanted.test(move)) {
                    return move;
                }
                state = reduced.state();
            }
        }
        throw new AssertionError("no game got there");
    }

    private static ReduceResult.Reduced reduced(GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, command), command::toString);
    }

    private static Rejection refusal(GameState state, PlayerId player) {
        return assertInstanceOf(ReduceResult.Refused.class, ENGINE.reduce(state, new Command.Undo(player))).rejection();
    }
}
