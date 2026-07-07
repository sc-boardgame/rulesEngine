package engine.catalog;

import java.io.Serializable;

/**
 * Opaque catalog key for a unit type (e.g. {@code "zerg_zergling"}) — one entry per distinct
 * printed unit, not one per physical token (docs/architecture.md §4 principle 2). A player's actual
 * unit tokens are {@link engine.state.UnitId}, which pairs one of these with a per-token index —
 * and since {@code UnitId} is embedded in serializable game state, this must be serializable too,
 * even though the catalog itself is never part of a persisted snapshot.
 */
public record UnitDefId(String key) implements Serializable {
}
