package engine.catalog;

import java.io.Serializable;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * A card's printed special ability, expressed as typed data rather than code
 * (docs/plans/m9-combat-cards-keywords-plan.md's Decision 1): {@code cardText} (see {@link
 * CardDef}) stays the human-authored ground truth, and each card's {@code Ability} list is
 * hand-transcribed against it. A sealed hierarchy rather than a {@code CustomAbility(cardId)}
 * escape hatch, because {@link CatalogExporter} exports the catalog to clients and a Java handler
 * object can never be exported, whereas typed data can — and because it keeps every dispatcher
 * that consumes abilities exhaustively {@code switch}-able, so a new variant fails the build until
 * every consumer handles it.
 *
 * <p>M9.1 introduced only the one variant needed to stand up {@code engine.effect}'s value
 * pipeline with zero behavior change. M9.2 gives {@link Gain} its full {@code KEY-BG-110}/
 * {@code KEY-BG-070} shape ({@link GainCondition}, an AND-list of primitive gates) and wires
 * {@code CardDef}/{@code TechnologyOutcome} to actually carry ability data.
 */
public sealed interface Ability extends Serializable {

    /**
     * {@code RuleId.KEY_BG_110} **Gain**: a flat bonus to a side's final attack and/or health,
     * applying only if every one of {@code conditions} holds (empty = unconditional). {@code
     * RuleId.KEY_BG_070} **vs.** is one such condition ({@link GainCondition.OpposingFrontLineType}),
     * not a separate {@code Ability} variant — see {@link GainCondition}'s own Javadoc for why.
     * Contributes to {@code BTL-BG-160} term (2)/(3): the standard card's own special-ability
     * bonus, or a reinforcement card's bonus.
     */
    record Gain(int attackBonus, int healthBonus, PVector<GainCondition> conditions) implements Ability {

        /** Unconditional — the shape every M9.1 call site used before {@link GainCondition} existed. */
        public Gain(int attackBonus, int healthBonus) {
            this(attackBonus, healthBonus, TreePVector.empty());
        }
    }
}
