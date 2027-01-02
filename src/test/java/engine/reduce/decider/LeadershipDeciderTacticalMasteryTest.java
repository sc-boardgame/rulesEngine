package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.EngineImpl;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.LeadershipCardDef;
import engine.catalog.LeadershipCardEffect;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.LeadershipChoiceQuery;
import engine.query.RegroupingQuery;
import engine.query.WinQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.ConquestPointToken;
import engine.state.ConquestPointTokenId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.UnitId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * (Tactical Mastery, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.12, Decision D8)
 * {@code LeadershipCardEffect.PlacesConquestPointTokensAtResolution}: the placement debt announced
 * at reveal, the Step 5 hold that keeps it ahead of Step 6's gain, {@code
 * Command.PlaceConquestPointToken}'s own legality, and the conquest-point overlay every "provides
 * conquest points" reader goes through. Mirrors {@code LeadershipDeciderCerebrateDoggathTest}'s
 * house style.
 */
class LeadershipDeciderTacticalMasteryTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId MENGSK = new PlayerId("mengsk");
    private static final PlayerId KERRIGAN = new PlayerId("kerrigan");
    private static final LeadershipCardId TACTICAL_MASTERY = cardNamed(Faction.MENGSK, "Tactical Mastery");

    // Abaddon: area 0 prints 0 conquest points, area 1 prints 1.
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    // Antiga Prime: areas 0 and 2 print 0, area 1 prints 1.
    private static final PlanetId ANTIGA_PRIME = new PlanetId("antiga_prime");
    // Bhekar Ro: all three areas print 0.
    private static final PlanetId BHEKAR_RO = new PlanetId("bhekar_ro");

    @Test
    void tacticalMasteryIsOfferedAndPrintsTwoTokens() {
        LeadershipCardDef def = CATALOG.leadershipCards().get(TACTICAL_MASTERY);
        assertTrue(LeadershipCardOfferingQuery.isOffered(def));
        assertEquals(List.of(new LeadershipCardEffect.PlacesConquestPointTokensAtResolution(2)), def.effects());
    }

    // -- the reveal, and the Step 5 hold --

    @Test
    void revealingTacticalMasteryAnnouncesTheDebtAndHoldsTheCascadeBeforeStep6() {
        GameState state = choosingStageII().build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(MENGSK, TACTICAL_MASTERY));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.ConquestPointTokenPlacementPending(MENGSK, TACTICAL_MASTERY, 2)));
        assertFalse(decided.events().stream().anyMatch(e -> e instanceof Event.ConquestPointsGained));
        GameState next = Applier.applyAll(state, decided.events());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) next.flow().stack().get(0);
        assertEquals(RegroupingStep.CHOOSE_LEADERSHIP_CARDS, frame.step());
        assertEquals(2, LeadershipChoiceQuery.conquestPointTokensOwed(next, CATALOG, MENGSK));
        assertEquals(List.of(MENGSK), LeadershipChoiceQuery.pendingConquestPointTokenRoster(next, CATALOG));
    }

    @Test
    void theSecondTokenReleasesTheCascadeAndCountsTowardThisPhasesConquestPoints() {
        GameState revealed = revealed(choosingStageII()
                .unit(new UnitId(MENGSK, CatalogFixtures.TERRAN_MARINE, 0), BHEKAR_RO, 0)
                .unit(new UnitId(MENGSK, CatalogFixtures.TERRAN_MARINE, 1), ABADDON, 1));

        DecideOutcome first = Decider.decide(revealed, CATALOG, new Command.PlaceConquestPointToken(MENGSK, BHEKAR_RO, 0));
        DecideOutcome.Decided firstDecided = assertInstanceOf(DecideOutcome.Decided.class, first);
        assertEquals(
                List.of(new Event.ConquestPointTokenPlaced(MENGSK, new ConquestPointTokenId(MENGSK, 0), BHEKAR_RO, 0)),
                firstDecided.events());
        GameState afterFirst = Applier.applyAll(revealed, firstDecided.events());
        assertEquals(
                new ConquestPointToken(new ConquestPointTokenId(MENGSK, 0), BHEKAR_RO, 0),
                afterFirst.conquestPointTokens().get(new ConquestPointTokenId(MENGSK, 0)));
        assertEquals(1, LeadershipChoiceQuery.conquestPointTokensOwed(afterFirst, CATALOG, MENGSK));

        DecideOutcome second =
                Decider.decide(afterFirst, CATALOG, new Command.PlaceConquestPointToken(MENGSK, BHEKAR_RO, 2));
        DecideOutcome.Decided secondDecided = assertInstanceOf(DecideOutcome.Decided.class, second);
        assertEquals(
                new Event.ConquestPointTokenPlaced(MENGSK, new ConquestPointTokenId(MENGSK, 1), BHEKAR_RO, 2),
                secondDecided.events().get(0));
        // Abaddon area 1's printed 1, plus the token Mengsk controls in Bhekar Ro area 0; the
        // token in the empty Bhekar Ro area 2 goes to nobody (RuleId.REGR_BG_110).
        assertTrue(secondDecided.events().contains(new Event.ConquestPointsGained(MENGSK, 2)));
        GameState afterSecond = Applier.applyAll(afterFirst, secondDecided.events());
        assertEquals(0, LeadershipChoiceQuery.conquestPointTokensOwed(afterSecond, CATALOG, MENGSK));
    }

    // -- Command.PlaceConquestPointToken refusals --

    @Test
    void anAreaThatAlreadyProvidesConquestPointsIsRefused() {
        GameState revealed = revealed(choosingStageII()
                .conquestPointToken(new ConquestPointTokenId(MENGSK, 0), BHEKAR_RO, 1));

        assertEquals(
                new Rejection.IllegalConquestPointTokenArea(ABADDON, 1, RuleId.REGR_BG_110),
                refusal(revealed, new Command.PlaceConquestPointToken(MENGSK, ABADDON, 1)));
        assertEquals(
                new Rejection.IllegalConquestPointTokenArea(BHEKAR_RO, 1, RuleId.REGR_BG_110),
                refusal(revealed, new Command.PlaceConquestPointToken(MENGSK, BHEKAR_RO, 1)));
        assertEquals(
                new Rejection.IllegalConquestPointTokenArea(BHEKAR_RO, 3, RuleId.REGR_BG_110),
                refusal(revealed, new Command.PlaceConquestPointToken(MENGSK, BHEKAR_RO, 3)));
    }

    @Test
    void aPlanetStillInSomeonesHandIsNotOnTheBoard() {
        GameState revealed = revealed(choosingStageII().planetInHand(new PlanetId("braken"), 3, KERRIGAN));

        assertEquals(
                new Rejection.IllegalConquestPointTokenArea(new PlanetId("braken"), 1, RuleId.REGR_BG_110),
                refusal(revealed, new Command.PlaceConquestPointToken(MENGSK, new PlanetId("braken"), 1)));
    }

    @Test
    void aPlayerOwingNoTokensIsRefused() {
        GameState revealed = revealed(choosingStageII());

        assertEquals(
                new Rejection.NoConquestPointTokenPlacementPending(KERRIGAN, RuleId.LEAD_BW_050),
                refusal(revealed, new Command.PlaceConquestPointToken(KERRIGAN, BHEKAR_RO, 0)));
    }

    @Test
    void placementIsRefusedOutsideTheStep5Window() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK), TACTICAL_MASTERY))
                .planet(BHEKAR_RO, 3)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .build();

        assertEquals(2, LeadershipChoiceQuery.conquestPointTokensOwed(state, CATALOG, MENGSK));
        assertEquals(
                new Rejection.NoConquestPointTokenPlacementPending(MENGSK, RuleId.LEAD_BW_050),
                refusal(state, new Command.PlaceConquestPointToken(MENGSK, BHEKAR_RO, 0)));
    }

    // -- the debt's cap, and legalCommands --

    @Test
    void theDebtIsCappedByHowManyAreasCouldStillTakeAToken() {
        // Abaddon is the only planet on the board: one blank area left.
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK)
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .planet(ABADDON, 2)
                .stack(choosingFrame(MENGSK))
                .build();

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(MENGSK, TACTICAL_MASTERY)));

        assertTrue(decided.events().contains(new Event.ConquestPointTokenPlacementPending(MENGSK, TACTICAL_MASTERY, 1)));
    }

    @Test
    void legalCommandsOffersExactlyTheBlankAreasOnTheBoard() {
        GameState revealed = revealed(choosingStageII()
                .conquestPointToken(new ConquestPointTokenId(MENGSK, 0), BHEKAR_RO, 1));

        List<Command> placements = new EngineImpl(CATALOG).legalCommands(revealed, MENGSK).stream()
                .filter(c -> c instanceof Command.PlaceConquestPointToken)
                .toList();

        assertEquals(
                List.of(
                        new Command.PlaceConquestPointToken(MENGSK, ABADDON, 0),
                        new Command.PlaceConquestPointToken(MENGSK, ANTIGA_PRIME, 0),
                        new Command.PlaceConquestPointToken(MENGSK, ANTIGA_PRIME, 2),
                        new Command.PlaceConquestPointToken(MENGSK, BHEKAR_RO, 0),
                        new Command.PlaceConquestPointToken(MENGSK, BHEKAR_RO, 2)),
                placements);
    }

    // -- the overlay (Decision D8) --

    @Test
    void aTokenAddsOneConquestPointForWhoeverControlsTheArea() {
        GameState state = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(BHEKAR_RO, 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), BHEKAR_RO, 0)
                .conquestPointToken(new ConquestPointTokenId(MENGSK, 0), BHEKAR_RO, 0)
                .build();

        assertEquals(1, RegroupingQuery.conquestPointsControlled(state, CATALOG, KERRIGAN));
        assertEquals(0, RegroupingQuery.conquestPointsControlled(state, CATALOG, MENGSK));
    }

    @Test
    void aTokenAreaCountsTowardAreasThatProvideConquestPoints() {
        GameStateBuilder builder = new GameStateBuilder()
                .firstPlayer(KERRIGAN)
                .turnOrder(KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .planet(BHEKAR_RO, 3)
                .planet(new PlanetId(CatalogFixtures.BRAKEN.name()), 3)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 1), ANTIGA_PRIME, 1)
                .unit(new UnitId(KERRIGAN, CatalogFixtures.ZERG_ZERGLING, 2), BHEKAR_RO, 0);

        assertFalse(WinQuery.meetsSpecialVictoryObjective(builder.build(), CATALOG, KERRIGAN));
        GameState withToken = builder.conquestPointToken(new ConquestPointTokenId(MENGSK, 0), BHEKAR_RO, 0).build();
        assertTrue(WinQuery.meetsSpecialVictoryObjective(withToken, CATALOG, KERRIGAN));
    }

    // -- fixtures --

    /** Mengsk and Kerrigan, three planets on the board, Step 5 open on Mengsk's Stage II choice. */
    private static GameStateBuilder choosingStageII() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(MENGSK)
                .turnOrder(MENGSK, KERRIGAN)
                .player(PlaytestFixtures.minimalPlayer(MENGSK, Faction.MENGSK))
                .player(PlaytestFixtures.minimalPlayer(KERRIGAN, Faction.KERRIGAN))
                .planet(ABADDON, 2)
                .planet(ANTIGA_PRIME, 3)
                .planet(BHEKAR_RO, 3)
                .stack(choosingFrame(MENGSK));
    }

    private static Frame.RegroupingFrame choosingFrame(PlayerId awaiting) {
        return new Frame.RegroupingFrame(
                RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                Optional.of(new PendingLeadershipChoice(Stage.II, HashTreePSet.singleton(awaiting))));
    }

    /** {@code builder}'s state, with Mengsk's Tactical Mastery already chosen and revealed. */
    private static GameState revealed(GameStateBuilder builder) {
        GameState state = builder.build();
        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(MENGSK, TACTICAL_MASTERY)));
        return Applier.applyAll(state, decided.events());
    }

    private static Rejection refusal(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG, command)).rejection();
    }

    private static LeadershipCardId cardNamed(Faction faction, String name) {
        return CATALOG.leadershipCards().entrySet().stream()
                .filter(e -> e.getKey().faction() == faction && e.getKey().stage() == Stage.II)
                .filter(e -> e.getValue().printedName().equals(name))
                .map(java.util.Map.Entry::getKey)
                .findFirst().orElseThrow();
    }

    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }
}
