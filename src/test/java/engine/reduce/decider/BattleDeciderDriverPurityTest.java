package engine.reduce.decider;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * M9.8's own driver-purity check — {@code docs/implementation-plan.md}'s original M9 exit
 * criterion: "the 9-step driver contains no keyword-specific {@code if}s." The methods that decide
 * which {@code engine.state.BattleStep} comes next (the {@code Event.BattleStepAdvanced} emitters)
 * switch only on the current step, {@code engine.state.BattleSide}, and derived facts already
 * computed by {@code engine.query.BattleQuery} (e.g. {@code arrangementComplete}, {@code
 * classify}'s own {@code BattleOutcome}) — never on which {@code engine.catalog.Ability} a
 * skirmish's own cards happen to carry. This is asserted directly against the committed source
 * rather than left to be inferred from the surrounding tests passing, per {@code
 * docs/plans/m9-combat-cards-keywords-plan.md}'s own M9.8 bullet.
 *
 * <p>{@link #DRIVER_METHODS} names every step-sequencing site — every method containing a call to
 * {@code Event.BattleStepAdvanced}, traced by hand against {@code grep -n "BattleStepAdvanced("} —
 * keyed by its exact signature prefix (not just its bare name) so the lookup below can never
 * accidentally land on a call site instead of the definition itself (several of these methods are
 * called before they're defined, textually), and naming which of the five Battle decider files
 * (post the Battle-decider split into {@code BattleDecider}/{@code BattleAbilityDecider}/{@code
 * SkirmishArrangementDecider}/{@code SkirmishResolutionDecider}/{@code BattleOutcomeDecider}) it
 * now lives in. A new step-transition site must be added here too, or this test stops actually
 * covering it.
 */
class BattleDeciderDriverPurityTest {

    private static final Path DECIDER_DIR = Path.of("src/main/java/engine/reduce/decider");

    /** A driver method's source file (bare name within {@link #DECIDER_DIR}) and exact signature prefix. */
    private record DriverMethod(String file, String signaturePrefix) {
    }

    private static final Map<String, DriverMethod> DRIVER_METHODS = new LinkedHashMap<>();

    static {
        DRIVER_METHODS.put("battleInitEvents",
                new DriverMethod("BattleDecider.java", "static List<Event> battleInitEvents("));
        DRIVER_METHODS.put("closeStartOfBattleTurn",
                new DriverMethod("BattleAbilityDecider.java", "static List<Event> closeStartOfBattleTurn("));
        DRIVER_METHODS.put("drawCombatCardsForBattle",
                new DriverMethod("BattleDecider.java", "static List<Event> drawCombatCardsForBattle("));
        DRIVER_METHODS.put("autoTransition",
                new DriverMethod("BattleDecider.java", "static List<Event> autoTransition("));
        DRIVER_METHODS.put("autoTransitionSplash",
                new DriverMethod("BattleDecider.java", "static List<Event> autoTransitionSplash("));
        DRIVER_METHODS.put("decideConfirmArrangement",
                new DriverMethod("SkirmishArrangementDecider.java", "static Decider.DecideOutcome decideConfirmArrangement("));
        DRIVER_METHODS.put("decideConfirmSupport",
                new DriverMethod("SkirmishArrangementDecider.java", "static Decider.DecideOutcome decideConfirmSupport("));
        DRIVER_METHODS.put("decideConfirmCardPlacement",
                new DriverMethod("SkirmishArrangementDecider.java", "static Decider.DecideOutcome decideConfirmCardPlacement("));
        DRIVER_METHODS.put("concludeBattleOutcome",
                new DriverMethod("BattleOutcomeDecider.java", "static List<Event> concludeBattleOutcome("));
        DRIVER_METHODS.put("concludeBattle",
                new DriverMethod("BattleOutcomeDecider.java", "static List<Event> concludeBattle("));
        DRIVER_METHODS.put("finalizeBattle",
                new DriverMethod("BattleOutcomeDecider.java", "private static List<Event> finalizeBattle("));
    }

    @Test
    void everyStepSequencingMethodAdvancesOrDelegatesToOneThatDoes() {
        for (Map.Entry<String, DriverMethod> entry : DRIVER_METHODS.entrySet()) {
            String body = methodBody(entry.getKey(), entry.getValue());
            boolean advancesOrDelegates = body.contains("BattleStepAdvanced(")
                    || body.contains("BattleConcluded(") // the driver's own terminal decision, not a further step
                    || DRIVER_METHODS.keySet().stream().anyMatch(other ->
                            !other.equals(entry.getKey()) && body.contains(other + "("));
            assertTrue(advancesOrDelegates,
                    entry.getKey() + " is listed as a step-sequencing driver method but neither advances the "
                            + "step itself, concludes the battle, nor delegates to another driver method that "
                            + "does — DRIVER_METHODS is stale, fix the list rather than the assertion");
        }
    }

    @Test
    void noDriverMethodBranchesOnAKeywordAbility() {
        for (Map.Entry<String, DriverMethod> entry : DRIVER_METHODS.entrySet()) {
            String body = stripLineComments(methodBody(entry.getKey(), entry.getValue()));
            assertFalse(body.contains("Ability"),
                    entry.getKey() + " references engine.catalog.Ability directly — the battle driver must "
                            + "stay keyword-blind, dispatching only through HookRegistry/ValuePipeline, never "
                            + "branching on a specific Ability variant itself:\n" + body);
        }
    }

    /** The Step-7 stage driver — {@link #skirmishPipelineDriverStaysKeywordBlind}'s own subject. */
    private static final DriverMethod SKIRMISH_PIPELINE_DRIVER =
            new DriverMethod("SkirmishPipeline.java", "static List<Event> resolveFrom(");

    /**
     * The same keyword-blindness bar, applied to {@code SkirmishPipeline.resolveFrom} — the driver
     * for {@code BTL-BG-140}'s Step 7 stages, one level below the {@code BattleStep} driver above.
     * It sequences {@code SkirmishPipeline.Stage} and {@code engine.state.BattleSide} and nothing
     * else; every {@code Ability} instanceof chain belongs to a stage handler it dispatches to.
     * This is the invariant that keeps the extraction from silently decaying back into a chain of
     * methods that each know what comes next.
     */
    @Test
    void skirmishPipelineDriverStaysKeywordBlind() {
        String body = stripLineComments(methodBody("resolveFrom", SKIRMISH_PIPELINE_DRIVER));
        assertFalse(body.contains("Ability"),
                "SkirmishPipeline.resolveFrom references engine.catalog.Ability directly — the Step 7 stage "
                        + "driver must switch only on Stage/BattleSide, leaving every keyword branch to the "
                        + "stage handler it delegates to:\n" + body);
    }

    // No test asserts that every SkirmishPipeline.Stage reaches resolveFrom's switch: that switch is
    // an expression over an enum with no default, so javac already refuses to compile an unhandled
    // constant. A source-scanning test would only ever restate what the compiler proves.

    private static String readSource(String file) {
        try {
            return Files.readString(DECIDER_DIR.resolve(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String stripLineComments(String body) {
        return body.replaceAll("(?m)//.*$", "");
    }

    /** {@code method}'s own body, from its first {@code {} to the matching close brace. */
    private static String methodBody(String methodName, DriverMethod method) {
        String source = readSource(method.file());
        int nameIndex = source.indexOf(method.signaturePrefix());
        if (nameIndex < 0) {
            throw new AssertionError("no method matching \"" + method.signaturePrefix() + "\" found in "
                    + method.file() + " for " + methodName + " — the signature drifted, update DRIVER_METHODS");
        }
        int braceStart = source.indexOf('{', nameIndex);
        if (braceStart < 0) {
            throw new AssertionError("no opening brace found for " + methodName);
        }
        int depth = 0;
        for (int i = braceStart; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(braceStart, i + 1);
                }
            }
        }
        throw new AssertionError("no matching close brace found for " + methodName);
    }
}
