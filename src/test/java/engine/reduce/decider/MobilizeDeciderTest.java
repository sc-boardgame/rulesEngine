package engine.reduce.decider;

import static engine.UnitLossFixtures.hit;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CardDef;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Race;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.BattleOutcome;
import engine.state.BattleSide;
import engine.state.BattleStep;
import engine.state.BuildingType;
import engine.state.CardId;
import engine.state.Flow;
import engine.state.EventCardId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.GameStateFixtures;
import engine.state.InstallationId;
import engine.state.ModuleType;
import engine.state.OrderId;
import engine.state.OrderType;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.TransportId;
import engine.state.UnitId;
import engine.state.WorkerPool;
import engine.catalog.Side;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.PMap;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * {@code MOB-BG-010}…{@code 100}, {@code 110}, {@code 120}, {@code CORE-BG-040}/{@code 050}/{@code
 * 070}/{@code 080}, {@code UNIT-BG-010}/{@code 020} (M7.1/M7.2/M7.3, docs/plans/m7-mobilize-plan.md):
 * {@code Command.MoveUnit}/{@code Command.TransportUnit}/{@code Command.PassMobilizeStep}'s
 * legality within the Move Units step — intra-planet (M7.1), cross-planet via transport (M7.2),
 * and enemy-area entry plus the battle-frame stub (M7.3). Fixtures are built directly with
 * {@link GameStateBuilder}, the same "hand-placed geometry" convention {@code
 * StartingForcesDeciderTest} already uses.
 */
class MobilizeDeciderTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();

    private static final PlayerId KERRIGAN = GameStateFixtures.KERRIGAN;
    private static final PlayerId RAYNOR = GameStateFixtures.RAYNOR;
    private static final PlayerId TASSADAR = GameStateFixtures.TASSADAR;

    // Abaddon: areaCount 2, connectorSides {EAST, WEST}, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TARSONIS = GameStateFixtures.TARSONIS;
    // Torus: areaCount 4, unitLimitPerArea [2, 4, 2, 2] — area 0's small printed limit keeps the
    // MOB-BG-090 attacker-limit-exceeded fixture below small (limit + 2 = 4).
    private static final PlanetId TORUS = new PlanetId("torus");
    // Helios: areaCount 4, unitLimitPerArea [4, 2, 3, 2] — area 1's printed limit of 2 keeps the
    // mixed-unit-type MOB-BG-090 fixture below small too (limit + 2 = 4), same shape as Torus but
    // used for a different faction/race pairing so the two attacker-limit tests aren't twins.
    private static final PlanetId HELIOS = new PlanetId(CatalogFixtures.HELIOS.name());

    // Connects ABADDON<->TARSONIS; a z-axis route is used interchangeably to prove MOB-BG-100 parity.
    private static final RouteId ROUTE = new RouteId(0);
    private static final TransportId KERRIGAN_TRANSPORT = new TransportId(KERRIGAN, 0);
    private static final TransportId RAYNOR_TRANSPORT = new TransportId(RAYNOR, 0);

    private static final UnitId ZERGLING_0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
    private static final UnitId ZERGLING_1 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1);
    private static final UnitId ZERGLING_2 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2);
    private static final UnitId ZERGLING_3 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 3);
    private static final UnitId ZERGLING_4 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 4);
    private static final UnitId ZERGLING_5 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 5);
    private static final UnitId MARINE_0 = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 0);
    private static final UnitId MARINE_1 = new UnitId(RAYNOR, CatalogFixtures.TERRAN_MARINE, 1);
    private static final UnitId ZEALOT_0 = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ZEALOT, 0);
    private static final UnitId ZEALOT_1 = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ZEALOT, 1);
    private static final UnitId DRAGOON_0 = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_DRAGOON, 0);
    private static final UnitId DRAGOON_1 = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_DRAGOON, 1);
    private static final UnitId DRAGOON_2 = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_DRAGOON, 2);
    // A printed Assist unit (UnitDef.assist == true) of Kerrigan's own Zerg race — MOD-BW-130's own fixtures.
    private static final UnitId QUEEN_0 = new UnitId(KERRIGAN, CatalogFixtures.ZERG_QUEEN, 0);
    // BW9.14 (Decisions D8/D12): Maelstrom's own printed target unit — the blocking player's Dark Archon.
    private static final UnitId DARK_ARCHON_0 = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_DARK_ARCHON, 0);

    // M9.5 (KEY-BG-130, Recall): a real, already-authored TechnologyOutcome.PermanentPlayAreaEffect
    // card, referenced by its own printed techName — Recall is never placed into a Skirmish.
    // CardPlacement at all (only owned via Player.playAreaTechnologies), so there's no
    // CombatCard/TechnologyCard type mismatch to work around the way M9.3's own fixtures do.
    private static CardId techCardNamed(Faction faction, String techName) {
        for (CardId id : CATALOG.factionCardPool().get(faction)) {
            if (CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                    && tech.techName().equals(techName)) {
                return id;
            }
        }
        throw new IllegalStateException("no such tech card in " + faction + "'s pool: " + techName);
    }

    private static final CardId RECALL_CARD = techCardNamed(Faction.TASSADAR, "Recall");
    private static final CardId PNEUMATIC_CARAPACE_CARD = techCardNamed(Faction.OVERMIND, "Pneumatic Carapace");
    private static final UnitId ARBITER_0 = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ARBITER, 0);

    private static Player player(PlayerId id, Faction faction) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Same shape as {@link #player}, but with a non-empty {@code combatCardDrawPile} — {@code
     * BattleDecider}'s Step 3 draw (M8.2, {@code BTL-BG-040}) needs real cards to draw from;
     * {@link #player}'s own empty pile is fine everywhere else since nothing before M8.2 ever
     * drew from it.
     */
    private static Player playerWithCombatCards(PlayerId id, Faction faction, List<CardId> combatCardDrawPile) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Same shape as {@link #playerWithCombatCards}, but with a non-empty {@code hand} too — M8.4's
     * Step 6 card-placement commands need a real catalog {@code CardDef.CombatCard.Standard} to
     * place from hand, unlike {@link #playerWithCombatCards}'s own draw-pile-only fixtures (whose
     * {@code KERRIGAN_CARD_*}/{@code RAYNOR_CARD_*} ids are never looked up in the catalog, only
     * counted).
     */
    private static Player playerWithCombatCardsAndHand(
            PlayerId id, Faction faction, List<CardId> combatCardDrawPile, CardId handCard) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.from(combatCardDrawPile), HashTreePSet.singleton(handCard), HashTreePSet.empty(),
                HashTreePSet.empty(), HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /** A minimal Execution-Phase state with Kerrigan's {@code order}'s {@code Frame.MobilizeFrame} open on ABADDON. */
    private static GameStateBuilder mobilizeFrameState(OrderId order) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON);
    }

    /**
     * Same shape as {@link #mobilizeFrameState}, but with the open {@code Frame.ExecutionFrame}'s
     * turn belonging to Raynor (Terran) instead of Kerrigan — {@code Command.LiftBase}'s tests need
     * a Terran actor, unlike every other Mobilize command's fixtures above, and a unit that has moved.
     */
    private static GameStateBuilder mobilizeFrameStateForRaynor(OrderId order) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON).withMovedThisOrder(HashTreePSet.singleton(MARINE_0)),
                        new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, ABADDON);
    }

    /**
     * Same shape as {@link #player}, but owning {@code playAreaTechnologies} — the fixture M9.5's
     * {@code Command.UseRecall} tests need.
     */
    private static Player playerWithPlayAreaTech(PlayerId id, Faction faction, PSet<CardId> playAreaTechnologies) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), HashTreePMap.empty(),
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                playAreaTechnologies, false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Same shape as {@link #mobilizeFrameState}, but with Tassadar (Protoss) as the acting player —
     * {@code Command.UseRecall}'s own tests need a Protoss actor to plausibly own Recall.
     * {@code tassadarPlayAreaTechnologies} lets each test seed exactly what Tassadar owns.
     */
    private static GameStateBuilder mobilizeFrameStateForTassadar(OrderId order, PSet<CardId> tassadarPlayAreaTechnologies) {
        return new GameStateBuilder()
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(playerWithPlayAreaTech(TASSADAR, Faction.TASSADAR, tassadarPlayAreaTechnologies))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON),
                        new Frame.ExecutionFrame(TASSADAR, Optional.of(order)))
                .order(order, ABADDON);
    }

    /**
     * Same shape as {@link #player}, but owning {@code moduleCounts} — {@code RuleId.MOD_BG_060}'s
     * Limited Orbital Defense tests need an opponent who has built an Air Support module.
     */
    private static Player playerWithModuleCounts(PlayerId id, Faction faction, PMap<ModuleType, Integer> moduleCounts) {
        return new Player(
                id, faction, 0, new WorkerPool(0, 0, HashTreePMap.empty()),
                HashTreePMap.<BuildingType, Integer>empty().plus(BuildingType.FIRST, 1), moduleCounts,
                TreePVector.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                HashTreePSet.empty(), false, HashTreePMap.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePMap.empty());
    }

    /**
     * Same shape as {@link #mobilizeFrameState}, but Raynor (Terran) owns a base on ABADDON's
     * {@code raynorBaseArea} and has built an Air Support module — {@code RuleId.MOD_BG_060}'s own
     * fixture.
     */
    private static GameStateBuilder mobilizeFrameStateWithRaynorAirSupportBase(OrderId order, int raynorBaseArea) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(playerWithModuleCounts(RAYNOR, Faction.RAYNOR,
                        HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.AIR_SUPPORT, 1)))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .base(new BaseId(RAYNOR, 0), ABADDON, raynorBaseArea)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON);
    }

    /**
     * Same shape as {@link #mobilizeFrameStateWithRaynorAirSupportBase}, but Kerrigan additionally
     * owns an Offensive module ({@code RuleId.MOD_BW_140}), and Raynor's base at {@code
     * raynorBaseArea} only carries an Air Support module when {@code raynorHasAirSupport} — the
     * Offensive module's own fixture, letting each test isolate whether the override actually
     * needed to defeat a real Limited Orbital Defense block or not.
     */
    private static GameStateBuilder mobilizeFrameStateWithRaynorBaseAndKerriganOffensiveModule(
            OrderId order, int raynorBaseArea, boolean raynorHasAirSupport) {
        PMap<ModuleType, Integer> raynorModuleCounts = raynorHasAirSupport
                ? HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.AIR_SUPPORT, 1)
                : HashTreePMap.empty();
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(playerWithModuleCounts(KERRIGAN, Faction.OVERMIND,
                        HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.OFFENSIVE, 1)))
                .player(playerWithModuleCounts(RAYNOR, Faction.RAYNOR, raynorModuleCounts))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .base(new BaseId(RAYNOR, 0), ABADDON, raynorBaseArea)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON);
    }

    /** Same shape as {@link #mobilizeFrameState}, but for an arbitrary {@code planet}/{@code areaCount}. */
    private static GameStateBuilder mobilizeFrameStateOn(PlanetId planet, int areaCount, OrderId order) {
        return new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(planet, areaCount)
                .stack(
                        new Frame.MobilizeFrame(order, planet),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, planet);
    }

    /**
     * Same shape as {@link #mobilizeFrameStateOn}, but Kerrigan owns an Assist module ({@code
     * RuleId.MOD_BW_130}) and {@code assistModuleUsedThisOrder} seeds the open {@code
     * Frame.MobilizeFrame}'s own once-per-order attacking-clause flag.
     */
    private static GameStateBuilder mobilizeFrameStateOnWithKerriganAssistModule(
            PlanetId planet, int areaCount, OrderId order, boolean assistModuleUsedThisOrder) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(playerWithModuleCounts(KERRIGAN, Faction.OVERMIND,
                        HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.ASSIST, 1)))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(planet, areaCount)
                .stack(
                        new Frame.MobilizeFrame(
                                order, planet, false, HashTreePSet.empty(), assistModuleUsedThisOrder, HashTreePSet.empty()),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, planet);
    }

    /**
     * Same shape as {@link #mobilizeFrameStateOn}, but Kerrigan owns BW9.13's Pneumatic Carapace
     * ({@code Ability.IncreasesAttackerUnitLimitBonus}) — {@code
     * ConstructionQuery#attackerUnitLimitBonus}'s own real-card fixture.
     */
    private static GameStateBuilder mobilizeFrameStateOnWithKerriganPneumaticCarapace(
            PlanetId planet, int areaCount, OrderId order) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(playerWithPlayAreaTech(
                        KERRIGAN, Faction.OVERMIND, HashTreePSet.singleton(PNEUMATIC_CARAPACE_CARD)))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(planet, areaCount)
                .stack(
                        new Frame.MobilizeFrame(order, planet),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, planet);
    }

    /**
     * Same shape as {@link #mobilizeFrameStateOn}, but the open {@code Frame.ExecutionFrame} already
     * carries {@code blocker} on its own {@code maelstromBlockers} (Decisions D8/D12, BW9.14) —
     * {@code MobilizeDecider}'s own live per-move check against it. Unlike {@link
     * #mobilizeFrameStateOnWithKerriganPneumaticCarapace}, {@code blocker}'s own {@code
     * Player.playAreaTechnologies} is deliberately left empty: by the time this check runs, the
     * Maelstrom card that granted the block has already returned to its owner's Technology deck
     * ({@code KEY-BG-120}) — the block is read from the frame's own recorded player, not the card.
     */
    private static GameStateBuilder mobilizeFrameStateOnWithMaelstromBlocker(
            PlanetId planet, int areaCount, OrderId order, PlayerId blocker) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, blocker)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(blocker, GameStateFixtures.factionOf(blocker)))
                .planet(planet, areaCount)
                .stack(
                        new Frame.MobilizeFrame(order, planet),
                        new Frame.ExecutionFrame(
                                KERRIGAN, Optional.of(order), HashTreePSet.empty(), false, HashTreePSet.empty(),
                                HashTreePSet.singleton(blocker)))
                .order(order, planet);
    }

    // -- MOB-BG-030/CORE-BG-040/UNIT-BG-010: Command.MoveUnit legality --

    @Test
    void aLegalMoveWithinThePlanetFoldsAUnitMovedEvent() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    /**
     * {@code RuleId.MOB_BW_125}: Moria is a "large" Brood War planet (five areas that don't
     * visually appear adjacent) but carries no special movement rule — a unit may move directly
     * from area 0 all the way to area 3 (the last {@code AreaRestriction.ANY} area; area 4 is
     * {@code FLYING_ONLY}, exercised separately below), exactly as {@code CORE-BG-040} already
     * allows on any other planet — proving the existing Mobilize machinery needed no
     * Brood-War-specific change at all for adjacency.
     */
    @Test
    void moriasFiveAreasNeedNoSpecialMovementRuleEvenAcrossTheWholePlanet() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId zergling = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = mobilizeFrameStateOn(new PlanetId(CatalogFixtures.MORIA.name()), 5, order)
                .unit(zergling, new PlanetId(CatalogFixtures.MORIA.name()), 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.MoveUnit(KERRIGAN, order, zergling, 3));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitMoved(zergling, new PlanetId(CatalogFixtures.MORIA.name()), 3)),
                decided.events());
    }

    /**
     * {@code RuleId.UNIT_BW_015} (BW4.2): a ground unit may not move into Moria's area 4, its one
     * {@code FLYING_ONLY} area — the shared {@code decideDestination} restriction check {@code
     * Command.MoveUnit}/{@code TransportUnit} both go through.
     */
    @Test
    void moveUnitIntoAFlyingOnlyAreaWithAGroundUnitIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        PlanetId moria = new PlanetId(CatalogFixtures.MORIA.name());
        UnitId zergling = new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0);
        GameState state = mobilizeFrameStateOn(moria, 5, order)
                .unit(zergling, moria, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, zergling, 4));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(moria, 4, RuleId.UNIT_BW_015), refused.rejection());
    }

    /** Mirrors {@link #moveUnitIntoAFlyingOnlyAreaWithAGroundUnitIsRefused}, but a flying unit is permitted. */
    @Test
    void moveUnitIntoAFlyingOnlyAreaWithAFlyingUnitSucceeds() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        PlanetId moria = new PlanetId(CatalogFixtures.MORIA.name());
        UnitId mutalisk = new UnitId(KERRIGAN, CatalogFixtures.ZERG_MUTALISK, 0);
        GameState state = mobilizeFrameStateOn(moria, 5, order)
                .unit(mutalisk, moria, 3)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, mutalisk, 4));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(mutalisk, moria, 4)), decided.events());
    }

    @Test
    void moveUnitWithNoMobilizeFrameOpenIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .unit(ZERGLING_0, ABADDON, 0)
                .order(order, ABADDON)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(order, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void moveUnitNamingTheWrongOrderIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId wrong = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 1);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, wrong, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(wrong, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void moveUnitOutOfTurnIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(RAYNOR, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(KERRIGAN, RAYNOR, RuleId.EXEC_BG_010), refused.rejection());
    }

    @Test
    void moveUnitNotControlledByThePlayerIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(MARINE_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, MARINE_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(MARINE_0, RuleId.MOB_BG_030), refused.rejection());
    }

    @Test
    void moveUnitThatDoesNotExistIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(ZERGLING_0, RuleId.MOB_BG_030), refused.rejection());
    }

    @Test
    void moveUnitNotOnTheActivePlanetIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitNotOnActivePlanet(ZERGLING_0, ABADDON, RuleId.CORE_BG_040), refused.rejection());
    }

    @Test
    void moveUnitToAnOutOfRangeAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(ABADDON, 2, RuleId.MOB_BG_030), refused.rejection());
    }

    // -- MOB-BG-060/090 (M7.3): enemy-area entry --

    /**
     * {@code RuleId.MOB_BG_060}/{@code RuleId.MOB_BG_090}: entering the order's first (and only)
     * enemy area is legal, not refused — up to that area's printed limit plus two for the
     * attacker's own units.
     */
    @Test
    void aLegalMoveIntoTheOrdersOneEnemyAreaFoldsAUnitMovedEvent() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .unit(MARINE_0, ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    /**
     * {@code RuleId.MOB_BG_060}: {@code ZERGLING_0} already coexists with Raynor's {@code
     * MARINE_0} in area 1 — this order's one legal enemy area. Trying to also move {@code
     * ZERGLING_1} into a <em>different</em> enemy area (area 0, where {@code MARINE_1} sits) is
     * refused, even though area 0's own limit-plus-two would otherwise allow it.
     */
    @Test
    void moveUnitIntoASecondDifferentEnemyAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 1)
                .unit(ZERGLING_1, ABADDON, 1)
                .unit(MARINE_0, ABADDON, 1)
                .unit(MARINE_1, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SecondEnemyAreaThisOrder(ABADDON, 0, RuleId.MOB_BG_060), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_060}'s cap only refuses a <em>different</em> enemy area this order —
     * moving further into the one already engaged (area 1, alongside {@code ZERGLING_0}) is
     * unrestricted, subject only to {@code MOB-BG-090}'s own limit.
     */
    @Test
    void moveUnitFurtherIntoTheSameEnemyAreaAlreadyEngagedIsLegal() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 1)
                .unit(ZERGLING_1, ABADDON, 0)
                .unit(MARINE_0, ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_1, ABADDON, 1)), decided.events());
    }

    /**
     * {@code RuleId.MOB_BG_010}: an area holding only an enemy base, no enemy unit, starts no battle — the first
     * move into one is checked against the plain {@code RuleId.UNIT_BG_010} limit rather than {@code
     * MOB-BG-090}'s limit-plus-two. It does use up the order's one enemy area ({@code MOB-BG-060}).
     */
    @Test
    void moveUnitIntoAnAreaWithOnlyAnEnemyBaseIsAnOrdinaryMove() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 1)
                .base(new BaseId(RAYNOR, 0), ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 0)), decided.events());
    }

    /**
     * {@code RuleId.UNIT_BG_010}: area 0's printed limit is 3 — three zerglings already sit there
     * alongside Raynor's undefended base; a fourth is refused at the ordinary limit, not {@code
     * MOB-BG-090}'s limit-plus-two, proving a base-only area confers no attacker bonus.
     */
    @Test
    void moveUnitPastTheOrdinaryLimitIntoAnAreaWithOnlyAnEnemyBaseIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .unit(ZERGLING_1, ABADDON, 0)
                .unit(ZERGLING_2, ABADDON, 0)
                .unit(ZERGLING_3, ABADDON, 1)
                .base(new BaseId(RAYNOR, 0), ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_3, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(ABADDON, 0, 3, RuleId.UNIT_BG_010), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_060}/{@code RuleId.CORE_BG_030}: an area holding only an enemy base is an
     * enemy area, so it uses up the order's one enemy area even though it starts no battle.
     */
    @Test
    void afterEnteringABaseOnlyAreaASecondEnemyAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = afterMove(mobilizeFrameStateOn(TORUS, 4, order)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(MARINE_0, TORUS, 3)
                .base(new BaseId(RAYNOR, 0), TORUS, 2)
                .build(), new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 2));

        assertSecondEnemyArea(TORUS, 3, state, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 3));
        assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 2)),
                "more units may follow into the same enemy area");
        assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 1)),
                "an empty area never counts");
    }

    /** {@code RuleId.MOB_BG_060}: the other way round, an attack first and an undefended base second. */
    @Test
    void afterAttackingUnitsABaseOnlyAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = afterMove(mobilizeFrameStateOn(TORUS, 4, order)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(MARINE_0, TORUS, 3)
                .base(new BaseId(RAYNOR, 0), TORUS, 2)
                .build(), new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 3));

        assertSecondEnemyArea(TORUS, 2, state, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 2));
    }

    /**
     * {@code RuleId.MOB_BG_060}/{@code RuleId.INST_BW_030}: the reported game. A base and a Warp Gate,
     * no units in either area, are two enemy areas, whichever comes first.
     */
    @Test
    void anUndefendedBaseAndAnUndefendedWarpGateAreTwoEnemyAreas() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState start = mobilizeFrameStateOn(TORUS, 4, order)
                .broodWar(true)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .base(new BaseId(RAYNOR, 0), TORUS, 2)
                .installation(new InstallationId(RAYNOR, CatalogFixtures.WARP_GATE_TOKEN, 0), TORUS, 3)
                .build();

        assertSecondEnemyArea(TORUS, 3, afterMove(start, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 2)),
                new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 3));
        assertSecondEnemyArea(TORUS, 2, afterMove(start, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 3)),
                new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 2));
    }

    /**
     * {@code RuleId.MOB_BG_060} is per order: a unit an earlier order left beside an enemy base does
     * not use up this order's one enemy area.
     */
    @Test
    void unitsLeftBesideAnEnemyBaseByAnEarlierOrderDoNotCount() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOn(TORUS, 4, order)
                .unit(ZERGLING_0, TORUS, 2)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(MARINE_0, TORUS, 3)
                .base(new BaseId(RAYNOR, 0), TORUS, 2)
                .build();

        assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 3)));
    }

    /** {@code RuleId.MOB_BG_060}: Recall moves a unit as part of the order, so the cap holds for it too. */
    @Test
    void useRecallIntoASecondEnemyAreaIsRefused() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        UnitId zealot1 = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ZEALOT, 1);
        GameState start = mobilizeFrameStateForTassadar(order, HashTreePSet.singleton(RECALL_CARD))
                .unit(ARBITER_0, ABADDON, 1)
                .unit(zealot1, ABADDON, 1)
                .unit(ZEALOT_0, TARSONIS, 0)
                .unit(MARINE_0, ABADDON, 0)
                .base(new BaseId(RAYNOR, 0), ABADDON, 1)
                .build();
        Command recall = new Command.UseRecall(TASSADAR, order, ZEALOT_0, 1);

        assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(start, CATALOG, recall));
        assertSecondEnemyArea(
                ABADDON, 1, afterMove(start, new Command.MoveUnit(TASSADAR, order, zealot1, 0)), recall);
    }

    private static GameState afterMove(GameState state, Command move) {
        DecideOutcome.Decided decided =
                assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, move));
        return Applier.applyAll(state, decided.events());
    }

    private static void assertSecondEnemyArea(PlanetId planet, int areaIndex, GameState state, Command command) {
        DecideOutcome.Refused refused =
                assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG, command));
        assertEquals(new Rejection.SecondEnemyAreaThisOrder(planet, areaIndex, RuleId.MOB_BG_060), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_090}: Torus area 0's printed limit is 2, so the attacker's own bonus
     * limit is 4; four Kerrigan zerglings already sit there alongside Raynor's defending {@code
     * MARINE_0}, so a fifth is refused.
     */
    @Test
    void moveUnitPastTheAttackerUnitLimitIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOn(TORUS, 4, order)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(ZERGLING_2, TORUS, 0)
                .unit(ZERGLING_3, TORUS, 0)
                .unit(MARINE_0, TORUS, 0)
                .unit(ZERGLING_4, TORUS, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_4, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(TORUS, 0, 4, RuleId.MOB_BG_090), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_090} + BW9.13 Pneumatic Carapace: same fixture as {@link
     * #moveUnitPastTheAttackerUnitLimitIsRefused}, but Kerrigan owns Pneumatic Carapace, so the
     * attacker's own bonus limit is 5 instead of 4 — the fifth zergling that fixture refused is
     * legal here.
     */
    @Test
    void pneumaticCarapaceRaisesTheAttackerUnitLimitFromFourToFive() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithKerriganPneumaticCarapace(TORUS, 4, order)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(ZERGLING_2, TORUS, 0)
                .unit(ZERGLING_3, TORUS, 0)
                .unit(MARINE_0, TORUS, 0)
                .unit(ZERGLING_4, TORUS, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_4, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_4, TORUS, 0)), decided.events());
    }

    /**
     * Same fixture as {@link #pneumaticCarapaceRaisesTheAttackerUnitLimitFromFourToFive}, one more
     * zergling: even Pneumatic Carapace's own raised limit of 5 is not unlimited.
     */
    @Test
    void pneumaticCarapaceStillRefusesPastItsOwnRaisedLimit() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithKerriganPneumaticCarapace(TORUS, 4, order)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(ZERGLING_2, TORUS, 0)
                .unit(ZERGLING_3, TORUS, 0)
                .unit(ZERGLING_4, TORUS, 0)
                .unit(MARINE_0, TORUS, 0)
                .unit(ZERGLING_5, TORUS, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_5, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(TORUS, 0, 5, RuleId.MOB_BG_090), refused.rejection());
    }

    // -- KEY-BG-120 (Decisions D8/D12, BW9.14 Maelstrom): the live per-move Dark Archon block --

    /**
     * {@code RuleId.MOB_BG_030}: Tassadar played Maelstrom against Kerrigan's own Mobilize reveal
     * and is recorded on the open {@code Frame.ExecutionFrame.maelstromBlockers} — a move into the
     * area holding his own Dark Archon is refused, even though he owns no Maelstrom card in play
     * area anymore (D8's own "recorded player, not the card" shape).
     */
    @Test
    void maelstromBlocksAMoveIntoAnAreaHoldingTheBlockersDarkArchon() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithMaelstromBlocker(TORUS, 4, order, TASSADAR)
                .unit(ZERGLING_0, TORUS, 1)
                .unit(DARK_ARCHON_0, TORUS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BlockedByMaelstrom(TORUS, 0, RuleId.MOB_BG_030), refused.rejection());
    }

    /**
     * Same fixture as {@link #maelstromBlocksAMoveIntoAnAreaHoldingTheBlockersDarkArchon}, but the
     * destination area holds no Dark Archon at all — Maelstrom blocks only the specific area(s) its
     * owner's Dark Archon actually occupies, not the whole planet.
     */
    @Test
    void maelstromDoesNotBlockAMoveIntoAnAreaWithoutTheBlockersDarkArchon() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithMaelstromBlocker(TORUS, 4, order, TASSADAR)
                .unit(ZERGLING_0, TORUS, 1)
                .unit(DARK_ARCHON_0, TORUS, 2)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, TORUS, 0)), decided.events());
    }

    /**
     * {@code RuleId.MOB_BG_040}: the same live block applies to {@code Command.TransportUnit}'s own
     * destination — both commands share {@code MobilizeDecider#decideDestination} verbatim.
     */
    @Test
    void maelstromBlocksATransportIntoAnAreaHoldingTheBlockersDarkArchon() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithMaelstromBlocker(ABADDON, 2, order, TASSADAR)
                .planet(TARSONIS, 3)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .unit(ZERGLING_0, TARSONIS, 0)
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(DARK_ARCHON_0, ABADDON, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 0, false));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BlockedByMaelstrom(ABADDON, 0, RuleId.MOB_BG_040), refused.rejection());
    }

    /** {@code RuleId.UNIT_BG_010}: area 0's printed limit is 3; three other zerglings already sit there. */
    @Test
    void moveUnitPastTheAreaUnitLimitIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 1)
                .unit(ZERGLING_1, ABADDON, 0)
                .unit(ZERGLING_2, ABADDON, 0)
                .unit(ZERGLING_3, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(ABADDON, 0, 3, RuleId.UNIT_BG_010), refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s static clause: the exact fixture above, but with Kerrigan owning
     * an Assist module and one of the three residents ({@code QUEEN_0}) an Assist unit — {@code
     * ConstructionQuery.effectiveOwnUnitCountInAreaExcluding} discounts it, so the fourth unit fits
     * within the printed limit of 3 after all.
     */
    @Test
    void moveUnitOrdinaryLimitDiscountsAResidentAssistUnitWhenTheModuleIsOwned() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithKerriganAssistModule(ABADDON, 2, order, false)
                .unit(ZERGLING_1, ABADDON, 0)
                .unit(ZERGLING_2, ABADDON, 0)
                .unit(QUEEN_0, ABADDON, 0)
                .unit(ZERGLING_0, ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 0)), decided.events());
    }

    /**
     * {@code RuleId.MOD_BW_130}'s attacking clause: the exact fixture from {@link
     * #moveUnitPastTheAttackerUnitLimitIsRefused} (Torus area 0, printed limit 2, attacker
     * allowance 4, already at the cap with four zerglings plus Raynor's defending {@code
     * MARINE_0}) — but the fifth arriving unit is itself an Assist unit ({@code QUEEN_0}) and
     * Kerrigan owns an Assist module, so it doesn't count toward the limit at all. {@code
     * Event.UnitMoved.usedAssistModuleForAttack} records the spend.
     */
    @Test
    void moveUnitIntoEnemyAreaWithAssistModuleExemptsTheArrivingAssistUnit() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithKerriganAssistModule(TORUS, 4, order, false)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(ZERGLING_2, TORUS, 0)
                .unit(ZERGLING_3, TORUS, 0)
                .unit(MARINE_0, TORUS, 0)
                .unit(QUEEN_0, TORUS, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, QUEEN_0, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(QUEEN_0, TORUS, 0, true)), decided.events());
    }

    /**
     * Mirrors {@link #moveUnitIntoEnemyAreaWithAssistModuleExemptsTheArrivingAssistUnit}, but the
     * arriving unit is an ordinary Zergling, not an Assist unit — {@code MOD-BW-130}'s attacking
     * clause never discounts a non-Assist arrival even with the module owned, so this is refused
     * exactly like the base-game fixture it mirrors.
     */
    @Test
    void moveUnitIntoEnemyAreaWithAssistModuleDoesNotExemptANonAssistArrival() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithKerriganAssistModule(TORUS, 4, order, false)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(ZERGLING_2, TORUS, 0)
                .unit(ZERGLING_3, TORUS, 0)
                .unit(MARINE_0, TORUS, 0)
                .unit(ZERGLING_4, TORUS, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_4, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(TORUS, 0, 4, RuleId.MOB_BG_090), refused.rejection());
    }

    /**
     * Mirrors {@link #moveUnitIntoEnemyAreaWithAssistModuleExemptsTheArrivingAssistUnit}, but
     * {@code assistModuleUsedThisOrder} is already {@code true} — the exemption is spent once per
     * order, so the same arriving Assist unit no longer fits.
     */
    @Test
    void moveUnitIntoEnemyAreaWithAssistModuleAlreadyUsedThisOrderIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateOnWithKerriganAssistModule(TORUS, 4, order, true)
                .unit(ZERGLING_0, TORUS, 0)
                .unit(ZERGLING_1, TORUS, 0)
                .unit(ZERGLING_2, TORUS, 0)
                .unit(ZERGLING_3, TORUS, 0)
                .unit(MARINE_0, TORUS, 0)
                .unit(QUEEN_0, TORUS, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, QUEEN_0, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(TORUS, 0, 4, RuleId.MOB_BG_090), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_060}: a three-faction, three-race extension
     * of {@link #moveUnitIntoASecondDifferentEnemyAreaIsRefused} — the order's one legal enemy
     * area is already engaged with Raynor (Terran) in area 1; a second, {@code
     * ConstructionQuery.enemyEngagementArea}-distinct area occupied by Tassadar (Protoss) instead
     * is refused exactly the same way, proving the cap counts "a second enemy area this order" and
     * not "a second area occupied by the same enemy already engaged."
     */
    @Test
    void moveUnitIntoASecondEnemyAreaBelongingToADifferentPlayerIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, TASSADAR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .player(player(TASSADAR, Faction.TASSADAR))
                .planet(ABADDON, 2)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON)
                .unit(ZERGLING_0, ABADDON, 1)
                .unit(ZERGLING_1, ABADDON, 1)
                .unit(MARINE_0, ABADDON, 1)
                .unit(ZEALOT_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SecondEnemyAreaThisOrder(ABADDON, 0, RuleId.MOB_BG_060), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_060} ({@code CORE-BG-020}'s "no alliance between the two factions
     * of the same race"): Kerrigan (Zerg) already coexists with a fellow Zerg opponent, the
     * Overmind, in area 1 — this still counts as an enemy engagement for {@code MOB-BG-060}
     * purposes, so trying to also enter Raynor's separate area 0 is refused exactly like the
     * cross-race case above, proving shared race is never mistaken for alliance.
     */
    @Test
    void moveUnitIntoASecondEnemyAreaIsRefusedEvenWhenTheFirstEnemyIsTheSameRace() {
        PlayerId overmind = new PlayerId("overmind");
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        UnitId overmindZergling = new UnitId(overmind, CatalogFixtures.ZERG_ZERGLING, 5);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR, overmind)
                .player(player(KERRIGAN, Faction.KERRIGAN))
                .player(player(RAYNOR, Faction.RAYNOR))
                .player(player(overmind, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON),
                        new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .order(order, ABADDON)
                .unit(ZERGLING_0, ABADDON, 1)
                .unit(ZERGLING_1, ABADDON, 1)
                .unit(overmindZergling, ABADDON, 1)
                .unit(MARINE_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_1, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.SecondEnemyAreaThisOrder(ABADDON, 0, RuleId.MOB_BG_060), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_090}: the attacker's own bonus limit counts every one of his units in
     * the area regardless of unit type — Tassadar's two Zealots and two Dragoons already there
     * (four own units, real Helios area 1 printed limit 2, attacker limit 4) leave no room for a
     * fifth own unit (a third Dragoon), even though no single {@code UnitDefId} repeats more than
     * twice.
     */
    @Test
    void moveUnitPastTheAttackerUnitLimitWithMixedUnitTypesIsRefused() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(player(TASSADAR, Faction.TASSADAR))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(HELIOS, 4)
                .stack(
                        new Frame.MobilizeFrame(order, HELIOS),
                        new Frame.ExecutionFrame(TASSADAR, Optional.of(order)))
                .order(order, HELIOS)
                .unit(ZEALOT_0, HELIOS, 1)
                .unit(ZEALOT_1, HELIOS, 1)
                .unit(DRAGOON_0, HELIOS, 1)
                .unit(DRAGOON_1, HELIOS, 1)
                .unit(MARINE_0, HELIOS, 1)
                .unit(DRAGOON_2, HELIOS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(TASSADAR, order, DRAGOON_2, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(HELIOS, 1, 4, RuleId.MOB_BG_090), refused.rejection());
    }

    /**
     * The legal boundary counterpart of the fixture above: with only three of Tassadar's own units
     * (one fewer) already in Helios area 1, the same mixed-type Dragoon arrives exactly at the
     * attacker limit of 4 rather than past it.
     */
    @Test
    void moveUnitToExactlyTheAttackerUnitLimitWithMixedUnitTypesIsLegal() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(player(TASSADAR, Faction.TASSADAR))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(HELIOS, 4)
                .stack(
                        new Frame.MobilizeFrame(order, HELIOS),
                        new Frame.ExecutionFrame(TASSADAR, Optional.of(order)))
                .order(order, HELIOS)
                .unit(ZEALOT_0, HELIOS, 1)
                .unit(ZEALOT_1, HELIOS, 1)
                .unit(DRAGOON_0, HELIOS, 1)
                .unit(MARINE_0, HELIOS, 1)
                .unit(DRAGOON_2, HELIOS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(TASSADAR, order, DRAGOON_2, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(DRAGOON_2, HELIOS, 1)), decided.events());
    }

    // -- MOB-BG-040/070/080, CORE-BG-050/070/080: Command.TransportUnit legality --

    /**
     * {@code RuleId.MOB_BG_080}: the unit moves directly from its area on TARSONIS onto an area of
     * ABADDON — the active planet — in one step, with no intermediate area ever named. {@code
     * RuleId.CORE_BG_070}/{@code RuleId.CORE_BG_080}: {@code KERRIGAN_TRANSPORT} is what makes the
     * route usable as a bridge, but is itself never a mover — {@code Transport} has no
     * counterpart in {@code Command.TransportUnit}'s own {@code unit} field, so it could never be
     * named as the thing being relocated.
     */
    @Test
    void aLegalTransportAcrossANormalRouteFoldsAUnitMovedEvent() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    /**
     * {@code RuleId.MOB_BG_100}/{@code RuleId.MOB_BG_110}/{@code RuleId.MOB_BG_120}: a z-axis
     * route connecting the same two planets is accepted identically to a normal one — {@code
     * engine.query.ConstructionQuery.routeConnectsToPlanet}/{@code hasOwnTransportOnRoute} already
     * treat both route kinds the same way, so no major/minor-end or arrow-color distinction is
     * ever checked here.
     */
    @Test
    void aLegalTransportAcrossAZAxisRouteWorksIdenticallyToANormalRoute() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .zAxisRoute(ROUTE, new RouteEndpoint(TARSONIS, Side.NORTH), new RouteEndpoint(ABADDON, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    @Test
    void transportUnitWithNoMobilizeFrameOpenIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .stack(new Frame.ExecutionFrame(KERRIGAN, Optional.of(order)))
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .order(order, ABADDON)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(order, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void transportUnitOutOfTurnIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(RAYNOR, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(KERRIGAN, RAYNOR, RuleId.EXEC_BG_010), refused.rejection());
    }

    @Test
    void transportUnitNotControlledByThePlayerIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(MARINE_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, MARINE_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitNotOwnedByPlayer(MARINE_0, RuleId.MOB_BG_040), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_040}/{@code RuleId.MOB_BG_050}: a unit already on the active planet has
     * no route to "transport" across — proving {@code MOB-BG-050} ("units may never leave the
     * active planet") holds by construction: {@code Command.TransportUnit} has no field naming a
     * destination other than the active planet, so the only way this command could ever apply to
     * a unit already there is refused outright, before any route is even consulted.
     */
    @Test
    void transportUnitAlreadyOnTheActivePlanetIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.UnitAlreadyOnActivePlanet(ZERGLING_0, ABADDON, RuleId.MOB_BG_040), refused.rejection());
    }

    @Test
    void transportUnitOnARouteThatDoesNotConnectTheTwoPlanetsIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build(); // no route named ROUTE exists at all

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RouteNotConnected(ROUTE, RuleId.MOB_BG_040), refused.rejection());
    }

    @Test
    void transportUnitWithNoFriendlyTransportOnTheRouteIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(RAYNOR_TRANSPORT, ROUTE) // an enemy transport does not help Kerrigan
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyTransportOnRoute(ROUTE, RuleId.MOB_BG_070), refused.rejection());
    }

    @Test
    void transportUnitToAnOutOfRangeAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(ABADDON, 2, RuleId.MOB_BG_040), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_060}/{@code RuleId.MOB_BG_090} (M7.3): transporting into the order's one
     * enemy area is legal too, exactly like {@code Command.MoveUnit}'s own — {@code
     * decideDestination} is shared verbatim between the two commands.
     */
    @Test
    void aLegalTransportIntoTheOrdersOneEnemyAreaFoldsAUnitMovedEvent() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .unit(MARINE_0, ABADDON, 1)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    /** {@code RuleId.UNIT_BG_010}: area 0's printed limit is 3; three zerglings already sit there. */
    @Test
    void transportUnitPastTheAreaUnitLimitIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .unit(ZERGLING_1, ABADDON, 0)
                .unit(ZERGLING_2, ABADDON, 0)
                .unit(ZERGLING_3, ABADDON, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaUnitLimitExceeded(ABADDON, 0, 3, RuleId.UNIT_BG_010), refused.rejection());
    }

    // -- MOD-BG-060/070 (Air Support — Limited Orbital Defense): Command.TransportUnit's own predicate --

    /**
     * {@code RuleId.MOD_BG_060}: Raynor owns a base on ABADDON area 1 and has built an Air Support
     * module — Kerrigan may not transport a unit across the connecting route directly into that
     * area.
     */
    @Test
    void transportUnitBlockedByLimitedOrbitalDefenseIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorAirSupportBase(order, 1)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BlockedByLimitedOrbitalDefense(ABADDON, 1, RuleId.MOD_BG_060), refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BG_070}'s first carve-out: Raynor's Air-Support-defended base sits in area
     * 1, but transporting into area 0 — a different area of the same planet — is unaffected.
     */
    @Test
    void transportUnitIntoADifferentAreaOfTheSamePlanetIsNotBlocked() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorAirSupportBase(order, 1)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 0)), decided.events());
    }

    /**
     * {@code RuleId.MOD_BG_070}'s second carve-out: a unit already on ABADDON moving into Raynor's
     * Air-Support-defended area via the ordinary same-planet {@code Command.MoveUnit} is unaffected
     * — the predicate is consulted only from {@code Command.TransportUnit}'s own cross-planet path.
     */
    @Test
    void moveUnitIntoTheAirSupportDefendedAreaIsNotBlocked() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorAirSupportBase(order, 1)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    /**
     * Gap-fix: {@code RuleId.MOD_BG_060}'s Limited Orbital Defense can no longer be bypassed by
     * transporting into a different, undefended area of the planet and then walking the same unit
     * into the protected base area within the same order — the second command is refused outright
     * ({@code Rejection.UnitAlreadyMovedThisOrder}) since {@code ZERGLING_0} already relocated once
     * this order via the first {@code Command.TransportUnit}, regardless of destination.
     */
    @Test
    void transportUnitThenMoveUnitIntoAirSupportDefendedAreaIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorAirSupportBase(order, 1)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome.Decided transportDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 0)));
        GameState afterTransport = Applier.applyAll(state, transportDecided.events());

        DecideOutcome outcome =
                Decider.decide(afterTransport, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyMovedThisOrder(ZERGLING_0, RuleId.MOB_BG_030), refused.rejection());
    }

    /**
     * Gap-fix: the once-per-unit-per-order restriction applies generally, not just to the Air
     * Support scenario above — a unit that has already moved once this order (via {@code
     * Command.MoveUnit}) cannot move again, even into an area with no Air Support implications at
     * all. Unlike {@link #moveUnitIntoABaseOnlyAreaThenIntoARealEnemyAreaIsLegalForBoth}, which
     * moves two <em>different</em> units and remains legal.
     */
    @Test
    void moveUnitTwiceForTheSameUnitIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome.Decided firstDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 1)));
        GameState afterFirst = Applier.applyAll(state, firstDecided.events());

        DecideOutcome outcome =
                Decider.decide(afterFirst, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyMovedThisOrder(ZERGLING_0, RuleId.MOB_BG_030), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_030}: Move Units relocates a unit to an <em>other</em> area of the
     * active planet, so naming the area {@code ZERGLING_0} already stands in is refused ({@code
     * Rejection.UnitAlreadyInArea}) instead of emitting a no-op move that spends the unit's one
     * relocation this order (ui-browser#99).
     */
    @Test
    void moveUnitIntoTheAreaTheUnitIsAlreadyInIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.MoveUnit(KERRIGAN, order, ZERGLING_0, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyInArea(ZERGLING_0, ABADDON, 0, RuleId.MOB_BG_030), refused.rejection());
    }

    // -- MOD-BW-140/MOB-BW-135 (BW7.3, Offensive module): Command.TransportUnit's own override --

    /**
     * {@code RuleId.MOD_BW_140}: {@code useOffensiveModule} is refused outright when Kerrigan
     * doesn't own an Offensive module at all — checked regardless of whether the destination even
     * contains an enemy base.
     */
    @Test
    void transportUnitUsingOffensiveModuleWithoutOwningItIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorAirSupportBase(order, 1)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1, true));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.ModuleNotOwned(ModuleType.OFFENSIVE, RuleId.MOD_BW_140), refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BW_140}: owning the module alone changes nothing without the flag —
     * {@code useOffensiveModule} defaults {@code false}, so this is refused exactly like {@link
     * #transportUnitBlockedByLimitedOrbitalDefenseIsRefused}.
     */
    @Test
    void transportUnitWithOffensiveModuleOwnedButFlagNotSetIsStillBlocked() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorBaseAndKerriganOffensiveModule(order, 1, true)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BlockedByLimitedOrbitalDefense(ABADDON, 1, RuleId.MOD_BG_060), refused.rejection());
    }

    /**
     * {@code RuleId.MOD_BW_140}/{@code RuleId.MOB_BW_135}: Raynor's base at area 1 has a real Air Support
     * module, so this move would otherwise be blocked — the Offensive module overrides it, and
     * {@link Event.UnitMoved#offensiveModuleTransportUsed} names {@code KERRIGAN_TRANSPORT} as the
     * transport now mandated for destruction.
     */
    @Test
    void transportUnitUsingOffensiveModuleOverridesLimitedOrbitalDefense() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorBaseAndKerriganOffensiveModule(order, 1, true)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1, true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1, false, Optional.of(KERRIGAN_TRANSPORT))),
                decided.events());
    }

    /**
     * {@code RuleId.MOD_BW_140}'s own "no case to adjudicate" reading: the override — and its
     * mandatory transport destruction — applies whenever the destination contains an enemy base,
     * even when that base never actually had Air Support built (nothing was blocking this move in
     * the first place).
     */
    @Test
    void transportUnitUsingOffensiveModuleIntoEnemyBaseAreaWithoutAirSupportStillDestroysTransport() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorBaseAndKerriganOffensiveModule(order, 1, false)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1, true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1, false, Optional.of(KERRIGAN_TRANSPORT))),
                decided.events());
    }

    /**
     * {@code RuleId.MOD_BW_140}: a destination with no enemy base at all leaves the flag inert —
     * nothing there could have blocked the move, so no transport is named for destruction.
     */
    @Test
    void transportUnitUsingOffensiveModuleWithNoEnemyBaseAtDestinationIsInert() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .player(playerWithModuleCounts(KERRIGAN, Faction.OVERMIND,
                        HashTreePMap.<ModuleType, Integer>empty().plus(ModuleType.OFFENSIVE, 1)))
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1, true));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.UnitMoved(ZERGLING_0, ABADDON, 1)), decided.events());
    }

    /**
     * End-to-end: after the Offensive module override names {@code KERRIGAN_TRANSPORT}, closing
     * out Move Units via {@code Command.PassMobilizeStep} destroys it before returning the order —
     * the area holds no enemy unit (only Raynor's base), so no battle starts either.
     */
    @Test
    void passMobilizeStepDestroysTheTransportUsedByTheOffensiveModule() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorBaseAndKerriganOffensiveModule(order, 1, true)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .order(raynorOrder, TARSONIS)
                .build();

        DecideOutcome.Decided transportDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1, true)));
        GameState afterTransport = Applier.applyAll(state, transportDecided.events());
        Frame.MobilizeFrame frameAfterTransport = (Frame.MobilizeFrame) afterTransport.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(KERRIGAN_TRANSPORT), frameAfterTransport.offensiveModuleTransportsUsedThisOrder());

        DecideOutcome.Decided passDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterTransport, CATALOG, new Command.PassMobilizeStep(KERRIGAN, order)));
        assertEquals(
                List.of(
                        new Event.TransportDestroyed(KERRIGAN, KERRIGAN_TRANSPORT),
                        new Event.OrderReturned(order, ABADDON),
                        new Event.ExecutionTurnAdvanced(RAYNOR)),
                passDecided.events());
    }

    /**
     * Reusing the same fungible transport twice in one order — two different units, same route —
     * destroys it only once: {@code Frame.MobilizeFrame.offensiveModuleTransportsUsedThisOrder} is
     * a set, not a count.
     */
    @Test
    void offensiveModuleUsedTwiceInOneOrderDestroysTheSameTransportOnlyOnce() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateWithRaynorBaseAndKerriganOffensiveModule(order, 1, true)
                .route(ROUTE, new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TARSONIS, Side.WEST))
                .transport(KERRIGAN_TRANSPORT, ROUTE)
                .unit(ZERGLING_0, TARSONIS, 0)
                .unit(ZERGLING_1, TARSONIS, 0)
                .order(raynorOrder, TARSONIS)
                .build();

        DecideOutcome.Decided firstDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_0, ROUTE, 1, true)));
        GameState afterFirst = Applier.applyAll(state, firstDecided.events());

        DecideOutcome.Decided secondDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterFirst, CATALOG, new Command.TransportUnit(KERRIGAN, order, ZERGLING_1, ROUTE, 1, true)));
        GameState afterSecond = Applier.applyAll(afterFirst, secondDecided.events());
        Frame.MobilizeFrame frameAfterSecond = (Frame.MobilizeFrame) afterSecond.flow().stack().get(0);
        assertEquals(HashTreePSet.singleton(KERRIGAN_TRANSPORT), frameAfterSecond.offensiveModuleTransportsUsedThisOrder());

        DecideOutcome.Decided passDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterSecond, CATALOG, new Command.PassMobilizeStep(KERRIGAN, order)));
        assertEquals(
                List.of(
                        new Event.TransportDestroyed(KERRIGAN, KERRIGAN_TRANSPORT),
                        new Event.OrderReturned(order, ABADDON),
                        new Event.ExecutionTurnAdvanced(RAYNOR)),
                passDecided.events());
    }

    // -- MOB-BG-130 (Terran Liftoff): Command.LiftBase legality --

    /**
     * {@code RuleId.MOB_BG_130}: Raynor (Terran) has a base on ABADDON area 0 and a unit in area
     * 1 — a genuinely friendly destination, so the base may lift off there.
     */
    @Test
    void aLegalLiftIntoAFriendlyAreaFoldsABaseMovedEvent() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = mobilizeFrameStateForRaynor(order)
                .base(raynorBase, ABADDON, 0)
                .unit(MARINE_0, ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BaseMoved(raynorBase, ABADDON, 1)), decided.events());
    }

    /**
     * {@code RuleId.UNIT_BW_017} (BW4.2): a base may never be lifted into a flying unit-limit area
     * — Avernus Station area 1 is the fixture's own {@code FLYING_ONLY} area.
     */
    @Test
    void liftBaseIntoAFlyingOnlyAreaIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, KERRIGAN)
                .player(player(RAYNOR, Faction.RAYNOR))
                .player(player(KERRIGAN, Faction.OVERMIND))
                .planet(avernus, 3)
                .base(raynorBase, avernus, 0)
                .stack(
                        new Frame.MobilizeFrame(order, avernus).withMovedThisOrder(HashTreePSet.singleton(MARINE_0)),
                        new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, avernus)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsBaseOrInstallation(avernus, 1, RuleId.UNIT_BW_017), refused.rejection());
    }

    @Test
    void liftBaseWithNoMobilizeFrameOpenIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN, RAYNOR)
                .player(player(KERRIGAN, Faction.OVERMIND))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .stack(new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .base(raynorBase, ABADDON, 0)
                .unit(MARINE_0, ABADDON, 1)
                .order(order, ABADDON)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(order, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void liftBaseOutOfTurnIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        GameState state = mobilizeFrameState(order)
                .base(kerriganBase, ABADDON, 0)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, kerriganBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NotYourTurn(KERRIGAN, RAYNOR, RuleId.EXEC_BG_010), refused.rejection());
    }

    /** {@code RuleId.MOB_BG_130}: Liftoff is a Terran-only racial ability — Kerrigan is Zerg. */
    @Test
    void liftBaseByANonTerranFactionIsRefused() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        GameState state = mobilizeFrameState(order)
                .base(kerriganBase, ABADDON, 0)
                .unit(ZERGLING_0, ABADDON, 1)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.LiftBase(KERRIGAN, order, kerriganBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RaceLacksAbility(Race.ZERG, RuleId.MOB_BG_130), refused.rejection());
    }

    @Test
    void liftBaseNotOwnedByThePlayerIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        GameState state = mobilizeFrameStateForRaynor(order)
                .base(kerriganBase, ABADDON, 0)
                .unit(MARINE_0, ABADDON, 1)
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, kerriganBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BaseNotOwnedByPlayer(kerriganBase, RuleId.MOB_BG_130), refused.rejection());
    }

    @Test
    void liftBaseThatDoesNotExistIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = mobilizeFrameStateForRaynor(order).build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BaseNotOwnedByPlayer(raynorBase, RuleId.MOB_BG_130), refused.rejection());
    }

    @Test
    void liftBaseNotOnTheActivePlanetIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = mobilizeFrameStateForRaynor(order)
                .base(raynorBase, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.BaseNotOnActivePlanet(raynorBase, ABADDON, RuleId.MOB_BG_130), refused.rejection());
    }

    @Test
    void liftBaseToAnOutOfRangeAreaIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = mobilizeFrameStateForRaynor(order)
                .base(raynorBase, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 2));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaIndexOutOfRange(ABADDON, 2, RuleId.MOB_BG_130), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_130}/{@code CORE_BG_030}: area 1 is empty — Liftoff requires a
     * genuinely friendly destination, unlike {@code Command.MoveUnit}'s friendly-or-empty one.
     */
    @Test
    void liftBaseToAnEmptyAreaIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = mobilizeFrameStateForRaynor(order)
                .base(raynorBase, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaNotFriendly(ABADDON, 1, RuleId.MOB_BG_130), refused.rejection());
    }

    /** {@code RuleId.MOB_BG_130}/{@code CORE_BG_030}: area 1 holds Kerrigan's enemy zergling. */
    @Test
    void liftBaseToAnEnemyAreaIsRefused() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = mobilizeFrameStateForRaynor(order)
                .base(raynorBase, ABADDON, 0)
                .unit(ZERGLING_0, ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaNotFriendly(ABADDON, 1, RuleId.MOB_BG_130), refused.rejection());
    }

    /**
     * {@code RuleId.MOB_BG_130}/{@code CORE_BG_030}: the base's own current area counts as
     * friendly by its own presence alone, even with no unit accompanying it — a no-op lift is
     * legal, mirroring {@code Command.MoveUnit}'s own same-area no-op precedent.
     */
    @Test
    void liftBaseToTheSameAreaItAlreadyOccupiesIsLegal() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        GameState state = mobilizeFrameStateForRaynor(order)
                .base(raynorBase, ABADDON, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.LiftBase(RAYNOR, order, raynorBase, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(List.of(new Event.BaseMoved(raynorBase, ABADDON, 0)), decided.events());
    }

    // -- MOB-BG-020: Command.PassMobilizeStep --

    /** {@code RuleId.EXEC_BG_055}: no unit moved, so Kerrigan draws an Event card. */
    @Test
    void passMobilizeStepWithNoUnitsMovedDrawsAnEventCard() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PassMobilizeStep(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.EventCardDrawn(GameStateFixtures.KERRIGAN, new EventCardId(0)),
                        new Event.OrderReturned(id, GameStateFixtures.PRIDEWATER),
                        new Event.ExecutionTurnAdvanced(GameStateFixtures.RAYNOR)),
                decided.events());
    }

    @Test
    void passMobilizeStepWithNoMobilizeFrameOpenIsRefused() {
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansOrderRevealed();
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PassMobilizeStep(GameStateFixtures.KERRIGAN, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoMobilizeInProgress(id, RuleId.MOB_BG_010), refused.rejection());
    }

    @Test
    void passMobilizeStepOutOfTurnIsRefused() {
        OrderId id = new OrderId(GameStateFixtures.KERRIGAN, OrderType.MOBILIZE, false, 3);
        GameState state = GameStateFixtures.twoPlayerExecutionPhaseWithKerrigansMobilizeFrameOpen();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.PassMobilizeStep(GameStateFixtures.RAYNOR, id));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NotYourTurn(GameStateFixtures.KERRIGAN, GameStateFixtures.RAYNOR, RuleId.EXEC_BG_010),
                refused.rejection());
    }

    // -- MOB-BG-010/060, BTL-BG-020/040 (M8.2): battle initiation and the temporary short-circuit --

    private static final CardId KERRIGAN_CARD_1 = new CardId(1001);
    private static final CardId KERRIGAN_CARD_2 = new CardId(1002);
    private static final CardId KERRIGAN_CARD_3 = new CardId(1003);
    private static final CardId KERRIGAN_CARD_4 = new CardId(1004);
    private static final CardId RAYNOR_CARD_1 = new CardId(2001);
    private static final CardId RAYNOR_CARD_2 = new CardId(2002);

    /**
     * {@code RuleId.MOB_BG_010}/{@code RuleId.MOB_BG_060}/{@code RuleId.BTL_BG_020}/{@code
     * RuleId.BTL_BG_040}, M8.3's sub-milestone (docs/plans/m8-combat-core-plan.md), extended M9.5:
     * closing out Move Units with Kerrigan's units left coexisting with Raynor's in an area opens
     * the real battle sequence — {@code OrderTokenPlacedInBattle}, then Step 2 ({@code BTL-BG-030})
     * left genuinely open awaiting the attacker (M9.5, no longer auto-skipped). Both sides
     * declining their own start-of-battle opportunity ({@code Command.PassStartOfBattleAbilities})
     * closes Step 2 into Step 3's draw — both players' {@code CombatCardsDrawn} (three for Kerrigan
     * the attacker, one for Raynor the non-Protoss defender) — and the advance into Step 4, where
     * the sequence now stops: unlike M8.2, {@code Frame.BattleFrame} is left genuinely open for
     * {@code Command.PairSkirmish}/etc. rather than immediately short-circuited, so none of these
     * {@code decide} calls carries an {@code OrderReturned}/{@code ExecutionTurnAdvanced} tail at
     * all — the order stays in progress until the battle itself concludes (see {@code
     * BattleDeciderTest} for that). Neither player's draw pile runs out, so no {@code RCH-BG-080}
     * reshuffle fires and {@code rng} stays {@code state.rng()} throughout.
     */
    @Test
    void passMobilizeStepWithAnEnemyEngagementEmitsTheBattleInitSequenceAndLeavesTheFrameOpen() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .player(playerWithCombatCards(
                        KERRIGAN, Faction.OVERMIND,
                        List.of(KERRIGAN_CARD_1, KERRIGAN_CARD_2, KERRIGAN_CARD_3, KERRIGAN_CARD_4)))
                .player(playerWithCombatCards(RAYNOR, Faction.RAYNOR, List.of(RAYNOR_CARD_1, RAYNOR_CARD_2)))
                .unit(ZERGLING_0, ABADDON, 1)
                .unit(MARINE_0, ABADDON, 1)
                .unit(MARINE_1, TARSONIS, 0)
                .order(raynorOrder, TARSONIS)
                .build();

        DecideOutcome.Decided passDecided = assertInstanceOf(
                DecideOutcome.Decided.class, Decider.decide(state, CATALOG, new Command.PassMobilizeStep(KERRIGAN, order)));
        assertEquals(
                List.of(
                        new Event.OrderTokenPlacedInBattle(order, ABADDON, 1, KERRIGAN, RAYNOR),
                        new Event.BattleStepAdvanced(BattleStep.START_OF_BATTLE_ABILITIES),
                        new Event.BattleSideAwaited(order, BattleSide.ATTACKER)),
                passDecided.events());
        GameState afterPass = Applier.applyAll(state, passDecided.events());

        DecideOutcome.Decided attackerPassDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterPass, CATALOG, new Command.PassStartOfBattleAbilities(KERRIGAN, order)));
        assertEquals(List.of(new Event.BattleSideAwaited(order, BattleSide.DEFENDER)), attackerPassDecided.events());
        GameState afterAttackerPass = Applier.applyAll(afterPass, attackerPassDecided.events());

        DecideOutcome outcome =
                Decider.decide(afterAttackerPass, CATALOG, new Command.PassStartOfBattleAbilities(RAYNOR, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(
                        new Event.BattleStepAdvanced(BattleStep.DRAW_COMBAT_CARDS),
                        new Event.CombatCardsDrawn(
                                KERRIGAN,
                                HashTreePSet.from(List.of(KERRIGAN_CARD_1, KERRIGAN_CARD_2, KERRIGAN_CARD_3)),
                                TreePVector.singleton(KERRIGAN_CARD_4), HashTreePSet.empty(), state.rng()),
                        new Event.CombatCardsDrawn(
                                RAYNOR, HashTreePSet.singleton(RAYNOR_CARD_1), TreePVector.singleton(RAYNOR_CARD_2),
                                HashTreePSet.empty(), state.rng()),
                        new Event.BattleStepAdvanced(BattleStep.ESTABLISH_SKIRMISHES)),
                decided.events());
    }

    /**
     * {@code RuleId.MOB_BG_010}: unlike {@link
     * #passMobilizeStepWithAnEnemyEngagementEmitsTheBattleInitSequenceAndLeavesTheFrameOpen},
     * ending Move Units with Kerrigan's unit sharing an area with only Raynor's undefended base —
     * no enemy unit there — never starts a battle; {@code Command.PassMobilizeStep} just returns
     * the order and advances the turn, exactly as an uneventful Mobilize order would.
     */
    @Test
    void passMobilizeStepWithOnlyAnEnemyBaseInTheAreaDoesNotStartABattle() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameState(order)
                .unit(ZERGLING_0, ABADDON, 0)
                .base(new BaseId(RAYNOR, 0), ABADDON, 0)
                .order(raynorOrder, TARSONIS)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.PassMobilizeStep(KERRIGAN, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.OrderReturned(order, ABADDON), new Event.ExecutionTurnAdvanced(RAYNOR)),
                decided.events());
    }

    /**
     * {@code RuleId.BTL_BG_280}/{@code RuleId.BTL_BG_340} (M8.6): walks the battle all the way from
     * {@code Command.PassMobilizeStep} through Steps 4–7's real commands (one skirmish pairing,
     * both sides trivially confirming an empty support assignment, each side placing and confirming
     * its own single standard card (M8.4), then resolving that one skirmish (M8.5)) to exercise
     * Steps 8–9's real close-out end to end. The matched pairing (Zergling vs. Marine, both ground,
     * each side's own catalog standard card matching its front-line unit) destroys both front-line
     * units via ordinary {@code GVF-BG-030} — the only two units in the contested area, so Step 9
     * classifies {@code BattleOutcome.MUTUAL_DESTRUCTION} once Step 8 auto-skips: no retreat owed,
     * and {@code raynorBase} — sitting right there in the contested area throughout — is left
     * completely untouched by the battle itself (unlike the deleted M8.2-era placeholder, which
     * blindly destroyed it too); a base is never a combatant, and {@code REGR-BG-020}'s own
     * Regrouping-time destruction doesn't apply either, since the area holds no *enemy* presence
     * once combat ends. Kerrigan's own Zerg {@code BTL-BG-340} Healing draw fires from her real,
     * partially-drawn-down Combat deck before the frame pops; Raynor (Terran) gets none. {@code
     * MARINE_1}, {@code kerriganBase}, and a second Raynor order keep this test isolated from the
     * elimination/Regrouping cascades (Kerrigan's own zergling dying for real to {@code GVF-BG-030}
     * would otherwise eliminate her too, same as Raynor) — this test is about the battle-init-
     * through-close-out sequence itself, not {@code RuleId.WIN_BG_080}'s separate Elimination
     * Victory cascade or {@code RND-BG-020}'s automatic Regrouping-Phase cascade, both of which
     * {@code Decider.decide}'s top-level dispatcher would otherwise also fold in here.
     */
    @Test
    void resolvingTheOnlySkirmishAfterAnEnemyEngagementLeavesTheDefendersBaseUntouched() {
        OrderId order = new OrderId(KERRIGAN, OrderType.MOBILIZE, false, 0);
        OrderId raynorOrder = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        BaseId kerriganBase = new BaseId(KERRIGAN, 0);
        BaseId raynorBase = new BaseId(RAYNOR, 0);
        CardId kerriganStandard = CATALOG.factionCardPool().get(Faction.OVERMIND).get(0);
        CardId raynorStandard = CATALOG.factionCardPool().get(Faction.RAYNOR).get(0);
        GameState state = mobilizeFrameState(order)
                .player(playerWithCombatCardsAndHand(
                        KERRIGAN, Faction.OVERMIND,
                        List.of(KERRIGAN_CARD_1, KERRIGAN_CARD_2, KERRIGAN_CARD_3, KERRIGAN_CARD_4), kerriganStandard))
                .player(playerWithCombatCardsAndHand(
                        RAYNOR, Faction.RAYNOR, List.of(RAYNOR_CARD_1, RAYNOR_CARD_2), raynorStandard))
                .unit(ZERGLING_0, ABADDON, 1)
                .unit(MARINE_0, ABADDON, 1)
                .unit(MARINE_1, TARSONIS, 0)
                .base(kerriganBase, ABADDON, 0)
                .base(raynorBase, ABADDON, 1)
                .order(raynorOrder, TARSONIS)
                .build();

        DecideOutcome.Decided passDecided = assertInstanceOf(
                DecideOutcome.Decided.class, Decider.decide(state, CATALOG, new Command.PassMobilizeStep(KERRIGAN, order)));
        GameState afterPass = Applier.applyAll(state, passDecided.events());

        DecideOutcome.Decided attackerStartOfBattleDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterPass, CATALOG, new Command.PassStartOfBattleAbilities(KERRIGAN, order)));
        GameState afterAttackerStartOfBattle = Applier.applyAll(afterPass, attackerStartOfBattleDecided.events());

        DecideOutcome.Decided defenderStartOfBattleDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterAttackerStartOfBattle, CATALOG, new Command.PassStartOfBattleAbilities(RAYNOR, order)));
        GameState afterStartOfBattle = Applier.applyAll(afterAttackerStartOfBattle, defenderStartOfBattleDecided.events());

        DecideOutcome.Decided pairDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterStartOfBattle, CATALOG, new Command.PairSkirmish(KERRIGAN, order, ZERGLING_0, MARINE_0)));
        GameState afterPair = Applier.applyAll(afterStartOfBattle, pairDecided.events());

        DecideOutcome.Decided arrangementDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterPair, CATALOG, new Command.ConfirmArrangement(KERRIGAN, order)));
        GameState afterArrangement = Applier.applyAll(afterPair, arrangementDecided.events());

        DecideOutcome.Decided attackerSupportDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterArrangement, CATALOG, new Command.ConfirmSupport(KERRIGAN, order)));
        GameState afterAttackerSupport = Applier.applyAll(afterArrangement, attackerSupportDecided.events());

        DecideOutcome.Decided defenderSupportDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterAttackerSupport, CATALOG, new Command.ConfirmSupport(RAYNOR, order)));
        GameState afterDefenderSupport = Applier.applyAll(afterAttackerSupport, defenderSupportDecided.events());

        DecideOutcome.Decided attackerCardDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(
                        afterDefenderSupport, CATALOG,
                        new Command.PlaceStandardCard(KERRIGAN, order, 0, kerriganStandard)));
        GameState afterAttackerCard = Applier.applyAll(afterDefenderSupport, attackerCardDecided.events());

        DecideOutcome.Decided attackerConfirmDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterAttackerCard, CATALOG, new Command.ConfirmCardPlacement(KERRIGAN, order)));
        GameState afterAttackerConfirm = Applier.applyAll(afterAttackerCard, attackerConfirmDecided.events());

        DecideOutcome.Decided defenderCardDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(
                        afterAttackerConfirm, CATALOG, new Command.PlaceStandardCard(RAYNOR, order, 0, raynorStandard)));
        GameState afterDefenderCard = Applier.applyAll(afterAttackerConfirm, defenderCardDecided.events());

        DecideOutcome.Decided confirmDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterDefenderCard, CATALOG, new Command.ConfirmCardPlacement(RAYNOR, order)));
        assertEquals(List.of(new Event.BattleStepAdvanced(BattleStep.RESOLVE_SKIRMISHES)), confirmDecided.events());
        GameState afterConfirm = Applier.applyAll(afterDefenderCard, confirmDecided.events());

        DecideOutcome outcome = Decider.decide(afterConfirm, CATALOG, new Command.ResolveSkirmish(KERRIGAN, order, 0));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.SkirmishCardsRevealed.SideResult kerriganRevealed =
                new Event.SkirmishCardsRevealed.SideResult(kerriganStandard, Optional.empty(), false, true, 4, 5);
        Event.SkirmishCardsRevealed.SideResult raynorRevealed =
                new Event.SkirmishCardsRevealed.SideResult(raynorStandard, Optional.empty(), false, true, 6, 4);
        assertEquals(
                List.of(
                        new Event.SkirmishCardsRevealed(order, 0, kerriganRevealed, raynorRevealed),
                        new Event.UnitDestroyed(RAYNOR, MARINE_0, hit(ZERGLING_0, 4, 4)),
                        new Event.SplashTriggerCredited(order, 0, BattleSide.ATTACKER),
                        new Event.UnitDestroyed(KERRIGAN, ZERGLING_0, hit(MARINE_0, 6, 5)),
                        new Event.SplashTriggerCredited(order, 0, BattleSide.DEFENDER),
                        new Event.SkirmishResolved(order, 0),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_SPLASH_DAMAGE),
                        new Event.BattleStepAdvanced(BattleStep.RESOLVE_RETREATS),
                        new Event.BattleOutcomeDetermined(order, BattleOutcome.MUTUAL_DESTRUCTION),
                        new Event.CombatCardsDrawn(
                                KERRIGAN,
                                HashTreePSet.from(List.of(KERRIGAN_CARD_1, KERRIGAN_CARD_2, KERRIGAN_CARD_3, KERRIGAN_CARD_4)),
                                TreePVector.empty(), HashTreePSet.singleton(kerriganStandard), afterConfirm.rng()),
                        new Event.BattleConcluded(order, ABADDON, 1, KERRIGAN, RAYNOR),
                        new Event.OrderReturned(order, ABADDON),
                        new Event.ExecutionTurnAdvanced(RAYNOR)),
                decided.events());
        assertTrue(afterConfirm.bases().containsKey(raynorBase), "the base is untouched until the events above fold");
    }

    /**
     * {@code RuleId.BTL_BG_330} — the Protoss racial ability Shields: closing out Move Units
     * against a Protoss defender draws him three Combat cards in Step 3, not one, while the
     * attacker's own draw stays at three regardless of his own race. {@code ZEALOT_1} survives in
     * a different area of the same planet in case a future revision of this test walks the battle
     * all the way through combat — this test only inspects the draw event itself (Steps 1–3), not
     * any later resolution.
     */
    @Test
    void passMobilizeStepAgainstAProtossDefenderDrawsHimThreeCombatCardsInStepThree() {
        OrderId order = new OrderId(RAYNOR, OrderType.MOBILIZE, false, 0);
        OrderId tassadarOrder = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        CardId tassadarCard1 = new CardId(3001);
        CardId tassadarCard2 = new CardId(3002);
        CardId tassadarCard3 = new CardId(3003);
        CardId tassadarCard4 = new CardId(3004);
        GameState state = new GameStateBuilder()
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, TASSADAR)
                .player(playerWithCombatCards(
                        RAYNOR, Faction.RAYNOR,
                        List.of(RAYNOR_CARD_1, RAYNOR_CARD_2, KERRIGAN_CARD_1, KERRIGAN_CARD_2)))
                .player(playerWithCombatCards(
                        TASSADAR, Faction.TASSADAR,
                        List.of(tassadarCard1, tassadarCard2, tassadarCard3, tassadarCard4)))
                .planet(ABADDON, 2)
                .planet(TARSONIS, 3)
                .stack(
                        new Frame.MobilizeFrame(order, ABADDON),
                        new Frame.ExecutionFrame(RAYNOR, Optional.of(order)))
                .order(order, ABADDON)
                .unit(MARINE_0, ABADDON, 1)
                .unit(ZEALOT_0, ABADDON, 1)
                .unit(ZEALOT_1, ABADDON, 0)
                .order(tassadarOrder, TARSONIS)
                .build();

        DecideOutcome.Decided passDecided = assertInstanceOf(
                DecideOutcome.Decided.class, Decider.decide(state, CATALOG, new Command.PassMobilizeStep(RAYNOR, order)));
        GameState afterPass = Applier.applyAll(state, passDecided.events());

        DecideOutcome.Decided attackerStartOfBattleDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(afterPass, CATALOG, new Command.PassStartOfBattleAbilities(RAYNOR, order)));
        GameState afterAttackerStartOfBattle = Applier.applyAll(afterPass, attackerStartOfBattleDecided.events());

        DecideOutcome outcome = Decider.decide(
                afterAttackerStartOfBattle, CATALOG, new Command.PassStartOfBattleAbilities(TASSADAR, order));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        Event.CombatCardsDrawn tassadarDraw = (Event.CombatCardsDrawn) decided.events().get(2);
        assertEquals(TASSADAR, tassadarDraw.player());
        assertEquals(
                HashTreePSet.from(List.of(tassadarCard1, tassadarCard2, tassadarCard3)), tassadarDraw.hand());
        assertEquals(TreePVector.singleton(tassadarCard4), tassadarDraw.combatCardDrawPile());
    }

    // -- KEY-BG-130 (M9.5): Command.UseRecall --

    /**
     * {@code RuleId.UNIT_BW_015} (BW4.2): Recall's own destination check refuses a ground unit
     * recalled into a flying unit-limit area, checked ahead of {@code
     * Rejection.NoFriendlyArbiterInArea} — a flying Arbiter is present at Avernus Station area 1
     * (its {@code FLYING_ONLY} area), but the recalled Zealot's own ground type still doesn't fit.
     */
    @Test
    void useRecallIntoAFlyingOnlyAreaWithAGroundUnitIsRefused() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        PlanetId avernus = new PlanetId(CatalogFixtures.AVERNUS_STATION.name());
        UnitId arbiter = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ARBITER, 0);
        UnitId zealot = new UnitId(TASSADAR, CatalogFixtures.PROTOSS_ZEALOT, 0);
        GameState state = new GameStateBuilder()
                .firstPlayer(TASSADAR)
                .turnOrder(TASSADAR, RAYNOR)
                .player(playerWithPlayAreaTech(TASSADAR, Faction.TASSADAR, HashTreePSet.singleton(RECALL_CARD)))
                .player(player(RAYNOR, Faction.RAYNOR))
                .planet(avernus, 3)
                .unit(arbiter, avernus, 1)
                .unit(zealot, avernus, 0)
                .stack(
                        new Frame.MobilizeFrame(order, avernus),
                        new Frame.ExecutionFrame(TASSADAR, Optional.of(order)))
                .order(order, avernus)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseRecall(TASSADAR, order, zealot, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.AreaRestrictsUnitType(avernus, 1, RuleId.UNIT_BW_015), refused.rejection());
    }

    @Test
    void useRecallMovesTheUnitAndMarksRecallUsed() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateForTassadar(order, HashTreePSet.singleton(RECALL_CARD))
                .unit(ARBITER_0, ABADDON, 1)
                .unit(ZEALOT_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseRecall(TASSADAR, order, ZEALOT_0, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertEquals(
                List.of(new Event.UnitMoved(ZEALOT_0, ABADDON, 1), new Event.RecallUsed(order)), decided.events());

        GameState folded = Applier.applyAll(state, decided.events());
        assertEquals(ABADDON, folded.units().get(ZEALOT_0).inArea().orElseThrow().planet());
        assertEquals(1, folded.units().get(ZEALOT_0).inArea().orElseThrow().areaIndex());
        Frame.MobilizeFrame frame = assertInstanceOf(Frame.MobilizeFrame.class, folded.flow().stack().get(0));
        assertTrue(frame.recallUsed());
    }

    @Test
    void useRecallRefusesWithoutAnArbiterInTheDestinationArea() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateForTassadar(order, HashTreePSet.singleton(RECALL_CARD))
                .unit(ZEALOT_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseRecall(TASSADAR, order, ZEALOT_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.NoFriendlyArbiterInArea(ABADDON, 1, RuleId.KEY_BG_130), refused.rejection());
    }

    @Test
    void useRecallRefusesWhenNotOwned() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateForTassadar(order, HashTreePSet.empty())
                .unit(ARBITER_0, ABADDON, 1)
                .unit(ZEALOT_0, TARSONIS, 0)
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseRecall(TASSADAR, order, ZEALOT_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RecallNotOwned(RuleId.KEY_BG_130), refused.rejection());
    }

    @Test
    void useRecallRefusesWhenAlreadyUsedThisOrder() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        GameState withUsedFrame = mobilizeFrameStateForTassadar(order, HashTreePSet.singleton(RECALL_CARD))
                .unit(ARBITER_0, ABADDON, 1)
                .unit(ZEALOT_0, TARSONIS, 0)
                .unit(ZEALOT_1, TARSONIS, 0)
                .build();
        Frame.MobilizeFrame usedFrame = new Frame.MobilizeFrame(order, ABADDON, true);
        GameState state = new GameState(
                new Flow(
                        withUsedFrame.flow().round(), withUsedFrame.flow().firstPlayer(),
                        withUsedFrame.flow().turnOrder(), withUsedFrame.flow().stack().with(0, usedFrame)),
                withUsedFrame.rng(), withUsedFrame.ruleset(), withUsedFrame.players(), withUsedFrame.planets(),
                withUsedFrame.routes(), withUsedFrame.units(), withUsedFrame.orders(), withUsedFrame.orderStacks(),
                withUsedFrame.bases(), withUsedFrame.installations(), withUsedFrame.transports(), withUsedFrame.resourceCards(),
                withUsedFrame.eventCards(), withUsedFrame.eventDeck(), withUsedFrame.guardTokens(), withUsedFrame.conquestPointTokens());

        DecideOutcome outcome = Decider.decide(state, CATALOG, new Command.UseRecall(TASSADAR, order, ZEALOT_1, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.RecallAlreadyUsed(RuleId.KEY_BG_130), refused.rejection());
    }

    /**
     * Gap-fix: the once-per-unit-per-order restriction applies to {@code Command.UseRecall} too —
     * {@code ZEALOT_0} already relocated once this order via an ordinary {@code Command.MoveUnit},
     * so Recalling it afterward is refused, even though {@code recallUsed} is still {@code false}.
     */
    @Test
    void useRecallRefusesForAnAlreadyMovedUnit() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateForTassadar(order, HashTreePSet.singleton(RECALL_CARD))
                .unit(ARBITER_0, ABADDON, 1)
                .unit(ZEALOT_0, ABADDON, 0)
                .build();

        DecideOutcome.Decided moveDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.MoveUnit(TASSADAR, order, ZEALOT_0, 1)));
        GameState afterMove = Applier.applyAll(state, moveDecided.events());

        DecideOutcome outcome = Decider.decide(afterMove, CATALOG, new Command.UseRecall(TASSADAR, order, ZEALOT_0, 1));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyMovedThisOrder(ZEALOT_0, RuleId.KEY_BG_130), refused.rejection());
    }

    /**
     * Gap-fix, the reverse direction: once {@code Command.UseRecall} has relocated {@code
     * ZEALOT_0}, an ordinary {@code Command.MoveUnit} for that same unit is refused too — Recall's
     * own printed condition ("after moving units during a Mobilize order") already presupposes its
     * landing spot is the unit's last stop this order.
     */
    @Test
    void moveUnitRefusedAfterUsingRecallOnTheSameUnit() {
        OrderId order = new OrderId(TASSADAR, OrderType.MOBILIZE, false, 0);
        GameState state = mobilizeFrameStateForTassadar(order, HashTreePSet.singleton(RECALL_CARD))
                .unit(ARBITER_0, ABADDON, 1)
                .unit(ZEALOT_0, TARSONIS, 0)
                .build();

        DecideOutcome.Decided recallDecided = assertInstanceOf(
                DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.UseRecall(TASSADAR, order, ZEALOT_0, 1)));
        GameState afterRecall = Applier.applyAll(state, recallDecided.events());

        DecideOutcome outcome = Decider.decide(afterRecall, CATALOG, new Command.MoveUnit(TASSADAR, order, ZEALOT_0, 0));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.UnitAlreadyMovedThisOrder(ZEALOT_0, RuleId.MOB_BG_030), refused.rejection());
    }
}
