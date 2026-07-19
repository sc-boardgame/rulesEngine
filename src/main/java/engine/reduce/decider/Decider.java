package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ExecutionTurnQuery;
import engine.query.RoundQuery;
import engine.query.WinQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.OrderId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.Transport;
import engine.state.Unit;
import engine.state.VictoryKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePSet;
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
 * RegroupingDecider}, {@code SetupDecider}, {@code MobilizeDecider} (M7.1) — each exposing package-private static methods
 * {@link #dispatch} (or, for {@code RegroupingDecider}/{@code SetupDecider}'s command-less
 * cascades, {@link #resolveRegroupingCascade}/{@code SetupDecider#resolveAutoSteps}) routes to,
 * mirroring {@code docs/architecture.md §10}'s "per-phase/step/frame handlers" alongside {@code
 * Decider}/{@code Applier}. Future phases (Battle, Research) are expected to land as
 * further siblings here, not as further growth of this file.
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
     * "Decisions locked in" #1), checked before any command-specific branch runs. Otherwise, folds
     * {@code SetupDecider.resolveAutoSteps} first (M6.3) — a no-op unless {@code state} is
     * genuinely sitting at one of Setup's zero-agency steps, but load-bearing exactly once per
     * game: a fresh {@code GameState.newGame} bootstrap opens on {@code
     * SetupStep.DETERMINE_FIRST_PLAYER} with no prior command to have produced it, so this is the
     * only seam that can ever resolve {@code SET-BG-010} before the very first {@code
     * Command.ChooseFaction} is dispatched — then dispatches {@code command} to its rule
     * evaluation against the resulting state. If accepted, folds the prelude's own events onto the
     * front of the command's, then — exactly once each, at this one seam, regardless of which
     * branch handled the command — resolves elimination (M5.7), any obstruction ({@code
     * RuleId.EXEC_BG_070}, M4.7) the command's own events hand control into, any pending
     * Regrouping cascade (M5.3+), and finally {@code SetupDecider.resolveAutoSteps} again (this
     * time trailing) so a Setup step transition the command itself just caused — e.g. {@code
     * CHOOSE_FACTIONS}' last chooser reaching {@code ASSEMBLE_EVENT_DECK} — cascades immediately
     * rather than waiting on a further no-op command. Centralizing every one of these checks here,
     * rather than teaching each phase-ending branch to perform it itself, is what keeps this from
     * becoming a separate copy of the same logic in every branch that can end a phase or step.
     */
    public static DecideOutcome decide(GameState state, Catalog catalog, Command command) {
        PVector<Frame> stack = state.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.GameOverFrame gameOver) {
            return new DecideOutcome.Refused(new Rejection.GameOver(victoryRuleId(gameOver.kind())));
        }
        List<Event> setupPrelude = SetupDecider.resolveAutoSteps(state, catalog);
        GameState afterPrelude = Applier.applyAll(state, setupPrelude);
        DecideOutcome outcome = dispatch(afterPrelude, catalog, command);
        if (outcome instanceof DecideOutcome.Decided decided) {
            List<Event> combined = new ArrayList<>(setupPrelude);
            combined.addAll(decided.events());
            List<Event> afterElimination = resolveElimination(state, combined);
            List<Event> afterObstruction = resolveObstruction(state, afterElimination);
            List<Event> afterRegrouping = resolveRegroupingCascade(state, catalog, afterObstruction);
            return new DecideOutcome.Decided(resolveTrailingSetupCascade(state, catalog, afterRegrouping));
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
            case Command.ChooseFaction choose -> SetupDecider.decideChooseFaction(state, catalog, choose);
            case Command.PlacePlanet placePlanet -> SetupDecider.decidePlacePlanet(state, catalog, placePlanet);
            case Command.PlaceBase placeBase -> SetupDecider.decidePlaceBase(state, catalog, placeBase);
            case Command.DeclineBasePlacement decline -> SetupDecider.decideDeclineBasePlacement(state, decline);
            case Command.PlaceZAxisRoute place -> SetupDecider.decidePlaceZAxisRoute(state, catalog, place);
            case Command.PlaceStartingForces place -> SetupDecider.decidePlaceStartingForces(state, catalog, place);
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
            case Command.MoveUnit move -> MobilizeDecider.decideMoveUnit(state, catalog, move);
            case Command.TransportUnit transport -> MobilizeDecider.decideTransportUnit(state, catalog, transport);
            case Command.LiftBase lift -> MobilizeDecider.decideLiftBase(state, catalog, lift);
            case Command.PassMobilizeStep pass -> MobilizeDecider.decidePassMobilizeStep(state, pass);
            case Command.PairSkirmish pair -> BattleDecider.decidePairSkirmish(state, pair);
            case Command.UnpairSkirmish unpair -> BattleDecider.decideUnpairSkirmish(state, unpair);
            case Command.ConfirmArrangement confirm -> BattleDecider.decideConfirmArrangement(state, confirm);
            case Command.AssignSupport assign -> BattleDecider.decideAssignSupport(state, assign);
            case Command.UnassignSupport unassign -> BattleDecider.decideUnassignSupport(state, unassign);
            case Command.ConfirmSupport confirm -> BattleDecider.decideConfirmSupport(state, confirm);
            case Command.PlaceStandardCard place -> BattleDecider.decidePlaceStandardCard(state, catalog, place);
            case Command.PlaceReinforcementCard place ->
                    BattleDecider.decidePlaceReinforcementCard(state, catalog, place);
            case Command.PlaceCombatCardFromDeck place ->
                    BattleDecider.decidePlaceCombatCardFromDeck(state, catalog, place);
            case Command.UnplaceCombatCard unplace -> BattleDecider.decideUnplaceCombatCard(state, unplace);
            case Command.ConfirmCardPlacement confirm ->
                    BattleDecider.decideConfirmCardPlacement(state, catalog, confirm);
            case Command.ResolveSkirmish resolve -> BattleDecider.decideResolveSkirmish(state, catalog, resolve);
            case Command.ChooseSkirmishTarget choose ->
                    BattleDecider.decideChooseSkirmishTarget(state, catalog, choose);
            case Command.Retreat retreat -> BattleDecider.decideRetreat(state, catalog, retreat);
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
     *
     * <p>{@code RuleId.WIN_BG_100} (M5.7) extends the same loop with a second, higher-priority
     * trigger: an eliminated current player who still has an order remaining never gets a genuine
     * turn, whether or not he is classically "obstructed" — obstruction only judges burial, but an
     * eliminated player must be skipped even when his order sits fully reachable on top of its
     * stack. The "still has an order remaining" guard mirrors {@code
     * ExecutionTurnQuery.isObstructed}'s own zero-orders guard exactly, and for the same reason: an
     * eliminated player who has already discarded every order of his own must never re-trigger this
     * branch, or {@code current} would never move past him once nobody else has any order left
     * either (the same vacuous-obstruction bug {@code isObstructed}'s own guard was written to
     * avoid, M4.7). When {@code current} is eliminated, this discards at most one of his reachable
     * orders per iteration ({@code Event.OrderReturned}, "discarded without effect when it reaches
     * the top") and advances with no {@code Event.EventCardDrawn} penalty — {@code RuleId.WIN_BG_100}
     * forbids affecting an eliminated player at all, so no punitive draw is ever dealt to him. If
     * none of his remaining orders is currently reachable, nothing is discarded this pass; the loop
     * still advances past him, and any buried order of his is caught the next time the turn cycle
     * reaches him. Discarding his reachable order can itself be the Execution Phase's very last
     * order returning — unlike the classic obstruction branch, which never removes an order at all
     * — so this checks {@code ExecutionDecider.isLastOrderOfExecutionPhase} the same way {@code
     * ExecutionDecider.returnOrderAndAdvance} does for a genuine player-driven return, ending the
     * phase ({@code Event.RegroupingPhaseBegan}) instead of advancing the turn when it fires.
     */
    private static List<Event> resolveObstruction(GameState preState, List<Event> events) {
        List<Event> result = new ArrayList<>(events);
        GameState state = Applier.applyAll(preState, events);
        while (!state.flow().stack().isEmpty()
                && state.flow().stack().get(0) instanceof Frame.ExecutionFrame executionFrame
                && (isEliminatedWithOrders(state, executionFrame.current())
                        || ExecutionTurnQuery.isObstructed(state, executionFrame.current()))) {
            PlayerId current = executionFrame.current();
            if (isEliminatedWithOrders(state, current)) {
                Optional<OrderId> reachable = reachableOrderFor(state, current);
                if (reachable.isEmpty()) {
                    Event.ExecutionTurnAdvanced advanced = new Event.ExecutionTurnAdvanced(
                            ExecutionTurnQuery.nextTurn(state, current, Optional.empty()));
                    result.add(advanced);
                    state = Applier.apply(state, advanced);
                    continue;
                }
                OrderId order = reachable.get();
                boolean lastOrder = ExecutionDecider.isLastOrderOfExecutionPhase(state, order);
                Event.OrderReturned returned = new Event.OrderReturned(order, state.orders().get(order).planet());
                result.add(returned);
                state = Applier.apply(state, returned);
                if (lastOrder) {
                    Event.RegroupingPhaseBegan began = new Event.RegroupingPhaseBegan();
                    result.add(began);
                    state = Applier.apply(state, began);
                } else {
                    Event.ExecutionTurnAdvanced advanced = new Event.ExecutionTurnAdvanced(
                            ExecutionTurnQuery.nextTurn(state, current, Optional.empty()));
                    result.add(advanced);
                    state = Applier.apply(state, advanced);
                }
            } else {
                EventCardId card = state.eventDeck().get(0);
                PlayerId next = ExecutionTurnQuery.nextTurn(state, current, Optional.empty());
                Event.EventCardDrawn drawn = new Event.EventCardDrawn(current, card);
                Event.ExecutionTurnAdvanced advanced = new Event.ExecutionTurnAdvanced(next);
                result.add(drawn);
                result.add(advanced);
                state = Applier.apply(Applier.apply(state, drawn), advanced);
            }
        }
        return result;
    }

    /**
     * {@code RuleId.WIN_BG_100}: {@code player} is eliminated and still has at least one order left
     * to be caught. A {@code player} absent from {@code state.players()} entirely (a minimal
     * fixture that never seated him) reads as not-eliminated — there is no {@code Player} record to
     * consult.
     */
    private static boolean isEliminatedWithOrders(GameState state, PlayerId player) {
        Player record = state.players().get(player);
        return record != null && record.eliminated() && ExecutionTurnQuery.hasRemainingOrders(state, player);
    }

    /**
     * {@code RuleId.WIN_BG_100}: the deterministic choice of which one of {@code player}'s
     * currently-reachable (top-of-stack) orders {@link #resolveObstruction} force-discards this
     * pass, when more than one happens to be reachable at once (possible when his orders sit on
     * different planets) — sorted by {@code (type, special, index)} rather than left to {@code
     * GameState.orders()}'s own iteration order, so the engine's replay stays deterministic
     * (CLAUDE.md's non-negotiable properties).
     */
    private static Optional<OrderId> reachableOrderFor(GameState state, PlayerId player) {
        return state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player) && ExecutionTurnQuery.isTopOfStack(state, id))
                .sorted(Comparator.comparing(OrderId::type)
                        .thenComparing(OrderId::special)
                        .thenComparingInt(OrderId::index))
                .findFirst();
    }

    /**
     * {@code RuleId.WIN_BG_090}/{@code RuleId.WIN_BG_080} (M5.7): folds {@code events} against a
     * local scratch copy of {@code preState}, then flags {@code Event.PlayerEliminated} for every
     * not-yet-eliminated player who had at least one base or unit in {@code preState} and now has
     * none ({@code WinQuery.isEliminated}) — checked after *every* command's own events fold,
     * across every phase, not just Regrouping Step 1, since M4.6's voluntary destroy commands can
     * already zero a player out mid-Execution-Phase on their own. The "had one in {@code preState}"
     * half is load-bearing, not redundant: a player who never had a base or unit at all (a stand-in
     * test fixture built for some other rule entirely, or — once real Setup exists, M6 — a genuinely
     * unreachable configuration) must never read as newly eliminated just because {@code decide} was
     * called against him at all; only an actual loss, mid-game, triggers {@code RuleId.WIN_BG_090}.
     * Immediately after, checks {@code RuleId.WIN_BG_080}: if exactly one non-eliminated player now
     * remains, appends {@code Event.GameEnded(ELIMINATION, {survivor})} — the sole survivor wins
     * without waiting for Regrouping. {@link RegroupingDecider} calls {@link
     * #resolveEliminationAgainst} directly (package-private) for the one other place a command's own
     * events can newly eliminate someone: Regrouping Step 1's automatic base/transport destruction,
     * folded from inside {@code RegroupingDecider.resolveSteps1Through7} itself, immediately after
     * Step 1, so Step 6's Normal Victory check already sees accurate {@code Player.eliminated} flags.
     */
    private static List<Event> resolveElimination(GameState preState, List<Event> events) {
        GameState state = Applier.applyAll(preState, events);
        List<Event> result = new ArrayList<>(events);
        result.addAll(resolveEliminationAgainst(preState, state));
        return result;
    }

    /**
     * The core of {@link #resolveElimination}, factored out so {@code RegroupingDecider} can fold
     * it against its own locally-advanced scratch state mid-cascade (Regrouping Step 1) rather than
     * re-deriving the same "who's newly eliminated, does a lone survivor remain" logic itself.
     * {@code before} is the state immediately prior to whatever just folded into {@code after} — the
     * reference {@link WinQuery#isEliminated} needs to tell a genuine loss apart from "never had
     * one." A player absent from {@code after.players()} entirely (a minimal fixture that never
     * seated him) is skipped outright — there is no {@code Player} record to flag.
     */
    static List<Event> resolveEliminationAgainst(GameState before, GameState after) {
        List<Event> events = new ArrayList<>();
        GameState current = after;
        for (PlayerId playerId : RoundQuery.seatingOrder(current)) {
            Player player = current.players().get(playerId);
            if (player == null || player.eliminated()) {
                continue;
            }
            if (!WinQuery.isEliminated(before, playerId) && WinQuery.isEliminated(current, playerId)) {
                Event.PlayerEliminated eliminated = new Event.PlayerEliminated(playerId);
                events.add(eliminated);
                current = Applier.apply(current, eliminated);
            }
        }
        Optional<PlayerId> survivor = WinQuery.eliminationVictoryWinner(current);
        if (survivor.isPresent()) {
            events.add(new Event.GameEnded(VictoryKind.ELIMINATION, HashTreePSet.singleton(survivor.get())));
        }
        return events;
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
     * {@code SetupDecider}'s own trailing half of the pre/post-dispatch pair {@link
     * SetupDecider#resolveAutoSteps} needs (see that class's own Javadoc for why a Setup cascade,
     * uniquely, needs both): folds {@code events} (already folded through every earlier cascade
     * seam), then — a cheap no-op unless the state is genuinely sitting at {@code
     * SetupStep.DETERMINE_FIRST_PLAYER} or {@code ASSEMBLE_EVENT_DECK} — resolves whatever comes
     * next. This is what lets, e.g., {@code CHOOSE_FACTIONS}'s last {@code Event.FactionChosen}
     * immediately cascade into {@code ASSEMBLE_EVENT_DECK}'s own auto-content within the same
     * {@code decide} call, rather than waiting for a further no-op command to notice the step
     * changed.
     */
    private static List<Event> resolveTrailingSetupCascade(GameState preState, Catalog catalog, List<Event> events) {
        List<Event> result = new ArrayList<>(events);
        GameState state = Applier.applyAll(preState, events);
        result.addAll(SetupDecider.resolveAutoSteps(state, catalog));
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
     * Rejection.WrongPhase}, {@code RuleId.RND_BG_040}), {@code player} must be {@code
     * Frame.ExecutionFrame.current} (else {@code Rejection.NotYourTurn}, {@code
     * RuleId.EXEC_BG_010}), and no {@code Frame.BattleFrame} may sit anywhere on the stack ({@code
     * Rejection.CannotDestroyDuringBattle} — {@code UNIT-BG-070}'s own "except during a battle"
     * clause, newly reachable as of M8.3 now that a battle is left genuinely open across separate
     * commands; see {@code Command.DestroyUnit}'s Javadoc). Unlike every other Execution-Phase
     * command, this does not require the {@code ExecutionFrame} to sit directly on top of the
     * stack — {@link #currentExecutionFrame} looks past an open {@code Frame.BuildFrame} to find
     * it, since destruction is legal independent of whether one is open.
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
        for (Frame frame : state.flow().stack()) {
            if (frame instanceof Frame.BattleFrame) {
                return Optional.of(new Rejection.CannotDestroyDuringBattle(RuleId.UNIT_BG_070));
            }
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
