package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.command.Command;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.BaseId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * (docs/brood-war-plan.md §3 Decision D13, BW5.4) {@code legalCommands} widens {@code
 * Command.ExecuteOrder} for a revealed {@code OrderType.STAR} order into the cross product of
 * {@code starEffectiveType ∈ {BUILD, MOBILIZE, RESEARCH}} × {@code starTreatAsSpecial ∈ {false,
 * true}} instead of the single two-arg candidate every other order type uses.
 * {@code StarOrderDeciderTest} already proves each branch's own decider behavior; this class
 * proves the enumerator surfaces exactly the legal ones.
 */
class StarOrderLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private final Engine engine = new EngineImpl(CATALOG);

    private static final PlayerId MENGSK = new PlayerId("mengsk");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());

    /** With a friendly base present, all three effective types dispatch successfully. */
    @Test
    void legalCommandsOffersAllSixStarOrderCandidatesWithAFriendlyBasePresent() {
        OrderId star = new OrderId(MENGSK, OrderType.STAR, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, OTHER)
                .planet(PRIDEWATER, 3)
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.KERRIGAN))
                .base(new BaseId(MENGSK, 0), PRIDEWATER, 0)
                .stack(new Frame.ExecutionFrame(MENGSK, Optional.of(star)))
                .order(star, PRIDEWATER)
                .eventDeck(new EventCardId(10))
                .build();

        List<Command> offered = engine.legalCommands(state, MENGSK);
        Set<Command.ExecuteOrder> starCandidates = offered.stream()
                .filter(c -> c instanceof Command.ExecuteOrder execute && execute.order().equals(star))
                .map(Command.ExecuteOrder.class::cast)
                .collect(Collectors.toSet());

        Set<Command.ExecuteOrder> expected = Set.of(
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.BUILD), false),
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.BUILD), true),
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.MOBILIZE), false),
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.MOBILIZE), true),
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.RESEARCH), false),
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.RESEARCH), true));

        assertEquals(expected, starCandidates, offered.toString());
        assertFalse(offered.contains(new Command.ExecuteOrder(MENGSK, star)),
                "the bare two-arg convenience command (empty starEffectiveType) is never itself legal");
    }

    /**
     * Without a friendly base, {@code RCH-BG-010} refuses every Research candidate — Mobilize
     * (unconditional) and Build's own no-reachable-step fallthrough (BLD-BG-070) stay legal.
     */
    @Test
    void legalCommandsOmitsResearchCandidatesWithoutAFriendlyBase() {
        OrderId star = new OrderId(MENGSK, OrderType.STAR, false, 0);
        OrderId otherOrder = new OrderId(OTHER, OrderType.BUILD, false, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, OTHER)
                .planet(PRIDEWATER, 3)
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.KERRIGAN))
                .stack(new Frame.ExecutionFrame(MENGSK, Optional.of(star)))
                .order(otherOrder, PRIDEWATER)
                .order(star, PRIDEWATER)
                .eventDeck(new EventCardId(10))
                .build();

        List<Command> offered = engine.legalCommands(state, MENGSK);
        Set<Command.ExecuteOrder> starCandidates = offered.stream()
                .filter(c -> c instanceof Command.ExecuteOrder execute && execute.order().equals(star))
                .map(Command.ExecuteOrder.class::cast)
                .collect(Collectors.toSet());

        assertTrue(starCandidates.stream().noneMatch(
                c -> c.starEffectiveType().equals(Optional.of(OrderType.RESEARCH))),
                starCandidates.toString());
        assertTrue(starCandidates.contains(
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.MOBILIZE), false)));
        assertTrue(starCandidates.contains(
                new Command.ExecuteOrder(MENGSK, star, Optional.of(OrderType.BUILD), false)));
    }
}
