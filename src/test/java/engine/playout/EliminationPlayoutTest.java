package engine.playout;

import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.CatalogFixtures;
import engine.state.Ruleset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.pcollections.HashTreePSet;

/**
 * {@link RandomPlayoutTest}'s whole-game check for games in which players keep destroying what they
 * own, so that many are eliminated while the others play on: nobody may wait for them ({@code
 * WIN-BG-100}). Plain random games eliminate somebody too rarely to find such a wait.
 */
class EliminationPlayoutTest {

    private static final Engine ENGINE = new EngineImpl(CatalogFixtures.m1Stub());

    private record Config(int players, boolean broodWar, long firstSeed, int seeds, double selfDestruction) {
    }

    // Before the fix, the single seeds reached two hangs (a Leadership card's free units owed by an
    // eliminated player) and an eliminated player asked for Recharge and for his Torrasque.
    private static final List<Config> GATED = List.of(
            new Config(3, false, 1, 15, 0.05),
            new Config(3, true, 1, 30, 0.05),
            new Config(4, true, 1, 15, 0.05),
            new Config(3, true, 390, 1, 0.03),
            new Config(3, true, 986, 1, 0.03),
            new Config(3, true, 605, 1, 0.03),
            new Config(3, true, 1308, 1, 0.03));

    @TestFactory
    Stream<DynamicTest> nobodyWaitsForAnEliminatedPlayer() {
        return GATED.stream().map(config -> DynamicTest.dynamicTest(
                config.players() + " players, " + (config.broodWar() ? "Brood War" : "base game")
                        + ", " + config.seeds() + " seeds from " + config.firstSeed(),
                () -> {
                    Ruleset ruleset = new Ruleset(config.broodWar(), HashTreePSet.empty());
                    List<String> defects = new ArrayList<>();
                    for (long seed = config.firstSeed(); seed < config.firstSeed() + config.seeds(); seed++) {
                        RandomPlayout.Result result = RandomPlayout.play(ENGINE, config.players(), ruleset, seed,
                                RandomPlayout.STEP_CAP, Set.of(), config.selfDestruction());
                        if (result.defect()) {
                            defects.add(result.describe());
                        }
                    }
                    assertTrue(defects.isEmpty(), () -> defects.size() + " of " + config.seeds()
                            + " games hit an engine defect:\n" + String.join("\n", defects));
                }));
    }
}
