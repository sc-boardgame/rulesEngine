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
 * the two {@code JoinsCombatDeck*} variants carry its printed Combat-card face directly — {@code
 * RuleId.CBT_BG_120}'s standard values, or
 * {@code RuleId.CBT_BG_130}'s reinforcement shape with no base values of its own — mirroring
 * {@link CardDef.CombatCard}'s own {@code Standard}/{@code Reinforcement} split exactly.
 */
public sealed interface TechnologyOutcome extends Serializable {

    /**
     * Shuffled into the purchaser's Combat deck as a standard card ({@code RCH-BG-070},
     * {@code RuleId.CBT_BG_120}, {@code RuleId.BTL_BG_160}/{@code RuleId.BTL_BG_170}). {@code
     * abilities} mirrors {@link CardDef.CombatCard.Standard#abilities()} — a Technology card in
     * the Combat deck is a Combat card, {@code RCH-BG-060}.
     */
    record JoinsCombatDeckAsStandard(
            int majorAttack,
            int majorHealth,
            int minorAttack,
            int minorHealth,
            UnitIconSet matchingUnits,
            PVector<Ability> abilities
    ) implements TechnologyOutcome {

        /** No printed ability. */
        public JoinsCombatDeckAsStandard(
                int majorAttack, int majorHealth, int minorAttack, int minorHealth, UnitIconSet matchingUnits) {
            this(majorAttack, majorHealth, minorAttack, minorHealth, matchingUnits, TreePVector.empty());
        }
    }

    /**
     * Shuffled into the purchaser's Combat deck as a reinforcement card ({@code RCH-BG-070},
     * {@code RuleId.CBT_BG_130}). {@code matchesSupportUnits} is {@code RuleId.BTL_BG_100}'s
     * specialty support icon. {@code abilities} mirrors {@link
     * CardDef.CombatCard.Reinforcement#abilities()}.
     */
    record JoinsCombatDeckAsReinforcement(
            UnitIconSet matchingUnits,
            boolean matchesSupportUnits,
            PVector<Ability> abilities
    ) implements TechnologyOutcome {

        /** No printed ability. */
        public JoinsCombatDeckAsReinforcement(UnitIconSet matchingUnits, boolean matchesSupportUnits) {
            this(matchingUnits, matchesSupportUnits, TreePVector.empty());
        }
    }

    /**
     * The technology instructs otherwise: the card sits face-up in the player's play area instead
     * ({@code RuleId.KEY_BG_130}), owned via {@code Player.playAreaTechnologies}. {@code abilities}
     * mirrors {@link CardDef.CombatCard.Standard#abilities()} — unlike a Combat card's own, these
     * apply for as long as the card stays in the play area (every relevant battle/Mobilize order),
     * not just one skirmish. {@code unlock} is a tech-required-unit's own distinct Build-order-unlock
     * text ({@code RuleId.BLG_BG_070}…{@code 090}, e.g. base-game Summon Archon/Guardian Aspect) —
     * not an {@code Ability} at all (deliberately empty {@code abilities} for these cards), since it
     * gates {@code Command.BuildUnit} legality ({@code engine.query.ConstructionQuery}), not
     * battle/Mobilize-time behavior.
     *
     * <p>Plural rather than {@code Optional<TechRequiredUnitUnlock>} (docs/brood-war-plan.md §3
     * Finding F4): Brood War's own replacement carriers can unlock <em>two</em> units off one card,
     * each with its own cost/destroy-cost (Zerg Guardian And Devourer Aspect; Protoss Summon Archon
     * and Dark Archon) — empty for a card with no unlock at all, one element for the base-game
     * single-unlock shape. {@code PVector} is natively {@code Serializable}, so — unlike the
     * {@code Optional} shape this replaces — no serial-proxy indirection is needed here.
     */
    record PermanentPlayAreaEffect(PVector<Ability> abilities, PVector<TechRequiredUnitUnlock> unlock)
            implements TechnologyOutcome {

        /** No printed ability, no Build-order unlock. */
        public PermanentPlayAreaEffect() {
            this(TreePVector.empty(), TreePVector.empty());
        }

        /** Printed abilities only, no Build-order unlock. */
        public PermanentPlayAreaEffect(PVector<Ability> abilities) {
            this(abilities, TreePVector.empty());
        }

        /** No printed ability, exactly one Build-order unlock — the base-game single-unlock shape. */
        public PermanentPlayAreaEffect(PVector<Ability> abilities, TechRequiredUnitUnlock unlock) {
            this(abilities, TreePVector.<TechRequiredUnitUnlock>empty().plus(unlock));
        }
    }
}
