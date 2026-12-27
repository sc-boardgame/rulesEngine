package engine.state;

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

    /** The Brood War game modes, {@code VAR-BW-200} and {@code SCEN-BW-*}. */
    private static final Set<Variant> GAME_MODES = EnumSet.of(Variant.SURVIVAL, Variant.SCENARIO);

    /** Why a ruleset cannot be played: the rule it breaks, and a sentence a person can read. */
    public record Violation(RuleId rule, String reason) {
    }

    /**
     * What makes this ruleset unplayable with {@code playerCount} players, if anything: a Brood War
     * flag without Brood War ({@code RuleId.VAR_BW_150}), a second game mode or a game mode next to
     * an optional rule ({@code RuleId.VAR_BW_210}), Team Play without four or six players ({@code
     * RuleId.VAR_BG_050}), or Scenario mode, of which no scenario has been written down yet. Whoever offers a ruleset asks this first; {@link GameState#newGame}
     * refuses to start a game that fails it.
     */
    public Optional<Violation> violation(int playerCount) {
        for (Variant variant : Variant.values()) {
            if (!broodWar && variants.contains(variant)
                    && (OPTIONAL_RULES.contains(variant) || GAME_MODES.contains(variant))) {
                return Optional.of(new Violation(RuleId.VAR_BW_150, variant + " needs the Brood War expansion"));
            }
        }
        if (variants.contains(Variant.SCENARIO)) {
            return Optional.of(new Violation(RuleId.VAR_BW_210, "SCENARIO has no playable scenarios yet"));
        }
        if (variants.contains(Variant.SURVIVAL)) {
            for (Variant optional : OPTIONAL_RULES) {
                if (variants.contains(optional)) {
                    return Optional.of(new Violation(
                            RuleId.VAR_BW_210, "SURVIVAL cannot be combined with " + optional));
                }
            }
        }
        if (variants.contains(Variant.TEAM_PLAY) && playerCount != 4 && playerCount != 6) {
            return Optional.of(new Violation(
                    RuleId.VAR_BG_050, "TEAM_PLAY needs four or six players, not " + playerCount));
        }
        return Optional.empty();
    }
}
