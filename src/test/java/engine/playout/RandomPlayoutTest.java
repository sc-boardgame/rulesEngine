package engine.playout;

import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.CatalogFixtures;
import engine.state.Ruleset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.pcollections.HashTreePSet;

/**
 * Whole games played from {@code legalCommands} alone, on fixed seeds ({@link RandomPlayout}). The
 * layered-test convention's property layer (docs/implementation-plan.md §2: "every offered command
 * is accepted") checked end to end: across every phase a real game reaches, every command offered
 * is accepted, nothing throws, some seat can always act until the game is over, and every game
 * ends.
 *
 * <p>A failure names the seed, the player count and the ruleset, which replay the game exactly;
 * {@link RandomPlayout.Result#describe} also prints the last commands played. Fix the engine, never
 * the seed list: a seed that fails after an unrelated change has found a real position.
 *
 * <p>The seeds are kept few so {@code verify} stays fast; the ai repository's nightly arena soak
 * plays hundreds of games a night.
 */
class RandomPlayoutTest {

    private static final Engine ENGINE = new EngineImpl(CatalogFixtures.m1Stub());

    private record Config(int players, boolean broodWar, int seeds) {
    }

    private static final List<Config> GATED = List.of(
            new Config(2, false, 30),
            new Config(2, true, 30),
            new Config(3, false, 15),
            new Config(3, true, 15),
            new Config(4, false, 5),
            new Config(4, true, 5));

    @TestFactory
    Stream<DynamicTest> randomPlayoutsReachTheEndWithoutAnEngineDefect() {
        return GATED.stream().map(config -> DynamicTest.dynamicTest(
                config.players() + " players, " + (config.broodWar() ? "Brood War" : "base game")
                        + ", seeds 1-" + config.seeds(),
                () -> {
                    Ruleset ruleset = new Ruleset(config.broodWar(), HashTreePSet.empty());
                    List<String> defects = new ArrayList<>();
                    for (long seed = 1; seed <= config.seeds(); seed++) {
                        RandomPlayout.Result result = RandomPlayout.play(ENGINE, config.players(), ruleset, seed);
                        if (result.defect()) {
                            defects.add(result.describe());
                        }
                    }
                    assertTrue(defects.isEmpty(), () -> defects.size() + " of " + config.seeds()
                            + " games hit an engine defect:\n" + String.join("\n", defects));
                }));
    }
}
