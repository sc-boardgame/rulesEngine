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
     * HERO-BW-070: whether {@code unit} is a hero — immune to Mind Control and to
     * every destroy-ability. Unconditionally {@code false} until BW10 gives {@link Unit} a hero
     * marker to read: no unit can be a hero yet, but this trigger site (docs/brood-war-plan.md §6
     * BW8.4) needs a named place for the check to live now, so BW10 only has to change what this
     * reads, not add a new call site to an ability that predates heroes.
     */
    public static boolean isHero(Unit unit) {
        return false;
    }
}
