package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.EventCardEffect;
import engine.catalog.FactionSheetDef;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.query.EventCardTurnQuery;
import engine.query.ExecutionTurnQuery;
import engine.query.FactionSheetQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.ModuleQuery;
import engine.query.OrderPlacementQuery;
import engine.query.ScenarioQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;

/**
 * Planning Phase rule evaluation ({@code PLAN-BG-*}): the only source of {@code
 * Command.PlaceOrder} decisions. See {@link Decider} for the shared dispatch/cascade seam these
 * decisions are wrapped by.
 */
final class PlanningDecider {

    private PlanningDecider() {
    }

    /**
     * {@code PLAN-BG-020} turn order, then {@code PLAN-BG-040} placement legality, then {@code
     * PLAN-BG-015}'s fixed per-type token supply — placement legality never depends on order
     * type ({@code RCH-BG-010}'s own friendly-base requirement is a Research order's *execution*
     * precondition, checked by {@code ExecutionDecider.decideExecuteOrder} instead, not a
     * placement one). Refused outright, before any of that, if a {@code Frame.PlanningFrame} isn't
     * the flow stack's root frame ({@code RuleId.RND_BG_030}) — either the Execution Phase has
     * already started, or no round has been opened at all; either way there's no {@code pending}
     * schedule to place against. A {@code Frame.PlanningFrame} is never inferred from an empty
     * stack ({@code Event.PlanningPhaseBegan}/{@code engine.state.GameStateBuilder} always push a
     * real one first), so this treats an empty stack exactly like any other wrong frame shape. If
     * this placement is the round's last (the current {@code PlanningFrame}'s {@code pending}
     * schedule has exactly one slot left), also emits {@code Event.ExecutionPhaseBegan} alongside
     * {@code Event.OrderPlaced} — {@code decide}, not {@code Applier}, is the one that reads state
     * to make the "Execution begins" judgment call.
     *
     * <p>{@code place.special()}: a special (gold) order additionally needs {@code
     * RuleId.SPO_BG_020}'s own gate ({@code RuleId.SPO_BG_010}'s own topic sentence — "building R&D
     * modules allows special orders" — and {@code RuleId.MOD_BG_030}, the module's own printed
     * text naming this exact formula, both cited here alongside it, having no independent
     * behavior of their own beyond this check), checked ahead of the ordinary per-type token
     * supply below — under the base game ({@code !state.ruleset().broodWar()}), the number of
     * special orders {@code place.player()} already has placed this round (any type, {@code
     * totalSpecialPlacedCount}) must be strictly less than his built R&D module count ({@code
     * RuleId.SPO_BG_030}'s "none placeable round 1" falls out of this for free: zero R&D modules ⇒
     * zero placeable). No Brood War branch is written yet ({@code SPO-BW-025}/{@code 035}'s own
     * Special Order Pool design) — the standing {@code Ruleset} gate.
     */
    static Decider.DecideOutcome decidePlaceOrder(GameState state, Catalog catalog, Command.PlaceOrder place) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame planningFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_030));
        }
        if (!planningFrame.pendingPreemptiveActionChoices().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.PreemptiveActionChoicePending(RuleId.PLAN_BG_010));
        }
        // [sc-boardgame/ui-browser#27] An open PlanningFrame with an EMPTY `pending` is a real,
        // reachable state — the phase-close window `Event.PlanningPhaseCloseChoicesOpened` opens
        // while an Unexpected Action holder still owes a choice. Reading `get(0)` unguarded threw
        // IndexOutOfBoundsException there, and since `LegalCommandGenerator` runs every
        // `PlaceOrder` candidate through here on every seat's view refresh, that throw escaped
        // `Engine.legalCommands` and became an HTTP 500 for EVERY player.
        if (planningFrame.pending().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.PlanningScheduleExhausted(RuleId.PLAN_BG_020));
        }
        PlayerId expected = planningFrame.pending().get(0);
        if (!expected.equals(place.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, place.player(), RuleId.PLAN_BG_020));
        }
        Optional<Rejection> legality =
                placementLegality(state, catalog, place.player(), place.type(), place.special(), place.planet());
        if (legality.isPresent()) {
            return new Decider.DecideOutcome.Refused(legality.get());
        }
        OrderId id = nextOrderId(state, place.player(), place.type(), place.special());
        Event.OrderPlaced orderPlaced = new Event.OrderPlaced(id, place.planet());
        List<Event> events = new ArrayList<>();
        events.add(orderPlaced);
        events.addAll(planningTurnTail(state, catalog, planningFrame));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code PLAN-BG-020}'s own "was this the round's last placement" tail, shared by {@link
     * #decidePlaceOrder} and {@code DefendDecider.decidePassDefendMoveUnits} (BW6): once {@code
     * planningFrame.pending()} — read <em>before</em> the placement/Defend-close event that's about
     * to drain it — has exactly one slot left, either opens the Unexpected Action window ({@code
     * Event.PlanningPhaseCloseChoicesOpened}) or, if nobody holds one, begins the Execution Phase
     * directly ({@code Event.ExecutionPhaseBegan}). Empty otherwise (this placement isn't the
     * round's last).
     */
    static List<Event> planningTurnTail(GameState state, Catalog catalog, Frame.PlanningFrame planningFrame) {
        return planningFrame.pending().size() == 1 ? lastOrderPlaced(state, catalog) : List.of();
    }

    private static List<Event> lastOrderPlaced(GameState state, Catalog catalog) {
        List<PlayerId> unexpectedActionRoster = EventCardDecider.unexpectedActionRoster(state, catalog);
        if (unexpectedActionRoster.isEmpty()) {
            return orderStackRotationOrExecution(state, catalog);
        }
        return List.of(new Event.PlanningPhaseCloseChoicesOpened(HashTreePSet.from(unexpectedActionRoster)));
    }

    /**
     * {@code RuleId.WIN_BG_100}: takes {@code player}, who is out of the game, off everything the open
     * Planning Phase still waits for, and goes on with the phase if it waited for him alone.
     */
    static List<Event> dropTurns(GameState state, Catalog catalog, PlayerId player) {
        Event dropped = new Event.PlanningTurnsDropped(player);
        Frame.PlanningFrame before = (Frame.PlanningFrame) state.flow().stack().get(0);
        GameState after = Applier.apply(state, dropped);
        Frame.PlanningFrame left = (Frame.PlanningFrame) after.flow().stack().get(0);
        List<Event> events = new ArrayList<>();
        events.add(dropped);
        if (!left.pending().isEmpty()) {
            return events;
        }
        if (!before.pending().isEmpty()) {
            events.addAll(lastOrderPlaced(after, catalog));
        } else if (!before.pendingUnexpectedActionChoices().isEmpty()) {
            if (left.pendingUnexpectedActionChoices().isEmpty()) {
                events.addAll(orderStackRotationOrExecution(after, catalog));
            }
        } else if (left.pendingOrderStackRotationChoices().isEmpty()) {
            events.add(new Event.ExecutionPhaseBegan(ExecutionTurnQuery.firstTurn(after)));
        }
        return events;
    }

    /**
     * {@code RuleId.RND_BG_020}: the Planning Phase's last end-of-phase step, reached once every
     * ordinary placement and every Unexpected Action choice is done — opens Khala Devotee's
     * rotation roster ({@code Event.OrderStackRotationChoicesOpened}, BW10.13) if anyone keeps the
     * card in his play area, else begins the Execution Phase directly. Sequenced after Unexpected
     * Action so the rotation sees the round's final stacks.
     */
    static List<Event> orderStackRotationOrExecution(GameState state, Catalog catalog) {
        List<PlayerId> rotationRoster = LeadershipChoiceQuery.orderStackRotationRoster(state, catalog);
        if (rotationRoster.isEmpty()) {
            return List.of(new Event.ExecutionPhaseBegan(ExecutionTurnQuery.firstTurn(state)));
        }
        return List.of(new Event.OrderStackRotationChoicesOpened(HashTreePSet.from(rotationRoster)));
    }

    /**
     * (Khala Devotee, BW10.13, Decision D10) {@code rotate.player()} — still on the open {@code
     * Frame.PlanningFrame.pendingOrderStackRotationChoices} roster ({@code RuleId.LEAD_BW_050}: the
     * card stays in his play area and keeps granting this every round) — moves {@code
     * rotate.planet()}'s bottom order token to its top ({@code RuleId.PLAN_BG_080}'s own
     * bottom/top ordering). Any stack qualifies; a one-token stack is a legal no-op. Refused if
     * {@code rotate.planet()} has no order stack at all ({@code RuleId.PLAN_BG_050}). Begins the
     * Execution Phase in the same command when this empties the roster.
     */
    static Decider.DecideOutcome decideRotateOrderStack(GameState state, Command.RotateOrderStack rotate) {
        Optional<Rejection> precondition = orderStackRotationPrecondition(state, rotate.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        PVector<OrderId> orderStack = state.orderStacks().get(rotate.planet());
        if (orderStack == null || orderStack.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoOrderStackOnPlanet(rotate.planet(), RuleId.PLAN_BG_050));
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.OrderStackRotated(rotate.player(), rotate.planet()));
        events.addAll(executionIfRotationRosterDrains(state, rotate.player()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /** (Khala Devotee, BW10.13) Mirrors {@link #decideRotateOrderStack} for declining the optional rotation. */
    static Decider.DecideOutcome decideDeclineOrderStackRotation(
            GameState state, Command.DeclineOrderStackRotation decline) {
        Optional<Rejection> precondition = orderStackRotationPrecondition(state, decline.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.OrderStackRotationDeclined(decline.player()));
        events.addAll(executionIfRotationRosterDrains(state, decline.player()));
        return new Decider.DecideOutcome.Decided(events);
    }

    private static Optional<Rejection> orderStackRotationPrecondition(GameState state, PlayerId player) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame planningFrame)) {
            return Optional.of(new Rejection.WrongPhase(RuleId.RND_BG_030));
        }
        if (!planningFrame.pendingOrderStackRotationChoices().contains(player)) {
            return Optional.of(new Rejection.NoPlanningPhaseChoiceOwed(RuleId.LEAD_BW_050));
        }
        return Optional.empty();
    }

    /** {@code RuleId.RND_BG_020}: Execution begins once removing {@code player} empties the rotation roster. */
    private static List<Event> executionIfRotationRosterDrains(GameState state, PlayerId player) {
        Frame.PlanningFrame frame = (Frame.PlanningFrame) state.flow().stack().get(0);
        if (frame.pendingOrderStackRotationChoices().minus(player).isEmpty()) {
            return List.of(new Event.ExecutionPhaseBegan(ExecutionTurnQuery.firstTurn(state)));
        }
        return List.of();
    }

    /**
     * {@code DEF-BW-010}…{@code 040} (BW6, Decision D7): {@code use.player()} — whose turn it
     * currently is in {@code planningFrame.pending()}'s own cycle, exactly as {@link
     * #decidePlaceOrder} checks — resolves his Defend order by choosing {@code use.areaIndex()} of
     * {@code use.planet()}, which must already be a genuinely friendly area ({@code
     * ConstructionQuery.isFriendlyArea}). Refused if {@code use.player()}'s own {@code
     * FactionSheetDef.defendOrderTokenCount} is zero ({@code Rejection.NoDefendOrderTokenAvailable}
     * — always {@code 0} on a base-game sheet, where the Defend order doesn't exist at all, and
     * {@code 1} on every Brood War sheet regardless of faction, so this one printed-data read is
     * both the ruleset gate and the physical-component gate at once, the same role {@code
     * FactionSheetDef.normalOrderTokenCounts.get(OrderType.STAR)} already plays for the Star order),
     * if {@code use.player()} already used his one Defend order this Planning Phase ({@code
     * DEF-BW-050}), or if the shared 12-token guard supply is already exhausted ({@code
     * DEF-BW-040}, checked here rather than at the token's actual placement so a doomed Defend
     * order never wastes any Move Units commands). Unlike {@link #decidePlaceOrder}, does not touch
     * {@code planningFrame.pending()} at all — {@code PLAN-BW-055}'s own adopted interpretation
     * keeps {@code use.player()} at the head of the placement cycle for the whole Defend sequence.
     */
    static Decider.DecideOutcome decideUseDefendOrder(GameState state, Catalog catalog, Command.UseDefendOrder use) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame planningFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_030));
        }
        if (!planningFrame.pendingPreemptiveActionChoices().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.PreemptiveActionChoicePending(RuleId.PLAN_BG_010));
        }
        if (planningFrame.pending().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.PlanningScheduleExhausted(RuleId.PLAN_BG_020));
        }
        PlayerId expected = planningFrame.pending().get(0);
        if (!expected.equals(use.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, use.player(), RuleId.PLAN_BG_020));
        }
        if (planningFrame.usedDefendOrderThisPhase().contains(use.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.DefendOrderAlreadyUsedThisPhase(RuleId.DEF_BW_050));
        }
        Optional<Rejection> placement =
                DefendDecider.placementLegality(state, catalog, use.player(), use.planet(), use.areaIndex());
        if (placement.isPresent()) {
            return new Decider.DecideOutcome.Refused(placement.get());
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.DefendOrderBegan(use.player(), use.planet(), use.areaIndex())));
    }

    /**
     * {@code RuleId.PLAN_BG_040}/{@code PLAN_BG_015}/{@code SPO_BG_020}: every legality check an
     * order placement needs regardless of *how* the player came to be placing it — {@code
     * decidePlaceOrder}'s own scheduled-turn path, and {@code
     * EventCardDecider.decideUsePreemptiveAction}/{@code decideUseUnexpectedAction}'s bonus-order
     * grants, which are exempt only from {@code PLAN-BG-020}'s turn-order check and {@code
     * Frame.PlanningFrame#pending}'s own schedule bookkeeping, never from these. Deliberately does
     * not check order type at all: {@code RCH-BG-010}'s friendly-base requirement gates a Research
     * order's execution, not its placement — a Research order places under the same
     * presence-or-adjacency rule as every other type.
     */
    static Optional<Rejection> placementLegality(
            GameState state, Catalog catalog, PlayerId player, OrderType type, boolean special, PlanetId planet) {
        // Finding G1 (docs/brood-war-plan.md §3 Decision D13, BW5.3): OrderType.STAR's own
        // physical-component count (FactionSheetDef.specialOrderTokenCounts) is always 1 for every
        // Mengsk player, regardless of which Stage I card he actually chose — a printed-count fact,
        // not "this player currently has access to it." Only a player whose own kept-in-play-area
        // Leadership cards grant it (The Sons Of Korhal) may place one at all.
        if (type == OrderType.STAR && !LeadershipChoiceQuery.hasStarOrderTokenGranted(state, catalog, player)) {
            return Optional.of(new Rejection.NoStarOrderTokenGranted(RuleId.SPO_BW_035));
        }
        if (ScenarioQuery.isOrderForbidden(state, player, planet)) {
            return Optional.of(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_530));
        }
        if (!OrderPlacementQuery.mayPlaceOrder(state, player, planet)) {
            return Optional.of(new Rejection.NoFriendlyPresence(planet, RuleId.PLAN_BG_040));
        }
        // BW11 (Subtle Influence, LEAD-BW-050): an opponent's card armed for this Planning Phase
        // caps how many order tokens this player may place on its chosen planet — every token
        // counts, whichever placement path (scheduled turn, Preemptive/Unexpected Action) put it there.
        Optional<Integer> cap = LeadershipChoiceQuery.opponentOrderCap(state, catalog, player, planet);
        if (cap.isPresent() && LeadershipChoiceQuery.ordersOnPlanet(state, player, planet) >= cap.get()) {
            return Optional.of(new Rejection.OpponentOrderCapReached(planet, cap.get(), RuleId.LEAD_BW_050));
        }
        // RuleId.SPO_BW_025 (supersedes SPO-BG-020/SPO-BG-030/PLAN-BG-070): under Brood War, any
        // number of gold order tokens may be placed regardless of R&D module count — the branch
        // below is a base-game-only gate by construction (its own broodWar() guard), so a Brood
        // War player skips straight to the pooled per-type supply check that follows instead.
        // RuleId.PLAN_BG_070's struck-through text is this exact same restriction, restated;
        // this branch is its only implementation, alongside RuleId.SPO_BG_020's own gate below.
        if (special && !state.ruleset().broodWar() && !hasUnconventionalStrategy(state, catalog, player)) {
            int rdModules = ModuleQuery.effectiveModuleCount(
                    state, catalog, player, ModuleType.RESEARCH_AND_DEVELOPMENT);
            if (totalSpecialPlacedCount(state, player) >= rdModules) {
                return Optional.of(new Rejection.InsufficientResearchModules(rdModules, RuleId.SPO_BG_020));
            }
        }
        int placed = placedCount(state, player, type, special);
        int pooled = special && state.ruleset().broodWar() ? pooledCount(state, player, type) : 0;
        // RuleId.VAR_BW_170: a token given up to execute it is gone for the rest of the game.
        int lost = special ? state.players().get(player).lostComponents().specialOrders().getOrDefault(type, 0) : 0;
        FactionSheetDef sheet = FactionSheetQuery.forPlayer(state, catalog, player);
        int max = special ? sheet.specialOrderTokenCounts().get(type) : sheet.normalOrderTokenCounts().get(type);
        if (placed + pooled + lost >= max * ScenarioQuery.pieceSets(state, player)) {
            return Optional.of(new Rejection.OrderTypeExhausted(type, RuleId.PLAN_BG_015));
        }
        return Optional.empty();
    }

    /**
     * {@code RuleId.SPO_BW_035}: how many of {@code player}'s {@code type} gold tokens currently
     * sit in his Special Order Pool — physically unavailable for re-placement exactly like one
     * still on the stack ({@link #placedCount}), so {@link #placementLegality}'s own per-type
     * supply check adds this in under Brood War. Always {@code 0} for a base-game player, whose
     * {@code Player.specialOrderPool} is always empty.
     */
    private static int pooledCount(GameState state, PlayerId player, OrderType type) {
        Integer count = state.players().get(player).specialOrderPool().get(type);
        return count == null ? 0 : count;
    }

    /** The {@code OrderId} {@link #placementLegality} just cleared for placement — the next unused index of {@code (type, special)}. */
    static OrderId nextOrderId(GameState state, PlayerId player, OrderType type, boolean special) {
        return new OrderId(player, type, special, placedCount(state, player, type, special));
    }

    /**
     * How many special-order tokens (any {@code OrderType}) {@code player} currently has placed
     * this round — {@code RuleId.SPO_BG_020}'s own gate counts across every type together, unlike
     * {@link #placedCount}'s per-{@code (type, special)} pool count.
     */
    private static int totalSpecialPlacedCount(GameState state, PlayerId player) {
        return (int) state.orders().keySet().stream()
                .filter(id -> id.owner().equals(player) && id.special())
                .count();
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

    /**
     * Whether {@code player} currently holds an active Unconventional Strategy card — {@code
     * EventCardEffect.IgnoresResearchModuleCapForSpecialOrders}'s own printed "no matter how many
     * R&D modules you have," overriding {@code RuleId.SPO_BG_020}'s gate above entirely for as long
     * as the card sits in his play area.
     */
    private static boolean hasUnconventionalStrategy(GameState state, Catalog catalog, PlayerId player) {
        return EventCardTurnQuery.activeStrategyEffects(state, catalog, player).stream()
                .anyMatch(effect -> effect instanceof EventCardEffect.IgnoresResearchModuleCapForSpecialOrders);
    }
}
