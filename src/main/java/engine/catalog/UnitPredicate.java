package engine.catalog;

import java.io.Serializable;

/**
 * {@link Ability.ForcesOpponentToDestroyMatchingUnit}'s own "matching X" clause (F13,
 * docs/brood-war-plan.md §6, docs/plans/bw8-new-combat-keywords-plan.md BW8.6). Deferred: the four
 * printed cards this ability backs — Protoss Leg Enhancements ("cost less than the number of your
 * Zealots in the battle"), Terran Charon Boosters ("his participating flying units"), Protoss
 * Feedback ("his assist units in the skirmish"), and Tassadar's Zeratul hero ("his ground units") —
 * each need a genuinely different condition, several of which read battle/game state well beyond a
 * bare printed unit type (unlike {@link UnitIconSet}'s own pure type-membership check). BW9/BW10
 * pin down what this hierarchy must express once those cards are authored; this sub-milestone ships
 * exactly the one variant needed to prove the choose-and-destroy mechanism itself against a
 * synthetic fixture, independent of any real card: {@link Any}, matching every unit type. A sealed
 * hierarchy, like {@link Ability} itself, so a new variant fails the build until every consumer
 * handles it.
 */
public sealed interface UnitPredicate extends Serializable permits UnitPredicate.Any {

    /** Whether a candidate unit of this printed type satisfies the predicate. */
    boolean matches(UnitDefId unit);

    /** Matches every unit type — the placeholder this sub-milestone ships (see the interface's own Javadoc). */
    record Any() implements UnitPredicate {
        @Override
        public boolean matches(UnitDefId unit) {
            return true;
        }
    }
}
