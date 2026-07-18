package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Faction;
import engine.event.Event;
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
import engine.state.UnitId;
import engine.state.WorkerPool;
import engine.catalog.CatalogFixtures;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * {@code RuleId.BTL_BG_040}/{@code RCH_BG_080} (M8.2, docs/plans/m8-combat-core-plan.md):
 * {@code BattleDecider.battleInitEvents} exercised directly — the pieces
 * {@code MobilizeDeciderTest}'s own {@code Command.PassMobilizeStep}-level exact-event-list tests
 * can't cover cleanly, chiefly {@code RCH-BG-080}'s reshuffle-on-exhaustion, whose shuffled output
 * isn't practical to hand-compute for an exact-equality assertion.
 */
class BattleDeciderTest {

    private static final PlayerId ATTACKER = new PlayerId("attacker");
    private static final PlayerId DEFENDER = new PlayerId("defender");
    private static final PlanetId PLANET = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    private static final UnitId ATTACKER_UNIT = new UnitId(CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId DEFENDER_UNIT = new UnitId(CatalogFixtures.TERRAN_MARINE, 0);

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
}
