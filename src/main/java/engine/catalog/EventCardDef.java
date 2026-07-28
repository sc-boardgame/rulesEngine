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
 * WIN-BG-060}'s Special Victory gate; {@code keepInPlayArea} drives {@code REGR-BG-150}. {@code
 * printedName} is the card's printed title — display-only, never branched on by any rule. {@code
 * cardText} is the printed rules text verbatim, captured as inert data. {@code abilities}
 * mirrors {@code TechnologyOutcome.PermanentPlayAreaEffect}'s own field exactly: hand-transcribed
 * typed data for the battle-modifier designs (Advanced Reconnaissance, Flawless Defense/Attack
 * Plan, Retreat) whose printed effect fits the existing {@link Ability}/hook system verbatim —
 * empty for every other design, whose own effect is instead a one-shot command-shaped action.
 * {@code strategy} mirrors {@code keepInPlayArea}'s own flat-boolean shape: {@code true} for
 * exactly the eight Strategy designs, driving {@code RuleId.REGR_BG_145}'s mutual-exclusion
 * discard independently of whichever specific modifier {@code effects} carries. {@code effects}
 * mirrors {@link CardDef}'s own {@code abilities} field: hand-transcribed {@link EventCardEffect}
 * data for every design whose printed effect is a one-shot command-shaped action rather than a
 * battle modifier — empty for the four designs that carry {@code abilities} instead.
 */
public record EventCardDef(
        String printedName,
        EventCardKind kind,
        Stage stage,
        boolean keepInPlayArea,
        String cardText,
        PVector<Ability> abilities,
        boolean strategy,
        PVector<EventCardEffect> effects
) implements Serializable {
}
