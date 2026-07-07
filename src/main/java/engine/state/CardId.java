package engine.state;

import java.io.Serializable;

/**
 * Opaque id for one physical Combat or Technology card. Every card is individually unique — no
 * two share identical printed values, even when several carry the same printed name — so this is
 * a direct catalog key into {@code engine.catalog.CardDef}, needing no {@code GameState} map of
 * its own: these cards live entirely inside {@link Player}'s collections (docs/architecture.md §4
 * "Card").
 */
public record CardId(int index) implements Serializable {
}
