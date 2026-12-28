package engine.reduce.applier;

import engine.event.Event;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.UndoPoint;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/** The folds of {@code RuleId.VAR_BG_150}'s events. */
final class UndoApplier {

    private UndoApplier() {
    }

    /** Keeps {@code state} for its player. Another player's points end here. */
    static GameState applyUndoPointSet(GameState state, Event.UndoPointSet set) {
        PlayerId player = set.player();
        PVector<UndoPoint> earlier = state.undoPoints().stream().allMatch(point -> point.player().equals(player))
                ? state.undoPoints() : TreePVector.empty();
        GameState before = Applier.withUndoPoints(state, TreePVector.empty());
        return Applier.withUndoPoints(state, earlier.plus(new UndoPoint(player, before)));
    }

    /** Goes back to the last point and leaves the ones before it. */
    static GameState applyMoveUndone(GameState state) {
        PVector<UndoPoint> points = state.undoPoints();
        int last = points.size() - 1;
        return Applier.withUndoPoints(points.get(last).before(), points.minus(last));
    }
}
