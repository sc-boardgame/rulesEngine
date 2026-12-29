package engine.reduce.decider;

import engine.catalog.Catalog;
import engine.catalog.DesperateAlliance;
import engine.catalog.CardDef;
import engine.catalog.Faction;
import engine.catalog.InstallationDefId;
import engine.catalog.LeadershipCardDef;
import engine.catalog.PlanetDef;
import engine.catalog.PlanetDefId;
import engine.catalog.ScenarioDef;
import engine.catalog.ScenarioForce;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.catalog.UnitDefId;
import engine.catalog.UnitType;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.AreaRestrictionQuery;
import engine.query.CatalogAvailabilityQuery;
import engine.query.ComponentLimitQuery;
import engine.query.ConstructionQuery;
import engine.query.FactionSheetQuery;
import engine.query.GalaxyPlacementQuery;
import engine.query.GridCoordinate;
import engine.query.LeadershipChoiceQuery;
import engine.query.RoundQuery;
import engine.query.ScenarioQuery;
import engine.query.SetupQuery;
import engine.query.VariantQuery;
import engine.reduce.applier.Applier;
import engine.rng.Prng;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.CardId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.Planet;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.ResourceCardId;
import engine.state.Rng;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import engine.state.TransportId;
import engine.state.UnitId;
import java.util.ArrayList;
import java.util.Collections;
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
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Setup-Phase rule evaluation ({@code SET-BG-*}/{@code GAL-BG-*}): {@code
 * SetupStep.DETERMINE_FIRST_PLAYER}/{@code ASSEMBLE_EVENT_DECK}/{@code DRAW_PLANETS} are all
 * zero-player-agency auto-cascades, mirroring {@code RegroupingDecider}'s Steps 1–4; {@code
 * CHOOSE_FACTIONS} is interactive, driven by {@link Command.ChooseFaction}; {@code
 * PLACE_PLANETS_ROUND_1}/{@code PLACE_PLANETS_ROUND_2} are interactive turn cycles driven by
 * {@link Command.PlacePlanet}/{@link Command.PlaceBase}/{@link Command.DeclineBasePlacement},
 * with only their own round-completion transition auto-folded (see {@link
 * #maybeAdvancePastRound}).
 *
 * <p>Unlike every other phase's own auto-cascade, {@link #resolveAutoSteps} is folded in from
 * {@link Decider#decide}'s dispatch seam <em>both before and after</em> the command-specific
 * branch runs, not only after it. This is a genuinely different shape, forced by a fact no other
 * phase has to face: {@code Frame.SetupFrame} at {@code DETERMINE_FIRST_PLAYER} is the very first
 * frame any game's flow stack ever holds, pushed by {@code GameState.newGame}'s bootstrap factory
 * directly, with no prior command to have produced it — so nothing would ever resolve {@code
 * SET-BG-010} at all if this cascade only ever ran after a command's own events (there is no
 * earlier command). Calling the same idempotent, no-op-unless-genuinely-at-this-juncture helper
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
        if (!ScenarioQuery.isFactionInGame(state, command.faction())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.FactionNotInScenario(command.faction(), RuleId.SCEN_BW_020));
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.FactionChosen(command.player(), command.faction()));
        boolean lastChooser = state.players().size() + 1 == state.flow().turnOrder().size();
        if (lastChooser) {
            state.ruleset().scenario().ifPresent(def -> {
                events.add(ScenarioDecider.seatPlayers(Applier.applyAll(state, events), def));
                events.addAll(ScenarioDecider.seatUnplayedOvermind(def));
            });
            events.add(new Event.SetupStepAdvanced(SetupStep.ASSEMBLE_EVENT_DECK));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /** {@code RuleId.VAR_BG_160}: {@code command.player()} joins those who choose their faction last, or leaves them. */
    static Decider.DecideOutcome decideMoveFactionChoice(GameState state, Command.MoveFactionChoice command) {
        PlayerId player = command.player();
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.VAR_BG_160));
        }
        if (setupFrame.step() != SetupStep.CHOOSE_FACTIONS) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongSetupStep(setupFrame.step(), RuleId.VAR_BG_160));
        }
        if (!VariantQuery.letsAisChooseFactionsLast(state) || !state.flow().turnOrder().contains(player)
                || state.players().containsKey(player)
                || SetupQuery.choosesFactionLast(state, player) == command.last()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.FactionChoiceNotMovable(player, RuleId.VAR_BG_160));
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.FactionChoiceMoved(player, command.last())));
    }

    /**
     * Folds every zero-player-agency Setup step currently open, in order, until landing on {@code
     * CHOOSE_FACTIONS} (awaiting commands) or a step past this milestone's own scope — a no-op the
     * instant the stack's root frame isn't a {@code Frame.SetupFrame} at one of those auto-steps at
     * all, the same "cheap no-op unless genuinely at this juncture" shape every other cascade seam
     * in this package uses. {@code PLACE_PLANETS_ROUND_1}/{@code PLACE_PLANETS_ROUND_2} are
     * genuinely interactive steps, not auto-steps — {@link #maybeAdvancePastRound} only ever
     * produces the step-cursor transition itself, the instant every player has finished the round
     * (including any pending base decision), and otherwise returns {@code null} just like every
     * other case here, awaiting a command.
     */
    static List<Event> resolveAutoSteps(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        GameState current = state;
        while (!current.flow().stack().isEmpty()
                && current.flow().stack().get(0) instanceof Frame.SetupFrame setupFrame) {
            List<Event> step = switch (setupFrame.step()) {
                case DETERMINE_FIRST_PLAYER -> determineFirstPlayer(current);
                case ASSEMBLE_EVENT_DECK -> assembleEventDeck(current, catalog);
                case CHOOSE_STAGE_I_LEADERSHIP_CARDS -> resolveLeadershipChoiceStep(current, catalog, setupFrame);
                case DRAW_PLANETS -> drawPlanets(current, catalog);
                case CHOOSE_FACTIONS -> VariantQuery.dealsFactions(current) ? dealFactions(current) : null;
                case PLACE_PLANETS_ROUND_1 ->
                        maybeAdvancePastRound(current, setupFrame, SetupStep.PLACE_PLANETS_ROUND_2);
                case PLACE_PLANETS_ROUND_2 -> maybeAdvancePastRound(current, setupFrame,
                        VariantQuery.placesThirdPlanet(current)
                                ? SetupStep.PLACE_PLANETS_ROUND_3 : SetupStep.PLACE_Z_AXIS_ROUTES);
                case PLACE_PLANETS_ROUND_3 ->
                        maybeAdvancePastRound(current, setupFrame, SetupStep.PLACE_Z_AXIS_ROUTES);
                case PLACE_Z_AXIS_ROUTES -> resolveZAxisRouteStep(current, catalog, setupFrame);
                case PLACE_STARTING_FORCES -> resolveStartingForcesStep(current, setupFrame);
                case SPLIT_DECKS -> splitFactionDecks(current, catalog);
                case DRAW_STARTING_HANDS -> drawStartingHands(current, catalog);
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
     * {@code RuleId.VAR_BW_160}/{@code RuleId.VAR_BG_060}: deals every seat a random faction off one
     * shuffle, in seating order, so nobody chooses ({@code RuleId.SET_BG_020}'s "or randomly
     * determines") and Setup moves straight on.
     */
    private static List<Event> dealFactions(GameState state) {
        Shuffled<Faction> shuffled = shuffle(state.rng(), List.of(Faction.values()));
        List<Event> events = new ArrayList<>();
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            events.add(new Event.FactionDealt(player, shuffled.items().get(events.size()), shuffled.next()));
        }
        events.add(new Event.SetupStepAdvanced(SetupStep.ASSEMBLE_EVENT_DECK));
        return events;
    }

    /**
     * {@code RuleId.SET_BG_050}/{@code RuleId.SET_BG_060}/{@code RuleId.SET_BG_070}: shuffles each
     * of the three {@code Stage} groups independently, removes {@code
     * Catalog.eventDeckRemovalCounts.get(playerCount)} random cards from the Stage I and Stage II
     * groups each (one shuffle-then-truncate per group covers both facts at once — an
     * implementation detail, not a rule), stacks Stage I on top, Stage II in the middle, Stage III
     * on the bottom, then advances the step cursor to {@code SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS}
     * under Brood War ({@code SET-BW-075}) or straight to {@code DRAW_PLANETS} under the base game.
     * Under Brood War the pool also holds the seven Brood War designs ({@code RuleId.SET_BW_009},
     * filtered by {@code EventCardDef.availability}) and the removal count is
     * {@code RuleId.SET_BW_065}'s table instead of {@code SET-BG-060}'s.
     */
    private static List<Event> assembleEventDeck(GameState state, Catalog catalog) {
        Optional<ScenarioDef> scenario = state.ruleset().scenario();
        if (scenario.isPresent()) {
            return ScenarioDecider.assembleEventDeck(state, catalog, scenario.get());
        }
        int playerCount = state.flow().turnOrder().size();
        // SET-BW-065 supersedes SET-BG-060's table under Brood War.
        Map<Integer, Integer> removalCounts = state.ruleset().broodWar()
                ? catalog.broodWarEventDeckRemovalCounts()
                : catalog.eventDeckRemovalCounts();
        int removalCount = removalCounts.getOrDefault(playerCount, 0);
        if (VariantQuery.withoutLeadershipCards(state)) {
            // RuleId.VAR_BW_190: "remove one fewer than the normal number of random cards", having
            // already set the three cards about Leadership cards aside (cardsOfStage).
            removalCount = Math.max(0, removalCount - 1);
        }

        Shuffled<EventCardId> stageI = shuffle(state.rng(), cardsOfStage(state, catalog, Stage.I));
        Shuffled<EventCardId> stageII = shuffle(stageI.next(), cardsOfStage(state, catalog, Stage.II));
        Shuffled<EventCardId> stageIII = shuffle(stageII.next(), cardsOfStage(state, catalog, Stage.III));

        List<EventCardId> keptStageI = stageI.items().subList(0, stageI.items().size() - removalCount);
        List<EventCardId> keptStageII = stageII.items().subList(0, stageII.items().size() - removalCount);

        List<EventCardId> deck = new ArrayList<>();
        deck.addAll(keptStageI);
        deck.addAll(keptStageII);
        deck.addAll(stageIII.items());

        Event.EventDeckAssembled assembled = new Event.EventDeckAssembled(TreePVector.from(deck), stageIII.next());
        SetupStep nextStep =
                state.ruleset().broodWar() ? SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS : SetupStep.DRAW_PLANETS;
        return List.of(assembled, new Event.SetupStepAdvanced(nextStep));
    }

    /**
     * Every {@code EventCardId} of {@code stage} among {@link SetupQuery#eventCardsInGame}, in
     * deterministic id order.
     */
    private static List<EventCardId> cardsOfStage(GameState state, Catalog catalog, Stage stage) {
        List<EventCardId> ids = new ArrayList<>();
        SetupQuery.eventCardsInGame(state, catalog).forEach((id, def) -> {
            if (def.stage() == stage) {
                ids.add(id);
            }
        });
        ids.sort(Comparator.comparingInt(EventCardId::index));
        return ids;
    }

    /**
     * {@code RuleId.GAL_BG_010}/{@code RuleId.GAL_BG_020}: shuffles the full planet-token pool
     * ({@code CatalogAvailabilityQuery.reachable(state, catalog.planets())} — a base-game game's
     * own pool stays exactly the 12 base-game planets, never one of BW1's 6 Brood War additions —
     * {@code GAL-BG-010}'s "randomize the planet tokens"), then deals two consecutive planets to
     * each player in seating order from {@code Flow.firstPlayer} ("starting with the first player
     * and proceeding clockwise, each player draws two planet tokens"), or three under {@code
     * RuleId.VAR_BW_180}/{@code RuleId.VAR_BW_185}. Every planet past those is left undrawn — {@code
     * GAL-BG-020}'s "return... to the box" needs no fold, per {@code Event.PlanetsDrawn}'s own Javadoc. {@code areaCounts} carries {@code
     * PlanetDef.areaCount()} for exactly the drawn planets, the one {@code Catalog} fact {@code
     * Applier} needs and cannot look up itself. Advances the step cursor to {@code
     * PLACE_PLANETS_ROUND_1}. Emperor Arcturus I's own holder (F15), if his printed power was
     * exercised, already received his own two planets directly — folded eagerly by {@code
     * LeadershipDecider} while resolving the Stage I roster, ahead of this step — so both are
     * excluded from the shuffle pool here and he himself is skipped in the deal below (derived
     * live off {@code state.planets()}, never a stored flag: {@code Planet.inPlayerHand} already
     * carries the fact this step needs).
     */
    private static List<Event> drawPlanets(GameState state, Catalog catalog) {
        Optional<ScenarioDef> scenario = state.ruleset().scenario();
        if (scenario.isPresent()) {
            return ScenarioDecider.layOutGalaxy(state, catalog, scenario.get());
        }
        Set<PlanetDefId> alreadyAssigned = new HashSet<>();
        Set<PlayerId> alreadyDealt = new HashSet<>();
        for (Planet planet : state.planets().values()) {
            planet.inPlayerHand().ifPresent(owner -> {
                alreadyAssigned.add(new PlanetDefId(planet.id().name()));
                alreadyDealt.add(owner);
            });
        }

        List<PlanetDefId> pool =
                new ArrayList<>(CatalogAvailabilityQuery.reachable(state, catalog.planets()).keySet());
        pool.removeAll(alreadyAssigned);
        pool.sort(Comparator.comparing(PlanetDefId::name));
        Shuffled<PlanetDefId> shuffled = shuffle(state.rng(), pool);
        List<PlanetDefId> drawOrder = shuffled.items();

        Map<PlayerId, PVector<PlanetDefId>> hands = new LinkedHashMap<>();
        Map<PlanetDefId, Integer> areaCounts = new LinkedHashMap<>();
        int index = 0;
        for (PlayerId player : RoundQuery.seatingOrder(state)) {
            if (alreadyDealt.contains(player)) {
                continue;
            }
            PVector<PlanetDefId> hand =
                    TreePVector.from(drawOrder.subList(index, index + VariantQuery.startingPlanetsDealt(state)));
            index += hand.size();
            hands.put(player, hand);
            for (PlanetDefId planet : hand) {
                areaCounts.put(planet, catalog.planets().get(planet).areaCount());
            }
        }

        Event.PlanetsDrawn drawn = new Event.PlanetsDrawn(hands, areaCounts, shuffled.next());
        return List.of(drawn, new Event.SetupStepAdvanced(SetupStep.PLACE_PLANETS_ROUND_1));
    }

    /**
     * {@code RuleId.GAL_BG_070}/{@code RuleId.GAL_BG_080}: {@code null} unless {@code setupFrame}'s
     * round is genuinely finished — no {@code Frame.SetupFrame.pendingBaseDecision} pending, and
     * every seated player has placed one planet a round so far. Otherwise the same "awaiting a
     * command" no-op every other {@code resolveAutoSteps} branch returns. Planets dealt only to
     * choose from go back to the box after the last round ({@code RuleId.VAR_BW_180}). When {@code
     * nextStep} is
     * {@code SetupStep.PLACE_Z_AXIS_ROUTES}, also folds {@code Event.ZAxisRoutePlacementBegan} with
     * the fresh step's own seating-order schedule ({@code GAL-BG-100}) — the content event leads,
     * the generic step-advance trails, mirroring {@code determineFirstPlayer}/{@code drawPlanets}'s
     * own event-ordering convention.
     */
    private static List<Event> maybeAdvancePastRound(
            GameState state, Frame.SetupFrame setupFrame, SetupStep nextStep) {
        if (setupFrame.pendingBaseDecision().isPresent()) {
            return null;
        }
        int leftInHand = VariantQuery.startingPlanetsDealt(state) - SetupQuery.planetPlacementRound(setupFrame.step());
        for (PlayerId player : state.flow().turnOrder()) {
            if (SetupQuery.planetsStillInHand(state, player) != leftInHand) {
                return null;
            }
        }
        List<Event> events = new ArrayList<>();
        if (nextStep == SetupStep.PLACE_Z_AXIS_ROUTES) {
            PSet<PlanetId> unplaced = HashTreePSet.empty();
            for (Planet planet : state.planets().values()) {
                if (planet.inPlayerHand().isPresent()) {
                    unplaced = unplaced.plus(planet.id());
                }
            }
            if (!unplaced.isEmpty()) {
                events.add(new Event.UnplacedPlanetsReturned(unplaced));
            }
            events.add(new Event.ZAxisRoutePlacementBegan(RoundQuery.seatingOrder(state)));
        }
        events.add(new Event.SetupStepAdvanced(nextStep));
        return events;
    }

    /**
     * {@code RuleId.SET_BW_075}: {@code null} while nobody has chosen for {@code Stage.I} yet and no
     * roster is open — this branch opens one ({@code LeadershipDecider.openChoice}), and the loop
     * immediately re-enters this same case to find it present, correctly falling through to the
     * "awaiting real {@code Command.ChooseLeadershipCard}s" no-op below. Once every seat's own
     * {@code Player.chosenLeadershipCards} carries a Stage I entry ({@code LeadershipChoiceQuery
     * .alreadyChosenForStage} — the same derived fact {@code LEAD-BW-030}'s Regrouping-side skip
     * reads, BW3.5), advances the step cursor to {@code SetupStep.DRAW_PLANETS}.
     *
     * <p>The step is also advanced when no seat could answer a roster at all ({@code
     * LeadershipChoiceQuery.awaitingChoiceFor} is empty) — the same guard {@code REGR-BW-107}'s own
     * Regrouping-side step carries, for the same reason: opening a roster nobody can drain stops
     * the game dead. Unreachable in practice today (every faction has offerable Stage I cards), so
     * this changes no real game; it exists so the two step implementations state the same rule.
     */
    private static List<Event> resolveLeadershipChoiceStep(
            GameState state, Catalog catalog, Frame.SetupFrame setupFrame) {
        if (VariantQuery.withoutLeadershipCards(state)) {
            return dealSpecialVictoryCards(state, catalog);
        }
        if (LeadershipChoiceQuery.alreadyChosenForStage(state, Stage.I)) {
            return List.of(new Event.SetupStepAdvanced(SetupStep.DRAW_PLANETS));
        }
        if (setupFrame.pendingLeadershipChoice().isPresent()) {
            return null;
        }
        if (LeadershipChoiceQuery.awaitingChoiceFor(state, catalog, Stage.I).isEmpty()) {
            return List.of(new Event.SetupStepAdvanced(SetupStep.DRAW_PLANETS));
        }
        return LeadershipDecider.openChoice(state, catalog, Stage.I);
    }

    /**
     * {@code RuleId.VAR_BW_190}: "each player begins the game with his special-victory Leadership
     * card", which also lists his starting units ({@code RuleId.GAL_BW_145}). It reaches him through
     * the same event a chosen card is revealed by.
     */
    private static List<Event> dealSpecialVictoryCards(GameState state, Catalog catalog) {
        PMap<PlayerId, LeadershipCardId> dealt = HashTreePMap.empty();
        for (Player player : state.players().values()) {
            LeadershipCardId card = catalog.leadershipCards().entrySet().stream()
                    .filter(entry -> entry.getKey().faction() == player.faction()
                            && entry.getValue().specialVictoryTrait())
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElseThrow();
            dealt = dealt.plus(player.id(), card);
        }
        return List.of(
                new Event.LeadershipCardsRevealed(Stage.I, dealt, HashTreePSet.from(dealt.keySet())),
                new Event.SetupStepAdvanced(SetupStep.DRAW_PLANETS));
    }

    /**
     * {@code RuleId.GAL_BG_100}/{@code RuleId.GAL_BG_120}: {@code null} while {@code player} still
     * has at least one legal {@code Command.PlaceZAxisRoute} pair available ({@code
     * GalaxyPlacementQuery.anyZAxisPlacementPossible}) — the same "awaiting a command" no-op every
     * other {@code resolveAutoSteps} branch returns. Otherwise folds the forced {@code
     * Event.ZAxisRouteUnplaceable} automatically ({@code GAL-BG-120}), or, once the pending queue is
     * fully empty, advances the step cursor to {@code SetupStep.PLACE_STARTING_FORCES}.
     */
    private static List<Event> resolveZAxisRouteStep(GameState state, Catalog catalog, Frame.SetupFrame setupFrame) {
        PVector<PlayerId> pending = setupFrame.pendingZAxisRoutePlacement();
        if (pending.isEmpty()) {
            return List.of(new Event.SetupStepAdvanced(SetupStep.PLACE_STARTING_FORCES));
        }
        if (GalaxyPlacementQuery.anyZAxisPlacementPossible(state, catalog)) {
            return null;
        }
        return List.of(new Event.ZAxisRouteUnplaceable(pending.get(0)));
    }

    /**
     * {@code RuleId.GAL_BG_140}: {@code null} while {@code setupFrame.pendingInstallationDecision()}
     * is present ({@code RuleId.INST_BW_010}, BW4.4 — mirrors {@link #maybeAdvancePastRound}'s own
     * explicit {@code pendingBaseDecision} check, since {@code SetupQuery
     * .currentStartingForcesPlacer} itself reads empty for the same reason and can't be used alone
     * to distinguish "awaiting a decision" from "genuinely done") or while {@code
     * SetupQuery.currentStartingForcesPlacer} still names someone — the same "awaiting a command"
     * no-op every other {@code resolveAutoSteps} branch returns. Otherwise every seat has placed
     * his starting forces (and any pending installation), so advances the step cursor to {@code
     * SetupStep.SPLIT_DECKS}.
     */
    private static List<Event> resolveStartingForcesStep(GameState state, Frame.SetupFrame setupFrame) {
        if (setupFrame.pendingInstallationDecision().isPresent() || setupFrame.pendingBaseDecision().isPresent()) {
            return null;
        }
        if (ScenarioQuery.isScenario(state)) {
            return ScenarioDecider.resolveStartingForcesStep(state, setupFrame);
        }
        if (SetupQuery.currentStartingForcesPlacer(state).isPresent()) {
            return null;
        }
        return List.of(new Event.SetupStepAdvanced(SetupStep.SPLIT_DECKS));
    }

    /**
     * {@code RuleId.SET_BG_090}: for every seated player, partitions {@code
     * catalog.factionCardPool().get(player.faction())} into a technology deck (every {@code
     * CardDef.TechnologyCard}) and a combat draw pile (every remaining {@code CardDef.CombatCard})
     * — a deterministic catalog read, no RNG involved. {@code catalog.factionCardPool()} holds a
     * faction's full physical pool across both rulesets ({@code docs/architecture.md §11}: {@code
     * Catalog} never shrinks or forks), so each card is first gated through {@link
     * CatalogAvailabilityQuery#isReachable} — a base-game game never deals a {@code
     * BROOD_WAR_ONLY} replacement, and a Brood War game never deals a {@code BASE_ONLY} card
     * {@code SET-BW-006}/{@code 007} removed (`docs/plans/bw9-combat-technology-cards-plan.md`
     * BW9.2). One {@code Event.FactionDecksSplit} per player (see that event's own Javadoc for why
     * it's per-player rather than a shared pool), in {@code RoundQuery.seatingOrder}, then advances
     * the step cursor to {@code SetupStep.DRAW_STARTING_HANDS}.
     */
    private static List<Event> splitFactionDecks(GameState state, Catalog catalog) {
        boolean broodWar = state.ruleset().broodWar();
        List<Event> events = new ArrayList<>();
        for (PlayerId playerId : ScenarioQuery.withUnplayedOvermind(state, RoundQuery.seatingOrder(state))) {
            Player player = state.players().get(playerId);
            PVector<CardId> pool = catalog.factionCardPool().get(player.faction());
            PSet<CardId> technologyDeck = HashTreePSet.empty();
            List<CardId> combatCards = new ArrayList<>();
            for (CardId cardId : pool) {
                CardDef card = catalog.cards().get(cardId);
                if (!CatalogAvailabilityQuery.isReachable(card, broodWar)) {
                    continue;
                }
                if (ScenarioQuery.startsInHand(state, catalog, playerId, cardId)) {
                    continue;
                }
                if (card instanceof CardDef.TechnologyCard) {
                    technologyDeck = technologyDeck.plus(cardId);
                } else {
                    combatCards.add(cardId);
                }
            }
            events.add(new Event.FactionDecksSplit(playerId, technologyDeck, TreePVector.from(combatCards)));
        }
        events.add(new Event.SetupStepAdvanced(SetupStep.DRAW_STARTING_HANDS));
        return events;
    }

    /**
     * {@code RuleId.SET_BG_100}: for every seated player (in {@code RoundQuery.seatingOrder},
     * one shared {@code Rng} threaded from one player's shuffle to the next, mirroring {@code
     * assembleEventDeck}'s own multi-shuffle chaining), shuffles the combat draw pile {@link
     * #splitFactionDecks} just installed and deals {@code FactionSheetQuery.of(...).
     * combatCardHandLimit()}'s printed count off its top into a starting hand — one {@code
     * Event.StartingHandDrawn} per player. Once
     * every seat has drawn, folds {@code Event.PlanningPhaseBegan} in the same batch — {@code
     * Flow.firstPlayer} unchanged ({@code SET-BG-010} already determined it once for the whole
     * game), {@code pending} the fresh round's full placement schedule ({@code
     * RoundQuery.fullPlacementSchedule}) — closing {@code SetupStep.DRAW_STARTING_HANDS} into the
     * game's first-ever {@code Frame.PlanningFrame}.
     */
    private static List<Event> drawStartingHands(GameState state, Catalog catalog) {
        List<Event> events = new ArrayList<>();
        Rng rng = state.rng();
        for (PlayerId playerId : ScenarioQuery.withUnplayedOvermind(state, RoundQuery.seatingOrder(state))) {
            Player player = state.players().get(playerId);
            Shuffled<CardId> shuffled = shuffle(rng, player.combatCardDrawPile());
            rng = shuffled.next();
            List<CardId> given = catalog.factionCardPool().get(player.faction()).stream()
                    .filter(card -> ScenarioQuery.startsInHand(state, catalog, playerId, card)).toList();
            // RuleId.SCEN_BW_590: the Overmind nobody plays has cards only while he is attacked.
            int handSize = ScenarioQuery.isUnplayedOvermind(state, playerId) ? 0 : given.isEmpty()
                    ? FactionSheetQuery.of(catalog, player.faction(), state.ruleset().broodWar()).combatCardHandLimit()
                    : DesperateAlliance.RAYNOR_STARTING_HAND;
            List<CardId> deck = shuffled.items();
            PSet<CardId> hand = HashTreePSet.from(deck.subList(0, handSize)).plusAll(given);
            PVector<CardId> remainder = TreePVector.from(deck.subList(handSize, deck.size()));
            events.add(new Event.StartingHandDrawn(playerId, hand, remainder, rng));
        }
        events.add(ScenarioQuery.isDesperateAlliance(state)
                ? new Event.SetupStepAdvanced(SetupStep.CHOOSE_SCENARIO_EVENT_CARDS)
                : firstPlanningPhase(state, catalog));
        events.addAll(ScenarioDecider.openOvermindTurn(Applier.applyAll(state, events)));
        return events;
    }

    /** Setup is over and the first round begins ({@code RuleId.SET_BG_100}). */
    static Event firstPlanningPhase(GameState state, Catalog catalog) {
        PVector<PlayerId> pending =
                StageThreeLeadershipDecider.doubledPlacementSchedule(
                        RoundQuery.fullPlacementSchedule(RoundQuery.seatingOrder(state), catalog.ordersPerRound()),
                        ScenarioQuery.doubleOrderPlacers(state));
        return new Event.PlanningPhaseBegan(state.flow().round(), state.flow().firstPlayer(), pending);
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_050}/{@code
     * RuleId.GAL_BG_060}/{@code RuleId.GAL_BG_070}: {@code command.player()},
     * whose turn it currently is ({@code SetupQuery.currentPlanetPlacer}), places {@code
     * command.planet()} — one of his two still-in-hand planets. {@code command.attachment()} must
     * be empty for the game's very first placement and present for every one after it. {@code
     * Event.PlanetPlaced} carries no orientation — there is nothing to compute or store, since it
     * falls out automatically from {@code derivePlacements} the moment some later planet's route
     * references it. When an attachment is present, both named sides must actually be printed
     * connectors — {@code existingPlanetPrintedSide} on the existing planet's own raw printed
     * layout, {@code newPlanetPrintedSide} on the new planet's raw printed layout — and {@code
     * existingPlanetPrintedSide} must not already be occupied (both checks stay in printed frame,
     * no rotation needed); the existing planet's own already-derived orientation is then used to
     * rotate {@code existingPlanetPrintedSide} into the compass frame for position/forced-
     * connection math. The new planet's orientation is derived purely locally (never stored) from
     * {@code newPlanetPrintedSide} landing on that compass direction's geometric opposite ({@code
     * GalaxyPlacementQuery.orientationFor}), used only to fold one
     * {@code Event.NavigationRouteCreated} for the anchor itself plus one per {@code GAL-BG-060}
     * forced extra connection the new planet's own rotated layout turns out to support — every
     * route endpoint installed is a printed side ({@code GalaxyPlacementQuery.printedSideFor}
     * converts back from the compass frame at the boundary). Also folds {@code
     * Event.BaseDecisionPending} immediately after, unless {@code command.player()} already has a
     * base from an earlier placement.
     */
    static Decider.DecideOutcome decidePlacePlanet(GameState state, Catalog catalog, Command.PlacePlanet command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.GAL_BG_030));
        }
        if (SetupQuery.planetPlacementRound(setupFrame.step()) == 0) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongSetupStep(setupFrame.step(), RuleId.GAL_BG_030));
        }
        Optional<PlayerId> expected = SetupQuery.currentPlanetPlacer(state);
        if (expected.isEmpty() || !expected.get().equals(command.player())) {
            PlayerId who = expected.orElse(command.player());
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(who, command.player(), RuleId.GAL_BG_040));
        }
        Planet planet = state.planets().get(command.planet());
        if (planet == null || !planet.inPlayerHand().equals(Optional.of(command.player()))) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.PlanetNotInHand(command.planet(), RuleId.GAL_BG_030));
        }
        boolean isFirstPlacement = GalaxyPlacementQuery.placedPlanets(state).isEmpty();
        if (isFirstPlacement != command.attachment().isEmpty()) {
            return new Decider.DecideOutcome.Refused(new Rejection.AttachmentRequired(RuleId.GAL_BG_050));
        }

        List<Event> events = new ArrayList<>();
        events.add(new Event.PlanetPlaced(command.player(), command.planet()));

        if (command.attachment().isPresent()) {
            Command.PlacePlanet.Attachment attachment = command.attachment().get();
            Map<PlanetId, GalaxyPlacementQuery.Placement> placements = GalaxyPlacementQuery.derivePlacements(state);
            GalaxyPlacementQuery.Placement existingPlacement = placements.get(attachment.existingPlanet());
            if (existingPlacement == null) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.PlanetNotYetPlaced(attachment.existingPlanet(), RuleId.GAL_BG_050));
            }
            PlanetDef existingDef = catalog.planets().get(new PlanetDefId(attachment.existingPlanet().name()));
            if (!existingDef.connectorSides().contains(attachment.existingPlanetPrintedSide())) {
                return new Decider.DecideOutcome.Refused(new Rejection.ConnectorSideNotPrinted(
                        attachment.existingPlanet(), attachment.existingPlanetPrintedSide(), RuleId.GAL_BG_050));
            }
            if (GalaxyPlacementQuery.usedSides(state, attachment.existingPlanet())
                    .contains(attachment.existingPlanetPrintedSide())) {
                return new Decider.DecideOutcome.Refused(new Rejection.ConnectorSideOccupied(
                        attachment.existingPlanet(), attachment.existingPlanetPrintedSide(), RuleId.GAL_BG_050));
            }
            PlanetDef newPlanetDef = catalog.planets().get(new PlanetDefId(command.planet().name()));
            if (!newPlanetDef.connectorSides().contains(attachment.newPlanetPrintedSide())) {
                return new Decider.DecideOutcome.Refused(new Rejection.ConnectorSideNotPrinted(
                        command.planet(), attachment.newPlanetPrintedSide(), RuleId.GAL_BG_050));
            }
            Side existingSideCompass = GalaxyPlacementQuery.compassSide(
                    attachment.existingPlanetPrintedSide(), existingPlacement.orientation());
            GridCoordinate targetPosition =
                    GalaxyPlacementQuery.translate(existingPlacement.position(), existingSideCompass);
            boolean occupied = placements.values().stream().anyMatch(p -> p.position().equals(targetPosition));
            if (occupied) {
                return new Decider.DecideOutcome.Refused(new Rejection.TargetPositionOccupied(RuleId.GAL_BG_050));
            }
            Side newPlanetAnchorCompassSide = GalaxyPlacementQuery.opposite(existingSideCompass);
            Side newPlanetOrientation =
                    GalaxyPlacementQuery.orientationFor(attachment.newPlanetPrintedSide(), newPlanetAnchorCompassSide);
            Set<Side> newPlanetEffectiveSides = GalaxyPlacementQuery.effectiveConnectorSides(newPlanetDef, newPlanetOrientation);
            List<GalaxyPlacementQuery.ForcedConnection> forced = GalaxyPlacementQuery.forcedConnections(
                    state, catalog, targetPosition, attachment.existingPlanet(), newPlanetEffectiveSides);

            int nextIndex = nextRouteIndex(state);
            events.add(new Event.NavigationRouteCreated(
                    new RouteId(nextIndex++),
                    new RouteEndpoint(attachment.existingPlanet(), attachment.existingPlanetPrintedSide()),
                    new RouteEndpoint(command.planet(), attachment.newPlanetPrintedSide())));
            for (GalaxyPlacementQuery.ForcedConnection connection : forced) {
                Side neighborOrientation = placements.get(connection.neighbor()).orientation();
                Side neighborSidePrinted = GalaxyPlacementQuery.printedSideFor(connection.neighborSide(), neighborOrientation);
                Side newPlanetSidePrinted =
                        GalaxyPlacementQuery.printedSideFor(connection.newPlanetCompassSide(), newPlanetOrientation);
                events.add(new Event.NavigationRouteCreated(
                        new RouteId(nextIndex++),
                        new RouteEndpoint(connection.neighbor(), neighborSidePrinted),
                        new RouteEndpoint(command.planet(), newPlanetSidePrinted)));
            }
        }

        if (SetupQuery.startingBasesOwed(state, catalog, command.player()) > 0) {
            events.add(new Event.BaseDecisionPending(command.player(), command.planet()));
        }
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}/{@code RuleId.GAL_BG_080}/{@code
     * RuleId.GAL_BG_130}: {@code command.player()} founds a base in {@code command.areaIndex()} of
     * {@code command.planet()} — legal only while {@code Frame.SetupFrame.pendingBaseDecision}
     * names exactly this {@code (player, planet)} pair. Also computes {@code GAL-BG-130}'s
     * automatic Resource-card claim ({@code catalog.resourceCards()} entries printed on this
     * planet), since {@code Applier} has no {@code Catalog} of its own. {@code RuleId.UNIT_BW_017}
     * (BW4.3 follow-up, found live: Setup was the one base-minting entry point the milestone's own
     * F8 audit missed): the target area must not be a flying unit-limit one, the same check
     * {@code BuildDecider.decideBuildBase}/{@code MobilizeDecider.decideLiftBase} already run.
     */
    static Decider.DecideOutcome decidePlaceBase(GameState state, Catalog catalog, Command.PlaceBase command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.GAL_BG_030));
        }
        Optional<Frame.PendingBaseDecision> pending = setupFrame.pendingBaseDecision();
        if (pending.isEmpty() || !pending.get().player().equals(command.player())
                || !pending.get().planet().equals(command.planet())) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoBaseDecisionPending(RuleId.GAL_BG_030));
        }
        PlanetDef def = catalog.planets().get(new PlanetDefId(command.planet().name()));
        if (command.areaIndex() < 0 || command.areaIndex() >= def.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(command.planet(), command.areaIndex(), RuleId.GAL_BG_030));
        }
        if (!AreaRestrictionQuery.permitsBaseOrInstallation(def.areas().get(command.areaIndex()))) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsBaseOrInstallation(
                    command.planet(), command.areaIndex(), RuleId.UNIT_BW_017));
        }
        if (ScenarioQuery.isBaseForbidden(state, catalog, command.planet(), command.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsBaseOrInstallation(
                    command.planet(), command.areaIndex(), RuleId.SCEN_BW_460));
        }
        BaseId id = new BaseId(command.player(), nextBaseIndex(state, command.player()));
        PSet<ResourceCardId.AreaResourceCardId> claimed = HashTreePSet.empty();
        for (ResourceCardId.AreaResourceCardId cardId : catalog.resourceCards().keySet()) {
            if (cardId.planet().equals(command.planet())) {
                claimed = claimed.plus(cardId);
            }
        }
        List<Event> events = new ArrayList<>();
        events.add(new Event.BasePlaced(command.player(), id, command.planet(), command.areaIndex(), claimed));
        events.addAll(ScenarioDecider.itemWithBase(state, command.areaIndex()));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * {@code RuleId.GAL_BG_030}/{@code RuleId.GAL_BG_040}: {@code command.player()} declines to
     * found a base on the planet he just placed — legal only while he has enough planets left to
     * place for the bases he owes ({@code SetupQuery.mustPlaceBaseNow}). With one base and two
     * planets that is round 1 alone ({@code RuleId.GAL_BG_080}); Larger Galaxy's third planet ({@code
     * RuleId.VAR_BW_185}, the base "may be on any of their three planets") makes it round 1 and 2.
     * Forward Planning's holder owes two ("place 1 of them on each planet that you place"), so with
     * two planets his decision is mandatory every time.
     */
    static Decider.DecideOutcome decideDeclineBasePlacement(
            GameState state, Catalog catalog, Command.DeclineBasePlacement command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.GAL_BG_030));
        }
        if (ScenarioQuery.currentStartingForce(state).isPresent()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongSetupStep(setupFrame.step(), RuleId.SCEN_BW_100));
        }
        if (SetupQuery.mustPlaceBaseNow(state, catalog, command.player(), setupFrame.step())) {
            boolean forwardPlanning = LeadershipChoiceQuery.grantsSecondBasePerPlanet(state, catalog, command.player());
            return new Decider.DecideOutcome.Refused(
                    forwardPlanning && setupFrame.step() == SetupStep.PLACE_PLANETS_ROUND_1
                            ? new Rejection.ForwardPlanningBaseIsMandatory(RuleId.GAL_BG_080)
                            : new Rejection.WrongSetupStep(setupFrame.step(), RuleId.GAL_BG_080));
        }
        Optional<Frame.PendingBaseDecision> pending = setupFrame.pendingBaseDecision();
        if (pending.isEmpty() || !pending.get().player().equals(command.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoBaseDecisionPending(RuleId.GAL_BG_030));
        }
        return new Decider.DecideOutcome.Decided(
                List.of(new Event.BasePlacementDeclined(command.player(), pending.get().planet())));
    }

    /**
     * {@code RuleId.GAL_BG_100}/{@code RuleId.GAL_BG_110}: {@code expected} — currently {@code
     * SetupQuery.currentZAxisRoutePlacer} — places his one z-axis route between {@code
     * command.majorEnd()} and {@code command.minorEnd()}, two distinct planets ({@code
     * RuleId.GAL_BG_110}), each side currently open ({@code GalaxyPlacementQuery.openSides}). Both
     * sides are given directly in each planet's own printed frame — no position/orientation
     * derivation is involved at all, unlike {@code Command.PlacePlanet}. {@code command.player()}
     * must be {@code expected} himself, or — with Glimpse Of The Future in play ({@code
     * LeadershipChoiceQuery.zAxisRouteController}) — its own holder choosing on {@code expected}'s
     * behalf; either way {@code Event.ZAxisRouteCreated}'s own owner field is always {@code
     * expected}, never the command's submitter, since the route itself still belongs to whoever's
     * turn it nominally was.
     */
    static Decider.DecideOutcome decidePlaceZAxisRoute(GameState state, Catalog catalog, Command.PlaceZAxisRoute command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.GAL_BG_100));
        }
        if (setupFrame.step() != SetupStep.PLACE_Z_AXIS_ROUTES) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongSetupStep(setupFrame.step(), RuleId.GAL_BG_100));
        }
        Optional<PlayerId> expected = SetupQuery.currentZAxisRoutePlacer(state);
        Optional<PlayerId> controller = LeadershipChoiceQuery.zAxisRouteController(state, catalog);
        boolean authorized = expected.isPresent()
                && (expected.get().equals(command.player()) || controller.equals(Optional.of(command.player())));
        if (!authorized) {
            PlayerId who = expected.orElse(command.player());
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(who, command.player(), RuleId.GAL_BG_100));
        }
        PlayerId routeOwner = expected.get();
        RouteEndpoint majorEnd = command.majorEnd();
        RouteEndpoint minorEnd = command.minorEnd();
        if (majorEnd.planet().equals(minorEnd.planet())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.ZAxisEndpointsShareSamePlanet(majorEnd.planet(), RuleId.GAL_BG_110));
        }
        Set<PlanetId> placed = GalaxyPlacementQuery.placedPlanets(state);
        for (RouteEndpoint endpoint : List.of(majorEnd, minorEnd)) {
            if (!placed.contains(endpoint.planet())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.PlanetNotYetPlaced(endpoint.planet(), RuleId.GAL_BG_100));
            }
            PlanetDef def = catalog.planets().get(new PlanetDefId(endpoint.planet().name()));
            if (!def.connectorSides().contains(endpoint.side())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.ConnectorSideNotPrinted(endpoint.planet(), endpoint.side(), RuleId.GAL_BG_100));
            }
            if (GalaxyPlacementQuery.usedSides(state, endpoint.planet()).contains(endpoint.side())) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.ConnectorSideOccupied(endpoint.planet(), endpoint.side(), RuleId.GAL_BG_100));
            }
        }
        return new Decider.DecideOutcome.Decided(List.of(new Event.ZAxisRouteCreated(
                new RouteId(nextRouteIndex(state)), majorEnd, minorEnd, routeOwner)));
    }

    /**
     * {@code RuleId.GAL_BG_140}/{@code RuleId.GAL_BG_150}/{@code RuleId.GAL_BG_160}: {@code
     * command.player()} — currently {@code SetupQuery.currentStartingForcesPlacer} — places his
     * faction's starting-unit roster onto areas of the planet holding his base, one entry per
     * {@code command.unitAreaIndexes()} index-aligned with {@code
     * Catalog.startingUnits().get(player.faction())}, plus his one starting transport on {@code
     * command.transportRoute()} — except Glimpse Of The Future's own holder ({@code
     * LeadershipChoiceQuery.zAxisRouteController}), who ignores {@code command.transportRoute()}
     * entirely and instead receives one transport on every navigation route already connected to
     * his base planet (his own printed text overriding, not adding to, the ordinary single grant).
     * {@code GAL-BG-160}'s area unit limit is applied against each
     * area's running total across every one of {@code command}'s own assignments together with
     * whatever units are already there (never nonzero at this point in a real game, but handled in
     * full generality regardless). {@code GAL-BG-150}'s worker grant rides along automatically.
     *
     * <p><b>A unit whose assigned area cannot take it is NOT placed, and the command is not
     * refused — but only when no assignment could have placed it.</b> It goes on {@code
     * Event.StartingForcesPlaced.unplaced} and never enters play. That covers both reasons an area
     * can turn a unit away: {@code GAL-BG-160}'s unit limit, and {@code UNIT-BW-015}'s
     * ground-only/flying-only icon. An assignment that strands a unit some other assignment could
     * have placed ({@link #maxPlaceableUnits}) is still refused, with that unit's own rejection, so
     * both rules stay real prohibitions wherever they can be satisfied — a roster that fits behaves
     * exactly as it always did, and the base game, whose every area is unrestricted and whose
     * rosters always fit, is untouched.
     *
     * <p>Refusing was the earlier behaviour and it deadlocked real games (rulesEngine#27). {@code
     * GAL-BW-145} places the whole roster on the ONE planet holding the player's base, with no
     * alternative destination anywhere, and {@code GAL-BG-080} can force that base onto a planet
     * that cannot hold it: every printed Stage I roster is all-ground, Erebus Station has a single
     * 4-capacity ground area, and 7 of the 18 cards field five or six units. With every assignment
     * refused there was no legal command for any seat and Setup could not be driven past this step
     * — 9 of 40 bot-driven Brood War games ended here. The rulebook offers no relief to reach for
     * (unlike {@code HERO-BW-040}, which says in so many words that a hero with nowhere legal to go
     * is simply not gained), so this follows that same shape: what cannot be placed is not placed.
     *
     * <p>Which units are dropped is therefore the PLAYER's choice, expressed by which areas he
     * assigns them to — the engine never re-packs the roster on his behalf, exactly as {@code
     * BattleOutcomeDecider#decideRetreat} leaves {@code BTL-BG-310}'s equivalent choice to whoever
     * names the destination. A player may assign a unit to an area that cannot take it and lose it;
     * that is legal and self-inflicted, like retreating into an area with no room.
     */
    static Decider.DecideOutcome decidePlaceStartingForces(
            GameState state, Catalog catalog, Command.PlaceStartingForces command) {
        PVector<Frame> stack = state.flow().stack();
        if (stack.isEmpty() || !(stack.get(0) instanceof Frame.SetupFrame setupFrame)) {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.GAL_BG_140));
        }
        if (setupFrame.step() != SetupStep.PLACE_STARTING_FORCES) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.WrongSetupStep(setupFrame.step(), RuleId.GAL_BG_140));
        }
        Optional<PlayerId> expected = SetupQuery.currentStartingForcesPlacer(state);
        if (expected.isEmpty() || !expected.get().equals(command.player())) {
            PlayerId who = expected.orElse(command.player());
            return new Decider.DecideOutcome.Refused(
                    new Rejection.NotYourTurn(who, command.player(), RuleId.GAL_BG_140));
        }
        Player player = state.players().get(command.player());
        // SET-BW-075 guarantees a Stage I choice is on record by the time this step is reachable,
        // so an absent roster is a broken invariant, not a legal state — hence orElseThrow, which
        // is exactly the behaviour this had when the resolver lived here privately.
        SetupQuery.StartingRoster startingRoster =
                SetupQuery.startingRosterFor(state, catalog, player).orElseThrow();
        PVector<UnitDefId> roster = startingRoster.units();
        if (roster.size() != command.unitAreaIndexes().size()) {
            return new Decider.DecideOutcome.Refused(new Rejection.StartingUnitCountMismatch(
                    roster.size(), command.unitAreaIndexes().size(), RuleId.GAL_BG_140));
        }
        PlanetId planet = SetupQuery.startingForcesPlanet(state, command.player()).orElseThrow();
        PlanetDef planetDef = catalog.planets().get(new PlanetDefId(planet.name()));

        for (int areaIndex : command.unitAreaIndexes()) {
            if (areaIndex < 0 || areaIndex >= planetDef.areaCount()) {
                return new Decider.DecideOutcome.Refused(
                        new Rejection.AreaIndexOutOfRange(planet, areaIndex, RuleId.GAL_BG_160));
            }
        }
        boolean glimpseOfTheFuture = LeadershipChoiceQuery.zAxisRouteController(state, catalog)
                .equals(Optional.of(command.player()));
        boolean hasTransport = SetupQuery.startingForcesHaveTransport(state);
        if (hasTransport != command.transportRoute().isPresent()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.StartingTransportMismatch(hasTransport, RuleId.GAL_BG_140));
        }
        if (!glimpseOfTheFuture && hasTransport
                && !ConstructionQuery.routeConnectsToPlanet(state, command.transportRoute().get(), planet)) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.RouteNotConnected(command.transportRoute().get(), RuleId.GAL_BG_140));
        }

        // RuleId.GAL_BG_160 / RuleId.UNIT_BW_015 — see this method's own Javadoc. Walks the roster
        // in printed order, placing each unit in the area the command assigned it when that area
        // both admits its type and still has room, and leaving it unplaced when it does not.
        // `remainingCapacity` starts from whatever is already in the area (never nonzero in a real
        // game at this point, but not assumed) and is decremented as this same command fills it.
        Map<Integer, Integer> remainingCapacity = new HashMap<>();
        Map<UnitId, Integer> unitAreas = new LinkedHashMap<>();
        List<UnitDefId> unplaced = new ArrayList<>();
        Map<UnitDefId, Integer> nextIndexByType = new HashMap<>();
        Rejection firstTurnAway = null;
        for (int i = 0; i < roster.size(); i++) {
            UnitDefId type = roster.get(i);
            int areaIndex = command.unitAreaIndexes().get(i);
            int capacity = remainingCapacity.computeIfAbsent(areaIndex, area ->
                    planetDef.unitLimitPerArea().get(area) - ConstructionQuery.unitCountInArea(state, planet, area));
            // UnitType never differs under broodWarUnitOverlays() (SET-BW-008).
            UnitType unitType = catalog.units().get(type).type();
            if (!AreaRestrictionQuery.permitsUnit(planetDef.areas().get(areaIndex), unitType)) {
                if (firstTurnAway == null) {
                    firstTurnAway = new Rejection.AreaRestrictsUnitType(planet, areaIndex, RuleId.UNIT_BW_015);
                }
                unplaced.add(type);
                continue;
            }
            if (capacity <= 0) {
                if (firstTurnAway == null) {
                    firstTurnAway = new Rejection.AreaUnitLimitExceeded(
                            planet, areaIndex, planetDef.unitLimitPerArea().get(areaIndex), RuleId.GAL_BG_160);
                }
                unplaced.add(type);
                continue;
            }
            remainingCapacity.put(areaIndex, capacity - 1);
            int index = nextIndexByType.getOrDefault(type, nextUnitIndex(state, command.player(), type));
            nextIndexByType.put(type, index + 1);
            unitAreas.put(new UnitId(command.player(), type, index), areaIndex);
        }
        // Leaving a unit behind is only ever allowed because the board cannot hold it. An
        // assignment that strands a unit some OTHER assignment could have placed is still refused,
        // with the reason that unit was turned away for — so `GAL-BG-160`/`UNIT-BW-015` stay real
        // prohibitions everywhere they can be satisfied, and the whole base game is untouched.
        if (unitAreas.size() < maxPlaceableUnits(state, catalog, planet, planetDef, roster)) {
            return new Decider.DecideOutcome.Refused(firstTurnAway);
        }
        Map<TransportId, RouteId> transports = new LinkedHashMap<>();
        int firstTransportIndex = nextTransportIndex(state, command.player());
        if (glimpseOfTheFuture) {
            List<RouteId> connectedRoutes = state.routes().keySet().stream()
                    .filter(route -> ConstructionQuery.routeConnectsToPlanet(state, route, planet))
                    .sorted(Comparator.comparingInt(RouteId::index))
                    .toList();
            int nextTransportIndex = firstTransportIndex;
            for (RouteId route : connectedRoutes) {
                transports.put(new TransportId(command.player(), nextTransportIndex++), route);
            }
        } else {
            command.transportRoute().ifPresent(
                    route -> transports.put(new TransportId(command.player(), firstTransportIndex), route));
        }
        int workersGranted = startingRoster.workers();

        List<Event> events = new ArrayList<>();
        Optional<ScenarioForce> scenarioForce =
                ScenarioQuery.currentStartingForce(state).map(Frame.PendingStartingForce::force);
        events.add(new Event.StartingForcesPlaced(
                command.player(), planet, unitAreas, transports, workersGranted, TreePVector.from(unplaced),
                scenarioForce.map(force -> ScenarioDecider.heroAmong(force, List.copyOf(unitAreas.keySet())))
                        .orElse(Map.of())));
        scenarioForce.ifPresent(force -> events.addAll(ScenarioDecider.itemWithHero(
                force, ScenarioDecider.heroAmong(force, List.copyOf(unitAreas.keySet())))));
        // INST-BW-010/INST-BW-040: the token is offered only if there is somewhere legal to put it
        // once these units land — `hasLegalInstallationArea` is evaluated against the state this
        // very command produces, so it sees the base and the freshly-placed units. A Zerg player
        // based on Erebus Station has no legal area at all (one flying area, and his own base in
        // the only ground one), and opening a decision he cannot answer stopped the game dead.
        // Mirrors `pendingHeroRespawnRoster`'s own pre-check, and HERO-BW-040's printed shape.
        GameState afterPlacement = Applier.applyAll(state, events);
        Optional<InstallationDefId> installation = scenarioForce.isPresent()
                ? scenarioForce.get().installation()
                : LeadershipChoiceQuery.installationToPlaceAfterStartingForces(state, catalog, command.player());
        installation
                .filter(defId -> LeadershipChoiceQuery.hasLegalInstallationArea(
                        afterPlacement, catalog, command.player(), defId))
                .ifPresent(defId -> events.add(new Event.InstallationDecisionPending(command.player(), defId)));
        return new Decider.DecideOutcome.Decided(events);
    }

    /**
     * The greatest number of {@code roster}'s units ANY assignment could place on {@code planet} —
     * the yardstick {@link #decidePlaceStartingForces} measures a submitted assignment against, so
     * that a unit is only ever left behind when the board genuinely cannot hold it.
     *
     * <p>Exact, not an estimate, because there are only two unit classes: a ground unit fits a
     * {@code GROUND_ONLY} or {@code ANY} area, a flying unit a {@code FLYING_ONLY} or {@code ANY}
     * one. Fill each class's own dedicated capacity first, then let whatever is left over compete
     * for the shared {@code ANY} pool — no ordering of the roster can do better, since units of a
     * class are interchangeable for this purpose. Capacities are net of whatever already occupies
     * each area ({@code UNIT-BG-020}: bases are not units and do not count).
     */
    private static int maxPlaceableUnits(
            GameState state, Catalog catalog, PlanetId planet, PlanetDef planetDef, PVector<UnitDefId> roster) {
        int groundOnly = 0;
        int flyingOnly = 0;
        int any = 0;
        for (int area = 0; area < planetDef.areaCount(); area++) {
            int free = Math.max(0, planetDef.unitLimitPerArea().get(area)
                    - ConstructionQuery.unitCountInArea(state, planet, area));
            switch (planetDef.areas().get(area).restriction()) {
                case GROUND_ONLY -> groundOnly += free;
                case FLYING_ONLY -> flyingOnly += free;
                case ANY -> any += free;
            }
        }
        int ground = 0;
        int flying = 0;
        for (UnitDefId type : roster) {
            if (catalog.units().get(type).type() == UnitType.FLYING) {
                flying++;
            } else {
                ground++;
            }
        }
        int placedGround = Math.min(ground, groundOnly);
        int placedFlying = Math.min(flying, flyingOnly);
        int overflow = (ground - placedGround) + (flying - placedFlying);
        return placedGround + placedFlying + Math.min(overflow, any);
    }

    /**
     * {@code RuleId.INST_BW_010}…{@code 050} (The Overmind, Warp Gate, BW4.4; Cerebrate Doggath,
     * BW10.9): {@code command.player()} places his pending installation token in {@code
     * command.areaIndex()} of {@code command.planet()} — legal only while whichever frame sits at
     * the stack head (a {@code Frame.SetupFrame}, for a card resolved at Setup, or a {@code
     * Frame.RegroupingFrame}, for one resolved mid-game — Cerebrate Doggath's own docs/plans/
     * bw10-heroes-stage-two-leadership-plan.md §5 BW10.9 note) names {@code command.player()} on
     * its own {@code pendingInstallationDecision}, naming {@code UNIT-BW-017}'s own flying-area
     * exclusion, {@code INST-BW-010}'s one-base-or-one-installation-per-area cap, and "any friendly
     * area" ({@code ConstructionQuery.isFriendlyArea}) — an area he already controls, always true of
     * at least his own base's area the moment this fires. Also checked against the printed
     * component limit ({@code UNIT-BG-050}), structurally unreachable for any of the three cards but
     * checked regardless for the same reason BW4.1's own cap query is written to serve every
     * installation type without modification.
     */
    static Decider.DecideOutcome decidePlaceInstallation(
            GameState state, Catalog catalog, Command.PlaceInstallation command) {
        PVector<Frame> stack = state.flow().stack();
        Optional<Frame.PendingInstallationDecision> pending;
        if (!stack.isEmpty() && stack.get(0) instanceof Frame.SetupFrame setupFrame) {
            pending = setupFrame.pendingInstallationDecision();
        } else if (!stack.isEmpty() && stack.get(0) instanceof Frame.RegroupingFrame regroupingFrame) {
            pending = regroupingFrame.pendingInstallationDecision();
        } else {
            return new Decider.DecideOutcome.Refused(new Rejection.WrongPhase(RuleId.INST_BW_010));
        }
        if (pending.isEmpty() || !pending.get().player().equals(command.player())) {
            return new Decider.DecideOutcome.Refused(new Rejection.NoInstallationDecisionPending(RuleId.INST_BW_010));
        }
        PlanetDef def = catalog.planets().get(new PlanetDefId(command.planet().name()));
        if (command.areaIndex() < 0 || command.areaIndex() >= def.areaCount()) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaIndexOutOfRange(command.planet(), command.areaIndex(), RuleId.INST_BW_010));
        }
        if (!AreaRestrictionQuery.permitsBaseOrInstallation(def.areas().get(command.areaIndex()))) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaRestrictsBaseOrInstallation(
                    command.planet(), command.areaIndex(), RuleId.UNIT_BW_017));
        }
        if (ConstructionQuery.hasBaseOrInstallationInArea(state, command.planet(), command.areaIndex())) {
            return new Decider.DecideOutcome.Refused(new Rejection.AreaAlreadyHasBaseOrInstallation(
                    command.planet(), command.areaIndex(), RuleId.INST_BW_010));
        }
        if (!LeadershipChoiceQuery.isInstallationAreaAllowed(state, command.player(), pending.get().installation(),
                command.planet(), command.areaIndex())) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.AreaNotFriendly(command.planet(), command.areaIndex(), RuleId.INST_BW_010));
        }
        InstallationDefId type = pending.get().installation();
        int limit = ComponentLimitQuery.installationComponentLimit(catalog, type);
        if (ComponentLimitQuery.installationsInPlay(state, command.player(), type) + 1 > limit) {
            return new Decider.DecideOutcome.Refused(
                    new Rejection.InstallationComponentLimitExceeded(type, limit, RuleId.UNIT_BG_050));
        }
        InstallationId id = new InstallationId(command.player(), type, nextInstallationIndex(state, command.player(), type));
        return new Decider.DecideOutcome.Decided(List.of(
                new Event.InstallationPlaced(command.player(), id, command.planet(), command.areaIndex())));
    }

    /** Next unused index for {@code owner}'s installations of type {@code type} — mirrors {@code nextBaseIndex}. */
    private static int nextInstallationIndex(GameState state, PlayerId owner, InstallationDefId type) {
        int index = 0;
        while (state.installations().containsKey(new InstallationId(owner, type, index))) {
            index++;
        }
        return index;
    }

    // The StartingRoster record and its resolver used to live here, privately. They moved to
    // SetupQuery.startingRosterFor because LegalCommandGenerator needs the SAME answer and had
    // been computing a different one — see that method's Javadoc for the defect that caused.

    /** The next unused global {@code RouteId} index (max-live + 1, docs/architecture.md §4 principle 2 as extended for build-time ids). */
    private static int nextRouteIndex(GameState state) {
        return state.routes().keySet().stream().mapToInt(RouteId::index).max().orElse(-1) + 1;
    }

    /** The next unused per-owner {@code BaseId} index — mirrors {@code BuildDecider}'s own helper. */
    private static int nextBaseIndex(GameState state, PlayerId owner) {
        return state.bases().keySet().stream()
                .filter(id -> id.owner().equals(owner))
                .mapToInt(BaseId::index)
                .max().orElse(-1) + 1;
    }

    /** The next unused per-owner-and-type {@code UnitId} index for {@code type} — mirrors {@code
     * BuildDecider}'s own helper. */
    private static int nextUnitIndex(GameState state, PlayerId owner, UnitDefId type) {
        return state.units().keySet().stream()
                .filter(id -> id.owner().equals(owner) && id.type().equals(type))
                .mapToInt(UnitId::index)
                .max().orElse(-1) + 1;
    }

    /** The next unused per-owner {@code TransportId} index — mirrors {@code BuildDecider}'s own helper. */
    private static int nextTransportIndex(GameState state, PlayerId owner) {
        return state.transports().keySet().stream()
                .filter(id -> id.owner().equals(owner))
                .mapToInt(TransportId::index)
                .max().orElse(-1) + 1;
    }

    /** A shuffled copy of {@code items} plus the {@link Rng} advanced past every draw the shuffle consumed. */
    private record Shuffled<T>(List<T> items, Rng next) {
    }

    /** An in-place Fisher–Yates shuffle over a fresh copy of {@code items}, deterministic given {@code rng}. */
    private static <T> Shuffled<T> shuffle(Rng rng, List<T> items) {
        List<T> mutable = new ArrayList<>(items);
        Rng current = rng;
        for (int i = mutable.size() - 1; i > 0; i--) {
            Prng.IntDraw draw = Prng.nextInt(current, i + 1);
            current = draw.next();
            Collections.swap(mutable, i, draw.value());
        }
        return new Shuffled<>(mutable, current);
    }
}
