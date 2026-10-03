package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.EngineImpl;
import engine.catalog.CardDef;
import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.EventCardEffect;
import engine.catalog.Faction;
import engine.catalog.Stage;
import engine.command.Command;
import engine.command.EventCardResolution;
import engine.command.Rejection;
import engine.event.Event;
import engine.query.HeroRetaliationQuery;
import engine.query.LeadershipChoiceQuery;
import engine.reduce.applier.Applier;
import engine.reduce.decider.Decider.DecideOutcome;
import engine.rules.RuleId;
import engine.state.BaseId;
import engine.state.CardId;
import engine.state.ConquestPointTokenId;
import engine.state.EventCardId;
import engine.state.EventCardLocation;
import engine.state.Frame;
import engine.state.GameState;
import engine.state.GameStateBuilder;
import engine.state.InstallationId;
import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.Player;
import engine.state.PlayerId;
import engine.state.PlaytestFixtures;
import engine.state.RegroupingStep;
import engine.state.UnitId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;
import org.pcollections.TreePVector;

/**
 * (Inspiring Leadership, BW11) {@code EventCardEffect.ExecutesUnusedStageIILeadershipCard}: "Immediately
 * select and execute one of your unused Stage II Leadership cards" — played at the Regrouping
 * Phase's Play Event Cards step ({@code RuleId.REGR_BG_140}), it records the card as the holder's
 * own ({@code RuleId.LEAD_BW_050}) and resolves it through {@code LeadershipDecider}'s own Stage II
 * resolution, with every board placement committed up front on the resolution.
 */
class InspiringLeadershipTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final EventCardId INSPIRING_LEADERSHIP = CATALOG.eventCards().entrySet().stream()
            .filter(e -> e.getValue().printedName().equals("Inspiring Leadership"))
            .map(Map.Entry::getKey)
            .findFirst().orElseThrow();

    private static final PlayerId P1 = new PlayerId("p1");
    private static final PlayerId P2 = new PlayerId("p2");

    // Abaddon: area 0 prints 0 conquest points, area 1 prints 1. Bhekar Ro: all three print 0.
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final PlanetId BHEKAR_RO = new PlanetId("bhekar_ro");

    private static final LeadershipCardId CEREBRATE_DOGGATH = stageII(Faction.OVERMIND, "Cerebrate Doggath");
    private static final LeadershipCardId TORRASQUE = stageII(Faction.OVERMIND, "Torrasque");
    private static final LeadershipCardId SARAH_KERRIGAN = stageII(Faction.KERRIGAN, "Sarah Kerrigan");
    private static final LeadershipCardId HASTEN_THE_END = stageII(Faction.KERRIGAN, "Hasten The End");
    private static final LeadershipCardId JIM_RAYNOR = stageII(Faction.RAYNOR, "Jim Raynor");
    private static final LeadershipCardId MAKE_DO_WITH_LITTLE = stageII(Faction.RAYNOR, "Make Do With Little");
    private static final LeadershipCardId THE_NORAD_II = stageII(Faction.MENGSK, "The Norad II");
    private static final LeadershipCardId TACTICAL_MASTERY = stageII(Faction.MENGSK, "Tactical Mastery");
    private static final LeadershipCardId ZERATUL = stageII(Faction.TASSADAR, "Zeratul");
    private static final LeadershipCardId GANTRITHOR = stageII(Faction.TASSADAR, "Gantrithor");

    @Test
    void inspiringLeadershipCarriesItsEffect() {
        assertEquals(List.of(new EventCardEffect.ExecutesUnusedStageIILeadershipCard()),
                CATALOG.eventCards().get(INSPIRING_LEADERSHIP).effects());
        assertEquals(Stage.III, CATALOG.eventCards().get(INSPIRING_LEADERSHIP).stage());
    }

    // -- a card with no placement --

    @Test
    void anUnusedPlayAreaCardJoinsTheHoldersChosenCardsAndPlayArea() {
        GameState state = playingEventCards(player(P1, Faction.RAYNOR, JIM_RAYNOR)).build();

        DecideOutcome.Decided decided = decided(state, execute(MAKE_DO_WITH_LITTLE));

        assertEquals(new Event.EventCardExecuted(P1, INSPIRING_LEADERSHIP, new EventCardLocation.Discarded()),
                decided.events().get(0));
        assertEquals(new Event.UnusedLeadershipCardExecuted(P1, INSPIRING_LEADERSHIP, MAKE_DO_WITH_LITTLE, true),
                decided.events().get(1));
        GameState next = Applier.applyAll(state, decided.events());
        Player p1 = next.players().get(P1);
        assertEquals(HashTreePSet.from(List.of(JIM_RAYNOR, MAKE_DO_WITH_LITTLE)), p1.chosenLeadershipCards());
        assertTrue(p1.leadershipCardsInPlayArea().contains(MAKE_DO_WITH_LITTLE));
        assertTrue(LeadershipChoiceQuery.hasMakeDoWithLittle(next, CATALOG, P1));
    }

    @Test
    void hastenTheEndDrawsCardsThatWaitForTheNextPlayEventCardsStep() {
        EventCardId[] deck = CATALOG.eventCards().keySet().stream()
                .filter(id -> !id.equals(INSPIRING_LEADERSHIP))
                .sorted(Comparator.comparingInt(EventCardId::index))
                .limit(5)
                .toArray(EventCardId[]::new);
        GameState state = playingEventCards(player(P1, Faction.KERRIGAN, SARAH_KERRIGAN)).eventDeck(deck).build();

        DecideOutcome.Decided decided = decided(state, execute(HASTEN_THE_END));

        assertEquals(List.of(
                new Event.UnusedLeadershipCardExecuted(P1, INSPIRING_LEADERSHIP, HASTEN_THE_END, false),
                new Event.EventCardDrawn(P1, deck[0]), new Event.EventCardDrawn(P1, deck[1]),
                new Event.EventCardDrawn(P1, deck[2]), new Event.EventCardDrawn(P1, deck[3])),
                decided.events().subList(1, decided.events().size()));
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(new EventCardLocation.DrawnUnread(P1), next.eventCards().get(deck[0]).location());
        assertFalse(next.players().get(P1).leadershipCardsInPlayArea().contains(HASTEN_THE_END));
    }

    // -- refusals --

    @Test
    void theChosenCardAnotherFactionsCardAndANonStageIICardAreRefused() {
        GameState state = playingEventCards(player(P1, Faction.RAYNOR, JIM_RAYNOR)).build();

        assertEquals(new Rejection.WrongLeadershipCardFactionOrStage(P1, JIM_RAYNOR, RuleId.LEAD_BW_010),
                refusal(state, execute(JIM_RAYNOR, placement(BHEKAR_RO, 0))));
        assertEquals(new Rejection.WrongLeadershipCardFactionOrStage(P1, TACTICAL_MASTERY, RuleId.LEAD_BW_010),
                refusal(state, execute(TACTICAL_MASTERY)));
        LeadershipCardId stageIII = new LeadershipCardId(Faction.RAYNOR, Stage.III, 0);
        assertEquals(new Rejection.WrongLeadershipCardFactionOrStage(P1, stageIII, RuleId.LEAD_BW_010),
                refusal(state, execute(stageIII)));
    }

    @Test
    void aMissingResolutionOrAnUnwantedPlacementIsRefused() {
        GameState state = playingEventCards(player(P1, Faction.RAYNOR, JIM_RAYNOR)).build();
        Rejection illegal = new Rejection.IllegalEventCardResolution(INSPIRING_LEADERSHIP, RuleId.REGR_BG_140);

        assertEquals(illegal, refusal(state, new Command.PlayEventCard(P1, INSPIRING_LEADERSHIP)));
        assertEquals(illegal, refusal(state, execute(MAKE_DO_WITH_LITTLE, placement(BHEKAR_RO, 0))));
    }

    // -- heroes --

    @Test
    void aSecondHeroIsPlacedFromTheResolutionAndKeepsItsOwnCardsAbilities() {
        UnitId zeratul = new UnitId(P1, CatalogFixtures.PROTOSS_DARK_TEMPLAR, 0);
        GameState state = playingEventCards(player(P1, Faction.TASSADAR, ZERATUL))
                .heroUnit(zeratul, BHEKAR_RO, 0, ZERATUL)
                .build();

        DecideOutcome.Decided decided = decided(state, execute(GANTRITHOR, placement(BHEKAR_RO, 0)));

        UnitId gantrithor = new UnitId(P1, CatalogFixtures.PROTOSS_CARRIER, 0);
        assertEquals(List.of(
                new Event.UnusedLeadershipCardExecuted(P1, INSPIRING_LEADERSHIP, GANTRITHOR, true),
                new Event.HeroPlacementPending(P1, GANTRITHOR),
                new Event.HeroPlaced(P1, gantrithor, GANTRITHOR, BHEKAR_RO, 0, Optional.empty())),
                decided.events().subList(1, decided.events().size()));
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(Optional.of(GANTRITHOR), next.units().get(gantrithor).heroFrom());
        Frame.RegroupingFrame frame = (Frame.RegroupingFrame) next.flow().stack().get(0);
        assertTrue(frame.pendingHeroPlacements().isEmpty());
        // Each hero's own card decides its abilities: Gantrithor retaliates when destroyed, Zeratul doesn't.
        assertTrue(HeroRetaliationQuery.retaliationTriggerEvent(next, CATALOG, gantrithor).isPresent());
        assertTrue(HeroRetaliationQuery.retaliationTriggerEvent(next, CATALOG, zeratul).isEmpty());
    }

    @Test
    void aHeroWithNowhereToGoIsSpentAndTakesNoPlacement() {
        GameState state = playingEventCards(player(P1, Faction.TASSADAR, ZERATUL)).build();

        DecideOutcome.Decided decided = decided(state, execute(GANTRITHOR));

        assertEquals(new Event.HeroPlacementImpossible(P1, GANTRITHOR), decided.events().get(2));
        assertEquals(new Rejection.IllegalEventCardResolution(INSPIRING_LEADERSHIP, RuleId.REGR_BG_140),
                refusal(state, execute(GANTRITHOR, placement(BHEKAR_RO, 0))));
    }

    @Test
    void anIllegalHeroPlacementIsRefusedWithPlaceHerosOwnRejection() {
        GameState state = playingEventCards(player(P1, Faction.TASSADAR, ZERATUL))
                .unit(new UnitId(P1, CatalogFixtures.PROTOSS_ZEALOT, 0), BHEKAR_RO, 0)
                .unit(new UnitId(P2, CatalogFixtures.TERRAN_MARINE, 0), BHEKAR_RO, 1)
                .build();

        assertEquals(new Rejection.AreaNotFriendly(BHEKAR_RO, 1, RuleId.HERO_BW_020),
                refusal(state, execute(GANTRITHOR, placement(BHEKAR_RO, 1))));
        assertEquals(new Rejection.IllegalEventCardResolution(INSPIRING_LEADERSHIP, RuleId.REGR_BG_140),
                refusal(state, execute(GANTRITHOR)));
    }

    @Test
    void kerrigansFreeResearchFollowsHerPlacementAndFindsHerCard() {
        List<CardId> psionicStorm = CATALOG.factionCardPool().get(Faction.KERRIGAN).stream()
                .filter(id -> CATALOG.cards().get(id) instanceof CardDef.TechnologyCard tech
                        && tech.techName().equals("Psionic Storm and Cloaking"))
                .toList();
        Player kerrigan = withTechnologyDeck(player(P1, Faction.KERRIGAN, HASTEN_THE_END), HashTreePSet.from(psionicStorm));
        GameState state = playingEventCards(kerrigan)
                .unit(new UnitId(P1, CatalogFixtures.ZERG_ZERGLING, 0), BHEKAR_RO, 0)
                .build();

        DecideOutcome.Decided decided = decided(state, execute(SARAH_KERRIGAN, placement(BHEKAR_RO, 0)));
        assertEquals(new Event.FreeHeroResearchPending(P1, SARAH_KERRIGAN), decided.events().getLast());

        GameState next = Applier.applyAll(state, decided.events());
        DecideOutcome.Decided research = assertInstanceOf(DecideOutcome.Decided.class,
                Decider.decide(next, CATALOG, new Command.ResearchFreeHeroTechnology(P1)));
        Event.TechnologyGrantedByHeroGain granted =
                assertInstanceOf(Event.TechnologyGrantedByHeroGain.class, research.events().get(0));
        assertEquals(SARAH_KERRIGAN, granted.card());
    }

    @Test
    void anExecutedTorrasqueRespawnsFromItsOwnCardBesideTheChosenOne() {
        GameState state = playingEventCards(player(P1, Faction.OVERMIND, CEREBRATE_DOGGATH, TORRASQUE))
                .base(new BaseId(P1, 0), BHEKAR_RO, 0)
                .build();

        assertEquals(List.of(P1), LeadershipChoiceQuery.pendingHeroRespawnRoster(state, CATALOG));
        assertEquals(Optional.of(TORRASQUE), LeadershipChoiceQuery.heroCardWhere(state, CATALOG, P1, grant -> true));
    }

    // -- Cerebrate Doggath's token --

    @Test
    void cerebrateDoggathsTokenIsPlacedFromTheResolutionAndGrantsTheFreeOrder() {
        GameState state = playingEventCards(player(P1, Faction.OVERMIND, TORRASQUE))
                .base(new BaseId(P1, 0), BHEKAR_RO, 0)
                .unit(new UnitId(P1, CatalogFixtures.ZERG_ZERGLING, 0), BHEKAR_RO, 1)
                .build();

        DecideOutcome.Decided decided = decided(state, execute(CEREBRATE_DOGGATH, placement(BHEKAR_RO, 1)));

        assertEquals(List.of(
                new Event.UnusedLeadershipCardExecuted(P1, INSPIRING_LEADERSHIP, CEREBRATE_DOGGATH, true),
                new Event.InstallationDecisionPending(P1, CatalogFixtures.CEREBRATE_TOKEN),
                new Event.InstallationPlaced(P1, new InstallationId(P1, CatalogFixtures.CEREBRATE_TOKEN, 0),
                        BHEKAR_RO, 1)),
                decided.events().subList(1, decided.events().size()));
        GameState next = Applier.applyAll(state, decided.events());
        assertTrue(((Frame.RegroupingFrame) next.flow().stack().get(0)).pendingInstallationDecision().isEmpty());
        assertEquals(Optional.of(P1), LeadershipChoiceQuery.cerebrateFreeOrderGrantHolder(next, CATALOG));
    }

    @Test
    void cerebrateDoggathsTokenIntoAnAreaWithABaseIsRefused() {
        GameState state = playingEventCards(player(P1, Faction.OVERMIND, TORRASQUE))
                .base(new BaseId(P1, 0), BHEKAR_RO, 0)
                .unit(new UnitId(P1, CatalogFixtures.ZERG_ZERGLING, 0), BHEKAR_RO, 1)
                .build();

        assertEquals(new Rejection.AreaAlreadyHasBaseOrInstallation(BHEKAR_RO, 0, RuleId.INST_BW_010),
                refusal(state, execute(CEREBRATE_DOGGATH, placement(BHEKAR_RO, 0))));
    }

    // -- Tactical Mastery's tokens --

    @Test
    void tacticalMasterysTokensArePlacedFromTheResolution() {
        GameState state = playingEventCards(player(P1, Faction.MENGSK, THE_NORAD_II)).build();

        DecideOutcome.Decided decided =
                decided(state, execute(TACTICAL_MASTERY, placement(BHEKAR_RO, 0), placement(ABADDON, 0)));

        assertEquals(List.of(
                new Event.UnusedLeadershipCardExecuted(P1, INSPIRING_LEADERSHIP, TACTICAL_MASTERY, true),
                new Event.ConquestPointTokenPlacementPending(P1, TACTICAL_MASTERY, 2),
                new Event.ConquestPointTokenPlaced(P1, new ConquestPointTokenId(P1, 0), BHEKAR_RO, 0),
                new Event.ConquestPointTokenPlaced(P1, new ConquestPointTokenId(P1, 1), ABADDON, 0)),
                decided.events().subList(1, decided.events().size()));
        GameState next = Applier.applyAll(state, decided.events());
        assertEquals(0, LeadershipChoiceQuery.conquestPointTokensOwed(next, CATALOG, P1));
    }

    @Test
    void tacticalMasteryNeedsExactlyTheOwedTokensInDistinctEligibleAreas() {
        GameState state = playingEventCards(player(P1, Faction.MENGSK, THE_NORAD_II)).build();

        assertEquals(new Rejection.IllegalEventCardResolution(INSPIRING_LEADERSHIP, RuleId.REGR_BG_140),
                refusal(state, execute(TACTICAL_MASTERY, placement(BHEKAR_RO, 0))));
        assertEquals(new Rejection.IllegalConquestPointTokenArea(BHEKAR_RO, 0, RuleId.REGR_BG_110),
                refusal(state, execute(TACTICAL_MASTERY, placement(BHEKAR_RO, 0), placement(BHEKAR_RO, 0))));
        assertEquals(new Rejection.IllegalConquestPointTokenArea(ABADDON, 1, RuleId.REGR_BG_110),
                refusal(state, execute(TACTICAL_MASTERY, placement(BHEKAR_RO, 0), placement(ABADDON, 1))));
    }

    // -- legalCommands --

    @Test
    void legalCommandsOfferEveryUnusedCardWithItsPlacementsAndEveryOneIsAccepted() {
        GameState state = playingEventCards(player(P1, Faction.TASSADAR, ZERATUL))
                .unit(new UnitId(P1, CatalogFixtures.PROTOSS_ZEALOT, 0), BHEKAR_RO, 0)
                .build();

        List<Command.PlayEventCard> offered = new EngineImpl(CATALOG).legalCommands(state, P1).stream()
                .filter(c -> c instanceof Command.PlayEventCard)
                .map(c -> (Command.PlayEventCard) c)
                .toList();

        Set<EventCardResolution> resolutions = offered.stream()
                .map(c -> c.resolutions().get(INSPIRING_LEADERSHIP))
                .collect(Collectors.toSet());
        assertEquals(Set.of(execute(GANTRITHOR, placement(BHEKAR_RO, 0)).resolutions().get(INSPIRING_LEADERSHIP)),
                resolutions);
        for (Command command : offered) {
            assertInstanceOf(DecideOutcome.Decided.class, Decider.decide(state, CATALOG, command));
        }
    }

    @Test
    void legalCommandsOfferTacticalMasterysTokenPairs() {
        GameState state = playingEventCards(player(P1, Faction.MENGSK, THE_NORAD_II)).build();

        long offered = new EngineImpl(CATALOG).legalCommands(state, P1).stream()
                .filter(c -> c instanceof Command.PlayEventCard)
                .count();

        // Abaddon area 0 plus Bhekar Ro's three areas: four eligible areas, six unordered pairs.
        assertEquals(6, offered);
    }

    // -- fixtures --

    /** Two players, Abaddon and Bhekar Ro on the board, Step 8 open with {@code p1} holding Inspiring Leadership. */
    private static GameStateBuilder playingEventCards(Player p1) {
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(P1)
                .turnOrder(P1, P2)
                .player(p1)
                .player(PlaytestFixtures.minimalPlayer(P2, Faction.RAYNOR))
                .planet(ABADDON, 2)
                .planet(BHEKAR_RO, 3)
                .stack(new Frame.RegroupingFrame(RegroupingStep.PLAY_EVENT_CARDS))
                .eventCard(INSPIRING_LEADERSHIP, new EventCardLocation.Revealed(P1));
    }

    private static Command.PlayEventCard execute(
            LeadershipCardId card, EventCardResolution.ExecuteLeadershipCardChoice.Placement... placements) {
        return new Command.PlayEventCard(P1, INSPIRING_LEADERSHIP,
                new EventCardResolution.ExecuteLeadershipCardChoice(card, TreePVector.from(List.of(placements))));
    }

    private static EventCardResolution.ExecuteLeadershipCardChoice.Placement placement(PlanetId planet, int areaIndex) {
        return new EventCardResolution.ExecuteLeadershipCardChoice.Placement(planet, areaIndex, Optional.empty());
    }

    /** {@code EventCardDecider} directly, so the events stop where the card does (no Step 9 cascade). */
    private static DecideOutcome.Decided decided(GameState state, Command.PlayEventCard command) {
        return assertInstanceOf(DecideOutcome.Decided.class, EventCardDecider.decidePlayEventCard(state, CATALOG, command));
    }

    private static Rejection refusal(GameState state, Command command) {
        return assertInstanceOf(DecideOutcome.Refused.class, Decider.decide(state, CATALOG, command)).rejection();
    }

    /** {@code id} playing {@code faction}, having chosen {@code chosen} (each kept in play if its card says so). */
    private static Player player(PlayerId id, Faction faction, LeadershipCardId... chosen) {
        Player base = PlaytestFixtures.minimalPlayer(id, faction);
        PSet<LeadershipCardId> cards = HashTreePSet.from(List.of(chosen));
        PSet<LeadershipCardId> playArea = HashTreePSet.from(cards.stream()
                .filter(card -> CATALOG.leadershipCards().get(card).keepInPlayArea())
                .toList());
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(),
                base.technologyDeck(), base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(),
                cards, playArea, base.specialOrderPool());
    }

    private static Player withTechnologyDeck(Player base, PSet<CardId> technologyDeck) {
        return new Player(
                base.id(), base.faction(), base.conquestPoints(), base.workerPool(), base.buildingLevels(),
                base.moduleCounts(), base.combatCardDrawPile(), base.hand(), base.discardPile(), technologyDeck,
                base.playAreaTechnologies(), base.eliminated(), base.resourceTokens(),
                base.chosenLeadershipCards(), base.leadershipCardsInPlayArea(), base.specialOrderPool());
    }

    private static LeadershipCardId stageII(Faction faction, String name) {
        return CATALOG.leadershipCards().entrySet().stream()
                .filter(e -> e.getKey().faction() == faction && e.getKey().stage() == Stage.II)
                .filter(e -> e.getValue().printedName().equals(name))
                .map(Map.Entry::getKey)
                .findFirst().orElseThrow();
    }
}
