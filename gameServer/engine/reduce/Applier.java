package engine.reduce;

import engine.event.Event;
import engine.event.Event.OrderPlaced;
import engine.event.Event.PhaseAdvanced;
import engine.rules.RoundStructure;
import engine.state.Entities;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.Frame.PhaseFrame;
import engine.state.Frame.TurnFrame;
import engine.state.GameState;
import engine.state.InputRequest;
import engine.state.InputRequest.AwaitOrderPlacement;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderStack;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.List;
import org.pcollections.PMap;
import org.pcollections.PStack;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * The deterministic fold (architecture.md §3.1): given a state and one {@link Event}, produces
 * the next {@link GameState}. No rule evaluation, no I/O, and no randomness of its own — the only
 * thing it ever does with the seeded {@code Rng} is install the snapshot an event already carries
 * via {@link Event#rngAfter()}; it never calls {@code Prng} itself. {@code apply} owns every
 * push/pop/rewrite of the {@link Flow}'s {@link Frame} stack, keyed purely on the event type and
 * the prior {@code Flow}; {@link Decider} only ever reads that stack. At M3 it also owns the
 * {@code Entities.orders}/{@code orderStacks} updates and the {@code nextOrderSeq} counter bump
 * that a placement causes.
 */
public final class Applier {

    private Applier() {
    }

    /** Folds a whole event list (the result of one {@code decide} call) into the next state. */
    public static GameState applyAll(GameState state, List<Event> events) {
        GameState result = state;
        for (Event event : events) {
            result = apply(result, event);
        }
        return result;
    }

    /** Folds one event into the next state. */
    public static GameState apply(GameState state, Event event) {
        GameState next = switch (event) {
            case OrderPlaced orderPlaced -> applyOrderPlaced(state, orderPlaced);
            case PhaseAdvanced phaseAdvanced -> applyPhaseAdvanced(state, phaseAdvanced);
        };
        return event.rngAfter()
                .map(rng -> new GameState(next.entities(), next.flow(), rng, next.ruleset(), next.visibility(),
                        next.nextOrderSeq()))
                .orElse(next);
    }

    /**
     * Records the new {@link Order} and appends it to its planet's {@link OrderStack} (top of
     * stack — PLAN-BG-050, PLAN-BG-080 bottom-first), bumps {@code nextOrderSeq} (PLAN-BG-010's
     * deterministic id counter), then pops the {@link TurnFrame}: hands the turn to the next
     * pending player (PLAN-BG-020's clockwise cycle), or — when that empties the phase's pending
     * list — leaves the stack for the paired {@link PhaseAdvanced} event (always decided alongside
     * {@code OrderPlaced} in that case) to rebuild.
     */
    private static GameState applyOrderPlaced(GameState state, OrderPlaced event) {
        Entities ents = state.entities();

        Order order = new Order(event.id(), event.owner(), event.type());
        PMap<OrderId, Order> orders = ents.orders().plus(event.id(), order);

        OrderStack existing = ents.orderStacks().get(event.planet());
        // PLAN-BG-050 (RuleId.PLAN_BG_050): a newly placed order stacks on top of any already
        // present on this planet. PLAN-BG-080 (RuleId.PLAN_BG_080): index 0 is the bottom (first
        // placed); the new order appends at the top.
        PVector<OrderId> newList =
                (existing == null ? TreePVector.<OrderId>empty() : existing.orders()).plus(event.id());
        PMap<PlanetId, OrderStack> orderStacks =
                ents.orderStacks().plus(event.planet(), new OrderStack(event.planet(), newList));

        Entities newEnts = new Entities(
                ents.players(),
                ents.planets(),
                ents.areas(),
                ents.routes(),
                ents.units(),
                ents.bases(),
                ents.transports(),
                orders,
                orderStacks,
                ents.resourceCards(),
                ents.workerPools(),
                ents.combatDecks(),
                ents.eventDeck(),
                ents.drawnEventCards(),
                ents.conquest());
        long newSeq = state.nextOrderSeq() + 1;

        Flow flow = state.flow();
        PStack<Frame> afterTurn = flow.stack().minus(0);
        if (afterTurn.isEmpty() || !(afterTurn.get(0) instanceof PhaseFrame phase)) {
            throw new IllegalStateException(
                    "malformed flow: a TurnFrame must sit atop a PhaseFrame, found " + afterTurn);
        }
        PStack<Frame> below = afterTurn.minus(0);

        PVector<PlayerId> remaining = phase.pending().minus(event.owner());
        Flow nextFlow;
        if (remaining.isEmpty()) {
            nextFlow = new Flow(flow.phase(), flow.round(), flow.firstPlayer(), flow.turnOrder(),
                    flow.activePlayer(), below, TreePVector.empty());
        } else {
            PlayerId next = remaining.get(0);
            PStack<Frame> nextStack = below
                    .plus(new PhaseFrame(phase.phase(), remaining))
                    .plus(new TurnFrame(next));
            nextFlow = new Flow(flow.phase(), flow.round(), flow.firstPlayer(), flow.turnOrder(),
                    next, nextStack, TreePVector.<InputRequest>singleton(new AwaitOrderPlacement(next)));
        }
        return new GameState(newEnts, nextFlow, state.rng(), state.ruleset(), state.visibility(), newSeq);
    }

    /**
     * Parks the flow machine at the new phase boundary: pushes a fresh {@link PhaseFrame} seeded
     * with the full turn order, but — unlike a later milestone's phase entry — does not push a
     * {@link TurnFrame} or raise an {@link InputRequest}. M3's only transition is Planning →
     * Execution, and seeding Execution's per-turn frames is M4's job (Regrouping's is M5's, as is
     * re-entering Planning for the next round). The round counter still advances when leaving
     * Regrouping (RND-BG-020).
     */
    private static GameState applyPhaseAdvanced(GameState state, PhaseAdvanced event) {
        Flow flow = state.flow();
        int nextRound = RoundStructure.beginsNewRound(event.from()) ? flow.round() + 1 : flow.round();
        PStack<Frame> nextStack = flow.stack().plus(new PhaseFrame(event.to(), flow.turnOrder()));
        PlayerId first = flow.turnOrder().get(0);
        Flow nextFlow = new Flow(event.to(), nextRound, flow.firstPlayer(), flow.turnOrder(),
                first, nextStack, TreePVector.empty());
        return new GameState(state.entities(), nextFlow, state.rng(), state.ruleset(), state.visibility(),
                state.nextOrderSeq());
    }
}
