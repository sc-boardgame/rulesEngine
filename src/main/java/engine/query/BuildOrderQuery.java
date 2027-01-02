package engine.query;

import engine.catalog.Catalog;
import engine.state.BuildStep;
import engine.state.GameState;
import engine.state.PlanetId;
import engine.state.PlayerId;
import java.util.Optional;

/**
 * {@code RuleId.BLD_BG_010}/{@code RuleId.BLD_BG_020}'s three fixed Build sub-steps and their
 * per-step prerequisites — pure reads over {@link GameState}, planet-scoped like {@link
 * OrderPlacementQuery#hasFriendlyPresence}. Refusal (the typed {@code Rejection}) and stack
 * transitions are {@code Decider}'s and {@code Applier}'s jobs, not this class's.
 */
public final class BuildOrderQuery {

    private BuildOrderQuery() {
    }

    /**
     * Whether {@code step} is currently reachable for {@code player} on {@code planet}:
     * {@code RuleId.BLD_BG_040} (a friendly base) for {@link BuildStep#UNITS} — {@code
     * RuleId.BLG_BG_080} widens this: a friendly unit plus any owned tech-required-unit unlock
     * also opens {@link BuildStep#UNITS}, since a tech-required unit needs no base at all, only an
     * existing friendly unit to pay {@code RuleId.BLG_BG_090}'s destroy-cost with (the exact unit
     * type/count match is {@code BuildDecider.decideBuildUnit}'s own job), and so does Survival's
     * transport without a base ({@link ConstructionQuery#mayBuildTransports}) — {@code
     * RuleId.BLD_BG_050} (a friendly base or unit) for {@link BuildStep#UPGRADES}, {@code
     * RuleId.BLD_BG_060} (a friendly unit but no base — a second base can never be built where one
     * already stands) for {@link BuildStep#BASE}.
     */
    public static boolean isReachable(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, BuildStep step) {
        boolean base = OrderPlacementQuery.hasFriendlyBase(state, player, planet);
        boolean unit = OrderPlacementQuery.hasFriendlyUnit(state, player, planet);
        boolean techRequiredUnitBuildable =
                unit && ConstructionQuery.hasAnyTechRequiredUnitUnlock(state, catalog, player);
        return switch (step) {
            case UNITS -> ConstructionQuery.mayBuildTransports(state, catalog, player, planet) || techRequiredUnitBuildable;
            case UPGRADES -> base || unit;
            case BASE -> unit && !base;
        };
    }

    /**
     * The first of {@link BuildStep}'s fixed order that is currently reachable, if any
     * ({@code RuleId.BLD_BG_020}). Empty exactly when neither a friendly base nor a friendly unit
     * is present at all ({@code RuleId.BLD_BG_070}: the Build order has no effect).
     */
    public static Optional<BuildStep> firstReachableStep(
            GameState state, Catalog catalog, PlayerId player, PlanetId planet) {
        for (BuildStep step : BuildStep.values()) {
            if (isReachable(state, catalog, player, planet, step)) {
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
            GameState state, Catalog catalog, PlayerId player, PlanetId planet, BuildStep current) {
        BuildStep[] steps = BuildStep.values();
        for (int i = current.ordinal() + 1; i < steps.length; i++) {
            if (isReachable(state, catalog, player, planet, steps[i])) {
                return Optional.of(steps[i]);
            }
        }
        return Optional.empty();
    }
}
