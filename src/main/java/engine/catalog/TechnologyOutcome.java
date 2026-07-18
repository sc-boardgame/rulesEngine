package engine.catalog;

import java.io.Serializable;

/**
 * What happens to a purchased Technology card (docs/architecture.md §4 "Card"; {@code RCH-BG-060}).
 * Printed, catalog-bound fact — a purchase handler branches on it directly, but nothing about
 * the branching itself lives here.
 *
 * <p>A card that joins the Combat deck <i>is</i> a Combat card once there ({@code RCH-BG-060}), so
 * the two {@code JoinsCombatDeck*} variants (M8.1, docs/plans/m8-combat-core-plan.md's Decision 4)
 * carry its printed Combat-card face directly — {@code CBT-BG-120}'s standard values, or
 * {@code CBT-BG-130}'s reinforcement shape with no base values of its own — mirroring
 * {@link CardDef.CombatCard}'s own {@code Standard}/{@code Reinforcement} split exactly.
 */
public sealed interface TechnologyOutcome extends Serializable {

    /**
     * Shuffled into the purchaser's Combat deck as a standard card ({@code RCH-BG-070},
     * {@code CBT-BG-120}, {@code BTL-BG-160}/{@code 170}).
     */
    record JoinsCombatDeckAsStandard(
            int majorAttack,
            int majorHealth,
            int minorAttack,
            int minorHealth,
            UnitIconSet matchingUnits
    ) implements TechnologyOutcome {
    }

    /**
     * Shuffled into the purchaser's Combat deck as a reinforcement card ({@code RCH-BG-070},
     * {@code CBT-BG-130}). {@code matchesSupportUnits} is {@code BTL-BG-100}'s
     * specialty support icon.
     */
    record JoinsCombatDeckAsReinforcement(
            UnitIconSet matchingUnits,
            boolean matchesSupportUnits
    ) implements TechnologyOutcome {
    }

    /** The technology instructs otherwise: the card sits face-up in the player's play area instead. */
    record PermanentPlayAreaEffect() implements TechnologyOutcome {
    }
}
