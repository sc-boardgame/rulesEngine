package engine.state;

import java.io.Serializable;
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
}
