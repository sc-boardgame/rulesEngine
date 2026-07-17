package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.EventCardDef;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.SetupQuery;
import engine.reduce.applier.Applier;
import engine.rng.Prng;
import engine.rules.RuleId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.Rng;
import engine.state.SetupStep;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Setup-Phase rule evaluation, pre-galaxy ({@code SET-BG-*}, up to {@code SET-BG-080}'s galaxy
 * handoff, docs/plans/m6-setup-galaxy-plan.md's M6.3): {@code SetupStep.DETERMINE_FIRST_PLAYER}/
 * {@code ASSEMBLE_EVENT_DECK} are zero-player-agency auto-cascades, mirroring {@code
 * RegroupingDecider}'s Steps 1–4 (M5.3); {@code CHOOSE_FACTIONS} is the phase's one genuinely
 * interactive step, driven by {@link Command.ChooseFaction}.
 *
 * <p>Unlike every prior phase's own auto-cascade, {@link #resolveAutoSteps} is folded in from
 * {@link Decider#decide}'s dispatch seam <em>both before and after</em> the command-specific
 * branch runs, not only after it (M4.7's {@code resolveObstruction}/M5.6's {@code
 * resolveStepConclusions} precedent). This is a genuinely new shape, forced by a fact no earlier
 * milestone had to face: {@code Frame.SetupFrame} at {@code DETERMINE_FIRST_PLAYER} is the very
 * first frame any game's flow stack ever holds, pushed by {@code GameState.newGame}'s bootstrap
 * factory directly, with no prior command to have produced it — so nothing would ever resolve
 * {@code SET-BG-010} at all if this cascade only ever ran after a command's own events (there is
 * no earlier command). Calling the same idempotent, no-op-unless-genuinely-at-this-juncture helper
 * before dispatch too closes that gap without adding a fourth {@code Engine} method or a
 * command-less "tick": {@code Decider.decide}'s pre-dispatch call advances a fresh bootstrap past
 * {@code DETERMINE_FIRST_PLAYER} so the very first command ever sent (necessarily {@code
 * Command.ChooseFaction}, the only interactive command Setup offers) is decided against a state
 * where {@code Flow.firstPlayer} already holds the real, randomly-determined answer — exactly what
 * {@code Engine.legalCommands} needs too, since it calls {@code Decider.decide} directly per
 * candidate command with no seam of its own to pre-resolve anything.
 */
final class SetupDecider {

    private SetupDecider() {
    }

    /**
     * {@code RuleId.SET_BG_020}: {@code command.player()} claims {@code command.faction()} — legal
     * only while {@code Frame.SetupFrame} sits at {@code SetupStep.CHOOSE_FACTIONS} (never observed
     * at {@code DETERMINE_FIRST_PLAYER} in practice, since {@link Decider#decide}'s pre-dispatch
     * cascade always resolves that step first) and only for whoever {@link
     * SetupQuery#currentFactionChooser} names next. Bundles {@code RuleId.BLG_BG_060}'s starting
     * building onto the same {@code Event.FactionChosen} ({@code Applier}'s job to install); also
     * emits {@code Event.SetupStepAdvanced(ASSEMBLE_EVENT_DECK)} alongside it when {@code
     * command.player()} is the last of {@code Flow.turnOrder} to choose, the same "decide computes
     * the phase-step transition, not Applier" shape {@code Event.ExecutionPhaseBegan} riding
     * alongside the round's last {@code Event.OrderPlaced} already established.
     */
    static Decider.DecideOutcome decideChooseFaction(GameState state, Catalog catalog, Command.ChooseFaction command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.SET_BG_020));
        }
        if (setupFrame.step() != SetupStep.CHOOSE_FACTIONS) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongSetupStep(setupFrame.step(), RuleId.SET_BG_020));
        }
        Optional<PlayerId> expected = SetupQuery.currentFactionChooser(state);
        if (expected.isEmpty() || !expected.get().equals(command.player())) {
            PlayerId who = expected.orElse(command.player());
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(who, command.player(), RuleId.SET_BG_020));
        }
        if (SetupQuery.isFactionClaimed(state, command.faction())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.FactionAlreadyClaimed(command.faction(), RuleId.SET_BG_020));
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.FactionChosen(command.player(), command.faction()));
        boolean lastChooser = state.players().size() + 1 == state.flow().turnOrder().size();
        if (lastChooser) {
            events.add(new Event.SetupStepAdvanced(SetupStep.ASSEMBLE_EVENT_DECK));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * Folds every zero-player-agency Setup step currently open, in order, until landing on {@code
     * CHOOSE_FACTIONS} (awaiting commands) or past this milestone's own scope ({@code
     * DRAW_PLANETS}, M6.4) — a no-op the instant the stack's root frame isn't a {@code
     * Frame.SetupFrame} at one of those two auto-steps at all, the same "cheap no-op unless
     * genuinely at this juncture" shape every other cascade seam in this package uses.
     */
    static List<Event> resolveAutoSteps(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        GameState current = state;
        while (!current.flow().stack().isEmpty()
                && current.flow().stack().get(0) instanceof Frame.SetupFrame setupFrame) {
            List<Event> step = switch (setupFrame.step()) {
                case DETERMINE_FIRST_PLAYER -> determineFirstPlayer(current);
                case ASSEMBLE_EVENT_DECK -> assembleEventDeck(current, catalog);
                default -> null;
            };
            if (step == null) {
                break;
            }
            events.addAll(step);
            current = Applier.applyAll(current, step);
        }
        return events;
    }

    /**
     * {@code RuleId.SET_BG_010}: randomly draws one index into {@code Flow.turnOrder} for the
     * game's first player, then advances the step cursor to {@code CHOOSE_FACTIONS}.
     */
    private static List<Event> determineFirstPlayer(GameState state) {
        PVector<PlayerId> turnOrder = state.flow().turnOrder();
        Prng.IntDraw draw = Prng.nextInt(state.rng(), turnOrder.size());
        PlayerId firstPlayer = turnOrder.get(draw.value());
        return List.of(
                new Event.FirstPlayerDetermined(firstPlayer, draw.next()),
                new Event.SetupStepAdvanced(SetupStep.CHOOSE_FACTIONS));
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: shuffles each
     * of the three {@code Stage} groups independently, removes {@code
     * Catalog.eventDeckRemovalCounts.get(playerCount)} random cards from the Stage I and Stage II
     * groups each (one shuffle-then-truncate per group covers both facts at once — an
     * implementation detail, not a rule), stacks Stage I on top, Stage II in the middle, Stage III
     * on the bottom, then advances the step cursor to {@code DRAW_PLANETS}.
     */
    private static List<Event> assembleEventDeck(GameState state, Catalog catalog) {
        int playerCount = state.flow().turnOrder().size();
        int removalCount = catalog.eventDeckRemovalCounts().getOrDefault(playerCount, 0);

        Shuffled stageI = shuffle(state.rng(), cardsOfStage(catalog, Stage.I));
        Shuffled stageII = shuffle(stageI.next(), cardsOfStage(catalog, Stage.II));
        Shuffled stageIII = shuffle(stageII.next(), cardsOfStage(catalog, Stage.III));

        List<EventCardId> keptStageI = stageI.cards().subList(0, stageI.cards().size() - removalCount);
        List<EventCardId> keptStageII = stageII.cards().subList(0, stageII.cards().size() - removalCount);

        List<EventCardId> deck = new ArrayList<>();
        deck.addAll(keptStageI);
        deck.addAll(keptStageII);
        deck.addAll(stageIII.cards());

        Event.EventDeckAssembled assembled = new Event.EventDeckAssembled(TreePVector.from(deck), stageIII.next());
        return List.of(assembled, new Event.SetupStepAdvanced(SetupStep.DRAW_PLANETS));
    }

    /** Every {@code EventCardId} of {@code stage} in the catalog, in deterministic id order. */
    private static List<EventCardId> cardsOfStage(Catalog catalog, Stage stage) {
        List<EventCardId> ids = new ArrayList<>();
        for (Map.Entry<EventCardId, EventCardDef> entry : catalog.eventCards().entrySet()) {
            if (entry.getValue().stage() == stage) {
                ids.add(entry.getKey());
            }
        }
        ids.sort(Comparator.comparingInt(EventCardId::index));
        return ids;
    }

    /** A shuffled copy of {@code items} plus the {@link Rng} advanced past every draw the shuffle consumed. */
    private record Shuffled(List<EventCardId> cards, Rng next) {
    }

    /** An in-place Fisher–Yates shuffle over a fresh copy of {@code items}, deterministic given {@code rng}. */
    private static Shuffled shuffle(Rng rng, List<EventCardId> items) {
        List<EventCardId> mutable = new ArrayList<>(items);
        Rng current = rng;
        for (int i = mutable.size() - 1; i > 0; i--) {
            Prng.IntDraw draw = Prng.nextInt(current, i + 1);
            current = draw.next();
            Collections.swap(mutable, i, draw.value());
        }
        return new Shuffled(mutable, current);
    }
}
