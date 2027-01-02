package engine.playout;

import static org.junit.jupiter.api.Assertions.assertTrue;

import engine.Engine;
import engine.EngineImpl;
import engine.catalog.CatalogFixtures;
import engine.state.Ruleset;
import engine.state.Variant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.pcollections.HashTreePSet;

/**
 * {@link RandomPlayoutTest}'s whole-game check for every {@code VAR-*} option and for the
 * combinations whose rules meet ({@code VAR-BG-040}, {@code VAR-BW-185}'s "if combined
 * with No Leadership Cards"). A game only elimination can end may outlast {@link #STEP_CAP} at
 * random; every command up to there still has to be offered, accepted and leave somebody able to act.
 */
class VariantPlayoutTest {

    private static final Engine ENGINE = new EngineImpl(CatalogFixtures.m1Stub());

    private static final int STEP_CAP = 2_500;

    private record Config(int players, boolean broodWar, Set<Variant> variants, int seeds) {
    }

    private static final List<Config> GATED = List.of(
            new Config(3, false, Set.of(Variant.GALACTIC_CONQUEST), 4),
            new Config(2, true, Set.of(Variant.GALACTIC_CONQUEST), 6),
            new Config(4, false, Set.of(Variant.TEAM_PLAY), 5),
            new Config(6, true, Set.of(Variant.TEAM_PLAY), 3),
            new Config(4, true, Set.of(Variant.TEAM_PLAY, Variant.GALACTIC_CONQUEST), 2),
            new Config(4, true, Set.of(Variant.TEAM_PLAY, Variant.TEAMS_CHOOSE_FACTIONS), 2),
            new Config(3, true, Set.of(Variant.RANDOMIZED_FACTIONS, Variant.MORE_STARTING_PLANET_TOKENS), 6),
            new Config(2, true, Set.of(Variant.DISPOSABLE_SPECIAL_ORDERS), 10),
            new Config(3, true, Set.of(Variant.LARGER_GALAXY), 4),
            new Config(2, true, Set.of(Variant.NO_LEADERSHIP_CARDS), 8),
            new Config(4, true, Set.of(Variant.RANDOMIZED_FACTIONS, Variant.DISPOSABLE_SPECIAL_ORDERS,
                    Variant.LARGER_GALAXY, Variant.NO_LEADERSHIP_CARDS, Variant.TEAM_PLAY), 2),
            new Config(2, true, Set.of(Variant.SURVIVAL), 12),
            new Config(4, true, Set.of(Variant.SURVIVAL), 5),
            new Config(4, true, Set.of(Variant.SURVIVAL, Variant.TEAM_PLAY), 3),
            new Config(3, true, Set.of(Variant.SURVIVAL, Variant.FASTER_SURVIVAL), 6));

    @TestFactory
    Stream<DynamicTest> everyOptionPlaysWithoutAnEngineDefect() {
        return GATED.stream().map(config -> DynamicTest.dynamicTest(
                config.players() + " players, " + (config.broodWar() ? "Brood War" : "base game") + ", "
                        + config.variants() + ", seeds 1-" + config.seeds(),
                () -> {
                    Ruleset ruleset = new Ruleset(config.broodWar(), HashTreePSet.from(config.variants()));
                    boolean endsOnlyByElimination = config.variants().contains(Variant.GALACTIC_CONQUEST)
                            || config.variants().contains(Variant.SURVIVAL);
                    List<String> defects = new ArrayList<>();
                    for (long seed = 1; seed <= config.seeds(); seed++) {
                        RandomPlayout.Result result = RandomPlayout.play(ENGINE, config.players(), ruleset, seed,
                                endsOnlyByElimination ? STEP_CAP : RandomPlayout.STEP_CAP);
                        boolean stillGoing = endsOnlyByElimination
                                && result.outcome() == RandomPlayout.Outcome.STEP_CAP;
                        if (result.defect() && !stillGoing) {
                            defects.add(result.describe());
                        }
                    }
                    assertTrue(defects.isEmpty(), () -> defects.size() + " of " + config.seeds()
                            + " games hit an engine defect:\n" + String.join("\n", defects));
                }));
    }
}
