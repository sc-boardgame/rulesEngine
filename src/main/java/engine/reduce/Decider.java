package engine.reduce;

import engine.catalog.BuildingDef;
import engine.catalog.Catalog;
import engine.catalog.Cost;
import engine.catalog.Faction;
import engine.catalog.ModuleDef;
import engine.catalog.UnitDef;
import engine.catalog.UnitDefId;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BuildOrderQuery;
import engine.query.ConstructionQuery;
import engine.query.ExecutionTurnQuery;
import engine.query.OrderPlacementQuery;
import engine.query.ResourcePaymentQuery;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.ResourcePaymentQuery.LegalPaymentOutcome;
import engine.query.ResourcePaymentQuery.PaymentOutcome;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.BaseId;
import engine.state.BuildStep;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.VictoryKind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.pcollections.PVector;

/**
 * Rule evaluation: reads {@link GameState}, never produces it (docs/architecture.md §3.1). An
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

    /**
     * The shared precondition every Execution-Phase command needs when it requires the {@code
     * Frame.ExecutionFrame} to sit directly on top of the stack (unlike {@link #destroyPrecondition},
     * which deliberately scans past an open {@code Frame.BuildFrame}): the phase must be underway at
     * all ({@code RuleId.RND_BG_040}), and the acting player must be {@code
     * Frame.ExecutionFrame.current} ({@code RuleId.EXEC_BG_010}).
     */
    private sealed interface TurnCheck {
        record Ok(Frame.ExecutionFrame frame) implements TurnCheck {
        }

        record Refused(Rejection rejection) implements TurnCheck {
        }
    }

    private static TurnCheck currentPlayerExecutionFrame(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame executionFrame)) {
            return new TurnCheck.Refused(new Rejection.WrongPhase(RuleId.RND_BG_040));
        }
        if (!executionFrame.current().equals(player)) {
            return new TurnCheck.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), player, RuleId.EXEC_BG_010));
        }
        return new TurnCheck.Ok(executionFrame);
    }

    /**
     * The shared tail every order-resolving Execution-Phase command needs: return {@code id} (with
     * any {@code leading} events, e.g. {@code EventCardDrawn}, ahead of it), then either end the
     * phase ({@code Event.RegroupingPhaseBegan}, {@code RuleId.RND_BG_020}) if {@code id} was the
     * last order anywhere, or hand the turn to whoever's next ({@code
     * Event.ExecutionTurnAdvanced}) via {@code ExecutionTurnQuery.nextTurn} — {@code decide}, not
     * {@code Applier}, judges "who's next" (docs/architecture.md §3.1).
     */
    private static List<Event> returnOrderAndAdvance(
            GameState state, PlayerId currentPlayer, OrderId id, PlanetId planet, List<Event> leading) {
        List<Event> events = new ArrayList<>(leading);
        events.add(new Event.OrderReturned(id, planet));
        if (isLastOrderOfExecutionPhase(state, id)) {
            events.add(new Event.RegroupingPhaseBegan());
        } else {
            events.add(new Event.ExecutionTurnAdvanced(
                    ExecutionTurnQuery.nextTurn(state, currentPlayer, Optional.of(id))));
        }
        return events;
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
            return new DecideOutcome.Decided(resolveObstruction(state, decided.events()));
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
            case Command.PlaceOrder place -> decidePlaceOrder(state, catalog, place);
            case Command.RevealOrder reveal -> decideRevealOrder(state, reveal);
            case Command.ExecuteOrder execute -> decideExecuteOrder(state, execute);
            case Command.TakeEventCardOption take -> decideTakeEventCardOption(state, take);
            case Command.PassBuildStep pass -> decidePassBuildStep(state, pass);
            case Command.BuildWorkers build -> decideBuildWorkers(state, catalog, build);
            case Command.BuildTransport build -> decideBuildTransport(state, catalog, build);
            case Command.BuildUnit build -> decideBuildUnit(state, catalog, build);
            case Command.BuildBase build -> decideBuildBase(state, catalog, build);
            case Command.PurchaseBuildingOrModule purchase -> decidePurchaseBuildingOrModule(state, catalog, purchase);
            case Command.DestroyUnit destroy -> decideDestroyUnit(state, destroy);
            case Command.DestroyBase destroy -> decideDestroyBase(state, destroy);
            case Command.DestroyTransport destroy -> decideDestroyTransport(state, destroy);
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
        GameState state = preState;
        for (Event event : events) {
            state = Applier.apply(state, event);
        }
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
     * {@code PLAN-BG-020} turn order, then {@code PLAN-BG-040} placement legality, then
     * {@code PLAN-BG-015}'s fixed per-type token supply. Refused outright, before any of that, if
     * the Execution Phase has already started ({@code RuleId.RND_BG_030}: placement is a
     * Planning-Phase-only act) — the root frame is by then a {@code Frame.ExecutionFrame}, not a
     * {@code Frame.PlanningFrame}. If this placement is the round's last (the current
     * {@code PlanningFrame}'s {@code pending} schedule has exactly one slot left), also emits
     * {@code Event.ExecutionPhaseBegan} alongside {@code Event.OrderPlaced} — {@code decide}, not
     * {@code Applier}, is the one that reads state to make the "Execution begins" judgment call
     * (docs/architecture.md §3.1).
     */
    private static DecideOutcome decidePlaceOrder(GameState state, Catalog catalog, Command.PlaceOrder place) {
        PVector<Frame> stack = state.flow().stack();
        if (!stack.isEmpty() && !(stack.get(0) instanceof Frame.PlanningFrame)) {
            return new DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_030));
        }
        PlayerId expected = expectedPlacer(state);
        if (!expected.equals(place.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, place.player(), RuleId.PLAN_BG_020));
        }
        if (!OrderPlacementQuery.mayPlaceOrder(state, place.player(), place.planet())) {
            return new DecideOutcome.Refused(
                    new Rejection.NoFriendlyPresence(place.planet(), RuleId.PLAN_BG_040));
        }
        // Command has no way to request a special order yet — SPO-BG-*/SPO-BW-* placement and
        // the R&D-module gate land at M10/M12.
        boolean special = false;
        int placed = placedCount(state, place.player(), place.type(), special);
        int max = catalog.normalOrderTokenCounts().get(place.type());
        if (placed >= max) {
            return new DecideOutcome.Refused(
                    new Rejection.OrderTypeExhausted(place.type(), RuleId.PLAN_BG_015));
        }
        OrderId id = new OrderId(place.player(), place.type(), special, placed);
        Event.OrderPlaced orderPlaced = new Event.OrderPlaced(id, place.planet());
        if (isLastPlacementOfRound(state)) {
            return new DecideOutcome.Decided(
                    List.of(orderPlaced, new Event.ExecutionPhaseBegan(state.flow().firstPlayer())));
        }
        return new DecideOutcome.Decided(List.of(orderPlaced));
    }

    /**
     * Whether {@code place} (already validated as the current pending head) is the round's last
     * placement — the sole reason {@code decide}, not {@code Applier}, can tell "Execution begins"
     * is a fact of this command at all: a fresh {@code PlanningFrame} (stack empty) is always at
     * least the round's first placement, never its last.
     */
    private static boolean isLastPlacementOfRound(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty()) {
            return false;
        }
        Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
        return frame.pending().size() == 1;
    }

    /**
     * {@code RuleId.EXEC_BG_010} (must be the Execution Phase, and {@code reveal.player()}'s
     * turn), then {@code Rejection.OrderAlreadyRevealed} if a reveal is already pending for that
     * player, then {@code RuleId.EXEC_BG_020} ({@code reveal.order()} must belong to {@code
     * reveal.player()} and currently be the visible, top-of-stack token on its planet). Emits
     * only {@code Event.OrderRevealed} — no return, no turn advance; those are
     * {@code decideExecuteOrder}/{@code decideTakeEventCardOption}'s job once the player picks
     * one of the two follow-ups.
     */
    private static DecideOutcome decideRevealOrder(GameState state, Command.RevealOrder reveal) {
        TurnCheck check = currentPlayerExecutionFrame(state, reveal.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        if (executionFrame.revealed().isPresent()) {
            return new DecideOutcome.Refused(
                    new Rejection.OrderAlreadyRevealed(executionFrame.revealed().get(), RuleId.EXEC_BG_030));
        }
        OrderId id = reveal.order();
        if (!id.owner().equals(reveal.player()) || !ExecutionTurnQuery.isTopOfStack(state, id)) {
            return new DecideOutcome.Refused(new Rejection.OrderNotRevealable(id, RuleId.EXEC_BG_020));
        }
        Order order = state.orders().get(id);
        return new DecideOutcome.Decided(List.of(new Event.OrderRevealed(id, order.planet())));
    }

    /**
     * {@code RuleId.EXEC_BG_010} phase/turn guard, then {@code Rejection.OrderNotRevealed} unless
     * {@code execute.order()} is exactly the order already revealed for {@code execute.player()}
     * ({@code RuleId.EXEC_BG_030}: an order must be revealed before it can be resolved). A Build
     * order ({@code RuleId.BLD_BG_020}) with at least one reachable sub-step instead commits to
     * building: emits only {@code Event.BuildingStarted}, leaving the order revealed and in
     * progress rather than returning it immediately. Every other case — Mobilize/Research, or a
     * Build order with neither a friendly base nor unit at all ({@code RuleId.BLD_BG_070}) —
     * computes the round's next actor via {@code ExecutionTurnQuery.nextTurn} (treating
     * {@code id} as already gone) and stamps it on the turn-advance event, the ordinary no-op
     * shape — {@code decide}, not {@code Applier}, judges "who's next" (docs/architecture.md §3.1).
     */
    private static DecideOutcome decideExecuteOrder(GameState state, Command.ExecuteOrder execute) {
        TurnCheck check = currentPlayerExecutionFrame(state, execute.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        OrderId id = execute.order();
        if (!executionFrame.revealed().equals(Optional.of(id))) {
            return new DecideOutcome.Refused(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030));
        }
        Order order = state.orders().get(id);
        if (id.type() == OrderType.BUILD) {
            Optional<BuildStep> firstStep = BuildOrderQuery.firstReachableStep(state, id.owner(), order.planet());
            if (firstStep.isPresent()) {
                return new DecideOutcome.Decided(
                        List.of(new Event.BuildingStarted(id, order.planet(), firstStep.get())));
            }
        }
        return new DecideOutcome.Decided(
                returnOrderAndAdvance(state, executionFrame.current(), id, order.planet(), List.of()));
    }

    /**
     * {@code RuleId.RND_BG_020}: whether {@code returning} is the very last order left anywhere in {@code
     * state.orders()} — i.e. this order's return ends the Execution Phase outright, rather than
     * merely handing the turn to another player. {@code decide} checks this on the pre-fold state,
     * the same "judge on what's about to change" timing {@code ExecutionTurnQuery.nextTurn} already
     * uses for {@code removing}.
     */
    private static boolean isLastOrderOfExecutionPhase(GameState state, OrderId returning) {
        return state.orders().size() == 1 && state.orders().containsKey(returning);
    }

    /**
     * {@code RuleId.BLD_BG_020} phase guard: legal only when a {@code Frame.BuildFrame} is open on
     * top of the stack (else {@code Rejection.NoBuildInProgress}), belonging to the acting player
     * (else {@code Rejection.NotYourTurn}, reading "current" off the {@code ExecutionFrame} the
     * build frame always sits directly above) and naming exactly the order it's open for (else
     * {@code Rejection.NoBuildInProgress}). {@code RuleId.BLD_BG_030}: if another sub-step is
     * still reachable after the frame's current one, emits {@code Event.BuildStepAdvanced}; if
     * none is, this was the order's last reachable sub-step, so it closes out exactly like a
     * non-Build {@code Command.ExecuteOrder} would — {@code Event.OrderReturned}/{@code
     * ExecutionTurnAdvanced}, computed via {@code ExecutionTurnQuery.nextTurn} the same way.
     */
    private static DecideOutcome decidePassBuildStep(GameState state, Command.PassBuildStep pass) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame buildFrame)
                || !buildFrame.order().equals(pass.order())) {
            return new DecideOutcome.Refused(new Rejection.NoBuildInProgress(pass.order(), RuleId.BLD_BG_020));
        }
        Frame.ExecutionFrame executionFrame = (Frame.ExecutionFrame) stack.get(1);
        if (!executionFrame.current().equals(pass.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), pass.player(), RuleId.EXEC_BG_010));
        }
        Optional<BuildStep> next = BuildOrderQuery.nextReachableStep(
                state, pass.player(), buildFrame.planet(), buildFrame.step());
        if (next.isPresent()) {
            return new DecideOutcome.Decided(List.of(new Event.BuildStepAdvanced(pass.order(), next.get())));
        }
        return new DecideOutcome.Decided(
                returnOrderAndAdvance(state, pass.player(), pass.order(), buildFrame.planet(), List.of()));
    }

    /**
     * {@code RuleId.BLD_BG_080}: pay {@code count} workers' worth of cost and build them, while
     * {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}. Any number may be built, so the
     * only refusal paths are the shared Build-frame precondition and an illegal/incorrect payment
     * (M4.1's Gap 3 corrected shape: {@code decide} classifies the whole proposed assignment
     * before deciding anything else, refusing with no events on the first illegal card).
     */
    private static DecideOutcome decideBuildWorkers(GameState state, Catalog catalog, Command.BuildWorkers build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Faction faction = catalog.leaders().get(build.player());
        Cost perWorker = catalog.workers().get(faction).cost();
        Cost totalCost = new Cost(perWorker.mineral() * build.count(), perWorker.gas() * build.count());
        return switch (classifyPayment(state, catalog, build.player(), build.payment(), totalCost)) {
            case PaymentResult.Failed failed -> new DecideOutcome.Refused(failed.rejection());
            case PaymentResult.Ok ok -> new DecideOutcome.Decided(
                    List.of(new Event.WorkersBuilt(build.order(), build.count(), ok.payments())));
        };
    }

    /**
     * {@code RuleId.BLD_BG_090}/{@code BLD_BG_100}: {@code route} must connect to the order's
     * active planet, and {@code player} must not already have one of his own transports there,
     * while {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}.
     */
    private static DecideOutcome decideBuildTransport(GameState state, Catalog catalog, Command.BuildTransport build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        if (!ConstructionQuery.routeConnectsToPlanet(state, build.route(), frame.planet())) {
            return new DecideOutcome.Refused(new Rejection.RouteNotConnected(build.route(), RuleId.BLD_BG_090));
        }
        if (ConstructionQuery.hasOwnTransportOnRoute(state, build.player(), build.route())) {
            return new DecideOutcome.Refused(new Rejection.TransportAlreadyOnRoute(build.route(), RuleId.BLD_BG_100));
        }
        Faction faction = catalog.leaders().get(build.player());
        Cost cost = catalog.transports().get(faction).cost();
        TransportId id = new TransportId(build.player(), nextTransportIndex(state, build.player()));
        return switch (classifyPayment(state, catalog, build.player(), build.payment(), cost)) {
            case PaymentResult.Failed failed -> new DecideOutcome.Refused(failed.rejection());
            case PaymentResult.Ok ok -> new DecideOutcome.Decided(
                    List.of(new Event.TransportBuilt(build.order(), id, build.route(), ok.payments())));
        };
    }

    /**
     * {@code RuleId.BLD_BG_110}: the target area must be friendly-or-empty, and {@code
     * RuleId.UNIT_BG_030}: this Build order's running tally (plus this unit) must not exceed the
     * player's unit build limit, while {@code Frame.BuildFrame} sits at {@link BuildStep#UNITS}.
     */
    private static DecideOutcome decideBuildUnit(GameState state, Catalog catalog, Command.BuildUnit build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.UNITS);
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        Player player = state.players().get(build.player());
        int limit = ConstructionQuery.unitBuildLimit(player);
        if (frame.unitsBuilt() + 1 > limit) {
            return new DecideOutcome.Refused(new Rejection.UnitBuildLimitExceeded(limit, RuleId.UNIT_BG_030));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, build.player(), frame.planet(), build.areaIndex())) {
            return new DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(frame.planet(), build.areaIndex(), RuleId.BLD_BG_110));
        }
        UnitDef unitDef = catalog.units().get(build.unit());
        UnitId id = new UnitId(build.unit(), nextUnitIndex(state, build.unit()));
        int unitsBuiltThisOrder = frame.unitsBuilt() + 1;
        return switch (classifyPayment(state, catalog, build.player(), build.payment(), unitDef.cost())) {
            case PaymentResult.Failed failed -> new DecideOutcome.Refused(failed.rejection());
            case PaymentResult.Ok ok -> new DecideOutcome.Decided(List.of(new Event.UnitBuilt(
                    build.order(), id, frame.planet(), build.areaIndex(), unitsBuiltThisOrder, ok.payments())));
        };
    }

    /**
     * {@code RuleId.BLD_BG_120}: at most one base per order, in an area with a friendly unit;
     * {@code RuleId.BLD_BG_130}: at most one base per planet, ever; {@code RuleId.BLD_BG_140}: no
     * enemy base already in the target area — while {@code Frame.BuildFrame} sits at
     * {@link BuildStep#BASE}.
     */
    private static DecideOutcome decideBuildBase(GameState state, Catalog catalog, Command.BuildBase build) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, build.player(), build.order(), BuildStep.BASE);
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        if (frame.baseBuilt()) {
            return new DecideOutcome.Refused(new Rejection.BaseAlreadyBuiltThisOrder(RuleId.BLD_BG_120));
        }
        if (OrderPlacementQuery.hasFriendlyBase(state, build.player(), frame.planet())) {
            return new DecideOutcome.Refused(new Rejection.BaseAlreadyOnPlanet(frame.planet(), RuleId.BLD_BG_130));
        }
        if (!ConstructionQuery.hasFriendlyUnitInArea(state, build.player(), frame.planet(), build.areaIndex())) {
            return new DecideOutcome.Refused(
                    new Rejection.NoFriendlyUnitInArea(frame.planet(), build.areaIndex(), RuleId.BLD_BG_120));
        }
        if (ConstructionQuery.hasEnemyBaseInArea(state, build.player(), frame.planet(), build.areaIndex())) {
            return new DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(frame.planet(), build.areaIndex(), RuleId.BLD_BG_140));
        }
        Faction faction = catalog.leaders().get(build.player());
        Cost cost = catalog.bases().get(faction).cost();
        BaseId id = new BaseId(build.player(), nextBaseIndex(state, build.player()));
        return switch (classifyPayment(state, catalog, build.player(), build.payment(), cost)) {
            case PaymentResult.Failed failed -> new DecideOutcome.Refused(failed.rejection());
            case PaymentResult.Ok ok -> new DecideOutcome.Decided(List.of(
                    new Event.BaseBuilt(build.order(), id, frame.planet(), build.areaIndex(), ok.payments())));
        };
    }

    /**
     * {@code RuleId.BLD_BG_150}: at most one building purchase and one module purchase per order,
     * tracked independently via {@code Frame.BuildFrame.buildingPurchased}/{@code
     * modulePurchased}, while the frame sits at {@link BuildStep#UPGRADES}. Looks up {@code
     * upgrade}'s track/level from the catalog so the resulting event carries it — {@code Applier}
     * never re-derives it (docs/architecture.md §3.1).
     */
    private static DecideOutcome decidePurchaseBuildingOrModule(
            GameState state, Catalog catalog, Command.PurchaseBuildingOrModule purchase) {
        Optional<Rejection> precondition =
                buildFramePrecondition(state, purchase.player(), purchase.order(), BuildStep.UPGRADES);
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Frame.BuildFrame frame = (Frame.BuildFrame) state.flow().stack().get(0);
        return switch (purchase.upgrade()) {
            case Command.PurchaseBuildingOrModule.Upgrade.Building building -> {
                if (frame.buildingPurchased()) {
                    yield new DecideOutcome.Refused(
                            new Rejection.BuildingAlreadyPurchasedThisOrder(RuleId.BLD_BG_150));
                }
                BuildingDef def = catalog.buildings().get(building.id());
                yield switch (classifyPayment(state, catalog, purchase.player(), purchase.payment(), def.cost())) {
                    case PaymentResult.Failed failed -> new DecideOutcome.Refused(failed.rejection());
                    case PaymentResult.Ok ok -> new DecideOutcome.Decided(List.of(new Event.BuildingPurchased(
                            purchase.order(), building.id(), def.track(), def.level(), ok.payments())));
                };
            }
            case Command.PurchaseBuildingOrModule.Upgrade.Module module -> {
                if (frame.modulePurchased()) {
                    yield new DecideOutcome.Refused(
                            new Rejection.ModuleAlreadyPurchasedThisOrder(RuleId.BLD_BG_150));
                }
                ModuleDef def = catalog.modules().get(module.id());
                yield switch (classifyPayment(state, catalog, purchase.player(), purchase.payment(), def.cost())) {
                    case PaymentResult.Failed failed -> new DecideOutcome.Refused(failed.rejection());
                    case PaymentResult.Ok ok -> new DecideOutcome.Decided(
                            List.of(new Event.ModulePurchased(purchase.order(), module.id(), ok.payments())));
                };
            }
        };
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

    /**
     * The shared precondition every construction command needs: a {@code Frame.BuildFrame} for
     * exactly {@code order} is open (else {@code Rejection.NoBuildInProgress}, {@code
     * RuleId.BLD_BG_020}), belonging to the acting player (else {@code Rejection.NotYourTurn},
     * {@code RuleId.EXEC_BG_010}), currently at {@code expectedStep} (else {@code
     * Rejection.WrongBuildStep}, {@code RuleId.BLD_BG_030}: fixed order, e.g. a unit-construction
     * command while the frame has already moved on to {@code UPGRADES}/{@code BASE}).
     */
    private static Optional<Rejection> buildFramePrecondition(
            GameState state, PlayerId player, OrderId order, BuildStep expectedStep) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.BuildFrame buildFrame)
                || !buildFrame.order().equals(order)) {
            return Optional.of(new Rejection.NoBuildInProgress(order, RuleId.BLD_BG_020));
        }
        Frame.ExecutionFrame executionFrame = (Frame.ExecutionFrame) stack.get(1);
        if (!executionFrame.current().equals(player)) {
            return Optional.of(new Rejection.NotYourTurn(executionFrame.current(), player, RuleId.EXEC_BG_010));
        }
        if (buildFrame.step() != expectedStep) {
            return Optional.of(new Rejection.WrongBuildStep(buildFrame.step(), RuleId.BLD_BG_030));
        }
        return Optional.empty();
    }

    /** Rule evaluation's result for a proposed resource payment: the per-card outcome map, or why it was refused. */
    private sealed interface PaymentResult {
        record Ok(Map<ResourceCardId, CardPayment> payments) implements PaymentResult {
        }

        record Failed(Rejection rejection) implements PaymentResult {
        }
    }

    /**
     * {@code RuleId.RES_BG_010}…{@code 100}: classifies every card in {@code assignment} via
     * {@code ResourcePaymentQuery.classify} before deciding anything else (M4.1's Gap 3 corrected
     * shape) — refuses with no events on the first card that isn't {@code player}'s to assign to,
     * or that classifies {@code ILLEGAL}, or if the total spends more workers than {@code
     * player} has available ({@code RuleId.RES_BG_020}), or if the resulting mineral/gas totals
     * (split by each card's {@code ResourceType}) don't exactly match {@code cost} ({@code
     * RuleId.RES_BG_020}: "each worker placed pays one resource, matching the card"). Only once
     * every check passes does it return the per-card outcome map a construction event carries.
     */
    private static PaymentResult classifyPayment(
            GameState state, Catalog catalog, PlayerId player, Map<ResourceCardId, Integer> assignment, Cost cost) {
        Set<ResourceCardId> available = ResourcePaymentQuery.availableResourceCards(state, player);
        Map<ResourceCardId, CardPayment> payments = new HashMap<>();
        int totalWorkers = 0;
        int mineralsPaid = 0;
        int gasPaid = 0;
        for (Map.Entry<ResourceCardId, Integer> entry : assignment.entrySet()) {
            ResourceCardId card = entry.getKey();
            int additionalWorkers = entry.getValue();
            if (!available.contains(card)) {
                return new PaymentResult.Failed(new Rejection.IllegalResourcePayment(card, RuleId.RES_BG_030));
            }
            PaymentOutcome outcome = ResourcePaymentQuery.classify(state, catalog, player, card, additionalWorkers);
            if (outcome == PaymentOutcome.ILLEGAL) {
                return new PaymentResult.Failed(new Rejection.IllegalResourcePayment(card, RuleId.RES_BG_050));
            }
            payments.put(card, new CardPayment(additionalWorkers, toLegalOutcome(outcome)));
            totalWorkers += additionalWorkers;
            switch (ResourcePaymentQuery.typeOf(catalog, card).orElseThrow()) {
                case MINERAL -> mineralsPaid += additionalWorkers;
                case GAS -> gasPaid += additionalWorkers;
            }
        }
        Player p = state.players().get(player);
        if (totalWorkers > p.workerPool().available()) {
            return new PaymentResult.Failed(new Rejection.InsufficientWorkers(RuleId.RES_BG_020));
        }
        if (mineralsPaid != cost.mineral() || gasPaid != cost.gas()) {
            return new PaymentResult.Failed(new Rejection.IncorrectResourcePayment(cost, RuleId.RES_BG_020));
        }
        return new PaymentResult.Ok(payments);
    }

    private static LegalPaymentOutcome toLegalOutcome(PaymentOutcome outcome) {
        return switch (outcome) {
            case NORMAL -> LegalPaymentOutcome.NORMAL;
            case SINGLE_FORCE_MINE -> LegalPaymentOutcome.SINGLE_FORCE_MINE;
            case DOUBLE_FORCE_MINE_FULL_DEPLETE -> LegalPaymentOutcome.DOUBLE_FORCE_MINE_FULL_DEPLETE;
            case ILLEGAL -> throw new IllegalStateException("ILLEGAL must be filtered out before this call");
        };
    }

    /** The next unused per-type index for a newly built unit (docs/architecture.md §4 principle 2). */
    private static int nextUnitIndex(GameState state, UnitDefId type) {
        return (int) state.units().keySet().stream().filter(id -> id.type().equals(type)).count();
    }

    /** The next unused per-owner index for a newly built base. */
    private static int nextBaseIndex(GameState state, PlayerId owner) {
        return (int) state.bases().keySet().stream().filter(id -> id.owner().equals(owner)).count();
    }

    /** The next unused per-owner index for a newly built transport. */
    private static int nextTransportIndex(GameState state, PlayerId owner) {
        return (int) state.transports().keySet().stream().filter(id -> id.owner().equals(owner)).count();
    }

    /**
     * Same {@code RuleId.EXEC_BG_010} phase/turn guard and {@code Rejection.OrderNotRevealed}
     * gate as {@code decideExecuteOrder}: {@code take.order()} must be exactly the order already
     * revealed for {@code take.player()} ({@code EXEC-BG-050}, the voluntary form — obstruction,
     * {@code EXEC-BG-070}, is deferred, see {@code docs/plans/m4-build-order-plan.md}'s M4.7). Drawing itself
     * is always legal once that check passes: the deck running out (Galactic Conquest's
     * {@code VAR-BG-030} reshuffle) is variant/M12 scope, out of reach within M4. Computes the
     * round's next actor the same way {@code decideExecuteOrder} does and stamps it on
     * {@code Event.ExecutionTurnAdvanced}. The order was already revealed by a prior
     * {@code Command.RevealOrder}, so this command only emits the draw, the return, and the
     * advance — {@code EXEC-BG-050}'s "instead of executing a <em>revealed</em> order's ability"
     * is exactly this: the type is already public, the ability is simply never used.
     */
    private static DecideOutcome decideTakeEventCardOption(GameState state, Command.TakeEventCardOption take) {
        TurnCheck check = currentPlayerExecutionFrame(state, take.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        OrderId id = take.order();
        if (!executionFrame.revealed().equals(Optional.of(id))) {
            return new DecideOutcome.Refused(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030));
        }
        PlanetId planet = state.orders().get(id).planet();
        EventCardId card = state.eventDeck().get(0);
        return new DecideOutcome.Decided(returnOrderAndAdvance(
                state, executionFrame.current(), id, planet, List.of(new Event.EventCardDrawn(take.player(), card))));
    }

    /**
     * Whoever the flow stack is currently awaiting a placement from: the head of the current
     * {@code PlanningFrame}'s {@code pending} schedule, or — if no frame is on the stack yet —
     * {@code Flow.firstPlayer}, whose placement pushes the frame ({@link Applier}).
     */
    private static PlayerId expectedPlacer(GameState state) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty()) {
            return state.flow().firstPlayer();
        }
        Frame.PlanningFrame frame = (Frame.PlanningFrame) stack.get(0);
        return frame.pending().get(0);
    }

    /**
     * How many of {@code player}'s tokens of {@code (type, special)} are currently placed (and
     * thus both the next {@code OrderId}'s index and, against {@code Catalog}'s per-pool token
     * counts, whether any are left to place — {@code RuleId.PLAN_BG_015}) — a pure count over
     * {@code state.orders()}, not a minted counter: order tokens return to a player's unused pile
     * once executed (leaving the map), so a freed index/slot is naturally reused by whichever
     * token is placed next. The normal and special pools of the same {@code type} are tracked
     * independently, since they're physically distinct tokens ({@link OrderId#special}).
     */
    private static int placedCount(GameState state, PlayerId player, OrderType type, boolean special) {
        return (int) state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player) && id.type() == type && id.special() == special)
                .count();
    }
}
