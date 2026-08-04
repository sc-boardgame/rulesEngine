package engine.state;

import engine.catalog.InstallationDefId;
import java.io.Serializable;

/**
 * Opaque id for one physical installation token: permanently owned by {@code owner}, plus an
 * installation type ({@link InstallationDefId}, catalog-bound, printed fact) and an index
 * disambiguating identical tokens of that type owned by the same player — docs/architecture.md §4
 * "Id & ownership conventions" principle 2, never minted at runtime. Mirrors {@link UnitId}'s
 * shape, not {@link BaseId}'s: unlike a base (exactly one {@code BaseDef} per race), {@code
 * INST-BW-040} names four distinct installation types, and a single player can in principle hold
 * more than one type at once (e.g. a Zerg player's Infested Command Center alongside an Overmind),
 * so {@code type} must be tracked per token — {@code INST-BW-050}'s "must have an Infested Command
 * Center on a planet" could not otherwise be told apart from any other installation type.
 */
public record InstallationId(PlayerId owner, InstallationDefId type, int index) implements Serializable {
}
