package engine.catalog;

/**
 * {@link Ability.ForcesOpponentToDestroyMatchingUnit}'s own candidate pool (D4,
 * docs/plans/bw9-combat-technology-cards-plan.md BW9.9): whether the opposing side's eligible
 * units are drawn from the whole contested area ({@code engine.query.BattleQuery
 * #unitsInContestedArea} — Charon Boosters, Leg Enhancements) or just the one skirmish's own
 * front-line/supporting pool (Feedback).
 */
public enum CandidateScope {
    BATTLE,
    SKIRMISH
}
