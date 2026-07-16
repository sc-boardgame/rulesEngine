package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ExecutionTurnQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.Transport;
import engine.state.Unit;
import engine.state.VictoryKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.pcollections.PVector;

/**
 * Rule evaluation: reads {@link GameState}, never produces it (docs/architecture.md §3.1). An
 * exhaustive pattern-match over {@link Command} — {@code decide} only ever reads
 * {@code state.flow().stack()} to know which facts currently hold; it never computes the
 * resulting stack shape itself (that's {@link Applier}'s job).
 *
 * <p>This class owns the shared dispatch/cascade seam and the small voluntary-destruction
 * commands; the bulk of per-phase content lives in sibling per-phase handlers in this same
 * package — {@link PlanningDecider}, {@link ExecutionDecider}, {@link BuildDecider}, {@code
 * RegroupingDecider} — each exposing package-private static methods {@link #dispatch} (or, for
 * {@code RegroupingDecider}'s command-less cascade, {@link #resolveRegroupingCascade}) routes to,
 * mirroring {@code docs/architecture.md §10}'s "per-phase/step/frame handlers" alongside {@code
 * Decider}/{@code Applier}. Future phases (Setup, Mobilize, Battle, Research) are expected to land
 * as further siblings here, not as further growth of this file.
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

    /**
     * The public entry point: refuses every command outright once {@code Frame.GameOverFrame} sits
     * on top of the flow stack ({@code RuleId.WIN_BG_010}, {@code Rejection.GameOver} — M5.2's
     * "Decisions locked in" #1), checked before any command-specific branch runs; otherwise
     * dispatches {@code command} to its rule evaluation, then — exactly once, at this one seam,
     * regardless of which branch handled it — resolves any obstruction ({@code RuleId.EXEC_BG_070})
     * the command's own events hand control into (M4.7). Centralizing both checks here, rather than
     * teaching every phase-ending branch to perform them itself, is what keeps this from becoming a
     * separate copy of the same logic in every branch that can end a phase.
     */
    public static DecideOutcome decide(GameState state, Catalog catalog, Command command) {
        PVector<Frame> stack = state.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.GameOverFrame gameOver) {
            return new DecideOutcome.Refused(new Rejection.GameOver(victoryRuleId(gameOver.kind())));
        }
        DecideOutcome outcome = dispatch(state, catalog, command);
        if (outcome instanceof DecideOutcome.Decided decided) {
            List<Event> afterObstruction = resolveObstruction(state, decided.events());
            return new DecideOutcome.Decided(resolveRegroupingCascade(state, catalog, afterObstruction));
        }
        return outcome;
    }

    /** {@code Frame.GameOverFrame.kind} to the {@code WIN-BG-*} rule that produced it (see {@code Rejection.GameOver}). */
    private static RuleId victoryRuleId(VictoryKind kind) {
        return switch (kind) {
            case NORMAL -> RuleId.WIN_BG_020;
            case END_GAME -> RuleId.WIN_BG_070;
            case ELIMINATION -> RuleId.WIN_BG_080;
        };
    }

    private static DecideOutcome dispatch(GameState state, Catalog catalog, Command command) {
        return switch (command) {
            case Command.PlaceOrder place -> PlanningDecider.decidePlaceOrder(state, catalog, place);
            case Command.RevealOrder reveal -> ExecutionDecider.decideRevealOrder(state, reveal);
            case Command.ExecuteOrder execute -> ExecutionDecider.decideExecuteOrder(state, execute);
            case Command.TakeEventCardOption take -> ExecutionDecider.decideTakeEventCardOption(state, take);
            case Command.PassBuildStep pass -> BuildDecider.decidePassBuildStep(state, pass);
            case Command.BuildWorkers build -> BuildDecider.decideBuildWorkers(state, catalog, build);
            case Command.BuildTransport build -> BuildDecider.decideBuildTransport(state, catalog, build);
            case Command.BuildUnit build -> BuildDecider.decideBuildUnit(state, catalog, build);
            case Command.BuildBase build -> BuildDecider.decideBuildBase(state, catalog, build);
            case Command.PurchaseBuildingOrModule purchase ->
                    BuildDecider.decidePurchaseBuildingOrModule(state, catalog, purchase);
            case Command.DestroyUnit destroy -> decideDestroyUnit(state, destroy);
            case Command.DestroyBase destroy -> decideDestroyBase(state, destroy);
            case Command.DestroyTransport destroy -> decideDestroyTransport(state, destroy);
            case Command.PlayEventCard play -> RegroupingDecider.decidePlayEventCard(state, catalog, play);
            case Command.DeclineEventCards decline -> RegroupingDecider.decideDeclineEventCards(state, catalog, decline);
            case Command.DiscardCombatCards discard -> RegroupingDecider.decideDiscardCombatCards(state, catalog, discard);
        };
    }

    /**
     * {@code RuleId.EXEC_BG_070}: folds {@code events} against a local, never-externally-visible
     * copy of {@code preState} (docs/architecture.md §3.1's cascade seam, first used here), then checks
     * whether the resulting current player is obstructed — repeating, appending a synthesized
     * {@code Event.EventCardDrawn}/{@code Event.ExecutionTurnAdvanced} pair each time, until
     * landing on a player who genuinely has a top-of-stack order (or the stack isn't in the
     * Execution Phase at all, a no-op). The check only ever fires when the stack's top frame is
     * exactly a {@code Frame.ExecutionFrame} — mid-Build ({@code Frame.BuildFrame} on top) means no
     * turn transition has happened yet, so there is nothing to check. A returning order can
     * un-obstruct someone else (popping it exposes a buried order underneath on a shared planet
     * stack), which is exactly why this folds locally step by step rather than judging every
     * player's obstruction against the pre-command state at once. Termination is provable, not
     * just empirically likely: every order remaining anywhere has a top-of-stack owner who is, by
     * definition, not obstructed, so the cascade can run at most {@code turnOrder.size()}
     * synthesized steps before landing on that player; if no order remains anywhere, {@code
     * isObstructed} is false for everyone (its own zero-orders guard) and this loop halts
     * immediately as a no-op.
     */
    private static List<Event> resolveObstruction(GameState preState, List<Event> events) {
        List<Event> result = new ArrayList<>(events);
        GameState state = Applier.applyAll(preState, events);
        while (!state.flow().stack().isEmpty()
                && state.flow().stack().get(0) instanceof Frame.ExecutionFrame executionFrame
                && ExecutionTurnQuery.isObstructed(state, executionFrame.current())) {
            PlayerId current = executionFrame.current();
            EventCardId card = state.eventDeck().get(0);
            PlayerId next = ExecutionTurnQuery.nextTurn(state, current, Optional.empty());
            Event.EventCardDrawn drawn = new Event.EventCardDrawn(current, card);
            Event.ExecutionTurnAdvanced advanced = new Event.ExecutionTurnAdvanced(next);
            result.add(drawn);
            result.add(advanced);
            state = Applier.apply(Applier.apply(state, drawn), advanced);
        }
        return result;
    }

    /**
     * {@code RuleId.REGR_BG_010}'s full ten-step cascade, in two parts. First: once {@code events}
     * (already folded through {@link #resolveObstruction}) leave the flow stack's top frame as a
     * fresh {@code Frame.RegroupingFrame} still at its very first step ({@code
     * RegroupingStep.DESTROY_BASES_AND_TRANSPORTS} — the one moment this is true, since {@code
     * RegroupingDecider}'s own cascade always advances past it before returning), folds {@code
     * RegroupingDecider.resolveSteps1Through7} in. Second — unconditionally, regardless of whether
     * the first part just ran — folds {@code RegroupingDecider.resolveStepConclusions}, which
     * itself is a cheap no-op unless the state is genuinely at rest at Step 8's or Step 9's own
     * conclusion (M5.6): this is what lets Steps 9/10 fire the instant Step 8 has nothing left
     * pending (whether that's because the first part's own Step 8 opening act drew no cards for
     * anyone this round, or because a later {@code Command.PlayEventCard}/{@code
     * Command.DeclineEventCards}/{@code Command.DiscardCombatCards} just closed out the last
     * player's turn there). A no-op otherwise (mid-Build, mid-Execution, or any other frame shape),
     * the same guarded-seam shape {@code resolveObstruction} uses for its own Execution-Phase-only
     * check.
     */
    private static List<Event> resolveRegroupingCascade(GameState preState, Catalog catalog, List<Event> events) {
        List<Event> result = new ArrayList<>(events);
        GameState state = Applier.applyAll(preState, events);
        if (!state.flow().stack().isEmpty()
                && state.flow().stack().get(0) instanceof Frame.RegroupingFrame regroupingFrame
                && regroupingFrame.step() == RegroupingStep.DESTROY_BASES_AND_TRANSPORTS) {
            List<Event> steps1Through7 = RegroupingDecider.resolveSteps1Through7(state, catalog);
            result.addAll(steps1Through7);
            state = Applier.applyAll(state, steps1Through7);
        }
        result.addAll(RegroupingDecider.resolveStepConclusions(state, catalog));
        return result;
    }

    /**
     * {@code RuleId.UNIT_BG_070}: {@code player} voluntarily destroys his own {@code unit} — legal
     * any time he is {@code Frame.ExecutionFrame.current}, whether or not a {@code
     * Frame.BuildFrame} also happens to be open for him.
     */
    private static DecideOutcome decideDestroyUnit(GameState state, Command.DestroyUnit destroy) {
        Optional<Rejection> precondition = destroyPrecondition(state, destroy.player());
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Unit unit = state.units().get(destroy.unit());
        if (unit == null || !unit.controller().equals(destroy.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(destroy.unit(), RuleId.UNIT_BG_070));
        }
        return new DecideOutcome.Decided(List.of(new Event.UnitDestroyed(destroy.player(), destroy.unit())));
    }

    /** {@code RuleId.UNIT_BG_070}: {@code player} voluntarily destroys his own {@code base}; see {@link #decideDestroyUnit}. */
    private static DecideOutcome decideDestroyBase(GameState state, Command.DestroyBase destroy) {
        Optional<Rejection> precondition = destroyPrecondition(state, destroy.player());
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Base base = state.bases().get(destroy.base());
        if (base == null || !destroy.base().owner().equals(destroy.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.BaseNotOwnedByPlayer(destroy.base(), RuleId.UNIT_BG_070));
        }
        return new DecideOutcome.Decided(List.of(new Event.BaseDestroyed(destroy.player(), destroy.base())));
    }

    /** {@code RuleId.UNIT_BG_070}: {@code player} voluntarily destroys his own {@code transport}; see {@link #decideDestroyUnit}. */
    private static DecideOutcome decideDestroyTransport(GameState state, Command.DestroyTransport destroy) {
        Optional<Rejection> precondition = destroyPrecondition(state, destroy.player());
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Transport transport = state.transports().get(destroy.transport());
        if (transport == null || !destroy.transport().owner().equals(destroy.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.TransportNotOwnedByPlayer(destroy.transport(), RuleId.UNIT_BG_070));
        }
        return new DecideOutcome.Decided(
                List.of(new Event.TransportDestroyed(destroy.player(), destroy.transport())));
    }

    /**
     * The shared precondition every voluntary-destruction command needs ({@code
     * RuleId.UNIT_BG_070}): the Execution Phase must be underway at all (else {@code
     * Rejection.WrongPhase}, {@code RuleId.RND_BG_040}) and {@code player} must be {@code
     * Frame.ExecutionFrame.current} (else {@code Rejection.NotYourTurn}, {@code
     * RuleId.EXEC_BG_010}). Unlike every other Execution-Phase command, this does not require the
     * {@code ExecutionFrame} to sit directly on top of the stack — {@link #currentExecutionFrame}
     * looks past an open {@code Frame.BuildFrame} to find it, since destruction is legal
     * independent of whether one is open.
     */
    private static Optional<Rejection> destroyPrecondition(GameState state, PlayerId player) {
        Optional<Frame.ExecutionFrame> executionFrame = currentExecutionFrame(state);
        if (executionFrame.isEmpty()) {
            return Optional.of(new Rejection.WrongPhase(RuleId.RND_BG_040));
        }
        if (!executionFrame.get().current().equals(player)) {
            return Optional.of(
                    new Rejection.NotYourTurn(executionFrame.get().current(), player, RuleId.EXEC_BG_010));
        }
        return Optional.empty();
    }

    /**
     * The {@code Frame.ExecutionFrame} currently on the flow stack, if the Execution Phase has
     * begun — found by scanning the stack rather than assuming it's on top, since {@code
     * Frame.BuildFrame} is the one frame shape that can currently sit above it (M4.4).
     */
    private static Optional<Frame.ExecutionFrame> currentExecutionFrame(GameState state) {
        for (Frame frame : state.flow().stack()) {
            if (frame instanceof Frame.ExecutionFrame executionFrame) {
                return Optional.of(executionFrame);
            }
        }
        return Optional.empty();
    }
}
