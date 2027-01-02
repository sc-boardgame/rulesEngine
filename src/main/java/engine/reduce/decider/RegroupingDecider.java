package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ConstructionQuery;
import engine.query.EventCardTurnQuery;
import engine.state.LeadershipCardId;
import engine.catalog.UnitDefId;
import engine.query.LeadershipChoiceQuery;
import engine.query.RegroupingQuery;
import engine.query.RegroupingQuery.RoutePlanets;
import engine.query.RoundQuery;
import engine.query.ScenarioQuery;
import engine.query.StageThreeLeadershipQuery;
import engine.query.VariantQuery;
import engine.query.VictoryOutcome;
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
import engine.state.GuardToken;
import engine.state.Installation;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.ResourceCard;
import engine.state.ResourceCardId;
import engine.state.Transport;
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
 * retrieve cascade, Steps 5–7's conquest-point/Normal-Victory cascade, Step 8's private reveal
 * cascade and command-driven "play or decline" turn cycle, and Step 9's hand-limit discard cycle
 * plus Step 10's round-closing first-player pass ({@link #resolveStepConclusions}). See {@code
 * engine.reduce.applier.RegroupingApplier} for the mechanical fold these events install.
 */
final class RegroupingDecider {

    private RegroupingDecider() {
    }

    /**
     * Folds Steps 1–4 ({@code RuleId.REGR_BG_020}…{@code RuleId.REGR_BG_100}) against a local
     * scratch copy of {@code opened}, then either pauses at the new Brood War Step 5 ({@code
     * REGR-BW-107}) awaiting real {@code Command.ChooseLeadershipCard} commands, or — the base
     * game always, Brood War whenever {@code LEAD-BW-030} skips it — falls straight through {@link
     * #continueFromGainConquestPoints}'s own Steps 5(6)–7(8), returned here as one seam. Returns
     * every event in order, including the {@code Event.RegroupingStepAdvanced} markers between
     * steps. See {@link #continueFromGainConquestPoints} for what happens once the game's own
     * conquest/victory checks run and, if the game hasn't ended, Step 8's own reveal cascade opens.
     */
    static List<Event> resolveSteps1Through7(GameState opened, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        GameState state = opened;

        List<Event> step1 = destroyBasesAndTransports(state);
        events.addAll(step1);
        state = Applier.applyAll(state, step1);

        // RuleId.WIN_BG_090/RuleId.WIN_BG_080: Step 1's destruction is the one place inside this
        // cascade a player's last base/unit can disappear, so elimination is checked immediately —
        // before Step 6 ever reads Player.eliminated — via Decider.resolveEliminationAgainst.
        List<Event> step1Elimination = Decider.resolveEliminationAgainst(opened, state);
        events.addAll(step1Elimination);
        state = Applier.applyAll(state, step1Elimination);
        if (!step1Elimination.isEmpty()
                && step1Elimination.get(step1Elimination.size() - 1) instanceof Event.GameEnded) {
            return events;
        }
        List<Event> eliminatedPieces = VariantDecider.removeEliminatedPlayersPieces(state);
        events.addAll(eliminatedPieces);
        state = Applier.applyAll(state, eliminatedPieces);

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

        List<Event> step4SpecialOrders = retrieveSpecialOrdersFromPool(state);
        events.addAll(step4SpecialOrders);
        state = Applier.applyAll(state, step4SpecialOrders);

        // RuleId.REGR_BW_015/D10: the base game's own un-renumbered ten-step traversal has no
        // Step 5 at all — RegroupingStep.CHOOSE_LEADERSHIP_CARDS is a shared enum constant, but a
        // base-game round never even advances into it (mirrors SetupDecider.assembleEventDeck's
        // own conditional next-step choice), so base-game replays stay byte-identical.
        if (state.ruleset().broodWar() && LeadershipChoiceQuery.needsChoiceThisRegroupingPhase(state, catalog)) {
            Event advanceToStep5 = new Event.RegroupingStepAdvanced(RegroupingStep.CHOOSE_LEADERSHIP_CARDS);
            events.add(advanceToStep5);
            state = Applier.apply(state, advanceToStep5);

            Stage stage = LeadershipChoiceQuery.currentStage(state, catalog).orElseThrow();
            events.addAll(LeadershipDecider.openChoice(state, catalog, stage));
            return events;
        }

        events.addAll(continueFromGainConquestPoints(state, catalog));
        return events;
    }

    /**
     * Steps 6–8 ({@code RuleId.REGR_BG_110}…{@code RuleId.REGR_BG_130}, {@code
     * RuleId.WIN_BG_010}…{@code RuleId.WIN_BG_110}): conquest-point gain, the Normal/Special
     * Victory checks, and — if neither ends the game — Step 9's opening reveal act ({@code
     * RuleId.REGR_BG_140}'s "simultaneously and secretly read": one {@code
     * Event.EventCardsRevealedToOwner} per player holding an unread drawn card). The rest of Step
     * 9 is a command-driven turn cycle ({@code EventCardDecider#decidePlayEventCard}/{@code
     * #decideDeclineEventCards}), not part of this cascade. Called both from {@link
     * #resolveSteps1Through7} directly (base game always; Brood War whenever {@code LEAD-BW-030}
     * skips Step 5) and from {@link #resolveStepConclusions} (Brood War, once a genuinely-opened
     * Step 5 roster closes via real commands) — the one seam either path resumes into.
     */
    private static List<Event> continueFromGainConquestPoints(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();

        Event advanceToStep6 = new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS);
        events.add(advanceToStep6);
        state = Applier.apply(state, advanceToStep6);

        List<Event> step6 = gainConquestPoints(state, catalog);
        events.addAll(step6);
        state = Applier.applyAll(state, step6);

        Event advanceToStep7 = new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_NORMAL_VICTORY);
        events.add(advanceToStep7);
        state = Applier.apply(state, advanceToStep7);

        // (Destiny, BW11) a Destiny card revealed at this same phase's Step 5 skips both checks.
        Optional<Event> destiny = StageThreeLeadershipDecider.victoryCheckSkip(state, catalog);
        if (destiny.isPresent()) {
            events.add(destiny.get());
            state = Applier.apply(state, destiny.get());
        }

        List<Event> scenarioVictory = ScenarioDecider.victory(state);
        if (!scenarioVictory.isEmpty()) {
            events.addAll(scenarioVictory);
            return events;
        }

        Optional<Event.GameEnded> normalVictory =
                destiny.isPresent() ? Optional.empty() : checkNormalVictory(state, catalog);
        if (normalVictory.isPresent()) {
            events.add(normalVictory.get());
            return events;
        }

        Event advanceToStep8 = new Event.RegroupingStepAdvanced(RegroupingStep.CHECK_SPECIAL_VICTORY);
        events.add(advanceToStep8);
        state = Applier.apply(state, advanceToStep8);

        Optional<Event.GameEnded> specialVictory =
                destiny.isPresent() ? Optional.empty() : checkSpecialVictory(state, catalog);
        if (specialVictory.isPresent()) {
            events.add(specialVictory.get());
            return events;
        }

        events.add(new Event.RegroupingStepAdvanced(RegroupingStep.PLAY_EVENT_CARDS));

        List<Event> reveals = revealDrawnEventCardsToOwners(state, catalog);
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
    private static List<Event> revealDrawnEventCardsToOwners(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            List<EventCardId> drawn = ScenarioQuery.isDesperateAlliance(state)
                    ? ScenarioQuery.playableSetAside(state, catalog, player)
                    : state.eventCards().values().stream()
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
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.RegroupingFrame openFrame)) {
            return events;
        }

        // HERO-BW-040: a hero placement opened at reveal stays open while other Regrouping choices
        // (Warp Gate relocation, Event cards) move units, and one of them can leave the player no
        // friendly area the hero fits in. He then cannot gain the
        // hero, exactly as if that had been so at reveal; an open placement nobody can answer
        // would hold Step 10 forever.
        List<Event> lapsed = new ArrayList<>();
        for (PlayerId player : RoundQuery.seatingOrder(current)) {
            if (!openFrame.pendingHeroPlacements().contains(player)) {
                continue;
            }
            LeadershipCardId card = LeadershipChoiceQuery.heroCardWhere(current, catalog, player, grant -> true)
                    .orElseThrow();
            UnitDefId figure = LeadershipChoiceQuery.heroGrant(catalog, card).orElseThrow().figure();
            if (!LeadershipChoiceQuery.hasLegalHeroPlacement(current, catalog, player, figure)) {
                lapsed.add(new Event.HeroPlacementImpossible(player, card));
            }
        }
        events.addAll(lapsed);
        current = Applier.applyAll(current, lapsed);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) current.flow().stack().get(0);

        // BW10.12 (Tactical Mastery): a card that resolved with special conquest-point tokens still
        // owed holds the cascade here, before Step 6 — "an area containing 1 of these tokens is
        // considered to provide 1 conquest point," so they must already be on the board when
        // REGR-BG-110's tally runs this same phase. BW11 (Scorched Earth Policy, Psi-Disruptor):
        // both resolve "immediately", so their placement/retreat decisions drain here too.
        if (frame.step() == RegroupingStep.CHOOSE_LEADERSHIP_CARDS && frame.pendingLeadershipChoice().isEmpty()
                && LeadershipChoiceQuery.pendingConquestPointTokenRoster(current, catalog).isEmpty()
                && frame.pendingFreeUnitPlacement().isEmpty() && frame.pendingPsiDisruptor().isEmpty()
                // BW11: Return To Aiur / Ultimate Sacrifice resolve "immediately", before Step 6 too.
                && frame.pendingLeadershipCardResolutions().isEmpty()
                // Cerebrate Doggath (LEAD-BW-050, "take effect immediately"): its token is placed
                // at Step 5, before Step 9's Event cards, not alongside them (ui-browser#100).
                && frame.pendingInstallationDecision().isEmpty()) {
            List<Event> continued = continueFromGainConquestPoints(current, catalog);
            events.addAll(continued);
            current = Applier.applyAll(current, continued);
        }

        PVector<Frame> stackAtStep9 = current.flow().stack();
        if (!stackAtStep9.isEmpty()
                && stackAtStep9.get(0) instanceof Frame.RegroupingFrame frameAtStep9Check
                && frameAtStep9Check.step() == RegroupingStep.PLAY_EVENT_CARDS
                && EventCardTurnQuery.currentPlayer(current).isEmpty()) {
            Event advanceToStep9 = new Event.RegroupingStepAdvanced(RegroupingStep.DISCARD_COMBAT_CARDS);
            events.add(advanceToStep9);
            current = Applier.apply(current, advanceToStep9);

            List<Event> assessed = assessHandLimits(current, catalog);
            events.addAll(assessed);
            current = Applier.applyAll(current, assessed);

            List<PlayerId> undepleteRoster = LeadershipChoiceQuery.pendingUndepleteChoiceRoster(current, catalog);
            if (!undepleteRoster.isEmpty()) {
                Event opened = new Event.UndepleteChoiceOpened(HashTreePSet.from(undepleteRoster));
                events.add(opened);
                current = Applier.apply(current, opened);
            }

            List<PlayerId> warpGateRoster =
                    LeadershipChoiceQuery.pendingWarpGateRelocationChoiceRoster(current, catalog);
            if (!warpGateRoster.isEmpty()) {
                Event opened = new Event.WarpGateRelocationChoiceOpened(HashTreePSet.from(warpGateRoster));
                events.add(opened);
                current = Applier.apply(current, opened);
            }

            List<PlayerId> heroRespawnRoster = LeadershipChoiceQuery.pendingHeroRespawnRoster(current, catalog);
            if (!heroRespawnRoster.isEmpty()) {
                Event opened = new Event.HeroRespawnChoiceOpened(HashTreePSet.from(heroRespawnRoster));
                events.add(opened);
                current = Applier.apply(current, opened);
            }
        }

        PVector<Frame> stackAfterStep9 = current.flow().stack();
        if (!stackAfterStep9.isEmpty()
                && stackAfterStep9.get(0) instanceof Frame.RegroupingFrame frameAtStep10
                && frameAtStep10.step() == RegroupingStep.DISCARD_COMBAT_CARDS
                && frameAtStep10.owesDiscard().isEmpty()
                && frameAtStep10.pendingUndepleteChoices().isEmpty()
                && frameAtStep10.pendingWarpGateRelocationChoices().isEmpty()
                // BW10.1 (HERO-BW-020/040): a hero placement opened at Step 5's own reveal (well
                // before Step 9) must still drain before the round can close — Applier
                // .applyPlanningPhaseBegan replaces this RegroupingFrame outright, which would
                // silently lose an undrained roster otherwise.
                && frameAtStep10.pendingHeroPlacements().isEmpty()
                // BW10.6 (HERO-BW-030, Sarah Kerrigan): her own free-research offer opens the
                // instant she's placed — same reasoning as pendingHeroPlacements above.
                && frameAtStep10.pendingFreeHeroResearch().isEmpty()
                // BW10.7 (HERO-BW-030, Torrasque): his respawn roster opens at the same juncture as
                // pendingWarpGateRelocationChoices, right above.
                && frameAtStep10.pendingHeroRespawn().isEmpty()
                // BW10.8 (HERO-BW-030, The Norad II): his Combat-deck search opens the instant his
                // hero actually takes the field — same reasoning as pendingHeroPlacements/
                // pendingFreeHeroResearch above.
                && frameAtStep10.pendingCombatDeckSearch().isEmpty()
                // BW10.9 (Cerebrate Doggath): the installation-placement decision opens the instant
                // the card resolves at Step 5's own reveal — same "must still drain before the
                // round can close" reasoning as pendingHeroPlacements above.
                && frameAtStep10.pendingInstallationDecision().isEmpty()
                // RuleId.VAR_BW_200: tokens owed in place of conquest points would be lost with this frame.
                && !VariantDecider.owesResourceTokens(current, frameAtStep10)) {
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
     * Catalog.ordersPerRound} times), so {@code Applier} only ever installs them. An eliminated
     * player ({@code RuleId.WIN_BG_100}: "may not place orders") is filtered out of the schedule here —
     * {@code RoundQuery.seatingOrder} itself stays a plain index rotation with no rule evaluation
     * of its own (safe for {@code Applier} to call too), so the filter belongs here, in {@code
     * decide}, not there.
     *
     * <p>(Cerebrate Doggath, docs/plans/bw10-heroes-stage-two-leadership-plan.md Decision D7):
     * {@code LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder} is prepended to the schedule
     * ahead of the ordinary cycle whenever it names a still-active player — one extra turn, not
     * counted against {@code Catalog.ordersPerRound}'s own four-per-player cycle.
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
        // (The Will Of The Conclave, BW11) each of the holder's own turns becomes two adjacent
        // entries, the second optional (Command.DeclineBonusOrderPlacement).
        List<StageThreeLeadershipQuery.Holder> doublePlacers = StageThreeLeadershipDecider
                .doubleOrderPlacementHolders(state, catalog).stream()
                .filter(holder -> activeSeatingOrder.contains(holder.player()))
                .toList();
        pending = StageThreeLeadershipDecider.doubledPlacementSchedule(
                pending, doublePlacers.stream().map(StageThreeLeadershipQuery.Holder::player).toList());
        pending = StageThreeLeadershipDecider.doubledPlacementSchedule(
                pending, ScenarioQuery.doubleOrderPlacers(state));
        Optional<PlayerId> cerebrateOwner = LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder(afterPass, catalog);
        if (cerebrateOwner.isPresent() && activeSeatingOrder.contains(cerebrateOwner.get())) {
            pending = pending.plus(0, cerebrateOwner.get());
        }
        Event.PlanningPhaseBegan began = new Event.PlanningPhaseBegan(
                flow.round() + 1, next, pending, TreePVector.from(EventCardDecider.preemptiveActionRoster(afterPass, catalog)));

        List<Event> events = new ArrayList<>();
        // (Return To Aiur, BW11) this Regrouping Phase is ending: count every protection down.
        events.addAll(StageThreeLeadershipDecider.transportImmunityCountdown(state));
        events.add(passed);
        events.add(began);
        for (StageThreeLeadershipQuery.Holder holder : doublePlacers) {
            events.add(new Event.DoubleOrderPlacementGranted(holder.player(), holder.card()));
        }
        events.addAll(ScenarioDecider.openOvermindTurn(Applier.applyAll(state, events)));
        return events;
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
     * Step 5 ({@code RuleId.REGR_BG_110}): every player gains the conquest points his controlled
     * areas are worth this round ({@code RegroupingQuery#conquestPointsControlled}) — skipped for
     * a player whose contribution is zero, matching {@link #retrieveWorkers}'s no-op skip. The
     * Overmind's installation adds its 1 point here too, so not once Step 1 destroyed it.
     */
    private static List<Event> gainConquestPoints(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        Optional<PlayerId> overmind = LeadershipChoiceQuery.overmindConquestPointGrantHolder(state, catalog);
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            int amount = RegroupingQuery.conquestPointsControlled(state, catalog, playerId);
            if (amount > 0) {
                events.addAll(VariantDecider.conquestPoints(state, playerId, amount));
            }
            if (overmind.equals(Optional.of(playerId)) && !state.players().get(playerId).eliminated()) {
                events.addAll(VariantDecider.conquestPoints(state, playerId, 1));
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
     * condition). Every crosser is collected, not just the first one found: {@code
     * VictoryResolution.Normal.crossers} carries the whole set onto the event, so a client can say
     * who tripped the condition as well as who ultimately won it. Never in Galactic Conquest, whose
     * only way to win is elimination ({@code RuleId.VAR_BG_010}); by combined totals under Team Play
     * ({@code RuleId.VAR_BG_140}).
     */
    private static Optional<Event.GameEnded> checkNormalVictory(GameState state, Catalog catalog) {
        if (VariantQuery.galacticConquest(state) || ScenarioQuery.isScenario(state)) {
            return Optional.empty();
        }
        PSet<PlayerId> crossers = HashTreePSet.empty();
        for (Player player : state.players().values()) {
            if (WinQuery.isOut(state, player.id())) {
                continue;
            }
            int threshold = WinQuery.normalVictoryThreshold(state, catalog, player.id());
            if (WinQuery.conquestPointsTowardVictory(state, player.id()) >= threshold) {
                crossers = crossers.plus(player.id());
            }
        }
        if (crossers.isEmpty()) {
            return Optional.empty();
        }
        VictoryOutcome outcome = WinQuery.resolveNormalVictory(state, catalog, crossers);
        return Optional.of(new Event.GameEnded(outcome.resolution(), outcome.winners()));
    }

    /**
     * Step 7 ({@code RuleId.REGR_BG_130}, {@code RuleId.WIN_BG_040}): whether any non-eliminated
     * player ({@code RuleId.WIN_BG_100}) has achieved his own faction's printed {@code
     * SpecialVictoryObjective}, gated by {@code RuleId.WIN_BG_060}'s Stage III restriction —
     * evaluated only if the Event deck's top card is a Stage III card ({@code
     * WinQuery.isTopEventCardStageIII}), same as {@link #checkNormalVictory}'s own threshold gate
     * shape. If two or more qualify simultaneously, {@code RuleId.WIN_BG_050}'s tiebreak ({@code
     * WinQuery.resolveSpecialVictory}) decides the winner(s), with the whole qualifying set carried
     * onto {@code VictoryResolution.Special.qualifiers}. {@code RuleId.WIN_BG_130}:
     * Aldaris carries no catalog objective at all ({@code SpecialVictoryObjective}'s own Javadoc
     * explains why), so his being in play never gates or suppresses another faction's own check
     * here. Never in Galactic Conquest ({@code RuleId.VAR_BG_010}).
     */
    private static Optional<Event.GameEnded> checkSpecialVictory(GameState state, Catalog catalog) {
        if (VariantQuery.galacticConquest(state) || ScenarioQuery.isScenario(state) || !WinQuery.isTopEventCardStageIII(state, catalog)) {
            return Optional.empty();
        }
        PSet<PlayerId> qualifiers = HashTreePSet.empty();
        for (Player player : state.players().values()) {
            if (WinQuery.meetsSpecialVictoryObjective(state, catalog, player.id())) {
                qualifiers = qualifiers.plus(player.id());
            }
        }
        if (qualifiers.isEmpty()) {
            return Optional.empty();
        }
        VictoryOutcome outcome = WinQuery.resolveSpecialVictory(state, catalog, qualifiers);
        return Optional.of(new Event.GameEnded(outcome.resolution(), outcome.winners()));
    }

    /** {@code RuleId.REGR_BG_020}: enemy units stand on something of {@code owner}'s, and no teammate's ({@code RuleId.SCEN_BW_120}). */
    private static boolean isOverrun(GameState state, PlayerId owner, PlanetId planet, int areaIndex) {
        return RegroupingQuery.hasEnemyUnitInArea(state, owner, planet, areaIndex)
                && !ScenarioQuery.isSpared(state, owner, planet, areaIndex);
    }

    /**
     * Step 1 ({@code RuleId.REGR_BG_020}/{@code RuleId.REGR_BG_030}/{@code RuleId.REGR_BW_025}):
     * every base <em>and installation</em> sharing an area with an enemy unit is destroyed
     * simultaneously (judged against {@code state}, before any of this step's own destructions,
     * both kinds sharing the identical {@code RegroupingQuery.hasEnemyUnitInArea} trigger per
     * {@code REGR-BW-025}'s own "same time and in the same manner as bases" text); only then,
     * against the post-destruction state, is any transport left without a friendly base on either
     * connected planet destroyed ({@code RuleId.CORE_BG_090}) — installations never count toward
     * that support check ({@code RuleId.INST_BW_020}: they don't function as bases).
     *
     * <p>{@code DEF-BW-070} (BW6): every guard token whose owner no longer controls its own area is
     * discarded here too, judged the same "enemy unit remains present once this round's battles
     * have settled" way as an unguarded base — the adopted interpretation {@code docs/rules.md}'s
     * own {@code DEF-BW-070} note records, since the printed "no longer controls its area" names no
     * specific timing of its own. Always a no-op under the base game, whose {@code
     * GameState.guardTokens()} is structurally always empty.
     */
    private static List<Event> destroyBasesAndTransports(GameState state) {
        List<Event> events = new ArrayList<>();
        for (Base base : state.bases().values()) {
            // RuleId.SCEN_BW_580: his bases stand while the Overmind nobody plays has a unit on the planet.
            if (isOverrun(state, base.id().owner(), base.planet(), base.areaIndex())
                    && !(ScenarioQuery.isUnplayedOvermind(state, base.id().owner())
                            && ScenarioDecider.hasOvermindUnitOn(state, base.planet()))) {
                events.add(new Event.BaseDestroyed(base.id().owner(), base.id()));
            }
        }
        for (Installation installation : state.installations().values()) {
            if (isOverrun(
                    state, installation.id().owner(), installation.planet(), installation.areaIndex())) {
                events.add(new Event.InstallationDestroyed(installation.id().owner(), installation.id()));
            }
        }
        for (GuardToken token : state.guardTokens().values()) {
            if (isOverrun(state, token.id().owner(), token.planet(), token.areaIndex())) {
                events.add(new Event.GuardTokenDiscarded(token.id().owner(), token.id()));
            }
        }
        GameState postBases = Applier.applyAll(state, events);
        for (Transport transport : postBases.transports().values()) {
            RoutePlanets planets = RegroupingQuery.routePlanets(postBases.routes().get(transport.route()));
            PlayerId owner = transport.id().owner();
            boolean supported = RegroupingQuery.hasFriendlyBaseOnPlanet(postBases, owner, planets.a())
                    || RegroupingQuery.hasFriendlyBaseOnPlanet(postBases, owner, planets.b());
            // (Return To Aiur, BW11) "cannot be destroyed (except voluntarily) during the next round".
            if (!supported && StageThreeLeadershipDecider.isInvoluntarilyDestructible(postBases, transport)) {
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
                    && (!ConstructionQuery.isEnemyArea(state, player, id.planet(), id.areaIndex())
                            // RuleId.SCEN_BW_120: nobody takes a Resource card from a teammate.
                            || ScenarioQuery.isScenario(state) && VariantQuery.isHeldByTeammate(
                                    state, player, id.planet(), id.areaIndex()));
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
            for (PlayerId player : ScenarioQuery.withUnplayedOvermind(state, RoundQuery.seatingOrder(state))) {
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
        for (PlayerId playerId : ScenarioQuery.withUnplayedOvermind(state, RoundQuery.seatingOrder(state))) {
            Player player = state.players().get(playerId);
            WorkerPool pool = player.workerPool();
            if (pool.unavailable() > 0 || !pool.working().isEmpty()) {
                events.add(new Event.WorkersRetrieved(playerId));
            }
        }
        return events;
    }

    /**
     * Step 4, Brood War sibling ({@code RuleId.REGR_BW_105}): every seated player whose {@code
     * Player.specialOrderPool} is non-empty returns those tokens to his unused supply — skipped
     * entirely for a player with nothing pooled, mirroring {@link #retrieveWorkers}'s own no-op
     * skip. Structurally a no-op under the base game, since a base-game player's {@code
     * specialOrderPool} is always empty (no producer of a non-empty one exists without {@code
     * SPO-BW-035}), but the {@code state.ruleset().broodWar()} gate is written explicitly anyway
     * rather than relying on that alone.
     */
    private static List<Event> retrieveSpecialOrdersFromPool(GameState state) {
        if (!state.ruleset().broodWar()) {
            return List.of();
        }
        List<Event> events = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(state)) {
            Player player = state.players().get(playerId);
            if (!player.specialOrderPool().isEmpty()) {
                events.add(new Event.SpecialOrdersRetrievedFromPool(playerId));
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
