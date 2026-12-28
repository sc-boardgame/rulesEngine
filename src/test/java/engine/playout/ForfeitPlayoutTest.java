package engine.playout;

import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.CatalogFixtures;
import engine.state.GameState;
import engine.state.PlayerId;
import engine.state.Ruleset;
import engine.state.Variant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.pcollections.HashTreePSet;

/**
 * {@link RandomPlayoutTest}'s whole-game check for games somebody gives up in ({@code
 * Command.Forfeit}), at a random moment of any phase: the others must always be able to play on.
 */
class ForfeitPlayoutTest {

    private static final Engine ENGINE = new EngineImpl(CatalogFixtures.m1Stub());

    private static final int STEP_CAP = 2_500;

    private record Config(int players, boolean broodWar, Set<Variant> variants, int seeds) {
    }

    private static final List<Config> GATED = List.of(
            new Config(2, true, Set.of(), 10),
            new Config(3, false, Set.of(), 25),
            new Config(3, true, Set.of(), 40),
            new Config(4, true, Set.of(), 15),
            new Config(4, true, Set.of(Variant.TEAM_PLAY), 10),
            new Config(3, true, Set.of(Variant.SURVIVAL), 10),
            new Config(4, true, Set.of(Variant.QUEST_FOR_URAJ_AND_KHALIS), 5),
            new Config(4, true, Set.of(Variant.EYE_OF_THE_STORM), 5),
            new Config(2, true, Set.of(Variant.DESPERATE_ALLIANCE), 3),
            new Config(3, true, Set.of(Variant.TRUMP_CARD), 10));

    @TestFactory
    Stream<DynamicTest> theOthersPlayOnWhenSomebodyGivesUp() {
        return GATED.stream().map(config -> DynamicTest.dynamicTest(
                config.players() + " players, " + (config.broodWar() ? "Brood War" : "base game") + ", "
                        + config.variants() + ", seeds 1-" + config.seeds(),
                () -> {
                    Ruleset ruleset = new Ruleset(config.broodWar(), HashTreePSet.from(config.variants()));
                    List<String> defects = new ArrayList<>();
                    for (long seed = 1; seed <= config.seeds(); seed++) {
                        // Setup takes some 50 commands and a round some 100: early, so that most games get there.
                        int at = new Random(seed).nextInt(400);
                        RandomPlayout.Result result = RandomPlayout.play(ENGINE, config.players(), ruleset, seed,
                                STEP_CAP, Set.of(at), 0);
                        boolean stillGoing = result.outcome() == RandomPlayout.Outcome.STEP_CAP;
                        if ((result.defect() && !stillGoing) || (stillGoing && lingers(result.lastState()))) {
                            defects.add("gave up after " + at + ": " + result.describe());
                        }
                    }
                    assertTrue(defects.isEmpty(), () -> defects.size() + " of " + config.seeds()
                            + " games hit an engine defect:\n" + String.join("\n", defects));
                }));
    }

    /** Whether somebody gave up long ago and is still not eliminated. */
    private static boolean lingers(GameState state) {
        for (PlayerId player : state.forfeited()) {
            if (!state.players().get(player).eliminated()) {
                return true;
            }
        }
        return false;
    }
}
