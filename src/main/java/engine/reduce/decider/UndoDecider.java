package engine.reduce.decider;

import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.UndoQuery;
import engine.query.VariantQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.GameState;
import java.util.ArrayList;
import java.util.List;

/** Undoing moves ({@code RuleId.VAR_BG_150}). */
public final class UndoDecider {

    private UndoDecider() {
    }

    static Decider.DecideOutcome decideUndo(GameState state, Command.Undo undo) {
        return UndoQuery.undoableMoves(state, undo.player()) == 0
                ? new Decider.DecideOutcome.Refused(new Rejection.NothingToUndo(undo.player(), RuleId.VAR_BG_150))
                : new Decider.DecideOutcome.Decided(List.of(new Event.MoveUndone(undo.player())));
    }

    /**
     * What {@link Decider#decide} answered to {@code command}, led by the event that says whether it can
     * be undone. Apart from {@code decide} because {@code Engine.legalCommands} calls that for every
     * command it considers, and only one that is carried out needs this.
     */
    public static List<Event> withUndo(GameState state, Command command, List<Event> events) {
        if (!VariantQuery.allowsUndo(state) || command instanceof Command.Undo) {
            return events;
        }
        Event first;
        if (UndoQuery.canBeUndone(state, Applier.applyAll(state, events), command.player(), events)) {
            first = new Event.UndoPointSet(command.player());
        } else if (state.undoPoints().isEmpty()) {
            return events;
        } else {
            first = new Event.UndoPointsCleared();
        }
        List<Event> all = new ArrayList<>(events.size() + 1);
        all.add(first);
        all.addAll(events);
        return all;
    }
}
