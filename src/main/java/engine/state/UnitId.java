package engine.state;

import engine.catalog.UnitDefId;
import java.io.Serializable;

/**
 * Opaque id for one physical unit token: permanently owned by {@code owner}, plus a unit type
 * ({@link UnitDefId}, catalog-bound, printed fact) and an index disambiguating identical tokens
 * of that type owned by the same player (e.g. one player's ten Marine tokens are {@code index}
 * 0..9) — docs/architecture.md §4 "Id & ownership conventions" principle 2, never minted at
 * runtime. {@code owner} is a permanent, mint-time fact and never changes; a future mutable
 * current-controller mechanic (Mind Control, {@code KEY-BW-260}) belongs on {@link Unit} instead,
 * not on this id.
 */
public record UnitId(PlayerId owner, UnitDefId type, int index) implements Serializable {
}
