package engine.state;

/**
 * {@code CBT-BG-120}/{@code CBT-BG-130} (M8.4, Step 6): the two card slots a {@link Skirmish}'s
 * own {@code Skirmish.CardPlacement} exposes per side — {@code STANDARD}, the mandatory base
 * card, and {@code REINFORCEMENT}, the optional second one. Named by {@code
 * Command.UnplaceCombatCard} to say which of a side's own hand-placed cards to pull back.
 */
public enum CombatCardSlot {
    STANDARD,
    REINFORCEMENT
}
