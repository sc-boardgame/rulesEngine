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
 * <p>{@link #DRIVER_METHOD_SIGNATURES} names every step-sequencing site in {@code BattleDecider} —
 * every method containing a call to {@code Event.BattleStepAdvanced}, traced by hand against
 * {@code grep -n "BattleStepAdvanced("} — keyed by its exact signature prefix (not just its bare
 * name) so the lookup below can never accidentally land on a call site instead of the definition
 * itself (several of these methods are called before they're defined, textually). A new
 * step-transition site must be added here too, or this test stops actually covering it.
 */
class BattleDeciderDriverPurityTest {

    private static final Path SOURCE = Path.of("src/main/java/engine/reduce/decider/BattleDecider.java");

    private static final Map<String, String> DRIVER_METHOD_SIGNATURES = new LinkedHashMap<>();

    static {
        DRIVER_METHOD_SIGNATURES.put("battleInitEvents", "static List<Event> battleInitEvents(");
        DRIVER_METHOD_SIGNATURES.put("closeStartOfBattleTurn", "private static List<Event> closeStartOfBattleTurn(");
        DRIVER_METHOD_SIGNATURES.put("drawCombatCardsForBattle", "static List<Event> drawCombatCardsForBattle(");
        DRIVER_METHOD_SIGNATURES.put("autoTransition", "static List<Event> autoTransition(");
        DRIVER_METHOD_SIGNATURES.put("autoTransitionSplash", "private static List<Event> autoTransitionSplash(");
        DRIVER_METHOD_SIGNATURES.put("decideConfirmArrangement", "static Decider.DecideOutcome decideConfirmArrangement(");
        DRIVER_METHOD_SIGNATURES.put("decideConfirmSupport", "static Decider.DecideOutcome decideConfirmSupport(");
        DRIVER_METHOD_SIGNATURES.put("decideConfirmCardPlacement", "static Decider.DecideOutcome decideConfirmCardPlacement(");
        DRIVER_METHOD_SIGNATURES.put("concludeBattleOutcome", "private static List<Event> concludeBattleOutcome(");
        DRIVER_METHOD_SIGNATURES.put("concludeBattle", "private static List<Event> concludeBattle(");
    }

    @Test
    void everyStepSequencingMethodAdvancesOrDelegatesToOneThatDoes() {
        String source = readSource();
        for (Map.Entry<String, String> entry : DRIVER_METHOD_SIGNATURES.entrySet()) {
            String body = methodBody(source, entry.getKey(), entry.getValue());
            boolean advancesOrDelegates = body.contains("BattleStepAdvanced(")
                    || body.contains("BattleConcluded(") // the driver's own terminal decision, not a further step
                    || DRIVER_METHOD_SIGNATURES.keySet().stream().anyMatch(other ->
                            !other.equals(entry.getKey()) && body.contains(other + "("));
            assertTrue(advancesOrDelegates,
                    entry.getKey() + " is listed as a step-sequencing driver method but neither advances the "
                            + "step itself, concludes the battle, nor delegates to another driver method that "
                            + "does — DRIVER_METHOD_SIGNATURES is stale, fix the list rather than the assertion");
        }
    }

    @Test
    void noDriverMethodBranchesOnAKeywordAbility() {
        String source = readSource();
        for (Map.Entry<String, String> entry : DRIVER_METHOD_SIGNATURES.entrySet()) {
            String body = stripLineComments(methodBody(source, entry.getKey(), entry.getValue()));
            assertFalse(body.contains("Ability"),
                    entry.getKey() + " references engine.catalog.Ability directly — the battle driver must "
                            + "stay keyword-blind, dispatching only through HookRegistry/ValuePipeline, never "
                            + "branching on a specific Ability variant itself:\n" + body);
        }
    }

    private static String readSource() {
        try {
            return Files.readString(SOURCE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String stripLineComments(String body) {
        return body.replaceAll("(?m)//.*$", "");
    }

    /** {@code signature}'s own body, from its first {@code {} to the matching close brace. */
    private static String methodBody(String source, String methodName, String signature) {
        int nameIndex = source.indexOf(signature);
        if (nameIndex < 0) {
            throw new AssertionError("no method matching \"" + signature + "\" found in " + SOURCE
                    + " for " + methodName + " — the signature drifted, update DRIVER_METHOD_SIGNATURES");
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
