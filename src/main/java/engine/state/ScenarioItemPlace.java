package engine.state;

import java.io.Serializable;

/** Where a {@link ScenarioItem} is ({@code SCEN-BW-080}): beneath a unit, and then wherever that unit is, or in an area. */
public sealed interface ScenarioItemPlace extends Serializable {

    record CarriedBy(UnitId unit) implements ScenarioItemPlace {
    }

    record InArea(PlanetId planet, int areaIndex) implements ScenarioItemPlace {
    }
}
