package engine.state;

import engine.catalog.UnitDefId;
import java.io.Serializable;

/**
 * Opaque id for one physical unit token: a unit type ({@link UnitDefId}, catalog-bound, printed
 * fact) plus an index disambiguating identical tokens of that type (e.g. one faction's ten
 * Marine tokens are {@code index} 0..9) — docs/architecture.md §4 "Id & ownership conventions"
 * principle 2, never minted at runtime. Current controller is separate, explicit mutable state
 * on {@link Unit} (Mind Control, {@code KEY-BW-260}), not part of this id.
 */
public record UnitId(UnitDefId type, int index) implements Serializable {
}
