package engine.catalog;

import engine.state.CombatCardSlot;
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

    /**
     * {@code RuleId.KEY_BG_050}/{@code RuleId.KEY_BG_060} **Cancel** (M9.3, Hallucination/EMP
     * Shockwave): sends the opponent's own card in {@code target} to his discard pile and its
     * effects are ignored — {@code CombatCardSlot.STANDARD} (Hallucination: the opponent must play
     * a new one) or {@code CombatCardSlot.REINFORCEMENT} (EMP Shockwave: simply omitted, being
     * optional). {@code target} reuses {@code engine.state.CombatCardSlot} rather than a duplicate
     * catalog-local enum — a plain two-value vocabulary type, the same kind of {@code engine.state}
     * reference {@link CardDef}'s own {@code CardId} key already makes, not a dependency on any
     * state record or logic. {@code KEY-BG-060}: whichever side's own card carries this resolves
     * before the other's, attacker first — {@code engine.effect} dispatch order, not a field here.
     */
    record Cancel(CombatCardSlot target) implements Ability {
    }

    /**
     * {@code BTL-BG-210}'s own timing card, Zerg's three Scourge standard cards (M9.3): "End of the
     * Destroy Units Step: if your front-line unit was not destroyed, destroy it; if that happens and
     * your opponent's front-line unit is flying, it is also destroyed." No fields — every printed
     * copy is identical, and the unit-type/self-destruct shape is fixed rather than parameterized,
     * per Decision 1's "every genuine one-off gets its own record variant" (this is that decision's
     * own named example). The printed "this does not trigger any Splash Damage abilities" clause
     * needs no code yet — nothing splash-related exists until M9.7.
     */
    record Scourge() implements Ability {
    }

    /**
     * {@code BTL-BG-210}'s own timing card, Zerg's Spawn Broodling reinforcement (M9.3): "End of the
     * Destroy Units step: your opponent must choose and destroy one of his [listed] ground units in
     * this skirmish." {@code eligibleTargets} is the printed enumerated unit list (never {@code
     * UnitIconSet.any()} in the shipped data) — restricted to {@code UnitType.GROUND} at resolution
     * time, not encoded here, since the restriction is a fixed part of this ability's own printed
     * text rather than a second field.
     */
    record SpawnBroodling(UnitIconSet eligibleTargets) implements Ability {
    }
}
