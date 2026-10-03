package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.SpecialOrderQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * (BW11, Desperate Measures) "After revealing a special order during the Action Phase, you may
 * discard this card to execute it and place it back in your pile of unused order tokens (instead of
 * in your special order pool)" — {@code Command.UseDesperateMeasures} skips {@code
 * RuleId.SPO_BW_035}'s pool gate ({@code RuleId.EXEC_BW_055}) and keeps the token out of the pool.
 * Every fixture leaves Kerrigan without an R&D module or strategic area, so her pool has no room and
 * a plain {@code ExecuteOrder} of a gold token is refused.
 */
class EventCardDeciderDesperateMeasuresTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TORUS = new PlanetId("torus");

    private static final EventCardId DESPERATE_MEASURES = eventCardNamed("Desperate Measures");
    private static final EventCardId DOUBLE_TIME = eventCardNamed("Double Time");

    private static EventCardId eventCardNamed(String printedName) {
        return CATALOG.eventCards().entrySet().stream()
                .filter(entry -> entry.getValue().printedName().equals(printedName))
                .map(java.util.Map.Entry::getKey)
                .sorted(java.util.Comparator.comparingInt(EventCardId::index))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void executesARevealedGoldOrderPastAFullPool() {
        OrderId gold = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 0);
        GameState state = executionState(gold, ABADDON, new EventCardLocation.InPlayArea(KERRIGAN));

        DecideOutcome.Refused plain = assertInstanceOf(DecideOutcome.Refused.class,
                Decider.decide(state, CATALOG, new Command.ExecuteOrder(KERRIGAN, gold)));
        assertEquals(new Rejection.SpecialOrderPoolExhausted(0, 0, RuleId.SPO_BW_035), plain.rejection());

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.UseDesperateMeasures(KERRIGAN, gold, DESPERATE_MEASURES));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.DesperateMeasuresUsed(KERRIGAN, DESPERATE_MEASURES, gold),
                new Event.MobilizationStarted(gold, ABADDON)), decided.events());
    }

    @Test
    void theTokenGoesBackToUnusedNotThePool() {
        OrderId gold = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 0);
        GameState state = executionState(gold, ABADDON, new EventCardLocation.InPlayArea(KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG,
                new Command.UseDesperateMeasures(KERRIGAN, gold, DESPERATE_MEASURES)));
        GameState next = Applier.applyAll(state, decided.events());

        assertFalse(SpecialOrderQuery.returnsToSpecialOrderPool(next, CATALOG, gold, ABADDON));
        assertTrue(SpecialOrderQuery.executesAsSpecial(next, CATALOG, gold, ABADDON));
        assertEquals(new EventCardLocation.Discarded(), next.eventCards().get(DESPERATE_MEASURES).location());
    }

    @Test
    void anOrderThatReturnsAtOnceSkipsThePoolToo() {
        // Nothing of Kerrigan's on Torus: a Build order there has no reachable step (BLD-BG-070).
        OrderId gold = new OrderId(KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = executionState(gold, TORUS, new EventCardLocation.InPlayArea(KERRIGAN));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG,
                new Command.UseDesperateMeasures(KERRIGAN, gold, DESPERATE_MEASURES)));

        assertEquals(new Event.DesperateMeasuresUsed(KERRIGAN, DESPERATE_MEASURES, gold), decided.events().get(0));
        assertTrue(decided.events().contains(new Event.OrderReturned(gold, TORUS, false)), decided.events().toString());
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(0, SpecialOrderQuery.poolSize(next, KERRIGAN));
    }

    @Test
    void aFullBuildOrderLeavesThePoolEmpty() {
        OrderId gold = new OrderId(KERRIGAN, OrderType.BUILD, true, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 2)
                .base(new BaseId(KERRIGAN, 0), ABADDON, 0)
                .order(gold, ABADDON)
                .order(new OrderId(RAYNOR, OrderType.BUILD, false, 0), TORUS)
                .eventCard(DESPERATE_MEASURES, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(gold)))
                .build();

        state = Applier.applyAll(state, decided(state, new Command.UseDesperateMeasures(KERRIGAN, gold, DESPERATE_MEASURES)));
        for (int guard = 0; state.orders().containsKey(gold); guard++) {
            assertTrue(guard < 10, "the Build order never closed");
            state = Applier.applyAll(state, decided(state, new Command.PassBuildStep(KERRIGAN, gold)));
        }

        assertEquals(0, SpecialOrderQuery.poolSize(state, KERRIGAN));
    }

    @Test
    void refusesAnOrdinaryOrder() {
        OrderId grey = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = executionState(grey, ABADDON, new EventCardLocation.InPlayArea(KERRIGAN));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG,
                new Command.UseDesperateMeasures(KERRIGAN, grey, DESPERATE_MEASURES)));

        assertEquals(new Rejection.NotASpecialOrder(RuleId.EXEC_BW_055), refused.rejection());
    }

    @Test
    void refusesACardNotYetInThePlayArea() {
        OrderId gold = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 0);
        GameState state = executionState(gold, ABADDON, new EventCardLocation.DrawnUnread(KERRIGAN));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG,
                new Command.UseDesperateMeasures(KERRIGAN, gold, DESPERATE_MEASURES)));

        assertEquals(new Rejection.WrongEventCardEffectCommand(DESPERATE_MEASURES, RuleId.EXEC_BW_055), refused.rejection());
    }

    @Test
    void refusesAnotherPlayAreaCard() {
        OrderId gold = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(ABADDON, 2)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .order(gold, ABADDON)
                .eventCard(DOUBLE_TIME, new EventCardLocation.InPlayArea(KERRIGAN))
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(gold)))
                .build();

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG,
                new Command.UseDesperateMeasures(KERRIGAN, gold, DOUBLE_TIME)));

        assertEquals(new Rejection.WrongEventCardEffectCommand(DOUBLE_TIME, RuleId.EXEC_BW_055), refused.rejection());
    }

    @Test
    void refusesAnOrderThatIsNotRevealed() {
        OrderId gold = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 0);
        OrderId other = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 1);
        GameState state = executionState(gold, ABADDON, new EventCardLocation.InPlayArea(KERRIGAN));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG,
                new Command.UseDesperateMeasures(KERRIGAN, other, DESPERATE_MEASURES)));

        assertEquals(new Rejection.OrderNotRevealed(other, RuleId.EXEC_BG_030), refused.rejection());
    }

    @Test
    void applyingDesperateMeasuresUsedDiscardsTheCardAndFlagsTheFrame() {
        OrderId gold = new OrderId(KERRIGAN, OrderType.MOBILIZE, true, 0);
        GameState state = executionState(gold, ABADDON, new EventCardLocation.InPlayArea(KERRIGAN));

        GameState next = Applier.apply(state, new Event.DesperateMeasuresUsed(KERRIGAN, DESPERATE_MEASURES, gold));

        assertEquals(new EventCardLocation.Discarded(), next.eventCards().get(DESPERATE_MEASURES).location());
        Frame.ExecutionFrame frame = assertInstanceOf(Frame.ExecutionFrame.class, next.flow().stack().get(0));
        assertTrue(frame.starTreatedAsSpecial());
    }

    private static List<Event> decided(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command)).events();
    }

    /** Kerrigan's {@code revealed} order on {@code planet}, a Zergling of hers on Abaddon, Desperate Measures at {@code card}. */
    private static GameState executionState(OrderId revealed, PlanetId planet, EventCardLocation card) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(ABADDON, 2)
                .planet(TORUS, 2)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .order(revealed, planet)
                .eventCard(DESPERATE_MEASURES, card)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(revealed)))
                .build();
    }
}
