package engine.catalog;

import java.io.Serializable;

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
 * <p>M9.1 introduces only the one variant needed to stand up {@code engine.effect}'s value
 * pipeline with zero behavior change; M9.2 onward adds the remaining {@code KEY-BG-*} variants as
 * each sub-milestone's own real card data arrives. No {@code CardDef} carries a non-empty ability
 * list yet — that wiring, and the ~94 cards' worth of authored data, is M9.2's.
 */
public sealed interface Ability extends Serializable {

    /**
     * {@code RuleId.KEY_BG_110} **Gain**: an unconditional flat bonus to a side's final attack
     * and/or health (unconditional case only — the conditional "vs." form, KEY-BG-070, is a
     * separate, not-yet-authored variant). Contributes to {@code BTL-BG-160} term (2)/(3): the
     * standard card's own special-ability bonus, or a reinforcement card's bonus.
     */
    record Gain(int attackBonus, int healthBonus) implements Ability {
    }
}
