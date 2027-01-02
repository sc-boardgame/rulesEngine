package engine.reduce.decider;

import engine.catalog.AreaDef;
import engine.catalog.BuildingDef;
import engine.catalog.Catalog;
import engine.catalog.Cost;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardKind;
import engine.catalog.EventCardEffect;
import engine.catalog.ModuleDef;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.Race;
import engine.catalog.ResourceType;
import engine.catalog.TechnologyOutcome;
import engine.catalog.UnitDefId;
import engine.catalog.UnitGift;
import engine.catalog.UnitGiftOption;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.EventCardTurnQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.ResourcePaymentQuery.CardPayment;
import engine.query.RoundQuery;
import engine.query.ScenarioQuery;
import engine.query.UnitGiftQuery;
import engine.query.UnitQuery;
import engine.query.VictoryOutcome;
import engine.query.WinQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.CardId;
import engine.state.Depletion;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.NavigationRoute;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TechnologyDestination;
import engine.state.Transport;
import engine.state.TransportId;
import engine.state.Unit;
import engine.state.UnitId;
import engine.state.UnitLocation;
import engine.state.UnitLossCause;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Every Event-card command's actual effect-resolution rule evaluation ({@code RuleId.REGR_BG_140}
 * …{@code RuleId.REGR_BG_170}, {@code RuleId.REGR_BG_145}) that fires from Regrouping Step 8's turn
 * cycle or Step 8's own pre-Steps-1–7 Strategy-choice pause. Kept separate from {@code
 * RegroupingDecider}: what a card's effect actually does is Event-card domain logic, not
 * Regrouping-phase domain logic, even though it is triggered from Regrouping's own cascade/turn
 * cycle. {@link #strategyChoiceRoster} lives here for the same reason, even though {@code Decider}'s
 * own {@code Event.RegroupingPhaseBegan} construction sites call it directly as part of opening the
 * frame — "who currently holds an active Strategy card granting a Regrouping-open choice" is a read
 * over Event-card state, not Regrouping-phase state. {@code RegroupingDecider} keeps only the thin
 * trigger wiring: recognizing a pending choice is owed and folding the resulting events back into
 * its own cascade.
 *
 * <p>The four Event-card commands triggered from inside a battle (Advanced Reconnaissance/Flawless
 * Defense Plan/Flawless Attack Plan/Retreat's own {@code Command.UseEventCardStartOfBattleAbility}/
 * {@code UseRetreatEventCard}, Adaptive Strategy's {@code Command.UseAdaptiveStrategy}/{@code
 * ChooseAdaptiveStrategyCard}) deliberately stay in {@code BattleDecider} instead of joining this
 * class: each one closes out through {@code BattleDecider}'s own private battle-turn-cycle helpers
 * ({@code closeStartOfBattleTurn}/{@code concludeBattle}/{@code currentAwaitedStep}/{@code
 * currentCardPlacementContext}), which are core battle machinery used throughout that file, not
 * helpers incidentally shared with Event cards — extracting those four would mean leaking that
 * machinery's visibility across two files for no real reduction in coupling, so they're left where
 * their own irreducible dependency already points.
 */
final class EventCardDecider {

    private EventCardDecider() {
    }

    /**
     * The seating-order roster of players holding an active Industrial/
     * Progressive/Specialized Strategy card the instant the Regrouping Phase opens — {@code
     * Event.RegroupingPhaseBegan.pendingStrategyChoices} installs this verbatim, ahead of Steps
     * 1–7. An eliminated player ({@code RuleId.WIN_BG_100}) is skipped, the same treatment {@code
     * RegroupingDecider#revealDrawnEventCardsToOwners} gives.
     */
    static List<PlayerId> strategyChoiceRoster(GameState state, Catalog catalog) {
        List<PlayerId> roster = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            if (state.players().get(playerId).eliminated()) {
                continue;
            }
            boolean eligible = EventCardTurnQuery.activeStrategyEffects(state, catalog, playerId).stream()
                    .anyMatch(effect -> effect instanceof EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen
                            || effect instanceof EventCardEffect.OffersEventCardDrawAtRegroupingOpen
                            || effect instanceof EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen);
            if (eligible) {
                roster.add(playerId);
            }
        }
        return roster;
    }

    /**
     * (Industrial Strategy) {@code command.player()} — still on the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster, holding {@code command.card()} as his
     * active Strategy card — pays {@code command.payment()} (classified via {@code
     * BuildDecider.classifyPayment} verbatim, the same worker-to-Resource-card mechanism every
     * other purchase uses) to gain {@code EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen}'s
     * own printed conquest point.
     */
    static Decider.DecideOutcome decideUseIndustrialStrategy(
            GameState state, Catalog catalog, Command.UseIndustrialStrategy command) {
        Optional<Rejection> precondition = strategyChoicePrecondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Optional<EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen> effect = activeEffectOfType(
                state, catalog, command.player(), command.card(),
                EventCardEffect.OffersConquestPointForResourceCostAtRegroupingOpen.class);
        if (effect.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongStrategyChoiceCommand(command.card(), RuleId.REGR_BG_010));
        }
        BuildDecider.PaymentResult paymentResult =
                BuildDecider.classifyPayment(state, catalog, command.player(), command.payment(), effect.get().cost());
        if (paymentResult instanceof BuildDecider.PaymentResult.Failed failed) {
            return new Decider.DecideOutcome.Refused(failed.rejection());
        }
        BuildDecider.PaymentResult.Ok ok = (BuildDecider.PaymentResult.Ok) paymentResult;
        List<Event> events = new ArrayList<>();
        events.add(new Event.IndustrialStrategyUsed(
                command.player(), command.card(), ok.payments(), ok.tokensSpent()));
        events.addAll(VariantDecider.conquestPoints(state, command.player(), effect.get().conquestPoints()));
        events.add(new Event.StrategyChoiceResolved(command.player()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Progressive Strategy) {@code command.player()} — still on the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster, holding {@code command.card()} as his
     * active Strategy card — draws the top card of the Event deck, reusing {@code
     * Event.EventCardDrawn} verbatim (the same context-free shape every other Event-card draw
     * already uses).
     */
    static Decider.DecideOutcome decideUseProgressiveStrategy(
            GameState state, Catalog catalog, Command.UseProgressiveStrategy command) {
        Optional<Rejection> precondition = strategyChoicePrecondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        if (activeEffectOfType(state, catalog, command.player(), command.card(),
                EventCardEffect.OffersEventCardDrawAtRegroupingOpen.class).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongStrategyChoiceCommand(command.card(), RuleId.REGR_BG_010));
        }
        List<Event> events = new ArrayList<>(ScenarioDecider.drawEventCard(state, command.player()));
        events.add(new Event.StrategyChoiceResolved(command.player()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Specialized Strategy) {@code command.player()} — still on the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster, holding {@code command.card()} as his
     * active Strategy card — recovers up to {@code EventCardEffect
     * .OffersCombatCardRecoveryAtRegroupingOpen}'s own printed maximum of {@code command.cards()}
     * from his discard pile or draw pile into his hand.
     */
    static Decider.DecideOutcome decideUseSpecializedStrategy(
            GameState state, Catalog catalog, Command.UseSpecializedStrategy command) {
        Optional<Rejection> precondition = strategyChoicePrecondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Optional<EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen> effect = activeEffectOfType(
                state, catalog, command.player(), command.card(),
                EventCardEffect.OffersCombatCardRecoveryAtRegroupingOpen.class);
        if (effect.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongStrategyChoiceCommand(command.card(), RuleId.REGR_BG_010));
        }
        if (command.cards().size() > effect.get().maxCards()) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalCombatCardRecoverySelection(RuleId.REGR_BG_010));
        }
        Player player = state.players().get(command.player());
        for (CardId card : command.cards()) {
            if (!player.discardPile().contains(card) && !player.combatCardDrawPile().contains(card)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.IllegalCombatCardRecoverySelection(RuleId.REGR_BG_010));
            }
        }
        List<Event> events = new ArrayList<>();
        if (!command.cards().isEmpty()) {
            events.add(new Event.CombatCardsRecoveredByStrategy(command.player(), command.card(), command.cards()));
        }
        events.add(new Event.StrategyChoiceResolved(command.player()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code command.player()} — still on the open {@code
     * Frame.RegroupingFrame.pendingStrategyChoices} roster — declines his own active Strategy
     * card's start-of-Regrouping-Phase choice; state is otherwise unchanged beyond removing him
     * from the roster.
     */
    static Decider.DecideOutcome decideDeclineStrategyChoice(
            GameState state, Catalog catalog, Command.DeclineStrategyChoice command) {
        Optional<Rejection> precondition = strategyChoicePrecondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.StrategyChoiceResolved(command.player())));
    }

    /**
     * The shared precondition every {@code Command.UseIndustrialStrategy}/{@code
     * UseProgressiveStrategy}/{@code UseSpecializedStrategy}/{@code DeclineStrategyChoice} needs: a
     * {@code Frame.RegroupingFrame} at {@code RegroupingStep.DESTROY_BASES_AND_TRANSPORTS} (the
     * only step this roster is ever open at) must be open, and {@code player} must still be on its
     * {@code pendingStrategyChoices} roster.
     */
    private static Optional<Rejection> strategyChoicePrecondition(GameState state, PlayerId player) {
        var stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame regroupingFrame)
                || regroupingFrame.step() != RegroupingStep.DESTROY_BASES_AND_TRANSPORTS) {
            return Optional.of(new Rejection.WrongPhase(RuleId.RND_BG_050));
        }
        if (!regroupingFrame.pendingStrategyChoices().contains(player)) {
            return Optional.of(new Rejection.NoStrategyChoiceOwed(RuleId.REGR_BG_010));
        }
        return Optional.empty();
    }

    /**
     * {@code card} is {@code player}'s currently active Strategy card and carries an {@code
     * EventCardEffect} of exactly {@code effectType} — the shared "does this command's own card
     * argument actually grant this specific choice" check every {@code UseXStrategy} decider needs.
     */
    private static <T extends EventCardEffect> Optional<T> activeEffectOfType(
            GameState state, Catalog catalog, PlayerId player, EventCardId card, Class<T> effectType) {
        Optional<EventCardId> active = EventCardTurnQuery.activeStrategyCard(state, catalog, player);
        if (active.isEmpty() || !active.get().equals(card)) {
            return Optional.empty();
        }
        return catalog.eventCards().get(card).effects().stream()
                .filter(effectType::isInstance)
                .map(effectType::cast)
                .findFirst();
    }

    /**
     * {@code Command.PlayEventCard} ({@code RuleId.REGR_BG_140}…{@code RuleId.REGR_BG_170}):
     * {@code player} (whoever {@code EventCardTurnQuery.currentPlayer} says currently owes a Step 8
     * turn) executes {@code command.cards()} — one or more of his own currently-{@code Revealed}
     * cards, resolved in the order listed. If he holds any "The End Draws Near" cards ({@code
     * RuleId.REGR_BG_160}), {@code command.cards()} must name exactly that mandatory set (he has no
     * real choice about any of them, so there is nothing to gain by spreading their resolution
     * across several commands). Otherwise this is {@code REGR-BG-140}'s ordinary "may execute" case
     * — {@code command.cards()} must be non-empty and no larger than {@code
     * EventCardTurnQuery.eventCardExecutionLimit} (Versatile Strategy: 2 instead of 1).
     * Whichever of his held cards aren't executed here are force-discarded unexecuted, closing out
     * his turn. Every resolved "The End Draws Near" card ({@code RuleId.REGR_BG_170}) — mandatory
     * or an ordinary-case card — moves to the common play area, so {@code RuleId.WIN_BG_070} is
     * checked whenever one was executed either way. Executing a Strategy card ({@code
     * RuleId.REGR_BG_145}) while a <em>different</em> Strategy card already sits in {@code
     * player}'s play area discards the older one in the same instant — checked and folded card by
     * card, in {@code toExecute} order, so two Strategy cards named in the very same {@code
     * command.cards()} still supersede each other correctly.
     */
    static Decider.DecideOutcome decidePlayEventCard(GameState state, Catalog catalog, Command.PlayEventCard command) {
        Optional<Rejection> precondition = step8Precondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        PlayerId player = command.player();
        Optional<Rejection> pendingGuard = rejectIfRecursiveResolutionPending(state, player);
        if (pendingGuard.isPresent()) {
            return new Decider.DecideOutcome.Refused(pendingGuard.get());
        }
        List<EventCardId> held = EventCardTurnQuery.heldRevealedCards(state, player);
        for (EventCardId card : command.cards()) {
            if (!held.contains(card)) {
                return new Decider.DecideOutcome.Refused(new Rejection.EventCardNotHeld(card, RuleId.REGR_BG_140));
            }
        }
        List<EventCardId> mandatory = EventCardTurnQuery.mandatoryCards(state, catalog, player);
        List<EventCardId> toExecute = List.copyOf(command.cards());
        if (!mandatory.isEmpty()) {
            if (!HashTreePSet.from(toExecute).equals(HashTreePSet.from(mandatory))) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.EndDrawsNearCardMustBePlayedFirst(RuleId.REGR_BG_160));
            }
            // The official FAQ: several of these cards together give the benefit of one of them.
            List<EventCardId> benefiting = mandatory.stream().filter(command.resolutions()::containsKey).toList();
            if (mandatory.size() > 1 && benefiting.size() != 1) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.IllegalEventCardResolution(mandatory.get(0), RuleId.REGR_BG_160));
            }
        } else {
            int limit = EventCardTurnQuery.eventCardExecutionLimit(state, catalog, player);
            if (toExecute.isEmpty() || toExecute.size() > limit
                    || HashTreePSet.from(toExecute).size() != toExecute.size()) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardSelection(RuleId.REGR_BG_140));
            }
        }

        List<Event> events = new ArrayList<>(extraExecutionUsed(state, player));
        GameState current = Applier.applyAll(state, events);
        for (EventCardId card : toExecute) {
            if (!(current.eventCards().get(card) != null
                    && current.eventCards().get(card).location() instanceof EventCardLocation.Revealed revealed
                    && revealed.player().equals(player))) {
                // An earlier card in this same command's own toExecute already resolved
                // this one via a recursive The-End-Draws-Near "execute another card" branch —
                // never double-execute it (see resolveEndDrawsNearChoice's own javadoc).
                return new Decider.DecideOutcome.Refused(new Rejection.EventCardNotHeld(card, RuleId.REGR_BG_140));
            }
            Decider.DecideOutcome cardOutcome = resolveCard(current, catalog, player, card, command.resolutions());
            if (cardOutcome instanceof Decider.DecideOutcome.Refused) {
                return cardOutcome;
            }
            List<Event> cardEvents = ((Decider.DecideOutcome.Decided) cardOutcome).events();
            events.addAll(cardEvents);
            current = Applier.applyAll(current, cardEvents);
            if ((defendOrderOpen(current) || EventCardTurnQuery.pendingRecursiveResolution(current, player).isPresent())
                    && toExecute.indexOf(card) != toExecute.size() - 1) {
                // This card needs another command before the turn can continue: Move Units for the
                // Defend order Fortified Position opened (BW11), or resolving the card Accelerated
                // Progress drew. A card named after it would be lost to finishEventCardTurn's
                // force-discard, so it must be the last one this command resolves.
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardSelection(
                        mandatory.isEmpty() ? RuleId.REGR_BG_140 : RuleId.REGR_BG_160));
            }
        }

        events.addAll(finishEventCardTurn(current, catalog, player));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code Command.DeclineEventCards} ({@code RuleId.REGR_BG_140}): {@code player} declines to
     * execute any of his currently-held Event cards, force-discarding all of them unexecuted and
     * closing out his Step 8 turn. Refused outright ({@code RuleId.REGR_BG_160}) if he holds any
     * "The End Draws Near" card — those must be played, never declined. While he owes a {@code
     * EventCardTurnQuery#pendingRecursiveResolution}, declining discards the card Accelerated
     * Progress drew without effect: not every card can be executed in every position (a Flagship
     * with no room for it, a Technological Breakthrough nobody can pay for), and the game must not
     * stop there.
     */
    static Decider.DecideOutcome decideDeclineEventCards(GameState state, Catalog catalog, Command.DeclineEventCards command) {
        Optional<Rejection> precondition = step8Precondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        PlayerId player = command.player();
        Optional<EventCardId> drawn = EventCardTurnQuery.pendingRecursiveResolution(state, player);
        if (drawn.isPresent()) {
            if (catalog.eventCards().get(drawn.get()).kind() == EventCardKind.END_DRAWS_NEAR) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.RecursiveEventCardResolutionMustBeResolvedFirst(RuleId.REGR_BG_140));
            }
            List<Event> events = new ArrayList<>();
            events.add(new Event.EventCardsDiscardedUnexecuted(player, HashTreePSet.singleton(drawn.get())));
            events.addAll(finishEventCardTurn(Applier.applyAll(state, events), catalog, player));
            return new Decider.DecideOutcome.Decided(events);
        }
        List<EventCardId> mandatory = EventCardTurnQuery.mandatoryCards(state, catalog, player);
        if (!mandatory.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.EndDrawsNearCardMustBePlayedFirst(RuleId.REGR_BG_160));
        }
        if (EventCardTurnQuery.mayExecuteOneMore(state, player)) {
            List<Event> events = new ArrayList<>(extraExecutionUsed(state, player));
            events.addAll(finishEventCardTurn(Applier.applyAll(state, events), catalog, player));
            return new Decider.DecideOutcome.Decided(events);
        }
        List<EventCardId> held = EventCardTurnQuery.heldRevealedCards(state, player);
        if (ScenarioQuery.isDesperateAlliance(state)) {
            // RuleId.SCEN_BW_410: "each player executes one of the four (unused) cards".
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardSelection(RuleId.SCEN_BW_410));
        }
        List<Event> events = held.isEmpty()
                ? List.of()
                : List.of(new Event.EventCardsDiscardedUnexecuted(player, HashTreePSet.from(held)));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code Command.ResolveDrawnEventCard} (Accelerated Progress continuation, {@code
     * RuleId.REGR_BG_140}): finishes executing {@code command.card()} — the one card {@code
     * EventCardTurnQuery#pendingRecursiveResolution} currently names for {@code command.player()}
     * — through the very same {@link #resolveCard} every ordinary Step 8 execution and every other
     * recursive design already shares (so if {@code command.card()} is itself, say, another
     * Accelerated Progress or an unresolved "The End Draws Near," this pauses again exactly the
     * same way, awaiting a further {@code ResolveDrawnEventCard}), then runs the same {@link
     * #finishEventCardTurn} tail {@code decidePlayEventCard} does.
     */
    static Decider.DecideOutcome decideResolveDrawnEventCard(
            GameState state, Catalog catalog, Command.ResolveDrawnEventCard command) {
        Optional<Rejection> precondition = step8Precondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        PlayerId player = command.player();
        Optional<EventCardId> pending = EventCardTurnQuery.pendingRecursiveResolution(state, player);
        if (pending.isEmpty() || !pending.get().equals(command.card())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NoRecursiveEventCardResolutionPending(command.card(), RuleId.REGR_BG_140));
        }

        Decider.DecideOutcome cardOutcome = resolveCard(state, catalog, player, command.card(), command.resolutions());
        if (cardOutcome instanceof Decider.DecideOutcome.Refused) {
            return cardOutcome;
        }
        List<Event> events = new ArrayList<>(((Decider.DecideOutcome.Decided) cardOutcome).events());
        GameState current = Applier.applyAll(state, events);
        events.addAll(finishEventCardTurn(current, catalog, player));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * Refuses {@code decidePlayEventCard} while {@code player} owes a {@code
     * EventCardTurnQuery#pendingRecursiveResolution}: he resolves ({@code
     * Command.ResolveDrawnEventCard}) or passes up that card first.
     */
    private static Optional<Rejection> rejectIfRecursiveResolutionPending(GameState state, PlayerId player) {
        if (EventCardTurnQuery.pendingRecursiveResolution(state, player).isPresent()) {
            return Optional.of(new Rejection.RecursiveEventCardResolutionMustBeResolvedFirst(RuleId.REGR_BG_140));
        }
        return Optional.empty();
    }

    /**
     * Closes out {@code player}'s Step 8 turn once nothing further is pending: force-discards
     * every one of his still-{@code Revealed} cards ({@code Event.EventCardsDiscardedUnexecuted})
     * and runs {@code RuleId.WIN_BG_070}'s End-Game Victory check (safe to evaluate
     * unconditionally — {@code commonPlayAreaCount} only ever increases via an executed "The End
     * Draws Near" card, so a command that didn't touch one can never cross the threshold). A
     * no-op — {@code List.of()} — while {@code player} still owes a {@code
     * EventCardTurnQuery#pendingRecursiveResolution} (Accelerated Progress paused mid-chain): his
     * turn isn't actually over yet. Equally a no-op while Fortified Position's Defend order
     * (BW11) is still open above the {@code Frame.RegroupingFrame}: {@code
     * DefendDecider.decidePassDefendMoveUnits} runs this tail once it closes. And a no-op while he
     * may execute one more card after stealing a Versatile Strategy. Shared by {@code
     * decidePlayEventCard} and {@code decideResolveDrawnEventCard} — whichever command's own resolution happens to be the one that
     * genuinely finishes a Step 8 turn needs this exact same tail.
     */
    static List<Event> finishEventCardTurn(GameState current, Catalog catalog, PlayerId player) {
        if (EventCardTurnQuery.pendingRecursiveResolution(current, player).isPresent() || defendOrderOpen(current)) {
            return List.of();
        }
        List<EventCardId> remaining = EventCardTurnQuery.heldRevealedCards(current, player);
        if (EventCardTurnQuery.mayExecuteOneMore(current, player) && !remaining.isEmpty()) {
            return List.of();
        }
        List<Event> events = new ArrayList<>(extraExecutionUsed(current, player));
        GameState afterDiscard = current;
        if (!remaining.isEmpty()) {
            Event discarded = ScenarioQuery.isDesperateAlliance(current)
                    ? new Event.EventCardsSetAside(player, HashTreePSet.from(remaining))
                    : new Event.EventCardsDiscardedUnexecuted(player, HashTreePSet.from(remaining));
            events.add(discarded);
            afterDiscard = Applier.apply(current, discarded);
        }
        int endDrawsNearCards = EventCardTurnQuery.commonPlayAreaCount(afterDiscard);
        if (endDrawsNearCards >= 2 && !ScenarioQuery.isScenario(current)) {
            VictoryOutcome outcome = WinQuery.resolveEndGameVictory(afterDiscard, catalog, endDrawsNearCards);
            events.add(new Event.GameEnded(outcome.resolution(), outcome.winners()));
        }
        return events;
    }

    /** Closes {@code player}'s {@link EventCardTurnQuery#mayExecuteOneMore}, if it is open. */
    private static List<Event> extraExecutionUsed(GameState state, PlayerId player) {
        return EventCardTurnQuery.mayExecuteOneMore(state, player)
                ? List.of(new Event.ExtraEventCardExecutionChanged(player, false))
                : List.of();
    }

    /**
     * The shared precondition {@code Command.PlayEventCard}/{@code Command.DeclineEventCards} both
     * need: a {@code Frame.RegroupingFrame} at {@code RegroupingStep.PLAY_EVENT_CARDS} must be open
     * ({@code Rejection.WrongPhase}, {@code RuleId.RND_BG_050}), and {@code player} must be exactly
     * who {@code EventCardTurnQuery.currentPlayer} says currently owes a turn ({@code
     * Rejection.NoEventCardTurnPending} if nobody does; {@code Rejection.NotYourTurn} if someone
     * else does).
     */
    private static Optional<Rejection> step8Precondition(GameState state, PlayerId player) {
        var stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame regroupingFrame)
                || regroupingFrame.step() != RegroupingStep.PLAY_EVENT_CARDS) {
            return Optional.of(new Rejection.WrongPhase(RuleId.RND_BG_050));
        }
        Optional<PlayerId> current = EventCardTurnQuery.currentPlayer(state);
        if (current.isEmpty()) {
            return Optional.of(new Rejection.NoEventCardTurnPending(RuleId.REGR_BG_140));
        }
        if (!current.get().equals(player)) {
            return Optional.of(new Rejection.NotYourTurn(current.get(), player, RuleId.REGR_BG_140));
        }
        return Optional.empty();
    }

    /**
     * Executes exactly one concrete {@code card} for {@code player}, right now:
     * {@code Event.EventCardExecuted} plus whatever the card's own {@link EventCardEffect} resolves
     * to (which may itself recurse into a further {@code resolveCard} call — Accelerated Progress's
     * freshly-drawn card, Informant's stolen card, The End Draws Near's "execute another" branch),
     * folding {@code RuleId.REGR_BG_145}'s Strategy-supersede check the same instant the card lands
     * in a play area. {@code resolutions} is the whole {@code Command.PlayEventCard#resolutions}
     * map, not just {@code card}'s own entry, so a recursive call can look up <em>its own</em> card's
     * entry the same way. Called both from {@code decidePlayEventCard}'s own per-card turn-cycle
     * loop and from every recursive trigger — nesting is a property of the call graph, not a
     * hand-rolled per-card special case.
     */
    static Decider.DecideOutcome resolveCard(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            Map<EventCardId, EventCardResolution> resolutions) {
        EventCardDef def = catalog.eventCards().get(card);
        EventCardLocation resultLocation = EventCardTurnQuery.resultLocationForExecution(def, player);
        Event.EventCardExecuted executed = new Event.EventCardExecuted(player, card, resultLocation);
        List<Event> events = new ArrayList<>();
        events.add(executed);
        GameState current = Applier.apply(state, executed);

        Decider.DecideOutcome effectOutcome = resolveEffect(current, catalog, player, card, def, resolutions);
        if (effectOutcome instanceof Decider.DecideOutcome.Refused) {
            return effectOutcome;
        }
        for (Event effectEvent : ((Decider.DecideOutcome.Decided) effectOutcome).events()) {
            events.add(effectEvent);
            current = Applier.apply(current, effectEvent);
        }

        if (def.strategy() && resultLocation instanceof EventCardLocation.InPlayArea) {
            List<EventCardId> otherStrategyCards = EventCardTurnQuery.heldInPlayAreaCards(current, player).stream()
                    .filter(id -> !id.equals(card) && catalog.eventCards().get(id).strategy())
                    .toList();
            for (EventCardId supersededId : otherStrategyCards) {
                Event.StrategyCardSuperseded supersededEvent = new Event.StrategyCardSuperseded(player, supersededId);
                events.add(supersededEvent);
                current = Applier.apply(current, supersededEvent);
            }
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code card}'s own effect, if it needs one beyond "which card": {@code GainUnits}/
     * {@code GainUnitsOrTransports} against {@code resolutions.get(card)} (the entry {@code
     * command.resolutions()} carried for it, if any — every recursive-capable effect below reads
     * its own nested card's entry from this same map, keyed by that card's own id). Every other
     * design (the Strategy family's own read-only modifiers, the battle-modifier designs'
     * {@code Ability} data) resolves with no immediate event here — a no-op {@code
     * Decided(List.of())}.
     */
    private static Decider.DecideOutcome resolveEffect(
            GameState state, Catalog catalog, PlayerId player, EventCardId card, EventCardDef def,
            Map<EventCardId, EventCardResolution> resolutions) {
        EventCardResolution resolution = resolutions.get(card);
        for (EventCardEffect effect : def.effects()) {
            if (effect instanceof EventCardEffect.GainUnits gainUnits) {
                return resolveGainUnits(state, catalog, player, card, gainUnits.options(), resolution);
            }
            if (effect instanceof EventCardEffect.GainUnitsOrTransports gainUnitsOrTransports) {
                return resolveGainUnitsOrTransports(state, catalog, player, card, gainUnitsOrTransports, resolution);
            }
            if (effect instanceof EventCardEffect.DepleteAreas depleteAreas) {
                return resolveDepleteAreas(state, catalog, player, card, depleteAreas, resolution);
            }
            if (effect instanceof EventCardEffect.GrantsWorkersAndOptionallyUndepletesArea grant) {
                return resolveGrantsWorkersAndOptionallyUndepletesArea(state, catalog, player, card, grant, resolution);
            }
            if (effect instanceof EventCardEffect.RelocatesOrGrantsTransports relocate) {
                return resolveRelocatesOrGrantsTransports(state, catalog, player, card, relocate, resolution);
            }
            if (effect instanceof EventCardEffect.DestroysTransportsOnChosenRoute) {
                return resolveDestroysTransportsOnChosenRoute(state, card, resolution);
            }
            if (effect instanceof EventCardEffect.SwapsZAxisRouteEndpoints) {
                return resolveSwapsZAxisRouteEndpoints(state, player, card, resolution);
            }
            if (effect instanceof EventCardEffect.RelocatesUpToNUnitsToAnyPlanet relocateUnits) {
                return resolveRelocatesUpToNUnitsToAnyPlanet(state, catalog, player, card, relocateUnits, resolution);
            }
            if (effect instanceof EventCardEffect.GrantsBuildingOrModule grant) {
                return resolveGrantsBuildingOrModule(state, catalog, player, card, grant, resolution);
            }
            if (effect instanceof EventCardEffect.GrantsTechnology grant) {
                return resolveGrantsTechnology(state, catalog, player, card, grant, resolution);
            }
            if (effect instanceof EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology grant) {
                return resolveGrantsResourceTokensThenOffersFreeRaceTechnology(
                        state, catalog, player, card, grant, resolution);
            }
            if (effect instanceof EventCardEffect.DiscardsOpponentsEventCard) {
                return resolveDiscardsOpponentsEventCard(state, player, card, resolution);
            }
            if (effect instanceof EventCardEffect.StealsAndExecutesOpponentsEventCard) {
                return resolveStealsAndExecutesOpponentsEventCard(state, catalog, player, card, resolution, resolutions);
            }
            if (effect instanceof EventCardEffect.DrawsAndExecutesTopEventCard) {
                return resolveDrawsAndExecutesTopEventCard(state, player);
            }
            if (effect instanceof EventCardEffect.GrantsConquestPointAndReshufflesIntoDeck grant) {
                return resolveStallingTactic(state, player, card, grant);
            }
            if (effect instanceof EventCardEffect.OffersConquestPointOrExecutesAnotherEventCard grant) {
                return resolveEndDrawsNearChoice(state, catalog, player, card, grant, resolution, resolutions);
            }
            if (effect instanceof EventCardEffect.ExecutesDefendOrder) {
                return resolveExecutesDefendOrder(state, catalog, player, card, resolution);
            }
            if (effect instanceof EventCardEffect.ExecutesUnusedStageIILeadershipCard) {
                return LeadershipDecider.resolveUnusedStageIICard(state, catalog, player, card, resolution);
            }
        }
        return new Decider.DecideOutcome.Decided(List.of());
    }

    /**
     * (Fortified Position, BW11) "Immediately execute a Defend order": {@code resolution} must be a
     * {@code DefendOrderChoice} naming a friendly area that passes {@code
     * DefendDecider.placementLegality} ({@code RuleId.DEF_BW_020}/{@code 040}); emits {@code
     * Event.DefendOrderBegan}, opening {@code Frame.DefendFrame} above the {@code
     * Frame.RegroupingFrame} so the holder's Move Units commands ({@code RuleId.DEF_BW_030}) follow.
     * {@code DEF-BW-050}'s once-per-Planning-Phase cap does not apply: this Defend order is not
     * resolved in a Planning Phase. With no {@code resolution}, the card resolves with no effect
     * only when no Defend order could be placed anywhere (no friendly area, or no guard token left
     * in the shared supply) — the one case Accelerated Progress can force on a holder who must
     * execute whatever it draws; otherwise an absent or illegal choice is refused.
     */
    private static Decider.DecideOutcome resolveExecutesDefendOrder(
            GameState state, Catalog catalog, PlayerId player, EventCardId card, EventCardResolution resolution) {
        if (resolution == null && !DefendDecider.anyLegalPlacement(state, catalog, player)) {
            return new Decider.DecideOutcome.Decided(List.of());
        }
        if (!(resolution instanceof EventCardResolution.DefendOrderChoice choice)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.DEF_BW_020));
        }
        Optional<Rejection> placement =
                DefendDecider.placementLegality(state, catalog, player, choice.planet(), choice.areaIndex());
        if (placement.isPresent()) {
            return new Decider.DecideOutcome.Refused(placement.get());
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.DefendOrderBegan(player, choice.planet(), choice.areaIndex())));
    }

    /** Whether a {@code Frame.DefendFrame} sits on top of the flow stack — Fortified Position's Defend order still open (BW11). */
    private static boolean defendOrderOpen(GameState state) {
        return !state.flow().stack().isEmpty() && state.flow().stack().get(0) instanceof Frame.DefendFrame;
    }

    /**
     * (Saboteur) {@code resolution} must be a {@code ChooseOpponentsEventCardChoice} naming
     * a card currently sitting in some other player's own {@code EventCardLocation.InPlayArea}.
     */
    private static Decider.DecideOutcome resolveDiscardsOpponentsEventCard(
            GameState state, PlayerId player, EventCardId card, EventCardResolution resolution) {
        if (resolution == null && !anyOpponentsInPlayAreaCard(state, player)) {
            return new Decider.DecideOutcome.Decided(List.of());
        }
        Optional<EventCardLocation.InPlayArea> target = opponentsInPlayAreaTarget(state, player, resolution);
        if (target.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        EventCardId targetCard = ((EventCardResolution.ChooseOpponentsEventCardChoice) resolution).card();
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.EventCardDiscardedBySaboteur(player, target.get().player(), targetCard)));
    }

    /**
     * (Informant) {@code resolution} must be a {@code ChooseOpponentsEventCardChoice} naming
     * a card currently sitting in some other player's own {@code EventCardLocation.InPlayArea} —
     * re-homed to {@code player} and immediately resolved via {@link #resolveCard}, which fully
     * overwrites its location; no separate "stolen" event is needed to record the ownership
     * change. A stolen Versatile Strategy lets {@code player} execute a second Event card this same
     * phase, unless one of his own already did.
     */
    private static Decider.DecideOutcome resolveStealsAndExecutesOpponentsEventCard(
            GameState state, Catalog catalog, PlayerId player, EventCardId card, EventCardResolution resolution,
            Map<EventCardId, EventCardResolution> resolutions) {
        if (resolution == null && !anyOpponentsInPlayAreaCard(state, player)) {
            return new Decider.DecideOutcome.Decided(List.of());
        }
        Optional<EventCardLocation.InPlayArea> target = opponentsInPlayAreaTarget(state, player, resolution);
        if (target.isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        EventCardId targetCard = ((EventCardResolution.ChooseOpponentsEventCardChoice) resolution).card();
        Decider.DecideOutcome stolen = resolveCard(state, catalog, player, targetCard, resolutions);
        boolean raisesTheLimit = catalog.eventCards().get(targetCard).effects().stream()
                .anyMatch(EventCardEffect.IncreasesEventCardsExecutedPerRegroupingPhase.class::isInstance);
        if (raisesTheLimit && EventCardTurnQuery.eventCardExecutionLimit(state, catalog, player) == 1
                && stolen instanceof Decider.DecideOutcome.Decided decided) {
            List<Event> events = new ArrayList<>(decided.events());
            events.add(new Event.ExtraEventCardExecutionChanged(player, true));
            return new Decider.DecideOutcome.Decided(events);
        }
        return stolen;
    }

    /**
     * Whether any card sits in a play area other than {@code player}'s. When none does, Saboteur and
     * Informant have nothing to name and execute without effect, taking no resolution
     * ({@code RuleId.REGR_BG_140}); otherwise a card drawn for immediate execution (Accelerated
     * Progress) could never be resolved and Step 8 would never close.
     */
    private static boolean anyOpponentsInPlayAreaCard(GameState state, PlayerId player) {
        return state.eventCards().values().stream()
                .anyMatch(c -> c.location() instanceof EventCardLocation.InPlayArea inPlayArea
                        && !inPlayArea.player().equals(player));
    }

    /**
     * {@code resolution}'s named target, if it's a {@code ChooseOpponentsEventCardChoice} naming a
     * real card currently {@code InPlayArea} of some player other than {@code player} — shared by
     * Saboteur/Informant's identically-shaped target legality.
     */
    private static Optional<EventCardLocation.InPlayArea> opponentsInPlayAreaTarget(
            GameState state, PlayerId player, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.ChooseOpponentsEventCardChoice choice)) {
            return Optional.empty();
        }
        EventCard targetCard = state.eventCards().get(choice.card());
        if (targetCard == null || !(targetCard.location() instanceof EventCardLocation.InPlayArea inPlayArea)
                || inPlayArea.player().equals(player)) {
            return Optional.empty();
        }
        return Optional.of(inPlayArea);
    }

    /**
     * (Accelerated Progress) Draws {@code state.eventDeck()}'s top card and pauses there —
     * deliberately <em>not</em> recursing into {@link #resolveCard} the way Informant/The End Draws
     * Near's own recursive branches do. The drawn card's identity is the one piece of state no
     * caller (in particular, {@code LegalCommandGenerator}) can safely know before this exact draw
     * happens — unlike Informant's target (public, in an opponent's own {@code InPlayArea}) or The
     * End Draws Near's (the player's own other held card) — so folding its resolution into this same
     * atomic command would force a caller to either guess or leak {@code state.eventDeck()}'s hidden
     * order. {@code Command.ResolveDrawnEventCard} is the only legal way to finish executing it, once
     * {@code Event.EventCardDrawnForImmediateExecution} has actually revealed it to {@code player}.
     * With the deck run dry it draws nothing and has no effect ({@code RuleId.SET_BG_070}: the deck
     * is never reshuffled, so a draw from an empty deck draws nothing, the reading every other draw
     * takes). Random playouts do reach an empty deck, and refusing here would leave a chained
     * Accelerated Progress, drawn for immediate execution, with no legal resolution at all.
     */
    private static Decider.DecideOutcome resolveDrawsAndExecutesTopEventCard(GameState state, PlayerId player) {
        if (state.eventDeck().isEmpty()) {
            return new Decider.DecideOutcome.Decided(List.of());
        }
        EventCardId drawn = state.eventDeck().get(0);
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.EventCardDrawnForImmediateExecution(player, drawn)));
    }

    /**
     * (Stalling Tactic) Gains {@code effect.conquestPoints()} and shuffles
     * {@code card} back into {@code state.eventDeck()} at a freshly {@code Rng}-drawn position,
     * reusing {@code BattleDecider.shuffle} verbatim — the same reshuffle primitive a Combat-deck
     * reshuffle already uses, applied to the Event deck instead. No resolution needed (mandatory,
     * deterministic).
     */
    private static Decider.DecideOutcome resolveStallingTactic(
            GameState state, PlayerId player, EventCardId card,
            EventCardEffect.GrantsConquestPointAndReshufflesIntoDeck effect) {
        List<EventCardId> combined = new ArrayList<>(state.eventDeck());
        combined.add(card);
        BattleDecider.Shuffled<EventCardId> shuffled = BattleDecider.shuffle(state.rng(), combined);
        List<Event> events = new ArrayList<>(VariantDecider.conquestPoints(state, player, effect.conquestPoints()));
        events.add(new Event.EventCardShuffledBackIntoDeck(
                player, card, TreePVector.from(shuffled.items()), shuffled.next()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (The End Draws Near) {@code resolution} is either a {@code GainConquestPointChoice}
     * (the printed conquest point) or an {@code ExecuteAnotherEventCardChoice} naming one of {@code
     * player}'s own other currently-{@code Revealed} cards — recursed into via {@link
     * #resolveCard}. The named card must not be {@code card} itself and must still be
     * {@code Revealed(player)} right now — a card already resolved earlier in the very same {@code
     * decidePlayEventCard} loop is no longer {@code Revealed}, so this can't retarget it. Of several
     * of these cards played together only one gives its benefit, so the others carry no resolution.
     */
    private static Decider.DecideOutcome resolveEndDrawsNearChoice(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.OffersConquestPointOrExecutesAnotherEventCard effect, EventCardResolution resolution,
            Map<EventCardId, EventCardResolution> resolutions) {
        if (resolution instanceof EventCardResolution.GainConquestPointChoice) {
            return new Decider.DecideOutcome.Decided(
                    VariantDecider.conquestPoints(state, player, effect.conquestPoints()));
        }
        if (resolution instanceof EventCardResolution.ExecuteAnotherEventCardChoice choice) {
            EventCardId another = choice.card();
            if (another.equals(card) || !EventCardTurnQuery.heldRevealedCards(state, player).contains(another)) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            return resolveCard(state, catalog, player, another, resolutions);
        }
        boolean anotherGivesTheBenefit = resolutions.keySet().stream().anyMatch(other -> !other.equals(card)
                && state.eventCards().containsKey(other)
                && catalog.eventCards().get(other).kind() == EventCardKind.END_DRAWS_NEAR);
        if (resolution == null && anotherGivesTheBenefit) {
            return new Decider.DecideOutcome.Decided(List.of());
        }
        return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
    }

    /**
     * (Refinery Bombardement/Sabotage/Materials Shortage) {@code resolution} must be a
     * {@code DepleteAreasChoice} naming exactly {@code effect.maxAreas()} resource-providing areas
     * ({@code effect.optional()} false, Refinery Bombardement's own "choose one") or up to that many
     * ({@code effect.optional()} true) — each still providing a resource ({@code
     * Catalog.resourceCards} membership) and not already {@code FULLY_DEPLETED}. Also refused if
     * any named area's current {@code ResourceCard.owner()} is an opponent holding Riches Of Aiur
     * ({@code LeadershipChoiceQuery.hasResourceDepletionImmunity}) — that card's own printed "your
     * resources may not be depleted by opponents' Event cards" (BW3.10). A no-op (no event)
     * if the optional case names none.
     */
    private static Decider.DecideOutcome resolveDepleteAreas(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.DepleteAreas effect, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.DepleteAreasChoice choice)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        int size = choice.areas().size();
        boolean sizeOk = effect.optional() ? size <= effect.maxAreas() : size == effect.maxAreas();
        if (!sizeOk) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        if (choice.areas().isEmpty()) {
            return new Decider.DecideOutcome.Decided(List.of());
        }
        Map<ResourceCardId.AreaResourceCardId, Depletion> depletions = new LinkedHashMap<>();
        for (ResourceCardId.AreaResourceCardId area : choice.areas()) {
            if (!catalog.resourceCards().containsKey(area)) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            var currentOwner = state.resourceCards().get(area);
            if (currentOwner != null && currentOwner.owner().isPresent()
                    && !currentOwner.owner().get().equals(player)
                    && LeadershipChoiceQuery.hasResourceDepletionImmunity(state, catalog, currentOwner.owner().get())) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            Depletion current = currentDepletion(state, area);
            if (current == Depletion.FULLY_DEPLETED) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            depletions.put(area, current == Depletion.NONE ? Depletion.PARTIALLY_DEPLETED : Depletion.FULLY_DEPLETED);
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.AreasDepletedByEventCard(player, card, depletions)));
    }

    private static Depletion currentDepletion(GameState state, ResourceCardId.AreaResourceCardId area) {
        return state.planets().get(area.planet()).depletion().get(area.areaIndex());
    }

    /**
     * (Rich Vein) {@code resolution} must be an {@code UndepleteAreaChoice} — its own
     * optional {@code area}, if named, must currently be {@code PARTIALLY_DEPLETED} and still
     * provide a resource. {@code RuleId.UNIT_BG_050}: the worker gift is capped at the worker
     * tokens {@code player} has left, and skipped entirely when there are none. The undeplete is
     * independent of it and happens whenever an area is named.
     */
    private static Decider.DecideOutcome resolveGrantsWorkersAndOptionallyUndepletesArea(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.GrantsWorkersAndOptionallyUndepletesArea effect, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.UndepleteAreaChoice choice)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        Player workerPlayer = state.players().get(player);
        // RuleId.UNIT_BG_050: only as many workers as there are tokens left.
        int workersLeft = ComponentLimitQuery.workerComponentLimit(state, catalog, workerPlayer)
                - ComponentLimitQuery.workersInPlay(workerPlayer);
        int granted = Math.min(effect.workers(), workersLeft);
        List<Event> events = new ArrayList<>();
        if (granted > 0) {
            events.add(new Event.WorkersGrantedByEventCard(player, card, granted));
        }
        if (choice.area().isPresent()) {
            ResourceCardId.AreaResourceCardId area = choice.area().get();
            if (!catalog.resourceCards().containsKey(area) || currentDepletion(state, area) != Depletion.PARTIALLY_DEPLETED) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            events.add(new Event.AreaUndepletedByEventCard(player, card, area));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Emergency Rerouting) {@code resolution} is either a {@code RelocateTransportsChoice}
     * (move up to {@code effect.maxTransportsToRelocate()} of the player's own transports) or a
     * {@code GainTransportsChoice} against {@code effect.grantedTransportCount()}, reusing {@link
     * #grantTransports} verbatim — exactly {@link #resolveGainUnitsOrTransports}'s own dispatch
     * shape.
     */
    private static Decider.DecideOutcome resolveRelocatesOrGrantsTransports(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.RelocatesOrGrantsTransports effect, EventCardResolution resolution) {
        if (resolution instanceof EventCardResolution.GainTransportsChoice gainChoice) {
            return grantTransports(state, catalog, player, card, effect.grantedTransportCount(), gainChoice.routes());
        }
        if (resolution instanceof EventCardResolution.RelocateTransportsChoice relocateChoice) {
            return resolveRelocateTransports(state, player, card, effect.maxTransportsToRelocate(), relocateChoice.moves());
        }
        return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
    }

    /**
     * {@code RuleId.BLD_BG_100}: every named transport must be {@code player}'s own and its named
     * destination a genuine, different route from where it already sits; the <em>final</em>
     * configuration (every one of {@code player}'s transports, moved or not) must land on
     * distinct routes — checked against the final picture rather than move-by-move, so two
     * transports swapping into each other's vacated routes within the very same command are
     * correctly accepted.
     */
    private static Decider.DecideOutcome resolveRelocateTransports(
            GameState state, PlayerId player, EventCardId card, int maxToRelocate, Map<TransportId, RouteId> moves) {
        if (moves.size() > maxToRelocate) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        if (moves.isEmpty()) {
            return new Decider.DecideOutcome.Decided(List.of());
        }
        Map<TransportId, RouteId> finalRoutes = new LinkedHashMap<>();
        for (Transport transport : state.transports().values()) {
            if (transport.id().owner().equals(player)) {
                finalRoutes.put(transport.id(), transport.route());
            }
        }
        for (Map.Entry<TransportId, RouteId> move : moves.entrySet()) {
            Transport transport = state.transports().get(move.getKey());
            if (transport == null || !move.getKey().owner().equals(player)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.TransportNotOwnedByPlayer(move.getKey(), RuleId.REGR_BG_140));
            }
            if (!state.routes().containsKey(move.getValue()) || move.getValue().equals(transport.route())) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            finalRoutes.put(move.getKey(), move.getValue());
        }
        Set<RouteId> seen = new HashSet<>();
        for (RouteId route : finalRoutes.values()) {
            if (!seen.add(route)) {
                return new Decider.DecideOutcome.Refused(new Rejection.TransportAlreadyOnRoute(route, RuleId.BLD_BG_100));
            }
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.TransportsRelocatedByEventCard(player, card, moves)));
    }

    /**
     * (Stellar Maelstrom) {@code resolution} must be a {@code ChooseRouteChoice} naming a
     * real route; every transport currently there — any owner — is destroyed via {@code
     * Event.TransportDestroyed}, reused verbatim from voluntary destruction.
     */
    private static Decider.DecideOutcome resolveDestroysTransportsOnChosenRoute(
            GameState state, EventCardId card, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.ChooseRouteChoice choice)
                || !state.routes().containsKey(choice.route())) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        List<Event> events = new ArrayList<>();
        for (Transport transport : state.transports().values()) {
            // (Return To Aiur, BW11) a protected player's transports survive involuntary destruction.
            if (transport.route().equals(choice.route())
                    && StageThreeLeadershipDecider.isInvoluntarilyDestructible(state, transport)) {
                events.add(new Event.TransportDestroyed(transport.id().owner(), transport.id()));
            }
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Navigation Error) {@code resolution} must be a {@code SwapZAxisRouteEndpointsChoice}
     * naming two distinct, existing {@code NavigationRoute.ZAxisRoute}s; {@code RuleId.GAL_BG_110}
     * (reused verbatim from Setup's own {@code Command.PlaceZAxisRoute} check) is re-verified
     * against the <em>post</em>-swap configuration of each route.
     */
    private static Decider.DecideOutcome resolveSwapsZAxisRouteEndpoints(
            GameState state, PlayerId player, EventCardId card, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.SwapZAxisRouteEndpointsChoice choice)
                || choice.routeA().equals(choice.routeB())) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        if (!(state.routes().get(choice.routeA()) instanceof NavigationRoute.ZAxisRoute routeA)
                || !(state.routes().get(choice.routeB()) instanceof NavigationRoute.ZAxisRoute routeB)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        RouteEndpoint oldAChosen = choice.routeAMajorEnd() ? routeA.majorEnd() : routeA.minorEnd();
        RouteEndpoint oldAOther = choice.routeAMajorEnd() ? routeA.minorEnd() : routeA.majorEnd();
        RouteEndpoint oldBChosen = choice.routeBMajorEnd() ? routeB.majorEnd() : routeB.minorEnd();
        RouteEndpoint oldBOther = choice.routeBMajorEnd() ? routeB.minorEnd() : routeB.majorEnd();
        if (oldAOther.planet().equals(oldBChosen.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ZAxisEndpointsShareSamePlanet(oldAOther.planet(), RuleId.GAL_BG_110));
        }
        if (oldBOther.planet().equals(oldAChosen.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ZAxisEndpointsShareSamePlanet(oldBOther.planet(), RuleId.GAL_BG_110));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.NavigationRouteEndpointsSwapped(
                player, card, choice.routeA(), choice.routeAMajorEnd(), oldBChosen,
                choice.routeB(), choice.routeBMajorEnd(), oldAChosen)));
    }

    /**
     * (Surprise Assault) {@code resolution} must be a {@code RelocateUnitsChoice} naming up
     * to {@code effect.maxUnits()} of {@code player}'s own units, all currently sharing one area
     * (the card's own "chosen area," derived from the units themselves); a no-op if
     * empty. The destination must be a real, friendly-or-empty area on any planet, different from
     * the source; units beyond its capacity are destroyed instead, in list order, exactly {@code
     * BattleDecider.decideUseRetreatEventCard}'s own capacity-vs-destroy shape.
     */
    private static Decider.DecideOutcome resolveRelocatesUpToNUnitsToAnyPlanet(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.RelocatesUpToNUnitsToAnyPlanet effect, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.RelocateUnitsChoice choice)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        List<UnitId> units = List.copyOf(choice.units());
        if (units.isEmpty()) {
            return new Decider.DecideOutcome.Decided(List.of());
        }
        if (units.size() > effect.maxUnits() || HashTreePSet.from(units).size() != units.size()) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        PlanetId sourcePlanet = null;
        int sourceArea = -1;
        for (UnitId unitId : units) {
            Unit unit = state.units().get(unitId);
            if (unit == null || !UnitQuery.controllerOf(unit).equals(player)) {
                return new Decider.DecideOutcome.Refused(new Rejection.UnitNotOwnedByPlayer(unitId, RuleId.REGR_BG_140));
            }
            Optional<UnitLocation.InArea> location = unit.inArea();
            if (location.isEmpty()) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            if (sourcePlanet == null) {
                sourcePlanet = location.get().planet();
                sourceArea = location.get().areaIndex();
            } else if (!location.get().planet().equals(sourcePlanet) || location.get().areaIndex() != sourceArea) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
        }
        if (sourcePlanet.equals(choice.planet()) && sourceArea == choice.areaIndex()) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        PlanetDef destPlanetDef = catalog.planets().get(new PlanetDefId(choice.planet().name()));
        if (destPlanetDef == null || choice.areaIndex() < 0 || choice.areaIndex() >= destPlanetDef.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(choice.planet(), choice.areaIndex(), RuleId.REGR_BG_140));
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, player, choice.planet(), choice.areaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaOccupiedByEnemy(choice.planet(), choice.areaIndex(), RuleId.UNIT_BG_010));
        }
        int limit = destPlanetDef.unitLimitPerArea().get(choice.areaIndex());
        int occupied = ConstructionQuery.effectiveUnitCountInArea(state, catalog, player, choice.planet(), choice.areaIndex());
        int capacity = Math.max(0, limit - occupied);
        List<Event> events = new ArrayList<>();
        for (int i = 0; i < units.size(); i++) {
            UnitId unit = units.get(i);
            if (i < capacity) {
                events.add(new Event.UnitMoved(unit, choice.planet(), choice.areaIndex()));
            } else {
                events.add(new Event.UnitDestroyed(
                        player, unit, new UnitLossCause.CouldNotLeave(UnitLossCause.Obstacle.AREA_FULL)));
            }
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Base Construction/Brilliant Engineering) {@code resolution} must be a {@code
     * PurchaseBuildingOrModuleChoice} naming a building/module legal for {@code player} to buy next
     * ({@code BuildDecider.classifyBuildingPurchase}/{@code classifyModulePurchase}, reused
     * verbatim — the same {@code RuleId.BLG_BG_010}/{@code BLG_BG_040}/{@code MOD_BG_010} legality
     * an ordinary Build-order purchase needs). {@code effect.free()} forces the cost to zero rather
     * than claiming {@code BuildDecider.classifyPayment}'s own one-resource discount, so {@code
     * choice.payment()} must be empty either way it applies ({@code effect.free()} true, exact
     * match against zero) or the discount ({@code effect.free()} false, exact cost or one less).
     */
    private static Decider.DecideOutcome resolveGrantsBuildingOrModule(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.GrantsBuildingOrModule effect, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.PurchaseBuildingOrModuleChoice choice)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        Player buyer = state.players().get(player);
        return switch (choice.upgrade()) {
            case Command.PurchaseBuildingOrModule.Upgrade.Building building -> {
                BuildDecider.BuildingPurchaseLegality legality =
                        BuildDecider.classifyBuildingPurchase(state, catalog, buyer, building.id());
                if (legality instanceof BuildDecider.BuildingPurchaseLegality.Failed failed) {
                    yield new Decider.DecideOutcome.Refused(failed.rejection());
                }
                BuildingDef def = ((BuildDecider.BuildingPurchaseLegality.Ok) legality).def();
                Cost cost = effect.free() ? new Cost(0, 0) : def.cost();
                yield switch (BuildDecider.classifyPayment(state, catalog, player, choice.payment(), cost, !effect.free())) {
                    case BuildDecider.PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
                    case BuildDecider.PaymentResult.Ok ok -> new Decider.DecideOutcome.Decided(List.of(
                            new Event.BuildingGrantedByEventCard(
                                    player, card, building.id(), def.track(), def.level(), ok.payments(),
                                    ok.tokensSpent())));
                };
            }
            case Command.PurchaseBuildingOrModule.Upgrade.Module module -> {
                BuildDecider.ModulePurchaseLegality legality =
                        BuildDecider.classifyModulePurchase(state, catalog, buyer, module.id());
                if (legality instanceof BuildDecider.ModulePurchaseLegality.Failed failed) {
                    yield new Decider.DecideOutcome.Refused(failed.rejection());
                }
                ModuleDef def = ((BuildDecider.ModulePurchaseLegality.Ok) legality).def();
                Cost cost = effect.free() ? new Cost(0, 0) : def.cost();
                yield switch (BuildDecider.classifyPayment(state, catalog, player, choice.payment(), cost, !effect.free())) {
                    case BuildDecider.PaymentResult.Failed failed -> new Decider.DecideOutcome.Refused(failed.rejection());
                    case BuildDecider.PaymentResult.Ok ok -> new Decider.DecideOutcome.Decided(List.of(
                            new Event.ModuleGrantedByEventCard(
                                    player, card, module.id(), ok.payments(), ok.tokensSpent())));
                };
            }
        };
    }

    /**
     * (Technological Advance/Technological Breakthrough) {@code resolution} must be a
     * {@code PurchaseTechnologyChoice} naming a technology design {@code player} still has in his
     * {@code Player.technologyDeck} ({@code ResearchDecider.classifyTechnologyPurchase}, reused
     * verbatim). {@code effect.free()} forces the cost to zero, exactly {@link
     * #resolveGrantsBuildingOrModule}'s own shape. {@code choice.addOneToHand()} — {@code
     * RuleId.SPO_BG_110}'s own precedent — is legal only when the granted technology actually joins
     * the Combat deck; the lowest-index gained card moves to hand deterministically (no player
     * choice among fungible copies of the same design).
     */
    private static Decider.DecideOutcome resolveGrantsTechnology(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.GrantsTechnology effect, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.PurchaseTechnologyChoice choice)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        Player buyer = state.players().get(player);
        ResearchDecider.TechnologyPurchaseLegality legality =
                ResearchDecider.classifyTechnologyPurchase(catalog, buyer, choice.techName());
        if (legality instanceof ResearchDecider.TechnologyPurchaseLegality.Failed failed) {
            return new Decider.DecideOutcome.Refused(failed.rejection());
        }
        ResearchDecider.TechnologyPurchaseLegality.Ok ok = (ResearchDecider.TechnologyPurchaseLegality.Ok) legality;
        Cost cost = effect.free() ? new Cost(0, 0) : ok.cost();
        BuildDecider.PaymentResult paymentResult =
                BuildDecider.classifyPayment(state, catalog, player, choice.payment(), cost, !effect.free());
        if (paymentResult instanceof BuildDecider.PaymentResult.Failed failed) {
            return new Decider.DecideOutcome.Refused(failed.rejection());
        }
        BuildDecider.PaymentResult.Ok paymentOk = (BuildDecider.PaymentResult.Ok) paymentResult;
        PSet<CardId> gained = HashTreePSet.from(ok.matching());
        PSet<CardId> newTechnologyDeck = buyer.technologyDeck().minusAll(ok.matching());
        Event.TechnologyGrantedByEventCard granted = buildTechnologyGrantedEvent(
                state, buyer, player, card, choice.techName(), gained, newTechnologyDeck, ok.outcome(),
                paymentOk.payments(), paymentOk.tokensSpent());
        List<Event> events = new ArrayList<>();
        events.add(granted);
        if (choice.addOneToHand()) {
            if (granted.destination() != TechnologyDestination.COMBAT_DECK) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            CardId chosen = gained.stream().min(Comparator.comparingInt(CardId::index)).orElseThrow();
            PVector<CardId> newDrawPile = granted.combatCardDrawPile().minus(chosen);
            PSet<CardId> newHand = buyer.hand().plus(chosen);
            events.add(new Event.TechnologyCardMovedToHandByEventCard(player, card, chosen, newDrawPile, newHand));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * (Encrypted Data Chip/Xel'Naga Artifact, BW11, {@code RuleId.RES_BW_105}) {@code resolution}
     * must be a {@code ReceiveResourceTokensAndFreeTechnologyChoice} naming a token type exactly
     * when the card grants chosen tokens. The printed tokens always arrive ({@code
     * Event.ResourceTokensGranted}); the free purchase, if taken, buys {@code player}'s own race's
     * printed technology through the same {@code RuleId.RCH_BG_050} "still in your Technology deck"
     * legality and routing {@link #resolveGrantsTechnology} uses, with no payment at all. A race
     * the card names no technology for, or a technology already bought, refuses the purchase rather
     * than silently skipping it.
     */
    private static Decider.DecideOutcome resolveGrantsResourceTokensThenOffersFreeRaceTechnology(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.GrantsResourceTokensThenOffersFreeRaceTechnology effect, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.ReceiveResourceTokensAndFreeTechnologyChoice choice)
                || choice.chosenTokenType().isPresent() != (effect.tokensOfChosenType() > 0)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        Map<ResourceType, Integer> tokens = new LinkedHashMap<>(effect.tokens());
        choice.chosenTokenType().ifPresent(type -> tokens.merge(type, effect.tokensOfChosenType(), Integer::sum));
        List<Event> events = new ArrayList<>();
        events.add(new Event.ResourceTokensGranted(player, HashTreePMap.from(tokens)));
        if (choice.takeTechnology()) {
            Player buyer = state.players().get(player);
            String techName = effect.technologyByRace().get(buyer.faction().race());
            if (techName == null) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            ResearchDecider.TechnologyPurchaseLegality legality =
                    ResearchDecider.classifyTechnologyPurchase(catalog, buyer, techName);
            if (legality instanceof ResearchDecider.TechnologyPurchaseLegality.Failed failed) {
                return new Decider.DecideOutcome.Refused(failed.rejection());
            }
            ResearchDecider.TechnologyPurchaseLegality.Ok ok = (ResearchDecider.TechnologyPurchaseLegality.Ok) legality;
            PSet<CardId> gained = HashTreePSet.from(ok.matching());
            events.add(buildTechnologyGrantedEvent(
                    state, buyer, player, card, techName, gained, buyer.technologyDeck().minusAll(ok.matching()),
                    ok.outcome(), Map.of(), Map.of()));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /** See {@code ResearchDecider#buildPurchaseEvent} — identical routing, minus the {@code OrderId} an Event-card-funded purchase never has. */
    private static Event.TechnologyGrantedByEventCard buildTechnologyGrantedEvent(
            GameState state, Player player, PlayerId playerId, EventCardId card, String techName, PSet<CardId> gained,
            PSet<CardId> newTechnologyDeck, TechnologyOutcome outcome, Map<ResourceCardId, CardPayment> payments,
            Map<ResourceType, Integer> tokensSpent) {
        if (outcome instanceof TechnologyOutcome.PermanentPlayAreaEffect) {
            PSet<CardId> newPlayArea = player.playAreaTechnologies().plusAll(gained);
            return new Event.TechnologyGrantedByEventCard(
                    playerId, card, techName, gained, TechnologyDestination.PLAY_AREA, newTechnologyDeck,
                    player.combatCardDrawPile(), player.discardPile(), newPlayArea, payments, tokensSpent,
                    state.rng());
        }
        List<CardId> combined = new ArrayList<>(player.combatCardDrawPile());
        combined.addAll(player.discardPile());
        combined.addAll(gained);
        BattleDecider.Shuffled<CardId> shuffled = BattleDecider.shuffle(state.rng(), combined);
        return new Event.TechnologyGrantedByEventCard(
                playerId, card, techName, gained, TechnologyDestination.COMBAT_DECK, newTechnologyDeck,
                TreePVector.from(shuffled.items()), HashTreePSet.empty(), player.playAreaTechnologies(), payments,
                tokensSpent, shuffled.next());
    }

    /** (Scouting Party/Air Support/Reinforcements/Flagship) {@code resolution} must be a {@code GainUnitsChoice} naming one of {@code options}. */
    private static Decider.DecideOutcome resolveGainUnits(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            PVector<UnitGiftOption> options, EventCardResolution resolution) {
        if (!(resolution instanceof EventCardResolution.GainUnitsChoice choice)
                || choice.optionIndex() < 0 || choice.optionIndex() >= options.size()) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        return grantUnits(state, catalog, player, card, options.get(choice.optionIndex()), choice);
    }

    /**
     * (Invasion Preparation) {@code resolution} is either a {@code GainUnitsChoice} against {@code
     * effect.unitOptions()} (exactly {@link #resolveGainUnits}'s own shape) or a {@code
     * GainTransportsChoice} against {@code effect.transportRouteCount()}.
     */
    private static Decider.DecideOutcome resolveGainUnitsOrTransports(
            GameState state, Catalog catalog, PlayerId player, EventCardId card,
            EventCardEffect.GainUnitsOrTransports effect, EventCardResolution resolution) {
        if (resolution instanceof EventCardResolution.GainUnitsChoice choice) {
            if (choice.optionIndex() < 0 || choice.optionIndex() >= effect.unitOptions().size()) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            return grantUnits(state, catalog, player, card,
                    effect.unitOptions().get(choice.optionIndex()), choice);
        }
        if (resolution instanceof EventCardResolution.GainTransportsChoice transportsChoice) {
            return grantTransports(state, catalog, player, card, effect.transportRouteCount(), transportsChoice.routes());
        }
        return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
    }

    /**
     * {@code RuleId.REGR_BG_140}: a unit-gift card's printed "OR" branches are one per race (never
     * mixed within a branch), disambiguating the same effect for whichever race executes the card —
     * not a strategic choice among races. {@code option} must be the branch matching the acting
     * player's own race, the same "no cross-race component" bar {@code BuildDecider
     * .classifyBuildingPurchase}/{@code classifyModulePurchase} enforce for purchases
     * ({@code Rejection.WrongRaceUpgrade}, reused verbatim here). Then, {@code RuleId.UNIT_BG_010}:
     * {@code planet}/{@code areaIndex} must be friendly-or-empty and have room for every unit
     * {@code option} grants — the same area-limit check {@code BuildDecider.decideBuildUnit} runs
     * for an ordinary construction, since a gifted unit is not exempt from it. Where room or figures
     * are short, {@code choice.destroyed()} supplies them ({@code RuleId.UNIT_BG_090}).
     */
    private static Decider.DecideOutcome grantUnits(
            GameState state, Catalog catalog, PlayerId player, EventCardId card, UnitGiftOption option,
            EventCardResolution.GainUnitsChoice choice) {
        PlanetId planet = choice.planet();
        int areaIndex = choice.areaIndex();
        Race playerRace = state.players().get(player).faction().race();
        // race/type never differ under broodWarUnitOverlays() (SET-BW-008) — base entries are correct
        // throughout this method.
        for (UnitGift gift : option.units()) {
            Race giftRace = catalog.units().get(gift.unit()).race();
            if (giftRace != playerRace) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.WrongRaceUpgrade(giftRace, playerRace, RuleId.REGR_BG_140));
            }
        }
        if (!ConstructionQuery.isFriendlyOrEmptyArea(state, player, planet, areaIndex)) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaOccupiedByEnemy(planet, areaIndex, RuleId.UNIT_BG_010));
        }
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));
        AreaDef area = planetDef.areas().get(areaIndex);
        for (UnitGift gift : option.units()) {
            UnitType type = catalog.units().get(gift.unit()).type();
            if (!AreaRestrictionQuery.permitsUnit(area, type)) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.AreaRestrictsUnitType(planet, areaIndex, RuleId.UNIT_BW_015));
            }
        }
        PSet<UnitId> destroyed = choice.destroyed();
        if (!UnitGiftQuery.hasRoom(state, catalog, player, option, planet, areaIndex, destroyed)) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaUnitLimitExceeded(
                    planet, areaIndex, planetDef.unitLimitPerArea().get(areaIndex), RuleId.UNIT_BG_010));
        }
        Optional<UnitDefId> lacking = UnitGiftQuery.typeWithoutFigures(state, catalog, player, option, destroyed);
        if (lacking.isPresent()) {
            return new Decider.DecideOutcome.Refused(new Rejection.UnitComponentLimitExceeded(lacking.get(),
                    ComponentLimitQuery.unitComponentLimit(state, catalog, player, lacking.get()), RuleId.UNIT_BG_050));
        }
        if (!UnitGiftQuery.mayDestroy(state, catalog, player, option, planet, areaIndex, destroyed)) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.UNIT_BG_090));
        }
        List<Event> events = new ArrayList<>();
        destroyed.stream().sorted(Comparator.comparing((UnitId id) -> id.type().key()).thenComparingInt(UnitId::index))
                .forEach(id -> events.add(new Event.UnitDestroyed(
                        player, id, new UnitLossCause.GivenUp(true))));
        events.add(new Event.UnitsGrantedByEventCard(
                player, card, HashTreePSet.from(mintUnitIds(state, player, option)), planet, areaIndex));
        return new Decider.DecideOutcome.Decided(events);
    }

    /** The next unused per-owner-and-type index for each freshly-minted unit {@code option} grants
     * — see {@code BuildDecider#nextUnitIndex} for why this is max-live + 1, not a live count. */
    private static List<UnitId> mintUnitIds(GameState state, PlayerId player, UnitGiftOption option) {
        List<UnitId> minted = new ArrayList<>();
        Map<UnitDefId, Integer> mintedSoFar = new HashMap<>();
        for (UnitGift gift : option.units()) {
            int base = nextUnitIndex(state, player, gift.unit()) + mintedSoFar.getOrDefault(gift.unit(), 0);
            for (int i = 0; i < gift.count(); i++) {
                minted.add(new UnitId(player, gift.unit(), base + i));
            }
            mintedSoFar.merge(gift.unit(), gift.count(), Integer::sum);
        }
        return minted;
    }

    private static int nextUnitIndex(GameState state, PlayerId owner, UnitDefId type) {
        return state.units().keySet().stream()
                .filter(id -> id.owner().equals(owner) && id.type().equals(type))
                .mapToInt(UnitId::index)
                .max().orElse(-1) + 1;
    }

    /**
     * {@code RuleId.BLD_BG_100}: {@code routes} must number exactly {@code requiredCount}, each
     * naming a real route on which {@code player} doesn't already have a transport of his own — the
     * same "at most one transport per route" limit an ordinary Build order's own transport
     * construction enforces, reused verbatim since this gift isn't exempt from it either. {@code
     * RuleId.UNIT_BG_050}: also refused if the gift would push {@code player}'s transport count
     * past his race's printed component count — this resolution is itself a player-issued command,
     * so a hard refusal is unambiguous.
     */
    private static Decider.DecideOutcome grantTransports(
            GameState state, Catalog catalog, PlayerId player, EventCardId card, int requiredCount,
            PSet<RouteId> routes) {
        if (routes.size() != requiredCount) {
            return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
        }
        for (RouteId route : routes) {
            if (!state.routes().containsKey(route)) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140));
            }
            if (ConstructionQuery.hasOwnTransportOnRoute(state, player, route)) {
                return new Decider.DecideOutcome.Refused(new Rejection.TransportAlreadyOnRoute(route, RuleId.BLD_BG_100));
            }
        }
        Player transportPlayer = state.players().get(player);
        int transportLimit = ComponentLimitQuery.transportComponentLimit(state, catalog, transportPlayer);
        if (ComponentLimitQuery.transportsInPlay(state, player) + requiredCount > transportLimit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.TransportComponentLimitExceeded(transportLimit, RuleId.UNIT_BG_050));
        }
        List<RouteId> sortedRoutes = routes.stream().sorted(Comparator.comparingInt(RouteId::index)).toList();
        Map<TransportId, RouteId> transportRoutes = new LinkedHashMap<>();
        int nextIndex = nextTransportIndex(state, player);
        for (int i = 0; i < sortedRoutes.size(); i++) {
            transportRoutes.put(new TransportId(player, nextIndex + i), sortedRoutes.get(i));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.TransportsGrantedByEventCard(player, card, transportRoutes)));
    }

    private static int nextTransportIndex(GameState state, PlayerId owner) {
        return state.transports().keySet().stream()
                .filter(id -> id.owner().equals(owner))
                .mapToInt(TransportId::index)
                .max().orElse(-1) + 1;
    }

    /**
     * (Preemptive Action) The seating-order roster of players holding an active Preemptive
     * Action card the instant the Planning Phase opens — {@code Event.PlanningPhaseBegan}'s own
     * construction sites install this verbatim, mirroring {@link #strategyChoiceRoster} exactly.
     */
    static List<PlayerId> preemptiveActionRoster(GameState state, Catalog catalog) {
        return planningPhaseGrantRoster(state, catalog, EventCardEffect.GrantsBonusOrderAtPlanningPhaseOpen.class);
    }

    /**
     * (Unexpected Action) The seating-order roster of players holding an active Unexpected
     * Action card — checked by {@code PlanningDecider.decidePlaceOrder} the instant {@code
     * Frame.PlanningFrame#pending} empties out, mirroring {@link #preemptiveActionRoster} exactly
     * for the Planning-phase-<em>close</em> grant instead.
     */
    static List<PlayerId> unexpectedActionRoster(GameState state, Catalog catalog) {
        return planningPhaseGrantRoster(state, catalog, EventCardEffect.GrantsBonusOrderAtPlanningPhaseClose.class);
    }

    private static List<PlayerId> planningPhaseGrantRoster(
            GameState state, Catalog catalog, Class<? extends EventCardEffect> effectType) {
        List<PlayerId> roster = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            Player player = state.players().get(playerId);
            if (player == null || player.eliminated()) {
                continue;
            }
            if (EventCardTurnQuery.heldInPlayAreaCardWithEffect(state, catalog, playerId, effectType).isPresent()) {
                roster.add(playerId);
            }
        }
        return roster;
    }

    /**
     * (Preemptive Action) {@code command.player()} — still on the open {@code
     * Frame.PlanningFrame.pendingPreemptiveActionChoices} roster, holding {@code command.card()} as
     * his active Preemptive Action card — discards it to place a bonus order, subject to every
     * ordinary placement rule ({@code PlanningDecider.placementLegality}) but outside {@code
     * Frame.PlanningFrame#pending}'s own schedule.
     */
    static Decider.DecideOutcome decideUsePreemptiveAction(
            GameState state, Catalog catalog, Command.UsePreemptiveAction command) {
        Optional<Rejection> precondition = planningRosterPrecondition(
                state, command.player(), Frame.PlanningFrame::pendingPreemptiveActionChoices);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        if (inPlayAreaEffectOfType(state, catalog, command.player(), command.card(),
                EventCardEffect.GrantsBonusOrderAtPlanningPhaseOpen.class).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongEventCardEffectCommand(command.card(), RuleId.PLAN_BG_010));
        }
        Optional<Rejection> legality = PlanningDecider.placementLegality(
                state, catalog, command.player(), command.type(), command.special(), command.planet());
        if (legality.isPresent()) {
            return new Decider.DecideOutcome.Refused(legality.get());
        }
        OrderId order = PlanningDecider.nextOrderId(state, command.player(), command.type(), command.special());
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.PreemptiveActionUsed(command.player(), command.card(), order, command.planet())));
    }

    /**
     * {@code command.player()} — still on the open {@code
     * Frame.PlanningFrame.pendingPreemptiveActionChoices} roster — declines his own active
     * Preemptive Action card's choice; state is otherwise unchanged beyond removing him from the
     * roster.
     */
    static Decider.DecideOutcome decideDeclinePreemptiveAction(
            GameState state, Command.DeclinePreemptiveAction command) {
        Optional<Rejection> precondition = planningRosterPrecondition(
                state, command.player(), Frame.PlanningFrame::pendingPreemptiveActionChoices);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.PreemptiveActionDeclined(command.player())));
    }

    /**
     * (Unexpected Action) Mirrors {@link #decideUsePreemptiveAction} for the Planning-phase-
     * close grant; additionally opens {@code Event.ExecutionPhaseBegan} in the same command
     * whenever this was the roster's last entry ({@link #closePlanningPhaseIfReady}).
     */
    static Decider.DecideOutcome decideUseUnexpectedAction(
            GameState state, Catalog catalog, Command.UseUnexpectedAction command) {
        Optional<Rejection> precondition = planningRosterPrecondition(
                state, command.player(), Frame.PlanningFrame::pendingUnexpectedActionChoices);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        if (inPlayAreaEffectOfType(state, catalog, command.player(), command.card(),
                EventCardEffect.GrantsBonusOrderAtPlanningPhaseClose.class).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongEventCardEffectCommand(command.card(), RuleId.PLAN_BG_010));
        }
        Optional<Rejection> legality = PlanningDecider.placementLegality(
                state, catalog, command.player(), command.type(), command.special(), command.planet());
        if (legality.isPresent()) {
            return new Decider.DecideOutcome.Refused(legality.get());
        }
        OrderId order = PlanningDecider.nextOrderId(state, command.player(), command.type(), command.special());
        List<Event> events = new ArrayList<>();
        events.add(new Event.UnexpectedActionUsed(command.player(), command.card(), order, command.planet()));
        events.addAll(closePlanningPhaseIfReady(state, catalog, command.player()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * Mirrors {@link #decideDeclinePreemptiveAction} for the Planning-phase-close roster;
     * likewise followed by {@code Event.ExecutionPhaseBegan} if this was the roster's last entry.
     */
    static Decider.DecideOutcome decideDeclineUnexpectedAction(
            GameState state, Catalog catalog, Command.DeclineUnexpectedAction command) {
        Optional<Rejection> precondition = planningRosterPrecondition(
                state, command.player(), Frame.PlanningFrame::pendingUnexpectedActionChoices);
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.UnexpectedActionDeclined(command.player()));
        events.addAll(closePlanningPhaseIfReady(state, catalog, command.player()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.RND_BG_020}: whether resolving {@code player}'s own Unexpected Action choice
     * just emptied {@code Frame.PlanningFrame.pendingUnexpectedActionChoices} — if so, the
     * Planning Phase moves on to its last end-of-phase step in this same command ({@code
     * PlanningDecider.orderStackRotationOrExecution}: Khala Devotee's rotation roster if anyone
     * holds it, else the Execution Phase), mirroring {@code PlanningDecider.decidePlaceOrder}'s
     * own no-holders-at-all case.
     */
    private static List<Event> closePlanningPhaseIfReady(GameState state, Catalog catalog, PlayerId player) {
        Frame.PlanningFrame frame = (Frame.PlanningFrame) state.flow().stack().get(0);
        if (frame.pendingUnexpectedActionChoices().minus(player).isEmpty()) {
            return PlanningDecider.orderStackRotationOrExecution(state, catalog);
        }
        return List.of();
    }

    /**
     * (Double Time) {@code command.player()} — {@code Frame.ExecutionFrame.current}, with
     * {@code command.order()} currently revealed for him — discards {@code command.card()}, his own
     * active Double Time card, moving every worker currently on one of his Resource cards back to
     * his Worker Pool.
     */
    static Decider.DecideOutcome decideUseDoubleTime(GameState state, Catalog catalog, Command.UseDoubleTime command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.ExecutionFrame executionFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.RND_BG_040));
        }
        if (!executionFrame.current().equals(command.player())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(executionFrame.current(), command.player(), RuleId.EXEC_BG_010));
        }
        if (!executionFrame.revealed().equals(Optional.of(command.order()))) {
            return new Decider.DecideOutcome.Refused(new Rejection.OrderNotRevealed(command.order(), RuleId.EXEC_BG_030));
        }
        if (inPlayAreaEffectOfType(state, catalog, command.player(), command.card(),
                EventCardEffect.AllowsWorkersRecalledBeforeOrderExecution.class).isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongEventCardEffectCommand(command.card(), RuleId.EXEC_BG_030));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.DoubleTimeUsed(command.player(), command.card(), command.order())));
    }

    /**
     * The shared precondition {@code Command.UsePreemptiveAction}/{@code DeclinePreemptiveAction}/
     * {@code UseUnexpectedAction}/{@code DeclineUnexpectedAction} all need: a {@code
     * Frame.PlanningFrame} must be open, and {@code player} must still be on whichever of its two
     * rosters {@code rosterOf} names.
     */
    private static Optional<Rejection> planningRosterPrecondition(
            GameState state, PlayerId player, java.util.function.Function<Frame.PlanningFrame, PSet<PlayerId>> rosterOf) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.PlanningFrame planningFrame)) {
            return Optional.of(new Rejection.WrongPhase(RuleId.RND_BG_030));
        }
        if (!rosterOf.apply(planningFrame).contains(player)) {
            return Optional.of(new Rejection.NoPlanningPhaseChoiceOwed(RuleId.PLAN_BG_010));
        }
        return Optional.empty();
    }

    /**
     * {@code card} is one of {@code player}'s own currently {@code EventCardLocation.InPlayArea}
     * cards and carries an {@code EventCardEffect} of exactly {@code effectType} — the broader,
     * non-Strategy-scoped sibling of {@link #activeEffectOfType} that Preemptive Action/Unexpected
     * Action/Double Time's own single-card grants need.
     */
    static <T extends EventCardEffect> Optional<T> inPlayAreaEffectOfType(
            GameState state, Catalog catalog, PlayerId player, EventCardId card, Class<T> effectType) {
        EventCard eventCard = state.eventCards().get(card);
        if (eventCard == null || !(eventCard.location() instanceof EventCardLocation.InPlayArea inPlayArea)
                || !inPlayArea.player().equals(player)) {
            return Optional.empty();
        }
        return catalog.eventCards().get(card).effects().stream()
                .filter(effectType::isInstance)
                .map(effectType::cast)
                .findFirst();
    }
}
