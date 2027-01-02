package engine.state;

import engine.catalog.ScenarioDef;
import engine.catalog.Scenarios;
import engine.rules.RuleId;
import java.io.Serializable;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import org.pcollections.PSet;

/**
 * The BG/BW toggle plus active variants (docs/architecture.md §4 "Ruleset", §8). Which rule text
 * governs a game is not derivable from anything else in state — it's a choice made once, at
 * creation, exactly like a real table deciding "are we playing with the expansion" before the
 * first card is dealt — so it's a stored, replayed fact, the same reasoning that puts {@link Rng}
 * in state rather than treating it as an ambient service.
 *
 * <p>Sits as a top-level sibling of {@code flow}/{@code rng} on {@link GameState}, not nested
 * inside {@link Flow}, because unlike {@code Flow}'s fields it never changes once the game
 * starts. Handlers gate on this rather than branching into a separate code path (§8).
 */
public record Ruleset(boolean broodWar, PSet<Variant> variants) implements Serializable {

    /** The Brood War optional rules, {@code VAR-BW-150}…{@code VAR-BW-190}. */
    private static final Set<Variant> OPTIONAL_RULES = EnumSet.of(
            Variant.RANDOMIZED_FACTIONS, Variant.DISPOSABLE_SPECIAL_ORDERS, Variant.MORE_STARTING_PLANET_TOKENS,
            Variant.LARGER_GALAXY, Variant.NO_LEADERSHIP_CARDS);

    /** {@code VAR-BG-150} and {@code VAR-BG-160}, which go with everything. */
    private static final Set<Variant> HOUSE_RULES = EnumSet.of(Variant.UNDO, Variant.AI_FACTIONS_LAST);

    private static boolean isBroodWarOnly(Variant variant) {
        return OPTIONAL_RULES.contains(variant) || variant == Variant.SURVIVAL || Scenarios.of(variant).isPresent();
    }

    /** Why a ruleset cannot be played: the rule it breaks, and a sentence a person can read. */
    public record Violation(RuleId rule, String reason) {
    }

    /**
     * What makes this ruleset unplayable with {@code playerCount} players, if anything: a Brood War
     * flag without Brood War ({@code RuleId.VAR_BW_150}), a second game mode or a game mode next to
     * an optional rule ({@code RuleId.VAR_BW_210}), Team Play without four or six players ({@code
     * RuleId.VAR_BG_050}), teams that choose their factions without teams or where factions are dealt
     * ({@code RuleId.VAR_BG_170}), Faster Survival without Survival ({@code RuleId.VAR_BW_205}), or a scenario next to anything else or with the wrong number of players
     * ({@code RuleId.SCEN_BW_090}, {@code RuleId.SCEN_BW_010}). The other house rules go with everything
     * ({@code RuleId.VAR_BG_150}, {@code RuleId.VAR_BG_160}). Whoever offers a ruleset asks this
     * first; {@link GameState#newGame} refuses to start a game that fails it.
     */
    public Optional<Violation> violation(int playerCount) {
        for (Variant variant : Variant.values()) {
            if (!broodWar && variants.contains(variant) && isBroodWarOnly(variant)) {
                return Optional.of(new Violation(RuleId.VAR_BW_150, variant + " needs the Brood War expansion"));
            }
        }
        Optional<ScenarioDef> scenario = scenario();
        if (scenario.isPresent()) {
            return scenarioViolation(scenario.get(), playerCount);
        }
        if (variants.contains(Variant.SURVIVAL)) {
            for (Variant optional : OPTIONAL_RULES) {
                if (variants.contains(optional)) {
                    return Optional.of(new Violation(
                            RuleId.VAR_BW_210, "SURVIVAL cannot be combined with " + optional));
                }
            }
        }
        if (variants.contains(Variant.FASTER_SURVIVAL) && !variants.contains(Variant.SURVIVAL)) {
            return Optional.of(new Violation(RuleId.VAR_BW_205, "FASTER_SURVIVAL needs SURVIVAL"));
        }
        if (variants.contains(Variant.TEAM_PLAY) && playerCount != 4 && playerCount != 6) {
            return Optional.of(new Violation(
                    RuleId.VAR_BG_050, "TEAM_PLAY needs four or six players, not " + playerCount));
        }
        if (variants.contains(Variant.TEAMS_CHOOSE_FACTIONS)) {
            if (!variants.contains(Variant.TEAM_PLAY)) {
                return Optional.of(new Violation(RuleId.VAR_BG_170, "TEAMS_CHOOSE_FACTIONS needs TEAM_PLAY"));
            }
            if (variants.contains(Variant.RANDOMIZED_FACTIONS)) {
                return Optional.of(new Violation(
                        RuleId.VAR_BG_170, "TEAMS_CHOOSE_FACTIONS cannot be combined with RANDOMIZED_FACTIONS"));
            }
        }
        return Optional.empty();
    }

    /** The scenario being played, if any ({@code RuleId.SCEN_BW_010}). */
    public Optional<ScenarioDef> scenario() {
        return variants.stream().map(Scenarios::of).flatMap(Optional::stream).findFirst();
    }

    private Optional<Violation> scenarioViolation(ScenarioDef scenario, int playerCount) {
        for (Variant other : Variant.values()) {
            if (other != scenario.variant() && !HOUSE_RULES.contains(other) && variants.contains(other)) {
                return Optional.of(new Violation(
                        RuleId.SCEN_BW_090, scenario.variant() + " cannot be combined with " + other));
            }
        }
        if (playerCount < scenario.minPlayers() || playerCount > scenario.maxPlayers()) {
            String wanted = scenario.minPlayers() == scenario.maxPlayers()
                    ? "" + scenario.minPlayers() : scenario.minPlayers() + " to " + scenario.maxPlayers();
            return Optional.of(new Violation(RuleId.SCEN_BW_010,
                    scenario.variant() + " needs " + wanted + " players, not " + playerCount));
        }
        return Optional.empty();
    }
}
