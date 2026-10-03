package engine.reduce.applier;

import engine.event.Event;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Player;
import engine.state.Unit;
import engine.state.UnitLocation;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.pcollections.PVector;

/**
 * The mechanical folds for BW11's Terran Stage III Leadership cards (Psi-Disruptor, To The Bitter
 * End, Scorched Earth Policy, Terran Civilization)
 * (docs/plans/bw11-terran-stage-three-leadership-plan.md). Every value installed here was already
 * computed by {@code engine.reduce.decider.TerranLeadershipDecider}.
 */
final class TerranLeadershipApplier {

    private TerranLeadershipApplier() {
    }

    /** Subtracts {@code event.amount()} from {@code Player.conquestPoints}. */
    static GameState applyConquestPointsLost(GameState state, Event.ConquestPointsLost event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withConquestPoints(player, player.conquestPoints() - event.amount());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /** Installs {@code event.buildingLevels()} verbatim. */
    static GameState applyBuildingsGrantedByLeadershipCard(
            GameState state, Event.BuildingsGrantedByLeadershipCard event) {
        Player player = state.players().get(event.player());
        Player updated = Applier.withBuildingLevels(player, event.buildingLevels());
        return Applier.withPlayers(state, state.players().plus(event.player(), updated));
    }

    /** Opens {@code Frame.RegroupingFrame.pendingFreeUnitPlacement}. */
    static GameState applyFreeUnitPlacementPending(GameState state, Event.FreeUnitPlacementPending event) {
        return withRegroupingFrame(state, frame -> frame.withPendingFreeUnitPlacement(Optional.of(
                new Frame.PendingFreeUnitPlacement(event.player(), event.card(), event.remaining()))));
    }

    /** Mints {@code event.unit()} in its area and counts one placement off the open decision. */
    static GameState applyFreeLeadershipUnitPlaced(GameState state, Event.FreeLeadershipUnitPlaced event) {
        Unit unit = new Unit(event.unit(), new UnitLocation.InArea(event.planet(), event.areaIndex()));
        GameState withUnit = Applier.withUnits(state, state.units().plus(event.unit(), unit));
        return withRegroupingFrame(withUnit, frame -> frame.withPendingFreeUnitPlacement(
                frame.pendingFreeUnitPlacement().map(pending ->
                        new Frame.PendingFreeUnitPlacement(pending.player(), pending.card(), pending.remaining() - 1))));
    }

    /** Clears {@code Frame.RegroupingFrame.pendingFreeUnitPlacement}. */
    static GameState applyFreeUnitPlacementEnded(GameState state, Event.FreeUnitPlacementEnded event) {
        return withRegroupingFrame(state, frame -> frame.withPendingFreeUnitPlacement(Optional.empty()));
    }

    /** Opens {@code Frame.RegroupingFrame.pendingPsiDisruptor} at its planet-choice stage. */
    static GameState applyPsiDisruptorPlanetChoicePending(
            GameState state, Event.PsiDisruptorPlanetChoicePending event) {
        return withRegroupingFrame(state, frame -> frame.withPendingPsiDisruptor(Optional.of(
                new Frame.PendingPsiDisruptor.ChoosingPlanet(event.player(), event.card()))));
    }

    /** Purely informational — nothing opened, nothing to fold. */
    static GameState applyPsiDisruptorImpossible(GameState state, Event.PsiDisruptorImpossible event) {
        return state;
    }

    /** Moves the open decision to its retreat stage with {@code event.retreatQueue()}. */
    static GameState applyPsiDisruptorPlanetChosen(GameState state, Event.PsiDisruptorPlanetChosen event) {
        return withRegroupingFrame(state, frame -> frame.withPendingPsiDisruptor(frame.pendingPsiDisruptor().map(
                pending -> new Frame.PendingPsiDisruptor.Retreating(
                        pending.player(), pending.card(), event.planet(), event.retreatQueue()))));
    }

    /** Pops {@code event.player()} off the head of the retreat queue. */
    static GameState applyPsiDisruptorRetreatResolved(GameState state, Event.PsiDisruptorRetreatResolved event) {
        return withRegroupingFrame(state, frame -> frame.withPendingPsiDisruptor(frame.pendingPsiDisruptor().map(
                pending -> {
                    var retreating = (Frame.PendingPsiDisruptor.Retreating) pending;
                    return new Frame.PendingPsiDisruptor.Retreating(retreating.player(), retreating.card(),
                            retreating.planet(), retreating.retreatQueue().minus(event.player()));
                })));
    }

    /** Clears {@code Frame.RegroupingFrame.pendingPsiDisruptor}. */
    static GameState applyPsiDisruptorResolved(GameState state, Event.PsiDisruptorResolved event) {
        return withRegroupingFrame(state, frame -> frame.withPendingPsiDisruptor(Optional.empty()));
    }

    /**
     * Rewrites the top-most {@code Frame.RegroupingFrame} on the stack — not necessarily the top
     * frame, since a destroyed Gantrithor can push its {@code HeroRetaliationFrame} above it
     * mid-retreat.
     */
    private static GameState withRegroupingFrame(GameState state, UnaryOperator<Frame.RegroupingFrame> update) {
        PVector<Frame> stack = state.flow().stack();
        for (int i = 0; i < stack.size(); i++) {
            if (stack.get(i) instanceof Frame.RegroupingFrame frame) {
                return withStack(state, stack.with(i, update.apply(frame)));
            }
        }
        throw new IllegalStateException("Terran Leadership event folded with no RegroupingFrame open");
    }

    private static GameState withStack(GameState state, PVector<Frame> stack) {
        Flow flow = state.flow();
        return Applier.withFlow(state, new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), stack));
    }
}
