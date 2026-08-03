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
 * <p>{@code cardText} is the printed rules text verbatim, captured as inert data — an empty string
 * for cards with no printed ability text. Combat structure — major/minor values, matching unit
 * icons, the standard/reinforcement split ({@code RuleId.CBT_BG_110}…{@code RuleId.CBT_BG_130}) —
 * never reads {@code cardText} itself.
 */
public sealed interface CardDef extends Serializable, HasAvailability {

    CardId id();

    String printedName();

    String cardText();

    /**
     * {@code RuleId.SET_BW_006}'s per-component availability marker ({@link ComponentAvailability}) —
     * {@code BOTH} for a card Brood War doesn't touch, {@code BASE_ONLY} for a core card Brood
     * War's own revision list removes, {@code BROOD_WAR_ONLY} for a Brood War replacement/addition.
     */
    ComponentAvailability availability();

    /**
     * A plain Combat card, split into {@link Standard}/{@link Reinforcement} rather than one
     * record with nullable value fields: {@code RuleId.CBT_BG_120}/{@code RuleId.CBT_BG_130}'s
     * "exactly one standard, optionally one reinforcement" and a reinforcement's blank printed
     * value columns are both enforced by the type system this way, instead of by a runtime check.
     */
    sealed interface CombatCard extends CardDef {

        /** {@code RuleId.GVF_BG_020}, {@code RuleId.BTL_BG_170}: the unit icons printed on the card. */
        UnitIconSet matchingUnits();

        /**
         * Establishes a skirmish's base combat value ({@code RuleId.CBT_BG_120}). {@code major*} apply
         * when one of {@code matchingUnits} is the front-line unit ({@code RuleId.BTL_BG_170}); {@code
         * minor*} otherwise. {@code abilities} is {@code BTL-BG-160} term (2) — applied only if
         * {@code RuleId.BTL_BG_180}'s icon match holds, per {@code engine.effect.ValuePipeline}.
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
                PVector<Ability> abilities,
                ComponentAvailability availability
        ) implements CombatCard {

            /** No printed ability, available in both rulesets. */
            public Standard(
                    CardId id, String printedName, int majorAttack, int majorHealth, int minorAttack,
                    int minorHealth, UnitIconSet matchingUnits, String cardText) {
                this(id, printedName, majorAttack, majorHealth, minorAttack, minorHealth, matchingUnits, cardText,
                        TreePVector.empty(), ComponentAvailability.BOTH);
            }

            /** Available in both rulesets — the common base-game case. */
            public Standard(
                    CardId id, String printedName, int majorAttack, int majorHealth, int minorAttack,
                    int minorHealth, UnitIconSet matchingUnits, String cardText, PVector<Ability> abilities) {
                this(id, printedName, majorAttack, majorHealth, minorAttack, minorHealth, matchingUnits, cardText,
                        abilities, ComponentAvailability.BOTH);
            }
        }

        /**
         * May only be played together with a {@link Standard} card in the same skirmish
         * ({@code RuleId.CBT_BG_130}); carries no printed base values of its own.
         * {@code matchesSupportUnits} is {@code RuleId.BTL_BG_100}'s specialty support icon, which
         * widens eligibility to a matching supporting unit as well as a matching front-line one.
         * {@code abilities} is {@code BTL-BG-160} term (3), applied whenever {@code
         * CombatValueRules.reinforcementEligible} holds.
         */
        record Reinforcement(
                CardId id,
                String printedName,
                UnitIconSet matchingUnits,
                boolean matchesSupportUnits,
                String cardText,
                PVector<Ability> abilities,
                ComponentAvailability availability
        ) implements CombatCard {

            /** No printed ability, available in both rulesets. */
            public Reinforcement(
                    CardId id, String printedName, UnitIconSet matchingUnits, boolean matchesSupportUnits,
                    String cardText) {
                this(id, printedName, matchingUnits, matchesSupportUnits, cardText, TreePVector.empty(),
                        ComponentAvailability.BOTH);
            }

            /** Available in both rulesets — the common base-game case. */
            public Reinforcement(
                    CardId id, String printedName, UnitIconSet matchingUnits, boolean matchesSupportUnits,
                    String cardText, PVector<Ability> abilities) {
                this(id, printedName, matchingUnits, matchesSupportUnits, cardText, abilities,
                        ComponentAvailability.BOTH);
            }
        }
    }

    /**
     * A Technology card, purchased via {@code RCH-BG-060}. {@code techName} is the printed name
     * shared by every card of the same named technology — a non-implying bundling tag only: never
     * used to infer shared cost or effect. {@code outcome} carries
     * the card's printed Combat-card face too, when purchase sends it to the Combat deck rather
     * than the play area — see {@link TechnologyOutcome}.
     */
    record TechnologyCard(
            CardId id,
            String printedName,
            String techName,
            Cost cost,
            TechnologyOutcome outcome,
            String cardText,
            ComponentAvailability availability
    ) implements CardDef {

        /** Available in both rulesets — the common base-game case. */
        public TechnologyCard(
                CardId id, String printedName, String techName, Cost cost, TechnologyOutcome outcome,
                String cardText) {
            this(id, printedName, techName, cost, outcome, cardText, ComponentAvailability.BOTH);
        }
    }
}
