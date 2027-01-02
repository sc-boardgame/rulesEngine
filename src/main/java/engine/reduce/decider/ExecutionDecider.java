package engine.reduce.decider;

import engine.catalog.Ability;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.EventCardEffect;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.TechnologyOutcome;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.BattleQuery;
import engine.query.BuildOrderQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.OrderPlacementQuery;
import engine.query.RoundQuery;
import engine.query.ScenarioQuery;
import engine.query.SpecialOrderQuery;
import engine.query.VariantQuery;
import engine.rules.RuleId;
import engine.state.BuildStep;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.Order;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;

/**
 * The Execution-Phase order-resolution cycle ({@code EXEC-BG-*}): reveal, execute (or defer to
 * the Event-card option). Closing an order out — {@code Event.OrderReturned} plus the
 * turn-advance-or-phase-end tail — is no longer computed here: every terminal leaf (this class,
 * {@link BuildDecider}, {@code MobilizeDecider}, {@code BattleDecider}) emits only a bare {@code
 * Event.OrderReturned} (plus any of its own leading events, e.g. {@code EventCardDrawn}) and
 * stops; {@code Decider.closeOrderTail} supplies the tail uniformly, via {@code
 * Decider.runAutoTransitions}' generalized cascade loop, once the order is genuinely gone from
 * {@code state.orders()}. See that method's own Javadoc for why this is safe.
 */
final class ExecutionDecider {

    private ExecutionDecider() {
    }

    /**
     * The shared precondition every Execution-Phase command needs when it requires the {@code
     * Frame.ExecutionFrame} to sit directly on top of the stack (unlike {@code
     * Decider.destroyPrecondition}, which deliberately scans past an open {@code
     * Frame.BuildFrame}): the phase must be underway at all ({@code RuleId.RND_BG_040}), and the
     * acting player must be {@code Frame.ExecutionFrame.current} ({@code RuleId.EXEC_BG_010}).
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
     * {@code RuleId.EXEC_BG_010} (must be the Execution Phase, and {@code reveal.player()}'s
     * turn), then {@code Rejection.OrderAlreadyRevealed} if a reveal is already pending for that
     * player, then {@code RuleId.EXEC_BG_020}: resolves {@code reveal.planet()}'s own top-of-stack
     * {@code OrderId} and refuses via {@code Rejection.OrderNotRevealable} unless that token
     * belongs to {@code reveal.player()} — the caller names only the planet, never an {@code
     * OrderId} directly, since which token is on top is an engine-assigned fact
     * ({@code Command.PlaceOrder}'s own Javadoc). Emits only {@code Event.OrderRevealed} — no
     * return, no turn advance; those are {@code decideExecuteOrder}/{@code
     * decideTakeEventCardOption}'s job once the player picks one of the two follow-ups.
     */
    static Decider.DecideOutcome decideRevealOrder(GameState state, Catalog catalog, Command.RevealOrder reveal) {
        TurnCheck check = currentPlayerExecutionFrame(state, reveal.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        if (executionFrame.revealed().isPresent()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.OrderAlreadyRevealed(executionFrame.revealed().get(), RuleId.EXEC_BG_030));
        }
        PVector<OrderId> stack = state.orderStacks().get(reveal.planet());
        if (stack == null || stack.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.OrderNotRevealable(reveal.planet(), RuleId.EXEC_BG_020));
        }
        OrderId id = stack.get(stack.size() - 1);
        if (!id.owner().equals(reveal.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.OrderNotRevealable(reveal.planet(), RuleId.EXEC_BG_020));
        }
        Order order = state.orders().get(id);
        List<Event> events = new ArrayList<>();
        events.add(new Event.OrderRevealed(id, order.planet()));
        List<PlayerId> reactors = orderRevealReactionRoster(state, catalog, id.owner(), id.type());
        if (!reactors.isEmpty()) {
            events.add(new Event.OrderRevealReactionsOpened(HashTreePSet.from(reactors)));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (docs/brood-war-plan.md §3 Decision D12) Every other player (seating order, never the
     * revealer himself) with a live reaction to this reveal, gated to {@code OrderType.MOBILIZE}
     * reveals only: Conclave Fleet's own "when any player's Mobilize order is revealed" grant
     * ({@code LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal}, read off
     * {@code Player.leadershipCardsInPlayArea}, BW3.6), or Protoss Maelstrom's own play-area
     * technology grant ({@code Ability.BlocksOpposingMobilizeIntoOwnUnitAreas}, read off {@code
     * BattleQuery.playAreaAbilitiesFor}, BW9.14).
     */
    private static List<PlayerId> orderRevealReactionRoster(
            GameState state, Catalog catalog, PlayerId revealer, OrderType type) {
        if (type != OrderType.MOBILIZE) {
            return List.of();
        }
        List<PlayerId> roster = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            if (playerId.equals(revealer)) {
                continue;
            }
            Player player = state.players().get(playerId);
            if (player == null || player.eliminated()) {
                continue;
            }
            boolean hasReaction = false;
            for (LeadershipCardId cardId : player.leadershipCardsInPlayArea()) {
                LeadershipCardDef def = catalog.leadershipCards().get(cardId);
                if (def != null && !def.effects().isEmpty()
                        && def.effects().get(0) instanceof LeadershipCardEffect.HoldsAnyBuiltUnitOffBoardMovableOnAnyMobilizeReveal) {
                    hasReaction = true;
                    break;
                }
            }
            if (!hasReaction) {
                for (Ability ability : BattleQuery.playAreaAbilitiesFor(state, catalog, playerId)) {
                    if (ability instanceof Ability.BlocksOpposingMobilizeIntoOwnUnitAreas) {
                        hasReaction = true;
                        break;
                    }
                }
            }
            if (hasReaction) {
                roster.add(playerId);
            }
        }
        return roster;
    }

    /**
     * (Decisions D8/D12, BW9.14 Maelstrom) {@code use.player()} — still on the open {@code
     * Frame.ExecutionFrame.pendingOrderRevealReactions} roster — uses his own live reaction:
     * {@code use.card()} must be one of his own owned {@code Player.playAreaTechnologies}
     * ({@code Rejection.PlayAreaTechnologyNotOwned} otherwise) whose own ability is {@code
     * Ability.BlocksOpposingMobilizeIntoOwnUnitAreas} ({@code Rejection.NotAMaelstromCard}
     * otherwise). Emits {@code Event.PlayAreaTechnologyReturnedToDeck} ({@code KEY-BG-120} — the
     * card's own printed cost) then {@code Event.MaelstromUsed}, whose own fold drains the roster
     * and records {@code use.player()} on {@code Frame.ExecutionFrame.maelstromBlockers} —
     * {@code MobilizeDecider} reads that set live at each destination check for the rest of the
     * revealed order's own Move Units step.
     */
    static Decider.DecideOutcome decideUseMaelstromReaction(
            GameState state, Catalog catalog, Command.UseMaelstromReaction use) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame frame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.EXEC_BG_030));
        }
        if (!frame.pendingOrderRevealReactions().contains(use.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoOrderRevealReactionPending(use.player(), RuleId.EXEC_BG_030));
        }
        Player player = state.players().get(use.player());
        if (!player.playAreaTechnologies().contains(use.card())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.PlayAreaTechnologyNotOwned(use.card(), RuleId.KEY_BG_120));
        }
        if (!(catalog.cards().get(use.card()) instanceof CardDef.TechnologyCard tech)
                || !(tech.outcome() instanceof TechnologyOutcome.PermanentPlayAreaEffect effect)
                || effect.abilities().stream().noneMatch(a -> a instanceof Ability.BlocksOpposingMobilizeIntoOwnUnitAreas)) {
            return new Decider.DecideOutcome.Refused(new Rejection.NotAMaelstromCard(use.card(), RuleId.KEY_BG_120));
        }
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.PlayAreaTechnologyReturnedToDeck(use.player(), use.card()),
                new Event.MaelstromUsed(use.player())));
    }

    /**
     * (Decision D12) {@code command.player()} — still on the open {@code
     * Frame.ExecutionFrame.pendingOrderRevealReactions} roster — declines his own live reaction;
     * state is otherwise unchanged beyond removing him from the roster.
     */
    static Decider.DecideOutcome decideDeclineOrderRevealReaction(
            GameState state, Command.DeclineOrderRevealReaction command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame frame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.EXEC_BG_030));
        }
        if (!frame.pendingOrderRevealReactions().contains(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoOrderRevealReactionPending(command.player(), RuleId.EXEC_BG_030));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.OrderRevealReactionDeclined(command.player())));
    }

    /**
     * {@code RuleId.EXEC_BG_010} phase/turn guard, then {@code Rejection.OrderNotRevealed} unless
     * {@code execute.order()} is exactly the order already revealed for {@code execute.player()}
     * ({@code RuleId.EXEC_BG_030}: an order must be revealed before it can be resolved). A Build
     * order ({@code RuleId.BLD_BG_020}) with at least one reachable sub-step instead commits to
     * building: emits only {@code Event.BuildingStarted}, leaving the order revealed and in
     * progress rather than returning it immediately. A Mobilize order ({@code RuleId.MOB_BG_010}/
     * {@code MOB_BG_020}) is the same shape but unconditional — Move Units is always reachable —
     * so it always commits, emitting only {@code Event.MobilizationStarted}. A
     * Research order ({@code RuleId.RCH_BG_010}/{@code RCH_BG_020}) requires a friendly base on
     * the order's own planet — unlike placement (gated only by {@code PLAN-BG-040}'s
     * presence-or-adjacency rule, which never depends on order type), execution genuinely needs
     * one: refused with {@code Rejection.NoFriendlyBase} if the base has since been lost (or never
     * existed — only a friendly unit sufficed at placement time), leaving {@code
     * Command.TakeEventCardOption} ({@code EXEC-BG-050}) as the only legal follow-up for that
     * revealed order. Otherwise it commits, emitting {@code Event.ResearchStarted} plus the
     * mandatory {@code RuleId.RCH_BG_030} Event-card draw together, reusing {@code
     * Event.EventCardDrawn} verbatim (the same context-free shape every other Event-card draw in
     * the engine already uses). Every other case — a Build order with neither a friendly base nor
     * unit at all ({@code RuleId.BLD_BG_070}) — can do nothing, so {@link #closeUnusedOrder} ends it;
     * {@code Decider.closeOrderTail} supplies the turn-advance-or-phase-end tail once this returns.
     *
     * <p>{@code RuleId.EXEC_BW_055} (Brood War): ahead of every type-specific branch above, a
     * genuinely gold order ({@code id.special()}) executed off a planet where {@code id.owner()}
     * doesn't control a strategic area ({@code SPO-BW-037}'s exemption) is refused with {@code
     * Rejection.SpecialOrderPoolExhausted} unless his Special Order Pool currently holds fewer
     * tokens than its capacity ({@code SpecialOrderQuery.poolSize}/{@code poolCapacity}) — his only
     * legal follow-up is then {@code Command.TakeEventCardOption}. A strategic-area-promoted
     * ordinary order never hits this gate at all (it isn't {@code id.special()}), matching
     * {@code SPO-BW-037}'s own "every order he executes there is treated as special" without ever
     * needing pool capacity to execute it. A Star order ({@code id.type() == OrderType.STAR}) never
     * hits this gate either — {@code id.special()} is always {@code false} for it, since no
     * physical gold Star token exists.
     *
     * <p>(docs/brood-war-plan.md §3 Decision D13, BW5.3) A Star order dispatches through the same
     * three branches above under its own execution-time {@code execute.starEffectiveType()} choice
     * rather than {@code id.type()} directly — refused via {@code
     * Rejection.StarOrderTypeChoiceRequired} if that choice is absent. When {@code
     * execute.starTreatAsSpecial()} is also set, a leading {@code Event.StarOrderTreatedAsSpecial}
     * is emitted first, folding onto the open {@code Frame.ExecutionFrame} so {@code
     * SpecialOrderQuery#executesAsSpecial}'s third disjunct sees it for the whole duration of this
     * execution, however deep a frame it ends up pushing (a Star-as-Mobilize order's own {@code
     * Frame.BattleFrame} included).
     */
    static Decider.DecideOutcome decideExecuteOrder(GameState state, Catalog catalog, Command.ExecuteOrder execute) {
        return decideExecuteOrder(state, catalog, execute, Optional.empty());
    }

    /**
     * (Desperate Measures, BW11) {@code use.order()} must be a gold token ({@code id.special()},
     * {@code Rejection.NotASpecialOrder} otherwise: the card names "a special order", and an
     * ordinary token never sees the pool anyway) and {@code use.card()} one of {@code
     * use.player()}'s own play-area cards carrying {@code EventCardEffect
     * .ExecutesRevealedSpecialOrderOutsidePool} ({@code Rejection.WrongEventCardEffectCommand}
     * otherwise). Then exactly {@code decideExecuteOrder}'s own checks and events follow, minus
     * {@code RuleId.SPO_BW_035}'s pool gate, behind a leading {@code Event.DesperateMeasuresUsed}
     * whose fold keeps the token out of the pool once the order closes.
     */
    static Decider.DecideOutcome decideUseDesperateMeasures(
            GameState state, Catalog catalog, Command.UseDesperateMeasures use) {
        if (!use.order().special()) {
            return new Decider.DecideOutcome.Refused(new Rejection.NotASpecialOrder(RuleId.EXEC_BW_055));
        }
        EventCard held = state.eventCards().get(use.card());
        if (held == null || !(held.location() instanceof EventCardLocation.InPlayArea inPlayArea)
                || !inPlayArea.player().equals(use.player())
                || catalog.eventCards().get(use.card()).effects().stream()
                        .noneMatch(EventCardEffect.ExecutesRevealedSpecialOrderOutsidePool.class::isInstance)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongEventCardEffectCommand(use.card(), RuleId.EXEC_BW_055));
        }
        return decideExecuteOrder(state, catalog, new Command.ExecuteOrder(use.player(), use.order()),
                Optional.of(new Event.DesperateMeasuresUsed(use.player(), use.card(), use.order())));
    }

    /**
     * {@code RuleId.VAR_BW_170}: "whenever he executes a special order and cannot or does not wish to
     * place it in his Special Order Pool, he removes the token from the game." Offered only for a
     * token that would go to the pool; one that returns to him for free cannot be thrown away.
     */
    static Decider.DecideOutcome decideExecuteOrderRemovingToken(
            GameState state, Catalog catalog, Command.ExecuteOrderRemovingToken execute) {
        Order order = state.orders().get(execute.order());
        if (order == null) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.OrderNotRevealed(execute.order(), RuleId.EXEC_BG_030));
        }
        if (!VariantQuery.allowsDisposableSpecialOrders(state)
                || !SpecialOrderQuery.returnsToSpecialOrderPool(state, catalog, execute.order(), order.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.SpecialOrderTokenNotRemovable(execute.order(), RuleId.VAR_BW_170));
        }
        return decideExecuteOrder(state, catalog, new Command.ExecuteOrder(execute.player(), execute.order()),
                Optional.of(new Event.SpecialOrderTokenRemoved(execute.order())));
    }

    private static Decider.DecideOutcome decideExecuteOrder(
            GameState state, Catalog catalog, Command.ExecuteOrder execute, Optional<Event> outsidePool) {
        TurnCheck check = currentPlayerExecutionFrame(state, execute.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        OrderId id = execute.order();
        if (!executionFrame.revealed().equals(Optional.of(id))) {
            return new Decider.DecideOutcome.Refused(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030));
        }
        if (!executionFrame.pendingOrderRevealReactions().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.OrderRevealReactionPending(RuleId.EXEC_BG_030));
        }
        Order order = state.orders().get(id);
        // BW11 (Deathblow, LEAD-BW-050): a non-Star order may name another type only under an
        // armed "execute it as if it were a special (gold) <type> order" grant, for exactly that
        // type and always treated as special — never a plain retype.
        Optional<LeadershipCardId> overrideCard = Optional.empty();
        if (id.type() != OrderType.STAR && execute.starEffectiveType().isPresent()) {
            var grant = LeadershipChoiceQuery.revealedOrderOverride(state, catalog, id.owner());
            if (grant.isEmpty() || grant.get().getValue() != execute.starEffectiveType().get()
                    || !execute.starTreatAsSpecial()) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.OrderTypeOverrideNotGranted(id, RuleId.LEAD_BW_050));
            }
            overrideCard = Optional.of(grant.get().getKey());
        }
        // The pool gate guards a gold token being spent as itself; one executed under the
        // Deathblow grant above, through Desperate Measures, or at the cost of its token
        // (RuleId.VAR_BW_170) never enters the pool, so it
        // needs no room there.
        if (state.ruleset().broodWar() && id.special() && overrideCard.isEmpty() && outsidePool.isEmpty()
                && !SpecialOrderQuery.controlsStrategicAreaOn(state, catalog, id.owner(), order.planet())) {
            int poolSize = SpecialOrderQuery.poolSize(state, id.owner());
            int poolCapacity = SpecialOrderQuery.poolCapacity(state, catalog, id.owner());
            if (poolSize >= poolCapacity) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.SpecialOrderPoolExhausted(poolSize, poolCapacity, RuleId.SPO_BW_035));
            }
        }
        OrderType effectiveType = id.type();
        if (id.type() == OrderType.STAR) {
            if (execute.starEffectiveType().isEmpty()) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.StarOrderTypeChoiceRequired(RuleId.SPO_BW_035));
            }
            effectiveType = execute.starEffectiveType().get();
        }
        List<Event> leading = new ArrayList<>();
        outsidePool.ifPresent(leading::add);
        if (id.type() == OrderType.STAR && execute.starTreatAsSpecial()) {
            leading.add(new Event.StarOrderTreatedAsSpecial(id));
        }
        if (overrideCard.isPresent()) {
            effectiveType = execute.starEffectiveType().get();
            leading.add(new Event.OrderExecutedAsSpecialByLeadershipCard(id, overrideCard.get(), effectiveType));
        }
        if (effectiveType == OrderType.BUILD) {
            Optional<BuildStep> firstStep = BuildOrderQuery.firstReachableStep(state, catalog, id.owner(), order.planet());
            if (firstStep.isPresent()) {
                leading.add(new Event.BuildingStarted(id, order.planet(), firstStep.get()));
                return new Decider.DecideOutcome.Decided(leading);
            }
        } else if (effectiveType == OrderType.MOBILIZE) {
            leading.add(new Event.MobilizationStarted(id, order.planet()));
            return new Decider.DecideOutcome.Decided(leading);
        } else if (effectiveType == OrderType.RESEARCH) {
            if (!OrderPlacementQuery.hasFriendlyBase(state, id.owner(), order.planet())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.NoFriendlyBase(order.planet(), RuleId.RCH_BG_010));
            }
            leading.add(new Event.ResearchStarted(id, order.planet()));
            leading.addAll(ScenarioDecider.drawEventCard(state, id.owner()));
            return new Decider.DecideOutcome.Decided(leading);
        }
        leading.addAll(closeUnusedOrder(state, id, order.planet()));
        return new Decider.DecideOutcome.Decided(leading);
    }

    /**
     * {@code RuleId.EXEC_BG_055}: {@code order} ends without having done anything, so it counts as the
     * Event-card option ({@code RuleId.EXEC_BG_050}): its owner draws, and a special token goes back to
     * his unused orders. The unplayed Overmind has no Event cards and only returns the token.
     */
    static List<Event> closeUnusedOrder(GameState state, OrderId order, PlanetId planet) {
        List<Event> events = new ArrayList<>();
        if (!ScenarioQuery.isUnplayedOvermind(state, order.owner())) {
            events.addAll(ScenarioDecider.drawEventCard(state, order.owner()));
        }
        events.add(new Event.OrderReturned(order, planet));
        return events;
    }

    /**
     * Same {@code RuleId.EXEC_BG_010} phase/turn guard and {@code Rejection.OrderNotRevealed}
     * gate as {@code decideExecuteOrder}: {@code take.order()} must be exactly the order already
     * revealed for {@code take.player()} ({@code EXEC-BG-050}, the voluntary form — obstruction,
     * {@code EXEC-BG-070}, is a separate cascade). Drawing itself is always legal once that check
     * passes: the deck running out (Galactic Conquest's {@code VAR-BG-030} reshuffle) is variant
     * scope. The order was already revealed by a prior {@code Command.RevealOrder}, so this command
     * only emits the
     * draw and a bare {@code Event.OrderReturned} — {@code EXEC-BG-050}'s "instead of executing a
     * <em>revealed</em> order's ability" is exactly this: the type is already public, the ability
     * is simply never used. {@code Decider.closeOrderTail} supplies the turn-advance-or-phase-end
     * tail once this returns. Always the 2-arg {@code Event.OrderReturned} overload
     * ({@code toSpecialOrderPool = false}): the Event-card option never executes the order's
     * ability, so {@code SPO-BW-035}'s pool never sees a token from this path.
     */
    static Decider.DecideOutcome decideTakeEventCardOption(GameState state, Command.TakeEventCardOption take) {
        TurnCheck check = currentPlayerExecutionFrame(state, take.player());
        if (check instanceof TurnCheck.Refused refused) {
            return new Decider.DecideOutcome.Refused(refused.rejection());
        }
        Frame.ExecutionFrame executionFrame = ((TurnCheck.Ok) check).frame();
        OrderId id = take.order();
        if (!executionFrame.revealed().equals(Optional.of(id))) {
            return new Decider.DecideOutcome.Refused(new Rejection.OrderNotRevealed(id, RuleId.EXEC_BG_030));
        }
        if (!executionFrame.pendingOrderRevealReactions().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.OrderRevealReactionPending(RuleId.EXEC_BG_030));
        }
        if (ScenarioQuery.isUnplayedOvermind(state, take.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_570));
        }
        PlanetId planet = state.orders().get(id).planet();
        return new Decider.DecideOutcome.Decided(closeUnusedOrder(state, id, planet));
    }

    /**
     * {@code RuleId.RND_BG_020}: whether {@code returning} is the very last order left anywhere in {@code
     * state.orders()} — i.e. this order's return ends the Execution Phase outright, rather than
     * merely handing the turn to another player. {@code decide} checks this on the pre-fold state,
     * the same "judge on what's about to change" timing {@code ExecutionTurnQuery.nextTurn} already
     * uses for {@code removing}. Package-private: {@code Decider}'s own elimination-driven forced
     * discard ({@code RuleId.WIN_BG_100}) needs this exact same check when it force-returns an
     * eliminated player's reachable order.
     */
    static boolean isLastOrderOfExecutionPhase(GameState state, OrderId returning) {
        return state.orders().size() == 1 && state.orders().containsKey(returning);
    }
}
