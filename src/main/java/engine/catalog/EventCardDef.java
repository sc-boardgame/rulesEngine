package engine.catalog;

import java.io.Serializable;

/**
 * Printed, owner-neutral facts about one Event card (docs/architecture.md §4 "Event Card"), keyed
 * directly by {@link engine.state.EventCardId} in {@link Catalog#eventCards} — the same
 * "no duplicate-shape key" reasoning {@link Catalog}'s own Javadoc already gives for
 * {@code resourceCards}/{@code leaders}, since an Event card's id already names a fixed, printed
 * physical card.
 *
 * <p>{@code kind} drives {@code REGR-BG-160}/{@code 170}; {@code stage} drives {@code
 * WIN-BG-060}'s Special Victory gate; {@code keepInPlayArea} drives {@code REGR-BG-150}
 * (M5.4–M5.5). The card's actual effect text is not modeled here — a content-free no-op until
 * the effect/hook system (M8+), the same split M4.4→M4.5 used for Build sub-steps.
 */
public record EventCardDef(EventCardKind kind, Stage stage, boolean keepInPlayArea) implements Serializable {
}
