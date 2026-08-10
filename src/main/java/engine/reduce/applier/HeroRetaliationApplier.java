package engine.reduce.applier;

import engine.event.Event;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.HeroRetaliationTarget;
import org.pcollections.PVector;

/**
 * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): {@code Frame.HeroRetaliationFrame}'s own
 * push/pop lifecycle. Installs events onto state; rule evaluation happens in {@code
 * engine.reduce.decider.HeroRetaliationDecider}.
 */
final class HeroRetaliationApplier {

    private HeroRetaliationApplier() {
    }

    /** Pushes {@code Frame.HeroRetaliationFrame} above whatever frame was on top when the destruction happened. */
    static GameState applyHeroRetaliationPending(GameState state, Event.HeroRetaliationPending event) {
        Frame frame = new Frame.HeroRetaliationFrame(event.player(), event.hero(), event.planet());
        return pushFrame(state, frame);
    }

    /** (Decision D2) purely informational — no frame ever opened, nothing to fold. */
    static GameState applyHeroRetaliationImpossible(GameState state, Event.HeroRetaliationImpossible event) {
        return state;
    }

    /**
     * Removes {@code event.target()}'s own named unit/base/installation from its {@code GameState}
     * map, then pops {@code Frame.HeroRetaliationFrame}.
     */
    static GameState applyHeroRetaliationTargetDestroyed(GameState state, Event.HeroRetaliationTargetDestroyed event) {
        GameState destroyed = switch (event.target()) {
            case HeroRetaliationTarget.DestroyUnit t -> Applier.withUnits(state, state.units().minus(t.unit()));
            case HeroRetaliationTarget.DestroyBase t -> Applier.withBases(state, state.bases().minus(t.base()));
            case HeroRetaliationTarget.DestroyInstallation t ->
                    Applier.withInstallations(state, state.installations().minus(t.installation()));
        };
        return popFrame(destroyed);
    }

    /** Declining pops {@code Frame.HeroRetaliationFrame}, nothing else. */
    static GameState applyHeroRetaliationDeclined(GameState state, Event.HeroRetaliationDeclined event) {
        return popFrame(state);
    }

    private static GameState pushFrame(GameState state, Frame frame) {
        Flow flow = state.flow();
        PVector<Frame> newStack = flow.stack().plus(0, frame);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    private static GameState popFrame(GameState state) {
        Flow flow = state.flow();
        PVector<Frame> newStack = flow.stack().minus(0);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
