package engine.playout;

import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.CatalogFixtures;
import engine.state.Ruleset;
import engine.state.Variant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.pcollections.HashTreePSet;

/** {@link RandomPlayoutTest}'s whole-game check for every scenario ({@code SCEN-BW-*}). */
class ScenarioPlayoutTest {

    private static final Engine ENGINE = new EngineImpl(CatalogFixtures.m1Stub());

    private record Config(Variant scenario, int players, int seeds) {
    }

    private static final List<Config> GATED = List.of(
            new Config(Variant.QUEST_FOR_URAJ_AND_KHALIS, 4, 2),
            new Config(Variant.EYE_OF_THE_STORM, 3, 1),
            new Config(Variant.EYE_OF_THE_STORM, 4, 1),
            new Config(Variant.EYE_OF_THE_STORM, 5, 1),
            new Config(Variant.EYE_OF_THE_STORM, 6, 1),
            new Config(Variant.DESPERATE_ALLIANCE, 2, 8),
            new Config(Variant.TRUMP_CARD, 3, 8));

    @TestFactory
    Stream<DynamicTest> everyScenarioPlaysWithoutAnEngineDefect() {
        return GATED.stream().map(config -> DynamicTest.dynamicTest(
                config.scenario() + ", " + config.players() + " players, seeds 1-" + config.seeds(),
                () -> {
                    Ruleset ruleset = new Ruleset(true, HashTreePSet.singleton(config.scenario()));
                    List<String> defects = new ArrayList<>();
                    for (long seed = 1; seed <= config.seeds(); seed++) {
                        RandomPlayout.Result result =
                                RandomPlayout.play(ENGINE, config.players(), ruleset, seed, RandomPlayout.STEP_CAP);
                        if (result.defect()) {
                            defects.add(result.describe());
                        }
                    }
                    assertTrue(defects.isEmpty(), () -> String.join("\n", defects));
                }));
    }
}
