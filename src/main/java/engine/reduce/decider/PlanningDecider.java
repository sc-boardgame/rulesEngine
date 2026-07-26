package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.EventCardEffect;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.EventCardTurnQuery;
import engine.query.OrderPlacementQuery;
import engine.rules.RuleId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.List;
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
     * {@code PLAN-BG-020} turn order, then {@code PLAN-BG-040} placement legality, then (M10.2,
     * for a Research order only) {@code RCH-BG-010}'s own stricter placement precondition — a
     * friendly base, not just presence, on the target planet itself ({@code
     * OrderPlacementQuery.hasFriendlyBase}, {@code Rejection.NoFriendlyBase}) — then {@code
     * PLAN-BG-015}'s fixed per-type token supply. Refused outright, before any of that, if
     * a {@code Frame.PlanningFrame} isn't the flow stack's root frame ({@code RuleId.RND_BG_030}) —
     * either the Execution Phase has already started, or (until M6's real Setup lands) no round has
     * been opened at all; either way there's no {@code pending} schedule to place against. A
     * {@code Frame.PlanningFrame} is never inferred from an empty stack ({@code
     * Event.PlanningPhaseBegan}/{@code engine.state.GameStateBuilder} always push a real one first,
     * per M5.6's fix), so this treats an empty stack exactly like any other wrong frame shape. If
     * this placement is the round's last (the current {@code PlanningFrame}'s {@code pending}
     * schedule has exactly one slot left), also emits {@code Event.ExecutionPhaseBegan} alongside
     * {@code Event.OrderPlaced} — {@code decide}, not {@code Applier}, is the one that reads state
     * to make the "Execution begins" judgment call (docs/architecture.md §3.1).
     *
     * <p>{@code place.special()} (M10.4): a special (gold) order additionally needs {@code
     * RuleId.SPO_BG_020}'s own gate ({@code RuleId.SPO_BG_010}'s own topic sentence — "building R&D
     * modules allows special orders" — and {@code RuleId.MOD_BG_030}, the module's own printed
     * text naming this exact formula, both cited here alongside it, having no independent
     * behavior of their own beyond this check), checked ahead of the ordinary per-type token
     * supply below — under the base game ({@code !state.ruleset().broodWar()}), the number of
     * special orders {@code place.player()} already has placed this round (any type, {@code
     * totalSpecialPlacedCount}) must be strictly less than his built R&D module count ({@code
     * RuleId.SPO_BG_030}'s "none placeable round 1" falls out of this for free: zero R&D modules ⇒
     * zero placeable). No Brood War branch is written yet ({@code SPO-BW-025}/{@code 035}'s own
     * Special Order Pool design, out of scope until M12) — {@code docs/architecture.md §8}'s
     * standing {@code Ruleset} gate.
     */
    static Decider.DecideOutcome decidePlaceOrder(GameState state, Catalog catalog, Command.PlaceOrder place) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame planningFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_030));
        }
        PlayerId expected = planningFrame.pending().get(0);
        if (!expected.equals(place.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(expected, place.player(), RuleId.PLAN_BG_020));
        }
        if (!OrderPlacementQuery.mayPlaceOrder(state, place.player(), place.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyPresence(place.planet(), RuleId.PLAN_BG_040));
        }
        if (place.type() == OrderType.RESEARCH
                && !OrderPlacementQuery.hasFriendlyBase(state, place.player(), place.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoFriendlyBase(place.planet(), RuleId.RCH_BG_010));
        }
        boolean special = place.special();
        if (special && !state.ruleset().broodWar()
                && !hasUnconventionalStrategy(state, catalog, place.player())) {
            Player player = state.players().get(place.player());
            Integer builtModules = player.moduleCounts().get(ModuleType.RESEARCH_AND_DEVELOPMENT);
            int rdModules = builtModules == null ? 0 : builtModules;
            if (totalSpecialPlacedCount(state, place.player()) >= rdModules) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.InsufficientResearchModules(rdModules, RuleId.SPO_BG_020));
            }
        }
        int placed = placedCount(state, place.player(), place.type(), special);
        int max = special ? catalog.specialOrderTokenCounts().get(place.type())
                : catalog.normalOrderTokenCounts().get(place.type());
        if (placed >= max) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.OrderTypeExhausted(place.type(), RuleId.PLAN_BG_015));
        }
        OrderId id = new OrderId(place.player(), place.type(), special, placed);
        Event.OrderPlaced orderPlaced = new Event.OrderPlaced(id, place.planet());
        if (planningFrame.pending().size() == 1) {
            return new Decider.DecideOutcome.Decided(
                    List.of(orderPlaced, new Event.ExecutionPhaseBegan(state.flow().firstPlayer())));
        }
        return new Decider.DecideOutcome.Decided(List.of(orderPlaced));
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
     * (M11.2, Unconventional Strategy) Whether {@code player} currently holds an active
     * Unconventional Strategy card — {@code EventCardEffect.IgnoresResearchModuleCapForSpecialOrders}'s
     * own printed "no matter how many R&D modules you have," overriding {@code RuleId.SPO_BG_020}'s
     * gate above entirely for as long as the card sits in his play area.
     */
    private static boolean hasUnconventionalStrategy(GameState state, Catalog catalog, PlayerId player) {
        return EventCardTurnQuery.activeStrategyEffects(state, catalog, player).stream()
                .anyMatch(effect -> effect instanceof EventCardEffect.IgnoresResearchModuleCapForSpecialOrders);
    }
}
