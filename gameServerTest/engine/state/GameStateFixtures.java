package engine.state;

import engine.catalog.CatalogFixtures;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * Realistic hand-built {@link GameState}s for tests, assembled via {@link GameStateBuilder} from
 * only pre-existing {@code engine.catalog.CatalogFixtures} ids — never minting one
 * (implementation-plan.md M1; architecture.md §4 principle 2).
 */
public final class GameStateFixtures {

    public static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    public static final PlayerId RAYNOR = new PlayerId("raynor");

    /** {@link PlanetId} shares {@link engine.catalog.PlanetDefId}'s printed-name namespace. */
    public static final PlanetId CHAR = new PlanetId(CatalogFixtures.CHAR.name());
    public static final PlanetId TARSONIS = new PlanetId(CatalogFixtures.TARSONIS.name());

    private GameStateFixtures() {
    }

    /**
     * A two-player mid-round-1 Planning Phase snapshot: each player has placed a base and a
     * starting unit on their home planet, connected by one navigation route; Kerrigan has
     * already placed her first (of four) order, so {@code stack}'s {@code PlanningFrame.pending}
     * is the full remaining {@code PLAN-BG-020} schedule — the other seven placements of the
     * round's four clockwise cycles, starting with Raynor.
     */
    public static GameState twoPlayerMidGame() {
        return baseTwoPlayerSetup()
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(
                        RAYNOR, KERRIGAN, RAYNOR, KERRIGAN, RAYNOR, KERRIGAN, RAYNOR))))
                .order(new OrderId(KERRIGAN, OrderType.BUILD, false, 0), CHAR)
                .build();
    }

    /**
     * The same two-player setup as {@link #twoPlayerMidGame()}, but at the very start of round
     * 1's Planning Phase: no order has been placed yet, so the flow stack is empty and {@code
     * Decider}/{@code Applier} treat {@code turnOrder}'s first player ({@link #KERRIGAN}) as the
     * one expected to place next.
     */
    public static GameState twoPlayerRoundStart() {
        return baseTwoPlayerSetup().build();
    }

    /**
     * A two-player mid-round-1 Execution Phase snapshot (M4.2, {@code EXEC-BG-*}): each of
     * Kerrigan's/Raynor's four Build orders already sits on their own home planet's stack, LIFO
     * (bottom-to-top: index 0 through 3, so index 3 — the last one "placed" — is on top of each
     * stack), keeping every player's own top-of-stack order reachable without ever obstructing
     * the other. Obstruction (`EXEC-BG-070`) is deferred entirely (see
     * {@code m4-build-order-plan.md}'s M4.7) — no fixture here ever puts a player in that state.
     * {@code ExecutionFrame.current} starts at Kerrigan, {@code turnOrder}'s first player, with
     * nothing yet revealed ({@code Command.RevealOrder} is the only legal command).
     */
    public static GameState twoPlayerExecutionPhase() {
        return twoPlayerExecutionPhaseBuilder(Optional.empty()).build();
    }

    /**
     * The same snapshot as {@link #twoPlayerExecutionPhase()}, but with Kerrigan's top-of-stack
     * order (index 3, on CHAR) already revealed — the precondition {@code Command.ExecuteOrder}/
     * {@code Command.TakeEventCardOption} need, since both are legal only for the order currently
     * revealed for the acting player.
     */
    public static GameState twoPlayerExecutionPhaseWithKerrigansOrderRevealed() {
        OrderId revealed = new OrderId(KERRIGAN, OrderType.BUILD, false, 3);
        return twoPlayerExecutionPhaseBuilder(Optional.of(revealed)).build();
    }

    /**
     * The same snapshot as {@link #twoPlayerExecutionPhaseWithKerrigansOrderRevealed()}, but
     * Kerrigan has already committed to executing her revealed Build order (index 3, on CHAR, one
     * of {@code RuleId.BLD_BG_010}'s three things a Build order may do), so its
     * {@code Frame.BuildFrame} sits open at {@code step} above her {@code ExecutionFrame} (M4.4,
     * {@code RuleId.BLD_BG_020}/{@code RuleId.BLD_BG_030}) — the precondition
     * {@code Command.PassBuildStep} needs.
     */
    public static GameState twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep step) {
        OrderId order = new OrderId(KERRIGAN, OrderType.BUILD, false, 3);
        GameStateBuilder builder = baseTwoPlayerSetup().stack(
                new Frame.BuildFrame(step, order, CHAR, 0, false, false, false),
                new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)));
        for (int i = 0; i < 4; i++) {
            builder.order(new OrderId(KERRIGAN, OrderType.BUILD, false, i), CHAR);
            builder.order(new OrderId(RAYNOR, OrderType.BUILD, false, i), TARSONIS);
        }
        return builder.build();
    }

    private static GameStateBuilder twoPlayerExecutionPhaseBuilder(Optional<OrderId> revealed) {
        GameStateBuilder builder = baseTwoPlayerSetup().stack(new Frame.ExecutionFrame(KERRIGAN, revealed));
        for (int i = 0; i < 4; i++) {
            builder.order(new OrderId(KERRIGAN, OrderType.BUILD, false, i), CHAR);
            builder.order(new OrderId(RAYNOR, OrderType.BUILD, false, i), TARSONIS);
        }
        return builder;
    }

    private static GameStateBuilder baseTwoPlayerSetup() {
        RouteId charToTarsonis = new RouteId(0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        UnitId zergling = new UnitId(CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(CatalogFixtures.TERRAN_MARINE, 0);
        ResourceCardId.AreaResourceCardId charResource = new ResourceCardId.AreaResourceCardId(CHAR, 0);
        ResourceCardId.AreaResourceCardId tarsonisResource =
                new ResourceCardId.AreaResourceCardId(TARSONIS, 0);

        Player kerrigan = new Player(
                KERRIGAN, 0,
                new WorkerPool(3, 1, HashTreePMap.singleton(charResource, 2)),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.singleton(CatalogFixtures.COMBAT_CARD_1),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty());

        Player raynor = new Player(
                RAYNOR, 0,
                new WorkerPool(4, 0, HashTreePMap.singleton(tarsonisResource, 1)),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.singleton(CatalogFixtures.TECH_CARD_1),
                HashTreePSet.empty());

        return new GameStateBuilder()
                .round(1)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .seed(42L)
                .player(kerrigan)
                .player(raynor)
                .planet(CHAR, 3)
                .planet(TARSONIS, 4)
                .route(charToTarsonis,
                        new RouteEndpoint(CHAR, Side.NORTH),
                        new RouteEndpoint(TARSONIS, Side.SOUTH))
                .base(kerriganBase, CHAR, 0)
                .base(raynorBase, TARSONIS, 0)
                .unit(zergling, KERRIGAN, CHAR, 0)
                .unit(marine, RAYNOR, TARSONIS, 0)
                .resourceCard(charResource, KERRIGAN)
                .resourceCard(tarsonisResource, RAYNOR)
                .eventCard(new EventCardId(2), new EventCardLocation.DrawnUnread(KERRIGAN))
                .eventDeck(new EventCardId(0), new EventCardId(1));
    }
}
