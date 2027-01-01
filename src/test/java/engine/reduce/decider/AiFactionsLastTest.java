package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.ReduceResult;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Rejection;
import engine.query.RoundQuery;
import engine.query.SetupQuery;
import engine.rules.RuleId;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.Ruleset;
import engine.state.SetupStep;
import engine.state.Variant;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/** {@code Variant.AI_FACTIONS_LAST} ({@code RuleId.VAR_BG_160}). */
class AiFactionsLastTest {

    private static final Engine ENGINE = new EngineImpl(CatalogFixtures.m1Stub());
    private static final PVector<PlayerId> SEATS = TreePVector.from(List.of(
            new PlayerId("player1"), new PlayerId("player2"), new PlayerId("player3"), new PlayerId("player4")));

    @Test
    void aisChooseAfterEverybodyElseInSeatingOrder() {
        GameState state = newGame(Variant.AI_FACTIONS_LAST);
        List<PlayerId> order = normalOrder(state);

        // The second AI is announced first, which changes nothing.
        state = move(move(state, order.get(2), true), order.get(0), true);

        assertEquals(List.of(order.get(1), order.get(3), order.get(0), order.get(2)), choose(state));
    }

    @Test
    void theFirstPlayerStaysTheFirstPlayer() {
        GameState state = newGame(Variant.AI_FACTIONS_LAST);
        PlayerId first = normalOrder(state).get(0);

        assertEquals(first, move(state, first, true).flow().firstPlayer());
    }

    @Test
    void anAiThatComesInTheMiddleGoesToTheEnd() {
        GameState state = newGame(Variant.AI_FACTIONS_LAST);
        List<PlayerId> order = normalOrder(state);
        state = reduce(state, new Command.ChooseFaction(order.get(0), Faction.RAYNOR));

        state = move(state, order.get(1), true);

        assertEquals(List.of(order.get(2), order.get(3), order.get(1)), choose(state));
    }

    @Test
    void whereAllAreAisTheOrderIsTheNormalOne() {
        GameState state = newGame(Variant.AI_FACTIONS_LAST);
        List<PlayerId> order = normalOrder(state);
        for (PlayerId player : order) {
            state = move(state, player, true);
        }

        assertEquals(order, choose(state));
    }

    @Test
    void aPersonWhoTakesTheSeatIsBackInTheNormalPlace() {
        GameState state = newGame(Variant.AI_FACTIONS_LAST);
        List<PlayerId> order = normalOrder(state);

        state = move(move(state, order.get(0), true), order.get(0), false);

        assertEquals(order, choose(state));
    }

    @Test
    void itIsRefusedWhereItMeansNothing() {
        GameState state = newGame(Variant.AI_FACTIONS_LAST);
        List<PlayerId> order = normalOrder(state);
        PlayerId first = order.get(0);

        assertNotMovable(newGame(), first, true);
        assertNotMovable(state, new PlayerId("nobody"), true);
        assertNotMovable(state, first, false);
        assertNotMovable(move(state, first, true), first, true);
        assertNotMovable(reduce(state, new Command.ChooseFaction(first, Faction.RAYNOR)), first, true);
    }

    @Test
    void onceTheFactionsAreChosenOrDealtItIsTooLate() {
        GameState dealt = newGame(Variant.AI_FACTIONS_LAST, Variant.TEAM_PLAY);

        assertEquals(new Rejection.WrongSetupStep(SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, RuleId.VAR_BG_160),
                refusal(dealt, new Command.MoveFactionChoice(SEATS.get(0), true)));
    }

    @Test
    void itWorksWhereTeamsChoose() {
        GameState state = newGame(Variant.AI_FACTIONS_LAST, Variant.TEAM_PLAY, Variant.TEAMS_CHOOSE_FACTIONS);
        List<PlayerId> order = normalOrder(state);

        assertEquals(List.of(order.get(1), order.get(2), order.get(3), order.get(0)),
                choose(move(state, order.get(0), true)));
    }

    @Test
    void nobodyIsOfferedItAndNobodyCanUndoIt() {
        GameState state = newGame(Variant.AI_FACTIONS_LAST, Variant.UNDO);
        PlayerId first = normalOrder(state).get(0);

        GameState moved = move(state, first, true);
        GameState back = move(moved, first, false);

        assertTrue(SEATS.stream().flatMap(player -> ENGINE.legalCommands(moved, player).stream())
                .noneMatch(Command.MoveFactionChoice.class::isInstance));
        assertEquals(0, ENGINE.viewFor(back, first).undoableMoves());
    }

    @Test
    void theStateSurvivesSerialization() throws Exception {
        GameState state = newGame(Variant.AI_FACTIONS_LAST);
        GameState moved = move(state, normalOrder(state).get(0), true);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(moved);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertEquals(moved, in.readObject());
        }
    }

    @Test
    void itGoesWithEveryOtherRule() {
        assertEquals(Optional.empty(), ruleset(Variant.AI_FACTIONS_LAST, Variant.SURVIVAL).violation(4));
        assertEquals(Optional.empty(), ruleset(Variant.AI_FACTIONS_LAST, Variant.TRUMP_CARD, Variant.UNDO).violation(3));
        assertEquals(Optional.empty(), new Ruleset(false, HashTreePSet.singleton(Variant.AI_FACTIONS_LAST)).violation(2));
    }

    private static Ruleset ruleset(Variant... variants) {
        return new Ruleset(true, HashTreePSet.from(Set.of(variants)));
    }

    private static GameState newGame(Variant... variants) {
        return Decider.opened(GameState.newGame(SEATS, ruleset(variants), 7L), CatalogFixtures.m1Stub());
    }

    private static List<PlayerId> normalOrder(GameState state) {
        return List.copyOf(RoundQuery.seatingOrder(state));
    }

    private static GameState move(GameState state, PlayerId player, boolean last) {
        return reduce(state, new Command.MoveFactionChoice(player, last));
    }

    private static GameState reduce(GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Reduced.class, ENGINE.reduce(state, command)).state();
    }

    /** Everybody who is asked takes the first faction left: the order they were asked in. */
    private static List<PlayerId> choose(GameState start) {
        GameState state = start;
        List<PlayerId> order = new ArrayList<>();
        while (true) {
            Optional<PlayerId> next = SetupQuery.currentFactionChooser(state);
            if (next.isEmpty()) {
                return order;
            }
            GameState now = state;
            assertEquals(List.of(next.get()), SEATS.stream()
                    .filter(player -> !ENGINE.legalCommands(now, player).isEmpty()).toList());
            order.add(next.get());
            state = reduce(state, ENGINE.legalCommands(state, next.get()).get(0));
        }
    }

    private static Rejection refusal(GameState state, Command command) {
        return assertInstanceOf(ReduceResult.Refused.class, ENGINE.reduce(state, command)).rejection();
    }

    private static void assertNotMovable(GameState state, PlayerId player, boolean last) {
        assertEquals(new Rejection.FactionChoiceNotMovable(player, RuleId.VAR_BG_160),
                refusal(state, new Command.MoveFactionChoice(player, last)));
    }
}
