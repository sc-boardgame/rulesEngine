package engine.state;

import java.io.Serializable;

/**
 * {@code HERO-BW-030} (BW10.5, Gantrithor): the three-way choice {@code
 * Command.ChooseHeroRetaliationTarget} carries once {@code Ability.OnDestructionDestroyEnemyOnPlanet}
 * triggers, and {@code Event.HeroRetaliationTargetDestroyed} carries back. Lives in {@code
 * engine.state} rather than {@code engine.command} (unlike {@code CollateralDamageChoice}'s own
 * three-way choice, which only {@code Command} ever needs) because both {@code Command} and {@code
 * Event} need it, and {@code docs/architecture.md §9} keeps those two packages from depending on
 * each other. Unlike {@code CollateralDamageChoice}, a planet can hold many enemy units, bases, and
 * installations at once, so each variant names the concrete id it destroys rather than leaving it
 * implied by the variant alone.
 */
public sealed interface HeroRetaliationTarget extends Serializable {

    /** Destroy the named enemy unit. */
    record DestroyUnit(UnitId unit) implements HeroRetaliationTarget {
    }

    /** Destroy the named enemy base. */
    record DestroyBase(BaseId base) implements HeroRetaliationTarget {
    }

    /** Destroy the named enemy installation. */
    record DestroyInstallation(InstallationId installation) implements HeroRetaliationTarget {
    }
}
