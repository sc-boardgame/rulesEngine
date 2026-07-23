package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * What happens to a purchased Technology card (docs/architecture.md §4 "Card"; {@code RCH-BG-060}).
 * Printed, catalog-bound fact — a purchase handler branches on it directly, but nothing about
 * the branching itself lives here.
 *
 * <p>A card that joins the Combat deck <i>is</i> a Combat card once there ({@code RCH-BG-060}), so
 * the two {@code JoinsCombatDeck*} variants (M8.1, docs/plans/m8-combat-core-plan.md's Decision 4)
 * carry its printed Combat-card face directly — {@code RuleId.CBT_BG_120}'s standard values, or
 * {@code RuleId.CBT_BG_130}'s reinforcement shape with no base values of its own — mirroring
 * {@link CardDef.CombatCard}'s own {@code Standard}/{@code Reinforcement} split exactly.
 */
public sealed interface TechnologyOutcome extends Serializable {

    /**
     * Shuffled into the purchaser's Combat deck as a standard card ({@code RCH-BG-070},
     * {@code RuleId.CBT_BG_120}, {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}). {@code
     * abilities} (M9.2) mirrors {@link CardDef.CombatCard.Standard#abilities()} — a Technology
     * card in the Combat deck is a Combat card, {@code RCH-BG-060}.
     */
    record JoinsCombatDeckAsStandard(
            int majorAttack,
            int majorHealth,
            int minorAttack,
            int minorHealth,
            UnitIconSet matchingUnits,
            PVector<Ability> abilities
    ) implements TechnologyOutcome {

        /** No printed ability — the shape every M8.1-vintage call site used before M9.2. */
        public JoinsCombatDeckAsStandard(
                int majorAttack, int majorHealth, int minorAttack, int minorHealth, UnitIconSet matchingUnits) {
            this(majorAttack, majorHealth, minorAttack, minorHealth, matchingUnits, TreePVector.empty());
        }
    }

    /**
     * Shuffled into the purchaser's Combat deck as a reinforcement card ({@code RCH-BG-070},
     * {@code RuleId.CBT_BG_130}). {@code matchesSupportUnits} is {@code RuleId.BTL_BG_100}'s
     * specialty support icon. {@code abilities} (M9.2) mirrors {@link
     * CardDef.CombatCard.Reinforcement#abilities()}.
     */
    record JoinsCombatDeckAsReinforcement(
            UnitIconSet matchingUnits,
            boolean matchesSupportUnits,
            PVector<Ability> abilities
    ) implements TechnologyOutcome {

        /** No printed ability — the shape every M8.1-vintage call site used before M9.2. */
        public JoinsCombatDeckAsReinforcement(UnitIconSet matchingUnits, boolean matchesSupportUnits) {
            this(matchingUnits, matchesSupportUnits, TreePVector.empty());
        }
    }

    /**
     * The technology instructs otherwise: the card sits face-up in the player's play area instead
     * ({@code RuleId.KEY_BG_130}), owned via {@code Player.playAreaTechnologies}. {@code abilities}
     * (M9.5) mirrors {@link CardDef.CombatCard.Standard#abilities()} — unlike a Combat card's own,
     * these apply for as long as the card stays in the play area (every relevant battle/Mobilize
     * order), not just one skirmish.
     */
    record PermanentPlayAreaEffect(PVector<Ability> abilities) implements TechnologyOutcome {

        /** No printed ability wired yet — Guardian Aspect/Summon Archon's build-unlock text is M10 scope. */
        public PermanentPlayAreaEffect() {
            this(TreePVector.empty());
        }
    }
}
