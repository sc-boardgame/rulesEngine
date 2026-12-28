package engine.reduce.applier;

import engine.event.Event;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.PlayerId;
import engine.state.Transport;
import engine.state.TransportId;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * Folds for the BW11 Stage III Leadership cards' own events (the four Protoss cards so far:
 * Destiny, The Will Of The Conclave, Return To Aiur, Ultimate Sacrifice) — kept apart from {@link
 * LeadershipApplier} so each race's Stage III cards can land without touching the others'.
 */
final class StageThreeLeadershipApplier {

    private StageThreeLeadershipApplier() {
    }

    /**
     * Records {@code revealed} on the open {@code Frame.RegroupingFrame.leadershipCardsRevealedThisPhase}
     * — a no-op for any other frame (Setup's own Stage I reveal has no "this Regrouping Phase" to anchor).
     */
    static GameState recordRevealedThisPhase(GameState state, PSet<LeadershipCardId> revealed) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)) {
            return state;
        }
        return withRegroupingFrame(state, frame.withLeadershipCardsRevealedThisPhase(
                frame.leadershipCardsRevealedThisPhase().plusAll(revealed)));
    }

    /** Opens {@code Frame.RegroupingFrame.pendingLeadershipCardResolutions} for {@code event.player()}. */
    static GameState applyLeadershipCardResolutionPending(GameState state, Event.LeadershipCardResolutionPending event) {
        return updateRegroupingFrame(state, frame -> frame.withPendingLeadershipCardResolutions(
                frame.pendingLeadershipCardResolutions().plus(event.player())));
    }

    /** (Return To Aiur) records {@code event.regroupingPhasesLeft()} on {@code GameState.transportImmunity}. */
    static GameState applyTransportImmunityGranted(GameState state, Event.TransportImmunityGranted event) {
        return Applier.withTransportImmunity(
                state, state.transportImmunity().plus(event.player(), event.regroupingPhasesLeft()));
    }

    /** (Return To Aiur) installs the counted-down value, removing the entry outright at zero. */
    static GameState applyTransportImmunityCountedDown(GameState state, Event.TransportImmunityCountedDown event) {
        PMap<PlayerId, Integer> immunity = event.regroupingPhasesLeft() <= 0
                ? state.transportImmunity().minus(event.player())
                : state.transportImmunity().plus(event.player(), event.regroupingPhasesLeft());
        return Applier.withTransportImmunity(state, immunity);
    }

    /** (Return To Aiur) installs every placed transport, then drains {@code event.player()}'s roster entry. */
    static GameState applyTransportsPlacedByLeadershipCard(
            GameState state, Event.TransportsPlacedByLeadershipCard event) {
        PMap<TransportId, Transport> transports = state.transports();
        for (Map.Entry<TransportId, engine.state.RouteId> entry : event.transportRoutes().entrySet()) {
            transports = transports.plus(entry.getKey(), new Transport(entry.getKey(), entry.getValue()));
        }
        return drainResolution(Applier.withTransports(state, transports), event.player());
    }

    /** (Ultimate Sacrifice) drains {@code event.player()}'s roster entry; the destruction itself is its own {@code Event.UnitDestroyed}s. */
    static GameState applyUltimateSacrificeResolved(GameState state, Event.UltimateSacrificeResolved event) {
        return drainResolution(state, event.player());
    }

    /** Closes the decision {@code event.player()}'s card had open. */
    static GameState applyLeadershipCardDecisionLapsed(GameState state, Event.LeadershipCardDecisionLapsed event) {
        return updateRegroupingFrame(state, frame -> frame
                .withPendingLeadershipCardResolutions(frame.pendingLeadershipCardResolutions().minus(event.player()))
                .withPendingInstallationDecision(frame.pendingInstallationDecision()
                        .filter(pending -> !pending.player().equals(event.player()))));
    }

    /** (Destiny) purely informational — the skip itself is a decision {@code RegroupingDecider} already made. */
    static GameState applyVictoryChecksSkippedByLeadershipCard(
            GameState state, Event.VictoryChecksSkippedByLeadershipCard event) {
        return state;
    }

    /** (The Will Of The Conclave) adds {@code event.player()} to {@code Frame.PlanningFrame.doubleOrderPlacers}. */
    static GameState applyDoubleOrderPlacementGranted(GameState state, Event.DoubleOrderPlacementGranted event) {
        return updatePlanningFrame(state, frame -> frame.withDoubleOrderPlacers(
                frame.doubleOrderPlacers().plus(event.player())));
    }

    /** (The Will Of The Conclave) pops the head of {@code Frame.PlanningFrame.pending}. */
    static GameState applyBonusOrderPlacementDeclined(GameState state, Event.BonusOrderPlacementDeclined event) {
        return updatePlanningFrame(state, frame -> frame.withPending(frame.pending().minus(0)));
    }

    private static GameState drainResolution(GameState state, PlayerId player) {
        return updateRegroupingFrame(state, frame -> frame.withPendingLeadershipCardResolutions(
                frame.pendingLeadershipCardResolutions().minus(player)));
    }

    private static GameState updateRegroupingFrame(GameState state, UnaryOperator<Frame.RegroupingFrame> update) {
        return withRegroupingFrame(state, update.apply((Frame.RegroupingFrame) state.flow().stack().get(0)));
    }

    private static GameState withRegroupingFrame(GameState state, Frame.RegroupingFrame frame) {
        Flow flow = state.flow();
        PVector<Frame> newStack = flow.stack().with(0, frame);
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }

    private static GameState updatePlanningFrame(GameState state, UnaryOperator<Frame.PlanningFrame> update) {
        Flow flow = state.flow();
        Frame.PlanningFrame frame = (Frame.PlanningFrame) flow.stack().get(0);
        PVector<Frame> newStack = flow.stack().with(0, update.apply(frame));
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), newStack));
    }
}
