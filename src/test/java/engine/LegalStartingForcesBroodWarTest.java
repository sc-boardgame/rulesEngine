package engine;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Side;
import engine.catalog.Stage;
import engine.command.Command;
import engine.reduce.decider.Decider;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RouteEndpoint;
import engine.state.RouteId;
import engine.state.SetupStep;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;

/**
 * {@code GAL_BW_145} — reported live: "during the PLACE_STARTING_FORCES Setup phase, no player has
 * any legal commands."
 *
 * <p>This is the standing "{@code legalCommands} is a testing instrument" convention
 * (CLAUDE.md / {@code docs/implementation-plan.md §2}) applied to the one step where it had
 * drifted: <b>every accepted command must also be offered</b>. {@code SetupDecider} resolves a
 * Brood War starting roster from the player's chosen Stage I Leadership card
 * ({@code LEAD-BW-060}), because {@code FactionSheetDef.startingUnits} is deliberately EMPTY on a
 * Brood War sheet — but {@code LegalCommandGenerator} read the roster straight off that empty
 * sheet, so it enumerated placements for a zero-unit roster and offered nothing at all.
 */
class LegalStartingForcesBroodWarTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final Engine ENGINE = new EngineImpl(CATALOG);

    private static final PlayerId PLAYER_1 = new PlayerId("player1");
    private static final PlayerId PLAYER_2 = new PlayerId("player2");

    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId TORUS = new PlanetId("torus");

    /** Kerrigan's Stage I card 1 — the same one SetupDeciderLeadershipStageOneCardsTest drives. */
    private static final LeadershipCardId KERRIGAN_STAGE_I = new LeadershipCardId(Faction.KERRIGAN, Stage.I, 1);

    /** Verbatim from {@code SetupDeciderLeadershipStageOneCardsTest} — same shape, same fields. */
    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card),
                HashTreePMap.empty());
    }

    /** A Brood War game parked exactly where the report says nothing is offered. */
    private static GameState broodWarAtPlaceStartingForces() {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(PLAYER_1, Faction.KERRIGAN), KERRIGAN_STAGE_I))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();
    }

    @Test
    void theStartingForcesPlacerIsOfferedSomethingToDo() {
        GameState state = broodWarAtPlaceStartingForces();

        List<Command> legal = ENGINE.legalCommands(state, PLAYER_1);

        assertFalse(
                legal.isEmpty(),
                "the player whose turn it is to place starting forces was offered NOTHING — this is "
                        + "the reported dead end: the game cannot proceed past Setup");
        assertTrue(
                legal.stream().allMatch(c -> c instanceof Command.PlaceStartingForces),
                "only PlaceStartingForces is legal at this step, got: " + legal);
    }

    /**
     * The convention's other half, and the one that actually pins the defect's shape: a command the
     * decider ACCEPTS must appear in the offered list. Before the fix the generator built its
     * placements from a zero-length roster, so it could never produce this five-unit one no matter
     * how many routes it enumerated.
     */
    @Test
    void everyAcceptedPlacementWasAlsoOffered() {
        GameState state = broodWarAtPlaceStartingForces();
        Command accepted = new Command.PlaceStartingForces(PLAYER_1, List.of(0, 0, 0, 1, 1), new RouteId(0));

        assertTrue(
                Decider.decide(state, CATALOG, accepted) instanceof Decider.DecideOutcome.Decided,
                "fixture guard: this placement must be accepted, or the test below proves nothing");
        assertTrue(
                ENGINE.legalCommands(state, PLAYER_1).contains(accepted),
                "the decider accepts this placement but legalCommands never offered it");
    }

    /** Nobody else may act while it is PLAYER_1's turn — the offering must be empty, not absent. */
    @Test
    void theOtherSeatIsOfferedNoStartingForces() {
        GameState state = broodWarAtPlaceStartingForces();

        assertTrue(
                ENGINE.legalCommands(state, PLAYER_2).stream()
                        .noneMatch(c -> c instanceof Command.PlaceStartingForces),
                "only the current placer may place starting forces");
    }

    /** The base game must keep reading its Faction Sheet — the fix must not swap one source for the other. */
    @Test
    void theBaseGameStillOffersPlacementsFromTheFactionSheet() {
        GameState state = new GameStateBuilder()
                .firstPlayer(PLAYER_1)
                .turnOrder(PLAYER_1, PLAYER_2)
                .stack(new Frame.SetupFrame(SetupStep.PLACE_STARTING_FORCES))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_1, Faction.OVERMIND))
                .player(PlaytestFixtures.minimalPlayer(PLAYER_2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(TORUS, 4)
                .base(new BaseId(PLAYER_1, 0), ABADDON, 0)
                .route(new RouteId(0), new RouteEndpoint(ABADDON, Side.EAST), new RouteEndpoint(TORUS, Side.WEST))
                .build();

        assertFalse(ENGINE.legalCommands(state, PLAYER_1).isEmpty(), "base game regressed");
    }
}
