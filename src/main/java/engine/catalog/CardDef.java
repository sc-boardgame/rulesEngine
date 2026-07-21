package engine.catalog;

import engine.state.CardId;
import java.io.Serializable;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Printed, owner-neutral facts about one Combat or Technology card (docs/architecture.md §4 "Card").
 * Every card is individually unique, so {@link CardId} is a direct catalog key — no separate
 * {@code CardDefId} wrapper is needed the way units/planets need one.
 *
 * <p>{@code cardText} (M6.10) is the printed rules text verbatim, captured as inert data even
 * though nothing parses or enforces it until M9's effect/hook system exists — an empty string for
 * cards with no printed ability text. Combat structure — major/minor values, matching unit icons,
 * the standard/reinforcement split ({@code RuleId.CBT_BG_110}…{@code RuleId.CBT_BG_130}) — arrived at M8.1
 * (docs/plans/m8-combat-core-plan.md); M8.1 never reads {@code cardText} itself (the plan's own
 * M8/M9 seam).
 */
public sealed interface CardDef extends Serializable {

    CardId id();

    String printedName();

    String cardText();

    /**
     * A plain Combat card, split into {@link Standard}/{@link Reinforcement}
     * (docs/plans/m8-combat-core-plan.md's Decision 4) rather than one record with nullable value
     * fields: {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}'s "exactly one standard,
     * optionally one reinforcement" and a reinforcement's blank printed value columns are both
     * enforced by the type system this way, instead of by a runtime check.
     */
    sealed interface CombatCard extends CardDef {

        /** {@code RuleId.GVF_BG_020}, {@code RuleId.BTL_BG_170}: the unit icons printed on the card. */
        UnitIconSet matchingUnits();

        /**
         * Establishes a skirmish's base combat value ({@code RuleId.CBT_BG_120}). {@code major*} apply
         * when one of {@code matchingUnits} is the front-line unit ({@code RuleId.BTL_BG_170}); {@code
         * minor*} otherwise. {@code abilities} (M9.2) is {@code BTL-BG-160} term (2) — applied only
         * if {@code RuleId.BTL_BG_180}'s icon match holds, per {@code engine.effect.ValuePipeline}.
         */
        record Standard(
                CardId id,
                String printedName,
                int majorAttack,
                int majorHealth,
                int minorAttack,
                int minorHealth,
                UnitIconSet matchingUnits,
                String cardText,
                PVector<Ability> abilities
        ) implements CombatCard {

            /** No printed ability — the shape every M8.1-vintage call site used before M9.2. */
            public Standard(
                    CardId id, String printedName, int majorAttack, int majorHealth, int minorAttack,
                    int minorHealth, UnitIconSet matchingUnits, String cardText) {
                this(id, printedName, majorAttack, majorHealth, minorAttack, minorHealth, matchingUnits, cardText,
                        TreePVector.empty());
            }
        }

        /**
         * May only be played together with a {@link Standard} card in the same skirmish
         * ({@code RuleId.CBT_BG_130}); carries no printed base values of its own.
         * {@code matchesSupportUnits} is {@code RuleId.BTL_BG_100}'s specialty support icon, which
         * widens eligibility to a matching supporting unit as well as a matching front-line one.
         * {@code abilities} (M9.2) is {@code BTL-BG-160} term (3), applied whenever {@code
         * CombatValueRules.reinforcementEligible} holds.
         */
        record Reinforcement(
                CardId id,
                String printedName,
                UnitIconSet matchingUnits,
                boolean matchesSupportUnits,
                String cardText,
                PVector<Ability> abilities
        ) implements CombatCard {

            /** No printed ability — the shape every M8.1-vintage call site used before M9.2. */
            public Reinforcement(
                    CardId id, String printedName, UnitIconSet matchingUnits, boolean matchesSupportUnits,
                    String cardText) {
                this(id, printedName, matchingUnits, matchesSupportUnits, cardText, TreePVector.empty());
            }
        }
    }

    /**
     * A Technology card, purchased via {@code RCH-BG-060}. {@code techName} is the printed name
     * shared by every card of the same named technology — a non-implying bundling tag only
     * (docs/architecture.md §4): never used to infer shared cost or effect. {@code outcome} carries
     * the card's printed Combat-card face too, when purchase sends it to the Combat deck rather
     * than the play area — see {@link TechnologyOutcome}.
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
