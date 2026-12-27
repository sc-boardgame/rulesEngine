package engine.catalog;

import engine.state.LeadershipCardId;
import engine.state.PlanetId;
import engine.state.ScenarioItem;
import java.io.Serializable;
import java.util.List;
import java.util.Optional;
import org.pcollections.PVector;
import org.pcollections.TreePVector;

/**
 * Pieces a scenario places on one planet for one player ({@code SCEN-BW-100}): a base first if {@code
 * base}, then {@code units} (the last of them the hero of {@code hero}, if any) together with a
 * transport if {@code transport}, then {@code installation}. {@code item} lies in the base's area, or
 * is carried by the hero where there is no base.
 */
public record ScenarioForce(
        PlanetId planet, boolean base, PVector<UnitDefId> units, Optional<LeadershipCardId> hero,
        boolean transport, Optional<InstallationDefId> installation, Optional<ScenarioItem> item)
        implements Serializable {

    static ScenarioForce on(PlanetId planet, UnitDefId... units) {
        return new ScenarioForce(planet, false, TreePVector.from(List.of(units)), Optional.empty(), false,
                Optional.empty(), Optional.empty());
    }

    ScenarioForce withBase() {
        return new ScenarioForce(planet, true, units, hero, transport, installation, item);
    }

    ScenarioForce withHero(LeadershipCardId card, UnitDefId figure) {
        return new ScenarioForce(
                planet, base, units.plus(figure), Optional.of(card), transport, installation, item);
    }

    ScenarioForce withTransport() {
        return new ScenarioForce(planet, base, units, hero, true, installation, item);
    }

    ScenarioForce withInstallation(InstallationDefId token) {
        return new ScenarioForce(planet, base, units, hero, transport, Optional.of(token), item);
    }

    ScenarioForce withItem(ScenarioItem token) {
        return new ScenarioForce(planet, base, units, hero, transport, installation, Optional.of(token));
    }

    private Object writeReplace() {
        return new SerialProxy(
                planet, base, units, hero.orElse(null), transport, installation.orElse(null), item.orElse(null));
    }

    private record SerialProxy(
            PlanetId planet, boolean base, PVector<UnitDefId> units, LeadershipCardId hero, boolean transport,
            InstallationDefId installation, ScenarioItem item) implements Serializable {
        private Object readResolve() {
            return new ScenarioForce(planet, base, units, Optional.ofNullable(hero), transport,
                    Optional.ofNullable(installation), Optional.ofNullable(item));
        }
    }
}
