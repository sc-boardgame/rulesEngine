package engine.state;

import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.event.Event;
import engine.query.RoundQuery;
import engine.reduce.applier.Applier;
import java.util.List;
import java.util.Optional;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * Realistic hand-built {@link GameState}s for tests, assembled via {@link GameStateBuilder} from
 * only pre-existing {@code engine.catalog.CatalogFixtures} ids — never minting one
 * (docs/implementation-plan.md M1; docs/architecture.md §4 principle 2).
 */
public final class GameStateFixtures {

    public static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    public static final PlayerId RAYNOR = new PlayerId("raynor");
    public static final PlayerId TASSADAR = new PlayerId("tassadar");

    /**
     * {@link PlanetId} shares {@link engine.catalog.PlanetDefId}'s printed-name namespace. Both
     * are real base-game galaxy planets (M6.1/M6.10) — Kerrigan's fixtures stand on Pridewater
     * (area 0: MINERAL, capacity 3, matching this class's pre-M6.10 illustrative numbers), Raynor's
     * on the real Tarsonis (area 0: no resource, worth 1 conquest point; areas 1/2 carry its
     * GAS/MINERAL cards).
     */
    public static final PlanetId PRIDEWATER = new PlanetId(CatalogFixtures.PRIDEWATER.name());
    public static final PlanetId TARSONIS = new PlanetId(CatalogFixtures.TARSONIS.name());

    private GameStateFixtures() {
    }

    /**
     * A {@link PlayerId}'s leader name already names its {@link Faction} 1:1 (every fixture
     * {@code PlayerId} across the test suite is one of the six lowercase leader names) — M6.1
     * retired {@code Catalog.leaders()}'s stand-in map now that {@code Player} carries its own
     * {@code faction} field, so fixtures derive the same fact this way instead of hand-picking a
     * {@link Faction} constant at every {@code new Player(..., HashTreePMap.empty())} call site.
     */
    public static Faction factionOf(PlayerId id) {
        return Faction.valueOf(id.leader().toUpperCase(java.util.Locale.ROOT));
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
                .order(new OrderId(KERRIGAN, OrderType.BUILD, false, 0), PRIDEWATER)
                .build();
    }

    /**
     * The same two-player setup as {@link #twoPlayerMidGame()}, but at the very start of round
     * 1's Planning Phase: no order has been placed yet, so the flow stack carries a fresh {@code
     * Frame.PlanningFrame} whose {@code pending} is the round's full {@code
     * RuleId.PLAN_BG_010} schedule ({@code seatingOrder × Catalog.ordersPerRound}) — standing in
     * for real Setup pushing that same frame (M6), per {@code GameStateBuilder}'s own "M1 stand-in
     * for real Setup" role (M5.6 retired {@code Applier}'s old empty-stack inference of this same
     * schedule as a standing violation of "apply is a mechanical fold").
     */
    public static GameState twoPlayerRoundStart() {
        return baseTwoPlayerSetup()
                .stack(new Frame.PlanningFrame(RoundQuery.fullPlacementSchedule(
                        TreePVector.from(List.of(KERRIGAN, RAYNOR)), CatalogFixtures.ORDERS_PER_ROUND)))
                .build();
    }

    /**
     * A two-player mid-round-1 Execution Phase snapshot (M4.2, {@code EXEC-BG-*}): each of
     * Kerrigan's/Raynor's four Build orders already sits on their own home planet's stack, LIFO
     * (bottom-to-top: index 0 through 3, so index 3 — the last one "placed" — is on top of each
     * stack), keeping every player's own top-of-stack order reachable without ever obstructing
     * the other. Obstruction (`EXEC-BG-070`) is deferred entirely (see
     * {@code docs/plans/m4-build-order-plan.md}'s M4.7) — no fixture here ever puts a player in that state.
     * {@code ExecutionFrame.current} starts at Kerrigan, {@code turnOrder}'s first player, with
     * nothing yet revealed ({@code Command.RevealOrder} is the only legal command).
     */
    public static GameState twoPlayerExecutionPhase() {
        return twoPlayerExecutionPhaseBuilder(Optional.empty()).build();
    }

    /**
     * The same snapshot as {@link #twoPlayerExecutionPhase()}, but with Kerrigan's top-of-stack
     * order (index 3, on PRIDEWATER) already revealed — the precondition {@code Command.ExecuteOrder}/
     * {@code Command.TakeEventCardOption} need, since both are legal only for the order currently
     * revealed for the acting player.
     */
    public static GameState twoPlayerExecutionPhaseWithKerrigansOrderRevealed() {
        OrderId revealed = new OrderId(KERRIGAN, OrderType.BUILD, false, 3);
        return twoPlayerExecutionPhaseBuilder(Optional.of(revealed)).build();
    }

    /**
     * The same snapshot as {@link #twoPlayerExecutionPhaseWithKerrigansOrderRevealed()}, but
     * Kerrigan has already committed to executing her revealed Build order (index 3, on PRIDEWATER, one
     * of {@code RuleId.BLD_BG_010}'s three things a Build order may do), so its
     * {@code Frame.BuildFrame} sits open at {@code step} above her {@code ExecutionFrame} (M4.4,
     * {@code RuleId.BLD_BG_020}/{@code RuleId.BLD_BG_030}) — the precondition
     * {@code Command.PassBuildStep} needs.
     */
    public static GameState twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep step) {
        OrderId order = new OrderId(KERRIGAN, OrderType.BUILD, false, 3);
        GameStateBuilder builder = baseTwoPlayerSetup().stack(
                new Frame.BuildFrame(step, order, PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)));
        for (int i = 0; i < 4; i++) {
            builder.order(new OrderId(KERRIGAN, OrderType.BUILD, false, i), PRIDEWATER);
            builder.order(new OrderId(RAYNOR, OrderType.BUILD, false, i), TARSONIS);
        }
        return builder.build();
    }

    /**
     * The same snapshot as {@link #twoPlayerExecutionPhaseWithKerrigansOrderRevealed()}, but
     * Kerrigan has already committed to executing her revealed Mobilize order (index 3, on
     * PRIDEWATER), so its {@code Frame.MobilizeFrame} sits open above her {@code ExecutionFrame}
     * (M7.1, {@code RuleId.MOB_BG_010}/{@code MOB_BG_020}) — the precondition {@code
     * Command.MoveUnit}/{@code Command.PassMobilizeStep} need. Mirrors {@link
     * #twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen}, minus a sub-step cursor.
     */
    public static GameState twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameStateBuilder builder = baseTwoPlayerSetup().stack(
                new Frame.MobilizeFrame(order, PRIDEWATER),
                new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)));
        for (int i = 0; i < 4; i++) {
            builder.order(new OrderId(KERRIGAN, OrderType.MOBILIZE, false, i), PRIDEWATER);
            builder.order(new OrderId(RAYNOR, OrderType.MOBILIZE, false, i), TARSONIS);
        }
        return builder.build();
    }

    /**
     * The same snapshot as {@link #twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen()}, but
     * with {@code Frame.BattleFrame} additionally open above the {@code Frame.MobilizeFrame} (M8.2,
     * {@code RuleId.MOB_BG_010}/{@code MOB_BG_060}/{@code BTL_BG_020}) — the real stack shape
     * {@code Event.OrderTokenPlacedInBattle} produces mid-fold, sitting at {@code
     * BattleStep.ESTABLISH_SKIRMISHES} (Step 3's Combat-card draws already folded) until the
     * matching {@code Event.BattleConcluded} pops it again. Exercises {@code
     * Frame.BattleFrame}'s own serialization round-trip.
     */
    public static GameState twoPlayerExecutionPhaseWithABattleFrameOpen() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameStateBuilder builder = baseTwoPlayerSetup().stack(
                new Frame.BattleFrame(BattleStep.ESTABLISH_SKIRMISHES, order, PRIDEWATER, 0, KERRIGAN, RAYNOR),
                new Frame.MobilizeFrame(order, PRIDEWATER),
                new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)));
        for (int i = 0; i < 4; i++) {
            builder.order(new OrderId(KERRIGAN, OrderType.MOBILIZE, false, i), PRIDEWATER);
            builder.order(new OrderId(RAYNOR, OrderType.MOBILIZE, false, i), TARSONIS);
        }
        return builder.build();
    }

    /**
     * A two-player Execution-Phase snapshot (M4.7, {@code EXEC-BG-070}) built for a single
     * obstruction that resolves without cascading further: PRIDEWATER's order stack, bottom-to-top, is
     * {@code [RAYNOR's order, KERRIGAN's first BUILD order, KERRIGAN's RESEARCH order]} — Kerrigan
     * has a base and unit on PRIDEWATER (via {@code baseTwoPlayerSetup}), so her own RESEARCH order
     * (top, already revealed) can't close via a single {@code Command.ExecuteOrder} the way a
     * no-content order type once could (M10.2 gave Research real content); the test returns it
     * instead via {@code Command.TakeEventCardOption} (voluntary forfeiture — order-type-agnostic,
     * still closes in one command with a single forced draw). Returning it pops only that top
     * order, exposing Kerrigan's own BUILD order as PRIDEWATER's new top — leaving Raynor's order
     * still buried, so Raynor reads as obstructed the instant the turn cursor reaches him, and the
     * forced draw's turn-advance then lands back on Kerrigan (whose BUILD order is PRIDEWATER's
     * top, not obstructed).
     */
    public static GameState twoPlayerExecutionPhaseWithSingleObstruction() {
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        OrderId kerriganResearch = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        return baseTwoPlayerSetup()
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganResearch)))
                .order(raynorOrder, PRIDEWATER)
                .order(kerriganBuild, PRIDEWATER)
                .order(kerriganResearch, PRIDEWATER)
                .eventDeck(new EventCardId(10), new EventCardId(11))
                .build();
    }

    /**
     * A three-player Execution-Phase snapshot (M4.7) with Raynor and Tassadar both obstructed on
     * PRIDEWATER behind Kerrigan's two orders — {@code turnOrder} is {@code [KERRIGAN, RAYNOR,
     * TASSADAR]}, and PRIDEWATER's stack, bottom-to-top, is {@code [Raynor's order, Tassadar's order,
     * Kerrigan's first BUILD order, Kerrigan's second BUILD order]}. Unlike {@link
     * #twoPlayerExecutionPhaseWithSingleObstruction}, this fixture seats only {@code
     * minimalPlayer}s with no base or unit anywhere, so Kerrigan's own top order (a second BUILD
     * order, standing in for "any order type whose execution is still a no-op" the way Research
     * itself used to before M10.2 — {@code BuildOrderQuery.firstReachableStep} finds nothing
     * reachable, {@code RuleId.BLD_BG_070}) still closes via a single {@code Command.ExecuteOrder}.
     * Executing it exposes Kerrigan's own first BUILD order as the new top, so both Raynor and
     * Tassadar stay buried — a chain of two consecutively-obstructed players resolving within one
     * {@code Decider.decide} call before landing back on Kerrigan.
     */
    public static GameState threePlayerExecutionPhaseWithConsecutiveObstruction() {
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.BUILD, false, 0);
        OrderId tassadarOrder = new OrderId(TASSADAR, OrderType.BUILD, false, 0);
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        OrderId kerriganSecondBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 1);
        return new GameStateBuilder()
                .round(1)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .seed(42L)
                .player(minimalPlayer(KERRIGAN))
                .player(minimalPlayer(RAYNOR))
                .player(minimalPlayer(TASSADAR))
                .planet(PRIDEWATER, 3)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganSecondBuild)))
                .order(raynorOrder, PRIDEWATER)
                .order(tassadarOrder, PRIDEWATER)
                .order(kerriganBuild, PRIDEWATER)
                .order(kerriganSecondBuild, PRIDEWATER)
                .eventDeck(new EventCardId(10), new EventCardId(11), new EventCardId(12))
                .build();
    }

    /**
     * A three-player Execution-Phase snapshot (M4.7) mixing one obstructed player with one who has
     * already executed all four of his orders ({@code EXEC-BG-080}) — {@code turnOrder} is
     * {@code [KERRIGAN, RAYNOR, TASSADAR]}; Raynor has no orders left anywhere (finished); PRIDEWATER's
     * stack, bottom-to-top, is {@code [Tassadar's order, Kerrigan's first BUILD order]}; TARSONIS's
     * stack is just {@code [Kerrigan's second BUILD order]} (top, already revealed; only {@code
     * minimalPlayer}s are seated here, so Kerrigan holds no base or unit anywhere and this second
     * order has nothing reachable, {@code RuleId.BLD_BG_070} — the same still-no-op stand-in
     * Research itself used to be before M10.2, see {@link #twoPlayerExecutionPhaseWithSingleObstruction}
     * — the one under test). Executing Kerrigan's second BUILD order returns it and hands the turn
     * to whoever's next: Raynor is skipped silently ({@code nextTurn}'s own zero-orders filter, not
     * the obstruction cascade), landing on Tassadar, who reads as obstructed (his order stays
     * buried under Kerrigan's first BUILD order on PRIDEWATER) and is forced to draw before the
     * turn finally lands back on Kerrigan.
     */
    public static GameState threePlayerExecutionPhaseMixedWithFinishedPlayer() {
        OrderId tassadarOrder = new OrderId(TASSADAR, OrderType.BUILD, false, 0);
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        OrderId kerriganSecondBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 1);
        return new GameStateBuilder()
                .round(1)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .seed(42L)
                .player(minimalPlayer(KERRIGAN))
                .player(minimalPlayer(RAYNOR))
                .player(minimalPlayer(TASSADAR))
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganSecondBuild)))
                .order(tassadarOrder, PRIDEWATER)
                .order(kerriganBuild, PRIDEWATER)
                .order(kerriganSecondBuild, TARSONIS)
                .eventDeck(new EventCardId(10), new EventCardId(11))
                .build();
    }

    /**
     * A two-player round-start snapshot (M4.7) one placement away from Execution beginning, with
     * every one of the round's other seven orders already stacked on the single planet PRIDEWATER,
     * alternating owners: bottom-to-top, {@code [K1, R1, K2, R2, K3, R3, K4]} — so Kerrigan
     * ({@code turnOrder}'s first player) has all four of his orders buried the instant Raynor's
     * eighth and last placement (also on PRIDEWATER) begins the Execution Phase, obstructing the very
     * first player from turn one.
     */
    public static GameState twoPlayerRoundStartWithFirstPlayerObstructedAtRoundEnd() {
        GameStateBuilder builder = baseTwoPlayerSetup()
                .stack(new Frame.PlanningFrame(TreePVector.from(List.of(RAYNOR))))
                .order(new OrderId(KERRIGAN, OrderType.BUILD, false, 0), PRIDEWATER)
                .order(new OrderId(RAYNOR, OrderType.BUILD, false, 0), PRIDEWATER)
                .order(new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0), PRIDEWATER)
                .order(new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0), PRIDEWATER)
                .order(new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0), PRIDEWATER)
                .order(new OrderId(RAYNOR, OrderType.RESEARCH, false, 0), PRIDEWATER)
                .order(new OrderId(KERRIGAN, OrderType.BUILD, false, 1), PRIDEWATER);
        return builder.build();
    }

    /**
     * A two-player Execution-Phase snapshot (M5.2, {@code RND-BG-020}) one order away from ending
     * the phase: Raynor has already executed all four of his orders (finished, {@code
     * RuleId.EXEC_BG_080}); Kerrigan has exactly one order left — a revealed RESEARCH order on
     * PRIDEWATER — so returning it via {@code Command.TakeEventCardOption} (the voluntary-
     * forfeiture path, order-type-agnostic and unconditional regardless of content — M10.2 made
     * Research's own {@code ExecuteOrder} path real, so it no longer closes in one command; see
     * {@link #twoPlayerExecutionPhaseWithOnlyOneBuildOrderLeftAndNoReachableSteps} for that case)
     * leaves {@code state.orders()} empty, the precondition {@code
     * Decider.isLastOrderOfExecutionPhase} checks.
     */
    public static GameState twoPlayerExecutionPhaseWithOnlyOneOrderLeft() {
        OrderId kerriganResearch = new OrderId(KERRIGAN, OrderType.RESEARCH, false, 0);
        return baseTwoPlayerSetup()
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganResearch)))
                .order(kerriganResearch, PRIDEWATER)
                .eventDeck(new EventCardId(10))
                .build();
    }

    /**
     * The same shape as {@link #twoPlayerExecutionPhaseWithOnlyOneOrderLeft()}, but Kerrigan's one
     * remaining order is a BUILD order on TARSONIS — Raynor's home planet, per {@code
     * baseTwoPlayerSetup}, where Kerrigan holds no base or unit at all — so {@code
     * BuildOrderQuery.firstReachableStep} finds nothing reachable ({@code RuleId.BLD_BG_070}) and
     * {@code Command.ExecuteOrder} falls straight through to a bare {@code Event.OrderReturned},
     * exactly like every other order type's own "closes in one command via {@code ExecuteOrder}"
     * case did before M7.1/M10.2 gave Mobilize/Research real content.
     */
    public static GameState twoPlayerExecutionPhaseWithOnlyOneBuildOrderLeftAndNoReachableSteps() {
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        return baseTwoPlayerSetup()
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganBuild)))
                .order(kerriganBuild, TARSONIS)
                .eventDeck(new EventCardId(10))
                .build();
    }

    /**
     * The same shape as {@link #twoPlayerExecutionPhaseWithOnlyOneOrderLeft()}, but Kerrigan's one
     * remaining order is a Build order whose {@code Frame.BuildFrame} is already open at {@link
     * BuildStep#BASE} — the fixed order's last enum value, so {@code
     * BuildOrderQuery.nextReachableStep} is always empty regardless of board state, making {@code
     * Command.PassBuildStep} close the order out unconditionally. Exercises the same
     * last-order-of-Execution-Phase transition via a different Decider branch than {@link
     * #twoPlayerExecutionPhaseWithOnlyOneOrderLeft()}.
     */
    public static GameState twoPlayerExecutionPhaseWithKerrigansOnlyOrderInBuildFrameAtBaseStep() {
        OrderId kerriganBuild = new OrderId(KERRIGAN, OrderType.BUILD, false, 0);
        return baseTwoPlayerSetup()
                .stack(
                        new Frame.BuildFrame(BuildStep.BASE, kerriganBuild, PRIDEWATER, 0, false, false, false, false, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(kerriganBuild)))
                .order(kerriganBuild, PRIDEWATER)
                .build();
    }

    /**
     * A two-player Regrouping-Phase snapshot (M5.2, {@code RuleId.REGR_BG_010}): otherwise the same
     * board as {@link #twoPlayerMidGame()}, but the flow stack's top frame is a content-free {@code
     * Frame.RegroupingFrame} at its first step. No orders remain anywhere, matching the state the
     * Execution Phase's last return actually leaves behind.
     */
    public static GameState twoPlayerRegroupingPhase() {
        return baseTwoPlayerSetup()
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .build();
    }

    /** {@link #twoPlayerGameOver(VictoryResolution)} defaulted to a {@code VictoryKind.NORMAL} one. */
    public static GameState twoPlayerGameOver() {
        return twoPlayerGameOver(victoryResolution(VictoryKind.NORMAL));
    }

    /**
     * A two-player terminal snapshot (M5.2, {@code RuleId.WIN_BG_010}): the flow stack's top frame
     * is {@code Frame.GameOverFrame}, naming Kerrigan the sole winner of {@code resolution} —
     * {@code Decider}'s refuse-everything guard must hold against it, citing whichever {@code
     * WIN-BG-*} rule {@code resolution.kind()} maps to.
     */
    public static GameState twoPlayerGameOver(VictoryResolution resolution) {
        return baseTwoPlayerSetup()
                .stack(new Frame.GameOverFrame(resolution, HashTreePSet.singleton(KERRIGAN)))
                .build();
    }

    /**
     * One representative {@link VictoryResolution} per {@link VictoryKind}, with Kerrigan the
     * winner throughout — enough to exercise every variant's own fields (thresholds/crossers,
     * qualifiers, the "The End Draws Near" count and its {@code RuleId.WIN_BG_120} override flag,
     * the lone survivor) without each caller hand-rolling one. The Normal and End-game variants
     * carry a full {@code RuleId.WIN_BG_030} {@link Tiebreak} over both seats; the Special variant
     * carries a single-qualifier one with no rung ever firing, which is itself the {@code
     * decidedBy}-empty case {@code Tiebreak}'s own Javadoc distinguishes.
     */
    public static VictoryResolution victoryResolution(VictoryKind kind) {
        return switch (kind) {
            case NORMAL -> new VictoryResolution.Normal(
                    HashTreePMap.<PlayerId, Integer>empty().plus(KERRIGAN, 15).plus(RAYNOR, 15),
                    HashTreePSet.singleton(KERRIGAN),
                    twoSeatTiebreak(Optional.of(Tiebreaker.CONQUEST_POINTS)));
            case SPECIAL -> new VictoryResolution.Special(
                    HashTreePSet.singleton(KERRIGAN),
                    new Tiebreak(Optional.empty(),
                            HashTreePMap.<PlayerId, VictoryStandings>empty()
                                    .plus(KERRIGAN, new VictoryStandings(16, 9, 4, 2, 6))));
            case END_GAME -> new VictoryResolution.EndGame(
                    2, false, Optional.of(twoSeatTiebreak(Optional.of(Tiebreaker.TOTAL_RESOURCES))));
            case ELIMINATION -> new VictoryResolution.Elimination(KERRIGAN);
            case SCENARIO -> new VictoryResolution.Scenario(ScenarioGoal.BOTH_CRYSTALS_HOME);
        };
    }

    private static Tiebreak twoSeatTiebreak(Optional<Tiebreaker> decidedBy) {
        return new Tiebreak(decidedBy, HashTreePMap.<PlayerId, VictoryStandings>empty()
                .plus(KERRIGAN, new VictoryStandings(16, 9, 4, 2, 6))
                .plus(RAYNOR, new VictoryStandings(16, 7, 3, 2, 6)));
    }

    /**
     * The same snapshot as {@link #twoPlayerExecutionPhase()}, but with Kerrigan already flagged
     * {@code Player.eliminated} (M5.7, {@code RuleId.WIN_BG_090}) — folded through the real {@link
     * Applier#apply} rather than hand-built, so this fixture stays a genuine consequence of {@code
     * Event.PlayerEliminated}'s own fold, not a parallel reconstruction of it.
     */
    public static GameState twoPlayerExecutionPhaseWithKerriganEliminated() {
        return Applier.apply(twoPlayerExecutionPhase(), new Event.PlayerEliminated(KERRIGAN));
    }

    /**
     * A two-player Regrouping Step 8 snapshot (M5.5, {@code RuleId.REGR_BG_140}), built fresh
     * rather than layered on {@link #baseTwoPlayerSetup()} to avoid that fixture's own leftover
     * {@code DrawnUnread} card: the flow stack's top frame is a {@code Frame.RegroupingFrame} at
     * {@code RegroupingStep.PLAY_EVENT_CARDS}, with Kerrigan already holding one {@code
     * EventCardLocation.Revealed} card ({@code engine.catalog.CatalogFixtures.EVENT_CARD_NORMAL})
     * — Raynor holds none, so {@code EventCardTurnQuery.currentPlayer} names Kerrigan.
     */
    public static GameState twoPlayerRegroupingStepEight() {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(minimalPlayer(KERRIGAN))
                .player(minimalPlayer(RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(
                        engine.catalog.CatalogFixtures.EVENT_CARD_NORMAL,
                        new EventCardLocation.Revealed(KERRIGAN))
                .build();
    }

    /** A bare-minimum {@link Player} for M4.7 obstruction fixtures, where no resource payment is exercised. */
    private static Player minimalPlayer(PlayerId id) {
        return new Player(
                id, factionOf(id), 0,
                new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    private static GameStateBuilder twoPlayerExecutionPhaseBuilder(Optional<OrderId> revealed) {
        GameStateBuilder builder = baseTwoPlayerSetup().stack(new Frame.ExecutionFrame(KERRIGAN, revealed));
        for (int i = 0; i < 4; i++) {
            builder.order(new OrderId(KERRIGAN, OrderType.BUILD, false, i), PRIDEWATER);
            builder.order(new OrderId(RAYNOR, OrderType.BUILD, false, i), TARSONIS);
        }
        return builder;
    }

    private static GameStateBuilder baseTwoPlayerSetup() {
        RouteId charToTarsonis = new RouteId(0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        UnitId zergling = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        UnitId marine = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
        ResourceCardId.AreaResourceCardId charResource = new ResourceCardId.AreaResourceCardId(PRIDEWATER, 0);
        // Real Tarsonis's area 0 carries no Resource card at all (it's a conquest-point area);
        // area 1 is the real GAS card (capacity 2).
        ResourceCardId.AreaResourceCardId tarsonisResource =
                new ResourceCardId.AreaResourceCardId(TARSONIS, 1);

        Player kerrigan = new Player(
                KERRIGAN, factionOf(KERRIGAN), 0,
                new WorkerPool(3, 1, HashTreePMap.singleton(charResource, 2)),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.singleton(CatalogFixtures.COMBAT_CARD_1),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());

        Player raynor = new Player(
                RAYNOR, factionOf(RAYNOR), 0,
                new WorkerPool(4, 0, HashTreePMap.singleton(tarsonisResource, 1)),
                HashTreePMap.empty(),
                HashTreePMap.empty(),
                TreePVector.empty(),
                HashTreePSet.empty(),
                HashTreePSet.empty(),
                HashTreePSet.singleton(CatalogFixtures.TECH_CARD_1),
                HashTreePSet.empty(),
                false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());

        return new GameStateBuilder()
                .round(1)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .seed(42L)
                .player(kerrigan)
                .player(raynor)
                .planet(PRIDEWATER, 3)
                .planet(TARSONIS, 3)
                .route(charToTarsonis,
                        new RouteEndpoint(PRIDEWATER, Side.NORTH),
                        new RouteEndpoint(TARSONIS, Side.SOUTH))
                .base(kerriganBase, PRIDEWATER, 0)
                .base(raynorBase, TARSONIS, 0)
                .unit(zergling, PRIDEWATER, 0)
                .unit(marine, TARSONIS, 0)
                .resourceCard(charResource, KERRIGAN)
                .resourceCard(tarsonisResource, RAYNOR)
                .eventCard(new EventCardId(2), new EventCardLocation.DrawnUnread(KERRIGAN))
                .eventDeck(new EventCardId(0), new EventCardId(1));
    }
}
