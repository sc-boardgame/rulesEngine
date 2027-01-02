package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.ExecutionTurnQuery;
import engine.query.HeroRetaliationQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.RoundQuery;
import engine.query.ScenarioQuery;
import engine.query.UnitQuery;
import engine.query.VariantQuery;
import engine.query.WinQuery;
import engine.reduce.applier.Applier;
import engine.rules.RuleId;
import engine.state.ArmedLeadershipEffect;
import engine.state.Base;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RegroupingStep;
import engine.state.SetupStep;
import engine.state.Transport;
import engine.state.Unit;
import engine.state.UnitLossCause;
import engine.state.VictoryKind;
import engine.state.VictoryResolution;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Rule evaluation: reads {@link GameState}, never produces it. An exhaustive pattern-match over
 * {@link Command} — {@code decide} only ever reads {@code state.flow().stack()} to know which
 * facts currently hold; it never computes the resulting stack shape itself (that's {@link
 * Applier}'s job).
 *
 * <p>This class owns the shared dispatch/cascade seam and the small voluntary-destruction
 * commands; the bulk of per-phase content lives in sibling per-phase handlers in this same
 * package — {@link PlanningDecider}, {@link ExecutionDecider}, {@link BuildDecider}, {@code
 * RegroupingDecider}, {@code SetupDecider}, {@code MobilizeDecider} — each exposing
 * package-private static methods {@link #dispatch} (or, for {@code RegroupingDecider}/{@code
 * SetupDecider}'s command-less cascades, {@link #resolveRegroupingCascade}/{@code
 * SetupDecider#resolveAutoSteps}) routes to.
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
     * A brand-new game as its players see it: {@code SetupDecider.resolveAutoSteps} folded, so the
     * first player ({@code RuleId.SET_BG_010}) and anything dealt out at random before the first
     * choice ({@code RuleId.VAR_BW_160}, {@code RuleId.VAR_BW_190}) are visible before anybody has
     * sent a command. The events themselves still lead the first accepted command ({@link #decide}).
     * Every later state is returned unchanged.
     */
    public static GameState opened(GameState state, Catalog catalog) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setup)
                || setup.step() != SetupStep.DETERMINE_FIRST_PLAYER) {
            return state;
        }
        return Applier.applyAll(state, SetupDecider.resolveAutoSteps(state, catalog));
    }

    /**
     * The public entry point: refuses every command outright once {@code Frame.GameOverFrame} sits
     * on top of the flow stack ({@code RuleId.WIN_BG_010}, {@code Rejection.GameOver}), checked
     * before any command-specific branch runs. Otherwise, folds {@code
     * SetupDecider.resolveAutoSteps} first — a no-op unless {@code state} is genuinely sitting at
     * one of Setup's zero-agency steps, but load-bearing exactly once per game: a fresh {@code
     * GameState.newGame} bootstrap opens on {@code SetupStep.DETERMINE_FIRST_PLAYER} with no prior
     * command to have produced it, so this is the only seam that can ever resolve {@code
     * SET-BG-010} before the very first {@code Command.ChooseFaction} is dispatched. Deliberately
     * narrower than the trailing seam below: every *other* frame type is only ever reached via a
     * prior {@code decide} call's own trailing cascade (or, in a test, a fixture deliberately built
     * to sit mid-cascade to isolate one rule) — running the full generalized loop pre-dispatch too
     * would eagerly resolve such a fixture out from under the very command a test means to exercise
     * against it. Then dispatches {@code command} to its rule evaluation against the resulting
     * state. If accepted, folds the prelude's own events onto the front of the command's, then
     * folds {@link #runAutoTransitions} to a fixed point — the single generalized cascade seam that
     * replaces order-closure/obstruction/elimination/Regrouping-cascade logic every terminal leaf
     * would otherwise have to remember to trigger itself.
     */
    public static DecideOutcome decide(GameState state, Catalog catalog, Command command) {
        PVector<Frame> stack = state.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.GameOverFrame gameOver) {
            return new DecideOutcome.Refused(new Rejection.GameOver(victoryRuleId(gameOver.resolution().kind())));
        }
        if (command instanceof Command.Undo undo) {
            // No cascade: compared with the game now, the one before may lack a base or a unit, but nobody lost it.
            return UndoDecider.decideUndo(state, undo);
        }
        List<Event> setupPrelude = SetupDecider.resolveAutoSteps(state, catalog);
        GameState afterPrelude = Applier.applyAll(state, setupPrelude);
        DecideOutcome outcome = dispatch(afterPrelude, catalog, command);
        if (outcome instanceof DecideOutcome.Decided decided) {
            List<Event> combined = new ArrayList<>(setupPrelude);
            combined.addAll(appendHeroRetaliationTriggers(afterPrelude, catalog, decided.events()));
            return new DecideOutcome.Decided(appendArmedLeadershipExpiry(state, runAutoTransitions(state, catalog, combined)));
        }
        return outcome;
    }

    /**
     * ({@code LEAD-BW-050}, BW11) an armed Stage III card's window is one phase long: once a
     * finished batch contains the {@code Event.ExecutionPhaseBegan} that closes a Planning Phase,
     * every card armed for {@code NEXT_PLANNING_PHASE} expires; once it contains the {@code
     * Event.RegroupingPhaseBegan} that closes an Action Phase, every card armed for {@code
     * NEXT_ACTION_PHASE} does. Like {@link #appendHeroRetaliationTriggers}, this scans the finished
     * batch rather than threading itself into each of the several sites that emit those two phase
     * transitions. The armed set is read from {@code state}, the batch's own pre-command snapshot:
     * a card is only ever armed during a Regrouping Phase's Choose Leadership Cards step, never in
     * the same batch as either transition, so nothing armed by this batch can be expired by it.
     */
    private static List<Event> appendArmedLeadershipExpiry(GameState state, List<Event> events) {
        List<Event> expiries = new ArrayList<>();
        for (Event event : events) {
            ArmedLeadershipEffect.Window window = switch (event) {
                case Event.ExecutionPhaseBegan ignored -> ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE;
                case Event.RegroupingPhaseBegan ignored -> ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE;
                default -> null;
            };
            if (window != null) {
                PMap<PlayerId, PSet<LeadershipCardId>> expired = LeadershipChoiceQuery.armedFor(state, window);
                if (!expired.isEmpty()) {
                    expiries.add(new Event.ArmedLeadershipCardsExpired(expired));
                }
            }
        }
        if (expiries.isEmpty()) {
            return events;
        }
        List<Event> combined = new ArrayList<>(events);
        combined.addAll(expiries);
        return combined;
    }

    /**
     * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): the shared "did this destruction
     * remove a hero with an on-destruction ability" check, run once against every batch of events a
     * single {@code decide}/auto-transition step produces — {@link #decide} for {@code dispatch}'s
     * own output, {@link #runAutoTransitions} for each {@link #fireAutoTransition} iteration's own
     * {@code step} — rather than threaded individually into each of the many unit-destruction sites
     * this project's deciders carry (combat destroy, Scourge, Sacrifice, Consume, a Retreat/
     * Event-card unit-limit overflow, a voluntary destroy, a Build order's tech-required destroy
     * cost). Scanning the finished batch, rather than editing every site, sidesteps a real ordering
     * hazard: several of those sites are followed, later in the very same {@code decide} call, by
     * more events that assume the flow stack's top frame hasn't changed underneath them ({@code
     * BattleApplier}'s own {@code replaceBattleFrame}, for one) — inserting {@code
     * Event.HeroRetaliationPending} (which pushes {@code Frame.HeroRetaliationFrame}) any earlier
     * than the very end of the batch would push a new top frame out from under them. Appending here,
     * once, after the whole batch is otherwise finished, is correct regardless of which site
     * produced the {@link Event.UnitDestroyed}. {@code state} is the batch's own pre-destruction
     * snapshot, so {@code engine.query.HeroRetaliationQuery#retaliationTriggerEvent} always resolves
     * the unit that just died. Each {@code Event.UnitDestroyed} is scanned exactly once — a given
     * {@code UnitId} is destroyed at most once, ever — so, unlike {@link #resolveEliminationAgainst}'s
     * own before/after state diff, this needs no persistent "already fired" flag to avoid
     * re-triggering on a later iteration.
     */
    private static List<Event> appendHeroRetaliationTriggers(GameState state, Catalog catalog, List<Event> events) {
        List<Event> triggers = new ArrayList<>();
        for (Event event : events) {
            if (event instanceof Event.UnitDestroyed destroyed) {
                HeroRetaliationQuery.retaliationTriggerEvent(state, catalog, destroyed.unit()).ifPresent(triggers::add);
            }
        }
        if (triggers.isEmpty()) {
            return events;
        }
        List<Event> combined = new ArrayList<>(events);
        combined.addAll(triggers);
        return combined;
    }

    /** Defensive fixpoint guard for {@link #runAutoTransitions} — see that method's own Javadoc. */
    private static final int MAX_AUTO_TRANSITION_ITERATIONS = 500;

    /**
     * The project's generalized cascade seam: folds {@code events} against {@code preState}, then
     * repeatedly fires {@link #fireAutoTransition} — a pure router with no domain logic of its own
     * beyond elimination's own always-checked-first precedence — folding each step's own events
     * back through {@link Applier} before checking again, until nothing more is automatically
     * implied. {@code preState} is threaded through unchanged on every iteration (the fixed
     * reference {@code resolveEliminationAgainst} needs to tell a genuine loss apart from "never
     * had one" — see {@link #fireAutoTransition}), while the folded {@code state} advances each
     * pass. Termination is compositional, not just empirically likely: every arm {@link
     * #fireAutoTransition} can reach already carries its own monotonic bound (a step cursor that
     * only ever advances forward — {@code SetupStep}, {@code RegroupingStep}, {@code BattleStep} —
     * or {@link #resolveObstruction}'s own {@code turnOrder.size()} bound), elimination can flag
     * each player at most once (already-eliminated players are skipped), and frame *types*
     * themselves only ever transition forward through the game's fixed phase sequence, terminating
     * at {@code Frame.GameOverFrame} (which {@link #decide}'s own top-of-function guard already
     * refuses further commands against, and which no arm here matches at all). {@code
     * MAX_AUTO_TRANSITION_ITERATIONS} is a pure regression backstop on top of that argument, not a
     * substitute for it — nothing in this design should ever approach it.
     */
    private static List<Event> runAutoTransitions(GameState preState, Catalog catalog, List<Event> events) {
        List<Event> result = new ArrayList<>(events);
        GameState state = Applier.applyAll(preState, events);
        int iterations = 0;
        while (true) {
            if (++iterations > MAX_AUTO_TRANSITION_ITERATIONS) {
                throw new IllegalStateException("fireAutoTransition exceeded " + MAX_AUTO_TRANSITION_ITERATIONS
                        + " iterations without reaching a fixed point — likely a non-terminating cascade");
            }
            List<Event> step = fireAutoTransition(preState, state, catalog);
            if (step.isEmpty()) {
                return result;
            }
            List<Event> withHeroRetaliation = appendHeroRetaliationTriggers(state, catalog, step);
            result.addAll(withHeroRetaliation);
            state = Applier.applyAll(state, withHeroRetaliation);
        }
    }

    /**
     * The pure router {@link #runAutoTransitions} loops to a fixed point. Checks elimination first,
     * every iteration ({@code RuleId.WIN_BG_090}/{@code RuleId.WIN_BG_080}, {@link
     * #resolveEliminationAgainst} against the fixed {@code preState}/current-{@code state} pair):
     * this is what lets a same-command elimination (a voluntary destroy command zeroing out the
     * *current* player) immediately feed {@link #resolveObstruction}'s own {@code RuleId.WIN_BG_100}
     * forced-discard branch on the very next iteration, rather than only being visible to some
     * future command. Otherwise dispatches purely on the flow stack's top frame *type*, delegating
     * to whichever per-phase sibling already owns that frame's own zero-agency auto-cascade — {@code
     * SetupDecider.resolveAutoSteps} (its own internal loop stays intact: ~30 tests call it
     * directly, asserting its exact returned event list), {@link #resolveExecutionFrameAutoStep}
     * (generalizes the order-close tail plus the obstruction check), {@link
     * #resolveRegroupingCascade}, and {@code BattleDecider.autoTransition}. {@code Frame.BuildFrame}/
     * {@code Frame.MobilizeFrame} never auto-advance — closing either one is a genuine player
     * decision ({@code Command.PassBuildStep}/{@code PassMobilizeStep}, "I'm done acting at this
     * step"), not a fact derivable from state shape alone, so those frames fall to the default
     * no-op case exactly like {@code Frame.GameOverFrame}, unless their owner is eliminated: {@link
     * LapsedDecisionDecider} then closes them for him. Checked only once {@code
     * Frame.GameOverFrame} isn't already the stack's top frame: once a same-command elimination has
     * already pushed it (this method's own elimination check, above, can do exactly that), nothing
     * further ever auto-transitions — in particular, {@code WinQuery.eliminationVictoryWinner}
     * carries no memory of whether {@code Event.GameEnded} already fired for the very survivor it
     * would still recompute, so re-running the elimination check against an already-decided game
     * would emit the same {@code Event.GameEnded} forever.
     */
    private static List<Event> fireAutoTransition(GameState preState, GameState state, Catalog catalog) {
        PVector<Frame> stack = state.flow().stack();
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.GameOverFrame) {
            return List.of();
        }
        List<Event> eliminationEvents = resolveEliminationAgainst(preState, state);
        if (!eliminationEvents.isEmpty()) {
            return eliminationEvents;
        }
        List<Event> gaveUp = VariantDecider.eliminateWhoGaveUp(state, catalog);
        if (!gaveUp.isEmpty()) {
            return gaveUp;
        }
        List<Event> eliminatedPieces = VariantDecider.removeEliminatedPlayersPieces(state);
        if (!eliminatedPieces.isEmpty()) {
            return eliminatedPieces;
        }
        List<Event> droppedItems = ScenarioDecider.dropItemsOfDestroyedUnits(preState, state);
        if (!droppedItems.isEmpty()) {
            return droppedItems;
        }
        List<Event> deployed = ScenarioDecider.deployPsiEmitter(state);
        if (!deployed.isEmpty()) {
            return deployed;
        }
        List<Event> scenarioVictory = ScenarioDecider.victory(state);
        if (!scenarioVictory.isEmpty()) {
            return scenarioVictory;
        }
        List<Event> rebuiltDeck = VariantDecider.rebuildEventDeck(state, catalog);
        if (!rebuiltDeck.isEmpty()) {
            return rebuiltDeck;
        }
        if (stack.isEmpty()) {
            return List.of();
        }
        List<Event> closed = LapsedDecisionDecider.closeEliminatedPlayersFrame(state, catalog);
        if (!closed.isEmpty()) {
            return closed;
        }
        return switch (stack.get(0)) {
            case Frame.SetupFrame ignored -> SetupDecider.resolveAutoSteps(state, catalog);
            case Frame.ExecutionFrame frame -> resolveExecutionFrameAutoStep(state, catalog, frame);
            case Frame.RegroupingFrame frame -> {
                List<Event> lapsed = LapsedDecisionDecider.closeRegroupingDecisions(state, catalog, frame);
                yield lapsed.isEmpty() ? resolveRegroupingCascade(state, catalog, List.of()) : lapsed;
            }
            case Frame.BattleFrame frame -> BattleDecider.autoTransition(state, catalog, frame);
            default -> List.of();
        };
    }

    /**
     * {@code Frame.ExecutionFrame}'s own auto-cascade arm: two mutually exclusive concerns. First,
     * {@code frame.revealed()} names an order that is no longer in {@code state.orders()} — exactly
     * the state shape a terminal leaf leaves behind the instant it emits a bare {@code
     * Event.OrderReturned} without also emitting the turn-advance/phase-end tail itself ({@code
     * ExecutionApplier.applyOrderReturned} never touches {@code revealed} — only {@code
     * applyExecutionTurnAdvanced}/the Regrouping handoff do). {@link #closeOrderTail} supplies the
     * missing tail. Second, the {@link #resolveObstruction} check, only ever reachable once {@code
     * revealed} is genuinely empty (an order that just closed always reaches this method's first
     * branch before turn ever advances to a new current player).
     */
    private static List<Event> resolveExecutionFrameAutoStep(GameState state, Catalog catalog, Frame.ExecutionFrame frame) {
        if (frame.revealed().isPresent() && !state.orders().containsKey(frame.revealed().get())) {
            return ScenarioQuery.isUnplayedOvermind(state, frame.current())
                    ? ScenarioDecider.continueOvermindTurn(state, frame.revealed().get())
                    : closeOrderTail(state, catalog, frame.current());
        }
        return resolveObstruction(state, catalog, List.of());
    }

    /**
     * The order-close tail ({@code RuleId.RND_BG_020}): end the phase ({@code
     * Event.RegroupingPhaseBegan}) if {@code state.orders()} is now empty (the just-returned order,
     * already gone by the time this runs, was the last one anywhere), or hand the turn to whoever's
     * next ({@code Event.ExecutionTurnAdvanced} via {@code ExecutionTurnQuery.nextTurn}) — {@code
     * decide}, not {@code Applier}, judges "who's next". Called post-fold (the order is already
     * absent from {@code state.orders()}), so {@code nextTurn} is given {@code Optional.empty()}
     * rather than a "pretend this one's already gone" hint — the same post-fold calling convention
     * {@link #resolveObstruction} already uses for this same query.
     */
    private static List<Event> closeOrderTail(GameState state, Catalog catalog, PlayerId currentPlayer) {
        if (state.orders().isEmpty()) {
            List<Event> events = new ArrayList<>();
            events.add(new Event.RegroupingPhaseBegan(
                    TreePVector.from(EventCardDecider.strategyChoiceRoster(state, catalog)),
                    TreePVector.from(LeadershipChoiceQuery.pendingResourceTokenChoiceRoster(state, catalog))));
            events.addAll(overmindConquestPointGrant(state, catalog));
            return events;
        }
        return List.of(new Event.ExecutionTurnAdvanced(
                ExecutionTurnQuery.nextTurn(state, currentPlayer, Optional.empty())));
    }

    /**
     * (The Overmind, cites no dedicated rule ID) whichever seated player's own Overmind
     * installation is still on the board the instant a Regrouping Phase opens ({@code
     * LeadershipChoiceQuery.overmindConquestPointGrantHolder}, read against {@code state} — the
     * pre-Step-1 snapshot, so this round's own Step 1 destruction can never retroactively cancel a
     * bonus already granted "at the start" of the same phase) gains 1 conquest point, alongside
     * {@code Event.RegroupingPhaseBegan} itself.
     */
    private static List<Event> overmindConquestPointGrant(GameState state, Catalog catalog) {
        return LeadershipChoiceQuery.overmindConquestPointGrantHolder(state, catalog)
                .map(holder -> VariantDecider.conquestPoints(state, holder, 1))
                .orElse(List.of());
    }

    /**
     * {@code Frame.GameOverFrame}'s own {@code VictoryResolution.kind()} to the {@code WIN-BG-*}
     * rule that produced it (see {@code Rejection.GameOver}). The bare tag is all a refusal needs —
     * a client wanting the full reasoning reads the frame's {@code resolution} through {@code
     * engine.view.PlayerView} instead.
     */
    private static RuleId victoryRuleId(VictoryKind kind) {
        return switch (kind) {
            case NORMAL -> RuleId.WIN_BG_020;
            case SPECIAL -> RuleId.WIN_BG_040;
            case END_GAME -> RuleId.WIN_BG_070;
            case ELIMINATION -> RuleId.WIN_BG_080;
            case SCENARIO -> RuleId.SCEN_BW_030;
        };
    }

    static DecideOutcome dispatch(GameState state, Catalog catalog, Command command) {
        return switch (command) {
            case Command.ChooseFaction choose -> SetupDecider.decideChooseFaction(state, catalog, choose);
            case Command.ChooseLeadershipCard choose ->
                    LeadershipDecider.decideChooseLeadershipCard(state, catalog, choose);
            case Command.UseSubtlePlanning use -> LeadershipDecider.decideUseSubtlePlanning(state, catalog, use);
            case Command.ChooseRegroupingResourceTokens choose ->
                    LeadershipDecider.decideChooseRegroupingResourceTokens(state, catalog, choose);
            case Command.UndepleteResourceCards undeplete ->
                    LeadershipDecider.decideUndepleteResourceCards(state, catalog, undeplete);
            case Command.MoveUnitsFromLeadershipCard move ->
                    LeadershipDecider.decideMoveUnitsFromLeadershipCard(state, catalog, move);
            case Command.UseConclaveFleetReaction use ->
                    LeadershipDecider.decideUseConclaveFleetReaction(state, catalog, use);
            case Command.BuildUnitOntoLeadershipCard build ->
                    LeadershipDecider.decideBuildUnitOntoLeadershipCard(state, catalog, build);
            case Command.UseWarpGateRelocation use -> LeadershipDecider.decideUseWarpGateRelocation(state, catalog, use);
            case Command.DeclineWarpGateRelocation decline ->
                    LeadershipDecider.decideDeclineWarpGateRelocation(state, decline);
            case Command.PlaceHero placeHero -> LeadershipDecider.decidePlaceHero(state, catalog, placeHero);
            case Command.PlaceFreeLeadershipUnit place ->
                    TerranLeadershipDecider.decidePlaceFreeLeadershipUnit(state, catalog, place);
            case Command.ChoosePsiDisruptorPlanet choose ->
                    TerranLeadershipDecider.decideChoosePsiDisruptorPlanet(state, catalog, choose);
            case Command.RetreatFromPsiDisruptor retreat ->
                    TerranLeadershipDecider.decideRetreatFromPsiDisruptor(state, catalog, retreat);
            case Command.UseReturnToAiur use -> StageThreeLeadershipDecider.decideUseReturnToAiur(state, catalog, use);
            case Command.UseUltimateSacrifice use ->
                    StageThreeLeadershipDecider.decideUseUltimateSacrifice(state, catalog, use);
            case Command.DeclineBonusOrderPlacement decline ->
                    StageThreeLeadershipDecider.decideDeclineBonusOrderPlacement(state, catalog, decline);
            case Command.RespawnHero respawn -> LeadershipDecider.decideRespawnHero(state, catalog, respawn);
            case Command.DeclineHeroRespawn decline -> LeadershipDecider.decideDeclineHeroRespawn(state, decline);
            case Command.ChooseHeroRetaliationTarget choose ->
                    HeroRetaliationDecider.decideChooseHeroRetaliationTarget(state, choose);
            case Command.DeclineHeroRetaliation decline ->
                    HeroRetaliationDecider.decideDeclineHeroRetaliation(state, decline);
            case Command.ResearchFreeHeroTechnology research ->
                    LeadershipDecider.decideResearchFreeHeroTechnology(state, catalog, research);
            case Command.DeclineFreeHeroTechnology decline ->
                    LeadershipDecider.decideDeclineFreeHeroTechnology(state, decline);
            case Command.SearchCombatDeck search -> LeadershipDecider.decideSearchCombatDeck(state, catalog, search);
            case Command.PlaceConquestPointToken place ->
                    LeadershipDecider.decidePlaceConquestPointToken(state, catalog, place);
            case Command.PlacePlanet placePlanet -> SetupDecider.decidePlacePlanet(state, catalog, placePlanet);
            case Command.PlaceBase placeBase -> SetupDecider.decidePlaceBase(state, catalog, placeBase);
            case Command.PlaceInstallation placeInstallation ->
                    SetupDecider.decidePlaceInstallation(state, catalog, placeInstallation);
            case Command.DeclineBasePlacement decline ->
                    SetupDecider.decideDeclineBasePlacement(state, catalog, decline);
            case Command.PlaceZAxisRoute place -> SetupDecider.decidePlaceZAxisRoute(state, catalog, place);
            case Command.ChooseScenarioEventCards choose ->
                    ScenarioDecider.decideChooseScenarioEventCards(state, catalog, choose);
            case Command.RepairBunker repair -> ScenarioDecider.decideRepairBunker(state, catalog, repair);
            case Command.PickUpScenarioItem pickUp -> ScenarioDecider.decidePickUpScenarioItem(state, pickUp);
            case Command.PlaceStartingForces place -> SetupDecider.decidePlaceStartingForces(state, catalog, place);
            case Command.PlaceOrder place -> PlanningDecider.decidePlaceOrder(state, catalog, place);
            case Command.UseDefendOrder use -> PlanningDecider.decideUseDefendOrder(state, catalog, use);
            case Command.MoveUnitForDefend move -> DefendDecider.decideMoveUnitForDefend(state, catalog, move);
            case Command.TransportUnitForDefend transport ->
                    DefendDecider.decideTransportUnitForDefend(state, catalog, transport);
            case Command.PassDefendMoveUnits pass -> DefendDecider.decidePassDefendMoveUnits(state, catalog, pass);
            case Command.RevealOrder reveal -> ExecutionDecider.decideRevealOrder(state, catalog, reveal);
            case Command.DeclineOrderRevealReaction decline ->
                    ExecutionDecider.decideDeclineOrderRevealReaction(state, decline);
            case Command.UseMaelstromReaction use -> ExecutionDecider.decideUseMaelstromReaction(state, catalog, use);
            case Command.ExecuteOrder execute -> ExecutionDecider.decideExecuteOrder(state, catalog, execute);
            case Command.TakeEventCardOption take -> ExecutionDecider.decideTakeEventCardOption(state, take);
            case Command.PassBuildStep pass -> BuildDecider.decidePassBuildStep(state, catalog, pass);
            case Command.BuildWorkers build -> BuildDecider.decideBuildWorkers(state, catalog, build);
            case Command.BuildTransport build -> BuildDecider.decideBuildTransport(state, catalog, build);
            case Command.BuildFreeWorker build -> BuildDecider.decideBuildFreeWorker(state, catalog, build);
            case Command.BuildFreeTransport build -> BuildDecider.decideBuildFreeTransport(state, catalog, build);
            case Command.BuildUnit build -> BuildDecider.decideBuildUnit(state, catalog, build);
            case Command.BuildBase build -> BuildDecider.decideBuildBase(state, catalog, build);
            case Command.PurchaseBuildingOrModule purchase ->
                    BuildDecider.decidePurchaseBuildingOrModule(state, catalog, purchase);
            case Command.DrawResearchCombatCards draw -> ResearchDecider.decideDrawResearchCombatCards(state, draw);
            case Command.PassResearchStep pass -> ResearchDecider.decidePassResearchStep(state, catalog, pass);
            case Command.PurchaseTechnology purchase -> ResearchDecider.decidePurchaseTechnology(state, catalog, purchase);
            case Command.ChooseSpecialResearchCapability choose ->
                    ResearchDecider.decideChooseSpecialResearchCapability(state, catalog, choose);
            case Command.MoveUnit move -> MobilizeDecider.decideMoveUnit(state, catalog, move);
            case Command.TransportUnit transport -> MobilizeDecider.decideTransportUnit(state, catalog, transport);
            case Command.LiftBase lift -> MobilizeDecider.decideLiftBase(state, catalog, lift);
            case Command.PassMobilizeStep pass -> MobilizeDecider.decidePassMobilizeStep(state, catalog, pass);
            case Command.PairSkirmish pair -> SkirmishArrangementDecider.decidePairSkirmish(state, catalog, pair);
            case Command.UnpairSkirmish unpair -> SkirmishArrangementDecider.decideUnpairSkirmish(state, unpair);
            case Command.ConfirmArrangement confirm ->
                    SkirmishArrangementDecider.decideConfirmArrangement(state, catalog, confirm);
            case Command.AssignSupport assign -> SkirmishArrangementDecider.decideAssignSupport(state, assign);
            case Command.UnassignSupport unassign ->
                    SkirmishArrangementDecider.decideUnassignSupport(state, unassign);
            case Command.ConfirmSupport confirm -> SkirmishArrangementDecider.decideConfirmSupport(state, confirm);
            case Command.UseDefensiveModule use ->
                    SkirmishArrangementDecider.decideUseDefensiveModule(state, catalog, use);
            case Command.PlaceStandardCard place ->
                    SkirmishArrangementDecider.decidePlaceStandardCard(state, catalog, place);
            case Command.PlaceReinforcementCard place ->
                    SkirmishArrangementDecider.decidePlaceReinforcementCard(state, catalog, place);
            case Command.PlaceCombatCardFromDeck place ->
                    SkirmishArrangementDecider.decidePlaceCombatCardFromDeck(state, catalog, place);
            case Command.UnplaceCombatCard unplace ->
                    SkirmishArrangementDecider.decideUnplaceCombatCard(state, catalog, unplace);
            case Command.ConfirmCardPlacement confirm ->
                    SkirmishArrangementDecider.decideConfirmCardPlacement(state, catalog, confirm);
            case Command.ResolveSkirmish resolve ->
                    SkirmishResolutionDecider.decideResolveSkirmish(state, catalog, resolve);
            case Command.ChooseSkirmishTarget choose ->
                    SkirmishResolutionDecider.decideChooseSkirmishTarget(state, catalog, choose);
            case Command.Retreat retreat -> BattleOutcomeDecider.decideRetreat(state, catalog, retreat);
            case Command.DestroyExcessUnits destroy ->
                    BattleOutcomeDecider.decideDestroyExcessUnits(state, catalog, destroy);
            case Command.UseInfestCommandCenterSwap use ->
                    BattleOutcomeDecider.decideUseInfestCommandCenterSwap(state, catalog, use);
            case Command.DeclineInfestCommandCenterSwap decline ->
                    BattleOutcomeDecider.decideDeclineInfestCommandCenterSwap(state, catalog, decline);
            case Command.ChooseEndOfDestroyUnitsCasualty choose ->
                    SkirmishResolutionDecider.decideChooseEndOfDestroyUnitsCasualty(state, catalog, choose);
            case Command.ChooseCollateralDamageTarget choose ->
                    SkirmishResolutionDecider.decideChooseCollateralDamageTarget(state, catalog, choose);
            case Command.ChooseForcedDestroyTarget choose ->
                    SkirmishResolutionDecider.decideChooseForcedDestroyTarget(state, catalog, choose);
            case Command.WithdrawCloakedUnit withdraw ->
                    BattleOutcomeDecider.decideWithdrawCloakedUnit(state, catalog, withdraw);
            case Command.DeclineCloakWithdrawal decline ->
                    BattleOutcomeDecider.decideDeclineCloakWithdrawal(state, catalog, decline);
            case Command.UseRecharge use -> SkirmishResolutionDecider.decideUseRecharge(state, catalog, use);
            case Command.DeclineRecharge decline ->
                    SkirmishResolutionDecider.decideDeclineRecharge(state, catalog, decline);
            case Command.UseStartOfBattleAbility use ->
                    BattleAbilityDecider.decideUseStartOfBattleAbility(state, catalog, use);
            case Command.ChooseStartOfBattleForcedDestroyTarget choose ->
                    BattleAbilityDecider.decideChooseStartOfBattleForcedDestroyTarget(state, catalog, choose);
            case Command.UseConsume use -> BattleAbilityDecider.decideUseConsume(state, catalog, use);
            case Command.PassStartOfBattleAbilities pass ->
                    BattleAbilityDecider.decidePassStartOfBattleAbilities(state, catalog, pass);
            case Command.UseEventCardStartOfBattleAbility use ->
                    BattleAbilityDecider.decideUseEventCardStartOfBattleAbility(state, catalog, use);
            case Command.UseRetreatEventCard use ->
                    BattleAbilityDecider.decideUseRetreatEventCard(state, catalog, use);
            case Command.UseGuardToken use -> BattleAbilityDecider.decideUseGuardToken(state, catalog, use);
            case Command.UseHeroStartOfBattleAbility use ->
                    BattleAbilityDecider.decideUseHeroStartOfBattleAbility(state, catalog, use);
            case Command.UseRecall use -> MobilizeDecider.decideUseRecall(state, catalog, use);
            case Command.ChooseSplashCasualty choose -> BattleDecider.decideChooseSplashCasualty(state, catalog, choose);
            case Command.DestroyUnit destroy -> decideDestroyUnit(state, destroy);
            case Command.DestroyBase destroy -> decideDestroyBase(state, destroy);
            case Command.DestroyTransport destroy -> decideDestroyTransport(state, destroy);
            case Command.PlayEventCard play -> EventCardDecider.decidePlayEventCard(state, catalog, play);
            case Command.DeclineEventCards decline -> EventCardDecider.decideDeclineEventCards(state, catalog, decline);
            case Command.ResolveDrawnEventCard resolve ->
                    EventCardDecider.decideResolveDrawnEventCard(state, catalog, resolve);
            case Command.DiscardCombatCards discard -> RegroupingDecider.decideDiscardCombatCards(state, catalog, discard);
            case Command.UseIndustrialStrategy use -> EventCardDecider.decideUseIndustrialStrategy(state, catalog, use);
            case Command.UseProgressiveStrategy use -> EventCardDecider.decideUseProgressiveStrategy(state, catalog, use);
            case Command.UseSpecializedStrategy use -> EventCardDecider.decideUseSpecializedStrategy(state, catalog, use);
            case Command.DeclineStrategyChoice decline ->
                    EventCardDecider.decideDeclineStrategyChoice(state, catalog, decline);
            case Command.UseAdaptiveStrategy use ->
                    SkirmishArrangementDecider.decideUseAdaptiveStrategy(state, catalog, use);
            case Command.ChooseAdaptiveStrategyCard choose ->
                    SkirmishArrangementDecider.decideChooseAdaptiveStrategyCard(state, catalog, choose);
            case Command.UsePreemptiveAction use -> EventCardDecider.decideUsePreemptiveAction(state, catalog, use);
            case Command.DeclinePreemptiveAction decline ->
                    EventCardDecider.decideDeclinePreemptiveAction(state, decline);
            case Command.UseUnexpectedAction use -> EventCardDecider.decideUseUnexpectedAction(state, catalog, use);
            case Command.DeclineUnexpectedAction decline ->
                    EventCardDecider.decideDeclineUnexpectedAction(state, catalog, decline);
            case Command.RotateOrderStack rotate -> PlanningDecider.decideRotateOrderStack(state, rotate);
            case Command.DeclineOrderStackRotation decline ->
                    PlanningDecider.decideDeclineOrderStackRotation(state, decline);
            case Command.UseDoubleTime use -> EventCardDecider.decideUseDoubleTime(state, catalog, use);
            case Command.UseDesperateMeasures use -> ExecutionDecider.decideUseDesperateMeasures(state, catalog, use);
            case Command.ExecuteOrderRemovingToken execute ->
                    ExecutionDecider.decideExecuteOrderRemovingToken(state, catalog, execute);
            case Command.Forfeit forfeit -> VariantDecider.decideForfeit(state, forfeit);
            case Command.Undo undo -> UndoDecider.decideUndo(state, undo);
            case Command.MoveFactionChoice move -> SetupDecider.decideMoveFactionChoice(state, move);
            case Command.TakeOwedResourceTokens take -> VariantDecider.decideTakeOwedResourceTokens(state, take);
        };
    }

    /**
     * {@code RuleId.EXEC_BG_070}: folds {@code events} against a local, never-externally-visible
     * copy of {@code preState}, then checks whether the resulting current player is obstructed —
     * repeating, appending a synthesized {@code Event.EventCardDrawn}/{@code
     * Event.ExecutionTurnAdvanced} pair each time, until landing on a player who genuinely has a
     * top-of-stack order (or the stack isn't in the Execution Phase at all, a no-op). The check
     * only ever fires when the stack's top frame is exactly a {@code Frame.ExecutionFrame} —
     * mid-Build ({@code Frame.BuildFrame} on top) means no turn transition has happened yet, so
     * there is nothing to check. A returning order can un-obstruct someone else (popping it exposes
     * a buried order underneath on a shared planet stack), which is exactly why this folds locally
     * step by step rather than judging every player's obstruction against the pre-command state at
     * once. Termination is provable: every order remaining anywhere has a top-of-stack owner who
     * is, by definition, not obstructed, so the cascade can run at most {@code turnOrder.size()}
     * synthesized steps before landing on that player; if no order remains anywhere, {@code
     * isObstructed} is false for everyone (its own zero-orders guard) and this loop halts
     * immediately as a no-op.
     *
     * <p>{@code RuleId.WIN_BG_100} extends the same loop with a second, higher-priority trigger: an
     * eliminated current player who still has an order remaining never gets a genuine turn, whether
     * or not he is classically "obstructed" — obstruction only judges burial, but an eliminated
     * player must be skipped even when his order sits fully reachable on top of its stack. The
     * "still has an order remaining" guard mirrors {@code ExecutionTurnQuery.isObstructed}'s own
     * zero-orders guard exactly, and for the same reason: an eliminated player who has already
     * discarded every order of his own must never re-trigger this branch, or {@code current} would
     * never move past him once nobody else has any order left either. When {@code current} is
     * eliminated, this discards at most one of his reachable orders per iteration ({@code
     * Event.OrderReturned}, "discarded without effect when it reaches the top") and advances with
     * no {@code Event.EventCardDrawn} penalty — {@code RuleId.WIN_BG_100} forbids affecting an
     * eliminated player at all, so no punitive draw is ever dealt to him. If none of his remaining
     * orders is currently reachable, nothing is discarded this pass; the loop still advances past
     * him, and any buried order of his is caught the next time the turn cycle reaches him.
     * Discarding his reachable order can itself be the Execution Phase's very last order returning
     * — unlike the classic obstruction branch, which never removes an order at all — so this checks
     * {@code ExecutionDecider.isLastOrderOfExecutionPhase} the same way {@link #closeOrderTail}
     * does for a genuine player-driven return, ending the phase ({@code Event.RegroupingPhaseBegan})
     * instead of advancing the turn when it fires.
     */
    private static List<Event> resolveObstruction(GameState preState, Catalog catalog, List<Event> events) {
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
                // RuleId.WIN_BG_100: forced return, never a genuine execution — always the 2-arg
                // Event.OrderReturned overload (toSpecialOrderPool = false), since the order's
                // ability was never used and SPO-BW-035's pool only ever sees an executed order.
                Event.OrderReturned returned = new Event.OrderReturned(order, state.orders().get(order).planet());
                result.add(returned);
                state = Applier.apply(state, returned);
                if (lastOrder) {
                    Event.RegroupingPhaseBegan began = new Event.RegroupingPhaseBegan(
                            TreePVector.from(EventCardDecider.strategyChoiceRoster(state, catalog)),
                            TreePVector.from(LeadershipChoiceQuery.pendingResourceTokenChoiceRoster(state, catalog)));
                    result.add(began);
                    state = Applier.apply(state, began);
                    List<Event> overmind = overmindConquestPointGrant(state, catalog);
                    result.addAll(overmind);
                    state = Applier.applyAll(state, overmind);
                } else {
                    Event.ExecutionTurnAdvanced advanced = new Event.ExecutionTurnAdvanced(
                            ExecutionTurnQuery.nextTurn(state, current, Optional.empty()));
                    result.add(advanced);
                    state = Applier.apply(state, advanced);
                }
            } else {
                PlayerId next = ExecutionTurnQuery.nextTurn(state, current, Optional.empty());
                List<Event> drawn = ScenarioDecider.drawEventCard(state, current);
                if (!drawn.isEmpty()) {
                    result.addAll(drawn);
                    state = Applier.applyAll(state, drawn);
                    List<Event> rebuilt = VariantDecider.rebuildEventDeck(state, catalog);
                    result.addAll(rebuilt);
                    state = Applier.applyAll(state, rebuilt);
                }
                Event.ExecutionTurnAdvanced advanced = new Event.ExecutionTurnAdvanced(next);
                result.add(advanced);
                state = Applier.apply(state, advanced);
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
     * GameState.orders()}'s own iteration order, to keep replay deterministic.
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
     * {@code RuleId.WIN_BG_090}/{@code RuleId.WIN_BG_080}: flags {@code Event.PlayerEliminated} for
     * every not-yet-eliminated player who had at least one base or unit in {@code before} and now
     * has none in {@code after} ({@code WinQuery.isEliminated}) — checked, via {@link
     * #fireAutoTransition}, first on every iteration of {@link #runAutoTransitions}'s loop, across
     * every phase, not just Regrouping Step 1, since a voluntary destroy command can already zero a
     * player out mid-Execution-Phase on its own. The "had one in {@code before}" half is
     * load-bearing, not redundant: a player who never had a base or unit at all must never read as
     * newly eliminated just because {@code decide} was called against him at all; only an actual
     * loss, mid-game, triggers {@code RuleId.WIN_BG_090}. Immediately after, checks {@code
     * RuleId.WIN_BG_080}: if exactly one non-eliminated player now remains, appends {@code
     * Event.GameEnded(ELIMINATION, {survivor})} — the sole survivor wins without waiting for
     * Regrouping. {@code before} is the state immediately prior to whatever just folded into {@code
     * after} — the reference {@link WinQuery#isEliminated} needs to tell a genuine loss apart from
     * "never had one." A player absent from {@code after.players()} entirely is skipped outright —
     * there is no {@code Player} record to flag. {@link RegroupingDecider} calls this directly
     * (package-private) for the one other place a command's own events can newly eliminate someone
     * against a *different* before/after pair than {@link #fireAutoTransition}'s own fixed {@code
     * preState}: Regrouping Step 1's automatic base/transport destruction, folded from inside
     * {@code RegroupingDecider.resolveSteps1Through7} itself, immediately after Step 1, so Step 6's
     * Normal Victory check already sees accurate {@code Player.eliminated} flags.
     */
    static List<Event> resolveEliminationAgainst(GameState before, GameState after) {
        List<PlayerId> remaining = new ArrayList<>();
        List<PlayerId> falling = new ArrayList<>();
        for (PlayerId playerId : RoundQuery.seatingOrder(after)) {
            Player player = after.players().get(playerId);
            if (player == null || player.eliminated()) {
                continue;
            }
            boolean falls = !WinQuery.isEliminated(before, playerId) && WinQuery.isEliminated(after, playerId);
            (falls ? falling : remaining).add(playerId);
        }
        if (remaining.isEmpty() && falling.size() > 1) {
            // Survival (RuleId.VAR_BW_200) can take the last bases of everybody left at one stroke.
            // Somebody has to win, and nobody among them lasted longer: they all do.
            return List.of(new Event.GameEnded(new VictoryResolution.Elimination(falling.get(0)),
                    VariantQuery.withTeammates(after, falling)));
        }
        List<Event> events = new ArrayList<>();
        falling.forEach(playerId -> events.add(new Event.PlayerEliminated(playerId)));
        WinQuery.eliminationVictoryWinner(Applier.applyAll(after, events)).ifPresent(survivor ->
                events.add(new Event.GameEnded(new VictoryResolution.Elimination(survivor),
                        VariantQuery.withTeammates(after, List.of(survivor)))));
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
     * conclusion: this is what lets Steps 9/10 fire the instant Step 8 has nothing left pending
     * (whether that's because the first part's own Step 8 opening act drew no cards for anyone this
     * round, or because a later {@code Command.PlayEventCard}/{@code Command.DeclineEventCards}/
     * {@code Command.DiscardCombatCards} just closed out the last player's turn there). A no-op
     * otherwise (mid-Build, mid-Execution, or any other frame shape), the same guarded-seam shape
     * {@code resolveObstruction} uses for its own Execution-Phase-only check.
     */
    private static List<Event> resolveRegroupingCascade(GameState preState, Catalog catalog, List<Event> events) {
        List<Event> result = new ArrayList<>(events);
        GameState state = Applier.applyAll(preState, events);
        if (!state.flow().stack().isEmpty()
                && state.flow().stack().get(0) instanceof Frame.RegroupingFrame regroupingFrame
                && regroupingFrame.step() == RegroupingStep.DESTROY_BASES_AND_TRANSPORTS
                && regroupingFrame.pendingStrategyChoices().isEmpty()
                && regroupingFrame.pendingResourceTokenChoices().isEmpty()) {
            List<Event> steps1Through7 = RegroupingDecider.resolveSteps1Through7(state, catalog);
            result.addAll(steps1Through7);
            state = Applier.applyAll(state, steps1Through7);
        }
        result.addAll(RegroupingDecider.resolveStepConclusions(state, catalog));
        return result;
    }

    /**
     * {@code RuleId.UNIT_BG_070}: {@code player} voluntarily destroys his own {@code unit} — legal
     * while he is executing an order, whichever order that is.
     */
    private static DecideOutcome decideDestroyUnit(GameState state, Command.DestroyUnit destroy) {
        Optional<Rejection> precondition = destroyPrecondition(state, destroy.player());
        if (precondition.isPresent()) {
            return new DecideOutcome.Refused(precondition.get());
        }
        Unit unit = state.units().get(destroy.unit());
        if (unit == null || !UnitQuery.controllerOf(unit).equals(destroy.player())) {
            return new DecideOutcome.Refused(
                    new Rejection.UnitNotOwnedByPlayer(destroy.unit(), RuleId.UNIT_BG_070));
        }
        return new DecideOutcome.Decided(List.of(new Event.UnitDestroyed(
                destroy.player(), destroy.unit(), new UnitLossCause.GivenUp(false))));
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
        if (ScenarioQuery.isUnplayedOvermind(state, destroy.player())) {
            return new DecideOutcome.Refused(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_580));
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
        if (ScenarioQuery.isUnplayedOvermind(state, destroy.player())) {
            return new DecideOutcome.Refused(new Rejection.ForbiddenInScenario(RuleId.SCEN_BW_560));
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
     * clause; see {@code Command.DestroyUnit}'s Javadoc), and one of his orders must be under
     * execution: a revealed order not yet executed does not count.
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
        boolean executing = state.flow().stack().stream().anyMatch(frame -> frame instanceof Frame.BuildFrame
                || frame instanceof Frame.MobilizeFrame || frame instanceof Frame.ResearchFrame);
        return executing ? Optional.empty() : Optional.of(new Rejection.WrongPhase(RuleId.UNIT_BG_070));
    }

    /**
     * The {@code Frame.ExecutionFrame} currently on the flow stack, if the Execution Phase has
     * begun — found by scanning the stack rather than assuming it's on top, since {@code
     * Frame.BuildFrame} is the one frame shape that can currently sit above it.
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
