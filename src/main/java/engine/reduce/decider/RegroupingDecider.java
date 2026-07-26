package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.EventCardEffect;
import engine.catalog.EventCardKind;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.query.EventCardTurnQuery;
import engine.query.RegroupingQuery;
import engine.query.RegroupingQuery.RoutePlanets;
import engine.query.RoundQuery;
import engine.query.WinQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.Base;
import engine.state.CardId;
import engine.state.EventCard;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Flow;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Transport;
import engine.state.VictoryKind;
import engine.state.WorkerPool;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Regrouping-Phase rule evaluation ({@code REGR-BG-*}): Steps 1–4's automatic destroy/lose/gain/
 * retrieve cascade (M5.3), Steps 5–7's conquest-point/Normal-Victory/Special-Victory-stub cascade
 * (M5.4) — the first real use of docs/architecture.md §3.1's predicted cascade seam applied to a
 * fixed step *sequence* rather than {@code Decider.resolveObstruction}'s own repeated single check
 * — Step 8's private reveal cascade and its command-driven "play or decline" turn cycle (M5.5),
 * and Step 9's hand-limit assessment/discard cycle plus Step 10's round-closing first-player pass
 * (M5.6, {@link #resolveStepConclusions}) — the continuation {@code Decider}'s cascade seam folds
 * in once Step 8 (and then Step 9) genuinely has nothing left pending, closing the round loop
 * {@link #resolveSteps1Through7} itself falls straight through to when nobody drew any Event card
 * at all this round. See {@code engine.reduce.applier.RegroupingApplier} for the mechanical fold
 * these events install.
 */
final class RegroupingDecider {

    private RegroupingDecider() {
    }

    /**
     * Folds Steps 1–7 ({@code RuleId.REGR_BG_020}…{@code RuleId.REGR_BG_130}, {@code
     * RuleId.WIN_BG_010}…{@code RuleId.WIN_BG_110}) against a local scratch copy of {@code opened}
     * — the state the instant {@code Frame.RegroupingFrame} opens at its first step — the same
     * local-fold-and-recheck shape {@code Decider.resolveObstruction} (M4.7) established, applied
     * to a fixed sequence of steps instead of a repeated check. Each step's predicates are
     * evaluated against whatever state the step before it left (Step 1's transport check needs
     * post-base-destruction state; Step 6's victory check needs the post-Step-5 conquest-point
     * total). Returns every event in order, including the {@code Event.RegroupingStepAdvanced}
     * markers between steps. If Step 6 fires Normal Victory, the returned list ends with {@code
     * Event.GameEnded} and stops there — there is no longer a {@code Frame.RegroupingFrame} left
     * to advance. Otherwise it lands the frame on {@code RegroupingStep.PLAY_EVENT_CARDS} and
     * immediately folds in Step 8's own opening act ({@code RuleId.REGR_BG_140}'s "simultaneously
     * and secretly read"): one {@code Event.EventCardsRevealedToOwner} per player (seating order)
     * who currently holds at least one {@code EventCardLocation.DrawnUnread} card, skipped
     * entirely for a player with nothing drawn this round (the same no-op skip {@code
     * retrieveWorkers} already establishes). Nothing beyond that opening act is folded here — the
     * rest of Step 8 is a command-driven turn cycle ({@link #decidePlayEventCard}/{@link
     * #decideDeclineEventCards}), not part of this automatic cascade.
     */
    static List<Event> resolveSteps1Through7(GameState opened, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        GameState state = opened;

        List<Event> step1 = destroyBasesAndTransports(state);
        events.addAll(step1);
        state = Applier.applyAll(state, step1);

        // RuleId.WIN_BG_090/RuleId.WIN_BG_080: Step 1's destruction is the one place inside this
        // cascade a player's last base/unit can disappear, so elimination is checked immediately —
        // before Step 6 ever reads Player.eliminated — via the same Decider.resolveEliminationAgainst
        // seam Decider.decide itself folds after every command's own events (M5.7).
        List<Event> step1Elimination = Decider.resolveEliminationAgainst(opened, state);
        events.addAll(step1Elimination);
        state = Applier.applyAll(state, step1Elimination);
        if (!step1Elimination.isEmpty()
                && step1Elimination.get(step1Elimination.size() - 1) instanceof Event.GameEnded) {
            return events;
        }

        Event advanceToStep2 = new Event.RegroupingStepAdvanced(RegroupingStep.LOSE_RESOURCE_CARDS);
        events.add(advanceToStep2);
        state = Applier.apply(state, advanceToStep2);

        List<Event> step2 = loseResourceCards(state);
        events.addAll(step2);
        state = Applier.applyAll(state, step2);

        Event advanceToStep3 = new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_RESOURCE_CARDS);
        events.add(advanceToStep3);
        state = Applier.apply(state, advanceToStep3);

        List<Event> step3 = gainResourceCards(state, catalog);
        events.addAll(step3);
        state = Applier.applyAll(state, step3);

        Event advanceToStep4 = new Event.RegroupingStepAdvanced(RegroupingStep.RETRIEVE_WORKERS);
        events.add(advanceToStep4);
        state = Applier.apply(state, advanceToStep4);

        List<Event> step4 = retrieveWorkers(state);
        events.addAll(step4);
        state = Applier.applyAll(state, step4);

        Event advanceToStep5 = new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS);
        events.add(advanceToStep5);
        state = Applier.apply(state, advanceToStep5);

        List<Event> step5 = gainConquestPoints(state, catalog);
        events.addAll(step5);
        state = Applier.applyAll(state, step5);

        Event advanceToStep6 = new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY);
        events.add(advanceToStep6);
        state = Applier.apply(state, advanceToStep6);

        Optional<Event.GameEnded> normalVictory = checkNormalVictory(state, catalog);
        if (normalVictory.isPresent()) {
            events.add(normalVictory.get());
            return events;
        }

        Event advanceToStep7 = new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY);
        events.add(advanceToStep7);
        state = Applier.apply(state, advanceToStep7);

        Optional<Event.GameEnded> specialVictory = checkSpecialVictory(state, catalog);
        if (specialVictory.isPresent()) {
            events.add(specialVictory.get());
            return events;
        }

        events.add(new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS));

        List<Event> reveals = revealDrawnEventCardsToOwners(state);
        events.addAll(reveals);

        return events;
    }

    /**
     * Step 8 opens ({@code RuleId.REGR_BG_140}'s "simultaneously and secretly read"): one {@code
     * Event.EventCardsRevealedToOwner} per player (seating order from {@code Flow.firstPlayer}) who
     * currently holds at least one {@code EventCardLocation.DrawnUnread} card — skipped entirely
     * for a player with nothing drawn this round. An eliminated player ({@code RuleId.WIN_BG_100}:
     * "may not play Event cards") never gets his own cards revealed at all — they're force-
     * discarded unexecuted instead ({@code Event.EventCardsDiscardedUnexecuted}, the same shape a
     * live player's leftover cards get at the close of his own Step 8 turn), so he can never
     * surface as {@code EventCardTurnQuery.currentPlayer} and be offered one.
     */
    private static List<Event> revealDrawnEventCardsToOwners(GameState state) {
        List<Event> events = new ArrayList<>();
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            List<EventCardId> drawn = state.eventCards().values().stream()
                    .filter(card -> card.location() instanceof EventCardLocation.DrawnUnread drawnUnread
                            && drawnUnread.player().equals(player))
                    .map(EventCard::id)
                    .sorted(Comparator.comparingInt(EventCardId::index))
                    .toList();
            if (drawn.isEmpty()) {
                continue;
            }
            if (state.players().get(player).eliminated()) {
                events.add(new Event.EventCardsDiscardedUnexecuted(player, HashTreePSet.from(drawn)));
            } else {
                events.add(new Event.EventCardsRevealedToOwner(player, HashTreePSet.from(drawn)));
            }
        }
        return events;
    }

    /**
     * (M11.2, Finding 3) The seating-order roster of players holding an active Industrial/
     * Progressive/Specialized Strategy card the instant the Regrouping Phase opens — {@code
     * Event.RegroupingPhaseBegan.pendingStrategyChoices} installs this verbatim, ahead of Steps
     * 1–7. An eliminated player ({@code RuleId.WIN_BG_100}) is skipped, the same treatment {@link
     * #revealDrawnEventCardsToOwners} gives.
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
     * (M11.2, Industrial Strategy) {@code command.player()} — still on the open {@code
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
        var payments = ((BuildDecider.PaymentResult.Ok) paymentResult).payments();
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.IndustrialStrategyUsed(command.player(), command.card(), payments),
                new Event.ConquestPointsGained(command.player(), effect.get().conquestPoints()),
                new Event.StrategyChoiceResolved(command.player())));
    }

    /**
     * (M11.2, Progressive Strategy) {@code command.player()} — still on the open {@code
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
        EventCardId drawn = state.eventDeck().get(0);
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.EventCardDrawn(command.player(), drawn),
                new Event.StrategyChoiceResolved(command.player())));
    }

    /**
     * (M11.2, Specialized Strategy) {@code command.player()} — still on the open {@code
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
     * (M11.2) {@code command.player()} — still on the open {@code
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
     * {@code Decider}'s cascade seam calls this after every command, once its own events (and any
     * {@code resolveObstruction}/Steps-1-through-7 cascade) have already folded — a cheap no-op
     * unless the resulting state is genuinely at rest at exactly one of two junctures. First: Step
     * 8 concluded ({@code EventCardTurnQuery.currentPlayer} empty — either everyone's turn there
     * has run out, or nobody drew any Event card at all this round, the case {@link
     * #resolveSteps1Through7} itself falls into immediately) — advances to {@code
     * RegroupingStep.DISCARD_COMBAT_CARDS} and folds in Step 9's opening hand-limit assessment
     * ({@code RuleId.REGR_BG_180}). Second (checked against whatever state the first branch just
     * produced, so a Step-9-roster-already-empty result falls through to it in the same call): Step
     * 9 concluded ({@code Frame.RegroupingFrame.owesDiscard} empty — either nobody's hand exceeded
     * their limit, or the last {@code Command.DiscardCombatCards} just satisfied the final player
     * on the roster) — folds in Step 10's first-player pass and the next round's {@code
     * Event.PlanningPhaseBegan} ({@code RuleId.REGR_BG_190}). Mirrors {@code
     * Decider.resolveObstruction}'s own "checked once, cheap no-op otherwise" seam philosophy.
     */
    static List<Event> resolveStepConclusions(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        GameState current = state;

        PVector<Frame> stack = current.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame frame)) {
            return events;
        }

        if (frame.step() == RegroupingStep.PLAY_EVENT_CARDS
                && EventCardTurnQuery.currentPlayer(current).isEmpty()) {
            Event advanceToStep9 = new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS);
            events.add(advanceToStep9);
            current = Applier.apply(current, advanceToStep9);

            List<Event> assessed = assessHandLimits(current, catalog);
            events.addAll(assessed);
            current = Applier.applyAll(current, assessed);
        }

        PVector<Frame> stackAfterStep8 = current.flow().stack();
        if (!stackAfterStep8.isEmpty()
                && stackAfterStep8.get(0) instanceof Frame.RegroupingFrame frameAtStep9
                && frameAtStep9.step() == RegroupingStep.DISCARD_COMBAT_CARDS
                && frameAtStep9.owesDiscard().isEmpty()) {
            events.addAll(resolveStep10(current, catalog));
        }

        return events;
    }

    /**
     * Step 9 opens ({@code RuleId.REGR_BG_180}): every player (seating order) whose Combat-card
     * hand exceeds his faction's hand limit ({@code Catalog.combatCardHandLimit}, keyed by {@code
     * Faction.race()}) is added to the fresh {@code Frame.RegroupingFrame.owesDiscard} roster —
     * skipped entirely for a player with an empty hand (never over any limit), the same no-op-skip
     * precedent {@link #retrieveWorkers} already establishes; this also sidesteps a {@code
     * Player.faction()} lookup a player with nothing to check never needs. An eliminated player
     * ({@code RuleId.WIN_BG_100}) is never added either, regardless of hand size — he may not
     * otherwise affect the game, and forcing a discard command from him would be exactly that.
     */
    private static List<Event> assessHandLimits(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            Player player = state.players().get(playerId);
            if (player.hand().isEmpty() || player.eliminated()) {
                continue;
            }
            int limit = EventCardTurnQuery.combatCardHandLimit(state, catalog, playerId);
            if (player.hand().size() > limit) {
                events.add(new Event.HandLimitExceeded(playerId));
            }
        }
        return events;
    }

    /**
     * Step 10 ({@code RuleId.REGR_BG_190}): the first player token passes to whoever follows the
     * current {@code Flow.firstPlayer} in {@code Flow.turnOrder}, and the next round's Planning
     * Phase opens in the same beat ({@code RuleId.PLAN_BG_010}/{@code RuleId.RND_BG_020}) — {@code
     * decide} computes both the next first player and the fresh round's full placement schedule
     * ({@code RoundQuery.seatingOrder}, rotated to the new first player, cycled {@code
     * Catalog.ordersPerRound} times), so {@code Applier} only ever installs them, closing the
     * standing gap {@code docs/implementation-plan.md}'s M5 entry flagged. An eliminated player
     * ({@code RuleId.WIN_BG_100}: "may not place orders") is filtered out of the schedule here —
     * {@code RoundQuery.seatingOrder} itself stays a plain index rotation with no rule evaluation
     * of its own (safe for {@code Applier} to call too), so the filter belongs here, in {@code
     * decide}, not there.
     */
    private static List<Event> resolveStep10(GameState state, Catalog catalog) {
        Flow flow = state.flow();
        PVector<PlayerId> turnOrder = flow.turnOrder();
        int currentIndex = turnOrder.indexOf(flow.firstPlayer());
        PlayerId next = turnOrder.get((currentIndex + 1) % turnOrder.size());

        Event.FirstPlayerPassed passed = new Event.FirstPlayerPassed(next);
        GameState afterPass = Applier.apply(state, passed);
        PVector<PlayerId> activeSeatingOrder = TreePVector.from(RoundQuery.seatingOrder(afterPass).stream()
                .filter(playerId -> !afterPass.players().get(playerId).eliminated())
                .toList());
        PVector<PlayerId> pending =
                RoundQuery.fullPlacementSchedule(activeSeatingOrder, catalog.ordersPerRound());
        Event.PlanningPhaseBegan began = new Event.PlanningPhaseBegan(next, pending);

        return List.of(passed, began);
    }

    /**
     * {@code Command.DiscardCombatCards} ({@code RuleId.REGR_BG_180}): {@code command.player()} —
     * still on the open {@code Frame.RegroupingFrame.owesDiscard} roster — discards {@code
     * command.cards()} (a subset of his current hand) to his discard pile. {@code decide} checks
     * his resulting hand size against his faction's limit right here (a rule evaluation, never
     * {@code Applier}'s job) and emits {@code Event.HandLimitSatisfied} alongside the discard
     * whenever that brings him back to it — he may otherwise still owe a further command.
     */
    static Decider.DecideOutcome decideDiscardCombatCards(GameState state, Catalog catalog, Command.DiscardCombatCards command) {
        Optional<Rejection> precondition = step9Precondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        Player player = state.players().get(command.player());
        for (CardId card : command.cards()) {
            if (!player.hand().contains(card)) {
                return new Decider.DecideOutcome.Refused(new Rejection.CardNotInHand(card, RuleId.REGR_BG_180));
            }
        }

        List<Event> events = new ArrayList<>();
        if (!command.cards().isEmpty()) {
            events.add(new Event.CombatCardsDiscarded(command.player(), HashTreePSet.from(command.cards())));
        }

        int newHandSize = player.hand().size() - command.cards().size();
        int limit = EventCardTurnQuery.combatCardHandLimit(state, catalog, command.player());
        if (newHandSize <= limit) {
            events.add(new Event.HandLimitSatisfied(command.player()));
        }

        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * The shared precondition {@code Command.DiscardCombatCards} needs: a {@code
     * Frame.RegroupingFrame} at {@code RegroupingStep.DISCARD_COMBAT_CARDS} must be open ({@code
     * Rejection.WrongPhase}, {@code RuleId.RND_BG_050}), and {@code player} must still be on its
     * {@code owesDiscard} roster ({@code Rejection.NoDiscardOwed} otherwise — either his hand was
     * never over his limit this round, or an earlier command already brought it back within it).
     */
    private static Optional<Rejection> step9Precondition(GameState state, PlayerId player) {
        var stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame regroupingFrame)
                || regroupingFrame.step() != RegroupingStep.DISCARD_COMBAT_CARDS) {
            return Optional.of(new Rejection.WrongPhase(RuleId.RND_BG_050));
        }
        if (!regroupingFrame.owesDiscard().contains(player)) {
            return Optional.of(new Rejection.NoDiscardOwed(RuleId.REGR_BG_180));
        }
        return Optional.empty();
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
     * EventCardTurnQuery.eventCardExecutionLimit} (M11.2, Versatile Strategy: 2 instead of 1).
     * Whichever of his held cards aren't executed here are force-discarded unexecuted, closing out
     * his turn. Every resolved "The End Draws Near" card ({@code RuleId.REGR_BG_170}) — mandatory
     * or an ordinary-case card — moves to the common play area, so {@code RuleId.WIN_BG_070} is
     * checked whenever one was executed either way. Executing a Strategy card ({@code
     * RuleId.REGR_BG_145}, M11.2) while a <em>different</em> Strategy card already sits in {@code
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
        } else {
            int limit = EventCardTurnQuery.eventCardExecutionLimit(state, catalog, player);
            if (toExecute.isEmpty() || toExecute.size() > limit
                    || HashTreePSet.from(toExecute).size() != toExecute.size()) {
                return new Decider.DecideOutcome.Refused(new Rejection.IllegalEventCardSelection(RuleId.REGR_BG_140));
            }
        }

        List<Event> events = new ArrayList<>();
        GameState current = state;
        for (EventCardId card : toExecute) {
            EventCardDef def = catalog.eventCards().get(card);
            EventCardLocation resultLocation = EventCardTurnQuery.resultLocationForExecution(def, player);
            Event.EventCardExecuted executed = new Event.EventCardExecuted(player, card, resultLocation);
            events.add(executed);
            current = Applier.apply(current, executed);
            if (def.strategy() && resultLocation instanceof EventCardLocation.InPlayArea) {
                List<EventCardId> otherStrategyCards = EventCardTurnQuery.heldInPlayAreaCards(current, player)
                        .stream()
                        .filter(id -> !id.equals(card) && catalog.eventCards().get(id).strategy())
                        .toList();
                for (EventCardId supersededId : otherStrategyCards) {
                    Event.StrategyCardSuperseded supersededEvent =
                            new Event.StrategyCardSuperseded(player, supersededId);
                    events.add(supersededEvent);
                    current = Applier.apply(current, supersededEvent);
                }
            }
        }

        List<EventCardId> remaining = held.stream().filter(id -> !toExecute.contains(id)).toList();
        if (!remaining.isEmpty()) {
            events.add(new Event.EventCardsDiscardedUnexecuted(player, HashTreePSet.from(remaining)));
        }

        boolean anyEndDrawsNearExecuted = toExecute.stream()
                .anyMatch(card -> catalog.eventCards().get(card).kind() == EventCardKind.END_DRAWS_NEAR);
        if (anyEndDrawsNearExecuted) {
            GameState afterTurn = Applier.applyAll(state, events);
            if (EventCardTurnQuery.commonPlayAreaCount(afterTurn) >= 2) {
                PSet<PlayerId> winners = WinQuery.resolveEndGameVictoryWinners(afterTurn, catalog);
                events.add(new Event.GameEnded(VictoryKind.END_GAME, winners));
            }
        }

        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code Command.DeclineEventCards} ({@code RuleId.REGR_BG_140}): {@code player} declines to
     * execute any of his currently-held Event cards, force-discarding all of them unexecuted and
     * closing out his Step 8 turn. Refused outright ({@code RuleId.REGR_BG_160}) if he holds any
     * "The End Draws Near" card — those must be played, never declined.
     */
    static Decider.DecideOutcome decideDeclineEventCards(GameState state, Catalog catalog, Command.DeclineEventCards command) {
        Optional<Rejection> precondition = step8Precondition(state, command.player());
        if (precondition.isPresent()) {
            return new Decider.DecideOutcome.Refused(precondition.get());
        }
        PlayerId player = command.player();
        List<EventCardId> mandatory = EventCardTurnQuery.mandatoryCards(state, catalog, player);
        if (!mandatory.isEmpty()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.EndDrawsNearCardMustBePlayedFirst(RuleId.REGR_BG_160));
        }
        List<EventCardId> held = EventCardTurnQuery.heldRevealedCards(state, player);
        List<Event> events = held.isEmpty()
                ? List.of()
                : List.of(new Event.EventCardsDiscardedUnexecuted(player, HashTreePSet.from(held)));
        return new Decider.DecideOutcome.Decided(events);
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
     * Step 5 ({@code RuleId.REGR_BG_110}): every player gains the conquest points his controlled
     * areas are worth this round ({@code RegroupingQuery#conquestPointsControlled}) — skipped for
     * a player whose contribution is zero, matching {@link #retrieveWorkers}'s no-op skip.
     */
    private static List<Event> gainConquestPoints(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            int amount = RegroupingQuery.conquestPointsControlled(state, catalog, playerId);
            if (amount > 0) {
                events.add(new Event.ConquestPointsGained(playerId, amount));
            }
        }
        return events;
    }

    /**
     * Step 6 ({@code RuleId.REGR_BG_120}, {@code RuleId.WIN_BG_020}/{@code RuleId.WIN_BG_030}/
     * {@code RuleId.WIN_BG_110}): whether any non-eliminated player's accumulated {@code
     * Player.conquestPoints} meets his own threshold (15, or 20 for every non-Aldaris player while
     * Aldaris is in play) — if so, the game ends and {@code RuleId.WIN_BG_030}'s tiebreaker chain
     * decides the winner(s) from every non-eliminated player's conquest-point total, not just those
     * who met their own threshold (the threshold only gates *whether* the game ends, per {@code
     * RuleId.WIN_BG_020}'s plain "the player with the most conquest points wins"). An eliminated
     * player's stale conquest-point total from before he lost his last base/unit can never trigger
     * this check on its own ({@code RuleId.WIN_BG_100}: he may not qualify for any victory
     * condition).
     */
    private static Optional<Event.GameEnded> checkNormalVictory(GameState state, Catalog catalog) {
        boolean anyMeetsThreshold = false;
        for (Player player : state.players().values()) {
            if (player.eliminated()) {
                continue;
            }
            int threshold = WinQuery.normalVictoryThreshold(state, player.id());
            if (player.conquestPoints() >= threshold) {
                anyMeetsThreshold = true;
                break;
            }
        }
        if (!anyMeetsThreshold) {
            return Optional.empty();
        }
        PSet<PlayerId> winners = WinQuery.resolveNormalVictoryWinners(state, catalog);
        return Optional.of(new Event.GameEnded(VictoryKind.NORMAL, winners));
    }

    /**
     * Step 7 ({@code RuleId.REGR_BG_130}, {@code RuleId.WIN_BG_040}): whether any non-eliminated
     * player ({@code RuleId.WIN_BG_100}) has achieved his own faction's printed {@code
     * SpecialVictoryObjective}, gated by {@code RuleId.WIN_BG_060}'s Stage III restriction —
     * evaluated only if the Event deck's top card is a Stage III card ({@code
     * WinQuery.isTopEventCardStageIII}), same as {@link #checkNormalVictory}'s own threshold gate
     * shape. If two or more qualify simultaneously, {@code RuleId.WIN_BG_050}'s tiebreak ({@code
     * WinQuery.resolveSpecialVictoryWinners}) decides the winner(s). {@code RuleId.WIN_BG_130}:
     * Aldaris carries no catalog objective at all ({@code SpecialVictoryObjective}'s own Javadoc
     * explains why), so his being in play never gates or suppresses another faction's own check
     * here — nothing in this method reads {@code WinQuery.isAldarisInPlay}.
     */
    private static Optional<Event.GameEnded> checkSpecialVictory(GameState state, Catalog catalog) {
        if (!WinQuery.isTopEventCardStageIII(state, catalog)) {
            return Optional.empty();
        }
        PSet<PlayerId> qualifiers = HashTreePSet.empty();
        for (Player player : state.players().values()) {
            if (!player.eliminated() && WinQuery.meetsSpecialVictoryObjective(state, catalog, player.id())) {
                qualifiers = qualifiers.plus(player.id());
            }
        }
        if (qualifiers.isEmpty()) {
            return Optional.empty();
        }
        PSet<PlayerId> winners = WinQuery.resolveSpecialVictoryWinners(state, catalog, qualifiers);
        return Optional.of(new Event.GameEnded(VictoryKind.SPECIAL, winners));
    }

    /**
     * Step 1 ({@code RuleId.REGR_BG_020}/{@code RuleId.REGR_BG_030}): every base sharing an area
     * with an enemy unit is destroyed simultaneously (judged against {@code state}, before any of
     * this step's own destructions); only then, against the post-destruction state, is any
     * transport left without a friendly base on either connected planet destroyed.
     */
    private static List<Event> destroyBasesAndTransports(GameState state) {
        List<Event> events = new ArrayList<>();
        for (Base base : state.bases().values()) {
            if (RegroupingQuery.hasEnemyUnitInArea(state, base.id().owner(), base.planet(), base.areaIndex())) {
                events.add(new Event.BaseDestroyed(base.id().owner(), base.id()));
            }
        }
        GameState postBases = Applier.applyAll(state, events);
        for (Transport transport : postBases.transports().values()) {
            RoutePlanets planets = RegroupingQuery.routePlanets(postBases.routes().get(transport.route()));
            PlayerId owner = transport.id().owner();
            boolean supported = RegroupingQuery.hasFriendlyBaseOnPlanet(postBases, owner, planets.a())
                    || RegroupingQuery.hasFriendlyBaseOnPlanet(postBases, owner, planets.b());
            if (!supported) {
                events.add(new Event.TransportDestroyed(owner, transport.id()));
            }
        }
        return events;
    }

    /**
     * Step 2 ({@code RuleId.REGR_BG_040}/{@code RuleId.REGR_BG_050}): for every Resource card
     * currently held, its owner keeps it only if he still has a base on its planet and no enemy
     * shares its area ({@code RuleId.CORE_BG_030}); otherwise he loses it. A player losing every
     * card for a planet ({@code REGR-BG-050}) is exactly this same per-card check repeated over
     * every one of his cards there — no separate branch needed.
     */
    private static List<Event> loseResourceCards(GameState state) {
        List<Event> events = new ArrayList<>();
        for (ResourceCardId.AreaResourceCardId id : sorted(state.resourceCards().keySet())) {
            ResourceCard card = state.resourceCards().get(id);
            Optional<PlayerId> owner = card.owner();
            if (owner.isEmpty()) {
                continue;
            }
            PlayerId player = owner.get();
            boolean keeps = RegroupingQuery.hasFriendlyBaseOnPlanet(state, player, id.planet())
                    && !ConstructionQuery.isEnemyArea(state, player, id.planet(), id.areaIndex());
            if (!keeps) {
                events.add(new Event.ResourceCardLost(player, id));
            }
        }
        return events;
    }

    /**
     * Step 3 ({@code RuleId.REGR_BG_070}/{@code RuleId.REGR_BG_080}): for every catalog-defined
     * Resource card not already held, whichever player has a base on its planet and either controls
     * its area ({@code REGR-BG-070}) or is the planet's sole base holder and the area is empty
     * ({@code REGR-BG-080}) gains it. Iterates catalog-defined cards, not every area 0..areaCount —
     * {@code RuleId.CORE_BG_100} means not every area has a Resource card at all.
     */
    private static List<Event> gainResourceCards(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        for (ResourceCardId.AreaResourceCardId id : sorted(catalog.resourceCards().keySet())) {
            ResourceCard existing = state.resourceCards().get(id);
            if (existing != null && existing.owner().isPresent()) {
                continue;
            }
            PlanetId planet = id.planet();
            int areaIndex = id.areaIndex();
            for (PlayerId player : RoundQuery.seatingOrder(state)) {
                if (!RegroupingQuery.hasFriendlyBaseOnPlanet(state, player, planet)) {
                    continue;
                }
                boolean controls = RegroupingQuery.controlsArea(state, player, planet, areaIndex);
                boolean soleEmpty = RegroupingQuery.isEmptyArea(state, planet, areaIndex)
                        && RegroupingQuery.isSoleBaseHolderOnPlanet(state, player, planet);
                if (controls || soleEmpty) {
                    events.add(new Event.ResourceCardGained(player, id));
                    break;
                }
            }
        }
        return events;
    }

    /**
     * Step 4 ({@code RuleId.REGR_BG_100}): every player with at least one unavailable worker or one
     * still working a Resource card retrieves them all — skipped entirely for a player with
     * nothing to retrieve, rather than emitting a no-op event.
     */
    private static List<Event> retrieveWorkers(GameState state) {
        List<Event> events = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            Player player = state.players().get(playerId);
            WorkerPool pool = player.workerPool();
            if (pool.unavailable() > 0 || !pool.working().isEmpty()) {
                events.add(new Event.WorkersRetrieved(playerId));
            }
        }
        return events;
    }

    private static List<ResourceCardId.AreaResourceCardId> sorted(Set<ResourceCardId.AreaResourceCardId> ids) {
        return ids.stream()
                .sorted(Comparator.comparing((ResourceCardId.AreaResourceCardId id) -> id.planet().name())
                        .thenComparingInt(ResourceCardId.AreaResourceCardId::areaIndex))
                .toList();
    }
}
