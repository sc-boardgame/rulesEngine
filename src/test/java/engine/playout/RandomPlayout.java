package engine.playout;

import engine.Engine;
import engine.ReduceResult;
import engine.command.Command;
import engine.query.WinQuery;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Ruleset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.pcollections.TreePVector;

/**
 * Plays one whole game by picking uniformly among the commands {@code legalCommands} offers, the
 * way a player clicking anything the UI shows would. A seeded {@link Random} picks the seat and the
 * command, so a seed is a reproducible game. Reports the first engine defect the game reaches.
 *
 * <p>The defects are the ones a client cannot work around: an offered command the engine refuses
 * or throws on, a position where no seat has a legal command while the game is not over (a
 * deadlock), an eliminated player who is still asked for something, and a game that never ends
 * within {@link #STEP_CAP} commands (a loop).
 */
final class RandomPlayout {

    /** Bot-played games average under 1,000 commands; 20,000 is only reached by a loop. */
    static final int STEP_CAP = 20_000;

    /** How many of the last commands a defect report repeats. */
    private static final int HISTORY = 12;

    enum Outcome { FINISHED, REFUSED, THREW, DEADLOCKED, ELIMINATED_ASKED, STEP_CAP }

    record Result(long seed, Ruleset ruleset, int players, Outcome outcome, int commands,
                  Optional<String> detail, GameState lastState, List<String> lastCommands) {

        boolean defect() {
            return outcome != Outcome.FINISHED;
        }

        String describe() {
            return "seed=" + seed + " players=" + players + " broodWar=" + ruleset.broodWar() + " " + ruleset.variants() + " " + outcome
                    + " after " + commands + " commands" + detail.map(d -> ": " + d).orElse("")
                    + "\n  last commands:\n    " + String.join("\n    ", lastCommands);
        }
    }

    private RandomPlayout() {
    }

    static Result play(Engine engine, int players, Ruleset ruleset, long seed) {
        return play(engine, players, ruleset, seed, STEP_CAP);
    }

    static Result play(Engine engine, int players, Ruleset ruleset, long seed, int stepCap) {
        return play(engine, players, ruleset, seed, stepCap, Set.of(), 0);
    }

    /**
     * @param forfeitAt after how many commands somebody at random gives up, who then still makes every move he owes
     * @param selfDestruction how often, from 0 to 1, a player destroys something of his own when he may
     */
    static Result play(Engine engine, int players, Ruleset ruleset, long seed, int stepCap,
                       Set<Integer> forfeitAt, double selfDestruction) {
        List<PlayerId> seats = new ArrayList<>();
        for (int i = 1; i <= players; i++) {
            seats.add(new PlayerId("player" + i));
        }
        Random pick = new Random(seed);
        GameState state = GameState.newGame(TreePVector.from(seats), ruleset, seed);
        int commands = 0;
        Deque<String> history = new ArrayDeque<>();
        while (commands < stepCap) {
            if (isOver(state)) {
                return new Result(seed, ruleset, players, Outcome.FINISHED, commands, Optional.empty(), state, List.copyOf(history));
            }
            List<PlayerId> actors = new ArrayList<>();
            List<List<Command>> offers = new ArrayList<>();
            for (PlayerId seat : seats) {
                List<Command> legal;
                try {
                    legal = engine.legalCommands(state, engine.actingAs(state, seat));
                } catch (RuntimeException e) {
                    return threw(seed, ruleset, players, commands, "legalCommands(" + seat.leader() + ")", e, state, List.copyOf(history));
                }
                if (!legal.isEmpty()) {
                    Player actor = state.players().get(engine.actingAs(state, seat));
                    if (actor != null && actor.eliminated()) {
                        return new Result(seed, ruleset, players, Outcome.ELIMINATED_ASKED, commands,
                                Optional.of(legal.get(0) + " in " + topFrame(state)), state, List.copyOf(history));
                    }
                    actors.add(seat);
                    offers.add(legal);
                }
            }
            if (actors.isEmpty()) {
                return new Result(seed, ruleset, players, Outcome.DEADLOCKED, commands,
                        Optional.of(topFrame(state)), state, List.copyOf(history));
            }
            Command command;
            if (forfeitAt.contains(commands)) {
                GameState now = state;
                List<PlayerId> left = seats.stream().filter(seat -> !WinQuery.isOut(now, seat)).toList();
                command = new Command.Forfeit(left.get(pick.nextInt(left.size())));
            } else {
                List<Command> legal = offers.get(pick.nextInt(offers.size()));
                List<Command> pool = legal.stream().filter(c -> !isUndoOrSelfDestruction(c)).toList();
                List<Command> destroying = selfDestruction > 0
                        ? legal.stream().filter(RandomPlayout::isSelfDestruction).toList() : List.of();
                if (!destroying.isEmpty() && pick.nextDouble() < selfDestruction) {
                    pool = destroying;
                } else if (pool.isEmpty()) {
                    pool = legal;
                }
                command = pool.get(pick.nextInt(pool.size()));
            }
            ReduceResult result;
            try {
                result = engine.reduce(state, command);
            } catch (RuntimeException e) {
                return threw(seed, ruleset, players, commands, "reduce(" + command + ")", e, state, List.copyOf(history));
            }
            commands++;
            history.addLast(command.toString());
            if (history.size() > HISTORY) {
                history.removeFirst();
            }
            switch (result) {
                case ReduceResult.Refused refused -> {
                    return new Result(seed, ruleset, players, Outcome.REFUSED, commands,
                            Optional.of(command + " -> " + refused.rejection() + " in " + topFrame(state)), state, List.copyOf(history));
                }
                case ReduceResult.Reduced reduced -> state = reduced.state();
            }
        }
        return new Result(seed, ruleset, players, Outcome.STEP_CAP, commands, Optional.of(topFrame(state)), state, List.copyOf(history));
    }

    private static Result threw(long seed, Ruleset ruleset, int players, int commands, String where,
                                RuntimeException e, GameState state, List<String> history) {
        StackTraceElement top = e.getStackTrace().length > 0 ? e.getStackTrace()[0] : null;
        StackTraceElement engineFrame = null;
        for (StackTraceElement el : e.getStackTrace()) {
            if (el.getClassName().startsWith("engine.")) {
                engineFrame = el;
                break;
            }
        }
        String detail = where + " threw " + e + (top == null ? "" : " at " + top)
                + (engineFrame == null || engineFrame == top ? "" : " via " + engineFrame)
                + " in " + topFrame(state);
        return new Result(seed, ruleset, players, Outcome.THREW, commands, Optional.of(detail), state, List.copyOf(history));
    }

    /**
     * Undoing an arrangement step or destroying one's own material is always offered alongside the
     * real choices; picked uniformly, a game spends most of its commands un-doing itself and rarely
     * reaches the late-game positions. Like the {@code ai} repo's random bot, take them only when
     * nothing else is offered.
     */
    private static boolean isUndoOrSelfDestruction(Command command) {
        String kind = command.getClass().getSimpleName();
        return kind.startsWith("Unpair") || kind.startsWith("Unassign") || kind.startsWith("Unplace")
                || isSelfDestruction(command);
    }

    private static boolean isSelfDestruction(Command command) {
        return command.getClass().getSimpleName().startsWith("Destroy");
    }

    private static boolean isOver(GameState state) {
        return !state.flow().stack().isEmpty() && state.flow().stack().get(0) instanceof Frame.GameOverFrame;
    }

    private static String topFrame(GameState state) {
        if (state.flow().stack().isEmpty()) {
            return "<empty flow stack>";
        }
        String frame = state.flow().stack().get(0).toString(); // index 0 is the top frame
        return frame;
    }
}
