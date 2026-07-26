package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;

/**
 * Printed, owner-neutral facts about one Event card (docs/architecture.md §4 "Event Card"), keyed
 * directly by {@link engine.state.EventCardId} in {@link Catalog#eventCards} — the same
 * "no duplicate-shape key" reasoning {@link Catalog}'s own Javadoc gives {@code resourceCards},
 * since an Event card's id already names a fixed, printed physical card.
 *
 * <p>{@code kind} drives {@code REGR-BG-160}/{@code 170}; {@code stage} drives {@code
 * WIN-BG-060}'s Special Victory gate; {@code keepInPlayArea} drives {@code REGR-BG-150}
 * (M5.4–M5.5). {@code printedName} (M6.1, Finding 5) is the card's printed title — display-only,
 * never branched on by any rule. {@code cardText} (M6.10) is the printed rules text verbatim,
 * captured as inert data — a content-free no-op until the effect/hook system (M8+), the same
 * split M4.4→M4.5 used for Build sub-steps. {@code abilities} (M11.1) mirrors {@code
 * TechnologyOutcome.PermanentPlayAreaEffect}'s own field exactly: hand-transcribed typed data for
 * the battle-modifier designs (Advanced Reconnaissance, Flawless Defense/Attack Plan, Retreat)
 * whose printed effect fits the existing {@link Ability}/hook system verbatim
 * (docs/plans/m11-event-card-effects-plan.md's Decision 1) — empty for every other design, whose
 * own effect is instead a one-shot command-shaped action (M11.2 onward).
 */
public record EventCardDef(
        String printedName,
        EventCardKind kind,
        Stage stage,
        boolean keepInPlayArea,
        String cardText,
        PVector<Ability> abilities
) implements Serializable {
}
