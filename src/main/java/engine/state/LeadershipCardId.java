package engine.state;

import engine.catalog.Faction;
import engine.catalog.Stage;
import java.io.Serializable;

/**
 * Opaque id for one printed Leadership card ({@code LEAD-BW-010}): Leadership cards are
 * per-faction and never randomized, so — unlike {@link CardId}'s opaque index into a shuffled
 * pool — the id is the printed position itself: which faction's deck, which stage within it, and
 * which of that stage's cards (index-aligned with however many a stage prints; three for Stage I,
 * two for Stage II/III per {@code bw_leadership_cards.ods}).
 */
public record LeadershipCardId(Faction faction, Stage stage, int index) implements Serializable {
}
