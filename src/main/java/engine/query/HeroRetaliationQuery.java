package engine.query;

import engine.catalog.Ability;
import engine.catalog.Catalog;
import engine.catalog.LeadershipCardEffect;
import engine.event.Event;
import engine.state.Base;
import engine.state.GameState;
import engine.state.HeroRetaliationTarget;
import engine.state.Installation;
import engine.state.PlanetId;
import engine.state.PlayerId;
import engine.state.Unit;
import engine.state.UnitId;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * {@code HERO-BW-030} (BW10.5, Gantrithor, Decision D12): the shared "did this destruction remove
 * a hero with an on-destruction ability" read every genuine unit-destruction site in {@code
 * decide} calls, right after building its own {@code Event.UnitDestroyed}, and the matching
 * candidate-set read {@code engine.reduce.decider.HeroRetaliationDecider}/{@code
 * engine.LegalCommandGenerator} both use once {@code Frame.HeroRetaliationFrame} is open.
 */
public final class HeroRetaliationQuery {

    private HeroRetaliationQuery() {
    }

    /**
     * {@code state} is the caller's own pre-destruction snapshot — every call site invokes this
     * before folding the {@code Event.UnitDestroyed} it just built for {@code destroyed}, so {@code
     * state.units().get(destroyed)} still resolves. Returns empty for every ordinary destruction
     * (not a hero at all, a hero with no on-destruction ability, or — structurally impossible today,
     * since a hero is only ever placed {@code inArea} — a hero held off-board on a Leadership card).
     * Otherwise returns {@code Event.HeroRetaliationPending} when {@link #candidates} finds at least
     * one legal enemy target on the hero's own planet, or {@code Event.HeroRetaliationImpossible}
     * when it finds none (D2's own "no legal target, no pending decision" shape, reused verbatim).
     */
    public static Optional<Event> retaliationTriggerEvent(GameState state, Catalog catalog, UnitId destroyed) {
        Unit unit = state.units().get(destroyed);
        if (unit == null || !UnitQuery.isHero(unit) || unit.inArea().isEmpty()) {
            return Optional.empty();
        }
        Optional<LeadershipCardEffect.GrantsHero> grant = unit.heroFrom()
                .flatMap(card -> LeadershipChoiceQuery.heroGrant(catalog, card));
        if (grant.isEmpty() || !hasOnDestructionAbility(grant.get())) {
            return Optional.empty();
        }
        PlayerId owner = destroyed.owner();
        PlanetId planet = unit.inArea().get().planet();
        Event event = candidates(state, owner, planet).isEmpty()
                ? new Event.HeroRetaliationImpossible(owner, destroyed, planet)
                : new Event.HeroRetaliationPending(owner, destroyed, planet);
        return Optional.of(event);
    }

    private static boolean hasOnDestructionAbility(LeadershipCardEffect.GrantsHero grant) {
        for (Ability ability : grant.abilities()) {
            if (ability instanceof Ability.OnDestructionDestroyEnemyOnPlanet) {
                return true;
            }
        }
        return false;
    }

    /**
     * Every enemy unit, base, and installation currently on {@code planet} — {@code owner}'s own
     * hero's legal retaliation targets, judged live against {@code state} (D12's own "anywhere on
     * that planet, not merely in the contested area" reading). "Enemy" reads {@code
     * UnitQuery#controllerOf} for units (Mind Control's own controller-not-owner definition,
     * {@code RuleId.KEY_BW_260}) and plain ownership for bases/installations, neither of which has a
     * separate controller concept. Never a hero: no opponent's card text destroys one ({@code
     * RuleId.HERO_BW_070}). A stable iteration order ({@code LinkedHashSet}, units then bases
     * then installations) keeps a client-facing candidate list deterministic.
     */
    public static Set<HeroRetaliationTarget> candidates(GameState state, PlayerId owner, PlanetId planet) {
        Set<HeroRetaliationTarget> candidates = new LinkedHashSet<>();
        for (Unit unit : state.units().values()) {
            if (!UnitQuery.isHero(unit) && !UnitQuery.controllerOf(unit).equals(owner)
                    && unit.inArea().isPresent() && unit.inArea().get().planet().equals(planet)) {
                candidates.add(new HeroRetaliationTarget.DestroyUnit(unit.id()));
            }
        }
        for (Base base : state.bases().values()) {
            if (!base.id().owner().equals(owner) && base.planet().equals(planet)) {
                candidates.add(new HeroRetaliationTarget.DestroyBase(base.id()));
            }
        }
        for (Installation installation : state.installations().values()) {
            if (!installation.id().owner().equals(owner) && installation.planet().equals(planet)) {
                candidates.add(new HeroRetaliationTarget.DestroyInstallation(installation.id()));
            }
        }
        return candidates;
    }
}
