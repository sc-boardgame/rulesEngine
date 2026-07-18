package engine.catalog;

import engine.state.CardId;
import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one Combat or Technology card (docs/architecture.md §4 "Card").
 * Every card is individually unique, so {@link CardId} is a direct catalog key — no separate
 * {@code CardDefId} wrapper is needed the way units/planets need one.
 *
 * <p>A stub at M1: combat values ({@code CBT-BG-110}…{@code 130}) arrive with M8/M9 when the
 * effect/hook system first needs to read them. {@code cardText} (M6.10) is the printed rules text
 * verbatim, captured now as inert data even though nothing parses or enforces it until M8/M9's
 * hook handlers exist — an empty string for cards with no printed ability text.
 */
public sealed interface CardDef extends Serializable {

    CardId id();

    String printedName();

    String cardText();

    /** A plain Combat card — no printed cost; drawn from the deck, never purchased. */
    record CombatCard(CardId id, String printedName, String cardText) implements CardDef {
    }

    /**
     * A Technology card, purchased via {@code RCH-BG-060}. {@code techName} is the printed name
     * shared by every card of the same named technology — a non-implying bundling tag only
     * (docs/architecture.md §4): never used to infer shared cost or effect.
     */
    record TechnologyCard(
            CardId id,
            String printedName,
            String techName,
            Cost cost,
            TechnologyOutcome outcome,
            String cardText
    ) implements CardDef {
    }
}
