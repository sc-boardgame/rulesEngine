package engine.state;

import java.io.Serializable;
import java.util.Objects;
import org.pcollections.HashTreePSet;
import org.pcollections.PSet;

/**
 * The rules configuration chosen at game creation (architecture.md §8): whether the Brood War
 * expansion is in play, plus the set of active optional {@link Variant}s. Handlers gate on this
 * rather than hard-coding base-game assumptions, so Brood War (M12) and variants (M13) merge as
 * a data/flag change rather than a fork. Carried from day one even though only the base game is
 * implemented.
 */
public record Ruleset(boolean broodWar, PSet<Variant> variants) implements Serializable {

    public Ruleset {
        Objects.requireNonNull(variants, "variants");
    }

    /** Base game, no variants — the default configuration for the current milestones. */
    public static Ruleset baseGame() {
        return new Ruleset(false, HashTreePSet.empty());
    }
}
