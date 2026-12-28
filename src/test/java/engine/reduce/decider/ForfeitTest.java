package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.CatalogFixtures;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.UnitQuery;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.Ruleset;
import engine.state.Variant;
import engine.state.VictoryResolution;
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
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code Command.Forfeit}: a player who gives up counts as eliminated ({@code RuleId.WIN_BG_100}), and
 * the last side left wins ({@code RuleId.WIN_BG_080}). Positions come from real games, because what
 * matters is what was open at that moment.
 */
class ForfeitTest {

    private static final Engine ENGINE = new EngineImpl(CatalogFixtures.m1Stub());
    private static final PlayerId P1 = new PlayerId("player1");
    private static final PlayerId P2 = new PlayerId("player2");
    private static final PlayerId P3 = new PlayerId("player3");
    private static final PlayerId P4 = new PlayerId("player4");

    @Test
    void theOtherOfTwoPlayersWinsAtOnceInEveryPhase() {
        List<Predicate<GameState>> moments = List.of(
                state -> true,
                top(Frame.PlanningFrame.class),
                top(Frame.ExecutionFrame.class),
                top(Frame.BattleFrame.class),
                top(Frame.RegroupingFrame.class));
        for (Predicate<GameState> moment : moments) {
            GameState state = position(2, moment);

            List<Event> events = accepted(state, P1).events();
            GameState after = accepted(state, P1).state();

            assertEquals(new Event.GameEnded(new VictoryResolution.Elimination(P2), HashTreePSet.singleton(P2)),
                    events.get(events.size() - 1));
            assertTrue(events.contains(new Event.PlayerForfeited(P1)));
            assertEquals(1, after.flow().stack().size(), "nothing stays open under the end of the game");
            assertInstanceOf(Frame.GameOverFrame.class, after.flow().stack().get(0));
        }
    }

    @Test
    void theOthersPlayOnWithoutHimInTheMiddleOfAPlanningPhase() {
        GameState state = position(3, top(Frame.PlanningFrame.class).and(s -> s.orders().size() == 4));
        PlayerId next = ((Frame.PlanningFrame) state.flow().stack().get(0)).pending().get(0);

        GameState after = accepted(state, next).state();

        assertGone(after, next);
        Frame.PlanningFrame planning = (Frame.PlanningFrame) after.flow().stack().get(0);
        assertFalse(planning.pending().contains(next));
        assertFalse(planning.pending().isEmpty());
        assertTrue(ENGINE.legalCommands(after, next).isEmpty());
        assertFalse(ENGINE.legalCommands(after, planning.pending().get(0)).isEmpty());
    }

    /** Nobody else has an order left to place, so the Execution Phase starts. */
    @Test
    void thePlanningPhaseEndsWithTheLastOneItWaitedFor() {
        GameState state = position(3, s -> s.flow().stack().get(0) instanceof Frame.PlanningFrame planning
                && planning.pending().size() == 1);
        PlayerId last = ((Frame.PlanningFrame) state.flow().stack().get(0)).pending().get(0);

        GameState after = accepted(state, last).state();

        assertGone(after, last);
        Frame.ExecutionFrame turn = assertInstanceOf(Frame.ExecutionFrame.class, after.flow().stack().get(0));
        assertFalse(turn.current().equals(last));
    }

    /** {@code RuleId.WIN_BG_100}: his turn goes to the next player. */
    @Test
    void hisOwnTurnPassesOn() {
        GameState state = position(3, s -> s.flow().stack().get(0) instanceof Frame.ExecutionFrame turn
                && turn.revealed().isEmpty());
        PlayerId current = ((Frame.ExecutionFrame) state.flow().stack().get(0)).current();

        GameState after = accepted(state, current).state();

        assertGone(after, current);
        assertFalse(((Frame.ExecutionFrame) after.flow().stack().get(0)).current().equals(current));
    }

    /** A battle names its units, so it is fought to its end before they leave. */
    @Test
    void anOpenBattleIsFinishedFirst() {
        GameState state = position(3, top(Frame.BattleFrame.class));
        PlayerId defender = ((Frame.BattleFrame) state.flow().stack().get(0)).defender();

        ReduceResult.Reduced gaveUp = accepted(state, defender);
        assertEquals(List.of(new Event.PlayerForfeited(defender)), gaveUp.events());
        assertEquals(state.units(), gaveUp.state().units());

        GameState after = playUntil(gaveUp.state(), s -> s.players().get(defender).eliminated()).orElseThrow();
        assertGone(after, defender);
    }

    @Test
    void aTeamPlaysOnWithOnePlayerWhoWinsAlone() {
        GameState state = position(4, top(Frame.PlanningFrame.class));

        GameState alone = accepted(state, P1).state();
        assertInstanceOf(Frame.PlanningFrame.class, alone.flow().stack().get(0));
        GameState against = accepted(alone, P2).state();
        assertInstanceOf(Frame.PlanningFrame.class, against.flow().stack().get(0));
        List<Event> events = accepted(against, P4).events();

        assertEquals(new Event.GameEnded(new VictoryResolution.Elimination(P3), HashTreePSet.singleton(P3)),
                events.get(events.size() - 1));
    }

    @Test
    void onlySomebodyStillInTheGameCanGiveUp() {
        GameState state = position(3, top(Frame.PlanningFrame.class));
        GameState after = accepted(state, P1).state();

        assertEquals(new Rejection.NotInTheGame(P1, RuleId.WIN_BG_100), refusal(after, P1));
        PlayerId stranger = new PlayerId("stranger");
        assertEquals(new Rejection.NotInTheGame(stranger, RuleId.WIN_BG_100), refusal(state, stranger));
        assertInstanceOf(Rejection.GameOver.class, refusal(accepted(after, P2).state(), P3));
    }

    /** Whoever picks among the legal commands must not give up by chance; the others see who did. */
    @Test
    void givingUpIsNotOfferedButPublic() {
        GameState state = position(3, top(Frame.PlanningFrame.class));
        for (PlayerId seat : List.of(P1, P2, P3)) {
            assertTrue(ENGINE.legalCommands(state, seat).stream().noneMatch(Command.Forfeit.class::isInstance));
        }
        PlayerView view = ENGINE.viewFor(accepted(state, P1).state(), P2);
        assertEquals(Set.of(P1), view.state().forfeited());
    }

    @Test
    void whoGaveUpSurvivesSaving() throws IOException, ClassNotFoundException {
        GameState state = accepted(position(3, top(Frame.BattleFrame.class)), P1).state();

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(state);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertEquals(state, in.readObject());
        }
    }

    private static void assertGone(GameState state, PlayerId player) {
        assertTrue(state.players().get(player).eliminated());
        assertTrue(state.units().values().stream().noneMatch(unit -> UnitQuery.controllerOf(unit).equals(player)));
        assertTrue(state.bases().keySet().stream().noneMatch(base -> base.owner().equals(player)));
        assertTrue(state.transports().keySet().stream().noneMatch(transport -> transport.owner().equals(player)));
    }

    private static Predicate<GameState> top(Class<? extends Frame> kind) {
        return state -> kind.isInstance(state.flow().stack().get(0));
    }

    /** The first position of that kind in a random game; four players play in two teams. */
    private static GameState position(int players, Predicate<GameState> wanted) {
        Ruleset ruleset = new Ruleset(true,
                players == 4 ? HashTreePSet.singleton(Variant.TEAM_PLAY) : HashTreePSet.empty());
        for (long seed = 1; seed <= 20; seed++) {
            Optional<GameState> found = playUntil(GameState.newGame(
                    TreePVector.from(List.of(P1, P2, P3, P4).subList(0, players)), ruleset, seed), wanted);
            if (found.isPresent()) {
                return found.get();
            }
        }
        throw new AssertionError("no game got there");
    }

    /** Empty if the game ends before. */
    private static Optional<GameState> playUntil(GameState start, Predicate<GameState> wanted) {
        Random random = new Random(1);
        GameState state = start;
        while (!wanted.test(state)) {
            List<Command> legal = new ArrayList<>();
            for (PlayerId seat : state.flow().turnOrder()) {
                ENGINE.legalCommands(state, seat).stream()
                        .filter(command -> !command.getClass().getSimpleName().startsWith("Destroy"))
                        .forEach(legal::add);
            }
            if (legal.isEmpty()) {
                return Optional.empty();
            }
            state = reduced(state, legal.get(random.nextInt(legal.size()))).state();
        }
        return Optional.of(state);
    }

    private static ReduceResult.Reduced accepted(GameState state, PlayerId player) {
        return reduced(state, new Command.Forfeit(player));
    }

    private static ReduceResult.Reduced reduced(GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, command));
    }

    private static Rejection refusal(GameState state, PlayerId player) {
        return assertInstanceOf(ReduceResult.Refused.class,
                ENGINE.reduce(state, new Command.Forfeit(player))).rejection();
    }
}
