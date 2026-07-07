package engine.query;

import engine.state.BuildStep;
import engine.state.GameState;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Optional;

/**
 * {@code RuleId.BLD_BG_010}/{@code RuleId.BLD_BG_020}'s three fixed Build sub-steps and their
 * per-step prerequisites — pure reads over {@link GameState}, planet-scoped like {@link
 * OrderPlacementQuery#hasFriendlyPresence} (M4.4 is content-free; area-level placement legality
 * arrives with real construction at M4.5). Refusal (the typed {@code Rejection}) and stack
 * transitions are {@code Decider}'s and {@code Applier}'s jobs, not this class's.
 */
public final class BuildOrderQuery {

    private BuildOrderQuery() {
    }

    /**
     * Whether {@code step} is currently reachable for {@code player} on {@code planet}:
     * {@code RuleId.BLD_BG_040} (a friendly base) for {@link BuildStep#UNITS},
     * {@code RuleId.BLD_BG_050} (a friendly base or unit) for {@link BuildStep#UPGRADES},
     * {@code RuleId.BLD_BG_060} (a friendly unit but no base — a second base can never be built
     * where one already stands) for {@link BuildStep#BASE}.
     */
    public static boolean isReachable(GameState state, PlayerId player, PlanetId planet, BuildStep step) {
        boolean base = OrderPlacementQuery.hasFriendlyBase(state, player, planet);
        boolean unit = OrderPlacementQuery.hasFriendlyUnit(state, player, planet);
        return switch (step) {
            case UNITS -> base;
            case UPGRADES -> base || unit;
            case BASE -> unit && !base;
        };
    }

    /**
     * The first of {@link BuildStep}'s fixed order that is currently reachable, if any
     * ({@code RuleId.BLD_BG_020}). Empty exactly when neither a friendly base nor a friendly unit
     * is present at all ({@code RuleId.BLD_BG_070}: the Build order has no effect).
     */
    public static Optional<BuildStep> firstReachableStep(GameState state, PlayerId player, PlanetId planet) {
        for (BuildStep step : BuildStep.values()) {
            if (isReachable(state, player, planet, step)) {
                return Optional.of(step);
            }
        }
        return Optional.empty();
    }

    /**
     * The next of {@link BuildStep}'s fixed order, strictly after {@code current}, that is
     * currently reachable, if any ({@code RuleId.BLD_BG_030}: fixed order, never revisited).
     * Empty means {@code current} was the order's last reachable sub-step.
     */
    public static Optional<BuildStep> nextReachableStep(
            GameState state, PlayerId player, PlanetId planet, BuildStep current) {
        BuildStep[] steps = BuildStep.values();
        for (int i = current.ordinal() + 1; i < steps.length; i++) {
            if (isReachable(state, player, planet, steps[i])) {
                return Optional.of(steps[i]);
            }
        }
        return Optional.empty();
    }
}
