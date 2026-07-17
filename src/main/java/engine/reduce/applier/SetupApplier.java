package engine.reduce.applier;

import engine.event.Event;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import org.pcollections.PVector;

/**
 * The Setup Phase's own state transitions ({@code SET-BG-*}/{@code GAL-BG-*}): at M6.2, just the
 * step-cursor fold — mirrors {@code RegroupingApplier}'s M5.2-era shape, the instant its own
 * skeleton milestone landed and before any real per-step content existed. {@code Frame.SetupFrame}
 * itself is never folded here: it's pushed directly by {@code GameState.newGame}'s bootstrap
 * factory, not by any {@code decide}-side phase-transition event, since a brand-new game has no
 * prior phase to transition from.
 */
final class SetupApplier {

    private SetupApplier() {
    }

    /**
     * Replaces the open {@code Frame.SetupFrame}'s {@code step} with {@code event.step()} — mirrors
     * {@code RegroupingApplier#applyRegroupingStepAdvanced}'s shape; {@code decide} already computed
     * the next step (once M6.3+ start emitting this event for real), so this is a mechanical
     * install, never a re-derivation.
     */
    static GameState applySetupStepAdvanced(GameState state, Event.SetupStepAdvanced event) {
        Flow flow = state.flow();
        PVector<Frame> stack = flow.stack();
        PVector<Frame> newStack = stack.with(0, new Frame.SetupFrame(event.step()));
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
