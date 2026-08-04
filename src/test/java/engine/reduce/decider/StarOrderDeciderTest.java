package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertEquals;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * (docs/brood-war-plan.md §3 Decision D13, BW5.3) Mengsk's own Star order: Finding G1's own
 * placement-time component-access gate ({@code PlanningDecider}, "The Sons Of Korhal" grants
 * access; the printed physical count alone does not), and {@code ExecutionDecider
 * .decideExecuteOrder}'s execution-time effective-type/treat-as-special dispatch. {@code
 * SpecialOrderQueryTest} covers the third {@code executesAsSpecial} disjunct this dispatch feeds
 * at the query level; this class covers the decider-level command handling around it.
 */
class StarOrderDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId MENGSK = new PlayerId("mengsk");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final LeadershipCardId SONS_OF_KORHAL = new LeadershipCardId(Faction.MENGSK, Stage.I, 2);

    // -- Finding G1: PlanningDecider's Star-order placement gate --

    /**
     * {@code FactionSheetDef.normalOrderTokenCounts()}'s own {@code STAR} entry is {@code 1} for
     * every Mengsk player regardless of which Stage I card he chose — a printed-component fact,
     * not "this player currently has access to it." Without The Sons Of Korhal, placement is
     * refused outright, ahead of the ordinary per-type supply check.
     */
    @Test
    void placingAStarOrderWithoutTheGrantingLeadershipCardIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, OTHER)
                .planet(PRIDEWATER, 3)
                .player(minimalMengsk())
                .unit(new UnitId(MENGSK, CatalogFixtures.TERRAN_MARINE, 0), PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(MENGSK, OTHER))))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(MENGSK, OrderType.STAR, PRIDEWATER, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoStarOrderTokenGranted(RuleId.SPO_BW_035), refused.rejection());
    }

    /** The same placement, with The Sons Of Korhal kept in the player's play area — legal. */
    @Test
    void placingAStarOrderWithTheGrantingLeadershipCardSucceeds() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, OTHER)
                .planet(PRIDEWATER, 3)
                .player(withStarOrderGranted())
                .unit(new UnitId(MENGSK, CatalogFixtures.TERRAN_MARINE, 0), PRIDEWATER, 0)
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(MENGSK, OTHER))))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceOrder(MENGSK, OrderType.STAR, PRIDEWATER, false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderPlaced(new OrderId(MENGSK, OrderType.STAR, false, 0), PRIDEWATER)),
                decided.events());
    }

    // -- BW5.3: ExecutionDecider's effective-type/treat-as-special dispatch --

    /** A Star order's effective type is mandatory — omitting it refuses before any dispatch at all. */
    @Test
    void executingAStarOrderWithoutAnEffectiveTypeChoiceIsRefused() {
        OrderId star = new OrderId(MENGSK, OrderType.STAR, false, 0);
        GameState state = executionState(star, PRIDEWATER);

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.ExecuteOrder(MENGSK, star));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.StarOrderTypeChoiceRequired(RuleId.SPO_BW_035), refused.rejection());
    }

    /** Move Units is unconditionally reachable, exactly like an ordinary Mobilize order's own commit. */
    @Test
    void executingAStarOrderAsMobilizeDispatchesLikeAnOrdinaryMobilizeOrder() {
        OrderId star = new OrderId(MENGSK, OrderType.STAR, false, 0);
        GameState state = executionState(star, PRIDEWATER);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.MOBILIZE), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.MobilizationStarted(star, PRIDEWATER)), decided.events());
    }

    /**
     * {@code starTreatAsSpecial}'s own leading event precedes whichever effective-type event
     * dispatch produces — the third {@code SpecialOrderQuery.executesAsSpecial} disjunct reads it
     * back off the {@code Frame.ExecutionFrame} this fold installs it onto.
     */
    @Test
    void executingAStarOrderTreatedAsSpecialEmitsTheLeadingEventBeforeDispatch() {
        OrderId star = new OrderId(MENGSK, OrderType.STAR, false, 0);
        GameState state = executionState(star, PRIDEWATER);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.MOBILIZE), true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.StarOrderTreatedAsSpecial(star),
                new Event.MobilizationStarted(star, PRIDEWATER)), decided.events());
    }

    /** {@code RCH-BG-010}: dispatched as Research, the same friendly-base requirement applies. */
    @Test
    void executingAStarOrderAsResearchWithoutAFriendlyBaseIsRefused() {
        OrderId star = new OrderId(MENGSK, OrderType.STAR, false, 0);
        GameState state = executionState(star, PRIDEWATER);

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.RESEARCH), false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyBase(PRIDEWATER, RuleId.RCH_BG_010), refused.rejection());
    }

    /** With a friendly base present, Research dispatches exactly like an ordinary Research order. */
    @Test
    void executingAStarOrderAsResearchWithAFriendlyBaseOpensTheResearchFrame() {
        OrderId star = new OrderId(MENGSK, OrderType.STAR, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, OTHER)
                .planet(PRIDEWATER, 3)
                .player(minimalMengsk())
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.KERRIGAN))
                .base(new BaseId(MENGSK, 0), PRIDEWATER, 0)
                .stack(new Frame.ExecutionFrame(MENGSK, Optional.of(star)))
                .order(star, PRIDEWATER)
                .eventDeck(new EventCardId(10))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.RESEARCH), false));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.ResearchStarted(star, PRIDEWATER),
                new Event.EventCardDrawn(MENGSK, new EventCardId(10))), decided.events());
    }

    /**
     * {@code BLD-BG-070}: dispatched as Build with neither a friendly base nor a friendly unit
     * present at all, the order still falls through to a bare {@code Event.OrderReturned} — {@code
     * SPO-BG-040}'s "still executed" reading — but the leading {@code StarOrderTreatedAsSpecial}
     * event still fires first, since the execution-time choice was already made regardless of what
     * (if anything) the dispatched type actually does.
     */
    @Test
    void executingAStarOrderAsBuildWithNoReachableStepFallsThroughButStillTreatsAsSpecial() {
        OrderId star = new OrderId(MENGSK, OrderType.STAR, false, 0);
        OrderId otherOrder = new OrderId(OTHER, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, OTHER)
                .planet(PRIDEWATER, 3)
                .player(minimalMengsk())
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.KERRIGAN))
                .stack(new Frame.ExecutionFrame(MENGSK, Optional.of(star)))
                .order(otherOrder, PRIDEWATER)
                .order(star, PRIDEWATER)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.BUILD), true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(
                new Event.StarOrderTreatedAsSpecial(star),
                new Event.OrderReturned(star, PRIDEWATER, false),
                new Event.ExecutionTurnAdvanced(OTHER)), decided.events());
    }

    // -- fixtures --

    private static GameState executionState(OrderId star, PlanetId planet) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, OTHER)
                .planet(planet, 3)
                .player(minimalMengsk())
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.KERRIGAN))
                .stack(new Frame.ExecutionFrame(MENGSK, Optional.of(star)))
                .order(star, planet)
                .build();
    }

    private static Player minimalMengsk() {
        return PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK);
    }

    private static Player withStarOrderGranted() {
        Player base = minimalMengsk();
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(), base.technologyDeck(),
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(), base.chosenLeadershipCards(),
                HashTreePSet.singleton(SONS_OF_KORHAL), base.specialOrderPool());
    }
}
