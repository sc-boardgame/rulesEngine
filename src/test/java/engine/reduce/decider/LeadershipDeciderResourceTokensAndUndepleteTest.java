package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.ResourceType;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.Depletion;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.LeadershipCardId;
import engine.state.LeadershipCardResolution;
import engine.state.PendingLeadershipChoice;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.ResourceCardId;
import engine.state.WorkerPool;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;

/**
 * BW3.10's two recurring-choice Stage I cards: Storage Facilities ({@code LeadershipCardEffect
 * .GrantsResourceTokensAtGameStartAndEachRegroupingPhase}) and Riches Of Aiur ({@code
 * UndepletesResourceCardsAtRegroupingEndAndImmuneToOpponentsDepletion}).
 */
class LeadershipDeciderResourceTokensAndUndepleteTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId RAYNOR = new PlayerId("raynor");
    private static final PlayerId ALDARIS = new PlayerId("aldaris");
    private static final PlanetId TARSONIS = new PlanetId("tarsonis");
    private static final LeadershipCardId STORAGE_FACILITIES = new LeadershipCardId(Faction.RAYNOR, Stage.I, 1);
    private static final LeadershipCardId RICHES_OF_AIUR = new LeadershipCardId(Faction.ALDARIS, Stage.I, 2);

    // -- Storage Facilities: the mandatory one-time game-start grant --

    private static GameState leadershipChoiceOpen(PlayerId player) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(player)
                .turnOrder(player)
                .player(PlaytestFixtures.minimalPlayer(player, Faction.RAYNOR))
                .stack(new Frame.SetupFrame(
                        engine.state.SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS,
                        Optional.empty(), org.pcollections.TreePVector.empty(),
                        Optional.of(new PendingLeadershipChoice(Stage.I, HashTreePSet.singleton(player)))))
                .build();
    }

    @Test
    void aValidGameStartResolutionIsAcceptedAndGrantsTheTokens() {
        GameState state = leadershipChoiceOpen(RAYNOR);
        LeadershipCardResolution resolution = new LeadershipCardResolution.GrantsResourceTokensChoice(
                Map.of(ResourceType.MINERAL, 2, ResourceType.GAS, 1));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseLeadershipCard(RAYNOR, STORAGE_FACILITIES, Optional.of(resolution)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(
                Integer.valueOf(2), next.players().get(RAYNOR).resourceTokens().get(ResourceType.MINERAL));
        assertEquals(
                Integer.valueOf(1), next.players().get(RAYNOR).resourceTokens().get(ResourceType.GAS));
    }

    @Test
    void anEmptyResolutionIsRefusedSinceTheGameStartGrantIsMandatory() {
        GameState state = leadershipChoiceOpen(RAYNOR);

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseLeadershipCard(RAYNOR, STORAGE_FACILITIES));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(STORAGE_FACILITIES, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    @Test
    void aResolutionSummingToTheWrongTotalIsRefused() {
        GameState state = leadershipChoiceOpen(RAYNOR);
        LeadershipCardResolution resolution =
                new LeadershipCardResolution.GrantsResourceTokensChoice(Map.of(ResourceType.MINERAL, 2));

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.ChooseLeadershipCard(RAYNOR, STORAGE_FACILITIES, Optional.of(resolution)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.IllegalLeadershipCardResolution(STORAGE_FACILITIES, RuleId.LEAD_BW_020),
                refused.rejection());
    }

    // -- Storage Facilities: the recurring per-Regrouping-Phase grant --

    @Test
    void pendingResourceTokenChoiceRosterIncludesTheHolderOnlyWithWorkersAvailable() {
        GameState withWorkers = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(withChosenCard(
                        withWorkers(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), 5), STORAGE_FACILITIES))
                .build();
        GameState withoutWorkers = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), STORAGE_FACILITIES))
                .build();

        assertEquals(List.of(RAYNOR), LeadershipChoiceQuery.pendingResourceTokenChoiceRoster(withWorkers, CATALOG));
        assertTrue(LeadershipChoiceQuery.pendingResourceTokenChoiceRoster(withoutWorkers, CATALOG).isEmpty());
    }

    @Test
    void claimingTokensWithinTheCapIsAccepted() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(withChosenCard(
                        withWorkers(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), 5), STORAGE_FACILITIES))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.singleton(RAYNOR), HashTreePSet.empty()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ChooseRegroupingResourceTokens(RAYNOR, Map.of(ResourceType.MINERAL, 3)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(
                new Event.ResourceTokensGranted(RAYNOR, Map.of(ResourceType.MINERAL, 3))));
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(
                Integer.valueOf(3), next.players().get(RAYNOR).resourceTokens().get(ResourceType.MINERAL));
    }

    @Test
    void claimingMoreThanTheCapIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(withChosenCard(
                        withWorkers(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR), 1), STORAGE_FACILITIES))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DESTROY_BASES_AND_TRANSPORTS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.singleton(RAYNOR), HashTreePSet.empty()))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ChooseRegroupingResourceTokens(RAYNOR, Map.of(ResourceType.MINERAL, 2)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.InvalidResourceTokenChoice(RuleId.RES_BW_105), refused.rejection());
    }

    @Test
    void claimingWithNothingPendingIsRefused() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR)
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .stack(new Frame.RegroupingFrame(RegroupingStep.DESTROY_BASES_AND_TRANSPORTS))
                .build();

        DecideOutcome outcome = Decider.decide(state, CATALOG,
                new Command.ChooseRegroupingResourceTokens(RAYNOR, Map.of(ResourceType.MINERAL, 1)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(
                new Rejection.NoResourceTokenChoicePending(RAYNOR, RuleId.RES_BW_105), refused.rejection());
    }

    // -- Riches Of Aiur: end-of-Regrouping undeplete --

    @Test
    void pendingUndepleteChoiceRosterIncludesTheHolderOnlyWithAnEligibleCard() {
        GameState withEligible = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), RICHES_OF_AIUR))
                .planet(TARSONIS, 3)
                .depleteArea(TARSONIS, 0, Depletion.PARTIALLY_DEPLETED)
                .resourceCard(new ResourceCardId.AreaResourceCardId(TARSONIS, 0), ALDARIS)
                .build();
        GameState withoutEligible = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), RICHES_OF_AIUR))
                .build();

        assertEquals(List.of(ALDARIS), LeadershipChoiceQuery.pendingUndepleteChoiceRoster(withEligible, CATALOG));
        assertTrue(LeadershipChoiceQuery.pendingUndepleteChoiceRoster(withoutEligible, CATALOG).isEmpty());
    }

    @Test
    void undepletingOwnPartiallyDepletedCardIsAccepted() {
        ResourceCardId.AreaResourceCardId area = new ResourceCardId.AreaResourceCardId(TARSONIS, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), RICHES_OF_AIUR))
                .planet(TARSONIS, 3)
                .depleteArea(TARSONIS, 0, Depletion.PARTIALLY_DEPLETED)
                .resourceCard(area, ALDARIS)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.singleton(ALDARIS)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UndepleteResourceCards(ALDARIS, HashTreePSet.singleton(area)));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(
                new Event.ResourceCardsUndepletedByLeadershipCard(ALDARIS, HashTreePSet.singleton(area))));
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(Depletion.NONE, next.planets().get(TARSONIS).depletion().get(0));
    }

    @Test
    void decliningWithAnEmptySetIsAcceptedAndDrainsTheRoster() {
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), RICHES_OF_AIUR))
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.singleton(ALDARIS)))
                .build();

        DecideOutcome outcome =
                Decider.decide(state, CATALOG, new Command.UndepleteResourceCards(ALDARIS, HashTreePSet.empty()));

        DecideOutcome.Decided decided = assertInstanceOf(DecideOutcome.Decided.class, outcome);
        assertTrue(decided.events().contains(
                new Event.ResourceCardsUndepletedByLeadershipCard(ALDARIS, HashTreePSet.empty())));
    }

    @Test
    void undepletingSomeoneElsesCardIsRefused() {
        ResourceCardId.AreaResourceCardId area = new ResourceCardId.AreaResourceCardId(TARSONIS, 0);
        GameState state = new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(ALDARIS)
                .turnOrder(ALDARIS, RAYNOR)
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), RICHES_OF_AIUR))
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .planet(TARSONIS, 3)
                .depleteArea(TARSONIS, 0, Depletion.PARTIALLY_DEPLETED)
                .resourceCard(area, RAYNOR)
                .stack(new Frame.RegroupingFrame(
                        RegroupingStep.DISCARD_COMBAT_CARDS, HashTreePSet.empty(), HashTreePSet.empty(),
                        Optional.empty(), HashTreePSet.empty(), HashTreePSet.singleton(ALDARIS)))
                .build();

        DecideOutcome outcome = Decider.decide(
                state, CATALOG, new Command.UndepleteResourceCards(ALDARIS, HashTreePSet.singleton(area)));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalUndepleteChoice(RuleId.REGR_BG_190), refused.rejection());
    }

    // -- Riches Of Aiur: immunity to opponents' Event-card depletion --

    @Test
    void anOpponentsEventCardMayNotDepleteTheHoldersOwnArea() {
        ResourceCardId.AreaResourceCardId area = new ResourceCardId.AreaResourceCardId(TARSONIS, 0);
        EventCardId card = eventCardNamed("Refinery Bombardement");
        GameState state = new GameStateBuilder()
                .firstPlayer(RAYNOR)
                .turnOrder(RAYNOR, ALDARIS)
                .player(PlaytestFixtures.minimalPlayer(RAYNOR, Faction.RAYNOR))
                .player(withChosenCard(PlaytestFixtures.minimalPlayer(ALDARIS, Faction.ALDARIS), RICHES_OF_AIUR))
                .planet(TARSONIS, 3)
                .resourceCard(area, ALDARIS)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(card, new EventCardLocation.Revealed(RAYNOR))
                .build();

        DecideOutcome outcome = EventCardDecider.decidePlayEventCard(state, CATALOG,
                new Command.PlayEventCard(RAYNOR, card, new EventCardResolution.DepleteAreasChoice(
                        HashTreePSet.singleton(area))));

        DecideOutcome.Refused refused = assertInstanceOf(DecideOutcome.Refused.class, outcome);
        assertEquals(new Rejection.IllegalEventCardResolution(card, RuleId.REGR_BG_140), refused.rejection());
    }

    private static EventCardId eventCardNamed(String printedName) {
        for (var entry : CATALOG.eventCards().entrySet()) {
            if (entry.getValue().printedName().equals(printedName)) {
                return entry.getKey();
            }
        }
        throw new IllegalStateException("no such Event card in the catalog: " + printedName);
    }

    private static engine.state.Player withChosenCard(engine.state.Player player, LeadershipCardId card) {
        return new engine.state.Player(
                player.id(), player.faction(), player.conquestPoints(), player.workerPool(),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), HashTreePSet.singleton(card), HashTreePSet.singleton(card),
                player.specialOrderPool());
    }

    private static engine.state.Player withWorkers(engine.state.Player player, int available) {
        return new engine.state.Player(
                player.id(), player.faction(), player.conquestPoints(),
                new WorkerPool(available, player.workerPool().unavailable(), player.workerPool().working()),
                player.buildingLevels(), player.moduleCounts(), player.combatCardDrawPile(), player.hand(),
                player.discardPile(), player.technologyDeck(), player.playAreaTechnologies(), player.eliminated(),
                player.resourceTokens(), player.chosenLeadershipCards(), player.leadershipCardsInPlayArea(),
                player.specialOrderPool());
    }
}
