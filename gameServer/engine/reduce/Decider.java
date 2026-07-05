package engine.reduce;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import java.util.List;
import org.pcollections.PVector;

/**
 * Rule evaluation: reads {@link GameState}, never produces it (architecture.md §3.1). An
 * exhaustive pattern-match over {@link Command} — {@code decide} only ever reads
 * {@code state.flow().stack()} to know which facts currently hold; it never computes the
 * resulting stack shape itself (that's {@link Applier}'s job).
 */
public final class Decider {

    private Decider() {
    }

    /** Rule evaluation's result: the events a command produces, or the rejection that refused it. */
    public sealed interface DecideOutcome {
        record Decided(List<Event> events) implements DecideOutcome {
        }

        record Refused(Rejection rejection) implements DecideOutcome {
        }
    }

    public static DecideOutcome decide(GameState state, Command command) {
        return switch (command) {
            case Command.Pass pass -> decidePass(state, pass);
        };
    }

    private static DecideOutcome decidePass(GameState state, Command.Pass pass) {
        PlayerId expected = expectedPasser(state);
        if (!expected.equals(pass.player())) {
            return new DecideOutcome.Refused(new Rejection.NotYourTurn(expected, pass.player()));
        }
        return new DecideOutcome.Decided(List.of(new Event.PlayerPassed(pass.player())));
    }

    /**
     * Whoever the flow stack is currently awaiting a {@code Pass} from: the head of the current
     * {@code PlanningFrame}'s {@code pending}, or — if no frame is on the stack yet — the first
     * player in {@code turnOrder}, whose {@code Pass} pushes the frame ({@link Applier}).
     */
    private static PlayerId expectedPasser(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty()) {
            return state.flow().turnOrder().get(0);
        }
        Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
        return frame.pending().get(0);
    }
}
