package engine.catalog;

/**
 * {@code RuleId.KEY_BG_180} (M9.7): a Splash Damage ability's own printed type restriction — always
 * "ground", "flying", or "ground/flying" (never unrestricted-by-type, and never both a ground-only
 * and flying-only restriction on the same card) — narrowed further, per card, by {@link
 * Ability.Splash#eligibleTargets}. A three-valued enum rather than {@code Optional<UnitType>}: the
 * rule text names exactly three cases, and this project avoids {@code Optional} inside a value type
 * that ends up nested in serialized state ({@code engine.state.TriggeredSplash}) to sidestep the
 * serialization-proxy ceremony {@code Skirmish.CardPlacement}/{@code Frame.ExecutionFrame} otherwise
 * need.
 */
public enum SplashRestriction {
    GROUND, FLYING, GROUND_OR_FLYING;

    /** Whether a unit printed as {@code type} may be destroyed by this restriction. */
    public boolean matches(UnitType type) {
        return switch (this) {
            case GROUND -> type == UnitType.GROUND;
            case FLYING -> type == UnitType.FLYING;
            case GROUND_OR_FLYING -> true;
        };
    }
}
