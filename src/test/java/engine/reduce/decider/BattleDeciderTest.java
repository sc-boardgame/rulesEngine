package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.Skirmish;
import engine.state.UnitId;
import engine.state.WorkerPool;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.BTL_BG_040}/{@code RCH_BG_080} (M8.2, docs/plans/m8-combat-core-plan.md):
 * {@code BattleDecider.battleInitEvents} exercised directly — the pieces
 * {@code MobilizeDeciderTest}'s own {@code Command.PassMobilizeStep}-level exact-event-list tests
 * can't cover cleanly, chiefly {@code RCH-BG-080}'s reshuffle-on-exhaustion, whose shuffled output
 * isn't practical to hand-compute for an exact-equality assertion. Also covers M8.3's Steps 4–5
 * commands (docs/plans/m8-combat-core-plan.md's own sub-milestone) directly against {@code
 * Decider.decide}, per rule ID.
 */
class BattleDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlayerId THIRD_PARTY = new PlayerId("third-party");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final UnitId ATTACKER_UNIT = new UnitId(CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId ATTACKER_UNIT_2 = new UnitId(CatalogFixtures.ZERG_ZERGLING, 1);
    private static final UnitId DEFENDER_UNIT = new UnitId(CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId DEFENDER_UNIT_2 = new UnitId(CatalogFixtures.TERRAN_MARINE, 1);
    private static final OrderId ORDER = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

    private static Player player(PlayerId id, Faction faction, List<CardId> combatCardDrawPile, List<CardId> discardPile) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), HashTreePSet.empty(), HashTreePSet.from(discardPile),
                HashTreePSet.empty(), HashTreePSet.empty(), false);
    }

    private static GameStateBuilder engagedState(
            Faction defenderFaction, List<CardId> attackerDrawPile, List<CardId> defenderDrawPile,
            List<CardId> defenderDiscardPile) {
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, attackerDrawPile, List.of()))
                .player(player(DEFENDER, defenderFaction, defenderDrawPile, defenderDiscardPile))
                .planet(PLANET, 2)
                .stack(
                        new Frame.MobilizeFrame(order, PLANET),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(order)))
                .order(order, PLANET)
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0);
    }

    /**
     * A generic two-player state with an already-open {@code Frame.BattleFrame} at {@code step}
     * (Step 4 or Step 5, per {@code awaiting}, per {@code skirmishes}) — M8.3's own tests exercise
     * Steps 4–5's commands directly against an already-formed battle rather than driving through
     * {@link #battleInitEvents} first, since none of Steps 4–5's own legality depends on how the
     * battle began. Callers add whichever {@code .unit(...)} placements the test needs.
     */
    private static GameStateBuilder battleState(
            BattleStep step, Optional<BattleSide> awaiting, PVector<Skirmish> skirmishes) {
        return new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .stack(
                        new Frame.BattleFrame(step, awaiting, ORDER, PLANET, 0, ATTACKER, DEFENDER, skirmishes),
                        new Frame.ExecutionFrame(ATTACKER, Optional.of(ORDER)));
    }

    /** {@code RuleId.MOB_BG_010}/{@code MOB_BG_060}: no coexisting enemy units means no battle at all. */
    @Test
    void noEnemyEngagementProducesNoEvents() {
        GameState state = new GameStateBuilder()
                .firstPlayer(ATTACKER)
                .turnOrder(ATTACKER, DEFENDER)
                .player(player(ATTACKER, Faction.OVERMIND, List.of(), List.of()))
                .player(player(DEFENDER, Faction.RAYNOR, List.of(), List.of()))
                .planet(PLANET, 2)
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 1)
                .build();
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

        List<Event> events = BattleDecider.battleInitEvents(state, order, ATTACKER, PLANET);

        assertEquals(List.of(), events);
    }

    /**
     * {@code RuleId.BTL_BG_040}: with ample cards in both draw piles, the attacker draws three and
     * the (non-Protoss) defender draws one, and {@code rng} never changes since no reshuffle is
     * needed.
     */
    @Test
    void stepThreeDrawsThreeForTheAttackerAndOneForANonProtossDefender() {
        List<CardId> attackerPile = List.of(new CardId(1), new CardId(2), new CardId(3), new CardId(4));
        List<CardId> defenderPile = List.of(new CardId(11), new CardId(12));
        GameState state = engagedState(Faction.RAYNOR, attackerPile, defenderPile, List.of()).build();
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

        List<Event> events = BattleDecider.battleInitEvents(state, order, ATTACKER, PLANET);

        Event.CombatCardsDrawn attackerDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(3));
        Event.CombatCardsDrawn defenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(4));
        assertEquals(ATTACKER, attackerDraw.player());
        assertEquals(3, attackerDraw.hand().size());
        assertEquals(1, attackerDraw.combatCardDrawPile().size());
        assertEquals(DEFENDER, defenderDraw.player());
        assertEquals(1, defenderDraw.hand().size());
        assertEquals(1, defenderDraw.combatCardDrawPile().size());
        assertEquals(state.rng(), attackerDraw.rng(), "no reshuffle needed, so rng is unchanged");
        assertEquals(state.rng(), defenderDraw.rng(), "no reshuffle needed, so rng is unchanged");
    }

    /**
     * {@code RuleId.RCH_BG_080}: the defender's draw pile has only one card left for a three-card
     * (Protoss) draw — the pile runs out mid-draw, so his discard pile is reshuffled into a fresh
     * draw pile and the remaining cards are drawn from it. Every card originally in either pile is
     * accounted for afterward (none lost, none duplicated), and {@code rng} advances.
     */
    @Test
    void aDrawThatExhaustsThePileReshufflesTheDiscardPileAndContinuesDrawing() {
        CardId inDrawPile = new CardId(1);
        CardId discard1 = new CardId(101);
        CardId discard2 = new CardId(102);
        CardId discard3 = new CardId(103);
        List<CardId> attackerPile = List.of(new CardId(21), new CardId(22), new CardId(23));
        List<CardId> defenderPile = List.of(inDrawPile);
        List<CardId> defenderDiscard = List.of(discard1, discard2, discard3);
        GameState state = engagedState(Faction.TASSADAR, attackerPile, defenderPile, defenderDiscard).build();
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

        List<Event> events = BattleDecider.battleInitEvents(state, order, ATTACKER, PLANET);

        Event.CombatCardsDrawn defenderDraw = assertInstanceOf(Event.CombatCardsDrawn.class, events.get(4));
        assertEquals(DEFENDER, defenderDraw.player());
        assertEquals(3, defenderDraw.hand().size(), "Protoss Shields: three cards despite the pile running out");
        assertNotEquals(state.rng(), defenderDraw.rng(), "the reshuffle consumed randomness");

        Set<CardId> accounted = new HashSet<>(defenderDraw.hand());
        accounted.addAll(defenderDraw.combatCardDrawPile());
        accounted.addAll(defenderDraw.discardPile());
        assertEquals(Set.of(inDrawPile, discard1, discard2, discard3), accounted);
        assertTrue(defenderDraw.discardPile().isEmpty(), "every reshuffled card was needed for this draw");
    }

    // -- CBT-BG-040: Command.PairSkirmish --

    @Test
    void pairSkirmishAcceptsAValidAttackerVersusDefenderPairing() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SkirmishPaired(ORDER, ATTACKER_UNIT, DEFENDER_UNIT)), decided.events());
    }

    @Test
    void pairSkirmishRefusesWhenSubmittedByTheDefender() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(DEFENDER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.CBT_BG_040), refused.rejection());
    }

    @Test
    void pairSkirmishRefusesOutsideStepFour() {
        GameState state = battleState(BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER), TreePVector.empty())
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.WrongBattleStep(BattleStep.ASSIGN_SUPPORT, RuleId.BTL_BG_050), refused.rejection());
    }

    @Test
    void pairSkirmishRefusesAUnitNotInTheContestedArea() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 1)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitNotInContestedArea(ATTACKER_UNIT, PLANET, 0, RuleId.CBT_BG_040),
                refused.rejection());
    }

    @Test
    void pairSkirmishRefusesAUnitAlreadyFrontLine() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .unit(DEFENDER_UNIT_2, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, ORDER, ATTACKER_UNIT, DEFENDER_UNIT_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyFrontLine(ATTACKER_UNIT, RuleId.CBT_BG_040), refused.rejection());
    }

    @Test
    void pairSkirmishRefusesWhenNoBattleFrameIsOpen() {
        GameState state = engagedState(Faction.RAYNOR, List.of(), List.of(), List.of()).build();
        OrderId order = new OrderId(ATTACKER, OrderType.MOBILIZE, false, 0);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PairSkirmish(ATTACKER, order, ATTACKER_UNIT, DEFENDER_UNIT));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoBattleInProgress(order, RuleId.BTL_BG_010), refused.rejection());
    }

    // -- CBT-BG-040: Command.UnpairSkirmish --

    @Test
    void unpairSkirmishAcceptsAValidIndex() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UnpairSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SkirmishUnpaired(ORDER, 0)), decided.events());
    }

    @Test
    void unpairSkirmishRefusesWhenSubmittedByTheDefender() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UnpairSkirmish(DEFENDER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.CBT_BG_040), refused.rejection());
    }

    @Test
    void unpairSkirmishRefusesAnOutOfRangeIndex() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UnpairSkirmish(ATTACKER, ORDER, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishIndexOutOfRange(0, RuleId.CBT_BG_040), refused.rejection());
    }

    // -- CBT-BG-050: Command.ConfirmArrangement --

    @Test
    void confirmArrangementAcceptsAMaximalPairing() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmArrangement(ATTACKER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.ASSIGN_SUPPORT),
                        new Event.BattleSideAwaited(ORDER, BattleSide.ATTACKER)),
                decided.events());
    }

    @Test
    void confirmArrangementRefusesAnIncompletePairing() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmArrangement(ATTACKER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ArrangementIncomplete(RuleId.CBT_BG_050), refused.rejection());
    }

    @Test
    void confirmArrangementRefusesWhenSubmittedByTheDefender() {
        GameState state = battleState(BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(), TreePVector.empty())
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmArrangement(DEFENDER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.CBT_BG_050), refused.rejection());
    }

    // -- CBT-BG-080/090: Command.AssignSupport --

    @Test
    void assignSupportAcceptsTheAttackersOwnLeftoverUnit() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SupportAssigned(ORDER, ATTACKER_UNIT_2, 0)), decided.events());
    }

    @Test
    void assignSupportRefusesTheSideNotCurrentlyAwaited() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .unit(DEFENDER_UNIT_2, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(DEFENDER, ORDER, DEFENDER_UNIT_2, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.CBT_BG_090), refused.rejection());
    }

    @Test
    void assignSupportRefusesAPlayerWithNoRoleInThisBattle() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(THIRD_PARTY, ORDER, ATTACKER_UNIT_2, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotABattleParticipant(THIRD_PARTY, RuleId.CBT_BG_090), refused.rejection());
    }

    /** {@code RuleId.CBT_BG_060}: front-line and supporting are mutually exclusive roles, so a front-line unit may never also be assigned as support. */
    @Test
    void assignSupportRefusesAFrontLineUnit() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyFrontLine(ATTACKER_UNIT, RuleId.CBT_BG_090), refused.rejection());
    }

    @Test
    void assignSupportRefusesAUnitAlreadyAssignedElsewhere() {
        Skirmish alreadySupported =
                new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(ATTACKER_UNIT_2));
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(alreadySupported))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyAssignedAsSupport(ATTACKER_UNIT_2, RuleId.CBT_BG_090), refused.rejection());
    }

    @Test
    void assignSupportRefusesAnOutOfRangeSkirmishIndex() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2, 5));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SkirmishIndexOutOfRange(5, RuleId.CBT_BG_090), refused.rejection());
    }

    @Test
    void assignSupportRefusesOutsideStepFive() {
        GameState state = battleState(
                        BattleStep.ESTABLISH_SKIRMISHES, Optional.empty(),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.AssignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.WrongBattleStep(BattleStep.ESTABLISH_SKIRMISHES, RuleId.CBT_BG_090), refused.rejection());
    }

    // -- CBT-BG-090: Command.UnassignSupport --

    @Test
    void unassignSupportAcceptsACurrentlyAssignedUnitAndLocatesItsSkirmish() {
        Skirmish supported = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(ATTACKER_UNIT_2));
        GameState state = battleState(BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER), TreePVector.singleton(supported))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UnassignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.SupportUnassigned(ORDER, ATTACKER_UNIT_2, 0)), decided.events());
    }

    @Test
    void unassignSupportRefusesAUnitNotCurrentlyAssigned() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UnassignSupport(ATTACKER, ORDER, ATTACKER_UNIT_2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SupportNotAssigned(ATTACKER_UNIT_2, RuleId.CBT_BG_090), refused.rejection());
    }

    // -- BTL-BG-060/CBT-BG-070: Command.ConfirmSupport --

    @Test
    void confirmSupportByTheAttackerWithACompleteAssignmentHandsAwaitingToTheDefender() {
        Skirmish supported = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(ATTACKER_UNIT_2));
        GameState state = battleState(BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER), TreePVector.singleton(supported))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmSupport(ATTACKER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BattleSideAwaited(ORDER, BattleSide.DEFENDER)), decided.events());
    }

    @Test
    void confirmSupportRefusesAnIncompleteAssignment() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmSupport(ATTACKER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SupportAssignmentIncomplete(RuleId.CBT_BG_070), refused.rejection());
    }

    @Test
    void confirmSupportRefusesTheSideNotCurrentlyAwaited() {
        GameState state = battleState(
                        BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.ATTACKER),
                        TreePVector.singleton(new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT)))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmSupport(DEFENDER, ORDER));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(ATTACKER, DEFENDER, RuleId.BTL_BG_060), refused.rejection());
    }

    /**
     * {@code RuleId.CBT_BG_100}: the attacker has a supporting unit of his own ({@code
     * ATTACKER_UNIT_2}, already assigned); the defender confirms right after, with none of his own
     * to assign at all — provably the only shape possible without Assist, since {@code
     * CBT-BG-050} always leaves at most one side with leftover units (equal front-line counts
     * leave neither side any). Nothing here ever needed to special-case or reject this — the
     * defender's own {@code BattleQuery.supportAssignmentComplete} is trivially true — which is
     * exactly what "M8 enforces nothing, vacuously satisfied" means in practice. Closes Step 5 and
     * fires M8.3's own temporary short-circuit (destroying {@code DEFENDER_UNIT}), plus the
     * deferred order-return/turn-advance tail. The defender keeps a base in the planet's other
     * area (untouched by the contested-area-only short-circuit) so losing his one unit here doesn't
     * also trigger {@code RuleId.WIN_BG_080}'s separate Elimination Victory cascade, which this test
     * isn't about.
     */
    @Test
    void confirmSupportByTheDefenderClosesTheBattleWithTheTemporaryShortCircuit() {
        Skirmish supported = new Skirmish(ATTACKER_UNIT, DEFENDER_UNIT, HashTreePSet.singleton(ATTACKER_UNIT_2));
        OrderId defenderOrder = new OrderId(DEFENDER, OrderType.MOBILIZE, false, 0);
        GameState state = battleState(BattleStep.ASSIGN_SUPPORT, Optional.of(BattleSide.DEFENDER), TreePVector.singleton(supported))
                .unit(ATTACKER_UNIT, ATTACKER, PLANET, 0)
                .unit(ATTACKER_UNIT_2, ATTACKER, PLANET, 0)
                .unit(DEFENDER_UNIT, DEFENDER, PLANET, 0)
                .base(new BaseId(DEFENDER, 0), PLANET, 1)
                .order(defenderOrder, PLANET)
                .order(ORDER, PLANET)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ConfirmSupport(DEFENDER, ORDER));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.PLACE_COMBAT_CARDS),
                        new Event.UnitDestroyed(DEFENDER, DEFENDER_UNIT),
                        new Event.BattleShortCircuited(PLANET, 0, ATTACKER, DEFENDER),
                        new Event.OrderReturned(ORDER, PLANET),
                        new Event.ExecutionTurnAdvanced(DEFENDER)),
                decided.events());
    }
}
