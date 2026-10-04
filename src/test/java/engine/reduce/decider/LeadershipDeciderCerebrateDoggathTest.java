package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.event.Event;
import engine.query.LeadershipCardOfferingQuery;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.state.BaseId;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.Installation;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.PendingLeadershipChoice;
import engine.state.Player;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePMap;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * (Cerebrate Doggath, docs/plans/bw10-heroes-stage-two-leadership-plan.md §5 BW10.9) {@code
 * LeadershipCardEffect.PlacesInstallationAtResolutionAndGrantsFreeOrderWhileInPlay}, the
 * mid-game installation-placement decision it opens on {@code Frame.RegroupingFrame
 * .pendingInstallationDecision}, and Decision D7's prepended Planning-schedule entry. Mirrors
 * {@code LeadershipDeciderInstallationTest}'s own house style for BW4.4's Setup-time siblings.
 */
class LeadershipDeciderCerebrateDoggathTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId OVERMIND_PLAYER = new PlayerId("overmind");
    private static final PlayerId OTHER = new PlayerId("other");
    private static final LeadershipCardId CEREBRATE_DOGGATH = new LeadershipCardId(Faction.OVERMIND, Stage.II, 0);

    // Abaddon: areaCount 2, unitLimitPerArea [3, 4].
    private static final PlanetId ABADDON = new PlanetId("abaddon");

    @Test
    void cerebrateDoggathIsOffered() {
        assertTrue(LeadershipCardOfferingQuery.isOffered(CATALOG.leadershipCards().get(CEREBRATE_DOGGATH)));
    }

    // -- Command.ChooseLeadershipCard's reveal-time resolution --

    @Test
    void revealingCerebrateDoggathOpensAnInstallationDecisionOnTheRegroupingFrame() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                // A friendly area without a base, so the token has somewhere to go (INST-BW-010).
                .unit(new engine.state.UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 1)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.II, HashTreePSet.singleton(OVERMIND_PLAYER)))))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.ChooseLeadershipCard(OVERMIND_PLAYER, CEREBRATE_DOGGATH));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(
                new Event.InstallationDecisionPending(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN)));
        GameState next = Applier.applyAll(state, decided.events());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) next.flow().stack().get(0);
        assertEquals(
                Optional.of(new Frame.PendingInstallationDecision(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN)),
                frame.pendingInstallationDecision());
        // The open decision holds Step 5: Step 6 onward (and Step 9's Event cards) wait for the token.
        assertEquals(RegroupingStep.CHOOSE_LEADERSHIP_CARDS, frame.step());
        assertFalse(decided.events().contains(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS)));
    }

    /**
     * Placing the token at Step 5 resumes the Regrouping cascade from Step 6 in the same call, so
     * the token is on the board before Step 9's Event cards are read (ui-browser#100).
     */
    @Test
    void placingTheCerebrateTokenAtStepFiveResumesTheRegroupingPhaseAtStepSix() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new Frame.PendingInstallationDecision(
                                OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN))))
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .unit(new engine.state.UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceInstallation(OVERMIND_PLAYER, ABADDON, 1));

        List<Event> events = assertInstanceOf(DecideOutcome.Decided.class, outcome).events();
        int placed = events.indexOf(new Event.InstallationPlaced(
                OVERMIND_PLAYER, new InstallationId(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN, 0),
                ABADDON, 1));
        int step6 = events.indexOf(new Event.RegroupingStepAdvanced(RegroupingStep.GAIN_CONQUEST_POINTS));
        assertTrue(placed >= 0 && step6 > placed, events.toString());
    }

    // -- Command.PlaceInstallation, resolved against a Frame.RegroupingFrame rather than SetupFrame --

    /**
     * This single-player fixture leaves nothing else pending, so — mirroring {@code
     * LeadershipDeciderHeroTest}'s own documented behavior for the structurally identical
     * hero-placement roster — {@code decide}'s own cascade seam ({@code
     * RegroupingDecider.resolveStepConclusions}) continues straight through Step 10 and into the
     * next Planning Phase in this same call once {@code pendingInstallationDecision} drains, hence
     * the "contains", not exact-list, assertion style.
     */
    @Test
    void placingTheCerebrateTokenWhilePendingOnARegroupingFrameIsAccepted() {
        GameState state = new GameStateBuilder()
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.of(new Frame.PendingInstallationDecision(
                                OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN))))
                .player(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND))
                .planet(ABADDON, 2)
                .base(new BaseId(OVERMIND_PLAYER, 0), ABADDON, 0)
                .unit(new engine.state.UnitId(OVERMIND_PLAYER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 1)
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.PlaceInstallation(OVERMIND_PLAYER, ABADDON, 1));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(new Event.InstallationPlaced(
                OVERMIND_PLAYER, new InstallationId(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN, 0),
                ABADDON, 1)));
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(
                new Installation(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN, 0), ABADDON, 1),
                next.installations().get(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN, 0)));
        // The cascade replaced the RegroupingFrame outright with a fresh Frame.PlanningFrame for
        // the next round (RuleId.REGR_BG_190) — proof in itself that pendingInstallationDecision
        // no longer blocks Step 10's own close-out gate.
        assertInstanceOf(Frame.PlanningFrame.class, next.flow().stack().get(0));
    }

    // -- LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder --

    @Test
    void cerebrateFreeOrderGrantHolderRequiresTheInstallationStillOnTheBoard() {
        GameState withInstallation = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), CEREBRATE_DOGGATH))
                .planet(ABADDON, 2)
                .installation(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN, 0), ABADDON, 0)
                .build();
        GameState withoutInstallation = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), CEREBRATE_DOGGATH))
                .build();

        assertEquals(
                Optional.of(OVERMIND_PLAYER),
                LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder(withInstallation, CATALOG));
        assertEquals(
                Optional.empty(), LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder(withoutInstallation, CATALOG));
    }

    // -- Decision D7: the free order is prepended to the fresh round's Planning schedule --

    @Test
    void theCerebrateOwnerIsPrependedToTheFreshRoundsScheduleWhileHisTokenIsInPlay() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), CEREBRATE_DOGGATH))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .installation(new InstallationId(OVERMIND_PLAYER, CatalogFixtures.CEREBRATE_TOKEN, 0), ABADDON, 0)
                .planet(ABADDON, 2)
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        List<Event> events = RegroupingDecider.resolveStepConclusions(state, CATALOG);

        Event.PlanningPhaseBegan began = (Event.PlanningPhaseBegan) events.get(events.size() - 1);
        // turnOrder is [OVERMIND_PLAYER, OTHER]; FirstPlayerPassed hands the token to OTHER, whose
        // own ordinary 4-order cycle follows the prepended Cerebrate entry.
        assertEquals(OTHER, began.firstPlayer());
        assertEquals(OVERMIND_PLAYER, began.pending().get(0));
        assertEquals(
                TreePVector.<PlayerId>empty()
                        .plus(OVERMIND_PLAYER)
                        .plus(OTHER).plus(OVERMIND_PLAYER).plus(OTHER).plus(OVERMIND_PLAYER)
                        .plus(OTHER).plus(OVERMIND_PLAYER).plus(OTHER).plus(OVERMIND_PLAYER),
                began.pending());
    }

    @Test
    void noFreeOrderIsPrependedWhenTheCerebrateTokenIsNotInPlay() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(OVERMIND_PLAYER)
                .turnOrder(OVERMIND_PLAYER, OTHER)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(OVERMIND_PLAYER, Faction.OVERMIND), CEREBRATE_DOGGATH))
                .player(PlaytestFixtures.minimalPlayer(OTHER, Faction.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.DISCARD_COMBAT_CARDS))
                .build();

        List<Event> events = RegroupingDecider.resolveStepConclusions(state, CATALOG);

        Event.PlanningPhaseBegan began = (Event.PlanningPhaseBegan) events.get(events.size() - 1);
        assertEquals(
                TreePVector.<PlayerId>empty()
                        .plus(OTHER).plus(OVERMIND_PLAYER).plus(OTHER).plus(OVERMIND_PLAYER)
                        .plus(OTHER).plus(OVERMIND_PLAYER).plus(OTHER).plus(OVERMIND_PLAYER),
                began.pending());
    }

    private static Player withChosenCard(Player player, LeadershipCardId card) {
        return new Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card), HashTreePMap.empty());
    }
}
