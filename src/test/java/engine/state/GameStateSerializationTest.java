package engine.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Ability;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.ResourceType;
import engine.catalog.Stage;
import engine.catalog.UnitDefId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * M1 exit criterion (docs/implementation-plan.md): a realistic two-player mid-game state can be built
 * from only pre-existing catalog ids and round-trips through serialization. Every new state
 * shape gets this treatment (CLAUDE.md "Serialization is proven continuously").
 */
class GameStateSerializationTest {

    @Test
    void twoPlayerMidGameRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerMidGame();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code UnitId.owner} (gap-fix Step 0, docs/architecture.md §4): a bare {@code Unit} round-trips
     * with its id's permanent owner fact intact, distinguishing it from another unit of the exact
     * same type/index owned by a different player — the new shape this step adds.
     */
    @Test
    void unitIdOwnerRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        UnitId unitId = new UnitId(owner, new UnitDefId("zerg_zergling"), 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("abaddon"), 2)
                .unit(unitId, new PlanetId("abaddon"), 0)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(owner, restored.units().get(unitId).id().owner());
    }

    /**
     * {@code Unit.location} ({@code UnitLocation.HeldOnLeadershipCard}, docs/brood-war-plan.md §3
     * Decision D11, BW3): a unit held off-board on a Leadership card round-trips too — the new
     * sealed variant {@link #unitIdOwnerRoundTripsThroughSerialization}'s {@code InArea} case
     * doesn't exercise.
     */
    @Test
    void unitHeldOnLeadershipCardRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        UnitId unitId = new UnitId(owner, new UnitDefId("terran_ghost"), 0);
        LeadershipCardId card = new LeadershipCardId(Faction.RAYNOR, engine.catalog.Stage.I, 0);
        GameState withOnBoardUnit = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("abaddon"), 2)
                .unit(unitId, new PlanetId("abaddon"), 0)
                .build();
        GameState original = new GameState(
                withOnBoardUnit.flow(), withOnBoardUnit.rng(), withOnBoardUnit.ruleset(), withOnBoardUnit.players(),
                withOnBoardUnit.planets(), withOnBoardUnit.routes(),
                withOnBoardUnit.units().plus(unitId, new Unit(unitId, new UnitLocation.HeldOnLeadershipCard(card))),
                withOnBoardUnit.orders(), withOnBoardUnit.orderStacks(), withOnBoardUnit.bases(),
                withOnBoardUnit.installations(), withOnBoardUnit.transports(), withOnBoardUnit.resourceCards(), withOnBoardUnit.eventCards(),
                withOnBoardUnit.eventDeck(), withOnBoardUnit.guardTokens(), withOnBoardUnit.conquestPointTokens());

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(new UnitLocation.HeldOnLeadershipCard(card), restored.units().get(unitId).location());
        assertTrue(restored.units().get(unitId).inArea().isEmpty());
    }

    /**
     * {@code Unit.mindControlledBy} ({@code KEY-BW-260}, BW8.4, docs/brood-war-plan.md §3 Decision
     * D5): a mind-controlled unit's stolen-controller fact round-trips too — the new trailing field
     * {@link #unitIdOwnerRoundTripsThroughSerialization}'s bare-unit case leaves at its {@code
     * Optional.empty()} default.
     */
    @Test
    void mindControlledUnitRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        PlayerId controller = new PlayerId("controller");
        UnitId unitId = new UnitId(owner, new UnitDefId("terran_marine"), 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, controller)
                .planet(new PlanetId("abaddon"), 2)
                .mindControlledUnit(unitId, new PlanetId("abaddon"), 0, controller)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(java.util.Optional.of(controller), restored.units().get(unitId).mindControlledBy());
        assertEquals(owner, restored.units().get(unitId).id().owner());
    }

    /**
     * {@code Installation}/{@code InstallationId} ({@code INST-BW-010}…{@code 050}, BW4.1): a thin
     * id+location entity mirroring {@link Base}'s own shape — the new state shape this step adds.
     * No producer wires it into the flow yet, so this is a hand-built fixture, the same treatment
     * {@code UnitLocation}'s own BW3.1 step got.
     */
    @Test
    void installationRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        InstallationId installationId =
                new InstallationId(owner, engine.catalog.CatalogFixtures.INFESTED_COMMAND_CENTER, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("abaddon"), 2)
                .installation(installationId, new PlanetId("abaddon"), 0)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(
                new Installation(installationId, new PlanetId("abaddon"), 0),
                restored.installations().get(installationId));
    }

    /**
     * {@code GuardToken}/{@code GuardTokenId} ({@code DEF-BW-040}, BW6): a thin id+location entity
     * mirroring {@link Base}'s own shape, the new state shape this milestone adds.
     */
    @Test
    void guardTokenRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        GuardTokenId guardTokenId = new GuardTokenId(owner, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("abaddon"), 2)
                .guardToken(guardTokenId, new PlanetId("abaddon"), 0)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(
                new GuardToken(guardTokenId, new PlanetId("abaddon"), 0), restored.guardTokens().get(guardTokenId));
    }

    /**
     * {@code ConquestPointToken}/{@code ConquestPointTokenId} (Tactical Mastery, BW10.12): the new
     * {@code GameState.conquestPointTokens} map, mirroring {@link #guardTokenRoundTripsThroughSerialization}.
     */
    @Test
    void conquestPointTokenRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        ConquestPointTokenId tokenId = new ConquestPointTokenId(owner, 1);
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("bhekar_ro"), 3)
                .conquestPointToken(tokenId, new PlanetId("bhekar_ro"), 2)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(
                new ConquestPointToken(tokenId, new PlanetId("bhekar_ro"), 2), restored.conquestPointTokens().get(tokenId));
    }

    /**
     * {@code Frame.DefendFrame} ({@code DEF-BW-020}…{@code 040}, BW6): the Defend order's own Move
     * Units sub-step frame, including a non-empty {@code movedThisOrder}.
     */
    @Test
    void defendFrameRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        UnitId unit = new UnitId(owner, engine.catalog.CatalogFixtures.ZERG_ZERGLING, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("abaddon"), 2)
                .unit(unit, new PlanetId("abaddon"), 0)
                .stack(
                        new Frame.DefendFrame(owner, new PlanetId("abaddon"), 1, HashTreePSet.singleton(unit)),
                        new Frame.PlanningFrame(TreePVector.singleton(owner)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.DefendFrame restoredFrame = (Frame.DefendFrame) restored.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(unit), restoredFrame.movedThisOrder());
    }

    /**
     * {@code Frame.HeroRetaliationFrame} ({@code HERO-BW-030}, BW10.5, Decision D12): pushed above
     * whatever frame was on top when a hero with an on-destruction ability died — here a {@code
     * Frame.RegroupingFrame}, proving the "arbitrary frame below" shape survives the round trip too.
     */
    @Test
    void heroRetaliationFrameRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        UnitId hero = new UnitId(owner, CatalogFixtures.PROTOSS_CARRIER, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("abaddon"), 2)
                .stack(
                        new Frame.HeroRetaliationFrame(owner, hero, new PlanetId("abaddon")),
                        new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.HeroRetaliationFrame restoredFrame = (Frame.HeroRetaliationFrame) restored.flow().stack().get(0);
        assertEquals(owner, restoredFrame.player());
        assertEquals(hero, restoredFrame.hero());
        assertEquals(new PlanetId("abaddon"), restoredFrame.planet());
    }

    /**
     * {@code HeroRetaliationTarget} (BW10.5): every one of the three variants round-trips. Not a
     * {@code GameState} field itself (it rides {@code Command.ChooseHeroRetaliationTarget}/{@code
     * Event.HeroRetaliationTargetDestroyed} instead), so round-tripped directly rather than nested
     * inside a {@code GameState}, mirroring how {@code AbilityTest}/{@code CollateralDamageChoiceTest}
     * -shaped payload types are proven elsewhere in this project.
     */
    @Test
    void heroRetaliationTargetVariantsRoundTripThroughSerialization() {
        PlayerId enemy = new PlayerId("enemy");
        UnitId targetUnit = new UnitId(enemy, CatalogFixtures.TERRAN_MARINE, 0);
        BaseId targetBase = new BaseId(enemy, 0);
        InstallationId targetInstallation = new InstallationId(enemy, CatalogFixtures.OVERMIND_TOKEN, 0);

        for (HeroRetaliationTarget target : List.of(
                new HeroRetaliationTarget.DestroyUnit(targetUnit),
                new HeroRetaliationTarget.DestroyBase(targetBase),
                new HeroRetaliationTarget.DestroyInstallation(targetInstallation))) {
            HeroRetaliationTarget restoredTarget = roundTripTarget(target);
            assertNotSame(target, restoredTarget);
            assertEquals(target, restoredTarget);
        }
    }

    private static HeroRetaliationTarget roundTripTarget(HeroRetaliationTarget target) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(target);
            }
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (HeroRetaliationTarget) in.readObject();
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError("HeroRetaliationTarget failed to round-trip through serialization", e);
        }
    }

    /**
     * {@code Player.resourceTokens} ({@code RuleId.RES_BW_105}, BW2): a player holding resource
     * tokens round-trips with their per-type counts intact — the new shape this milestone adds.
     */
    @Test
    void playerResourceTokensRoundTripThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("abaddon"), 2)
                .player(new Player(
                        owner, Faction.KERRIGAN, 0,
                        new WorkerPool(0, 0, HashTreePMap.empty()),
                        HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        false,
                        HashTreePMap.<ResourceType, Integer>empty()
                                .plus(ResourceType.MINERAL, 2)
                                .plus(ResourceType.GAS, 1), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty()))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(2, restored.players().get(owner).resourceTokens().get(ResourceType.MINERAL));
        assertEquals(1, restored.players().get(owner).resourceTokens().get(ResourceType.GAS));
    }

    /**
     * {@code Player.specialOrderPool} ({@code RuleId.SPO_BW_035}, BW5.1): a player holding pooled
     * gold order tokens round-trips with their per-type counts intact — the new shape this
     * milestone adds.
     */
    @Test
    void playerSpecialOrderPoolRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner, new PlayerId("other"))
                .planet(new PlanetId("abaddon"), 2)
                .player(new Player(
                        owner, Faction.KERRIGAN, 0,
                        new WorkerPool(0, 0, HashTreePMap.empty()),
                        HashTreePMap.empty(), HashTreePMap.empty(), TreePVector.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePMap.<OrderType, Integer>empty()
                                .plus(OrderType.BUILD, 1)
                                .plus(OrderType.MOBILIZE, 2)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(1, restored.players().get(owner).specialOrderPool().get(OrderType.BUILD));
        assertEquals(2, restored.players().get(owner).specialOrderPool().get(OrderType.MOBILIZE));
    }

    /** {@code Frame.ExecutionFrame} (M4.2): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhase();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code Frame.ExecutionFrame.pendingOrderRevealReactions} (BW3.6, Decision D12): unlike
     * {@link #twoPlayerExecutionPhaseRoundTripsThroughSerialization}'s empty roster, this proves
     * the field itself round-trips once it genuinely holds a pending reactor.
     */
    @Test
    void executionFrameWithPendingOrderRevealReactionsRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        OrderId order = new OrderId(player1, OrderType.MOBILIZE, false, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.ExecutionFrame(
                        player1, java.util.Optional.of(order), HashTreePSet.singleton(player2)))
                .order(order, new PlanetId("abaddon"))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code Frame.ExecutionFrame.starTreatedAsSpecial} (docs/brood-war-plan.md §3 Decision D13,
     * BW5.3): unlike the two fixtures above's own {@code false} default, this proves the field
     * itself round-trips once genuinely set.
     */
    @Test
    void executionFrameWithStarTreatedAsSpecialRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        OrderId order = new OrderId(player1, OrderType.STAR, false, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.ExecutionFrame(
                        player1, java.util.Optional.of(order), HashTreePSet.empty(), true))
                .order(order, new PlanetId("abaddon"))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(((Frame.ExecutionFrame) restored.flow().stack().get(0)).starTreatedAsSpecial());
    }

    /**
     * {@code Frame.ExecutionFrame.rechargeDepletedThisPhase} ({@code KEY-BW-270}, BW8.5): the
     * play-area Technology cards that have already recharged a discarded card once this Action
     * Phase round-trip too — the field {@link #executionFrameWithStarTreatedAsSpecialRoundTripsThroughSerialization}'s
     * own fixture leaves at its empty default.
     */
    @Test
    void executionFrameWithRechargeDepletedThisPhaseRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        OrderId order = new OrderId(player1, OrderType.MOBILIZE, false, 0);
        CardId grantingTechnology = new CardId(700);
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.ExecutionFrame(
                        player1, java.util.Optional.of(order), HashTreePSet.empty(), false,
                        HashTreePSet.singleton(grantingTechnology)))
                .order(order, new PlanetId("abaddon"))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(
                HashTreePSet.singleton(grantingTechnology),
                ((Frame.ExecutionFrame) restored.flow().stack().get(0)).rechargeDepletedThisPhase());
    }

    /**
     * {@code Frame.ExecutionFrame.maelstromBlockers} (docs/brood-war-plan.md §3 Decisions D8/D12,
     * BW9.14): the players who've played Maelstrom against the currently-revealed order round-trip
     * too — the field every other fixture above leaves at its empty default.
     */
    @Test
    void executionFrameWithMaelstromBlockersRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        OrderId order = new OrderId(player1, OrderType.MOBILIZE, false, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.ExecutionFrame(
                        player1, java.util.Optional.of(order), HashTreePSet.empty(), false, HashTreePSet.empty(),
                        HashTreePSet.singleton(player2)))
                .order(order, new PlanetId("abaddon"))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(
                HashTreePSet.singleton(player2),
                ((Frame.ExecutionFrame) restored.flow().stack().get(0)).maelstromBlockers());
    }

    /** {@code Frame.BuildFrame} (M4.4): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseWithABuildFrameOpenRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UPGRADES);

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.MobilizeFrame} (M7.1): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseWithAMobilizeFrameOpenRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.MobilizeFrame.assistModuleUsedThisOrder} (Brood War, {@code MOD-BW-130}, BW7.2). */
    @Test
    void mobilizeFrameWithAssistModuleUsedThisOrderRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        Frame.MobilizeFrame frame = (Frame.MobilizeFrame) original.flow().stack().get(0);
        Frame.MobilizeFrame withAssistModuleUsed = frame.withAssistModuleUsedThisOrder(true);
        Flow flow = original.flow();
        GameState withStack = new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().with(0, withAssistModuleUsed)),
                original.rng(), original.ruleset(), original.players(), original.planets(), original.routes(),
                original.units(), original.orders(), original.orderStacks(), original.bases(), original.installations(), original.transports(),
                original.resourceCards(), original.eventCards(), original.eventDeck(), original.guardTokens(), original.conquestPointTokens());

        GameState restored = roundTrip(withStack);

        assertNotSame(withStack, restored);
        assertEquals(withStack, restored);
    }

    /** {@code Frame.MobilizeFrame.offensiveModuleTransportsUsedThisOrder} (Brood War, {@code MOD-BW-140}, BW7.3). */
    @Test
    void mobilizeFrameWithOffensiveModuleTransportsUsedThisOrderRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();
        Frame.MobilizeFrame frame = (Frame.MobilizeFrame) original.flow().stack().get(0);
        engine.state.TransportId transport = new engine.state.TransportId(GameStateFixtures.KERRIGAN, 0);
        Frame.MobilizeFrame withOffensiveModuleTransportUsed = frame.withOffensiveModuleTransportsUsedThisOrder(
                org.pcollections.HashTreePSet.singleton(transport));
        Flow flow = original.flow();
        GameState withStack = new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().with(0, withOffensiveModuleTransportUsed)),
                original.rng(), original.ruleset(), original.players(), original.planets(), original.routes(),
                original.units(), original.orders(), original.orderStacks(), original.bases(), original.installations(), original.transports(),
                original.resourceCards(), original.eventCards(), original.eventDeck(), original.guardTokens(), original.conquestPointTokens());

        GameState restored = roundTrip(withStack);

        assertNotSame(withStack, restored);
        assertEquals(withStack, restored);
    }

    /** {@code Frame.ResearchFrame} (M10.2): every new state shape gets this treatment. */
    @Test
    void researchFrameRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        OrderId order = new OrderId(player1, OrderType.RESEARCH, false, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .planet(new PlanetId("abaddon"), 2)
                .stack(
                        new Frame.ResearchFrame(
                                order, new PlanetId("abaddon"), ResearchStep.TECHNOLOGY, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(player1, java.util.Optional.of(order)))
                .order(order, new PlanetId("abaddon"))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code Frame.ResearchFrame.purchasedCombatDeckCards} (M10.4, {@code SPO-BG-110}): unlike
     * {@link #researchFrameRoundTripsThroughSerialization}'s empty set, this proves the field
     * itself round-trips once it genuinely holds a pending card.
     */
    @Test
    void researchFrameWithPurchasedCombatDeckCardsRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        OrderId order = new OrderId(player1, OrderType.RESEARCH, true, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .planet(new PlanetId("abaddon"), 2)
                .stack(
                        new Frame.ResearchFrame(
                                order, new PlanetId("abaddon"), ResearchStep.SPECIAL_CAPABILITY,
                                HashTreePSet.singleton(new CardId(500))),
                        new Frame.ExecutionFrame(player1, java.util.Optional.of(order)))
                .order(order, new PlanetId("abaddon"))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code Frame.BuildFrame.specialDiscountUsed} (M10.4, {@code SPO-BG-060}) and {@code
     * builtThisOrder} (gap-fix, {@code RuleId.BLG_BG_090}): every new state shape gets this
     * treatment.
     */
    @Test
    void buildFrameWithSpecialDiscountUsedAndBuiltThisOrderRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        Frame.BuildFrame frame = (Frame.BuildFrame) original.flow().stack().get(0);
        UnitId builtUnit = new UnitId(GameStateFixtures.KERRIGAN, new UnitDefId("zerg_zergling"), 0);
        Frame.BuildFrame withDiscountUsed = new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(), frame.unitsBuilt(), frame.baseBuilt(),
                frame.buildingPurchased(), frame.modulePurchased(), true, HashTreePSet.singleton(builtUnit));
        Flow flow = original.flow();
        GameState withStack = new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().with(0, withDiscountUsed)),
                original.rng(), original.ruleset(), original.players(), original.planets(), original.routes(),
                original.units(), original.orders(), original.orderStacks(), original.bases(), original.installations(), original.transports(),
                original.resourceCards(), original.eventCards(), original.eventDeck(), original.guardTokens(), original.conquestPointTokens());

        GameState restored = roundTrip(withStack);

        assertNotSame(withStack, restored);
        assertEquals(withStack, restored);
    }

    /** {@code Frame.BuildFrame.freeBuildUsed} (Make Do With Little, BW10.11): every new state shape gets this treatment. */
    @Test
    void buildFrameWithFreeBuildUsedRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansBuildFrameOpen(BuildStep.UNITS);
        Frame.BuildFrame frame = (Frame.BuildFrame) original.flow().stack().get(0);
        Frame.BuildFrame withFreeBuildUsed = new Frame.BuildFrame(
                frame.step(), frame.order(), frame.planet(), frame.unitsBuilt(), frame.baseBuilt(),
                frame.buildingPurchased(), frame.modulePurchased(), frame.specialDiscountUsed(),
                frame.builtThisOrder(), true);
        Flow flow = original.flow();
        GameState withStack = new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().with(0, withFreeBuildUsed)),
                original.rng(), original.ruleset(), original.players(), original.planets(), original.routes(),
                original.units(), original.orders(), original.orderStacks(), original.bases(), original.installations(), original.transports(),
                original.resourceCards(), original.eventCards(), original.eventDeck(), original.guardTokens(), original.conquestPointTokens());

        GameState restored = roundTrip(withStack);

        assertNotSame(withStack, restored);
        assertEquals(withStack, restored);
    }

    /** {@code Frame.BattleFrame} (M7.3): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseWithABattleFrameOpenRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /** {@code Frame.BattleFrame.defensiveModuleUsed} (Brood War, {@code MOD-BW-120}, BW7.1). */
    @Test
    void battleFrameWithDefensiveModuleUsedRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Frame.BattleFrame frame = (Frame.BattleFrame) original.flow().stack().get(0);
        Frame.BattleFrame withDefensiveModuleUsed = frame.withDefensiveModuleUsed(true);
        Flow flow = original.flow();
        GameState withStack = new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().with(0, withDefensiveModuleUsed)),
                original.rng(), original.ruleset(), original.players(), original.planets(), original.routes(),
                original.units(), original.orders(), original.orderStacks(), original.bases(), original.installations(), original.transports(),
                original.resourceCards(), original.eventCards(), original.eventDeck(), original.guardTokens(), original.conquestPointTokens());

        GameState restored = roundTrip(withStack);

        assertNotSame(withStack, restored);
        assertEquals(withStack, restored);
    }

    /**
     * {@code Frame.BattleFrame.guardTokenHealthBonus} (Brood War, {@code BTL-BW-035}/{@code
     * DEF-BW-060}, gap-fix — see {@code docs/plans/gap-fix-guard-token-health-bonus-collision-plan.md}).
     */
    @Test
    void battleFrameWithGuardTokenHealthBonusRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithABattleFrameOpen();
        Frame.BattleFrame frame = (Frame.BattleFrame) original.flow().stack().get(0);
        Frame.BattleFrame withGuardTokenHealthBonus =
                frame.withGuardTokenHealthBonus(HashTreePSet.singleton(BattleSide.DEFENDER));
        Flow flow = original.flow();
        GameState withStack = new GameState(
                new Flow(flow.round(), flow.firstPlayer(), flow.turnOrder(), flow.stack().with(0, withGuardTokenHealthBonus)),
                original.rng(), original.ruleset(), original.players(), original.planets(), original.routes(),
                original.units(), original.orders(), original.orderStacks(), original.bases(), original.installations(), original.transports(),
                original.resourceCards(), original.eventCards(), original.eventDeck(), original.guardTokens(), original.conquestPointTokens());

        GameState restored = roundTrip(withStack);

        assertNotSame(withStack, restored);
        assertEquals(withStack, restored);
    }

    /** {@code Frame.RegroupingFrame} (M5.2): every new state shape gets this treatment. */
    @Test
    void twoPlayerRegroupingPhaseRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerRegroupingPhase();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code Frame.RegroupingFrame.pendingResourceTokenChoices}/{@code pendingUndepleteChoices}
     * (BW3.10, Storage Facilities/Riches Of Aiur): unlike {@link
     * #twoPlayerRegroupingPhaseRoundTripsThroughSerialization}'s empty rosters, this proves both
     * fields round-trip once they genuinely hold a pending player.
     */
    @Test
    void regroupingFrameWithPendingResourceTokenAndUndepleteChoicesRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.singleton(player1), HashTreePSet.singleton(player2)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code Frame.RegroupingFrame.pendingWarpGateRelocationChoices} (Warp Gate, BW4.4): a
     * genuinely non-empty roster round-trips too, mirroring {@link
     * #regroupingFrameWithPendingResourceTokenAndUndepleteChoicesRoundTripsThroughSerialization}.
     */
    @Test
    void regroupingFrameWithPendingWarpGateRelocationChoicesRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.singleton(player1)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restored.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(player1), frame.pendingWarpGateRelocationChoices());
    }

    /**
     * {@code Frame.RegroupingFrame.pendingHeroPlacements} (BW10.1, {@code HERO-BW-020}/{@code
     * 040}): a genuinely non-empty roster round-trips too, mirroring {@link
     * #regroupingFrameWithPendingWarpGateRelocationChoicesRoundTripsThroughSerialization}.
     */
    @Test
    void regroupingFrameWithPendingHeroPlacementsRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.singleton(player1)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restored.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(player1), frame.pendingHeroPlacements());
    }

    /**
     * {@code Frame.RegroupingFrame.pendingFreeHeroResearch} ({@code HERO-BW-030}, BW10.6, Sarah
     * Kerrigan): a genuinely non-empty roster round-trips too, mirroring {@link
     * #regroupingFrameWithPendingHeroPlacementsRoundTripsThroughSerialization}.
     */
    @Test
    void regroupingFrameWithPendingFreeHeroResearchRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.singleton(player1)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restored.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(player1), frame.pendingFreeHeroResearch());
    }

    /**
     * {@code Frame.RegroupingFrame.pendingHeroRespawn} (BW10.7, Torrasque): a genuinely non-empty
     * roster round-trips too, mirroring {@link
     * #regroupingFrameWithPendingHeroPlacementsRoundTripsThroughSerialization}.
     */
    @Test
    void regroupingFrameWithPendingHeroRespawnRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty())
                        .withPendingHeroRespawn(HashTreePSet.singleton(player1)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restored.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(player1), frame.pendingHeroRespawn());
    }

    /**
     * {@code Frame.RegroupingFrame.pendingCombatDeckSearch} ({@code HERO-BW-030}, BW10.8, The
     * Norad II): a genuinely non-empty roster round-trips too, mirroring {@link
     * #regroupingFrameWithPendingHeroPlacementsRoundTripsThroughSerialization}.
     */
    @Test
    void regroupingFrameWithPendingCombatDeckSearchRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty())
                        .withPendingCombatDeckSearch(HashTreePSet.singleton(player1)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restored.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(player1), frame.pendingCombatDeckSearch());
    }

    /**
     * {@code Frame.RegroupingFrame.pendingInstallationDecision} (Cerebrate Doggath, BW10.9): a
     * genuinely non-empty decision round-trips too, mirroring {@link
     * #regroupingFrameWithPendingCombatDeckSearchRoundTripsThroughSerialization}.
     */
    @Test
    void regroupingFrameWithPendingInstallationDecisionRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty())
                        .withPendingInstallationDecision(java.util.Optional.of(new Frame.PendingInstallationDecision(
                                player1, CatalogFixtures.CEREBRATE_TOKEN))))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restored.flow().stack().get(0);
        assertEquals(
                java.util.Optional.of(new Frame.PendingInstallationDecision(player1, CatalogFixtures.CEREBRATE_TOKEN)),
                frame.pendingInstallationDecision());
    }

    /**
     * {@code Unit.heroFrom} ({@code RuleId.HERO_BW_020}, BW10.1, docs/plans/bw10-heroes-stage-two-
     * leadership-plan.md Decision D1): a hero's granting card round-trips too — mirrors {@link
     * #mindControlledUnitRoundTripsThroughSerialization}'s identical treatment of {@code
     * mindControlledBy}.
     */
    @Test
    void heroUnitRoundTripsThroughSerialization() {
        PlayerId owner = new PlayerId("owner");
        LeadershipCardId card = new LeadershipCardId(engine.catalog.Faction.OVERMIND, engine.catalog.Stage.II, 1);
        UnitId unitId = new UnitId(owner, new UnitDefId("zerg_ultralisk"), 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(owner)
                .turnOrder(owner)
                .planet(new PlanetId("abaddon"), 2)
                .heroUnit(unitId, new PlanetId("abaddon"), 0, card)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(java.util.Optional.of(card), restored.units().get(unitId).heroFrom());
        assertEquals(java.util.Optional.empty(), restored.units().get(unitId).mindControlledBy());
    }

    /** {@code Frame.GameOverFrame} (M5.2): every new state shape gets this treatment. */
    @Test
    void twoPlayerGameOverRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerGameOver();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code RuleId.WIN_BG_010}: every {@code VictoryResolution} variant {@code
     * Frame.GameOverFrame.resolution} can carry gets this same treatment — including the nested
     * {@code Tiebreak}/{@code VictoryStandings} shapes the Normal, Special and End-game variants
     * hold, which is the whole reason the victory explanation had to be {@code Serializable} to
     * live in state at all.
     */
    @Test
    void twoPlayerGameOverRoundTripsThroughSerializationForEveryVictoryKind() {
        for (VictoryKind kind : VictoryKind.values()) {
            GameState original = GameStateFixtures.twoPlayerGameOver(GameStateFixtures.victoryResolution(kind));

            GameState restored = roundTrip(original);

            assertNotSame(original, restored);
            assertEquals(original, restored, kind.toString());
            Frame.GameOverFrame frame = (Frame.GameOverFrame) restored.flow().stack().get(0);
            assertEquals(kind, frame.resolution().kind(), kind.toString());
        }
    }

    /** {@code Player.eliminated} (M5.7, {@code RuleId.WIN_BG_090}): every new state shape gets this treatment. */
    @Test
    void twoPlayerExecutionPhaseWithKerriganEliminatedRoundTripsThroughSerialization() {
        GameState original = GameStateFixtures.twoPlayerExecutionPhaseWithKerriganEliminated();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertTrue(restored.players().get(GameStateFixtures.KERRIGAN).eliminated());
    }

    /** {@code Frame.SetupFrame} / {@code GameState.newGame} (M6.2): every new state shape gets this treatment. */
    @Test
    void freshlyBootstrappedGameRoundTripsThroughSerialization() {
        PVector<PlayerId> players = TreePVector.from(
                List.of(new PlayerId("player1"), new PlayerId("player2"), new PlayerId("player3")));
        GameState original = GameState.newGame(players, new Ruleset(false, HashTreePSet.empty()), 42L);

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code Skirmish.supportingUnits}/{@code Frame.BattleFrame.awaiting} (M8.3): a populated
     * support assignment and a present awaited side both round-trip too — the M8.2 fixture
     * ({@link #twoPlayerExecutionPhaseWithABattleFrameOpenRoundTripsThroughSerialization}) only
     * ever exercised both fields empty.
     */
    @Test
    void battleFrameAtStepFiveWithASupportAssignmentRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 0);
        UnitId supportingUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 1);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        Skirmish skirmish = new Skirmish(attackerUnit, defenderUnit, HashTreePSet.singleton(supportingUnit));
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.ASSIGN_SUPPORT, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withAwaiting(java.util.Optional.of(BattleSide.DEFENDER))
                        .withSkirmishes(TreePVector.singleton(skirmish)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(BattleSide.DEFENDER), frame.awaiting());
        assertEquals(HashTreePSet.singleton(supportingUnit), frame.skirmishes().get(0).supportingUnits());
    }

    /**
     * {@code Skirmish.CardPlacement} (M8.4): a populated Step 6 card placement — both a hand-placed
     * standard/reinforcement pair, marked {@code faceUp} (post-M11.6 gap-fix), on one side and a
     * deck-played standard (marked {@code standardFromDeck}) on the other — round-trips too,
     * exercising every field {@link
     * #battleFrameAtStepFiveWithASupportAssignmentRoundTripsThroughSerialization} leaves untouched.
     */
    @Test
    void battleFrameAtStepSixWithACardPlacementRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 0);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        CardId standardCard = new CardId(301);
        CardId reinforcementCard = new CardId(302);
        CardId deckStandardCard = new CardId(303);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(),
                new Skirmish.CardPlacement(
                        java.util.Optional.of(standardCard), java.util.Optional.of(reinforcementCard), false, true),
                new Skirmish.CardPlacement(java.util.Optional.of(deckStandardCard), java.util.Optional.empty(), true));
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.PLACE_COMBAT_CARDS, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withAwaiting(java.util.Optional.of(BattleSide.DEFENDER))
                        .withSkirmishes(TreePVector.singleton(skirmish)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        Skirmish restoredSkirmish = frame.skirmishes().get(0);
        assertEquals(java.util.Optional.of(standardCard), restoredSkirmish.attackerCards().standard());
        assertEquals(java.util.Optional.of(reinforcementCard), restoredSkirmish.attackerCards().reinforcement());
        assertFalse(restoredSkirmish.attackerCards().standardFromDeck());
        assertTrue(restoredSkirmish.attackerCards().faceUp(), "faceUp (post-M11.6 gap-fix) round-trips too");
        assertEquals(java.util.Optional.of(deckStandardCard), restoredSkirmish.defenderCards().standard());
        assertTrue(restoredSkirmish.defenderCards().standardFromDeck());
        assertFalse(restoredSkirmish.defenderCards().faceUp());
    }

    /**
     * {@code Frame.BattleFrame.pending} (M9.3, {@code RuleId.KEY_BG_050}): a present {@code
     * PendingBattleDecision.SkirmishResolution} with its {@code awaitingCancelReplacement} facet
     * populated round-trips too. See {@link #battleFrameWithASkirmishResolutionHavingEveryFacetPopulatedRoundTripsThroughSerialization}
     * for every facet populated at once.
     */
    @Test
    void battleFrameWithAPendingCancelReplacementRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 0);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        CardId standardCard = new CardId(301);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(),
                new Skirmish.CardPlacement(java.util.Optional.of(standardCard), java.util.Optional.empty(), false),
                Skirmish.CardPlacement.empty());
        PendingBattleDecision.SkirmishResolution pending = PendingBattleDecision.SkirmishResolution.beginning(0)
                .withAwaitingCancelReplacement(HashTreePSet.singleton(BattleSide.DEFENDER));
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withSkirmishes(TreePVector.singleton(skirmish))
                        .withPending(java.util.Optional.of(pending)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(pending), frame.resolvingSkirmish());
    }

    /**
     * {@code Frame.BattleFrame.triggeredCollateralDamage} ({@code RuleId.KEY_BW_240}): a queue of
     * Collateral Damage triggers waiting for the end of the Resolve Skirmishes step round-trips,
     * order and duplicates included (one front line can hold two grants).
     */
    @Test
    void battleFrameWithTriggeredCollateralDamageRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        TriggeredCollateralDamage attackerTrigger = new TriggeredCollateralDamage(1, BattleSide.ATTACKER);
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withTriggeredCollateralDamage(TreePVector.from(java.util.List.of(
                                new TriggeredCollateralDamage(0, BattleSide.DEFENDER), attackerTrigger, attackerTrigger))))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
    }

    /**
     * {@code Frame.BattleFrame.pending} (M9.3, {@code BTL-BG-210}; F13):
     * a present {@code PendingBattleDecision.SkirmishResolution} parked on a {@code
     * PendingBattleDecision.AbilityPause} round-trips, for every {@code Kind} — the one slot that
     * replaced the three per-keyword {@code Optional<BattleSide>} facets each of which used to need
     * its own round-trip test. {@code abilityIndex} is deliberately non-zero: it is the component
     * the resume cursor actually reads, so a proxy that dropped or defaulted it would still pass a
     * zero-valued case.
     */
    @Test
    void battleFrameWithAPendingAbilityChoiceRoundTripsThroughSerializationForEveryKind() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 0);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(),
                new Skirmish.CardPlacement(java.util.Optional.of(new CardId(301)), java.util.Optional.empty(), false),
                new Skirmish.CardPlacement(java.util.Optional.of(new CardId(302)), java.util.Optional.empty(), false))
                .withRevealedValues(
                        org.pcollections.HashTreePMap.singleton(BattleSide.ATTACKER, 3),
                        org.pcollections.HashTreePMap.singleton(BattleSide.ATTACKER, 4),
                        HashTreePSet.singleton(BattleSide.DEFENDER));

        for (PendingBattleDecision.AbilityPause.Kind kind : PendingBattleDecision.AbilityPause.Kind.values()) {
            PendingBattleDecision.AbilityPause pause =
                    new PendingBattleDecision.AbilityPause(kind, BattleSide.DEFENDER, 2);
            PendingBattleDecision.SkirmishResolution pending = PendingBattleDecision.SkirmishResolution.beginning(0)
                    .withAwaitingCloakWithdrawal(org.pcollections.HashTreePMap.singleton(BattleSide.ATTACKER, attackerUnit),
                            java.util.Optional.of(pause))
                    .withAwaitingAbilityChoice(java.util.Optional.of(pause));
            GameState original = new GameStateBuilder()
                    .firstPlayer(attacker)
                    .turnOrder(attacker, defender)
                    .planet(new PlanetId("abaddon"), 2)
                    .stack(new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, new PlanetId("abaddon"), 0, attacker, defender)
                            .withSkirmishes(TreePVector.singleton(skirmish))
                            .withPending(java.util.Optional.of(pending)))
                    .build();

            GameState restored = roundTrip(original);

            assertNotSame(original, restored);
            assertEquals(original, restored, kind.name());
            Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
            assertEquals(java.util.Optional.of(pending), frame.resolvingSkirmish(), kind.name());
            assertEquals(java.util.Optional.of(pause),
                    frame.resolvingSkirmish().orElseThrow().awaitingAbilityChoice(), kind.name());
        }
    }

    /**
     * {@code Frame.BattleFrame.pending} (M9.4, {@code RuleId.KEY_BG_020}): a present {@code
     * PendingBattleDecision.SkirmishResolution} with its {@code awaitingCloakWithdrawal} facet
     * populated for both sides at once round-trips too.
     */
    @Test
    void battleFrameWithAPendingCloakWithdrawalRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 0);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(),
                new Skirmish.CardPlacement(java.util.Optional.of(new CardId(301)), java.util.Optional.empty(), false),
                new Skirmish.CardPlacement(java.util.Optional.of(new CardId(302)), java.util.Optional.empty(), false));
        org.pcollections.PMap<BattleSide, UnitId> awaitingWithdrawal =
                org.pcollections.HashTreePMap.<BattleSide, UnitId>singleton(BattleSide.DEFENDER, defenderUnit)
                        .plus(BattleSide.ATTACKER, attackerUnit);
        PendingBattleDecision.SkirmishResolution pending =
                PendingBattleDecision.SkirmishResolution.beginning(0).withAwaitingCloakWithdrawal(awaitingWithdrawal);
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withSkirmishes(TreePVector.singleton(skirmish))
                        .withPending(java.util.Optional.of(pending)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(pending), frame.resolvingSkirmish());
    }

    /**
     * {@code Skirmish.cardsRevealed} ({@code RuleId.BTL_BG_150}, D5): the flag survives
     * serialization set {@code true} — the case that actually matters, since {@code false} is every
     * other {@code Skirmish} round-trip test's default and would pass even if the field were
     * silently dropped.
     */
    @Test
    void skirmishWithCardsRevealedSetRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 0);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(),
                new Skirmish.CardPlacement(java.util.Optional.of(new CardId(301)), java.util.Optional.empty(), false),
                new Skirmish.CardPlacement(java.util.Optional.of(new CardId(302)), java.util.Optional.empty(), false))
                .withCardsRevealed(true);
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withSkirmishes(TreePVector.singleton(skirmish)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertTrue(frame.skirmishes().get(0).cardsRevealed());
    }

    /** {@code Skirmish}'s revealed final values and every kind of reason in {@code BattleFrame.losses} survive serialization. */
    @Test
    void skirmishWithRevealedValuesAndLossesRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_ultralisk"), 0);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        Skirmish skirmish = new Skirmish(attackerUnit, defenderUnit)
                .withCardsRevealed(true)
                .withRevealedValues(
                        org.pcollections.HashTreePMap.<BattleSide, Integer>empty()
                                .plus(BattleSide.ATTACKER, 8).plus(BattleSide.DEFENDER, 5),
                        org.pcollections.HashTreePMap.<BattleSide, Integer>empty()
                                .plus(BattleSide.ATTACKER, 7).plus(BattleSide.DEFENDER, 6),
                        HashTreePSet.singleton(BattleSide.DEFENDER));
        List<UnitLossCause> causes = List.of(
                new UnitLossCause.SkirmishHit(0, attackerUnit, 7, 5, Optional.empty()),
                new UnitLossCause.SkirmishHit(0, attackerUnit, 7, 5, Optional.of(defenderUnit)),
                new UnitLossCause.SplashDamage(attacker, Optional.of(new CardId(3))),
                new UnitLossCause.SplashDamage(attacker, Optional.empty()),
                new UnitLossCause.CardEffect(attacker, Optional.of(new CardId(3)), Optional.empty()),
                new UnitLossCause.CardEffect(attacker, Optional.empty(), Optional.of(attackerUnit)),
                new UnitLossCause.CouldNotLeave(UnitLossCause.Obstacle.AREA_FULL),
                new UnitLossCause.OverUnitLimit(),
                new UnitLossCause.GivenUp(true));
        org.pcollections.PMap<UnitId, UnitLossCause> losses = org.pcollections.HashTreePMap.empty();
        for (int i = 0; i < causes.size(); i++) {
            losses = losses.plus(new UnitId(defender, new UnitDefId("terran_marine"), i), causes.get(i));
        }
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withSkirmishes(TreePVector.singleton(skirmish)).withLosses(losses))
                .build();

        GameState restored = roundTrip(original);

        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(8, frame.skirmishes().get(0).revealedFinalHealth().get(BattleSide.ATTACKER));
        assertEquals(7, frame.skirmishes().get(0).revealedFinalAttack().get(BattleSide.ATTACKER));
        assertEquals(losses, frame.losses());
    }

    /**
     * The standalone consolidation that replaced {@code BattleFrame}'s five dedicated {@code
     * Optional<...>} cursor fields with one {@code Optional<PendingBattleDecision>}: proves every
     * one of {@code PendingBattleDecision.SkirmishResolution}'s coexisting facets round-trips
     * together (they genuinely coexist within one skirmish's own resolution — see the type's own
     * Javadoc), not just one at a time as the tests above each prove in isolation.
     *
     * <p>{@code awaitingRechargeChoice} is the one facet absent here, and deliberately so: it and
     * {@code awaitingAbilityChoice} are the two mutually exclusive single-pause slots, and each
     * {@code with...} setter clears the other, so "every facet at once" cannot include both.
     */
    @Test
    void battleFrameWithASkirmishResolutionHavingEveryFacetPopulatedRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 0);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(),
                new Skirmish.CardPlacement(java.util.Optional.of(new CardId(301)), java.util.Optional.empty(), false),
                new Skirmish.CardPlacement(java.util.Optional.of(new CardId(302)), java.util.Optional.empty(), false));
        PendingBattleDecision.SkirmishResolution pending = PendingBattleDecision.SkirmishResolution.beginning(0)
                .withAwaitingCancelReplacement(HashTreePSet.singleton(BattleSide.DEFENDER))
                .withAwaitingTargetChoice(HashTreePSet.singleton(BattleSide.ATTACKER))
                .withAwaitingCloakWithdrawal(
                        org.pcollections.HashTreePMap.singleton(BattleSide.DEFENDER, defenderUnit),
                        java.util.Optional.of(new PendingBattleDecision.AbilityPause(
                                PendingBattleDecision.AbilityPause.Kind.SCOURGE, BattleSide.ATTACKER, 2)))
                .withAwaitingAbilityChoice(java.util.Optional.of(new PendingBattleDecision.AbilityPause(
                        PendingBattleDecision.AbilityPause.Kind.SPAWN_BROODLING, BattleSide.ATTACKER, 1)));
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.RESOLVE_SKIRMISHES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withSkirmishes(TreePVector.singleton(skirmish))
                        .withPending(java.util.Optional.of(pending)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(pending), frame.resolvingSkirmish());
        assertEquals(HashTreePSet.singleton(BattleSide.DEFENDER),
                frame.resolvingSkirmish().orElseThrow().awaitingCancelReplacement());
        assertEquals(HashTreePSet.singleton(BattleSide.ATTACKER),
                frame.resolvingSkirmish().orElseThrow().awaitingTargetChoice());
        assertEquals(org.pcollections.HashTreePMap.singleton(BattleSide.DEFENDER, defenderUnit),
                frame.resolvingSkirmish().orElseThrow().awaitingCloakWithdrawal());
        assertEquals(
                java.util.Optional.of(new PendingBattleDecision.AbilityPause(
                        PendingBattleDecision.AbilityPause.Kind.SPAWN_BROODLING, BattleSide.ATTACKER, 1)),
                frame.resolvingSkirmish().orElseThrow().awaitingAbilityChoice());
    }

    /**
     * {@code Frame.BattleFrame.pending} (D4, BW9.9): a present {@code
     * PendingBattleDecision.StartOfBattleForcedDestroy} — Step 2's own new pending variant — round-trips.
     */
    @Test
    void battleFrameWithAPendingStartOfBattleForcedDestroyRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        PendingBattleDecision.StartOfBattleForcedDestroy pending =
                new PendingBattleDecision.StartOfBattleForcedDestroy(BattleSide.DEFENDER, java.util.Optional.empty());
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withPending(java.util.Optional.of(pending)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(pending), frame.pendingStartOfBattleForcedDestroy());
    }

    /**
     * {@code HERO-BW-030} (BW10.4, D4): the same pending facet, but with {@code heroSource}
     * present (Zeratul) instead of empty (a Technology card) — the field the tech-only test above
     * predates.
     */
    @Test
    void battleFrameWithAHeroSourcedPendingStartOfBattleForcedDestroyRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        UnitId zeratul = new UnitId(defender, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        LeadershipCardId zeratulCard = new LeadershipCardId(Faction.TASSADAR, Stage.II, 0);
        PendingBattleDecision.StartOfBattleForcedDestroy pending =
                new PendingBattleDecision.StartOfBattleForcedDestroy(BattleSide.DEFENDER, java.util.Optional.of(zeratul));
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .heroUnit(zeratul, new PlanetId("abaddon"), 0, zeratulCard)
                .stack(new Frame.BattleFrame(
                                BattleStep.START_OF_BATTLE_ABILITIES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withPending(java.util.Optional.of(pending)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(pending), frame.pendingStartOfBattleForcedDestroy());
    }

    /**
     * {@code Frame.BattleFrame.pending} (BW9.15, {@code RuleId.INST_BW_050}): a present {@code
     * PendingBattleDecision.InstallationSwapOffer} — Step 9 close-out's own new pending variant —
     * round-trips.
     */
    @Test
    void battleFrameWithAPendingInstallationSwapOfferRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        PendingBattleDecision.InstallationSwapOffer pending =
                new PendingBattleDecision.InstallationSwapOffer(BattleSide.ATTACKER);
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(
                                BattleStep.RESOLVE_RETREATS, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withPending(java.util.Optional.of(pending)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(pending), frame.pendingInstallationSwapOffer());
    }

    /**
     * {@code Frame.BattleFrame.pending} ({@code RuleId.BTL_BG_260}): a present {@code
     * PendingBattleDecision.ExcessUnitLoss} round-trips.
     */
    @Test
    void battleFrameWithAPendingExcessUnitLossRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        PendingBattleDecision.ExcessUnitLoss pending =
                new PendingBattleDecision.ExcessUnitLoss(BattleSide.ATTACKER, 1);
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(
                                BattleStep.RESOLVE_RETREATS, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withPending(java.util.Optional.of(pending)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(pending), frame.pendingExcessUnitLoss());
    }

    /**
     * {@code Skirmish.splashTriggeredBy}/{@code Frame.BattleFrame.triggeredSplash} (M9.7, {@code
     * KEY-BG-140}/{@code KEY-BG-150}/{@code BTL-BG-230}): a skirmish with a nonempty {@code
     * splashTriggeredBy}, plus a battle-level accumulator holding both a {@code CardTriggered} and
     * an {@code ExtraCasualty} entry, round-trip too.
     */
    @Test
    void battleFrameWithTriggeredSplashAndASkirmishSplashTriggeredByRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        UnitId attackerUnit = new UnitId(attacker, new UnitDefId("zerg_zergling"), 0);
        UnitId defenderUnit = new UnitId(defender, new UnitDefId("terran_marine"), 0);
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        Skirmish skirmish = new Skirmish(
                attackerUnit, defenderUnit, HashTreePSet.empty(), Skirmish.CardPlacement.empty(),
                Skirmish.CardPlacement.empty(), HashTreePSet.singleton(BattleSide.ATTACKER));
        PVector<TriggeredSplash> triggeredSplash = TreePVector.<TriggeredSplash>empty()
                .plus(new TriggeredSplash.CardTriggered(BattleSide.ATTACKER, new CardId(401), GameStateFixtures.KERRIGAN, 0))
                .plus(new TriggeredSplash.ExtraCasualty(BattleSide.DEFENDER));
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.RESOLVE_SPLASH_DAMAGE, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withSkirmishes(TreePVector.singleton(skirmish))
                        .withTriggeredSplash(triggeredSplash))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(triggeredSplash, frame.triggeredSplash());
        assertEquals(HashTreePSet.singleton(BattleSide.ATTACKER), frame.skirmishes().get(0).splashTriggeredBy());
    }

    /**
     * {@code Frame.BattleFrame.battleWideBonus}/{@code mustPlayCardsFirstFaceUp} (M11.1, Flawless
     * Defense/Attack Plan / Advanced Reconnaissance): both new fields round-trip too.
     */
    @Test
    void battleFrameWithBattleWideBonusAndMustPlayCardsFirstFaceUpRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.START_OF_BATTLE_ABILITIES, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withBattleWideBonus(HashTreePMap.singleton(
                                BattleSide.ATTACKER, new Ability.GrantsBattleWideBonus(0, 2)))
                        .withMustPlayCardsFirstFaceUp(java.util.Optional.of(BattleSide.DEFENDER)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(
                new Ability.GrantsBattleWideBonus(0, 2), frame.battleWideBonus().get(BattleSide.ATTACKER));
        assertEquals(java.util.Optional.of(BattleSide.DEFENDER), frame.mustPlayCardsFirstFaceUp());
    }

    /** {@code Frame.SetupFrame.pendingBaseDecision} (M6.5): a present {@code Optional} round-trips too. */
    @Test
    void setupFrameWithAPendingBaseDecisionRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, new PlayerId("player2"))
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_PLANETS_ROUND_1,
                        java.util.Optional.of(new Frame.PendingBaseDecision(player1, new PlanetId("abaddon")))))
                .planet(new PlanetId("abaddon"), 2)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.SetupFrame frame = (Frame.SetupFrame) restored.flow().stack().get(0);
        assertEquals(
                java.util.Optional.of(new Frame.PendingBaseDecision(player1, new PlanetId("abaddon"))),
                frame.pendingBaseDecision());
    }

    /**
     * {@code Frame.SetupFrame.pendingInstallationDecision} (The Overmind, Warp Gate, BW4.4): a
     * present {@code Optional} round-trips too, mirroring {@link
     * #setupFrameWithAPendingBaseDecisionRoundTripsThroughSerialization}.
     */
    @Test
    void setupFrameWithAPendingInstallationDecisionRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, new PlayerId("player2"))
                .stack(new Frame.SetupFrame(
                        SetupStep.PLACE_STARTING_FORCES, java.util.Optional.empty(), TreePVector.empty(),
                        java.util.Optional.empty(),
                        java.util.Optional.of(new Frame.PendingInstallationDecision(
                                player1, engine.catalog.CatalogFixtures.OVERMIND_TOKEN))))
                .planet(new PlanetId("abaddon"), 2)
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.SetupFrame frame = (Frame.SetupFrame) restored.flow().stack().get(0);
        assertEquals(
                java.util.Optional.of(new Frame.PendingInstallationDecision(
                        player1, engine.catalog.CatalogFixtures.OVERMIND_TOKEN)),
                frame.pendingInstallationDecision());
    }

    /** {@code Frame.SetupFrame.pendingZAxisRoutePlacement} (M6.6): a populated queue round-trips too. */
    @Test
    void setupFrameWithAPendingZAxisRouteQueueRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        PVector<PlayerId> pending = TreePVector.from(List.of(player2, player1));
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_Z_AXIS_ROUTES, java.util.Optional.empty(), pending))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.SetupFrame frame = (Frame.SetupFrame) restored.flow().stack().get(0);
        assertEquals(pending, frame.pendingZAxisRoutePlacement());
    }

    /**
     * {@code Frame.RegroupingFrame.pendingStrategyChoices} (M11.2, Finding 3): a populated roster
     * round-trips too — every new state shape gets this treatment.
     */
    @Test
    void regroupingFrameWithPendingStrategyChoicesRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(),
                        HashTreePSet.from(List.of(player1, player2))))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restored.flow().stack().get(0);
        assertEquals(HashTreePSet.from(List.of(player1, player2)), frame.pendingStrategyChoices());
    }

    /**
     * {@code Frame.SetupFrame.pendingLeadershipChoice}/{@code Frame.RegroupingFrame
     * .pendingLeadershipChoice} ({@code RuleId.LEAD_BW_020}, BW3, Decision D3): a populated {@code
     * PendingLeadershipChoice} (mid-commit, one player still awaiting) round-trips on both frame
     * shapes that share it.
     */
    @Test
    void setupFrameAndRegroupingFrameWithAPendingLeadershipChoiceRoundTripThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        engine.state.LeadershipCardId card =
                new engine.state.LeadershipCardId(engine.catalog.Faction.KERRIGAN, engine.catalog.Stage.I, 2);
        engine.state.PendingLeadershipChoice choice = new engine.state.PendingLeadershipChoice(
                engine.catalog.Stage.I,
                HashTreePMap.<PlayerId, engine.state.LeadershipCardId>empty().plus(player1, card),
                HashTreePSet.singleton(player2),
                HashTreePSet.empty(),
                HashTreePMap.<PlayerId, engine.state.LeadershipCardResolution>empty());

        GameState originalSetup = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.SetupFrame(
                        SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, java.util.Optional.empty(), TreePVector.empty(),
                        java.util.Optional.of(choice)))
                .build();
        GameState restoredSetup = roundTrip(originalSetup);
        assertNotSame(originalSetup, restoredSetup);
        assertEquals(originalSetup, restoredSetup);
        assertEquals(
                java.util.Optional.of(choice),
                ((Frame.SetupFrame) restoredSetup.flow().stack().get(0)).pendingLeadershipChoice());

        GameState originalRegrouping = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.of(choice)))
                .build();
        GameState restoredRegrouping = roundTrip(originalRegrouping);
        assertNotSame(originalRegrouping, restoredRegrouping);
        assertEquals(originalRegrouping, restoredRegrouping);
        assertEquals(
                java.util.Optional.of(choice),
                ((Frame.RegroupingFrame) restoredRegrouping.flow().stack().get(0)).pendingLeadershipChoice());
    }

    /**
     * {@code Frame.PlanningFrame.pendingPreemptiveActionChoices}/{@code
     * pendingUnexpectedActionChoices} (M11.6, Preemptive/Unexpected Action) and {@code
     * usedDefendOrderThisPhase} ({@code DEF-BW-050}, BW6): every populated roster round-trips too —
     * every new state shape gets this treatment.
     */
    @Test
    void planningFrameWithBothPendingActionRostersRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        GameState original = new GameStateBuilder()
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.PlanningFrame(
                        TreePVector.from(List.of(player1, player2)),
                        HashTreePSet.singleton(player1),
                        HashTreePSet.from(List.of(player1, player2)),
                        HashTreePSet.singleton(player2)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.PlanningFrame frame = (Frame.PlanningFrame) restored.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(player1), frame.pendingPreemptiveActionChoices());
        assertEquals(HashTreePSet.from(List.of(player1, player2)), frame.pendingUnexpectedActionChoices());
    }

    /**
     * {@code Frame.BattleFrame.pendingAdaptiveDraw} (M11.2, Adaptive Strategy): a present {@code
     * AdaptiveStrategyDraw} round-trips too — every new state shape gets this treatment.
     */
    @Test
    void battleFrameWithAPendingAdaptiveDrawRoundTripsThroughSerialization() {
        PlayerId attacker = new PlayerId("attacker");
        PlayerId defender = new PlayerId("defender");
        OrderId order = new OrderId(attacker, OrderType.MOBILIZE, false, 0);
        AdaptiveStrategyDraw pending =
                new AdaptiveStrategyDraw(BattleSide.ATTACKER, 0, new CardId(401), new CardId(402));
        GameState original = new GameStateBuilder()
                .firstPlayer(attacker)
                .turnOrder(attacker, defender)
                .planet(new PlanetId("abaddon"), 2)
                .stack(new Frame.BattleFrame(BattleStep.PLACE_COMBAT_CARDS, order, new PlanetId("abaddon"), 0, attacker, defender)
                        .withPendingAdaptiveDraw(java.util.Optional.of(pending)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        Frame.BattleFrame frame = (Frame.BattleFrame) restored.flow().stack().get(0);
        assertEquals(java.util.Optional.of(pending), frame.pendingAdaptiveDraw());
    }

    /**
     * BW11 Terran Stage III: {@code Frame.RegroupingFrame.pendingFreeUnitPlacement} (Scorched
     * Earth Policy) and both {@code Frame.PendingPsiDisruptor} stages (Psi-Disruptor, {@code
     * RuleId.BTL_BG_300}) round-trip populated.
     */
    @Test
    void regroupingFrameWithTerranStageThreeDecisionsRoundTripsThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        LeadershipCardId scorchedEarth = new LeadershipCardId(Faction.MENGSK, Stage.III, 0);
        LeadershipCardId psiDisruptor = new LeadershipCardId(Faction.RAYNOR, Stage.III, 0);
        Frame.PendingFreeUnitPlacement placement = new Frame.PendingFreeUnitPlacement(player1, scorchedEarth, 2);
        Frame.PendingPsiDisruptor choosing = new Frame.PendingPsiDisruptor.ChoosingPlanet(player1, psiDisruptor);
        Frame.PendingPsiDisruptor retreating = new Frame.PendingPsiDisruptor.Retreating(
                player1, psiDisruptor, new PlanetId("abaddon"), TreePVector.singleton(player2));

        for (Frame.PendingPsiDisruptor psi : List.of(choosing, retreating)) {
            GameState original = new GameStateBuilder()
                    .broodWar(true)
                    .firstPlayer(player1)
                    .turnOrder(player1, player2)
                    .stack(new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS)
                            .withPendingFreeUnitPlacement(java.util.Optional.of(placement))
                            .withPendingPsiDisruptor(java.util.Optional.of(psi)))
                    .build();

            GameState restored = roundTrip(original);

            assertNotSame(original, restored);
            assertEquals(original, restored);
            Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restored.flow().stack().get(0);
            assertEquals(java.util.Optional.of(placement), frame.pendingFreeUnitPlacement());
            assertEquals(java.util.Optional.of(psi), frame.pendingPsiDisruptor());
        }
    }

    /**
     * (BW11, Protoss Stage III) {@code Frame.RegroupingFrame.leadershipCardsRevealedThisPhase}/{@code
     * pendingLeadershipCardResolutions}, {@code Frame.PlanningFrame.doubleOrderPlacers} and {@code
     * GameState.transportImmunity} all round-trip when genuinely non-empty.
     */
    @Test
    void protossStageThreeStateShapesRoundTripThroughSerialization() {
        PlayerId player1 = new PlayerId("player1");
        PlayerId player2 = new PlayerId("player2");
        LeadershipCardId returnToAiur = new LeadershipCardId(engine.catalog.Faction.TASSADAR, engine.catalog.Stage.III, 0);
        GameState regrouping = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .transportImmunity(player1, 2)
                .stack(new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS)
                        .withLeadershipCardsRevealedThisPhase(HashTreePSet.singleton(returnToAiur))
                        .withPendingLeadershipCardResolutions(HashTreePSet.singleton(player1)))
                .build();
        GameState planning = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player1)
                .turnOrder(player1, player2)
                .stack(new Frame.PlanningFrame(org.pcollections.TreePVector.from(java.util.List.of(player1, player1)))
                        .withDoubleOrderPlacers(HashTreePSet.singleton(player1)))
                .build();

        GameState restoredRegrouping = roundTrip(regrouping);
        GameState restoredPlanning = roundTrip(planning);

        assertNotSame(regrouping, restoredRegrouping);
        assertEquals(regrouping, restoredRegrouping);
        assertEquals(2, restoredRegrouping.transportImmunity().get(player1));
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) restoredRegrouping.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(returnToAiur), frame.leadershipCardsRevealedThisPhase());
        assertEquals(HashTreePSet.singleton(player1), frame.pendingLeadershipCardResolutions());
        assertEquals(planning, restoredPlanning);
        assertEquals(HashTreePSet.singleton(player1),
                ((Frame.PlanningFrame) restoredPlanning.flow().stack().get(0)).doubleOrderPlacers());
    }

    @Test
    void restoredStateIsNotAliasedToTheOriginal() {
        // Resource card ownership uses java.util.Optional under a serialization proxy
        // (ResourceCard); planet's inPlayerHand does too (Planet) — verify both survive.
        GameState original = GameStateFixtures.twoPlayerMidGame();

        GameState restored = roundTrip(original);

        assertEquals(original.resourceCards(), restored.resourceCards());
        assertEquals(original.planets(), restored.planets());
    }

    /**
     * {@code Player.armedLeadershipCards} and the two BW11 {@code LeadershipCardResolution}
     * variants (Zerg Stage III, {@code RuleId.LEAD_BW_050}): an armed Subtle Influence carrying its
     * planet, an armed Deathblow carrying none, and a still-open roster holding a Swarm Flies
     * target set and a Teeming Spawn planet all round-trip intact.
     */
    @Test
    void armedLeadershipCardsAndStageThreeResolutionsRoundTripThroughSerialization() {
        PlayerId kerrigan = new PlayerId("kerrigan");
        PlayerId overmind = new PlayerId("overmind");
        PlanetId abaddon = new PlanetId("abaddon");
        LeadershipCardId subtleInfluence = new LeadershipCardId(Faction.KERRIGAN, Stage.III, 0);
        LeadershipCardId deathblow = new LeadershipCardId(Faction.KERRIGAN, Stage.III, 1);
        Player armed = PlaytestFixtures.minimalPlayer(kerrigan, Faction.KERRIGAN).withArmedLeadershipCards(
                HashTreePMap.<LeadershipCardId, ArmedLeadershipEffect>empty()
                        .plus(subtleInfluence, new ArmedLeadershipEffect(
                                ArmedLeadershipEffect.Window.NEXT_PLANNING_PHASE, HashTreePSet.singleton(abaddon)))
                        .plus(deathblow, new ArmedLeadershipEffect(
                                ArmedLeadershipEffect.Window.NEXT_ACTION_PHASE, HashTreePSet.empty())));
        PendingLeadershipChoice choice = new PendingLeadershipChoice(
                Stage.III, HashTreePMap.empty(), HashTreePSet.singleton(overmind), HashTreePSet.empty(),
                HashTreePMap.<PlayerId, LeadershipCardResolution>empty()
                        .plus(kerrigan, new LeadershipCardResolution.ChoosesPlanet(abaddon))
                        .plus(overmind, new LeadershipCardResolution.DestroysTransports(
                                HashTreePSet.singleton(new TransportId(kerrigan, 0)))));
        GameState original = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(kerrigan)
                .turnOrder(kerrigan, overmind)
                .planet(abaddon, 2)
                .player(armed)
                .player(PlaytestFixtures.minimalPlayer(overmind, Faction.OVERMIND))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        java.util.Optional.of(choice)))
                .build();

        GameState restored = roundTrip(original);

        assertNotSame(original, restored);
        assertEquals(original, restored);
        assertEquals(armed.armedLeadershipCards(), restored.players().get(kerrigan).armedLeadershipCards());
    }

    private static GameState roundTrip(GameState state) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(state);
            }
            try (ObjectInputStream in =
                    new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                return (GameState) in.readObject();
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError("GameState failed to round-trip through serialization", e);
        }
    }
}
