package engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import engine.catalog.Catalog;
import engine.catalog.CatalogFixtures;
import engine.catalog.Faction;
import engine.catalog.ResourceType;
import engine.catalog.Stage;
import engine.command.Command;
import engine.query.LeadershipCardOfferingQuery;
import engine.rules.RuleId;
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
import engine.state.SetupStep;
import engine.state.UnitId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.pcollections.HashTreePSet;
import org.pcollections.TreePVector;

/**
 * ({@link RuleId#LEAD_BW_020}) {@code legalCommands} offers every Leadership card a player may
 * choose, including those that need a {@code LeadershipCardResolution} to be accepted at all.
 */
class LeadershipCardLegalCommandsTest {

    private static final Catalog CATALOG = CatalogFixtures.m1Stub();
    private static final PlayerId CHOOSER = new PlayerId("chooser");
    private static final PlanetId ABADDON = new PlanetId("abaddon");
    private static final LeadershipCardId STORAGE_FACILITIES = CATALOG.leadershipCards().entrySet().stream()
            .filter(entry -> entry.getValue().printedName().equals("Storage Facilities"))
            .map(Map.Entry::getKey)
            .findFirst().orElseThrow();

    private final Engine engine = new EngineImpl(CATALOG);

    static Stream<Arguments> everyRoster() {
        return Stream.of(Faction.values())
                .flatMap(faction -> Stream.of(Stage.values()).map(stage -> Arguments.of(faction, stage)));
    }

    /** The chooser has the most units on a planet, so Subtle Influence has a planet to name too. */
    @ParameterizedTest
    @MethodSource("everyRoster")
    void everyChoosableCardOfTheRosterIsOffered(Faction faction, Stage stage) {
        Set<LeadershipCardId> choosable = CATALOG.leadershipCards().entrySet().stream()
                .filter(entry -> entry.getValue().faction() == faction && entry.getKey().stage() == stage)
                .filter(entry -> LeadershipCardOfferingQuery.isOffered(entry.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());

        Set<LeadershipCardId> offered = offeredChoices(rosterFor(faction, stage)).stream()
                .map(Command.ChooseLeadershipCard::card)
                .collect(Collectors.toSet());

        assertEquals(choosable, offered);
    }

    @Test
    void storageFacilitiesIsOfferedOncePerSplitOfItsGameStartTokens() {
        List<Map<ResourceType, Integer>> splits = storageFacilitiesChoices(rosterFor(Faction.RAYNOR, Stage.I)).stream()
                .map(LeadershipCardLegalCommandsTest::tokensOf)
                .toList();

        assertEquals(List.of(
                Map.of(ResourceType.MINERAL, 3),
                Map.of(ResourceType.MINERAL, 2, ResourceType.GAS, 1),
                Map.of(ResourceType.MINERAL, 1, ResourceType.GAS, 2),
                Map.of(ResourceType.GAS, 3)), splits);
    }

    /** {@link RuleId#RES_BW_105}: choosing an offered split really pays out those tokens. */
    @Test
    void everyOfferedSplitGrantsExactlyItsTokens() {
        GameState state = rosterFor(Faction.RAYNOR, Stage.I);
        for (Command.ChooseLeadershipCard command : storageFacilitiesChoices(state)) {
            var reduced = assertInstanceOf(ReduceResult.Reduced.class, engine.reduce(state, command));
            var player = reduced.state().players().get(CHOOSER);
            for (ResourceType type : ResourceType.values()) {
                assertEquals(tokensOf(command).getOrDefault(type, 0),
                        player.resourceTokens().getOrDefault(type, 0), command + " " + type);
            }
        }
    }

    private List<Command.ChooseLeadershipCard> storageFacilitiesChoices(GameState state) {
        return offeredChoices(state).stream().filter(c -> c.card().equals(STORAGE_FACILITIES)).toList();
    }

    private List<Command.ChooseLeadershipCard> offeredChoices(GameState state) {
        return engine.legalCommands(state, CHOOSER).stream()
                .filter(Command.ChooseLeadershipCard.class::isInstance)
                .map(Command.ChooseLeadershipCard.class::cast)
                .toList();
    }

    private static Map<ResourceType, Integer> tokensOf(Command.ChooseLeadershipCard command) {
        return ((LeadershipCardResolution.GrantsResourceTokensChoice) command.resolution().orElseThrow()).tokens();
    }

    private static GameState rosterFor(Faction faction, Stage stage) {
        PlayerId other = new PlayerId("other");
        Optional<PendingLeadershipChoice> pending =
                Optional.of(new PendingLeadershipChoice(stage, HashTreePSet.singleton(CHOOSER)));
        Frame frame = stage == Stage.I
                ? new Frame.SetupFrame(SetupStep.CHOOSE_STAGE_I_LEADERSHIP_CARDS, Optional.empty(),
                        TreePVector.empty(), pending)
                : new Frame.RegroupingFrame(RegroupingStep.CHOOSE_LEADERSHIP_CARDS, HashTreePSet.empty(),
                        HashTreePSet.empty(), pending);
        return new GameStateBuilder()
                .broodWar(true)
                .firstPlayer(CHOOSER)
                .turnOrder(CHOOSER, other)
                .player(PlaytestFixtures.minimalPlayer(CHOOSER, faction))
                .player(PlaytestFixtures.minimalPlayer(
                        other, faction == Faction.ALDARIS ? Faction.TASSADAR : Faction.ALDARIS))
                .planet(ABADDON, 2)
                .unit(new UnitId(CHOOSER, CatalogFixtures.ZERG_ZERGLING, 0), ABADDON, 0)
                .stack(frame)
                .build();
    }
}
