package engine.reduce;

import engine.event.Event;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.Rng;
import org.pcollections.PVector;

/**
 * The deterministic fold: {@code state + event -> state'}, no rule evaluation, no I/O
 * (architecture.md §3.1). Owns every push/pop/rewrite of the {@link Flow#stack()}, keyed purely
 * on the event being folded and the prior {@link Flow} — {@code decide} only ever reads the
 * stack, never computes its next shape.
 */
public final class Applier {

    private Applier() {
    }

    public static GameState apply(GameState state, Event event) {
        GameState next = applyEvent(state, event);
        return event.rngAfter().map(rng -> withRng(next, rng)).orElse(next);
    }

    private static GameState applyEvent(GameState state, Event event) {
        return switch (event) {
            case Event.PlayerPassed passed -> applyPlayerPassed(state, passed);
        };
    }

    /**
     * If the stack is empty, {@code player}'s pass is the round's first: pushes a fresh
     * {@code PlanningFrame} whose {@code pending} is every other player in {@code turnOrder}. If a
     * {@code PlanningFrame} is already on top, {@code player} (already validated by {@code decide}
     * as its {@code pending} head) is removed from it; once {@code pending} empties, the frame
     * pops entirely.
     */
    private static GameState applyPlayerPassed(GameState state, Event.PlayerPassed event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();

        PVector<Frame> newStack;
        if (stack.isEmpty()) {
            PVector<PlayerId> pending = flow.turnOrder().subList(1, flow.turnOrder().size());
            newStack = stack.plus(0, new Frame.PlanningFrame(pending));
        } else {
            Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
            PVector<PlayerId> pending = frame.pending().minus(0);
            newStack = pending.isEmpty() ? stack.minus(0) : stack.with(0, new Frame.PlanningFrame(pending));
        }

        return withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    private static GameState withFlow(GameState state, Flow flow) {
        return new GameState(
                flow,
                state.rng(),
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }

    private static GameState withRng(GameState state, Rng rng) {
        return new GameState(
                state.flow(),
                rng,
                state.ruleset(),
                state.players(),
                state.planets(),
                state.routes(),
                state.units(),
                state.orders(),
                state.bases(),
                state.transports(),
                state.resourceCards(),
                state.eventCards(),
                state.eventDeck());
    }
}
