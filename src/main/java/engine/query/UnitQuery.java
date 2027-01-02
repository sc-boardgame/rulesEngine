package engine.query;

import engine.state.PlayerId;
import engine.state.Unit;

/**
 * {@code RuleId.KEY_BW_260}, docs/brood-war-plan.md §3 Decision D5: the one reading every
 * control-flavored rule uses. Mind Control reads as full control, "as if it was the owner's own
 * unit," with no carve-out — so every "is this my unit" check for a command/movement/battle/
 * area-control purpose reads {@link #controllerOf} instead of {@code unit.id().owner()}. The two
 * exceptions the printed rules themselves carve out — {@link ComponentLimitQuery#unitsInPlay}'s
 * physical-component supply, and Mind Control's own "original owner's Combat deck" draw — stay on
 * {@code id().owner()} directly, since both are textually about the *original* owner, not the
 * current controller.
 *
 * <p>{@code RuleId.CORE_BG_020}'s friendly/enemy definition — "friendly" is whoever equals
 * {@link #controllerOf}, "enemy" is anyone else — is the base-game special case of the same
 * reading, before Mind Control adds a controller distinct from the permanent owner.
 */
public final class UnitQuery {

    private UnitQuery() {
    }

    /** {@code unit}'s current controller: the mind-controlling player if any, else its permanent owner. */
    public static PlayerId controllerOf(Unit unit) {
        return unit.mindControlledBy().orElse(unit.id().owner());
    }

    /**
     * {@code RuleId.HERO_BW_070}: whether {@code unit} is a hero — immune to Mind Control and to
     * every destroy-ability (splash, {@code Ability.ForcesOpponentToDestroyMatchingUnit}, {@code
     * Ability.SpawnBroodling}), regardless of the ability's own source (docs/plans/bw10-heroes-
     * stage-two-leadership-plan.md Decision D3). Reads {@link Unit#heroFrom} directly.
     */
    public static boolean isHero(Unit unit) {
        return unit.heroFrom().isPresent();
    }

    /**
     * Whether {@code player} may destroy {@code unit} to put another of its type on the board
     * ({@code HERO-BW-050}, {@code UNIT-BG-090}): it is his figure, under his control and in an area.
     */
    public static boolean isReplaceable(Unit unit, PlayerId player) {
        return unit.id().owner().equals(player) && controllerOf(unit).equals(player) && unit.inArea().isPresent();
    }
}
